"""Find out which words of the Quran every phrase has, so that the app can show them.

A speech recognition model listens to the sound that was cut for the app, or else to the published one, and
what it hears is compared with the text. After a stop, reciters can go back a few words to connect the
meaning. Then those words are in both phrases.

Usage: python map_words.py RECITER [SURAH ...]
Writes a file for each surah to the assets of the app, with a line for every phrase: the verse and the number
of its first word, and those of its last word. Some reciters end with "sadaqa Allahu al-Azim", which isn't
part of the Quran. That phrase gets no line. Take it out of the stops and cut the sound again. What was heard
is kept in the build folder. Phrases that fit badly go to build/RECITER/odd_words.txt. Look at each of them.
"""

import argparse
import json
import os
import re
import zipfile
from concurrent.futures import ProcessPoolExecutor
from pathlib import Path
from tempfile import TemporaryDirectory

import numpy as np
from rapidfuzz.distance import Levenshtein

from check_stops import BASMALA, LETTER_NAMES, key, listen, load_model, read_words, simplify
from recitation import FOLDER, LEAD_MS, SAMPLES_PER_MS, SURAHS, TAIL_MS, Phrase, Reciter, decode, fetch

ASSETS = FOLDER.parent / "android/app/src/main/assets"
RELEASE_URL = "https://github.com/nadernour/isma/releases/download/{release}/{surah:03d}.zip"
CLOSING = "صدقاللهالعظيم"  # what some reciters say after a surah
PAUSE_MS = 500  # between the phrases, so that the model hears one at a time

GOING_BACK_COST = 2.5  # in letters, so that a spelling mistake of the model doesn't look like going back
BAD_FIT = 0.35  # so much of the letters can be wrong

Word = tuple[int, int, str]  # its verse, its number in the verse, and its letters


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("reciter", help="the name of the reciter's folder")
    parser.add_argument("surahs", type=int, nargs="*", default=SURAHS)
    args = parser.parse_args()

    reciter = Reciter(args.reciter)
    words_folder(args.reciter).mkdir(parents=True, exist_ok=True)
    model = None
    for surah in args.surahs:
        if not heard_file(reciter, surah).exists():
            model = model or load_model()
            write_heard(model, reciter, surah)
            print(f"Listened to surah {surah}", flush=True)
    with ProcessPoolExecutor(min(8, os.cpu_count())) as pool:
        odd = list(pool.map(map_surah, [args.reciter] * len(args.surahs), args.surahs))
    report = reciter.build / "odd_words.txt"
    report.write_text("\n".join(text for texts in odd for text in texts), encoding="utf-8")
    print(f"{sum(map(len, odd))} phrases to look at, in {report}")


def heard_file(reciter: Reciter, surah: int) -> Path:
    return reciter.build / "heard_words" / f"{surah:03d}.json"


def write_heard(model, reciter: Reciter, surah: int) -> None:
    archive = reciter.archive(surah)
    fetch(RELEASE_URL.format(release=reciter.settings["release"], surah=surah), archive)
    with zipfile.ZipFile(archive) as source, TemporaryDirectory() as folder:
        sound = decode(Path(source.extract("sound.opus", folder)))
        lines = source.read("phrases.txt").decode().splitlines()
    clips = []
    phrases = []
    start_ms = PAUSE_MS
    for line in lines:
        clip_ms, recited_ms = map(int, line.split()[4:])
        # The model hears a little more than the phrase itself, just like the user
        voice = sound[clip_ms * SAMPLES_PER_MS :][: (recited_ms + LEAD_MS + TAIL_MS) * SAMPLES_PER_MS]
        clips += [np.zeros(PAUSE_MS * SAMPLES_PER_MS, np.int16), voice]
        end_ms = start_ms + len(voice) // SAMPLES_PER_MS
        phrases.append(Phrase(0, 0, start_ms, end_ms))
        start_ms = sum(map(len, clips)) // SAMPLES_PER_MS + PAUSE_MS
    heard = listen(model, np.concatenate(clips), phrases)
    file = heard_file(reciter, surah)
    file.parent.mkdir(parents=True, exist_ok=True)
    texts = [heard[key(phrase)] for phrase in phrases]
    file.write_text(json.dumps(texts, ensure_ascii=False, indent=1), encoding="utf-8")


def words_folder(reciter_name: str) -> Path:
    return ASSETS / "words" / reciter_name


def map_surah(reciter_name: str, surah: int) -> list[str]:
    reciter = Reciter(reciter_name)
    phrases = reciter.read_stops(surah, check_recording=False)
    saved = json.loads(heard_file(reciter, surah).read_text(encoding="utf-8"))
    assert len(saved) == len(phrases), f"The published sound of surah {surah} doesn't fit the stops"
    heard = [simplify(text).replace(" ", "") for text in saved]
    words = shown_words(surah, with_basmala=phrases[0].first_verse == 0)
    has_closing = heard[-1] == CLOSING
    if has_closing:
        phrases, heard = phrases[:-1], heard[:-1]
    spans = find_spans(phrases, heard, words)

    lines = []
    odd = []
    for index, (phrase, letters, (first, last)) in enumerate(zip(phrases, heard, spans)):
        lines.append("{} {} {} {}\n".format(*words[first][:2], *words[last][:2]))
        text = "".join(word[2] for word in words[first : last + 1])
        problems = []
        distance = Levenshtein.distance(letters, text)
        if distance > max(3, BAD_FIT * len(text)):
            problems.append(f"{distance} of {len(text)} letters are different")
        if index and first <= spans[index - 1][1]:
            problems.append(f"it goes back {spans[index - 1][1] - first + 1} words")
        if (words[first][0], words[last][0]) != (phrase.first_verse, phrase.last_verse):
            problems.append(f"it has verses {words[first][0]} to {words[last][0]}")
        if problems:
            odd.append(f"Surah {surah}, phrase {index}, verse {phrase.first_verse}: {', '.join(problems)}\n"
                       f"  heard: {letters}\n  text:  {text}\n")  # fmt: skip
    if has_closing:
        odd.append(f"Surah {surah}, last phrase: it isn't part of the surah, so take it out of the stops\n")
    (words_folder(reciter_name) / f"{surah:03d}.txt").write_text("".join(lines), encoding="utf-8")
    return odd


def shown_words(surah: int, with_basmala: bool) -> list[Word]:
    """Return the words as the app shows them, with the letters that the model would write for them.

    The text of the app follows the Mushaf, which writes some words together that the model separates.
    """
    spoken: dict[int, str] = {}
    for verse, word in read_words(surah, with_basmala=False):
        spoken[verse] = spoken.get(verse, "") + word
    words = [(0, number, simplify(word)) for number, word in enumerate(BASMALA.split())] if with_basmala else []
    for verse, text in enumerate(read_verses(surah), start=1):
        shown = [simplify(word) for word in text]
        if verse <= 2 and shown[0] in LETTER_NAMES:
            shown[0] = LETTER_NAMES[shown[0]].replace(" ", "")
        # Both have the same letters except for some long vowels, so every end of a word is easy to find
        ends = np.cumsum([len(word) for word in shown]).tolist()
        blocks = Levenshtein.opcodes("".join(shown), spoken[verse])
        cuts = [0, *(position_after(blocks, end) for end in ends[:-1]), len(spoken[verse])]
        words += [(verse, number, spoken[verse][a:b]) for number, (a, b) in enumerate(zip(cuts, cuts[1:]))]
    return words


def read_verses(surah: int) -> list[list[str]]:
    """Return the words of every verse. The app splits the text in the same way, in QuranText.kt."""
    verses = []
    for line in (ASSETS / "quran/arabic.txt").read_text(encoding="utf-8").splitlines():
        if line.startswith(f"{surah}|"):
            # Marks such as the one for a possible stop have spaces around them, but belong to the word before
            verses.append(re.sub(" (?=[\u06d6-\u06ed])", "\u00a0", line.split("|")[2]).split(" "))
    if surah not in (1, 9):
        del verses[0][:4]  # the basmala, which the text puts before the first verse
    return verses


def position_after(blocks, position: int) -> int:
    for block in blocks:
        if block.src_start < position <= block.src_end:
            return min(block.dest_start + position - block.src_start, block.dest_end)
    return 0


def find_spans(phrases: list[Phrase], heard: list[str], words: list[Word]) -> list[tuple[int, int]]:
    """Return the first and last word of every phrase, so that all of them together fit best.

    Every phrase starts right after the one before it or goes back, so no word is left out.
    """
    word_count = len(words)
    ends_of_last = np.full(word_count + 1, np.inf)  # the cost when the last phrase ended before this word
    ends_of_last[0] = 0
    choices = []
    for phrase, letters in zip(phrases, heard):
        inside = [index for index, word in enumerate(words) if phrase.first_verse <= word[0] <= phrase.last_verse]
        cost = np.full(word_count + 1, np.inf)
        choice: list[tuple[int, int]] = [(0, 0)] * (word_count + 1)
        for first in inside:
            # It goes on after the last phrase, or the last phrase ended later in the same verse
            later = [end for end in range(first + 1, inside[-1] + 1) if np.isfinite(ends_of_last[end])]
            before = min([first, *later], key=lambda end: ends_of_last[end] + (GOING_BACK_COST if end > first else 0))
            start_cost = ends_of_last[before] + (GOING_BACK_COST if before > first else 0)
            if not np.isfinite(start_cost):
                continue
            text = "".join(words[index][2] for index in range(first, inside[-1] + 1))
            distances = prefix_distances(letters, text)
            position = 0
            for last in range(first, inside[-1] + 1):
                position += len(words[last][2])
                total = start_cost + distances[position]
                # A phrase must get further than the one before it
                if last + 1 > before and total < cost[last + 1]:
                    cost[last + 1] = total
                    choice[last + 1] = (first, before)
        choices.append(choice)
        ends_of_last = cost
    end = word_count
    spans = []
    for choice in reversed(choices):
        first, before = choice[end]
        spans.append((first, end - 1))
        end = before
    return spans[::-1]


def prefix_distances(heard: str, text: str) -> np.ndarray:
    """Return how different what was heard is from the start of the text, for every length of that start."""
    codes = np.frombuffer(text.encode("utf-32-le"), dtype=np.uint32)
    steps = np.arange(len(text) + 1)
    row = steps.astype(float)
    for letter in heard:
        new = row + 1
        new[1:] = np.minimum(new[1:], row[:-1] + (codes != ord(letter)))
        row = np.minimum.accumulate(new - steps) + steps
    return row


if __name__ == "__main__":
    main()

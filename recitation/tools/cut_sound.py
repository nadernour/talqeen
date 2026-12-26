"""Make what the app downloads from a recording and its stops: one ZIP file for each surah.

The ZIP holds sound.opus, which is his recitation of the whole surah with his own pauses, and phrases.txt,
which tells where every phrase is in it. That has a line for each phrase: its first verse, its last verse (the
same, unless he joins two verses), its place among the phrases of the verse, how many phrases the verse has,
where it starts in the sound, and how long he recites, both in milliseconds.

Usage: python cut_sound.py RECITER [SURAH ...]
The files go to build/releases, in a folder with the name of the release in reciter.json. When all 114 are
there, it also writes the list of their sizes, download_bytes_RECITER.xml, to build/RECITER. The app needs it
in android/app/src/main/res/values.
"""

import argparse
import subprocess
import zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np

from recitation import FFMPEG, LEAD_MS, SURAHS, TAIL_MS, Phrase, Reciter, clip_starts, decode, describe

SURAHS_AT_ONCE = 6  # the longest one needs about 2 GB of memory
SOUND_SAMPLES_PER_MS = 48  # what the listener gets; fewer make his voice dull

# The mode for speech ("voip") would be smaller, but it adds a noise that is easy to hear.
# The app finds a phrase page by page, so a page has only one second.
OPUS_OPTIONS = ["-application", "audio", "-page_duration", "1000000"]


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("reciter", help="the name of the reciter's folder")
    parser.add_argument("surahs", type=int, nargs="*", default=SURAHS)
    args = parser.parse_args()

    reciter = Reciter(args.reciter)
    options = ["-b:a", f"{reciter.settings['opus_kbps']}k", *OPUS_OPTIONS]
    if "opus_highest_hz" in reciter.settings:
        options += ["-cutoff", str(reciter.settings["opus_highest_hz"])]
    with ThreadPoolExecutor(SURAHS_AT_ONCE) as pool:
        for line in pool.map(lambda surah: cut(reciter, surah, options), args.surahs):
            print(line, flush=True)

    archives = [reciter.archive(surah) for surah in SURAHS]
    name = "download_bytes_" + args.reciter.replace("-", "_")
    if all(archive.exists() for archive in archives):
        write_sizes(reciter.build / f"{name}.xml", name, archives)


def cut(reciter: Reciter, surah: int, options: list[str]) -> str:
    phrases = reciter.read_stops(surah)
    has_opening = surah in reciter.settings.get("surahs_with_opening_after_basmala", [])
    sound = surah_sound(phrases, decode(reciter.audio(surah), SOUND_SAMPLES_PER_MS), has_opening)
    archive = reciter.archive(surah)
    archive.parent.mkdir(parents=True, exist_ok=True)
    write_archive(archive, phrases, sound, options)
    line = f"Surah {surah}: {len(phrases)} phrases, {archive.stat().st_size / 1e6:.1f} MB"
    if verses := pauses_with_sound(phrases, sound):
        line += f". LISTEN to the pauses before verses {verses}: there is a sound that is in no phrase"
    return line


def write_archive(archive: Path, phrases: list[Phrase], sound: np.ndarray, options: list[str]) -> None:
    partial = archive.with_suffix(".part")
    with zipfile.ZipFile(partial, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as target:
        target.writestr("phrases.txt", describe(phrases))
        target.writestr("sound.opus", encode(sound, options))
    partial.replace(archive)


def surah_sound(phrases: list[Phrase], samples: np.ndarray, has_opening_after_basmala: bool = False) -> np.ndarray:
    """Return the recording from the first phrase to the last, and silence for the user's last turns."""
    first, last = phrases[0], phrases[-1]
    from_ms = first.start_ms - LEAD_MS
    # The app plays every phrase for twice as long as he recites it, also a long one just before a short last one
    ends_ms = [start + 2 * (phrase.end_ms - phrase.start_ms) for start, phrase in zip(clip_starts(phrases), phrases)]
    voice_ms = last.end_ms + TAIL_MS - from_ms
    length_ms = max(voice_ms, *ends_ms)

    # The recording can start or end so close to his voice that there is less of it than this
    padded = np.pad(samples, (LEAD_MS * SOUND_SAMPLES_PER_MS, TAIL_MS * SOUND_SAMPLES_PER_MS))
    sound = np.zeros(length_ms * SOUND_SAMPLES_PER_MS, dtype=np.int16)
    voice = padded[first.start_ms * SOUND_SAMPLES_PER_MS :][: voice_ms * SOUND_SAMPLES_PER_MS]
    sound[: len(voice)] = voice
    silence(sound, 0, 0)
    silence(sound, voice_ms, length_ms)
    if has_opening_after_basmala:
        silence(sound, first.end_ms + TAIL_MS - from_ms, phrases[1].start_ms - LEAD_MS - from_ms)
    return sound


def silence(sound: np.ndarray, start_ms: int, end_ms: int) -> None:
    """Silence a part of the sound, which softly fades away before it and comes back after it."""
    start, end = start_ms * SOUND_SAMPLES_PER_MS, end_ms * SOUND_SAMPLES_PER_MS
    fade_out = sound[max(0, start - TAIL_MS * SOUND_SAMPLES_PER_MS // 2) : start]
    fade_out[:] = fade_out * np.linspace(1, 0, len(fade_out))
    sound[start:end] = 0
    fade_in = sound[end : end + LEAD_MS * SOUND_SAMPLES_PER_MS // 2]
    fade_in[:] = fade_in * np.linspace(0, 1, len(fade_in))


def pauses_with_sound(phrases: list[Phrase], sound: np.ndarray) -> list[int]:
    """Return the first verses after pauses in which something can be heard that isn't in any phrase."""
    starts = clip_starts(phrases)
    window = 100 * SOUND_SAMPLES_PER_MS
    found = []
    for index, phrase in enumerate(phrases[:-1]):
        voice_end_ms = starts[index] + phrase.end_ms - phrase.start_ms + LEAD_MS + TAIL_MS
        voice = loudness(sound[starts[index] * SOUND_SAMPLES_PER_MS : voice_end_ms * SOUND_SAMPLES_PER_MS])
        pause = sound[voice_end_ms * SOUND_SAMPLES_PER_MS : starts[index + 1] * SOUND_SAMPLES_PER_MS]
        loud = [loudness(pause[at : at + window]) > voice / 5 for at in range(0, len(pause) - window, window)]
        if sum(loud) >= 4:
            found.append(phrases[index + 1].first_verse)
    return found


def loudness(samples: np.ndarray) -> float:
    """Return how loud the sound is without the deep rumble of an old tape, which hardly anybody hears."""
    by_ms = samples[: len(samples) // SOUND_SAMPLES_PER_MS * SOUND_SAMPLES_PER_MS].reshape(-1, SOUND_SAMPLES_PER_MS)
    without_rumble = by_ms - by_ms.mean(axis=1, keepdims=True, dtype=np.float32)
    return float(np.sqrt(np.mean(without_rumble**2)))


def encode(sound: np.ndarray, options: list[str]) -> bytes:
    command = [FFMPEG, "-v", "error", "-f", "s16le", "-ar", str(SOUND_SAMPLES_PER_MS * 1000), "-ac", "1", "-i", "-"]
    # Without "bitexact" every run would put other random numbers into the files
    command += ["-c:a", "libopus", *options, "-fflags", "+bitexact", "-f", "ogg", "-"]
    return subprocess.run(command, input=sound.tobytes(), capture_output=True, check=True).stdout


def write_sizes(file: Path, name: str, archives: list[Path]) -> None:
    items = "".join(f"        <item>{archive.stat().st_size}</item>\n" for archive in archives)
    array = f'    <integer-array name="{name}">\n{items}    </integer-array>\n'
    file.write_text(
        f'<?xml version="1.0" encoding="utf-8"?>\n<resources>\n{array}</resources>\n', encoding="utf-8", newline="\n"
    )


if __name__ == "__main__":
    main()

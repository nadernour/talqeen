"""What the other tools share: the settings of a reciter, the recording, and the files with the stops."""

import hashlib
import json
import os
import shutil
import subprocess
import sys
import urllib.request
from collections import Counter
from dataclasses import dataclass
from pathlib import Path

import imageio_ffmpeg
import numpy as np

FOLDER = Path(__file__).resolve().parents[1]
FFMPEG = imageio_ffmpeg.get_ffmpeg_exe()
SURAHS = range(1, 115)
SAMPLES_PER_MS = 16  # enough to find the stops and to recognize the words

# The app plays a little before his voice, and his voice has a little time to fade away
LEAD_MS = 150
TAIL_MS = 350
PACKET_MS = 20


@dataclass(frozen=True)
class Phrase:
    first_verse: int  # 0 is the basmala before verse 1
    last_verse: int  # the same verse, unless he joins verses without stopping
    start_ms: int
    end_ms: int


class Reciter:
    """A folder with reciter.json and the stops. What can be made again is in the build folder."""

    def __init__(self, name: str):
        self.folder = FOLDER / name
        self.build = FOLDER / "build" / name
        self.settings = json.loads((self.folder / "reciter.json").read_text(encoding="utf-8"))

    def audio(self, surah: int) -> Path:
        file = self.audio_file(surah)
        if "audio_url" in self.settings:
            recording = fetch(self.settings["audio_url"].format(surah=surah), file)
            if surah in self.settings.get("surahs_without_basmala", []):
                return self.with_basmala(surah, recording)
            return recording
        return file if file.exists() else sys.exit(f"{file} is missing. Run join_pages.py first.")

    def with_basmala(self, surah: int, recording: Path) -> Path:
        """Put his basmala from another surah before this one."""
        file = self.build / "sources" / f"{surah:03d}-with-basmala.flac"
        if not file.exists():
            clip = self.settings["basmala"]
            command = [FFMPEG, "-v", "error", "-y", "-ss", f"{clip['start_ms']}ms", "-to", f"{clip['end_ms']}ms"]
            command += ["-i", self.audio(clip["surah"]), "-i", recording, "-filter_complex"]
            command += ["[0:a]apad=pad_dur=500ms[basmala];[basmala][1:a]concat=v=0:a=1", "-fflags", "+bitexact"]
            partial = file.with_suffix(f".{os.getpid()}.part.flac")
            subprocess.run([*command, partial], check=True)
            partial.replace(file)
        return file

    def audio_file(self, surah: int) -> Path:
        extension = "mp3" if "audio_url" in self.settings else "flac"
        return self.build / "sources" / f"{surah:03d}.{extension}"

    def page(self, page: int) -> Path:
        return fetch(self.settings["pages_url"].format(page=page), self.build / "pages" / f"{page:03d}.mp3")

    def verse_times(self, surah: int) -> Path:
        file = self.verse_times_file(surah)
        if "verse_times_url" in self.settings:
            return fetch(self.settings["verse_times_url"].format(surah=surah), file)
        return file if file.exists() else sys.exit(f"{file} is missing. Run find_verse_times.py first.")

    def verse_times_file(self, surah: int) -> Path:
        return self.build / "sources" / f"{surah:03d}.json"

    def stops_file(self, surah: int) -> Path:
        return self.folder / "stops" / f"{surah:03d}.json"

    def archive(self, surah: int) -> Path:
        return FOLDER / "build" / "releases" / self.settings["release"] / f"{surah:03d}.zip"

    def write_stops(self, surah: int, phrases: list[Phrase]) -> None:
        """Write one line for each phrase, so that a change is easy to see in git."""
        lines = ",\n".join(
            f'    {{"verses": [{phrase.first_verse}, {phrase.last_verse}], '
            f'"start_ms": {phrase.start_ms}, "end_ms": {phrase.end_ms}}}'
            for phrase in phrases
        )
        file = self.stops_file(surah)
        file.parent.mkdir(exist_ok=True)
        text = f'{{\n  "audio_sha256": "{sha256(self.audio(surah))}",\n  "phrases": [\n{lines}\n  ]\n}}\n'
        file.write_text(text, encoding="utf-8", newline="\n")

    def read_stops(self, surah: int, check_recording: bool = True) -> list[Phrase]:
        """Return the phrases, but only if the recording is still the one that they were found in.

        What works with the published sound doesn't need the recording, which can be a big download.
        """
        stops = json.loads(self.stops_file(surah).read_text(encoding="utf-8"))
        if check_recording and stops["audio_sha256"] != sha256(self.audio(surah)):
            raise SystemExit(f"The recording of surah {surah} has changed. Find its stops again.")
        phrases = [Phrase(*phrase["verses"], phrase["start_ms"], phrase["end_ms"]) for phrase in stops["phrases"]]
        for phrase in phrases:
            if phrase.start_ms >= phrase.end_ms:
                raise SystemExit(f"Surah {surah} has a phrase that ends before it starts: {phrase}")
        for phrase, following in zip(phrases, phrases[1:]):
            if phrase.end_ms > following.start_ms or phrase.last_verse > following.first_verse:
                raise SystemExit(f"Surah {surah} has phrases in the wrong order: {phrase}, {following}")
        return phrases


def fetch(url: str, file: Path) -> Path:
    if not file.exists():
        file.parent.mkdir(parents=True, exist_ok=True)
        partial = file.with_suffix(f".{os.getpid()}.part")  # others may fetch it at the same time
        request = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0"})
        with urllib.request.urlopen(request, timeout=60) as response, partial.open("wb") as target:
            shutil.copyfileobj(response, target)
        partial.replace(file)
    return file


def sha256(file: Path) -> str:
    with file.open("rb") as source:
        return hashlib.file_digest(source, "sha256").hexdigest()


def decode(audio: Path, samples_per_ms: int = SAMPLES_PER_MS) -> np.ndarray:
    command = [FFMPEG, "-v", "error", "-i", audio, "-ac", "1", "-ar", str(samples_per_ms * 1000)]
    command += ["-f", "s16le", "-"]
    return np.frombuffer(subprocess.run(command, capture_output=True, check=True).stdout, dtype=np.int16)


def clip_starts(phrases: list[Phrase]) -> list[int]:
    """Return where the app starts to play each phrase, in milliseconds from the start of its sound.

    The sound starts with the first phrase. Opus has packets of 20 ms, and the app can only start with a whole one.
    """
    return [(phrase.start_ms - phrases[0].start_ms) // PACKET_MS * PACKET_MS for phrase in phrases]


def describe(phrases: list[Phrase]) -> str:
    """Return the text of phrases.txt, which tells the app where the phrases are in the sound."""
    phrases_in_verse = Counter(phrase.first_verse for phrase in phrases)
    so_far = Counter()
    lines = []
    for phrase, start_ms in zip(phrases, clip_starts(phrases)):
        verse = phrase.first_verse
        so_far[verse] += 1
        recited_ms = phrase.end_ms - phrase.start_ms
        lines.append(f"{verse} {phrase.last_verse} {so_far[verse]} {phrases_in_verse[verse]} {start_ms} {recited_ms}\n")
    return "".join(lines)

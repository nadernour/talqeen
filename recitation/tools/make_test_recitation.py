"""Make the recitation of plain tones that the app's tests download instead of a real surah.

Usage: python make_test_recitation.py ../../android/app/src/androidTest/assets/recitation.zip
"""

import argparse
from pathlib import Path

import numpy as np

from cut_sound import OPUS_OPTIONS, SOUND_SAMPLES_PER_MS, surah_sound, write_archive
from recitation import Phrase

PAUSE_MS = 500  # so short that every turn of the user lasts until the next phrase
VERSES_AND_LENGTHS_MS = [(0, 600), (1, 600), (2, 600), (2, 1_200), (3, 600)]  # verse 0 is the basmala


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("archive", type=Path)
    args = parser.parse_args()

    phrases, sound = [], []
    start_ms = 0
    for index, (verse, length_ms) in enumerate(VERSES_AND_LENGTHS_MS):
        phrases.append(Phrase(verse, verse, start_ms, start_ms + length_ms))
        sound += [tone(300 + 100 * index, length_ms), np.zeros(PAUSE_MS * SOUND_SAMPLES_PER_MS)]
        start_ms += length_ms + PAUSE_MS

    args.archive.parent.mkdir(parents=True, exist_ok=True)
    # A quiet hum, like the noise of a real recording, also makes a gap in a pause noticeable
    recording = np.concatenate(sound) + tone(100, start_ms, volume=300)
    samples = surah_sound(phrases, recording.astype(np.int16))
    write_archive(args.archive, phrases, samples, ["-b:a", "32k", *OPUS_OPTIONS])


def tone(hz: int, length_ms: int, volume: int = 8_000) -> np.ndarray:
    seconds = np.arange(length_ms * SOUND_SAMPLES_PER_MS) / (SOUND_SAMPLES_PER_MS * 1000)
    return volume * np.sin(2 * np.pi * hz * seconds)


if __name__ == "__main__":
    main()

"""Publish the 114 ZIP files of a reciter as a new release of this repository on GitHub.

Usage: python upload.py RECITER
The name of the release is in reciter.json. It first checks that the files fit the stops. It needs GitHub's program gh, logged in.
Installed apps keep downloading from the release they were built with, so it only ever makes new ones.
"""

import argparse
import subprocess
import zipfile

from recitation import FOLDER, SURAHS, Reciter, describe


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("reciter", help="the name of the reciter's folder")
    parser.add_argument("--check-only", action="store_true", help="check the files, but don't upload them")
    args = parser.parse_args()

    reciter = Reciter(args.reciter)
    for surah in SURAHS:
        check_archive(reciter, surah)
    print("All 114 files fit the stops.")
    if args.check_only:
        return

    release = reciter.settings["release"]
    command = ["gh", "release", "create", release, *(reciter.archive(surah) for surah in SURAHS)]
    command += ["--title", f"{reciter.settings['name']} ({release})", "--latest=false"]
    command += ["--notes", "The app downloads these files by itself, so you don't need them to use it."]
    subprocess.run(command, cwd=FOLDER, check=True)


def check_archive(reciter: Reciter, surah: int) -> None:
    archive = reciter.archive(surah)
    if not archive.exists():
        raise SystemExit(f"{archive} is missing. Run cut_sound.py first.")
    phrases = reciter.read_stops(surah)
    expected = {"phrases.txt", "sound.opus"}
    with zipfile.ZipFile(archive) as source:
        damaged = source.testzip()
        fits = set(source.namelist()) == expected and source.read("phrases.txt").decode() == describe(phrases)
    if damaged or not fits:
        raise SystemExit(f"{archive} doesn't fit the stops. Run cut_sound.py again.")


if __name__ == "__main__":
    main()

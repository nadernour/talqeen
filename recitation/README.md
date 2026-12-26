# The recitations

This project turns a recording of the whole Quran into the sound files of the app. It works without the app, on Linux and Windows.

Every reciter has a folder, such as `minshawi-1967`:

- `reciter.json` says where his recording is and how to find his stops.
- `stops/` has a file for each surah with every phrase he recites: its verses, and where it starts and ends in the recording. Everything else is made from these files, so a wrong stop is corrected here. Some are corrected by hand, so look at the changes in git after you find the stops of a surah again.

`build/` is not in git. It has the downloads and the finished sound, and can be made again.

## Setting up

You need Python 3.11 or newer. `ffmpeg`, which reads and writes the sound, is installed with the rest. Run everything from this folder:

```sh
python3 -m venv .venv
.venv/bin/pip install -r requirements.txt
```

On Windows it is `.venv/Scripts` instead of `.venv/bin`. Publishing also needs GitHub's program `gh`, logged in with `gh auth login`.

## The steps

```sh
.venv/bin/python tools/find_stops.py minshawi-1967     # 1. find his stops
.venv/bin/python tools/check_stops.py minshawi-1967    # 2. check them with speech recognition
.venv/bin/python tools/cut_sound.py minshawi-1967      # 3. make the sound, in ZIP files
.venv/bin/python tools/map_words.py minshawi-1967      # 4. find the words of every phrase
.venv/bin/python tools/keep_letters.py minshawi-1967   # 5. keep every first and last letter
.venv/bin/python tools/cut_sound.py minshawi-1967      #    and make the sound again
.venv/bin/python tools/upload.py minshawi-1967         # 6. publish them as a release
```

Add numbers to the first three to work on some surahs only, for example `find_stops.py minshawi-1967 1 112`.

1. **Find.** A stop is a moment that is much quieter than his voice. Surahs that already have a file are left alone, unless you name them.
2. **Check.** A speech recognition model writes down what it hears in every phrase, and that is compared with the text of the Quran. Phrases that don't end with a word are listed in `build/RECITER/odd_phrases.txt`, and so are words that nobody recites, because some downloads end too early or miss verses. This is the only step that wants an NVIDIA graphics card: an RTX 3060 needs a few hours for the whole Quran. The first time, the model is downloaded (1.6 GB). For al-Minshawi it lists 15 phrases, and all of them are spelling mistakes of the model.
3. **Sound.** Every surah becomes one Opus file from his first word to his last, with his own pauses, and a list of where each phrase starts and how long he recites it. When there is a sound in a pause that is in no phrase, it says so: listen to it, because the app would play it too.
4. **Words.** The app shows the words that he recites. The same model listens to the sound of step 3 to find them, and they go to the assets of the app. It lists the phrases that fit badly or repeat words of the one before them in `build/RECITER/odd_words.txt`.
5. **Keep every letter.** The sheikh holds some letters for a moment. Then the end of "al-Haqq" or "khusr", or the "wa" of "wattaqu", stands alone, and the first step can take it for a click or a breath. This finds such sounds by their pitch, and moves the stops. It needs the words from step 4, so the sound is made again after it.
6. **Publish.** It first checks that the files fit the stops.

**Never change or delete a release.** Installed apps keep downloading from the one they were built with, so new files need a new name in `reciter.json`. For the same reason this repository must stay public.

## Choosing a recording

- **Beautiful to listen to**, because the same recording is for listening and for practising.
- **No echo.** It covers his stops, so they can't be found reliably, and it blurs the last letter that the user has to repeat. Some sheikhs have one recording with echo and one without.
- **The whole Quran, from one source.** Sites can have copies of the same recording with different faults: the first one for Ali Jaber missed words and repeated a verse, and another was repaired. So compare copies when the check finds something. The times of the verses save some work. [This list](https://www.mp3quran.net/api/v3/ayat_timing/reads) has the recordings of mp3quran.net that have them.
- **Allowed.** Check who owns the recording before you publish it.

## Adding a reciter

1. Make a folder with a `reciter.json`, copied from `minshawi-1967`, and change it:

   | Setting | What it means |
   | --- | --- |
   | `name` | His name, and which recording it is |
   | `release` | The name of his release on GitHub |
   | `audio_url` | Where the recording of a surah is |
   | `surahs_without_basmala`, `basmala` | Surahs where the recording has no basmala, and where to find his basmala in another surah. It is put before them |
   | `pages_url` | Instead of `audio_url`, for a recording with a file for every page. Run `tools/join_pages.py` first; its first lines say which other settings it needs |
   | `verse_times_url` | Where the times of the verses are; `read=` is the number in the list above. Without it, run `tools/find_verse_times.py` first |
   | `surahs_with_opening` | Surahs that he opens with "a'udhu billah", which is left out because it isn't part of the Quran |
   | `surahs_with_closing` | Surahs after which he says "sadaqa Allahu al-Azim", which is left out for the same reason |
   | `surahs_with_opening_after_basmala` | Surahs where he says "a'udhu billah" after the basmala. It becomes silent there |
   | `late_verse_times` | Corrections, where the published times don't fit the recording |
   | `opus_kbps` | The size of the sound. In a listening test with al-Minshawi, 32 was the smallest that sounded like the original; 24 had a trace of noise, and 16 clearly had noise |
   | `opus_highest_hz` | Leaves out the sound above this pitch, which can be 4000, 6000, 8000, 12000 or 20000. For al-Husary, 24 with 12000 sounded the same as 32; the other recordings lost quality |
   | `quiet_db` | How much quieter than his voice a stop is |
   | `shortest_stop_ms`, `shortest_stop_after_verse_ms` | How long it is at least. A slow reciter also holds doubled letters, so a stop inside a word in `odd_phrases.txt` means that this is too short, or that the two phrases must be joined by hand |

2. Start with a few surahs, such as 1, 55 and 78: find the stops, check them, make the sound and listen to it. Change the settings until the stops are right. Compare the sound with the recording too.
3. Do the whole Quran, look at every odd phrase, and publish.
4. [Add him to the app.](../android/README.md#adding-a-reciter)

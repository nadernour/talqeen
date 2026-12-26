# The Android app

## Setting up

You need Java 17 or newer, Python 3.10 or newer, and the Android SDK with its Command-line Tools. Set `ANDROID_HOME` to the folder of the SDK. On Debian or Ubuntu:

```sh
sudo apt install openjdk-17-jdk python3
export ANDROID_HOME=~/Android/Sdk          # put this line in ~/.profile too
python3 tools/dev.py setup                 # creates the emulators that are missing
```

`setup` also downloads the versions of Android that they need, which are a few GB. The project riyad uses emulators with the same names, so they are only created once. On Windows, write `python` instead of `python3`.

## dev.py

Run it from this folder:

| Command | What it does |
| --- | --- |
| `python3 tools/dev.py run android17` | Builds the app and opens it on an emulator |
| `python3 tools/dev.py run phone release` | Installs the small, final version on your connected phone |
| `python3 tools/dev.py check` | Tests and checks the code without a device |
| `python3 tools/dev.py test` | Tests the app on all the emulators at the same time |
| `python3 tools/dev.py test android7 tablet` | Tests it on some of them |
| `python3 tools/dev.py screenshots` | Takes pictures of every screen, in English and Arabic, light and dark, into `build/screenshots` |

The devices are `android7`, `android10`, `android13`, `android17`, `tablet`, and `phone` for a real one. The tests remove the app from the device together with its downloads, so don't run them on your own phone.

The tests never use the internet. They download a short recitation of plain tones from a server that runs inside the test.

## The signing key

Android only updates an app when the new version is signed with the same key. The key is `isma_keystore.jks`, and its password is in `local.properties`. Both are in this folder but not in git, because this repository is public. **Keep a copy of both files somewhere safe.** To work on another computer, copy them into this folder.

Without them, the final version is signed with the test key of your computer. It works, but it can't update an app that was signed with the real key, so the old one has to be removed first. The same is true when you change between the debug and the final version on one device.

## The code

Everything is in `app/src/main/kotlin/app/isma`:

| Package | What it does |
| --- | --- |
| `data` | Knows the reciters, downloads the surahs with WorkManager, unpacks them, and remembers what the user practises. |
| `playback` | Plays the phrases in a Media3 service, also with the screen off and in the car. |
| `ui` | The screens, written with Jetpack Compose and Material 3. |

`AppContainer` connects them, `AppLanguage` switches between Arabic and English, and `AppTheme` between light and dark.

`QuranText` reads the texts and the words of every phrase from the assets. `TextFitTest` lays out every phrase of every reciter on a small phone, so no text is cut off and no button disappears.

Every surah is one Opus file with his whole recitation, and `phrases.txt` tells where each phrase is in it. The player plays every phrase as a clip of that file. In the listening mode a clip ends exactly where the next one starts, so his recitation is not interrupted. To practise, a clip is twice as long as he recites, so "Listen" and "Repeat" are the two halves of it. The recording goes on in the second half, so `TurnRenderer` silences that in the sound itself, exactly to the sample. `SoundTest` records what reaches the speaker and checks both.

The playlist has every phrase once. To repeat a verse, `Repeater` jumps back just before the end of the user's silence, so nothing of the next phrase is heard. It repeats a whole surah in the listening mode in the same way. This happens in the service, so it also works with the screen off.

## The names of the app

| | English | Arabic |
| --- | --- | --- |
| On the phone (`app_name` in `strings.xml`) | Isma Raddid | اسمع ردد |
| In the store | Quran Listen & Repeat | القرآن اسمع ردد |

The project is called Isma, and the package `app.isma`. The package can never change once the app is in the store. The page in the store is in both languages, and says that the app is for people who speak Arabic and for people who don't.

## Adding a reciter

When [recitation/](../recitation/README.md) has published his sound:

1. Copy `download_bytes_RECITER.xml` into `app/src/main/res/values`.
2. Add his name to both `strings.xml` files.
3. Add him to the list in `data/Reciter.kt`. A test checks that the words of all his phrases are in `app/src/main/assets/words`.

With more than one reciter, his name at the top of the list becomes a button to choose another. The app remembers the choice. There is one place in the whole Quran, so another reciter goes on with the same verse.

## Trying new sound before it is published

Start a server on your computer, from the folder `recitation`. Only the debug version accepts it, because it isn't encrypted.

```sh
python3 -m http.server 8000 --directory build/releases
```

An emulator reaches your computer at the address `10.0.2.2`:

```sh
./gradlew installDebug -Pisma.soundUrl=http://10.0.2.2:8000/
```

A phone reaches it through a USB cable, after `adb reverse tcp:8000 tcp:8000`, at `http://localhost:8000/`.

# Isma Raddid (اسمع ردد)

Its name means "listen, repeat". The project itself is called Isma.

An Android app for memorizing the Quran with a great sheikh: Muhammad Siddiq al-Minshawi, Mahmoud Khalil al-Husary, Abdul Basit Abdul Samad, Ali Jaber, Muhammad Ayyub or Ibrahim al-Akhdar. He recites a phrase, then the app is silent for as long as he needed, so that you can recite it back.

- **His own stops.** A phrase ends only where he stops in his recording, so its last word always sounds the way it should at a stop.
- **Repeat as often as you need.** Choose the verses, and how often each verse or each part of it is repeated. A verse, or all of them together, can also repeat without end.
- **Read along.** In Arabic the app shows exactly the words that he recites now. In English it shows the meaning of the verse, which moves along with him.
- **Memorize, or listen only.** One switch turns the silence off, for when you only want to listen. You hear his recitation as it was recorded, with his own pauses. Listening goes on with the same verse, and then with the next surah you have downloaded, or it repeats the surah. When you switch back, you go on from there. The app keeps one place in the whole Quran, where you were last.
- **Small, and offline after the download.** The app has about 3 MB. The sound of each surah is downloaded once, and plays without internet from then on.
- **Arabic and English**, light and dark.
- **Android 7.0 and newer**, on phones and tablets, and in the car with Android Auto.

## What's in the repository

- [android/](android/README.md): the app, its tests, and one script to build, run and test it
- [recitation/](recitation/README.md): where the sheikh stops, and the tools that find the stops, check them, cut the sound and publish it

The two are separate. The app only needs the words of every phrase, which it contains, and the finished sound files, which it downloads from the [releases](https://github.com/nadernour/isma/releases) of this repository.

---

<sub>Arabic text: [Tanzil Project](https://tanzil.net), CC BY 3.0. Translation: Saheeh International, from [QuranEnc.com](https://quranenc.com) (version 1.1.2), without its footnotes. Font: [Amiri Quran](https://github.com/aliftype/amiri), SIL Open Font License. The texts must not be changed.</sub>

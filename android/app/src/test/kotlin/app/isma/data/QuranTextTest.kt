package app.isma.data

import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private val assets = File("src/main/assets")
private val recitations = File("../../recitation")

val testQuranText = QuranText { path -> assets.resolve(path).inputStream() }

class QuranTextTest {
    private fun phrase(surah: Int, index: Int, verses: IntRange) =
        Phrase("minshawi-1967", surah, index, verses, 1, 1, 0, recitedMs = 1_000, heardMs = 2_000, File(""))

    /** The verses and the stops, as the app gets them with the sound. */
    private fun phrases(reciter: String, surah: Int): List<Phrase> =
        Regex("""\[(\d+), (\d+)]""")
            .findAll(recitations.resolve("$reciter/stops/${"%03d".format(surah)}.json").readText())
            .map { it.groupValues }
            .mapIndexed { index, (_, first, last) -> phrase(surah, index, first.toInt()..last.toInt()) }
            .toList()

    @Test
    fun noLetterOfTheQuranIsChanged() = runBlocking {
        val original = assets.resolve("quran/arabic.txt").readLines()
            .filter { it.firstOrNull()?.isDigit() == true }
            .groupBy({ it.substringBefore("|").toInt() }, { it.substringAfterLast("|") })
        assertEquals(6236, original.values.sumOf { it.size })
        for ((surah, verses) in original) {
            val words = testQuranText.surah(testReciter, surah).verses
            val shown = listOf((words[0] + words[1]).joinToString(" ")) + words.drop(2).map { it.joinToString(" ") }
            assertEquals("Surah $surah", verses, shown.map { it.replace('\u00A0', ' ') })
        }
    }

    @Test
    fun everyVerseHasItsTranslation() = runBlocking {
        for (surah in 1..114) {
            val text = testQuranText.surah(testReciter, surah)
            for (verse in 1..text.verses.lastIndex) {
                val translation = text.translation(phrase(surah, 0, verse..verse))
                assertTrue("$surah:$verse", translation.isNotBlank())
                assertFalse("$surah:$verse", translation.contains(Regex("""\[\d""")))
            }
        }
    }

    @Test
    fun everyReciterRecitesEveryWord() = runBlocking {
        for (reciter in reciters) for (surah in 1..114) {
            val text = testQuranText.surah(reciter.id, surah)
            val lines = assets.resolve("words/${reciter.id}/${"%03d".format(surah)}.txt").readLines()
            val phrases = phrases(reciter.id, surah)
            assertEquals("${reciter.id} $surah", phrases.size, lines.size)

            val places = text.verses.flatMapIndexed { verse, words -> words.indices.map { listOf(verse, it) } }
            var last = if (phrases.first().verses.first == 0) -1 else text.verses[0].size - 1
            lines.map { line -> line.split(" ").map(String::toInt) }.forEachIndexed { index, line ->
                val name = "${reciter.id} $surah, phrase $index"
                val (from, to) = line.chunked(2).map(places::indexOf)
                assertTrue("$name leaves out words", from in 0..last + 1)
                assertTrue("$name doesn't go on", to > last && to >= from)
                assertEquals(name, phrases[index].verses, line[0]..line[2])
                last = to
            }
            assertEquals("${reciter.id} $surah ends too early", places.lastIndex, last)
        }
    }

    @Test
    fun aVerseEndsWithItsNumber() = runBlocking {
        val text = testQuranText.surah(testReciter, 112)
        val lines = assets.resolve("quran/arabic.txt").readLines()
        assertEquals("${lines.first { it.startsWith("112|2|") }.drop(6)} \u06DD\u0662", text.arabic(phrase(112, 99, 2..2)))
        assertEquals(lines.first().drop(4), text.arabic(phrase(112, 99, 0..0)))
    }

    @Test
    fun theTranslationMovesWithTheRecitation() = runBlocking {
        val text = testQuranText.surah(testReciter, 112)
        assertEquals(0f, text.recited(phrase(112, 99, 1..2), 0f))
        assertEquals(0.5f, text.recited(phrase(112, 99, 1..2), 0.5f))
        assertEquals(1f, text.recited(phrase(112, 99, 1..2), 1f))
    }

    private companion object {
        val testReciter = reciters.first().id
    }
}

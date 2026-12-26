package app.isma.data

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

val minshawi = reciters.first().id

fun phrase(
    surah: Int = 2,
    index: Int = 0,
    verses: IntRange = 1..1,
    recitedMs: Long = 5_000,
    reciter: String = minshawi,
) =
    Phrase(
        reciter, surah, index, verses, number = 1, phrasesInVerse = 1,
        startMs = 0, recitedMs, heardMs = recitedMs + 1_000, File("sound.opus"),
    )

class PhraseTest {
    @Test
    fun basmalaBelongsToAPracticeFromTheFirstVerse() {
        val basmala = phrase(verses = 0..0)

        assertTrue(basmala.isIn(1..5))
        assertFalse(basmala.isIn(2..5))
    }

    @Test
    fun joinedVersesBelongToAPracticeOfEitherVerse() {
        val joined = phrase(verses = 151..152)

        assertTrue(joined.isIn(140..151))
        assertTrue(joined.isIn(152..160))
        assertFalse(joined.isIn(153..160))
    }
}

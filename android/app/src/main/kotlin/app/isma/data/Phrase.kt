package app.isma.data

import java.io.File

/**
 * What the sheikh recites between two of his stops.
 *
 * @property reciter the id of the [Reciter].
 * @property index its place in the surah, starting at 0.
 * @property verses the verse it belongs to, or two verses that he joins without a stop. Verse 0 is
 * the basmala before the first verse.
 * @property number its place among the phrases of its verse, starting at 1.
 * @property phrasesInVerse how many phrases its verse has.
 * @property startMs where the phrase starts in the sound of the surah, a moment before his voice.
 * @property recitedMs how long he recites it.
 * @property heardMs how long it takes until the next phrase starts, with his own pause after it.
 * @property sound his recitation of the whole surah.
 */
data class Phrase(
    val reciter: String,
    val surah: Int,
    val index: Int,
    val verses: IntRange,
    val number: Int,
    val phrasesInVerse: Int,
    val startMs: Long,
    val recitedMs: Long,
    val heardMs: Long,
    val sound: File,
) {
    /** Names the phrase in the player. See [RecitationFiles.phrase]. */
    val id: String get() = "$reciter/$surah/$index"

    /** A practice that starts with the first verse also includes the basmala. */
    fun isIn(practisedVerses: IntRange): Boolean =
        verses.first <= practisedVerses.last && maxOf(verses.last, 1) >= practisedVerses.first
}

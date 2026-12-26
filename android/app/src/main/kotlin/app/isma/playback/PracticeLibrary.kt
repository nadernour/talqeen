package app.isma.playback

import android.content.res.Resources
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import app.isma.R
import app.isma.data.DownloadState
import app.isma.data.Phrase
import app.isma.data.Practice
import app.isma.data.PracticeRepository
import app.isma.data.RecitationRepository
import app.isma.data.Reciter
import app.isma.data.Surah
import app.isma.data.reciter
import app.isma.data.surahName
import app.isma.data.surahs
import kotlinx.coroutines.flow.first

private const val ROOT_ID = "root"
private const val SURAHS_ID = "surahs"

/**
 * The menu in the car, and the phrases to play for each of its entries.
 *
 * The menu is one folder with the downloaded surahs. The id of a surah is its number.
 */
@OptIn(UnstableApi::class)
class PracticeLibrary(
    private val currentResources: () -> Resources,
    private val recitationRepository: RecitationRepository,
    private val practiceRepository: PracticeRepository,
) {
    private val resources: Resources get() = currentResources()
    val root: MediaItem get() = folder(ROOT_ID, resources.getString(R.string.app_name))
    private val surahsFolder get() = folder(SURAHS_ID, resources.getString(R.string.surahs))

    /** Returns null when there is no such folder. */
    suspend fun children(folderId: String): List<MediaItem>? = when (folderId) {
        ROOT_ID -> listOf(surahsFolder)
        SURAHS_ID -> surahs()
        else -> null
    }

    /** Returns null when the menu has no such entry. */
    suspend fun item(id: String): MediaItem? =
        (listOf(root, surahsFolder) + surahs()).find { it.mediaId == id }

    /**
     * Returns the phrases of a surah that the user practises, starting where they left off. Any
     * other id, such as that of a voice search, continues the last practice.
     */
    suspend fun phrases(id: String): MediaItemsWithStartPosition {
        val number = id.toIntOrNull() ?: practiceRepository.lastSurah.first()
        val reciter = practiceRepository.reciter.first()
        if (number == null || number !in downloadedSurahs(reciter)) {
            return MediaItemsWithStartPosition(emptyList(), /* startIndex = */ 0, C.TIME_UNSET)
        }
        val practice = practice(reciter, number)
        val phrases = practisedPhrases(reciter, number, practice)
        val reached = phrases.indexOfFirst { phrase ->
            practice.reachedPhrase?.let { it == phrase.index } ?: (practice.reachedVerse in phrase.verses)
        }.coerceAtLeast(0)
        return MediaItemsWithStartPosition(items(phrases, reciter), reached, C.TIME_UNSET)
    }

    /**
     * Returns the phrases of the next downloaded surah, or none if the practice ends with the surah
     * of [phrase]. It ends there when the user practises only some of its verses.
     */
    suspend fun phrasesOfNextSurah(phrase: Phrase): List<MediaItem> {
        val reciter = reciter(phrase.reciter)
        val isWholeSurah =
            practice(reciter, phrase.surah).verses == 1..surah(reciter, phrase.surah).verseCount
        val next = downloadedSurahs(reciter).firstOrNull { it > phrase.surah }
        if (!isWholeSurah || next == null) return emptyList()
        return items(practisedPhrases(reciter, next, practice(reciter, next)), reciter)
    }

    private fun surah(reciter: Reciter, number: Int): Surah = resources.surahs(reciter)[number - 1]

    private suspend fun practice(reciter: Reciter, surah: Int): Practice {
        val surah = surah(reciter, surah)
        val isListening = practiceRepository.isListening.first()
        return when {
            isListening -> practiceRepository.listening(reciter.id, surah)
            else -> practiceRepository.practice(reciter.id, surah)
        }.first()
    }

    private suspend fun practisedPhrases(
        reciter: Reciter,
        surah: Int,
        practice: Practice,
    ): List<Phrase> =
        recitationRepository.phrases(reciter.id, surah).filter { it.isIn(practice.verses) }

    private suspend fun items(phrases: List<Phrase>, reciter: Reciter): List<MediaItem> {
        val isListening = practiceRepository.isListening.first()
        val resources = resources
        return phrases.map { phrase(it, reciter, resources, isListening) }
    }

    private suspend fun surahs(): List<MediaItem> {
        val reciter = practiceRepository.reciter.first()
        return downloadedSurahs(reciter).map { surah(it, reciter) }
    }

    private suspend fun downloadedSurahs(reciter: Reciter): List<Int> {
        val downloads = recitationRepository.downloads(reciter.id).first()
        return downloads.filterValues { it == DownloadState.Ready }.keys.sorted()
    }

    private fun folder(id: String, title: String): MediaItem = item(
        id,
        MediaMetadata.Builder().setTitle(title).setIsBrowsable(true).setIsPlayable(false),
    )

    private fun surah(number: Int, reciter: Reciter): MediaItem =
        item(number.toString(), playable(resources.surahName(number), reciter, resources))

    private fun phrase(
        phrase: Phrase,
        reciter: Reciter,
        resources: Resources,
        isListening: Boolean,
    ): MediaItem {
        val surahName = resources.surahName(phrase.surah)
        val verse = phrase.verses.last
        val title = when (verse) {
            0 -> surahName // The basmala
            else -> resources.getString(R.string.surah_and_verse, surahName, verse)
        }
        return MediaItem.Builder()
            .setMediaId(phrase.id)
            .setPhrase(phrase, playable(title, reciter, resources).build(), isListening)
            .build()
    }

    private fun playable(title: String, reciter: Reciter, resources: Resources) =
        MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(resources.getString(reciter.name))
            .setIsBrowsable(false)
            .setIsPlayable(true)

    private fun item(id: String, metadata: MediaMetadata.Builder): MediaItem =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata.build()).build()
}

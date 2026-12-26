package app.isma.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * What the user practises in a surah.
 *
 * @property reachedVerse the verse to continue with, or null to begin. Verse 0 is the basmala.
 * @property reachedPhrase the index of the phrase to continue with, or null if another reciter
 * recited it. He pauses at other places, so then only the verse is known.
 */
data class Practice(
    val verses: IntRange,
    val reachedVerse: Int? = null,
    val reachedPhrase: Int? = null,
)

/**
 * How often the user practises.
 *
 * @property partRounds how often each part is practised, in a verse that the sheikh recites in parts.
 * @property verseRounds how often each verse is practised, with all its parts, or [WITHOUT_END].
 * @property rangeRounds how often all the chosen verses are practised, or [WITHOUT_END].
 */
data class Repetition(
    val partRounds: Int = 1,
    val verseRounds: Int = 3,
    val rangeRounds: Int = 1,
) {
    companion object {
        const val WITHOUT_END = Int.MAX_VALUE
    }
}

/** Remembers the user's choices, and the one place in the Quran that they reached. */
class PracticeRepository(private val dataStore: DataStore<Preferences>) {
    private val preferences: Flow<Preferences> = dataStore.data.catch { cause ->
        if (cause is IOException) emit(emptyPreferences()) else throw cause
    }

    val reciter: Flow<Reciter> = preferences.map { reciter(it[reciterKey]) }.distinctUntilChanged()

    /** The surah that was practised last, or null before the first practice. */
    val lastSurah: Flow<Int?> = preferences.map { it[lastSurahKey] }.distinctUntilChanged()

    /** Whether the user only listens, without a silence to recite in. */
    val isListening: Flow<Boolean> =
        preferences.map { it[listeningKey] ?: false }.distinctUntilChanged()

    /** Whether a surah starts again at its end while the user only listens. */
    val repeatsSurah: Flow<Boolean> =
        preferences.map { it[repeatsSurahKey] ?: false }.distinctUntilChanged()

    val repetition: Flow<Repetition> = preferences.map {
        val default = Repetition()
        Repetition(
            partRounds = it[partRoundsKey] ?: default.partRounds,
            verseRounds = it[verseRoundsKey] ?: default.verseRounds,
            rangeRounds = it[rangeRoundsKey] ?: default.rangeRounds,
        )
    }.distinctUntilChanged()

    /** The verse that the user reached in the last surah. Verse 0 is the basmala. */
    val reachedVerse: Flow<Int> = preferences.map { it[reachedVerseKey] ?: 0 }.distinctUntilChanged()

    /**
     * The practice of a surah, which is the whole surah until the user chooses verses. Only the
     * last surah has a place and chosen verses. Any other one starts from the beginning.
     */
    fun practice(reciter: String, surah: Surah): Flow<Practice> = preferences.map {
        val wholeSurah = 1..surah.verseCount
        if (it[lastSurahKey] != surah.number) return@map Practice(wholeSurah)
        Practice(
            verses = (it[firstVerseKey] ?: wholeSurah.first)..(it[lastVerseKey] ?: wholeSurah.last),
            reachedVerse = it[reachedVerseKey],
            reachedPhrase = it[reachedPhraseKey].takeIf { _ -> it[reachedReciterKey] == reciter },
        )
    }.distinctUntilChanged()

    /** Listening goes on at the same place, but always in the whole surah. */
    fun listening(reciter: String, surah: Surah): Flow<Practice> =
        practice(reciter, surah).map { it.copy(verses = 1..surah.verseCount) }

    suspend fun setReciter(reciter: Reciter) {
        save { it[reciterKey] = reciter.id }
    }

    /** Also forgets the place, so the practice starts with the first of these verses. */
    suspend fun setVerses(surah: Int, verses: IntRange) {
        save {
            it[lastSurahKey] = surah
            it[firstVerseKey] = verses.first
            it[lastVerseKey] = verses.last
            it -= reachedVerseKey
            it -= reachedPhraseKey
        }
    }

    /** Replaces the last place. In another surah, the user hasn't chosen any verses yet. */
    suspend fun setReachedPhrase(phrase: Phrase) {
        save {
            if (it[lastSurahKey] != phrase.surah) {
                it -= firstVerseKey
                it -= lastVerseKey
            }
            it[lastSurahKey] = phrase.surah
            it[reachedVerseKey] = phrase.verses.last
            it[reachedPhraseKey] = phrase.index
            it[reachedReciterKey] = phrase.reciter
        }
    }

    suspend fun setListening(isListening: Boolean) {
        save { it[listeningKey] = isListening }
    }

    suspend fun setRepeatsSurah(repeatsSurah: Boolean) {
        save { it[repeatsSurahKey] = repeatsSurah }
    }

    suspend fun setRepetition(repetition: Repetition) {
        save {
            it[partRoundsKey] = repetition.partRounds
            it[verseRoundsKey] = repetition.verseRounds
            it[rangeRoundsKey] = repetition.rangeRounds
        }
    }

    /** Without free storage, the choice is lost, but the recitation goes on. */
    private suspend fun save(change: (MutablePreferences) -> Unit) {
        try {
            dataStore.edit { change(it) }
        } catch (_: IOException) {
            // There is nothing that the user could do about it here
        }
    }

    private companion object {
        val reciterKey = stringPreferencesKey("reciter")
        val lastSurahKey = intPreferencesKey("last_surah")
        val firstVerseKey = intPreferencesKey("first_verse")
        val lastVerseKey = intPreferencesKey("last_verse")
        val reachedVerseKey = intPreferencesKey("reached_verse")
        val reachedPhraseKey = intPreferencesKey("reached_phrase")
        val reachedReciterKey = stringPreferencesKey("reached_reciter")
        val listeningKey = booleanPreferencesKey("listening")
        val repeatsSurahKey = booleanPreferencesKey("repeats_surah")
        val partRoundsKey = intPreferencesKey("part_rounds")
        val verseRoundsKey = intPreferencesKey("verse_rounds")
        val rangeRoundsKey = intPreferencesKey("range_rounds")
    }
}

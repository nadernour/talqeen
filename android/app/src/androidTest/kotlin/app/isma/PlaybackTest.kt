package app.isma

import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import app.isma.data.Practice
import app.isma.data.Repetition
import app.isma.data.Surah
import app.isma.playback.PlayerState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Rule

/** The tones last 0.6 s, except for the second phrase of verse 2, which lasts 1.2 s. */
class PlaybackTest {
    @get:Rule
    val freshApp = FreshAppRule()

    private val player = testApp.container.practicePlayer
    private val practice = testApp.container.practiceRepository
    private lateinit var app: ActivityScenario<MainActivity>

    @BeforeTest
    fun openApp() {
        runBlocking {
            downloadTestSurah()
        }
        app = ActivityScenario.launch(MainActivity::class.java)
    }

    @AfterTest
    fun closeApp() = app.close()

    @Test
    fun everyPhraseIsFollowedByTheUsersTurn() = practise { states, turns ->
        val seconds = playToTheEnd(states, turns, upTo = 10.0)
        val end = states.first()

        assertEquals(bothTurns("0/1", "1/1", "2/1", "3/1", "4/1") + "0/1 listen", turns.toList())
        assertEquals(0, end.phrase.index)
        assertTrue(seconds in 7.0..10.0, "All turns took $seconds seconds instead of 7.2")
    }

    @Test
    fun verseIsRepeatedWithAllItsParts() = practise { states, turns ->
        practice.setRepetition(Repetition(verseRounds = 2))

        val seconds = playToTheEnd(states, turns, upTo = 17.0)

        // The basmala before a surah isn't a verse, so it is recited once
        val expected = bothTurns(
            "0/1", "1/1", "1/2", "2/1", "3/1", "2/2", "3/2", "4/1", "4/2",
        )
        assertEquals(expected + "0/1 listen", turns.toList())
        assertTrue(seconds in 12.4..17.0, "All turns took $seconds seconds instead of 13.2")
    }

    @Test
    fun verseIsRepeatedUntilTheUserGoesOn() = practise { states, turns ->
        practice.setRepetition(Repetition(verseRounds = Repetition.WITHOUT_END))
        turns.clear()

        player.playOrPause()
        states.first { it.round == 3 && it.phrase.index == 1 }
        // The basmala is heard once, and then the first verse again and again
        assertEquals(bothTurns("0/1", "1/1", "1/2") + "1/3 listen", turns.dropWhile { it != "0/1 listen" })
        assertTrue(states.first().isPlaying)

        player.nextPhrase()
        states.first { it.round == 2 && it.phrase.index == 3 }
        turns.clear()
        states.first { it.round == 3 && it.phrase.index == 2 }
        assertTrue(turns.none { it.startsWith("4/") }, "The next verse began: $turns")

        player.nextPhrase()
        states.first { it.phrase.index == 3 }
        player.nextPhrase()
        states.first { it.round == 2 && it.phrase.index == 4 && it.isPlaying }
    }

    @Test
    fun partIsRepeatedAlone() = practise { states, turns ->
        practice.setRepetition(Repetition(partRounds = 2, verseRounds = 1))
        practice.setVerses(TEST_SURAH, 2..2)
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 2 }

        playToTheEnd(states, turns, upTo = 10.0)

        val expected = bothTurns("2/1", "2/2", "3/1", "3/2")
        assertEquals(expected + "2/1 listen", turns.toList())
    }

    @Test
    fun partsAreRepeatedAndThenTheWholeVerse() = practise { states, turns ->
        practice.setRepetition(Repetition(partRounds = 2, verseRounds = 2))
        practice.setVerses(TEST_SURAH, 2..3)
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 2 }

        playToTheEnd(states, turns, upTo = 20.0)

        val verse = bothTurns("2/1", "2/2", "3/1", "3/2")
        // The next verse has only one part, so it follows the number of the verses
        assertEquals(verse + verse + bothTurns("4/1", "4/2") + "2/1 listen", turns.toList())
    }

    @Test
    fun chosenVersesAreRepeatedTogether() = practise { states, turns ->
        practice.setRepetition(Repetition(verseRounds = 1, rangeRounds = 2))
        practice.setVerses(TEST_SURAH, 2..3)
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 2 }
        val rangeRounds = mutableSetOf<Int>()

        coroutineScope {
            val observing = launch { states.collect { rangeRounds += it.rangeRound } }
            playToTheEnd(states, turns, upTo = 14.0)
            observing.cancel()
        }

        val once = bothTurns("2/1", "3/1", "4/1")
        assertEquals(once + once + "2/1 listen", turns.toList())
        assertEquals(setOf(1, 2), rangeRounds)
    }

    @Test
    fun wholeSurahIsRepeatedBeforeTheNextOne() = practise { states, turns ->
        downloadTestSurah(NEXT_SURAH)
        practice.setRepetition(Repetition(verseRounds = 1, rangeRounds = 2))
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 0 }
        turns.clear()

        player.playOrPause()
        val next = states.first { it.phrase.surah == NEXT_SURAH }

        assertEquals(1, next.rangeRound)
        assertEquals(2, turns.count { it == "4/1 recite" })
    }

    @Test
    fun bothModesGoOnAtTheSamePlace() = practise { states, _ ->
        practice.setVerses(TEST_SURAH, 2..3)
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 2 }
        player.goToVerse(3)
        practice.reachedVerse.first { it == 3 }

        practice.setListening(true)
        player.reload(TEST_SURAH)
        assertEquals(4, states.first { it.isListening }.phrase.index)
        practice.setListening(false)
        player.reload(TEST_SURAH)
        assertEquals(4, states.first { !it.isListening }.phrase.index)

        // Listening isn't limited to the chosen verses, and practising returns to the first of them
        practice.setListening(true)
        player.reload(TEST_SURAH)
        states.first { it.isListening }
        player.goToVerse(1)
        practice.reachedVerse.first { it == 1 }
        practice.setListening(false)
        player.reload(TEST_SURAH)
        assertEquals(2, states.first { !it.isListening }.phrase.index)
        assertEquals(2..3, practice.practice(testReciter.id, testSurah).first().verses)
    }

    @Test
    fun anotherSurahReplacesThePlace() = practise { states, _ ->
        downloadTestSurah(NEXT_SURAH)
        player.goToVerse(3)
        practice.reachedVerse.first { it == 3 }

        player.open(testReciter.id, NEXT_SURAH)
        states.first { it.phrase.surah == NEXT_SURAH }
        practice.lastSurah.first { it == NEXT_SURAH }
        player.open(testReciter.id, TEST_SURAH)

        assertEquals(0, states.first { it.phrase.surah == TEST_SURAH }.phrase.index)
    }

    @Test
    fun surahIsHeardAgainUntilThatIsSwitchedOff() = practise { states, turns ->
        downloadTestSurah(NEXT_SURAH)
        practice.setRepeatsSurah(true)
        practice.setListening(true)
        player.reload(TEST_SURAH)
        states.first { it.isListening }
        turns.clear()

        player.playOrPause()
        repeat(2) {
            states.first { it.phrase.index == 4 }
            val again = states.first { it.phrase.index != 4 }
            assertEquals(TEST_SURAH to 0, again.phrase.surah to again.phrase.index)
            assertTrue(again.isPlaying)
        }
        practice.setRepeatsSurah(false)

        states.first { it.phrase.surah == NEXT_SURAH && it.isPlaying }
        val once = listOf(0, 1, 2, 3, 4).map { "$it/1 listen" }
        assertEquals(once + once + once, turns.take(15))
    }

    @Test
    fun singlePhraseStartsAgainWithTheFirstRound() = practise { states, turns ->
        practice.setRepetition(Repetition(verseRounds = 2))
        practice.setVerses(TEST_SURAH, 3..3)
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 4 }
        turns.clear()

        player.playOrPause()
        states.first { it.isPlaying }
        states.first { !it.isPlaying }

        val expected = listOf("4/1 listen", "4/1 recite", "4/2 listen", "4/2 recite", "4/1 listen")
        assertEquals(expected, turns)
    }

    @Test
    fun practiceContinuesWithTheReachedPhrase() = practise { states, _ ->
        player.nextPhrase()
        states.first { it.phrase.index == 1 }
        player.nextPhrase()
        states.first { it.phrase.index == 2 }
        practice.practice(testReciter.id, testSurah).first { it.reachedPhrase == 2 }

        player.reload(TEST_SURAH)

        assertEquals(2, states.first { it.phrase.index != 0 }.phrase.index)
        assertEquals(TEST_SURAH, practice.lastSurah.first())
    }

    @Test
    fun previousStartsThePhraseAgainAndThenGoesBack() = practise { states, _ ->
        repeat(3) { index ->
            player.nextPhrase()
            states.first { it.phrase.index == index + 1 }
        }
        player.playOrPause()
        states.first { it.positionMs > 2_000 }

        player.previousPhrase()

        val repeated = states.first { it.positionMs < 1_000 }
        assertEquals(3, repeated.phrase.index)
        assertTrue(repeated.isPlaying)

        player.previousPhrase()
        assertTrue(states.first { it.phrase.index == 2 }.isPlaying)
    }

    @Test
    fun listeningHasNoTurnsAndNoRounds() = practise { states, turns ->
        practice.setListening(true)
        player.reload(TEST_SURAH)
        states.first { it.isListening }

        val seconds = playToTheEnd(states, turns, upTo = 8.2)

        val expected = listOf(0, 1, 2, 3, 4, 0).map { "$it/1 listen" }
        assertEquals(expected, turns)
        assertTrue(seconds in 6.0..8.2, "Listening took $seconds seconds instead of 6.2")
    }

    @Test
    fun modeIsSwitchedWhileThePhrasePlays() = practise { states, _ ->
        player.playOrPause()
        states.first { it.isPlaying }

        practice.setListening(true)
        player.reload(TEST_SURAH, keepPlaying = true)

        states.first { it.phrase.index == 1 && it.isListening && it.isPlaying }
    }

    @Test
    fun practiceGoesOnToTheNextSurah() = goesOnToTheNextSurah(isListening = false)

    @Test
    fun listeningGoesOnToTheNextSurah() = goesOnToTheNextSurah(isListening = true)

    private fun goesOnToTheNextSurah(isListening: Boolean) = practise { states, _ ->
        downloadTestSurah(NEXT_SURAH)
        practice.setListening(isListening)
        player.reload(TEST_SURAH)
        states.first { it.isListening == isListening && it.phrase.index == 0 }

        player.playOrPause()
        val next = states.first { it.phrase.surah == NEXT_SURAH }
        assertEquals(0, next.phrase.index)
        assertEquals(isListening, next.isListening)
        states.first { it.phrase.surah == NEXT_SURAH && it.phrase.index == 1 && it.isPlaying }
        practice.lastSurah.first { it == NEXT_SURAH }
        // The finished surah starts again the next time
        assertEquals(Practice(1..testSurah.verseCount), practice.practice(testReciter.id, testSurah).first())

        // There is no surah after it, so it ends and returns to its own beginning
        val end = states.first { !it.isPlaying }
        assertEquals(NEXT_SURAH, end.phrase.surah)
        assertEquals(0, end.phrase.index)
    }

    @Test
    fun missingSurahDoesNotBreakThePlayer() = practise { states, _ ->
        player.reload(NEXT_SURAH)
        player.state.first { it == null }

        player.reload(TEST_SURAH)
        player.state.first { it != null }
        player.playOrPause()

        states.first { it.phrase.index == 1 && it.isPlaying }
    }

    @Test
    fun damagedSurahIsSkipped() = practise { states, _ ->
        downloadTestSurah(NEXT_SURAH)
        soundOfTestSurah.writeText("This is no sound")
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 0 }

        player.playOrPause()

        states.first { it.phrase.surah == NEXT_SURAH && it.isPlaying && it.positionMs > 0 }
    }

    @Test
    fun surahWithoutItsSoundEnds() = practise { states, _ ->
        player.nextPhrase()
        states.first { it.phrase.index == 1 }
        soundOfTestSurah.writeText("This is no sound")
        player.reload(TEST_SURAH)
        player.playOrPause()

        assertEquals(TEST_SURAH, states.first { !it.isPlaying && it.phrase.index == 0 }.phrase.surah)
    }

    @Test
    fun chosenVersesDoNotGoOnToTheNextSurah() = practise { states, _ ->
        downloadTestSurah(NEXT_SURAH)
        practice.setVerses(TEST_SURAH, 3..3)
        player.reload(TEST_SURAH)
        states.first { it.phrase.index == 4 }

        player.playOrPause()
        states.first { it.isPlaying }
        assertEquals(TEST_SURAH, states.first { !it.isPlaying }.phrase.surah)
    }

    private val soundOfTestSurah
        get() = testApp.noBackupFilesDir.resolve("recitation/${testReciter.id}/$TEST_SURAH/sound.opus")

    private fun bothTurns(vararg rounds: String): List<String> =
        rounds.flatMap { listOf("$it listen", "$it recite") }

    /**
     * Returns how many seconds it takes to play everything.
     *
     * The sound of an emulator sometimes gets stuck for a few seconds, so it plays again when that is more
     * than [upTo]. A pause that the app makes itself is there every time.
     */
    private suspend fun playToTheEnd(
        states: Flow<PlayerState>,
        turns: MutableList<String>,
        upTo: Double,
    ): Double {
        var seconds = Double.MAX_VALUE
        repeat(3) {
            if (seconds <= upTo) return seconds
            turns.clear()
            val start = SystemClock.elapsedRealtime()
            player.playOrPause()
            states.first { it.isPlaying }
            states.first { !it.isPlaying }
            seconds = (SystemClock.elapsedRealtime() - start) / 1000.0
        }
        return seconds
    }

    /** Opens the test surah and runs [test] with the states of the player and all turns so far. */
    private fun practise(
        test: suspend (Flow<PlayerState>, turns: MutableList<String>) -> Unit,
    ) = runBlocking {
        withContext(Dispatchers.Main) {
            withTimeout(70_000) {
                val states = MutableStateFlow<PlayerState?>(null)
                val turns = mutableListOf<String>()
                val observing = launch {
                    player.state.filterNotNull().collect { state ->
                        val turn = if (state.isUsersTurn) "recite" else "listen"
                        val description = "${state.phrase.index}/${state.round} $turn"
                        // A stuck emulator corrects the position, maybe to just before the user's turn.
                        // When a phrase really plays again, it also passes its first half.
                        val isCorrection = turns.lastOrNull() == description.replace("listen", "recite") &&
                            !state.isUsersTurn && state.positionMs > state.phrase.recitedMs / 2
                        if (turns.lastOrNull() != description && !isCorrection) turns += description
                        states.value = state
                    }
                }
                player.reload(TEST_SURAH)
                states.filterNotNull().first()
                turns.clear()
                test(states.filterNotNull(), turns)
                if (states.value?.isPlaying == true) player.playOrPause()
                observing.cancel()
            }
        }
    }

    private companion object {
        val testSurah = Surah(TEST_SURAH, verseCount = 3, downloadBytes = 0)
    }
}

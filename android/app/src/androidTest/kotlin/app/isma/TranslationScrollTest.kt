package app.isma

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.dp
import app.isma.data.Phrase
import app.isma.data.SurahText
import app.isma.playback.PlayerState
import app.isma.ui.IsmaTheme
import app.isma.ui.QURAN_TEXT_TAG
import app.isma.ui.QuranTextView
import java.io.File
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Rule

private const val RECITED_MS = 10_000L

/** The translation of the longest verse follows the recitation, and never jumps back. */
class TranslationScrollTest {
    @get:Rule
    val compose = createComposeRule()

    private lateinit var text: SurahText
    private lateinit var parts: List<Phrase>
    private var player by mutableStateOf<PlayerState?>(null)

    @BeforeTest
    fun showLongestVerse() {
        text = runBlocking { testApp.container.quranText.surah(testReciter.id, 2) }
        val lines = testApp.assets.open("words/${testReciter.id}/002.txt").bufferedReader().readLines()
        parts = lines.withIndex().filter { it.value.startsWith("282 ") }
            .map { Phrase(testReciter.id, 2, it.index, 282..282, 1, 2, 0, RECITED_MS, RECITED_MS, File("")) }
        player = PlayerState(parts.first())
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.Locales(LocaleList("en"))) {
                IsmaTheme { player?.let { QuranTextView(text, it, Modifier.size(360.dp, 250.dp)) } }
            }
        }
    }

    @Test
    fun textFollowsWithoutJumpingBack() {
        assertTrue(parts.size > 10)
        val places = parts.flatMap { part ->
            val recited = (0..RECITED_MS step RECITED_MS / 5).map { place(part, it - it / RECITED_MS) }
            // It stands still while the user recites
            val turn = listOf(1.0, 1.5, 1.9).map { place(part, (RECITED_MS * it).toLong()) }
            assertEquals(1, turn.distinct().size)
            recited + turn
        }
        assertEquals(places.sorted(), places)
        assertEquals(0f, places.first())
        assertEquals(axis().maxValue(), places.last())
        // No step is larger than what can be read meanwhile
        val steps = places.zipWithNext { a, b -> b - a }
        assertTrue(steps.max() < axis().maxValue() / 10, "It moves by ${steps.max()} at once")
    }

    @Test
    fun textStaysWhereTheUserMovesItForAMoment() {
        val followed = place(parts[parts.size / 2], 0)
        compose.onNode(hasTestTag(QURAN_TEXT_TAG)).performTouchInput { swipeDown() }
        compose.waitForIdle()
        val moved = axis().value()
        assertTrue(moved < followed)

        assertEquals(moved, place(parts[parts.size / 2], 2_000))

        compose.mainClock.advanceTimeBy(5_500)
        assertTrue(place(parts[parts.size / 2], 2_200) >= followed)
    }

    /** Lets the sheikh reach this place, and returns how far the text has moved. */
    private fun place(part: Phrase, positionMs: Long): Float {
        player = PlayerState(part, positionMs = positionMs, isPlaying = true)
        compose.waitForIdle()
        return axis().value()
    }

    private fun axis() = compose.onNode(hasTestTag(QURAN_TEXT_TAG)).fetchSemanticsNode()
        .config[SemanticsProperties.VerticalScrollAxisRange]
}

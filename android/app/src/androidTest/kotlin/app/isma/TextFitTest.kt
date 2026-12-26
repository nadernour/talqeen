package app.isma

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import app.isma.data.Phrase
import app.isma.data.Repetition
import app.isma.data.Surah
import app.isma.data.SurahText
import app.isma.data.reciters
import app.isma.playback.PlayerState
import app.isma.ui.ArabicStyle
import app.isma.ui.IsmaTheme
import app.isma.ui.PracticeScreen
import app.isma.ui.PracticeUiState
import app.isma.ui.QURAN_AREA_TAG
import app.isma.ui.QURAN_TEXT_TAG
import app.isma.ui.SmallestArabic
import app.isma.ui.withStopMarksBesideTheirWords
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Rule

/** So many of the longest phrases are really shown. The others are only measured. */
private const val SHOWN_PHRASES = 15

/** Checks that long verses don't cover the buttons, and are never cut off. */
class TextFitTest {
    @get:Rule
    val compose = createComposeRule()

    private class Shown(val phrase: Phrase, val surah: SurahText, val arabic: String)

    private var shown by mutableStateOf<Shown?>(null)
    private lateinit var measurer: TextMeasurer
    private lateinit var density: Density

    @Test
    fun smallPhone() = check(DpSize(360.dp, 640.dp), fontScale = 1f, "ar")

    @Test
    fun smallPhoneWithLargeLetters() = check(DpSize(360.dp, 640.dp), fontScale = 1.3f, "ar")

    @Test
    fun largePhone() = check(DpSize(412.dp, 915.dp), fontScale = 1f, "ar")

    @Test
    fun phoneHeldSideways() = check(DpSize(800.dp, 360.dp), fontScale = 1f, "ar")

    @Test
    fun largePhoneHeldSideways() = check(DpSize(915.dp, 412.dp), fontScale = 1f, "ar")

    @Test
    fun translationOnSmallPhone() = check(DpSize(360.dp, 640.dp), fontScale = 1f, "en")

    @Test
    fun translationOnSmallPhoneWithLargeLetters() = check(DpSize(360.dp, 640.dp), fontScale = 1.3f, "en")

    @Test
    fun translationOnPhoneHeldSideways() = check(DpSize(800.dp, 360.dp), fontScale = 1f, "en")

    private fun check(size: DpSize, fontScale: Float, language: String) {
        compose.setContent {
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.ForcedSize(size) then
                    DeviceConfigurationOverride.FontScale(fontScale) then
                    DeviceConfigurationOverride.Locales(LocaleList(language)),
            ) {
                measurer = rememberTextMeasurer(cacheSize = 0)
                density = LocalDensity.current
                val bars = systemBars(density, isSideways = size.width > size.height)
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(bars)) {
                    IsmaTheme { shown?.let { Practice(it) } }
                }
            }
        }
        val phrases = longestFirst(allPhrases())
        val buttons = phrases.take(SHOWN_PHRASES).map { phrase ->
            shown = phrase
            compose.waitForIdle()
            checkScreen(phrase.phrase.id)
        }
        // The switch has two buttons, the player three, and there are two boxes and the way back
        assertEquals(setOf(8), buttons.toSet())
        if (language == "ar") checkThatAllFit(phrases)
    }

    /** A phone that is held sideways has lower bars. */
    private fun systemBars(density: Density, isSideways: Boolean): WindowInsetsCompat {
        fun pixels(dp: Int) = (dp * density.density).toInt()
        return WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, pixels(24), 0, 0))
            .setInsets(
                WindowInsetsCompat.Type.navigationBars(),
                Insets.of(0, 0, 0, pixels(if (isSideways) 24 else 48)),
            )
            .build()
    }

    @Composable
    private fun Practice(shown: Shown) {
        val phrase = shown.phrase
        PracticeScreen(
            surah = Surah(phrase.surah, shown.surah.verses.lastIndex, 0),
            uiState = PracticeUiState(
                verses = 1..shown.surah.verses.lastIndex,
                isListening = false,
                repetition = Repetition(),
                player = PlayerState(phrase),
                text = shown.surah,
            ),
            onBack = {},
            onPlayOrPause = {},
            onPreviousPhrase = {},
            onNextPhrase = {},
            onListeningChange = {},
            onVersesChange = {},
            onRepetitionChange = {},
            onGoToVerse = {},
            onRepeatsSurahChange = {},
        )
    }

    /** Returns the number of buttons that are completely on the screen, and don't touch the text. */
    private fun checkScreen(name: String): Int {
        val screen = compose.onAllNodes(isRoot()).onLast().fetchSemanticsNode().boundsInRoot
        val text = compose.onNode(hasTestTag(QURAN_TEXT_TAG)).fetchSemanticsNode()
        val area = compose.onNode(hasTestTag(QURAN_AREA_TAG)).fetchSemanticsNode()
        assertTrue(text.size.height <= area.size.height, "$name is higher than its place")
        assertTrue(area.size.height > with(density) { 100.dp.toPx() }, "$name has no room")
        val isButton = hasClickAction()
        return compose.onAllNodes(isButton).fetchSemanticsNodes().count { button ->
            val place = button.boundsInRoot
            assertTrue(place.height >= with(density) { 40.dp.toPx() }, "A button is cut off at $name")
            assertTrue(!place.overlaps(area.boundsInRoot), "The text of $name covers a button")
            place.bottom <= screen.bottom && place.top >= screen.top
        }
    }

    /** Even the smallest letters must have room, because the Arabic text can't be scrolled. */
    private fun checkThatAllFit(phrases: List<Shown>) {
        val area = compose.onNode(hasTestTag(QURAN_AREA_TAG)).fetchSemanticsNode().size
        val style = ArabicStyle.copy(fontSize = with(density) { SmallestArabic.toSp() })
        val tooLong = phrases.filter { phrase ->
            val layout = measurer.measure(withStopMarksBesideTheirWords(phrase.arabic), style, constraints = Constraints(maxWidth = area.width))
            layout.size.height > area.height || layout.hasVisualOverflow
        }
        assertEquals(emptyList(), tooLong.map { "${it.phrase.id} ${it.phrase.verses}" })
    }

    private fun longestFirst(phrases: List<Shown>) =
        phrases.distinctBy { it.arabic }.sortedByDescending { it.arabic.length }

    /** The words of every phrase come with the app, so this needs no downloads. */
    private fun allPhrases(): List<Shown> = runBlocking {
        reciters.flatMap { reciter ->
            (1..114).flatMap { number ->
                val surah = testApp.container.quranText.surah(reciter.id, number)
                val file = "words/${reciter.id}/${number.toString().padStart(3, '0')}.txt"
                testApp.assets.open(file).bufferedReader().readLines().mapIndexed { index, line ->
                    val verses = line.split(" ").map(String::toInt).let { it[0]..it[2] }
                    val phrase = Phrase(reciter.id, number, index, verses, 1, 2, 0, 10_000, 11_000, File(""))
                    Shown(phrase, surah, surah.arabic(phrase))
                }
            }
        }
    }
}

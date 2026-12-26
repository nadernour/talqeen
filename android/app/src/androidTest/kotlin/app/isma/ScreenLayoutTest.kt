package app.isma

import android.content.res.Configuration
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.Locales
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import app.isma.data.DownloadState
import app.isma.data.Phrase
import app.isma.data.Repetition
import app.isma.data.Surah
import app.isma.data.SurahText
import app.isma.data.reciters
import app.isma.data.surahs
import app.isma.playback.PlayerState
import app.isma.ui.IsmaTheme
import app.isma.ui.PracticeScreen
import app.isma.ui.PracticeUiState
import app.isma.ui.QURAN_AREA_TAG
import app.isma.ui.QURAN_TEXT_TAG
import app.isma.ui.SurahListScreen
import app.isma.ui.SurahListUiState
import app.isma.ui.SurahUiState
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule

/** For rounding. */
private const val TOLERANCE_DP = 1

private const val RECORDED_LAYOUT = "layout.txt"

private data class Look(
    val width: Int,
    val height: Int,
    val fontScale: Float,
    val language: String,
    val isListening: Boolean = false,
) {
    override fun toString() = "$width×$height, letters $fontScale, $language, ${if (isListening) "listen" else "memorize"}"
}

/** Checks the lesson with letters of every size: the normal ones never move, the largest ones fit. */
class ScreenLayoutTest {
    @get:Rule
    val compose = createComposeRule()

    private var look by mutableStateOf(Look(360, 640, 1f, "en"))
    private lateinit var density: Density
    private var isShowingList = false

    /** al-Baqarah 282 with a range of three digits has the longest texts. */
    private val phrase = Phrase(reciters.first().id, 2, 0, 282..282, 4, 17, 0, 10_000, 11_000, File(""))

    /**
     * Compares the place of everything on the screen with [RECORDED_LAYOUT]. If a change of the
     * screen is intended, the failure shows the new content of that file. The fonts of other
     * versions of Android have other sizes, so this runs only on the one where it was recorded.
     */
    @Test
    fun screenWithNormalLettersStaysAsItIs() {
        assumeTrue(Build.VERSION.SDK_INT == Build.VERSION_CODES.TIRAMISU)
        show()
        val looks = listOf(360 to 640, 412 to 915, 800 to 360, 915 to 412, 1000 to 700).flatMap { (width, height) ->
            listOf(1f, 1.15f, 1.3f).flatMap { scale ->
                listOf("en", "ar").flatMap { language ->
                    listOf(false, true).map { Look(width, height, scale, language, it) }
                }
            }
        }
        val now = looks.associate { look ->
            this.look = look
            compose.waitForIdle()
            look.toString() to places()
        }
        val recorded = readRecorded()
        val moved = now.filter { (look, places) -> !isSame(places, recorded[look].orEmpty()) }
        assertTrue(moved.isEmpty(), "Moved in ${moved.keys}. Now:\n${write(now)}")
    }

    @Test
    fun largestLettersOnTheSmallestScreen() = checkLargeLetters(320, 693, 2f)

    @Test
    fun largestLettersOnAShortScreen() = checkLargeLetters(320, 570, 2f, minRoom = 95)

    @Test
    fun largestLettersOnANormalScreen() = checkLargeLetters(360, 740, 2f)

    @Test
    fun largestLettersOnALargeScreen() = checkLargeLetters(412, 915, 2f)

    @Test
    fun largeLettersOnTheSmallestScreen() = checkLargeLetters(320, 640, 1.3f)

    @Test
    fun largerLettersOnANormalScreen() = checkLargeLetters(360, 740, 1.5f)

    @Test
    fun largestLettersOnAPhoneHeldSideways() = checkLargeLetters(740, 360, 2f)

    @Test
    fun largestLettersOnATablet() = checkLargeLetters(1000, 700, 2f)

    @Test
    fun wordsOfTheListAreNeverBroken() {
        isShowingList = true
        show()
        val sizes = listOf(Triple(320, 693, 2f), Triple(320, 640, 1.3f), Triple(360, 740, 1.5f), Triple(360, 740, 2f), Triple(412, 915, 2f))
        for ((width, height, scale) in sizes) for (language in listOf("en", "ar")) {
            look = Look(width, height, scale, language)
            compose.waitForIdle()
            checkNoWordIsBroken()
            for (first in listOf(20, 60, 100)) { // Other names, and numbers with three digits
                compose.onNode(hasScrollToIndexAction()).performScrollToIndex(first)
                checkNoWordIsBroken()
            }
        }
    }

    private fun checkLargeLetters(width: Int, height: Int, fontScale: Float, minRoom: Int = 130) {
        show()
        for (language in listOf("en", "ar")) for (isListening in listOf(false, true)) {
            look = Look(width, height, fontScale, language, isListening)
            compose.waitForIdle()
            checkVerseHasRoom(minRoom)
            checkPlayerIsVisible()
            checkNoWordIsBroken()
            checkEverythingCanBeReached()
        }
    }

    private fun checkVerseHasRoom(minRoom: Int) {
        val area = compose.onNode(hasTestTag(QURAN_AREA_TAG), useUnmergedTree = true).fetchSemanticsNode()
        val room = area.size.height / density.density
        assertTrue(room >= minRoom, "$look: the verse has only $room dp")
        val text = compose.onNode(hasTestTag(QURAN_TEXT_TAG), useUnmergedTree = true).fetchSemanticsNode()
        assertTrue(text.size.height > 0 && text.size.height <= area.size.height, "$look: the verse doesn't fit")
    }

    /** Without scrolling, and the whole buttons. */
    private fun checkPlayerIsVisible() {
        for (icon in listOf(R.string.previous_phrase, R.string.play, R.string.next_phrase)) {
            val name = inLanguage(icon)
            val button = compose.onNode(hasContentDescription(name) and hasClickAction()).fetchSemanticsNode()
            val place = dp(button.boundsInRoot)
            assertTrue(place.height >= 47 && place.width >= 47, "$look: $name is cut off: $place")
            assertTrue(place.top >= 0 && place.bottom <= look.height, "$look: $name is outside: $place")
        }
    }

    private fun checkNoWordIsBroken() {
        for (node in nodes()) {
            val layout = layout(node) ?: continue
            if (isQuran(node)) continue
            val text = layout.layoutInput.text.text
            val widest = (0..<layout.lineCount).maxOf { layout.getLineRight(it) - layout.getLineLeft(it) }
            assertTrue(widest <= node.size.width + 1, "$look: “$text” is cut off")
            for (line in 0..<layout.lineCount - 1) {
                val end = layout.getLineEnd(line)
                val isBetweenWords = text[end - 1] in " -\u00A0" || text[end].isWhitespace()
                assertTrue(isBetweenWords, "$look: “$text” is broken after “${text.take(end)}”")
            }
        }
    }

    private fun checkEverythingCanBeReached() {
        val boxes = if (look.isListening) {
            listOf(R.string.go_to_verse, R.string.repeat_surah)
        } else {
            listOf(R.string.practised_verses, R.string.repeat_each_verse)
        }
        for (box in boxes) {
            val node = compose.onNode(hasText(inLanguage(box)) and hasClickAction()).performScrollTo()
            val place = dp(node.fetchSemanticsNode().boundsInRoot)
            assertTrue(place.height >= 56 && place.bottom <= look.height, "$look: ${inLanguage(box)} is cut off: $place")
        }
    }

    private fun show() {
        val texts = listOf(2).associateWith { runBlocking { testApp.container.quranText.surah(reciters.first().id, it) } }
        compose.setContent {
            key(look) {
                val look = look
                DeviceConfigurationOverride(
                    DeviceConfigurationOverride.ForcedSize(DpSize(look.width.dp, look.height.dp)) then
                        DeviceConfigurationOverride.FontScale(look.fontScale) then
                        DeviceConfigurationOverride.Locales(LocaleList(look.language)),
                ) {
                    density = LocalDensity.current
                    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(systemBars())) {
                        IsmaTheme { if (isShowingList) SurahList() else Practice(texts.getValue(2)) }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun systemBars(): WindowInsetsCompat {
        fun pixels(dp: Int) = (dp * density.density).toInt()
        val bottom = if (look.width > look.height) 24 else 48
        return WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, pixels(24), 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, pixels(bottom)))
            .build()
    }

    /** Every state that a surah can have, and every sheikh's name fits as this longest one does. */
    @Composable
    private fun SurahList() {
        val states = listOf(
            DownloadState.Missing,
            DownloadState.Ready,
            DownloadState.Failed(),
            DownloadState.Failed(isStorageFull = true),
            DownloadState.Downloading(0.5f),
        )
        val surahs = testApp.resources.surahs(reciters.first())
        SurahListScreen(
            reciters = reciters,
            uiState = SurahListUiState(
                reciter = reciters.first(),
                surahs = surahs.mapIndexed { index, it -> SurahUiState(it, states[index % states.size]) },
                downloadOfAll = DownloadState.Failed(isStorageFull = true),
                lastSurah = 2,
                lastVerse = 282,
            ),
            openSurah = null,
            onReciterChange = {},
            onLanguageSwitch = {},
            onPlay = {},
            onPause = {},
            onDownload = {},
            onCancelDownload = {},
            onCancelDownloadOfAll = {},
            onDownloadAllAgain = {},
            onCloseFailedDownload = {},
            onManageDownloads = {},
        )
    }

    @Composable
    private fun Practice(text: SurahText) {
        PracticeScreen(
            surah = Surah(2, 286, 0),
            uiState = PracticeUiState(
                verses = 282..286,
                isListening = look.isListening,
                repetition = Repetition(),
                player = PlayerState(phrase, rounds = 3, hasNextPhrase = true, isListening = look.isListening),
                text = text,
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

    private fun inLanguage(id: Int): String {
        val configuration = Configuration(testApp.resources.configuration)
        configuration.setLocale(Locale.forLanguageTag(look.language))
        return testApp.createConfigurationContext(configuration).getString(id)
    }

    /** Everything with a text, a name or a tap. The verse itself only counts with its room. */
    private fun places(): Map<String, List<Int>> = nodes()
        .filter { !isQuran(it) }
        .mapNotNull { node ->
            val name = node.config.getOrNull(SemanticsProperties.TestTag)
                ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
                ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
                ?: return@mapNotNull null
            val place = dp(node.boundsInRoot)
            val size = layout(node)?.layoutInput?.style?.fontSize?.value ?: 0f
            name to listOf(place.left, place.top, place.right, place.bottom, size)
                .map { it.roundToInt() }
        }
        .toMap()

    private fun isQuran(node: SemanticsNode) =
        node.config.getOrNull(SemanticsProperties.TestTag) == QURAN_TEXT_TAG

    private fun nodes(): List<SemanticsNode> =
        compose.onAllNodes(hasText("", substring = true) or hasScrollAction() or isNamed, useUnmergedTree = true)
            .fetchSemanticsNodes()

    private val isNamed = SemanticsMatcher("has a name") {
        SemanticsProperties.ContentDescription in it.config || SemanticsProperties.TestTag in it.config
    }

    private fun layout(node: SemanticsNode): TextLayoutResult? {
        val layouts = mutableListOf<TextLayoutResult>()
        val isKnown = node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(layouts)
        return if (isKnown == true) layouts.firstOrNull() else null
    }

    private fun dp(place: Rect) = Rect(
        place.left / density.density,
        place.top / density.density,
        place.right / density.density,
        place.bottom / density.density,
    )

    private fun isSame(places: Map<String, List<Int>>, recorded: Map<String, List<Int>>) =
        places.keys == recorded.keys && places.all { (name, place) ->
            place.zip(recorded.getValue(name)).all { (one, other) -> abs(one - other) <= TOLERANCE_DP }
        }

    private fun write(looks: Map<String, Map<String, List<Int>>>) = looks.entries.joinToString("\n") { (look, places) ->
        "# $look\n" + places.entries.joinToString("\n") { (name, place) -> "${place.joinToString(" ")} $name" }
    }

    private fun readRecorded(): Map<String, Map<String, List<Int>>> {
        val text = InstrumentationRegistry.getInstrumentation().context.assets
            .open(RECORDED_LAYOUT).bufferedReader().readText()
        return text.split("# ").filter(String::isNotBlank).associate { block ->
            val lines = block.trim().lines()
            lines.first() to lines.drop(1).associate { line ->
                val parts = line.split(" ", limit = 6)
                parts[5] to parts.take(5).map(String::toInt)
            }
        }
    }
}

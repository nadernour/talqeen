package app.isma

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.annotation.StringRes
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.waitUntilDoesNotExist
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso
import app.isma.data.Reciter
import app.isma.data.Repetition
import app.isma.data.reciters
import app.isma.data.surahName
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Rule

@OptIn(ExperimentalTestApi::class)
class AppTest {
    @get:Rule(order = 0)
    val freshApp = FreshAppRule()

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    private val steps = Steps(compose)

    @Test
    fun surahIsDownloadedAndPractised() = with(steps) {
        openTestSurah()

        press(R.string.play)
        waitForText(R.string.your_turn)
        waitForText(R.string.verse, 2)
        press(R.string.pause)

        goBack()
        waitFor(downloadedSurah)
    }

    /** A large phone is as wide as a tablet then, but has no room for the list beside the practice. */
    @Test
    fun everythingFitsWhenHeldSideways() = with(steps) {
        openTestSurah()
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        compose.waitUntil(20_000) {
            var isSideways = false
            compose.activityRule.scenario.onActivity {
                isSideways = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            }
            isSideways && compose.onAllNodes(hasContentDescription(text(R.string.play))).fetchSemanticsNodes().isNotEmpty()
        }

        for (button in listOf(R.string.previous_phrase, R.string.play, R.string.next_phrase)) {
            val node = compose.onNodeWithContentDescription(text(button))
            node.assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
            val (shown, whole) = node.fetchSemanticsNode().let { it.boundsInRoot.width to it.size.width }
            assertEquals(whole.toFloat(), shown, absoluteTolerance = 1f, "${text(button)} is cut off")
        }
        for (name in listOf(R.string.practise, R.string.listen_only, R.string.whole_surah)) {
            val layouts = mutableListOf<TextLayoutResult>()
            val node = compose.onNodeWithText(text(name), useUnmergedTree = true).fetchSemanticsNode()
            assertEquals(true, node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts))
            // "Whole surah" may need two lines on a small phone, but no word may be cut
            val layout = layouts.single()
            val ends = (0..<layout.lineCount).map { layout.getLineEnd(it, visibleEnd = true) }
            val wordEnds = Regex("(?= |$)").findAll(text(name)).map { it.range.first }.toSet()
            assertEquals(emptyList(), ends - wordEnds, "${text(name)} is cut")
        }
    }

    @Test
    fun tappedSurahPlaysAndCanBeContinued() = with(steps) {
        openTestSurah()
        press(R.string.next_phrase)
        press(R.string.next_phrase)
        waitForText(R.string.verse, 2)
        goBack()

        // On a tablet the surah is still open, so there is nothing to continue
        val continueCard = hasText(text(R.string.continue_practice)) and hasText(text(R.string.verse, 2))
        if (isTablet()) {
            compose.onNode(continueCard).assertDoesNotExist()
        } else {
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(continueCard)
            compose.onNode(continueCard).performClick()
            waitFor(hasContentDescription(text(R.string.pause)))
            waitForText(R.string.verse, 2)
            press(R.string.pause)
            goBack()
        }

        scrollToTestSurah()
        compose.onNode(downloadedSurah).performClick()
        waitFor(hasContentDescription(text(R.string.pause)))
        press(R.string.pause)
    }

    @Test
    fun playingSurahIsPausedInTheList() = with(steps) {
        openTestSurah()
        press(R.string.play)
        waitFor(hasContentDescription(text(R.string.pause)))
        if (isTablet()) return@with // The lesson stays open there, with its own button
        goBack()

        // The card at the top and the row of the surah both have one
        val pause = hasContentDescription(text(R.string.pause)) and hasClickAction()
        compose.waitUntil(20_000) { compose.onAllNodes(pause).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(pause).onFirst().performClick()
        compose.waitUntil(20_000) { compose.onAllNodes(pause).fetchSemanticsNodes().isEmpty() }
        val state = runBlocking(Dispatchers.Main) { testApp.container.practicePlayer.state.first() }
        assertEquals(false, state?.isPlaying)
        // It paused without opening the lesson
        compose.onNode(hasContentDescription(text(R.string.back))).assertDoesNotExist()
    }

    @Test
    fun downloadIsRemovedWhileItPlays() = with(steps) {
        openTestSurah()
        press(R.string.play)
        waitFor(hasContentDescription(text(R.string.pause)))
        goBack()

        openDownloads()
        pressInDownloads(R.string.remove_all)
        waitForText(R.string.keep)
        compose.onNodeWithText(text(R.string.keep)).performClick()
        compose.waitForIdle()

        pressInDownloads(R.string.remove_all)
        confirm(R.string.remove)
        compose.waitUntilDoesNotExist(downloadsButton(R.string.remove_all), 20_000)
        assertFalse(testApp.noBackupFilesDir.resolve("recitation/${testReciter.id}/$TEST_SURAH").exists())
        // On a tablet the practice of the surah closes too
        compose.waitUntilDoesNotExist(hasContentDescription(text(R.string.pause)), 20_000)
        press(R.string.back)

        // It can be downloaded and practised again
        openTestSurah()
        press(R.string.play)
        waitForText(R.string.your_turn)
        press(R.string.pause)
    }

    @Test
    fun allSurahsAreDownloadedAndRemoved() = with(steps) {
        waitForText(testReciter.name)
        openDownloads()
        waitFor(downloadsButton(R.string.download_all))
        compose.onNode(downloadsButton(R.string.remove_all)).assertDoesNotExist()

        pressInDownloads(R.string.download_all)
        confirm(R.string.not_now)
        waitFor(downloadsButton(R.string.download_all))

        pressInDownloads(R.string.download_all)
        confirm(R.string.download)
        val folder = testApp.noBackupFilesDir.resolve("recitation/${testReciter.id}")
        compose.waitUntil(120_000) { folder.list().orEmpty().toSet() == (1..114).map(Int::toString).toSet() }
        compose.waitUntilDoesNotExist(downloadsButton(R.string.download_all), 20_000)
        waitFor(hasText(testApp.resources.getQuantityString(R.plurals.surah_count, 114, 114), substring = true))

        pressInDownloads(R.string.remove_all)
        confirm(R.string.remove)
        waitFor(downloadsButton(R.string.download_all))
        compose.waitUntilDoesNotExist(downloadsButton(R.string.remove_all), 20_000)
        assertEquals(emptyList(), folder.list().orEmpty().toList())
    }

    @Test
    fun stoppedDownloadOfAllIsShownInTheList() = with(steps) {
        fun failToDownloadAll() {
            testApp.server.troubles += Trouble.LARGER_THAN_THE_PHONE
            testApp.container.recitationRepository.downloadAll(testReciter.id)
            waitForText(R.string.download_stopped, 0, 114)
        }
        waitForText(testReciter.name)
        failToDownloadAll()
        waitForText(R.string.all_storage_full)

        press(R.string.close)
        compose.waitUntilDoesNotExist(hasText(text(R.string.download_stopped, 0, 114)), 20_000)

        failToDownloadAll()
        compose.onNodeWithText(text(R.string.try_again)).performClick()
        compose.waitUntilDoesNotExist(hasText(text(R.string.try_again)), 20_000)
        val folder = testApp.noBackupFilesDir.resolve("recitation/${testReciter.id}")
        compose.waitUntil(120_000) { folder.list().orEmpty().size == 114 }
    }

    @Test
    fun downloadsOfAnotherReciterAreRemovedAlone() = with(steps) {
        val other = reciters[1]
        runBlocking {
            downloadTestSurah()
            testApp.container.recitationRepository.download(other.id, TEST_SURAH)
        }
        // The app may have opened with this surah
        waitFor(hasContentDescription(text(R.string.menu)) or hasContentDescription(text(R.string.back)))
        goBack()
        openDownloads()
        pressInDownloads(R.string.remove_all, other)
        confirm(R.string.remove)
        compose.waitUntilDoesNotExist(downloadsButton(R.string.remove_all, other), 20_000)

        val folder = testApp.noBackupFilesDir.resolve("recitation")
        assertFalse(folder.resolve("${other.id}/$TEST_SURAH").exists())
        assertTrue(folder.resolve("${testReciter.id}/$TEST_SURAH").exists())
        assertEquals(testReciter, runBlocking { testApp.container.practiceRepository.reciter.first() })
    }

    @Test
    fun everyReciterHasHisOwnDownloads() = with(steps) {
        openTestSurah()
        press(R.string.play)
        waitFor(hasContentDescription(text(R.string.pause)))
        goBack()

        chooseReciter(from = testReciter, to = reciters[1])
        compose.waitUntilDoesNotExist(downloadedSurah, 20_000)
        val player = testApp.container.practicePlayer
        runBlocking(Dispatchers.Main) {
            withTimeout(20_000) { player.state.first { it?.isPlaying != true } }
        }
        downloadTestSurahFromList()
        val path = "/${reciters[1].release}/$TEST_SURAH.zip"
        assertEquals(path, testApp.server.requestedPaths.last())
        goBack()

        chooseReciter(from = reciters[1], to = testReciter)
        // Only a tablet has room to open the last surah beside the list
        if (isTablet()) {
            waitForText(R.string.practise)
        } else {
            scrollToTop() // The list stays where it was
            waitForText(R.string.continue_practice)
            compose.onNodeWithText(text(R.string.practise)).assertDoesNotExist()
        }
    }

    @Test
    fun appStartsWithTheListAndContinuesWhereTheUserLeftOff() = with(steps) {
        openTestSurah()
        press(R.string.next_phrase)
        press(R.string.next_phrase)
        waitForText(R.string.verse, 2)

        compose.activityRule.scenario.close()
        ActivityScenario.launch(MainActivity::class.java).use {
            waitForText(R.string.verse, 2)
            compose.onNodeWithContentDescription(text(R.string.pause)).assertDoesNotExist() // It waits for the user
            continueFromList()
            waitForText(R.string.verse, 2)
        }
    }

    @Test
    fun listeningAndItsPlaceAreKept() = with(steps) {
        openTestSurah()
        chooseMode(R.string.listen_only)
        waitForText(R.string.go_to_verse)
        compose.onNodeWithText(text(R.string.repeat_surah)).performClick()
        waitForText(R.string.on)
        compose.onNodeWithText(text(R.string.go_to_verse)).performClick()
        waitForText(R.string.number, 3)
        tapVerse(3)
        waitForText(R.string.verse, 3)

        compose.activityRule.scenario.close()
        ActivityScenario.launch(MainActivity::class.java).use {
            continueFromList()
            waitForText(R.string.go_to_verse)
            waitForText(R.string.verse, 3)
            waitForText(R.string.on)
        }
    }

    @Test
    fun modeIsSwitched() = with(steps) {
        openTestSurah()
        press(R.string.next_phrase)
        press(R.string.next_phrase)
        waitForText(R.string.verse, 2)

        // Listening goes on with the same verse
        chooseMode(R.string.listen_only)
        waitForText(R.string.go_to_verse)
        waitForText(R.string.verse, 2)
        compose.onNodeWithText(text(R.string.repeat_each_verse)).assertDoesNotExist()
        compose.onNodeWithText(text(R.string.go_to_verse)).performClick()
        waitForText(R.string.number, 3)
        tapVerse(3)
        waitForText(R.string.verse, 3)

        // And so does practising
        chooseMode(R.string.practise)
        waitForText(R.string.repeat_each_verse)
        waitForText(R.string.verse, 3)
    }

    @Test
    fun screenFollowsToTheNextSurah() = with(steps) {
        runBlocking { downloadTestSurah(NEXT_SURAH) }
        openTestSurah()
        chooseMode(R.string.listen_only)
        press(R.string.play)

        // The title, and on a tablet also the list, where it is the surah with the other title
        waitFor(hasText(testApp.resources.surahName(NEXT_SURAH)) and !hasClickAction())
        waitForText(R.string.verse, 1)
        press(R.string.pause)
    }

    @Test
    fun chosenVersesArePractised() = with(steps) {
        openTestSurah()

        compose.onNodeWithText(text(R.string.practised_verses)).performClick()
        waitForText(R.string.which_verses)
        tapVerse(3)
        tapVerse(3)
        // The box "From" corrects the first verse
        compose.onNode(hasText(text(R.string.from_verse))).performClick()
        tapVerse(2)
        compose.onNodeWithText(text(R.string.done)).performClick()

        waitForText(R.string.range, 2, 3)
        waitForText(R.string.verse, 2)
        waitForText(R.string.phrase, 1, 2)
    }

    @Test
    fun chosenVersesCountWithoutTheButtonDone() = with(steps) {
        openTestSurah()
        compose.onNodeWithText(text(R.string.practised_verses)).performClick()
        waitForText(R.string.which_verses)
        tapVerse(2)
        tapVerse(3)

        Espresso.pressBack()

        waitForText(R.string.range, 2, 3)
        waitForText(R.string.verse, 2)
    }

    @Test
    fun repetitionIsChosen() = with(steps) {
        openTestSurah()

        compose.onNodeWithText(text(R.string.repeat_each_verse)).performClick()
        val rangeName = text(R.string.whole_surah)
        waitForText(R.string.each_verse)
        repeat(2) { compose.onNodeWithContentDescription(text(R.string.more, text(R.string.each_verse))).performClick() }
        compose.onNodeWithContentDescription(text(R.string.less, text(R.string.each_verse))).performClick()
        repeat(10) { compose.onNodeWithContentDescription(text(R.string.more, rangeName)).performClick() }
        waitForText(R.string.without_end)
        compose.onNodeWithText(text(R.string.done)).performClick()

        waitFor(hasText(testApp.resources.getQuantityString(R.plurals.times, 2, 2)))
        val chosen = runBlocking { testApp.container.practiceRepository.repetition.first() }
        assertEquals(Repetition(partRounds = 1, verseRounds = 2, Repetition.WITHOUT_END), chosen)
    }

    @Test
    fun verseIsRepeatedWithoutEnd() = with(steps) {
        openTestSurah()
        compose.onNodeWithText(text(R.string.repeat_each_verse)).performClick()
        waitForText(R.string.each_verse)
        val more = compose.onNodeWithContentDescription(text(R.string.more, text(R.string.each_verse)))

        repeat(10) { more.performClick() }

        waitForText(R.string.without_end)
        waitForText(R.string.verse_without_end)
        more.assertIsNotEnabled()
        compose.onNodeWithText(text(R.string.done)).performClick()
        // The box in the lesson says it too, and there is no number to count to
        waitForText(R.string.without_end)
        val chosen = runBlocking { testApp.container.practiceRepository.repetition.first() }
        assertEquals(Repetition(verseRounds = Repetition.WITHOUT_END), chosen)
        compose.onNodeWithText("2147483647", substring = true).assertDoesNotExist()
    }

    /** The app has just started. A tablet shows the last surah beside the list, so nothing is to be done there. */
    private fun continueFromList() = with(steps) {
        if (isTablet()) return@with
        waitForText(R.string.continue_practice)
        compose.onNodeWithContentDescription(text(R.string.back)).assertDoesNotExist()
        compose.onNode(hasText(text(R.string.continue_practice))).performClick()
        waitFor(hasContentDescription(text(R.string.back)))
        waitFor(hasContentDescription(text(R.string.pause)))
        press(R.string.pause)
    }

    private fun downloadsButton(@StringRes button: Int, reciter: Reciter = testReciter) =
        hasContentDescription("${steps.text(button)}: ${steps.text(reciter.name)}")

    private fun pressInDownloads(@StringRes button: Int, reciter: Reciter = testReciter) {
        steps.waitFor(downloadsButton(button, reciter))
        compose.onNode(downloadsButton(button, reciter)).performClick()
    }

    private fun confirm(@StringRes button: Int) {
        val inDialog = hasText(steps.text(button)) and hasAnyAncestor(isDialog())
        steps.waitFor(inDialog)
        compose.onNode(inDialog).performClick()
    }
}

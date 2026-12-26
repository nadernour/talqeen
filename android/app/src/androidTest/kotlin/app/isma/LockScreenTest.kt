package app.isma

import android.app.Notification
import android.app.NotificationManager
import android.media.AudioManager
import android.os.PowerManager
import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import app.isma.data.Repetition
import app.isma.playback.PlayerState
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.fail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Rule

/**
 * Practises while the screen is off.
 *
 * The lock screen draws its controls from the notification that is checked here. Its buttons use the
 * same media session as the keys of a headset, which are pressed here.
 */
class LockScreenTest {
    @get:Rule
    val freshApp = FreshAppRule()

    private val player = testApp.container.practicePlayer
    private val practice = testApp.container.practiceRepository
    private lateinit var app: ActivityScenario<MainActivity>

    @BeforeTest
    fun openApp() {
        runBlocking {
            downloadTestSurah()
            // Many rounds, so that it can't end by itself during the test
            practice.setRepetition(Repetition(verseRounds = 10))
        }
        app = ActivityScenario.launch(MainActivity::class.java)
    }

    @AfterTest
    fun turnScreenOn() {
        pressHeadsetKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
        runShellCommand("input keyevent KEYCODE_WAKEUP KEYCODE_MENU")
        app.close()
    }

    @Test
    fun practiceContinuesAndIsControlledWithTheScreenOff() = runBlocking {
        withContext(Dispatchers.Main) {
            player.reload(TEST_SURAH)
            waitUntil("the surah is loaded") { it.phrase.index == 0 }
            player.playOrPause()
            waitUntil("it plays") { it.isPlaying }

            withContext(Dispatchers.IO) { runShellCommand("input keyevent KEYCODE_SLEEP") }
            val power = testApp.getSystemService(PowerManager::class.java)
            within("the screen is off") { while (power.isInteractive) delay(50) }
            waitUntil("the practice goes on") { it.phrase.index == 1 && it.round >= 2 && it.isPlaying }
            within("there are media controls") { while (!hasMediaControls()) delay(50) }

            pressHeadsetKey(KeyEvent.KEYCODE_MEDIA_PAUSE)
            waitUntil("it is paused") { !it.isPlaying }
            pressHeadsetKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            waitUntil("it plays again") { it.isPlaying }
            pressHeadsetKey(KeyEvent.KEYCODE_MEDIA_NEXT)
            waitUntil("the next phrase plays") { it.phrase.index == 2 && it.isPlaying }
            assertFalse(power.isInteractive)
        }
    }

    @Test
    fun listeningNeedsNoTurnsWithTheScreenOff() = runBlocking {
        withContext(Dispatchers.Main) {
            practice.setListening(true)
            player.reload(TEST_SURAH)
            waitUntil("it is only for listening") { it.isListening && it.phrase.index == 0 }
            withContext(Dispatchers.IO) { runShellCommand("input keyevent KEYCODE_SLEEP") }
            val power = testApp.getSystemService(PowerManager::class.java)
            within("the screen is off") { while (power.isInteractive) delay(50) }

            pressHeadsetKey(KeyEvent.KEYCODE_MEDIA_PLAY)
            waitUntil("the next phrase follows") {
                assertFalse(it.isUsersTurn)
                it.phrase.index == 1 && it.isPlaying
            }
            assertFalse(power.isInteractive)
        }
    }

    private suspend fun waitUntil(event: String, condition: (PlayerState) -> Boolean) =
        within(event) {
            player.state.filterNotNull().first(condition)
        }

    private suspend fun within(event: String, wait: suspend () -> Unit) {
        withTimeoutOrNull(10_000) { wait() } ?: fail("Waited too long until $event")
    }

    private fun hasMediaControls(): Boolean {
        val shown = testApp.getSystemService(NotificationManager::class.java).activeNotifications
        return shown.any { it.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) }
    }

    private fun pressHeadsetKey(code: Int) {
        val audio = testApp.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
}

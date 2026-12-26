package app.isma

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import app.isma.data.Phrase
import app.isma.data.RecitationFiles
import app.isma.playback.createPhrasePlayer
import app.isma.playback.setPhrase
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

private const val SAMPLES_PER_MS = 48

/**
 * Checks the sound itself, on its way to the speaker.
 *
 * The phrases of the test surah are tones of 300, 400, 500, 600 and 700 Hz. Between them are only 500 ms
 * with a quiet hum, so every turn of the user reaches into the next tone.
 */
@OptIn(UnstableApi::class)
class SoundTest {
    private val folder = testApp.cacheDir.resolve("sound-test")
    private val files = RecitationFiles(folder)
    private lateinit var phrases: List<Phrase>

    @BeforeTest
    fun unpackTestSurah() {
        files.archive("tones", 1).writeBytes(testApp.server.archive)
        files.unpack("tones", 1)
        phrases = files.phrases("tones", 1)
    }

    @AfterTest
    fun deleteTestSurah() {
        folder.deleteRecursively()
    }

    @Test
    fun everyPhraseIsHeardWholeAndAlone() {
        val sound = heard(phrases.map { item(it, isForListening = false) })

        // The decoder leaves out the first 6.5 ms of every phrase, so each one starts a little earlier
        var startMs = 0
        for (phrase in phrases) {
            val recitedMs = phrase.recitedMs.toInt()
            val hz = 300 + 100 * phrase.index
            val name = "phrase ${phrase.index}"
            // The first and the last moment of his voice are as loud as the rest
            for (ms in listOf(160, 150 + recitedMs / 2, 150 + recitedMs - 80)) {
                val volume = sound.volumeOf(hz, startMs + ms, lengthMs = 40)
                assertTrue(volume in 7_000.0..9_000.0, "$name has the volume $volume after $ms ms")
            }
            val turn = sound.part(startMs + recitedMs + 530, startMs + recitedMs * 2 - 60)
            assertTrue(turn.all { it == 0.toShort() }, "$name is followed by the sound of the next one")
            startMs += recitedMs * 2
        }
        assertEquals(startMs.toDouble(), sound.size / SAMPLES_PER_MS.toDouble(), absoluteTolerance = 60.0)
    }

    @Test
    fun phraseSoundsTheSameAfterAJump() {
        val phrase = phrases[3]
        val once = heard(listOf(item(phrase, isForListening = false)))
        val inTheMiddle = heard(phrases.map { item(it, isForListening = false) }) { seekToDefaultPosition(3) }

        // The decoder can leave out the first moment, which is silent, so this compares from his voice on
        val lengthMs = phrase.recitedMs.toInt() + 400
        assertSameSound(once.voice().part(0, lengthMs), inTheMiddle.voice().part(0, lengthMs))
    }

    @Test
    fun listeningIsNotInterrupted() {
        val end = phrases.last().run { startMs + heardMs }.toInt()
        val wholeFile = MediaItem.fromUri(phrases.first().sound.toURI().toString())

        val sound = heard(phrases.map { item(it, isForListening = true) })

        assertEquals(end.toDouble(), sound.size / SAMPLES_PER_MS.toDouble(), absoluteTolerance = 30.0)
        assertSameSound(heard(listOf(wholeFile)).part(0, end - 30), sound.part(0, end - 30))
    }

    private fun item(phrase: Phrase, isForListening: Boolean): MediaItem =
        MediaItem.Builder().setPhrase(phrase, MediaMetadata.EMPTY, isForListening).build()

    /** Plays everything and returns the samples that reached the speaker. */
    private fun heard(items: List<MediaItem>, setUp: Player.() -> Unit = {}): ShortArray = runBlocking {
        val recorder = Recorder()
        withContext(Dispatchers.Main) {
            val speaker = DefaultAudioSink.Builder(testApp)
                .setAudioProcessors(arrayOf(TeeAudioProcessor(recorder)))
                .build()
            val player = createPhrasePlayer(testApp, speaker)
            val end = CompletableDeferred<Unit>()
            player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_ENDED) end.complete(Unit)
                }

                override fun onPlayerError(error: PlaybackException) {
                    end.completeExceptionally(error)
                }
            })
            try {
                player.setMediaItems(items)
                player.setUp()
                player.prepare()
                player.play()
                withTimeout(40_000) { end.await() }
            } finally {
                player.release()
            }
        }
        recorder.samples()
    }

    private fun assertSameSound(expected: ShortArray, actual: ShortArray) {
        assertEquals(expected.size, actual.size)
        val index = expected.indices.maxBy { abs(expected[it] - actual[it]) }
        assertTrue(
            abs(expected[index] - actual[index]) < 400,
            "${actual[index]} instead of ${expected[index]} after ${index / SAMPLES_PER_MS} ms",
        )
    }

    private fun ShortArray.voice(): ShortArray = copyOfRange(indexOfFirst { it > 4_000 }, size)

    private fun ShortArray.part(fromMs: Int, untilMs: Int): ShortArray =
        copyOfRange(fromMs * SAMPLES_PER_MS, untilMs * SAMPLES_PER_MS)

    private fun ShortArray.volumeOf(hz: Int, fromMs: Int, lengthMs: Int): Double {
        val part = part(fromMs, fromMs + lengthMs)
        fun angle(index: Int) = 2 * PI * hz * index / (SAMPLES_PER_MS * 1_000)
        val real = part.withIndex().sumOf { (index, sample) -> sample * cos(angle(index)) }
        val imaginary = part.withIndex().sumOf { (index, sample) -> sample * sin(angle(index)) }
        return 2 * hypot(real, imaginary) / part.size
    }

    private class Recorder : TeeAudioProcessor.AudioBufferSink {
        private val bytes = ByteArrayOutputStream()

        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) = Unit

        override fun handleBuffer(buffer: ByteBuffer) {
            val copy = ByteArray(buffer.remaining())
            buffer.get(copy)
            synchronized(bytes) { bytes.write(copy) }
        }

        fun samples(): ShortArray = synchronized(bytes) {
            val samples = ByteBuffer.wrap(bytes.toByteArray()).order(ByteOrder.nativeOrder()).asShortBuffer()
            ShortArray(samples.remaining()).also(samples::get)
        }
    }
}

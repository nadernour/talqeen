package app.isma.playback

import kotlin.test.Test
import kotlin.test.assertEquals

class VoiceSpanTest {
    private val voice = VoiceSpan(startMs = 60_000, recitedMs = 2_000)

    @Test
    fun hisVoiceIsNotChanged() {
        // It starts 150 to 170 ms after the phrase does
        for (ms in 60_075L..62_345L) assertEquals(1f, voice.volumeAt(ms * 1_000), "at $ms ms")
    }

    @Test
    fun usersTurnIsSilent() {
        for (ms in 62_520L..64_000L) assertEquals(0f, voice.volumeAt(ms * 1_000), "at $ms ms")
    }

    @Test
    fun soundComesAndGoesSoftly() {
        assertEquals(0f, voice.volumeAt(59_999_000))
        assertEquals(0f, voice.volumeAt(60_000_000))
        assertEquals(0.5f, voice.volumeAt(60_037_500))
        assertEquals(0.5f, voice.volumeAt(62_432_500))
    }
}

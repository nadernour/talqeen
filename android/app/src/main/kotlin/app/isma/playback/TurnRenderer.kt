package app.isma.playback

import android.content.Context
import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DecoderReuseEvaluation.REUSE_RESULT_YES_WITHOUT_RECONFIGURATION
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val FADE_IN_US = 75_000L
private const val FADE_OUT_US = 175_000L

/** His voice starts up to 170 ms after the start of the phrase, and may fade away for 350 ms. */
private const val AROUND_VOICE_US = 520_000L

/**
 * Where the voice of the sheikh is in the sound of a surah.
 *
 * @property startMs the start of the phrase, a moment before his voice.
 */
data class VoiceSpan(val startMs: Long, val recitedMs: Long) {
    private val startUs = startMs * 1_000
    private val endUs = startUs + recitedMs * 1_000 + AROUND_VOICE_US

    /** How loud the sound is at a time, from 0 to 1. After his voice it is the user's turn. */
    fun volumeAt(timeUs: Long): Float {
        val fadeIn = (timeUs - startUs).toFloat() / FADE_IN_US
        val fadeOut = (endUs - timeUs).toFloat() / FADE_OUT_US
        return minOf(fadeIn, fadeOut).coerceIn(0f, 1f)
    }
}

/**
 * Plays the sound, and silences what follows the phrase, because then the user recites it.
 *
 * The sound goes on with the next phrase after his pause. Stopping the player at the right time wouldn't
 * be exact enough to never let the start of it be heard, so this changes the sound itself.
 */
@OptIn(UnstableApi::class)
class TurnRenderer(
    context: Context,
    handler: Handler,
    listener: AudioRendererEventListener,
    speaker: AudioSink,
) : MediaCodecAudioRenderer(context, MediaCodecSelector.DEFAULT, handler, listener, speaker) {
    /** The phrases by the time they start at. The next phrase is read while one still plays. */
    private val voices = mutableMapOf<Long, VoiceSpan?>()
    private var isReadingForListening = false
    private var readingFromUs = 0L
    private val window = Timeline.Window()
    private val period = Timeline.Period()

    /** The player may need several tries to take a buffer, and wants the same one every time. */
    private var shaped: ByteBuffer? = null
    private var shapedTimeUs = C.TIME_UNSET

    override fun onStreamChanged(
        formats: Array<Format>,
        startPositionUs: Long,
        offsetUs: Long,
        mediaPeriodId: MediaSource.MediaPeriodId,
    ) {
        if (voices.size > 2) voices.keys.retainAll { it == outputStreamStartPositionUs }
        val windowIndex = timeline.getPeriodByUid(mediaPeriodId.periodUid, period).windowIndex
        val item = timeline.getWindow(windowIndex, window).mediaItem
        voices[startPositionUs] = item.localConfiguration?.tag as VoiceSpan?
        isReadingForListening = item.isForListening
        readingFromUs = startPositionUs
        super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
    }

    /**
     * The player empties an Opus decoder between two clips, and that can be heard. When the user listens,
     * the next phrase goes on in the same file exactly where the last one ended, so it isn't necessary.
     */
    override fun canReuseCodec(
        codecInfo: MediaCodecInfo,
        oldFormat: Format,
        newFormat: Format,
        isAdaptiveFormatChange: Boolean,
    ): DecoderReuseEvaluation = when {
        isReadingForListening && oldFormat.initializationDataEquals(newFormat) -> DecoderReuseEvaluation(
            codecInfo.name, oldFormat, newFormat, REUSE_RESULT_YES_WITHOUT_RECONFIGURATION,
            /* discardReasons = */ 0,
        )
        else -> super.canReuseCodec(codecInfo, oldFormat, newFormat, isAdaptiveFormatChange)
    }

    /** The player also reads the packet before a phrase, which was already heard with the last one. */
    override fun shouldSkipDecoderInputBuffer(buffer: DecoderInputBuffer): Boolean =
        isReadingForListening && buffer.timeUs < readingFromUs

    override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
        shaped = null
        super.onPositionReset(positionUs, joining, sampleStreamIsResetToKeyFrame)
    }

    override fun processOutputBuffer(
        positionUs: Long,
        elapsedRealtimeUs: Long,
        codec: MediaCodecAdapter?,
        buffer: ByteBuffer?,
        bufferIndex: Int,
        bufferFlags: Int,
        sampleCount: Int,
        bufferPresentationTimeUs: Long,
        isDecodeOnlyBuffer: Boolean,
        isLastBuffer: Boolean,
        format: Format,
    ): Boolean {
        val voice = voices[outputStreamStartPositionUs]
        val isBeforePhrase = bufferPresentationTimeUs < outputStreamStartPositionUs
        val isNotHeard = isDecodeOnlyBuffer || isBeforePhrase
        val sound = if (voice == null || buffer == null || isNotHeard) {
            buffer
        } else {
            shaped?.takeIf { shapedTimeUs == bufferPresentationTimeUs }
                ?: shape(buffer, voice, bufferPresentationTimeUs - outputStreamOffsetUs, format).also {
                    shaped = it
                    shapedTimeUs = bufferPresentationTimeUs
                }
        }
        val isDone = super.processOutputBuffer(
            positionUs, elapsedRealtimeUs, codec, sound, bufferIndex, bufferFlags, sampleCount,
            bufferPresentationTimeUs, isNotHeard, isLastBuffer, format,
        )
        if (isDone) shaped = null
        return isDone
    }

    /** Returns a copy, because the buffer of the decoder can't be changed. */
    private fun shape(buffer: ByteBuffer, voice: VoiceSpan, startUs: Long, format: Format): ByteBuffer {
        val copy = ByteBuffer.allocateDirect(buffer.remaining()).order(ByteOrder.nativeOrder())
        val from = buffer.duplicate().order(ByteOrder.nativeOrder()).asShortBuffer()
        val to = copy.asShortBuffer()
        for (index in 0..<from.remaining()) {
            val timeUs = startUs + index / format.channelCount * C.MICROS_PER_SECOND / format.sampleRate
            to.put((from.get(index) * voice.volumeAt(timeUs)).toInt().toShort())
        }
        return copy
    }
}

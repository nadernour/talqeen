package app.isma.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ogg.OggExtractor
import app.isma.data.Phrase

/** The previous button starts the phrase again, or goes back when the phrase has just started. */
private const val JUST_STARTED_MS = 1_500L

private const val IS_FOR_LISTENING_KEY = "is_for_listening"

/** Whether the next phrase follows after his own pause, instead of the silence to recite in. */
val MediaItem.isForListening: Boolean
    get() = mediaMetadata.extras?.getBoolean(IS_FOR_LISTENING_KEY) == true

/** How long the phrase takes, with the pause or the user's turn after it. */
fun Phrase.lengthMs(isForListening: Boolean): Long = if (isForListening) heardMs else recitedMs * 2

/**
 * Plays only this phrase of the sound of its surah.
 *
 * To listen, it goes on exactly where the phrase before it ends, so that the recitation is not
 * interrupted. To practise, it plays on for as long as the user needs, but [TurnRenderer] silences that.
 */
@OptIn(UnstableApi::class)
fun MediaItem.Builder.setPhrase(
    phrase: Phrase,
    metadata: MediaMetadata,
    isForListening: Boolean,
): MediaItem.Builder {
    val extras = Bundle().apply { putBoolean(IS_FOR_LISTENING_KEY, isForListening) }
    val clip = MediaItem.ClippingConfiguration.Builder()
        .setStartPositionMs(phrase.startMs)
        .setEndPositionMs(phrase.startMs + phrase.lengthMs(isForListening))
        .setStartsAtKeyFrame(true) // Otherwise the player stops for a moment before every phrase
        .build()
    return setUri(Uri.fromFile(phrase.sound))
        .setClippingConfiguration(clip)
        .setTag(if (isForListening) null else VoiceSpan(phrase.startMs, phrase.recitedMs))
        .setMediaMetadata(metadata.buildUpon().setExtras(extras).build())
}

/**
 * Creates a player for the sound of the phrases.
 *
 * It supports nothing but audio in Ogg files. Without this limit the app would be
 * larger, see https://developer.android.com/media/media3/exoplayer/shrinking.
 */
@OptIn(UnstableApi::class)
fun createPhrasePlayer(
    context: Context,
    speaker: AudioSink = DefaultAudioSink.Builder(context).build(),
): ExoPlayer {
    val audioOnly = RenderersFactory { handler, _, audioListener, _, _ ->
        arrayOf<Renderer>(
            TurnRenderer(context, handler, audioListener, speaker),
        )
    }
    val oggFiles = ExtractorsFactory { arrayOf<Extractor>(OggExtractor()) }
    val speech = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
        .build()
    return ExoPlayer.Builder(context, audioOnly, DefaultMediaSourceFactory(context, oggFiles))
        .setAudioAttributes(speech, /* handleAudioFocus = */ true)
        .setHandleAudioBecomingNoisy(true)
        .setWakeMode(C.WAKE_MODE_LOCAL)
        .setMaxSeekToPreviousPositionMs(JUST_STARTED_MS)
        .build()
}

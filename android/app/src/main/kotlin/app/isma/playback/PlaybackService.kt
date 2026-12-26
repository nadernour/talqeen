package app.isma.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSession.MediaItemsWithStartPosition
import androidx.media3.session.SessionError
import app.isma.MainActivity
import app.isma.R
import app.isma.IsmaApplication
import app.isma.data.Phrase
import app.isma.withAppLanguage
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch

/** Plays the practice, also with the screen off, and shows the downloaded surahs in the car. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService() {
    private val scope = MainScope()
    private val container by lazy { (application as IsmaApplication).container }
    private val library by lazy {
        // The user can switch the language while this service is running
        val resources = { applicationContext.withAppLanguage().resources }
        PracticeLibrary(resources, container.recitationRepository, container.practiceRepository)
    }
    private lateinit var session: MediaLibrarySession

    private val currentPhrase: Phrase?
        get() = session.player.currentMediaItem?.phrase

    private val MediaItem.phrase: Phrase? get() = container.recitationFiles.phrase(mediaId)

    override fun onCreate() {
        super.onCreate()
        val player = createPhrasePlayer(this)
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(openAppIntent())
            .build()
        val repeater = Repeater(player) { it.phrase }
        player.addListener(repeater)
        player.addListener(PlaceKeeper())
        player.addListener(NextSurahLoader())
        player.addListener(DamagedSurahSkipper())
        scope.launch {
            container.practiceRepository.repetition.collect { repeater.repetition = it }
        }
        scope.launch {
            container.practiceRepository.repeatsSurah.collect { repeater.repeatsSurah = it }
        }
        val notifications = DefaultMediaNotificationProvider(this)
        notifications.setSmallIcon(R.drawable.ic_notification)
        setMediaNotificationProvider(notifications)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession =
        session

    override fun onDestroy() {
        scope.cancel()
        session.player.release()
        session.release()
        super.onDestroy()
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this,
        /* requestCode = */ 0,
        Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    /** The surah of the current phrase may come after the surah that was played before it. */
    private val startOfSurah: Int
        get() {
            val player = session.player
            val surah = currentPhrase?.surah
            // Without any phrases, the player also ends and returns to the start
            return (0..<player.mediaItemCount)
                .firstOrNull { player.getMediaItemAt(it).phrase?.surah == surah } ?: 0
        }

    /** Remembers the phrase the user reached, and returns to the first one at the end. */
    private inner class PlaceKeeper : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val phrase = currentPhrase ?: return
            scope.launch { container.practiceRepository.setReachedPhrase(phrase) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState != Player.STATE_ENDED) return
            session.player.pause()
            session.player.seekToDefaultPosition(startOfSurah)
        }
    }

    /**
     * Adds the next surah while the last phrase of a surah plays, so that it follows without a
     * gap. Only the surah before it stays, because a long playlist would slow down a weak phone.
     */
    private inner class NextSurahLoader : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val player = session.player
            val phrase = currentPhrase
            if (phrase == null || player.hasNextMediaItem()) return
            scope.launch {
                val nextSurah = library.phrasesOfNextSurah(phrase)
                // The user may have done something else in the meantime
                val isStillLast = currentPhrase == phrase && !player.hasNextMediaItem()
                if (nextSurah.isEmpty() || !isStillLast) return@launch
                player.addMediaItems(nextSurah)
                player.removeMediaItems(/* fromIndex = */ 0, startOfSurah)
            }
        }
    }

    /** Goes on with the next surah when the sound of one is damaged or gone. */
    private inner class DamagedSurahSkipper : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            val isTheFile = error.errorCode in
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED..<PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
            val phrase = currentPhrase
            if (!isTheFile || phrase == null) return
            scope.launch {
                val nextSurah = library.phrasesOfNextSurah(phrase)
                val player = session.player
                if (currentPhrase != phrase || player.playerError == null) return@launch
                if (nextSurah.isEmpty()) {
                    player.pause()
                    player.seekToDefaultPosition(startOfSurah)
                } else {
                    player.setMediaItems(nextSurah)
                    player.prepare()
                }
            }
        }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(library.root, params))

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = scope.future {
            library.item(mediaId)?.let { LibraryResult.ofItem(it, /* params = */ null) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = scope.future {
            library.children(parentId)
                ?.let { LibraryResult.ofItemList(it.drop(page * pageSize).take(pageSize), params) }
                ?: LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
        }

        /** The screen and the car ask for a surah by its id and get the phrases to practise. */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: List<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaItemsWithStartPosition> =
            scope.future { library.phrases(mediaItems.first().mediaId) }

        /** A headset or the system continues the last practice while the app is closed. */
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaItemsWithStartPosition> =
            scope.future { library.phrases(MediaItem.DEFAULT_MEDIA_ID) }
    }
}

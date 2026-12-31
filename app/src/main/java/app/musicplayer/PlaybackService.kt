package app.musicplayer

import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.LibraryResult
import android.os.Bundle
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaConstants
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

/**
 * Owns the one player and its media session. The app's page, the notification, Bluetooth controls
 * and Android Auto all drive this same player, so the queue, position and play state carry on
 * whichever output the audio moves to.
 *
 * Nothing here starts playback by itself: connecting a Bluetooth device or restoring the queue
 * leaves it paused, and only a play command (from the user, a headset or the car) starts it.
 */
class PlaybackService : MediaLibraryService() {
    companion object {
        /** Where the equaliser setting is kept; the app's Settings writes it, the player follows. */
        const val EQ_PREFS = "eq"
        const val EQ_KEY = "state"
        /** How long songs blend into each other, in whole seconds (0 is off); the app's Settings writes it, the player follows. */
        const val CROSSFADE_PREFS = "crossfade"
        const val CROSSFADE_KEY = "seconds"
        /** The sleep timer: the page sets it, the player counts down and pauses. */
        const val SLEEP_PREFS = "sleep"
        /** When to stop (wall-clock ms); 0 is off, [SLEEP_WAITING] is waiting for the song to end. */
        const val SLEEP_END = "end"
        /** Whether the song playing when the time is up plays to its end first. */
        const val SLEEP_FINISH = "finish"
        const val SLEEP_WAITING = -1L
        private const val SAVE_DELAY_MS = 500L
        private const val HUNGER_CHECK_MS = 250L
        // Buttons beside the transport controls, in the notification and on Android Auto.
        private val SHUFFLE = SessionCommand("app.musicplayer.SHUFFLE", Bundle.EMPTY)
        private val REPEAT = SessionCommand("app.musicplayer.REPEAT", Bundle.EMPTY)
        // Android Auto's per-row browse action; the host sends it with the row's media id.
        private val ADD_TO_QUEUE = SessionCommand("app.musicplayer.ADD_TO_QUEUE", Bundle.EMPTY)
    }

    private var session: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private lateinit var library: Library
    private lateinit var queue: QueueStore
    private lateinit var playlists: PlaylistStore
    // What Android Auto is shown when it browses.
    private lateinit var car: CarScreens
    // Folder listings and lookups run here, off the main thread.
    private val work = MoreExecutors.listeningDecorator(Executors.newSingleThreadExecutor())
    // Tracks that failed in a row; when every track in the queue has, playback stops.
    private var failures = 0
    private val main = Handler(Looper.getMainLooper())
    // Saves are gathered up: a burst of skips or seeks writes the queue once, off the main thread.
    private val saveSoon = Runnable { saveAsync() }

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        library = Library(this)
        queue = QueueStore(this)
        playlists = PlaylistStore(this)
        car = CarScreens(this, library, playlists, ADD_TO_QUEUE)
        val load = DefaultLoadControl.Builder()
            .setBufferDurationsMs(Buffering.MIN_MS, Buffering.MAX_MS, Buffering.START_MS, Buffering.REBUFFER_MS)
            .setTargetBufferBytes(Buffering.TARGET_BYTES)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        eq.state = Eq.State.decode(eqPrefs.getString(EQ_KEY, null))
        eqPrefs.registerOnSharedPreferenceChangeListener(eqListener)
        crossfadePrefs.registerOnSharedPreferenceChangeListener(crossfadeListener)
        player = ExoPlayer.Builder(this, EqRenderers())
            .setLoadControl(load)
            // Handles audio focus: pauses for a call, ducks under navigation prompts.
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true
            )
            // Pauses when headphones or a Bluetooth device disconnect, rather than playing out of the speaker.
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        // Reads the start of the next song too once this one has enough, so Next doesn't wait for the card.
        player.preloadConfiguration = ExoPlayer.PreloadConfiguration(Buffering.PRELOAD_MS * 1000)
        player.addListener(Events())
        // A timer set before the player started counts from now; one that ran out or was waiting on a song is done.
        if (sleepEnd() == SLEEP_WAITING || sleepEnd() in 1..System.currentTimeMillis()) clearSleep()
        sleepPrefs.registerOnSharedPreferenceChangeListener(sleepListener)
        armSleep()
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibrarySession.Builder(this, player, Callback()).setSessionActivity(open)
            .setCommandButtonsForMediaItems(listOf(car.queueButton())).build()
        restore()
        restoreModes()
        updateButtons()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    /** Swiping the app away stops the service unless music is playing. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        // Let any write already queued finish first, so it can't land after the final one.
        work.shutdown()
        try { work.awaitTermination(2, TimeUnit.SECONDS) } catch (e: InterruptedException) { /* save anyway */ }
        queue.save(snapshot())
        session?.release()
        session = null
        player.release()
        CardReads.shared.setHungry(false)
        eqPrefs.unregisterOnSharedPreferenceChangeListener(eqListener)
        crossfadePrefs.unregisterOnSharedPreferenceChangeListener(crossfadeListener)
        sleepPrefs.unregisterOnSharedPreferenceChangeListener(sleepListener)
        super.onDestroy()
    }

    // ---- The SD card ----

    private val checkHunger = Runnable { checkHunger() }

    /**
     * Tells the rest of the app when the player is short of audio, so covers wait for it. Checked again
     * while it reads, as nothing is reported when the buffer passes a level.
     */
    private fun checkHunger() {
        main.removeCallbacks(checkHunger)
        val reading = player.playWhenReady && player.isLoading
        CardReads.shared.setHungry(
            Buffering.hungry(player.playWhenReady, player.playbackState == Player.STATE_BUFFERING, player.isLoading, player.totalBufferedDuration)
        )
        if (reading) main.postDelayed(checkHunger, HUNGER_CHECK_MS)
    }

    // ---- Sleep timer ----

    private val sleepPrefs by lazy { getSharedPreferences(SLEEP_PREFS, MODE_PRIVATE) }
    private val sleepListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == SLEEP_END) armSleep()
    }
    private val sleepNow = Runnable { sleepNow() }

    private fun sleepEnd() = sleepPrefs.getLong(SLEEP_END, 0)

    private fun clearSleep() = sleepPrefs.edit().putLong(SLEEP_END, 0).apply()

    /** Follows the timer as set: counting down, waiting for the song to end, or off. */
    @OptIn(UnstableApi::class)
    private fun armSleep() {
        main.removeCallbacks(sleepNow)
        val end = sleepEnd()
        if (end == SLEEP_WAITING) return
        player.pauseAtEndOfMediaItems = false
        updateCrossfade()
        if (end > 0) main.postDelayed(sleepNow, (end - System.currentTimeMillis()).coerceAtLeast(0))
    }

    /** Time's up: pause now, or at the end of the song playing if the page asked for that. */
    @OptIn(UnstableApi::class)
    private fun sleepNow() {
        if (sleepPrefs.getBoolean(SLEEP_FINISH, false) && player.isPlaying) {
            player.pauseAtEndOfMediaItems = true
            updateCrossfade()
            sleepPrefs.edit().putLong(SLEEP_END, SLEEP_WAITING).apply()
        } else {
            player.pause()
            clearSleep()
        }
    }

    // ---- Equaliser ----

    private val eq = EqProcessor()
    private val eqPrefs by lazy { getSharedPreferences(EQ_PREFS, MODE_PRIVATE) }
    // Kept as a field: SharedPreferences holds listeners weakly.
    private val eqListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key == EQ_KEY) eq.state = Eq.State.decode(prefs.getString(EQ_KEY, null))
    }

    // ---- Crossfade ----

    @OptIn(UnstableApi::class)
    private val crossfade = CrossfadeProcessor().apply { onSkip = eq::restart }
    @OptIn(UnstableApi::class)
    private val rate = RateProcessor()
    private val crossfadePrefs by lazy { getSharedPreferences(CROSSFADE_PREFS, MODE_PRIVATE) }
    // Kept as a field: SharedPreferences holds listeners weakly.
    private val crossfadeListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == CROSSFADE_KEY) updateCrossfade()
    }

    /** Blends only where another song follows by itself: not at the end of the queue, on repeat one, or before the sleep timer stops. */
    @OptIn(UnstableApi::class)
    private fun updateCrossfade() {
        val follows = player.hasNextMediaItem() && player.repeatMode != Player.REPEAT_MODE_ONE && !player.pauseAtEndOfMediaItems
        val seconds = Crossfade.clamp(crossfadePrefs.getInt(CROSSFADE_KEY, 0))
        rate.on = seconds > 0
        crossfade.wantedMs = if (follows) seconds * 1000 else 0
    }

    /**
     * The default renderers, with the crossfade and the equaliser in the audio path. The equaliser is last:
     * the crossfade takes audio in several times faster than it plays near the end of a song, and the
     * equaliser would have to keep up.
     */
    @OptIn(UnstableApi::class)
    private inner class EqRenderers : androidx.media3.exoplayer.DefaultRenderersFactory(this) {
        override fun buildAudioSink(
            context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
        ): androidx.media3.exoplayer.audio.AudioSink = crossfade.Sink(
            androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(rate, crossfade, eq))
                .build()
        )
    }

    /**
     * Puts back the last queue, paused where it was: straight away with the saved titles, then with
     * tags and durations from the library, which is read off the main thread.
     */
    private fun restore() {
        val state = queue.load()
        if (state.tracks.isEmpty()) return
        player.setMediaItems(state.tracks.map { Library.queueItem(it.id, it.title, it.artist) }, state.index, state.positionMs)
        player.prepare()
        val ids = state.tracks.map { it.id }
        work.execute {
            val found = ids.map { id -> library.item(id)?.let { Library.queueItem(it) } }
            main.post {
                // Only if the queue is still the restored one; the same files, so playback carries on.
                if (session == null || player.mediaItemCount != ids.size) return@post
                if (ids.indices.any { player.getMediaItemAt(it).mediaId != ids[it] }) return@post
                if (found.all { it == null }) return@post
                player.replaceMediaItems(0, ids.size, ids.indices.map { found[it] ?: player.getMediaItemAt(it) })
            }
        }
    }

    // Shuffle and repeat are kept between launches.
    private val modes by lazy { getSharedPreferences("player", MODE_PRIVATE) }

    private fun restoreModes() {
        player.repeatMode = modes.getInt("repeat", Player.REPEAT_MODE_OFF)
        player.shuffleModeEnabled = modes.getBoolean("shuffle", false)
    }

    private fun saveModes() {
        modes.edit().putBoolean("shuffle", player.shuffleModeEnabled).putInt("repeat", player.repeatMode).apply()
    }

    /** Shows shuffle and repeat with icons for their current state. */
    @OptIn(UnstableApi::class)
    private fun updateButtons() {
        session?.setMediaButtonPreferences(buttons())
    }

    @OptIn(UnstableApi::class)
    private fun buttons(): List<CommandButton> {
        val shuffle = CommandButton.Builder(if (player.shuffleModeEnabled) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
            .setDisplayName(if (player.shuffleModeEnabled) "Shuffle on" else "Shuffle off")
            .setSessionCommand(SHUFFLE)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
        val icon = when (player.repeatMode) {
            Player.REPEAT_MODE_ALL -> CommandButton.ICON_REPEAT_ALL
            Player.REPEAT_MODE_ONE -> CommandButton.ICON_REPEAT_ONE
            else -> CommandButton.ICON_REPEAT_OFF
        }
        val repeat = CommandButton.Builder(icon)
            .setDisplayName("Repeat " + Modes.repeatName(player.repeatMode))
            .setSessionCommand(REPEAT)
            .setSlots(CommandButton.SLOT_OVERFLOW)
            .build()
        return listOf(shuffle, repeat)
    }

    /** The queue as it is now; read on the main thread, where the player lives. */
    private fun snapshot(): QueueState {
        val tracks = (0 until player.mediaItemCount).map {
            val item = player.getMediaItemAt(it)
            QueueState.Track(item.mediaId, item.mediaMetadata.title?.toString() ?: "", item.mediaMetadata.artist?.toString() ?: "")
        }.filter { MediaIds.isTrack(it.id) }
        return QueueState(tracks, player.currentMediaItemIndex.coerceAtLeast(0), player.currentPosition.coerceAtLeast(0))
    }

    private fun save() {
        main.removeCallbacks(saveSoon)
        main.postDelayed(saveSoon, SAVE_DELAY_MS)
    }

    private fun saveAsync() {
        val state = snapshot()
        // One thread, so writes land in order.
        try { work.execute { queue.save(state) } } catch (e: RejectedExecutionException) { /* shutting down; onDestroy saves */ }
    }

    @OptIn(UnstableApi::class)
    private fun reshuffle() {
        val count = player.mediaItemCount
        if (count < 2) return
        player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(Shuffle.order(count, player.currentMediaItemIndex), System.nanoTime()))
    }

    private inner class Events : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED
                )
            ) updateCrossfade()
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY
                )
            ) save()
            if (events.containsAny(
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_IS_LOADING_CHANGED, Player.EVENT_POSITION_DISCONTINUITY
                )
            ) checkHunger()
            if (events.containsAny(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
                updateButtons()
                saveModes()
            }
            // Switching shuffle on, from anywhere, deals a fresh order starting with the playing track.
            if (events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) && player.shuffleModeEnabled) reshuffle()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) failures = 0
        }

        // Waiting for the last song: it ended (or was paused, or the queue ran out), so the timer is done.
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!playWhenReady && sleepEnd() == SLEEP_WAITING) clearSleep()
        }

        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_ENDED && sleepEnd() == SLEEP_WAITING) clearSleep()
        }

        /**
         * A file that can't be played (unsupported codec, damaged, its folder no longer readable) is
         * skipped; the page tells the user which one. At the end of the queue (repeat off), or if every
         * track fails, it stops, paused.
         */
        override fun onPlayerError(error: PlaybackException) {
            player.currentMediaItem?.mediaId?.let(Library::markUnplayable)
            failures++
            // The next track in play order: shuffled when shuffle is on, and none at the end unless repeating.
            val next = Skip.after(player.nextMediaItemIndex, failures, player.mediaItemCount)
            if (next != null) {
                player.seekTo(next, 0)
                player.prepare()
            } else {
                // Not prepared again here: a first track that can't load would fail and start the
                // round over, forever. Play prepares it when asked.
                failures = 0
                player.playWhenReady = false
                player.seekTo(0, 0)
            }
        }
    }

    /**
     * Who may list the library and read its artwork: this app, the system's own controllers (the
     * notification, Bluetooth, Android Auto) and apps that may read the phone's music themselves.
     */
    @OptIn(UnstableApi::class)
    private fun canBrowse(session: MediaSession, controller: MediaSession.ControllerInfo): Boolean =
        controller.packageName == packageName || controller.isTrusted ||
            session.isMediaNotificationController(controller) || session.isAutomotiveController(controller) ||
            session.isAutoCompanionController(controller) ||
            packageManager.checkPermission(Library.PERMISSION, controller.packageName) == android.content.pm.PackageManager.PERMISSION_GRANTED

    /** A playlist's songs, ready for the queue. */
    private fun playlistQueue(id: String): List<MediaItem> =
        playlists.read(id)?.let { library.playlistSongs(it).filterNotNull().map { s -> Library.queueItem(s) } }.orEmpty()

    /** The songs of a playlist, an album, a folder or the whole library, ready for the queue. */
    private fun collection(id: String): List<MediaItem> {
        val album = MediaIds.albumOf(id)
        return when {
            // Only ever shuffled, so a library over the limit gives a random part of it.
            id == MediaIds.ALL_SONGS -> library.allSongs().shuffled().take(QueueState.MAX_TRACKS).map { Library.queueItem(it) }
            album != null -> library.albumSongs(album).orEmpty().map { Library.queueItem(it) }
            else -> MediaIds.playlistOf(id)?.let(::playlistQueue) ?: library.tracks(id)
        }
    }

    // Search results kept for the controller that asked, until it asks again.
    private val searches = java.util.concurrent.ConcurrentHashMap<String, List<MediaItem>>()

    @OptIn(UnstableApi::class)
    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (!canBrowse(session, controller)) {
                // Any other app may control playback, but not list the library or read its artwork.
                val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().add(SHUFFLE).add(REPEAT).build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                    .setAvailableSessionCommands(commands)
                    .setMediaButtonPreferences(buttons())
                    .build()
            }
            // Lets the controller (Android Auto, the system media controls) read artwork from ArtworkProvider.
            if (controller.packageName != packageName) {
                try {
                    grantUriPermission(
                        controller.packageName, ArtworkProvider.BASE,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    )
                } catch (e: IllegalArgumentException) {
                    // Unknown package: it goes without artwork.
                }
            }
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(SHUFFLE).add(REPEAT).add(ADD_TO_QUEUE).build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                .setAvailableSessionCommands(commands)
                .setMediaButtonPreferences(buttons())
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo, customCommand: SessionCommand, args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                SHUFFLE.customAction -> player.shuffleModeEnabled = !player.shuffleModeEnabled
                REPEAT.customAction -> player.repeatMode = Modes.nextRepeat(player.repeatMode)
                ADD_TO_QUEUE.customAction -> {
                    val id = CarRows.queueTarget(args.getString(MediaConstants.EXTRA_KEY_MEDIA_ID))
                        ?: return Futures.immediateFuture(SessionResult(SessionError.ERROR_BAD_VALUE))
                    work.execute {
                        val tracks = library.tracks(id)
                        if (tracks.isNotEmpty()) main.post {
                            val wasEmpty = player.mediaItemCount == 0
                            player.addMediaItems(tracks)
                            if (wasEmpty) player.prepare()
                        }
                    }
                }
                else -> return Futures.immediateFuture(SessionResult(SessionError.ERROR_NOT_SUPPORTED))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            work.submit<LibraryResult<MediaItem>> {
                LibraryResult.ofItem(Library.rootItem(), LibraryParams.Builder().setExtras(car.rootExtras()).build())
            }

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = work.submit<LibraryResult<ImmutableList<MediaItem>>> {
            // The phone's own screens list the plain folder; the car rows (Play all, Songs) are for other controllers.
            val all = if (browser.packageName != packageName) car.children(parentId)
                else if (MediaIds.isValid(parentId)) library.children(parentId) else null
            if (all == null || page < 0 || pageSize < 1) {
                LibraryResult.ofError(SessionError.ERROR_BAD_VALUE)
            } else {
                val from = page.toLong() * pageSize
                val slice = if (from >= all.size) emptyList() else all.subList(from.toInt(), minOf(all.size.toLong(), from + pageSize).toInt())
                LibraryResult.ofItemList(slice, params)
            }
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> = work.submit<LibraryResult<MediaItem>> {
            val item = if (MediaIds.isValid(mediaId)) library.item(mediaId) else null
            if (item == null) LibraryResult.ofError(SessionError.ERROR_BAD_VALUE) else LibraryResult.ofItem(item, null)
        }

        /**
         * Controllers send items by id only; this turns them into playable tracks. A folder becomes the
         * tracks directly inside it, which is how Android Auto's play button on a folder works.
         */
        override fun onAddMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> = work.submit<MutableList<MediaItem>> {
            // Adding by id or by search would let any app read titles from the queue.
            if (!canBrowse(mediaSession, controller)) return@submit mutableListOf()
            mediaItems.flatMap { item ->
                val id = item.mediaId
                val query = item.requestMetadata.searchQuery
                when {
                    // "Play <something>" by voice, from Android Auto or the assistant.
                    id.isEmpty() && query != null -> library.search(query).filterNot(Library::isFolderItem)
                        .map { Library.queueItem(it) }
                    // Dealt here, leaving the shuffle setting alone, so Play all still plays in order.
                    MediaIds.shuffleAllTarget(id) != null -> collection(MediaIds.shuffleAllTarget(id)!!).shuffled()
                    MediaIds.playAllTarget(id) != null -> collection(MediaIds.playAllTarget(id)!!)
                    MediaIds.playlistOf(id) != null || MediaIds.albumOf(id) != null -> collection(id)
                    !MediaIds.isValid(id) -> emptyList()
                    MediaIds.isFolder(id) -> library.tracks(id)
                    else -> listOfNotNull(library.item(id)?.let { Library.queueItem(it) })
                }
            }.toMutableList()
        }

        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String, params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            work.execute {
                val found = library.search(query)
                searches[browser.packageName] = found
                session.notifySearchResultChanged(browser, query, found.size, params)
            }
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val all = searches[browser.packageName].orEmpty()
            if (page < 0 || pageSize < 1) return Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
            val from = page.toLong() * pageSize
            val slice = if (from >= all.size) emptyList() else all.subList(from.toInt(), minOf(all.size.toLong(), from + pageSize).toInt())
            return Futures.immediateFuture(LibraryResult.ofItemList(slice, params))
        }

        /** A play button pressed while the app isn't running (a headset, the car, the system media controls). */
        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo, isForPlayback: Boolean
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val state = queue.load()
            if (state.tracks.isEmpty()) return Futures.immediateFailedFuture(UnsupportedOperationException("No saved queue"))
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(
                    state.tracks.map { Library.queueItem(it.id, it.title, it.artist) }, state.index, state.positionMs
                )
            )
        }
    }
}

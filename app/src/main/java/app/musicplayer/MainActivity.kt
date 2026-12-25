package app.musicplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException

/**
 * Hosts the page (a WebView of the bundled assets) and connects it to [PlaybackService] through a
 * MediaBrowser: the page browses the same folder tree Android Auto does and controls the same player.
 */
class MainActivity : Activity() {
    companion object {
        private const val PAGE = "file:///android_asset/index.html"
        private const val ASSETS = "file:///android_asset/"

        /** The page asks for artwork at ART + media ID; it's answered from the artwork provider, never the network. */
        private const val ART = "https://art.invalid/"

        /** Songs shown for a search; folders come first and are usually what's wanted. */
        private const val SONG_RESULTS = 200
        private const val REQ_ACCESS = 1
        private const val REQ_WRITE = 2
        private const val REQ_IMAGE = 3
        private const val REQ_DELETE = 4
        private const val REQ_TREE = 5

        private const val MAX_EDIT = TagSession.MAX_FILES
        // Most queue positions accepted from the page.
        private const val MAX_INDEX = QueueState.MAX_TRACKS * 2
        private const val TICK_MS = 500L
        // Saved instance state: an edit or deletion waiting on Android's prompt.
        private const val STATE_DELETE = "pendingDelete"
        private const val STATE_EDIT = "pendingEdit"
        private const val STATE_FIELDS = "pendingFields"
        private const val STATE_NEW_ART = "pendingNewArt"
        private const val STATE_REMOVE_ART = "pendingRemoveArt"
    }

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var library: Library
    private lateinit var routes: OutputRoutes
    private val playlists by lazy { PlaylistStore(this) }
    private val access by lazy { FolderAccess(this) }
    // A rename waiting for the folder picker's grant: the folder's id and its new name.
    private var pendingRename: Pair<String, String>? = null
    private val main = Handler(Looper.getMainLooper())
    private val onMain = Executor { main.post(it) }
    private var browserFuture: ListenableFuture<MediaBrowser>? = null
    private var browser: MediaBrowser? = null
    private var pageReady = false
    private var backCallback: OnBackInvokedCallback? = null

    private val ticker = object : Runnable {
        override fun run() {
            pushState()
            main.removeCallbacks(this)
            if (browser?.isPlaying == true) main.postDelayed(this, TICK_MS)
        }
    }

    private val events = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)) pushQueue()
            ticker.run()
        }

        override fun onPlayerError(error: PlaybackException) {
            val title = browser?.currentMediaItem?.mediaMetadata?.title ?: "this track"
            toast("Can't play $title: unsupported or damaged file. Skipped.")
        }
    }

    @SuppressLint("SetJavaScriptEnabled")  // the page is bundled and navigation is limited to the app's assets
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        library = Library(this)
        savedInstanceState?.let(::restorePending)
        // Folder grants from the earlier folder-picker version aren't used any more.
        contentResolver.persistedUriPermissions.forEach {
            try { contentResolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: SecurityException) { /* gone */ }
        }
        routes = OutputRoutes(this) { label, bluetooth -> js("window.onOutput && onOutput(${JSONObject.quote(label)}, $bluetooth)") }
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.allowFileAccess = false
        web.settings.allowContentAccess = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                !request.url.toString().startsWith(ASSETS)

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val url = request.url.toString()
                if (!url.startsWith(ART)) return null
                val id = request.url.lastPathSegment
                val stream = try {
                    if (id == null || !MediaIds.isValid(id)) null
                    else contentResolver.openInputStream(ArtworkProvider.uriForPage(id))
                } catch (e: Exception) {
                    null
                }
                return if (stream != null) WebResourceResponse("image/jpeg", null, stream)
                else WebResourceResponse("image/jpeg", null, 404, "No artwork", emptyMap(), null)
            }
        }
        web.addJavascriptInterface(Bridge(), "Android")
        web.loadUrl(PAGE)
        root = FrameLayout(this)
        root.addView(web)
        applyTheme()
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) {
            root.setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                // The page shrinks above the keyboard, so a field being typed in and its Save stay in view.
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(bars.left, bars.top, bars.right, maxOf(bars.bottom, ime.bottom))
                insets
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            backCallback = OnBackInvokedCallback { goBack() }.also {
                onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, it)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val future = MediaBrowser.Builder(this, SessionToken(this, ComponentName(this, PlaybackService::class.java))).buildAsync()
        browserFuture = future
        future.addListener({
            if (browserFuture !== future) return@addListener
            val b = try {
                future.get()
            } catch (e: Exception) {
                toast("Couldn't start the player")
                return@addListener
            }
            browser = b
            b.addListener(events)
            pushAll()
            pending.toList().also { pending.clear() }.forEach { it(b) }
        }, onMain)
        routes.start()
    }

    override fun onStop() {
        routes.stop()
        pending.clear()
        main.removeCallbacks(ticker)
        browser?.removeListener(events)
        browser = null
        browserFuture?.let { MediaController.releaseFuture(it) }
        browserFuture = null
        super.onStop()
    }

    override fun onDestroy() {
        if (Build.VERSION.SDK_INT >= 33) backCallback?.let { onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
        web.destroy()
        tags.shutdown()
        background.shutdown()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyTheme()
    }

    /** Colours the window and system bar icons to match the page, which follows the system's dark setting. */
    // "light" or "dark", chosen in Settings; until then, whatever the phone uses.
    private val ui by lazy { getSharedPreferences("ui", MODE_PRIVATE) }
    private fun themeMode(): String = ui.getString("theme", null)?.takeIf { it == "light" || it == "dark" }
        ?: if ((resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) "dark" else "light"

    // The colour theme picked in Settings ("" until then: the default one) and its backgrounds, which the
    // page sends so the window and system bars match it. A theme without a light set ("bgLight" "") is always dark.
    private fun palette(): String = ui.getString("palette", null) ?: ""

    private fun applyTheme() {
        val hasLight = palette().isEmpty() || !ui.getString("bgLight", null).isNullOrEmpty()
        val night = themeMode() == "dark" || !hasLight
        val picked = ui.getString(if (night) "bgDark" else "bgLight", null)
        val bg = picked?.let { runCatching { Color.parseColor(it) }.getOrNull() }
            ?: getColor(if (night) R.color.dark_bg else R.color.light_bg)
        root.setBackgroundColor(bg)
        web.setBackgroundColor(bg)
        window.setBackgroundDrawable(ColorDrawable(bg))
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < 35) { window.statusBarColor = bg; window.navigationBarColor = bg }
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        if (Build.VERSION.SDK_INT >= 30) {
            val light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (night) 0 else light, light)
        }
    }

    private fun goBack() {
        web.evaluateJavascript("window.R && R.app && R.app.back()") { handled ->
            if (handled != "true") moveTaskToBack(true)
        }
    }

    // Only reached on Android 12 and lower; Android 13+ goes through the OnBackInvokedCallback above.
    @SuppressLint("GestureBackNavigation")
    @Deprecated("Android 12 and lower; Android 13+ uses OnBackInvokedCallback")
    override fun onBackPressed() = goBack()

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_ACCESS) return
        Library.clearCache()
        js("window.onFolders && onFolders()")
    }

    // ---- Editing tags ----

    private val tags by lazy { TagSession(this, library, ::js, ::toast, ::reopen) }

    /**
     * A song's file was rewritten in place. If the player has it open (it's playing, or next, which
     * is opened early), it would go on at the wrong place in the new file, so it opens it again where it was.
     */
    private fun reopen(id: String) = main.post {
        val b = browser ?: return@post
        if (b.playbackState != Player.STATE_READY && b.playbackState != Player.STATE_BUFFERING) return@post
        val next = b.nextMediaItemIndex
        if (b.currentMediaItem?.mediaId == id || (next != C.INDEX_UNSET && b.getMediaItemAt(next).mediaId == id)) { b.stop(); b.prepare() }
    }

    // A song waiting for Android's permission to move it to the trash.
    private var pendingDelete: String? = null

    // An edit waiting for Android's permission to modify the files: the song or folder, and the edit.
    private var pendingEdit: Pair<String, TagEditor.Edit>? = null

    /** Keeps an edit or deletion waiting on Android's prompt, in case the activity is recreated meanwhile. */
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        pendingDelete?.let { outState.putString(STATE_DELETE, it) }
        pendingEdit?.let { (id, edit) ->
            outState.putString(STATE_EDIT, id)
            outState.putBundle(STATE_FIELDS, Bundle().apply { edit.fields.forEach { (k, v) -> putString(k, v) } })
            outState.putBoolean(STATE_NEW_ART, edit.art != null)
            outState.putBoolean(STATE_REMOVE_ART, edit.removeArt)
        }
    }

    private fun restorePending(state: Bundle) {
        pendingDelete = state.getString(STATE_DELETE)
        val id = state.getString(STATE_EDIT) ?: return
        val fields = state.getBundle(STATE_FIELDS)
        val map = TagEditor.FIELDS.keys.mapNotNull { k -> fields?.getString(k)?.let { k to it } }.toMap()
        var art: ByteArray? = null
        if (state.getBoolean(STATE_NEW_ART)) {
            tags.restorePicked()
            art = tags.picked ?: return
        }
        pendingEdit = id to TagEditor.Edit(map, art, state.getBoolean(STATE_REMOVE_ART))
        // After process death the lock starts free; the restored edit holds it until it ends.
        tags.resume()
    }

    @Deprecated("Activity results; this app has no AndroidX activity library")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_DELETE -> {
                val id = pendingDelete
                pendingDelete = null
                if (resultCode == RESULT_OK && id != null) deleted(id)
            }
            REQ_TREE -> {
                val tree = data?.data?.takeIf { resultCode == RESULT_OK }
                if (tree != null) try { access.keep(tree) } catch (e: Exception) { /* not kept; rename asks again */ }
                val rename = pendingRename
                pendingRename = null
                if (rename != null) {
                    val path = pathOf(rename.first).orEmpty()
                    if (access.canRename(path)) applyRename(rename.first, rename.second)
                    else if (tree != null) toast("Renaming needs access to a folder above this one")
                }
            }
            REQ_IMAGE -> {
                val uri = data?.data?.takeIf { resultCode == RESULT_OK }
                // The page waits for an answer either way, so cancelling the picker unlocks Save.
                if (uri != null) tags.loadPicture(uri) else js("window.onArtPicked && onArtPicked(null)")
            }
            REQ_WRITE -> {
                val edit = pendingEdit
                pendingEdit = null
                if (resultCode != RESULT_OK || edit == null) {
                    tags.finish(false)
                    return
                }
                tags.execute {
                    val files = library.files(edit.first, MAX_EDIT)
                    if (files.isEmpty()) tags.finish(false) else tags.apply(files, edit.second)
                }
            }
        }
    }

    /** After a song went to the trash: out of the queue (the next one plays if it was playing), and out of the lists. */
    private fun deleted(id: String) {
        browser?.let { b ->
            for (i in b.mediaItemCount - 1 downTo 0) if (b.getMediaItemAt(i).mediaId == id) b.removeMediaItem(i)
        }
        Library.clearCache()
        toast("Moved to the trash")
        js("window.onDeleted && onDeleted(${JSONObject.quote(id)})")
    }

    private val online by lazy { OnlineArt(this) }
    private val onlineTags by lazy { OnlineTags(online) }

    // Messages for the page sent before it finished loading; sent once it calls ready(). Main thread only.
    private val early = ArrayList<String>()

    private fun js(code: String) = main.post {
        if (isDestroyed) return@post
        if (pageReady) web.evaluateJavascript(code, null) else if (early.size < 50) early.add(code)
    }

    private fun pickTree(path: String) {
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(access.pickIntent(path), REQ_TREE)
        } catch (e: Exception) {
            pendingRename = null
            toast("Couldn't open the folder picker")
        }
    }

    /** Renames the folder, then moves the music folders and playlists that point into it along. */
    /** A folder's or song's file path. */
    private fun pathOf(id: String): String? = when {
        MediaIds.isFolder(id) -> MediaIds.uriOf(id)?.takeIf { it.startsWith("/") }
        MediaIds.isTrack(id) -> library.files(id, 1).firstOrNull()?.path
        else -> null
    }

    private fun applyRename(id: String, name: String) {
        val from = pathOf(id) ?: return
        tags.execute {
            val to = try { access.rename(from, name) } catch (e: Exception) {
                android.util.Log.w("MusicPlayer", "Couldn't rename $from", e)
                toast("Couldn't rename the folder")
                return@execute
            }
            library.moveFolder(from, to)
            playlists.movePaths(from, to)
            Library.clearCache()
            android.media.MediaScannerConnection.scanFile(this, arrayOf(to, from), null, null)
            if (MediaIds.isTrack(id)) { js("window.onTagsChanged && onTagsChanged()"); return@execute }
            js("window.onFolderRenamed && onFolderRenamed(${JSONObject.quote(id)}, ${JSONObject.quote(MediaIds.folder(to))}, ${JSONObject.quote(to.substringAfterLast('/'))})")
        }
    }

    private fun toast(message: String) = js("window.onToast && onToast(${JSONObject.quote(message)})")

    private fun pushAll() {
        pushState()
        pushQueue()
    }

    private fun pushState() {
        val b = browser ?: return
        val meta = b.mediaMetadata
        val dur = b.duration
        val o = JSONObject()
            .put("has", b.mediaItemCount > 0)
            .put("playing", b.isPlaying)
            .put("wants", b.playWhenReady)
            .put("buffering", b.playbackState == Player.STATE_BUFFERING)
            .put("id", b.currentMediaItem?.mediaId ?: "")
            .put("title", (meta.title ?: b.currentMediaItem?.mediaMetadata?.title ?: "").toString())
            .put("artist", (meta.artist ?: meta.albumArtist ?: "").toString())
            .put("pos", b.currentPosition.coerceAtLeast(0))
            .put("dur", if (dur == C.TIME_UNSET) 0 else dur)
            .put("index", b.currentMediaItemIndex)
            .put("canNext", b.hasNextMediaItem())
            .put("shuffle", b.shuffleModeEnabled)
            .put("repeat", Modes.repeatName(b.repeatMode))
        js("window.onState && onState($o)")
    }

    /** A queue as the page shows it: its songs, in the order they'll play. */
    private data class QueueShown(val items: List<MediaItem>, val order: List<Int>, val shuffled: Boolean)

    // The queue the page has; null when it needs the whole of it again. Main thread only.
    private var queueSent: QueueShown? = null

    /**
     * The queue in the order it will play: shuffled while shuffle is on. Each entry keeps its real position, `i`.
     * With the same songs as last time, as when one ends and the next begins, only the current one is sent.
     */
    private fun pushQueue() {
        val b = browser ?: return
        val shuffled = b.shuffleModeEnabled
        val order = ArrayList<Int>()
        val timeline = b.currentTimeline
        if (shuffled && !timeline.isEmpty) {
            var i = timeline.getFirstWindowIndex(true)
            while (i != C.INDEX_UNSET && order.size < timeline.windowCount) {
                order.add(i)
                i = timeline.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
            }
        }
        if (order.size != b.mediaItemCount) { order.clear(); order.addAll(0 until b.mediaItemCount) }
        val queue = QueueShown((0 until b.mediaItemCount).map(b::getMediaItemAt), order, shuffled)
        if (queue == queueSent) {
            js("window.onQueueAt && onQueueAt(${b.currentMediaItemIndex})")
            return
        }
        queueSent = queue
        val list = JSONArray()
        for (i in order) {
            val item = queue.items[i]
            val m = item.mediaMetadata
            list.put(
                JSONObject().put("i", i).put("id", item.mediaId).put("title", (m.title ?: "").toString())
                    .put("artist", (m.artist ?: "").toString()).put("dur", m.durationMs ?: 0L)
                    .put("album", (m.albumTitle ?: "").toString()).put("albumArtist", (m.albumArtist ?: "").toString())
                    .put("genre", (m.genre ?: "").toString())
            )
        }
        js("window.onQueue && onQueue($list, ${b.currentMediaItemIndex}, $shuffled)")
    }

    // What the page asked for before the player connected; run once it does. Main thread only.
    private val pending = ArrayList<(MediaBrowser) -> Unit>()

    /** Runs [action] with the connected player on the main thread, waiting for it to connect if need be. */
    private fun withPlayer(action: (MediaBrowser) -> Unit) = main.post {
        val b = browser
        if (b != null) action(b) else if (pending.size < 50) pending.add(action)
    }

    // The page waits for every bridge call to return, so what takes a moment runs here and answers later.
    private val background = Executors.newCachedThreadPool()
    @Volatile private var searchFor = ""

    private fun inBackground(task: () -> Unit) {
        try {
            background.execute {
                try { task() } catch (e: Exception) { android.util.Log.w("MusicPlayer", "Background work failed", e) }
            }
        } catch (e: RejectedExecutionException) { /* closed: nobody is left to answer */ }
    }

    private fun itemFor(id: String) = MediaItem.Builder().setMediaId(id).build()

    // ---- Undo for the queue changes made on the phone ----
    // Only the page's own taps go through here; Android Auto, Bluetooth and the notification talk to the
    // service directly and are neither tracked nor affected. Kept in memory: an undo doesn't outlive the app.

    /** The queue before a change: its songs' ids, the current one and where it was. */
    private class QueueSnapshot(val ids: List<String>, val index: Int, val positionMs: Long)
    private var undoSnapshot: QueueSnapshot? = null

    /**
     * Remembers the queue, makes [change], then offers Undo on the page ([kind]: replace, add, next or
     * clear). Changing an empty queue by replacing or clearing it has nothing to take back.
     */
    private fun undoable(b: MediaBrowser, kind: String, change: () -> Unit) {
        val before = QueueSnapshot((0 until b.mediaItemCount).map { b.getMediaItemAt(it).mediaId }, b.currentMediaItemIndex, b.currentPosition)
        change()
        if (kind != "clear") reportAdded(b, kind, before.ids.size)
        if (before.ids.isEmpty() && (kind == "replace" || kind == "clear")) return
        undoSnapshot = before
        js("window.onUndoable && onUndoable(${JSONObject.quote(kind)}, ${before.ids.size})")
    }

    /**
     * Tells the page how many songs a change added, once the queue shows it: a folder or playlist is
     * expanded by the service, so the count settles after the call.
     */
    private fun reportAdded(b: MediaBrowser, kind: String, beforeCount: Int) {
        var done = false
        fun report() {
            if (done) return
            done = true
            val n = if (kind == "replace") b.mediaItemCount else b.mediaItemCount - beforeCount
            if (n > 0) js("window.onSongsAdded && onSongsAdded(${JSONObject.quote(kind)}, $n)")
        }
        val listener = object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) { b.removeListener(this); report() }
            }
        }
        b.addListener(listener)
        main.postDelayed({ b.removeListener(listener); report() }, 1500)
    }

    private fun validIndex(i: Int, b: MediaBrowser) = i in 0 until minOf(b.mediaItemCount, MAX_INDEX)

    /** What the page can call. Arguments come from the page, so each is checked. */
    private inner class Bridge {
        @JavascriptInterface fun version(): String = BuildStamp.of(this@MainActivity)

        @JavascriptInterface fun ready() = main.post {
            pageReady = true
            queueSent = null
            early.toList().also { early.clear() }.forEach { web.evaluateJavascript(it, null) }
            pushAll()
            routes.refresh()
        }

        /** "granted", "ask" (not yet asked, or asked once), or "settings" (only the app's settings page can grant it now). */
        @JavascriptInterface fun access(): String = when {
            library.hasAccess() -> "granted"
            getSharedPreferences("app", MODE_PRIVATE).getBoolean("asked", false) &&
                !shouldShowRequestPermissionRationale(Library.PERMISSION) -> "settings"
            else -> "ask"
        }

        /** Asks for access to music, or opens the app's settings page once Android won't ask again. */
        @JavascriptInterface fun requestAccess() = main.post {
            if (access() == "settings") {
                try {
                    startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
                } catch (e: ActivityNotFoundException) {
                    toast("Allow Music and audio for this app in Android's settings")
                }
            } else {
                getSharedPreferences("app", MODE_PRIVATE).edit().putBoolean("asked", true).apply()
                requestPermissions(arrayOf(Library.PERMISSION), REQ_ACCESS)
            }
        }

        /** The chosen music folders, as JSON: [{ id, path, name }]. */
        @JavascriptInterface fun folders(): String {
            val list = JSONArray()
            library.folders().forEach { list.put(JSONObject().put("id", MediaIds.folder(it)).put("path", it).put("name", library.nameOf(it))) }
            return list.toString()
        }

        /** Folders for the chooser: the storage volumes for "", otherwise what's inside [dir]. JSON: [{ path, name, count }]. */
        @JavascriptInterface fun chooserFolders(dir: String): String {
            if (dir.length > MediaIds.MAX_LENGTH || (dir.isNotEmpty() && !dir.startsWith("/"))) return "[]"
            val list = JSONArray()
            library.chooserFolders(dir).forEach { (path, count) ->
                list.put(JSONObject().put("path", path).put("name", library.nameOf(path)).put("count", count))
            }
            return list.toString()
        }

        /** Makes [path] the music folder ([replace]) or adds it to them. */
        @JavascriptInterface fun setFolder(path: String, replace: Boolean) {
            if (path.length > MediaIds.MAX_LENGTH || !library.index().hasMusic(path)) return
            library.setFolder(path, replace)
            js("window.onFolders && onFolders()")
            // Write access too, asked once, so folders inside can be renamed.
            if (!access.covers(path)) main.post { pickTree(path) }
        }

        @JavascriptInterface fun removeFolder(path: String) {
            library.removeFolder(path)
            js("window.onFolders && onFolders()")
        }

        @JavascriptInterface fun refresh() {
            Library.clearCache()
            js("window.onFolders && onFolders()")
        }

        /** Lists a folder; the answer comes back through onBrowse(id, items). */
        @JavascriptInterface fun browse(id: String) {
            if (!MediaIds.isValid(id)) return
            withPlayer { b ->
                val f = b.getChildren(id, 0, Int.MAX_VALUE, null)
                f.addListener({
                    val items = JSONArray()
                    val result = try { f.get() } catch (e: Exception) { null }
                    val ok = result?.resultCode == androidx.media3.session.LibraryResult.RESULT_SUCCESS
                    result?.value?.forEach { item ->
                        items.put(
                            JSONObject().put("id", item.mediaId)
                                .put("name", (item.mediaMetadata.title ?: "").toString())
                                .put("folder", Library.isFolderItem(item))
                                .put("bad", Library.isUnplayable(item.mediaId))
                                .put("sub", (item.mediaMetadata.artist ?: "").toString())
                        )
                    }
                    val isRoot = id == MediaIds.ROOT
                    js("window.onBrowse && onBrowse(${JSONObject.quote(id)}, $items, $ok, $isRoot)")
                }, onMain)
            }
        }

        /**
         * Folders whose name matches [query], and songs whose tags or file name do. Each folder has the
         * folders to open to reach it, from the first screen down, so Back walks up through them.
         */
        @JavascriptInterface fun search(query: String) {
            val q = query.take(200)
            searchFor = q
            inBackground {
                // Typed on since: only the latest is worth looking for.
                if (searchFor != q) return@inBackground
                val (list, songs) = SearchResults(library).find(q, SONG_RESULTS)
                if (searchFor == q) js("window.onSearch && onSearch(${JSONObject.quote(q)}, $list, $songs)")
            }
        }

        /** Plays a folder's tracks from the one tapped, replacing the queue. */
        @JavascriptInterface fun playFrom(folderId: String, trackId: String) {
            if (!MediaIds.isValid(folderId) || MediaIds.isTrack(folderId) || !MediaIds.isTrack(trackId)) return
            withPlayer { b ->
                val f = b.getChildren(folderId, 0, Int.MAX_VALUE, null)
                f.addListener({
                    val tracks = try { f.get().value } catch (e: Exception) { null }?.filterNot(Library::isFolderItem).orEmpty()
                    val start = tracks.indexOfFirst { it.mediaId == trackId }
                    if (start < 0) return@addListener
                    browser?.let { p -> undoable(p, "replace") { p.setMediaItems(tracks, start, 0); p.prepare(); p.play() } }
                }, onMain)
            }
        }

        /** Plays a track or a whole folder now, replacing the queue. */
        @JavascriptInterface fun play(id: String) {
            if (!MediaIds.isFolder(id) && !MediaIds.isTrack(id)) return
            withPlayer { b -> undoable(b, "replace") { b.setMediaItem(itemFor(id)); b.prepare(); b.play() } }
        }

        @JavascriptInterface fun playNext(id: String) {
            if (!MediaIds.isFolder(id) && !MediaIds.isTrack(id)) return
            withPlayer { b ->
                undoable(b, "next") {
                    val at = if (b.mediaItemCount == 0) 0 else b.currentMediaItemIndex + 1
                    b.addMediaItem(at, itemFor(id))
                    if (b.mediaItemCount == 0 || b.playbackState == Player.STATE_IDLE) b.prepare()
                }
            }
        }

        @JavascriptInterface fun enqueue(id: String) {
            if (!MediaIds.isFolder(id) && !MediaIds.isTrack(id)) return
            withPlayer { b ->
                undoable(b, "add") {
                    b.addMediaItem(itemFor(id))
                    if (b.playbackState == Player.STATE_IDLE) b.prepare()
                }
            }
        }

        // ---- Playlists ----

        /** Every playlist: [{id, name, art, device}], art being the first song's id for its picture; device ones are read only. */
        @JavascriptInterface fun playlists(): String {
            val idx = library.index()
            val list = JSONArray()
            playlists.list().forEach { p ->
                val art = p.firstPath?.let { idx.trackAt(it) }?.let { library.songId(it) } ?: ""
                list.put(JSONObject().put("id", p.id).put("name", p.name).put("art", art).put("device", playlists.isDevice(p.id)))
            }
            return list.toString()
        }

        /**
         * One playlist: {name, songs: [{i, id, name, sub, dur, gone}]}, i being the song's place in the
         * file; a song whose file is gone has no id. "{}" if there's no such playlist.
         */
        @JavascriptInterface fun playlist(id: String): String {
            val p = playlists.read(id) ?: return "{}"
            val songs = JSONArray()
            library.playlistSongs(p).forEachIndexed { i, song ->
                val e = p.entries[i]
                val o = JSONObject().put("i", i)
                if (song != null) {
                    o.put("id", song.mediaId).put("name", (song.mediaMetadata.title ?: "").toString())
                        .put("sub", (song.mediaMetadata.artist ?: "").toString())
                        .put("bad", Library.isUnplayable(song.mediaId))
                        .put("dur", song.mediaMetadata.durationMs ?: 0L)
                } else {
                    o.put("gone", true).put("name", e.title.ifEmpty { e.path.substringAfterLast('/') })
                }
                songs.put(o)
            }
            return JSONObject().put("name", p.name).put("songs", songs).put("device", playlists.isDevice(id)).toString()
        }

        /** Makes a playlist, with the song or folder [addId] in it if given; its id, or "" if it failed. */
        @JavascriptInterface fun newPlaylist(name: String, addId: String): String {
            val id = playlists.create(name.take(200)) ?: run { toast("Couldn't make the playlist"); return "" }
            if (addId.isNotEmpty()) addToPlaylist(id, addId) else toast("Playlist made")
            return id
        }

        @JavascriptInterface fun addToPlaylist(id: String, itemId: String) {
            if (!MediaIds.isFolder(itemId) && !MediaIds.isTrack(itemId)) return
            val entries = library.playlistEntries(listOf(itemId))
            val name = playlists.read(id)?.name ?: return
            if (entries.isNotEmpty() && playlists.add(id, entries)) toast("Added to $name")
            else toast("Couldn't add to $name")
        }

        /** Makes a playlist of the queue as it stands, in play order as listed. */
        @JavascriptInterface fun saveQueue(name: String) = withPlayer { b ->
            val ids = (0 until b.mediaItemCount).map { b.getMediaItemAt(it).mediaId }.filter(MediaIds::isTrack)
            Thread {
                val id = playlists.create(name.take(200))
                val entries = library.playlistEntries(ids)
                if (id != null && entries.isNotEmpty() && playlists.add(id, entries)) toast("Saved as ${name.take(200)}")
                else toast("Couldn't save the queue")
            }.start()
        }

        @JavascriptInterface fun removeFromPlaylist(id: String, index: Int) { playlists.removeAt(id, index) }

        @JavascriptInterface fun movePlaylistItem(id: String, from: Int, to: Int) { playlists.move(id, from, to) }

        @JavascriptInterface fun renamePlaylist(id: String, name: String) { playlists.rename(id, name.take(200)) }

        @JavascriptInterface fun deletePlaylist(id: String) { playlists.delete(id) }

        /** Plays a playlist from its [index]th song (its place in the file), replacing the queue. */
        @JavascriptInterface fun playPlaylist(id: String, index: Int) {
            val p = playlists.read(id) ?: return
            val songs = library.playlistSongs(p)
            val tracks = songs.filterNotNull().map { Library.queueItem(it) }
            if (tracks.isEmpty()) return
            // Its place among the songs still there.
            val start = songs.take(index.coerceIn(0, songs.size)).count { it != null }.coerceAtMost(tracks.size - 1)
            withPlayer { b -> undoable(b, "replace") { b.setMediaItems(tracks, start, 0); b.prepare(); b.play() } }
        }

        @JavascriptInterface fun enqueuePlaylist(id: String) {
            if (playlists.read(id) == null) return
            withPlayer { b ->
                undoable(b, "add") {
                    b.addMediaItem(itemFor(MediaIds.playlist(id)))
                    if (b.playbackState == Player.STATE_IDLE) b.prepare()
                }
            }
        }

        @JavascriptInterface fun jump(i: Int) = withPlayer { b ->
            if (validIndex(i, b)) { b.seekTo(i, 0); b.prepare(); b.play() }
        }

        @JavascriptInterface fun move(from: Int, to: Int) = withPlayer { b ->
            if (validIndex(from, b) && validIndex(to, b)) b.moveMediaItem(from, to)
        }

        /** Makes [trackId]'s picture [folderId]'s cover (empty: the first one found); no file is changed. */
        @JavascriptInterface fun setFolderCover(folderId: String, trackId: String) {
            if (!MediaIds.isFolder(folderId) || !MediaIds.isValid(folderId)) return
            if (trackId.isNotEmpty() && (!MediaIds.isTrack(trackId) || !MediaIds.isValid(trackId))) return
            FolderCovers.set(folderId, trackId)
            Library.forgetFolderArt(folderId)
        }

        /** How many albums a folder's songs are from, from the library index (no files read). */
        @JavascriptInterface fun folderAlbums(id: String): Int =
            if (!MediaIds.isFolder(id) || !MediaIds.isValid(id)) 0 else FolderCovers.albums(library.files(id, MAX_EDIT)).size

        /**
         * What the tag editor opens with for a song or folder: { folder, count, file, guess, covers }. The
         * page waits for this, so no file is read; the tags come from [readTags].
         */
        @JavascriptInterface fun tagsOf(id: String): String {
            if (!MediaIds.isValid(id)) return "{}"
            tags.clearPicked()
            return tags.describe(id, library.files(id, MAX_EDIT)).toString()
        }

        /** Reads the tags behind [tagsOf]; answers onTagFields(request, { fields, guess, readError }) unless a later request came. */
        @JavascriptInterface fun readTags(id: String, request: Int) {
            if (MediaIds.isValid(id)) tags.readFields(id, request)
        }

        /** What's known about a song's file on disk: answers onFileInfo(id, [[label, value], ...]), empty if it can't be read. */
        @JavascriptInterface fun fileInfo(id: String) {
            if (!MediaIds.isTrack(id) || !MediaIds.isValid(id)) return
            inBackground {
                val rows = try {
                    library.files(id, 1).firstOrNull()?.let { t -> CardReads.shared.afterPlayback { FileDetails.of(t) } }
                } catch (e: Exception) { null }
                js("window.onFileInfo && onFileInfo(${JSONObject.quote(id)}, ${rows ?: "[]"})")
            }
        }

        /** Whether covers can be looked up online now: only on Wi-Fi. */
        @JavascriptInterface fun onWifi(): Boolean = online.onWifi()

        /** Genre options for the editor, from Android's media library: answers onGenreOptions(id, list). */
        @JavascriptInterface fun genreOptions(id: String) {
            if (!MediaIds.isValid(id)) return
            tags.lookUp {
                val list = try { tags.genres(id, library.files(id, MAX_EDIT)) } catch (e: Exception) { org.json.JSONArray() }
                js("window.onGenreOptions && onGenreOptions(${JSONObject.quote(id)}, $list)")
            }
        }

        /**
         * Looks up a song's tags online (or with [album] true, an album's); answers
         * onTagResults(list, message), list null when nothing could be asked.
         */
        @JavascriptInterface fun lookupTags(artist: String, title: String, albumName: String, album: Boolean) {
            tags.online {
                val (list, message) = try {
                    if (!online.onWifi()) null to "Connect to Wi-Fi to look up tags"
                    else {
                        val r = onlineTags.search(artist.take(200), title.take(200), albumName.take(200), album)
                        val arr = org.json.JSONArray()
                        r.matches.forEach { arr.put(it.json()) }
                        // A source that didn't answer only matters when nothing was found.
                        arr to if (r.matches.isNotEmpty() || r.failed.isEmpty()) "" else r.failed.joinToString(" and ") + " didn't answer. Try again in a minute."
                    }
                } catch (e: Exception) {
                    android.util.Log.w("MusicPlayer", "Tag lookup failed", e)
                    null to "iTunes and MusicBrainz aren't answering right now. Try again in a minute."
                }
                js("window.onTagResults && onTagResults(${list ?: "null"}, ${JSONObject.quote(message)})")
            }
        }

        /** Downloads the chosen online cover into the edit, as if picked from the phone. */
        @JavascriptInterface fun useOnlineArtwork(groupId: String) {
            tags.online {
                try {
                    if (!online.onWifi()) throw IllegalStateException()
                    val bytes = online.download(groupId)
                    tags.loadPicture { java.io.ByteArrayInputStream(bytes) }
                } catch (e: Exception) {
                    toast("Couldn't download that cover")
                    js("window.onArtPicked && onArtPicked(null)")
                }
            }
        }

        /**
         * Moves a song's file to the trash (restorable from the Files app for 30 days, then removed)
         * after Android asks the user.
         */
        @JavascriptInterface fun deleteFile(id: String) {
            if (!MediaIds.isTrack(id) || !MediaIds.isValid(id)) return
            if (tags.busy) { toast("Wait for the tags to finish saving"); return }
            val t = library.files(id, 1).firstOrNull() ?: return
            main.post {
                if (Build.VERSION.SDK_INT < 30) { toast("Deleting needs Android 11 or newer"); return@post }
                pendingDelete = id
                val pi = android.provider.MediaStore.createTrashRequest(contentResolver, listOf(library.contentUri(t.id)), true)
                try {
                    @Suppress("DEPRECATION")
                    startIntentSenderForResult(pi.intentSender, REQ_DELETE, null, 0, 0, 0)
                } catch (e: Exception) {
                    pendingDelete = null
                    toast("Couldn't ask to delete the file")
                }
            }
        }

        /** Renames a folder on the device, asking for access to the folder above it first if needed. */
        @JavascriptInterface fun renameFolder(id: String, name: String) {
            val path = MediaIds.uriOf(id)?.takeIf { MediaIds.isFolder(id) && it.startsWith("/") } ?: return
            if (!FolderAccess.validName(name)) { toast("That name can't be used for a folder"); return }
            if (name.trim() == path.substringAfterLast('/')) return
            if (access.canRename(path)) { applyRename(id, name); return }
            main.post {
                pendingRename = id to name
                pickTree(path.substringBeforeLast('/'))
            }
        }

        /** Renames a song's file, keeping its extension; asks for access to its folder first if needed. */
        @JavascriptInterface fun renameFile(id: String, name: String) {
            if (!MediaIds.isTrack(id)) return
            if (tags.busy) { toast("Wait for the tags to finish saving"); return }
            val path = pathOf(id) ?: return
            val ext = path.substringAfterLast('/').substringAfterLast('.', "")
            val base = name.trim().let { if (ext.isNotEmpty() && it.endsWith(".$ext", true)) it.dropLast(ext.length + 1) else it }
            val full = if (ext.isEmpty()) base else "$base.$ext"
            if (base.isEmpty() || !FolderAccess.validName(full)) { toast("That name can't be used for a file"); return }
            if (full == path.substringAfterLast('/')) return
            if (access.canRename(path)) { applyRename(id, full); return }
            main.post {
                pendingRename = id to full
                pickTree(path.substringBeforeLast('/'))
            }
        }

        /** Opens the picture picker; the choice comes back in onArtPicked(preview). */
        @JavascriptInterface fun pickArtwork() = main.post {
            val intent = if (Build.VERSION.SDK_INT >= 33) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
            else Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_IMAGE)
            } catch (e: ActivityNotFoundException) {
                toast("No app to pick a picture with")
                js("window.onArtPicked && onArtPicked(null)")
            }
        }

        /** Whether a tag save is under way; the editor and Delete wait for it. */
        @JavascriptInterface fun tagsBusy(): Boolean = tags.busy

        /**
         * Saves [json] ({ fields: {name: value}, art: "keep" | "new" | "remove" }) to a song or every
         * song in a folder, after Android asks the user's permission to modify them. Refused while
         * another save is under way.
         */
        @JavascriptInterface fun saveTags(id: String, json: String) {
            if (!tags.begin()) {
                toast("Still saving the last edit")
                return
            }
            if (!MediaIds.isValid(id)) { tags.finish(false); return }
            val req = try { JSONObject(json) } catch (e: Exception) { tags.finish(false); return }
            val fieldsJson = req.optJSONObject("fields") ?: JSONObject()
            val fields = TagEditor.FIELDS.keys.filter { fieldsJson.has(it) }.associateWith { fieldsJson.optString(it).take(500) }
            val artMode = req.optString("art", "keep")
            val edit = TagEditor.Edit(fields, if (artMode == "new") tags.picked else null, artMode == "remove")
            if (fields.isEmpty() && edit.art == null && !edit.removeArt) { tags.finish(false); return }
            if (Build.VERSION.SDK_INT < 30) {
                toast("Editing tags needs Android 11 or newer")
                tags.finish(false)
                return
            }
            // Android checks every file before it answers, so neither the page nor the UI waits for it.
            try {
                tags.execute {
                    val pi = try {
                        val files = library.files(id, MAX_EDIT)
                        if (files.isEmpty()) { tags.finish(false); return@execute }
                        android.provider.MediaStore.createWriteRequest(contentResolver, files.map { library.contentUri(it.id) })
                    } catch (e: Exception) {
                        toast("Couldn't ask to modify the files")
                        tags.finish(false)
                        return@execute
                    }
                    main.post { askToWrite(id, edit, pi) }
                }
            } catch (e: java.util.concurrent.RejectedExecutionException) {
                tags.finish(false)
            }
        }

        private fun askToWrite(id: String, edit: TagEditor.Edit, pi: android.app.PendingIntent) {
            // The activity went away meanwhile; the save must not stay locked.
            if (isDestroyed) { tags.finish(false); return }
            pendingEdit = id to edit
            try {
                @Suppress("DEPRECATION")
                startIntentSenderForResult(pi.intentSender, REQ_WRITE, null, 0, 0, 0)
            } catch (e: Exception) {
                pendingEdit = null
                toast("Couldn't ask to modify the files")
                tags.finish(false)
            }
        }

        /** The equaliser: its bands, the presets, and what's set now. */
        @JavascriptInterface fun eq(): String {
            val st = Eq.State.decode(getSharedPreferences(PlaybackService.EQ_PREFS, MODE_PRIVATE).getString(PlaybackService.EQ_KEY, null))
            val presets = JSONArray()
            Eq.PRESETS.forEach { p ->
                presets.put(JSONObject().put("name", p.name).put("preamp", p.preamp.toDouble()).put("gains", JSONArray(p.gains.map { it.toDouble() })))
            }
            return JSONObject().put("bands", JSONArray(Eq.BANDS.toList())).put("max", Eq.MAX_DB.toDouble()).put("presets", presets)
                .put("on", st.on).put("preset", st.preset).put("preamp", st.preamp.toDouble())
                .put("gains", JSONArray(st.gains.map { it.toDouble() })).toString()
        }

        /** Sets the equaliser; the player picks it up straight away. */
        @JavascriptInterface fun setEq(on: Boolean, preset: String, preamp: Double, gains: String) {
            val g = gains.split(',').mapNotNull { it.toFloatOrNull() }
            if (g.size != Eq.BANDS.size) return
            val st = Eq.State(on, preset.take(40), g.map(Eq::clamp).toFloatArray(), Eq.clamp(preamp.toFloat()))
            getSharedPreferences(PlaybackService.EQ_PREFS, MODE_PRIVATE).edit().putString(PlaybackService.EQ_KEY, st.encode()).apply()
        }

        /** How many seconds songs blend into each other; 0 is off. */
        @JavascriptInterface fun crossfade(): Int =
            Crossfade.clamp(getSharedPreferences(PlaybackService.CROSSFADE_PREFS, MODE_PRIVATE).getInt(PlaybackService.CROSSFADE_KEY, 0))

        /** Sets the crossfade; the player picks it up straight away. */
        @JavascriptInterface fun setCrossfade(seconds: Int) {
            getSharedPreferences(PlaybackService.CROSSFADE_PREFS, MODE_PRIVATE).edit()
                .putInt(PlaybackService.CROSSFADE_KEY, Crossfade.clamp(seconds)).apply()
        }

        /** The sleep timer: when it stops (0 off, -1 at the end of this song) and whether it finishes the song. */
        @JavascriptInterface fun sleep(): String {
            val p = getSharedPreferences(PlaybackService.SLEEP_PREFS, MODE_PRIVATE)
            return JSONObject().put("end", p.getLong(PlaybackService.SLEEP_END, 0))
                .put("finish", p.getBoolean(PlaybackService.SLEEP_FINISH, false)).toString()
        }

        /** Starts the sleep timer for [minutes], or turns it off with 0. */
        @JavascriptInterface fun setSleep(minutes: Int) {
            val end = if (minutes > 0) System.currentTimeMillis() + minutes.coerceAtMost(24 * 60) * 60_000L else 0L
            getSharedPreferences(PlaybackService.SLEEP_PREFS, MODE_PRIVATE).edit().putLong(PlaybackService.SLEEP_END, end).apply()
        }

        @JavascriptInterface fun setSleepFinish(on: Boolean) {
            getSharedPreferences(PlaybackService.SLEEP_PREFS, MODE_PRIVATE).edit().putBoolean(PlaybackService.SLEEP_FINISH, on).apply()
        }

        /** The theme: "light" or "dark". */
        @JavascriptInterface fun theme(): String = themeMode()

        @JavascriptInterface fun setTheme(mode: String) {
            if (mode != "light" && mode != "dark") return
            ui.edit().putString("theme", mode).apply()
            main.post { applyTheme() }
        }

        /** The colour theme's id, or "" for the default. */
        @JavascriptInterface fun palette(): String = this@MainActivity.palette()

        /** Picks a colour theme; [bgLight] is "" for one that has no light set. */
        @JavascriptInterface fun setPalette(id: String, bgDark: String, bgLight: String) {
            val hex = Regex("#[0-9a-fA-F]{6}")
            if (!id.matches(Regex("[a-z]{1,20}")) || !bgDark.matches(hex) || (bgLight.isNotEmpty() && !bgLight.matches(hex))) return
            ui.edit().putString("palette", id).putString("bgDark", bgDark).putString("bgLight", bgLight).apply()
            main.post { applyTheme() }
        }

        /** Sends the queue again, after a drag that didn't move anything. */
        @JavascriptInterface fun refreshQueue() = main.post { queueSent = null; pushQueue() }

        @JavascriptInterface fun removeAt(i: Int) = withPlayer { b ->
            if (validIndex(i, b)) b.removeMediaItem(i)
        }

        @JavascriptInterface fun clearQueue() = withPlayer { b -> undoable(b, "clear") { b.clearMediaItems() } }

        /** Takes back the last change offered for undo: the queue, its current song and position return. */
        @JavascriptInterface fun undo() = withPlayer { b ->
            val s = undoSnapshot ?: return@withPlayer
            undoSnapshot = null
            if (s.ids.isEmpty()) { b.clearMediaItems(); return@withPlayer }
            b.setMediaItems(s.ids.map { itemFor(it) }, s.index.coerceIn(0, s.ids.size - 1), s.positionMs)
            b.prepare()
        }

        /** The Previous queue line was dismissed: nothing to undo any more. */
        @JavascriptInterface fun forgetUndo() = main.post { undoSnapshot = null }

        @JavascriptInterface fun toggle() = withPlayer { b ->
            if (b.playWhenReady) b.pause() else {
                if (b.playbackState == Player.STATE_IDLE) b.prepare()
                if (b.playbackState == Player.STATE_ENDED) b.seekToDefaultPosition()
                b.play()
            }
        }

        @JavascriptInterface fun shuffle() = withPlayer { b -> b.shuffleModeEnabled = !b.shuffleModeEnabled }
        @JavascriptInterface fun repeat() = withPlayer { b -> b.repeatMode = Modes.nextRepeat(b.repeatMode) }

        @JavascriptInterface fun next() = withPlayer { b -> b.seekToNext() }
        @JavascriptInterface fun prev() = withPlayer { b -> b.seekToPrevious() }

        @JavascriptInterface fun seek(ms: Double) = withPlayer { b ->
            if (!ms.isNaN() && b.duration != C.TIME_UNSET) b.seekTo(ms.toLong().coerceIn(0, b.duration))
        }
    }
}

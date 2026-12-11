package app.musicplayer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.res.Configuration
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

        /** The most songs one folder edit changes. */
        private const val MAX_EDIT = 500
        // Most queue positions accepted from the page.
        private const val MAX_INDEX = QueueState.MAX_TRACKS * 2
        private const val TICK_MS = 500L
    }

    private lateinit var root: FrameLayout
    private lateinit var web: WebView
    private lateinit var library: Library
    private lateinit var routes: OutputRoutes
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
        // Folder grants from the earlier folder-picker version aren't used any more.
        contentResolver.persistedUriPermissions.forEach {
            try { contentResolver.releasePersistableUriPermission(it.uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (e: SecurityException) { /* gone */ }
        }
        routes = OutputRoutes(this) { label -> js("window.onOutput && onOutput(${JSONObject.quote(label)})") }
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
                    else contentResolver.openInputStream(ArtworkProvider.uriFor(id))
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

    private fun applyTheme() {
        val night = themeMode() == "dark"
        val bg = getColor(if (night) R.color.dark_bg else R.color.light_bg)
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

    private val tags by lazy { TagEditor(this) }
    private val tagWork = java.util.concurrent.Executors.newSingleThreadExecutor()

    // The picture chosen for the edit being made, scaled down and as JPEG; cleared when an edit starts.
    @Volatile private var pickedArt: ByteArray? = null

    // A song waiting for Android's permission to move it to the trash.
    private var pendingDelete: String? = null

    // An edit waiting for Android's permission to modify the files.
    private var pendingEdit: Pair<List<LibraryIndex.Track>, TagEditor.Edit>? = null

    @Deprecated("Activity results; this app has no AndroidX activity library")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_DELETE -> {
                val id = pendingDelete
                pendingDelete = null
                if (resultCode == RESULT_OK && id != null) deleted(id)
            }
            REQ_IMAGE -> data?.data?.takeIf { resultCode == RESULT_OK }?.let { uri -> tagWork.execute { loadPicture(uri) } }
            REQ_WRITE -> {
                val edit = pendingEdit
                pendingEdit = null
                if (resultCode != RESULT_OK || edit == null) {
                    js("window.onTagsSaved && onTagsSaved(false)")
                    return
                }
                tagWork.execute { applyEdit(edit.first, edit.second) }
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

    private fun loadPicture(uri: android.net.Uri) = loadPicture { contentResolver.openInputStream(uri) }

    /** Scales a picture to fit ArtSize.MAX as JPEG, keeps it for the edit, and shows it in the editor. */
    private fun loadPicture(open: () -> java.io.InputStream?) {
        try {
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open()?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
            val (w, h) = ArtSize.fit(bounds.outWidth, bounds.outHeight)
            if (w == 0) throw IllegalArgumentException()
            var sample = 1
            while (bounds.outWidth / (sample * 2) >= w) sample *= 2
            val raw = open()?.use {
                android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: throw IllegalArgumentException()
            val bmp = android.graphics.Bitmap.createScaledBitmap(raw, w, h, true)
            val out = java.io.ByteArrayOutputStream()
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
            val bytes = out.toByteArray()
            pickedArt = bytes
            val preview = "data:image/jpeg;base64," + android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
            js("window.onArtPicked && onArtPicked(${JSONObject.quote(preview)})")
        } catch (e: Exception) {
            toast("Couldn't open that picture")
        }
    }

    private val online by lazy { OnlineArt(this) }

    private fun applyEdit(files: List<LibraryIndex.Track>, edit: TagEditor.Edit) {
        var failed = 0
        for ((n, t) in files.withIndex()) {
            if (files.size > 1) js("window.onTagsProgress && onTagsProgress(${n + 1}, ${files.size})")
            try {
                tags.write(library.contentUri(t.id), t.path, edit)
            } catch (e: Exception) {
                android.util.Log.w("MusicPlayer", "Couldn't save tags to ${t.fileName}", e)
                failed++
            }
        }
        // The library is read again once Android has re-read the changed files.
        val paths = files.map { it.path }.toTypedArray()
        val left = java.util.concurrent.atomic.AtomicInteger(paths.size)
        val done = Runnable {
            Library.clearCache()
            files.forEach { t ->
                val name = Covers.cacheName(library.contentUri(t.id).toString())
                java.io.File(cacheDir, "art/$name.jpg").delete()
                java.io.File(cacheDir, "art/$name.none").delete()
            }
            val ok = files.size - failed
            toast(
                if (failed == 0) (if (ok == 1) "Saved" else "Saved $ok songs")
                else "Saved $ok, couldn't save $failed"
            )
            js("window.onTagsSaved && onTagsSaved(true)")
            js("window.onFolders && onFolders()")
        }
        android.media.MediaScannerConnection.scanFile(this, paths, null) { _, _ -> if (left.decrementAndGet() == 0) done.run() }
    }

    // Messages for the page sent before it finished loading; sent once it calls ready(). Main thread only.
    private val early = ArrayList<String>()

    private fun js(code: String) = main.post {
        if (isDestroyed) return@post
        if (pageReady) web.evaluateJavascript(code, null) else if (early.size < 50) early.add(code)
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

    /** The queue in the order it will play: shuffled while shuffle is on. Each entry keeps its real position, `i`. */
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
        val list = JSONArray()
        for (i in order) {
            val item = b.getMediaItemAt(i)
            val m = item.mediaMetadata
            list.put(
                JSONObject().put("i", i).put("id", item.mediaId).put("title", (m.title ?: "").toString())
                    .put("artist", (m.artist ?: "").toString()).put("dur", m.durationMs ?: 0L)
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

    private fun itemFor(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun validIndex(i: Int, b: MediaBrowser) = i in 0 until minOf(b.mediaItemCount, MAX_INDEX)

    /** What the page can call. Arguments come from the page, so each is checked. */
    private inner class Bridge {
        @JavascriptInterface fun ready() = main.post {
            pageReady = true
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
            // Bridge calls arrive on a background thread, so the search doesn't hold up the UI.
            val chosen = library.folders()
            val list = JSONArray()
            library.searchFolders(q).forEach { dir ->
                val root = chosen.firstOrNull { dir == it || dir.startsWith("$it/") } ?: return@forEach
                // With one music folder its contents are the first screen, so the chain starts below it.
                val chainStart = if (chosen.size == 1) root else root.substringBeforeLast('/')
                if (dir == chainStart) return@forEach
                val chain = JSONArray()
                var d = chainStart
                dir.removePrefix("$chainStart/").split('/').forEach { part ->
                    d = "$d/$part"
                    chain.put(JSONObject().put("id", MediaIds.folder(d)).put("name", library.nameOf(d)))
                }
                val parent = dir.substringBeforeLast('/')
                list.put(
                    JSONObject().put("id", MediaIds.folder(dir)).put("name", library.nameOf(dir))
                        .put("where", if (parent.length > chainStart.length) parent.removePrefix("$chainStart/") else "")
                        .put("count", library.countBelow(dir)).put("chain", chain)
                )
            }
            val songs = JSONArray()
            library.searchSongs(q, SONG_RESULTS).forEach { t ->
                val root = chosen.firstOrNull { t.dir == it || t.dir.startsWith("$it/") } ?: return@forEach
                val top = if (chosen.size == 1) root else root.substringBeforeLast('/')
                songs.put(
                    JSONObject().put("id", library.songId(t)).put("name", t.title.ifBlank { t.fileName })
                        .put("sub", t.artist).put("folder", MediaIds.folder(t.dir))
                        .put("where", if (t.dir.length > top.length) t.dir.removePrefix("$top/") else "")
                        .put("bad", Library.isUnplayable(library.songId(t)))
                )
            }
            main.post { js("window.onSearch && onSearch(${JSONObject.quote(q)}, $list, $songs)") }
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
                    browser?.run {
                        setMediaItems(tracks, start, 0)
                        prepare()
                        play()
                    }
                }, onMain)
            }
        }

        /** Plays a track or a whole folder now, replacing the queue. */
        @JavascriptInterface fun play(id: String) {
            if (!MediaIds.isFolder(id) && !MediaIds.isTrack(id)) return
            withPlayer { b -> b.setMediaItem(itemFor(id)); b.prepare(); b.play() }
        }

        @JavascriptInterface fun playNext(id: String) {
            if (!MediaIds.isFolder(id) && !MediaIds.isTrack(id)) return
            withPlayer { b ->
                val at = if (b.mediaItemCount == 0) 0 else b.currentMediaItemIndex + 1
                b.addMediaItem(at, itemFor(id))
                if (b.mediaItemCount == 0 || b.playbackState == Player.STATE_IDLE) b.prepare()
                toast("Playing next")
            }
        }

        @JavascriptInterface fun enqueue(id: String) {
            if (!MediaIds.isFolder(id) && !MediaIds.isTrack(id)) return
            withPlayer { b ->
                b.addMediaItem(itemFor(id))
                if (b.playbackState == Player.STATE_IDLE) b.prepare()
                toast("Added to queue")
            }
        }

        @JavascriptInterface fun jump(i: Int) = withPlayer { b ->
            if (validIndex(i, b)) { b.seekTo(i, 0); b.prepare(); b.play() }
        }

        @JavascriptInterface fun move(from: Int, to: Int) = withPlayer { b ->
            if (validIndex(from, b) && validIndex(to, b)) b.moveMediaItem(from, to)
        }

        /**
         * What the tag editor shows for a song (its tags) or a folder (how many songs, and the
         * artist and album when they're all the same).
         */
        @JavascriptInterface fun tagsOf(id: String): String {
            if (!MediaIds.isValid(id)) return "{}"
            pickedArt = null
            val o = JSONObject().put("folder", MediaIds.isFolder(id))
            val files = library.files(id, MAX_EDIT)
            o.put("count", files.size)
            if (MediaIds.isTrack(id)) {
                val t = files.firstOrNull() ?: return o.toString()
                val fields = JSONObject()
                try {
                    val (values, hasArt) = tags.read(t.path)
                    values.forEach { (k, v) -> fields.put(k, v) }
                    o.put("hasArt", hasArt)
                } catch (e: Exception) {
                    fields.put("title", t.title).put("artist", t.artist).put("album", t.album)
                    o.put("readError", true)
                }
                o.put("fields", fields).put("file", t.fileName)
            } else {
                val fields = JSONObject()
                files.map { it.artist }.distinct().singleOrNull()?.let { fields.put("artist", it) }
                files.map { it.album }.distinct().singleOrNull()?.let { fields.put("album", it) }
                o.put("fields", fields)
            }
            return o.toString()
        }

        /** Whether covers can be looked up online now: only on Wi-Fi. */
        @JavascriptInterface fun onWifi(): Boolean = online.onWifi()

        /** Looks up covers online; answers onArtResults(list) or onArtResults(null, message). */
        @JavascriptInterface fun findArtwork(artist: String, album: String, title: String) {
            tagWork.execute {
                val result = try {
                    if (!online.onWifi()) null to "Connect to Wi-Fi to look up covers"
                    else online.search(artist.take(200), album.take(200), title.take(200)) to null
                } catch (e: Exception) {
                    android.util.Log.w("MusicPlayer", "Cover search failed", e)
                    null to "MusicBrainz isn't answering right now. Try again in a minute."
                }
                js("window.onArtResults && onArtResults(${result.first ?: "null"}, ${JSONObject.quote(result.second ?: "")})")
            }
        }

        /** Downloads the chosen online cover into the edit, as if picked from the phone. */
        @JavascriptInterface fun useOnlineArtwork(groupId: String) {
            tagWork.execute {
                try {
                    if (!online.onWifi()) throw IllegalStateException()
                    val bytes = online.download(groupId)
                    loadPicture { java.io.ByteArrayInputStream(bytes) }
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

        /** Opens the picture picker; the choice comes back in onArtPicked(preview). */
        @JavascriptInterface fun pickArtwork() = main.post {
            val intent = if (Build.VERSION.SDK_INT >= 33) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
            else Intent(Intent.ACTION_GET_CONTENT).setType("image/*")
            try {
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQ_IMAGE)
            } catch (e: ActivityNotFoundException) {
                toast("No app to pick a picture with")
            }
        }

        /**
         * Saves [json] ({ fields: {name: value}, art: "keep" | "new" | "remove" }) to a song or every
         * song in a folder, after Android asks the user's permission to modify them.
         */
        @JavascriptInterface fun saveTags(id: String, json: String) {
            if (!MediaIds.isValid(id)) return
            val req = try { JSONObject(json) } catch (e: Exception) { return }
            val fieldsJson = req.optJSONObject("fields") ?: JSONObject()
            val fields = TagEditor.FIELDS.keys.filter { fieldsJson.has(it) }.associateWith { fieldsJson.optString(it).take(500) }
            val artMode = req.optString("art", "keep")
            val edit = TagEditor.Edit(fields, if (artMode == "new") pickedArt else null, artMode == "remove")
            val files = library.files(id, MAX_EDIT)
            if (files.isEmpty() || (fields.isEmpty() && edit.art == null && !edit.removeArt)) {
                js("window.onTagsSaved && onTagsSaved(false)")
                return
            }
            main.post {
                if (Build.VERSION.SDK_INT < 30) {
                    toast("Editing tags needs Android 11 or newer")
                    js("window.onTagsSaved && onTagsSaved(false)")
                    return@post
                }
                pendingEdit = files to edit
                val pi = android.provider.MediaStore.createWriteRequest(contentResolver, files.map { library.contentUri(it.id) })
                try {
                    @Suppress("DEPRECATION")
                    startIntentSenderForResult(pi.intentSender, REQ_WRITE, null, 0, 0, 0)
                } catch (e: Exception) {
                    pendingEdit = null
                    toast("Couldn't ask to modify the files")
                    js("window.onTagsSaved && onTagsSaved(false)")
                }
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

        /** The theme: "light" or "dark". */
        @JavascriptInterface fun theme(): String = themeMode()

        @JavascriptInterface fun setTheme(mode: String) {
            if (mode != "light" && mode != "dark") return
            ui.edit().putString("theme", mode).apply()
            main.post { applyTheme() }
        }

        /** Sends the queue again, after a drag that didn't move anything. */
        @JavascriptInterface fun refreshQueue() = main.post { pushQueue() }

        @JavascriptInterface fun removeAt(i: Int) = withPlayer { b ->
            if (validIndex(i, b)) b.removeMediaItem(i)
        }

        @JavascriptInterface fun clearQueue() = withPlayer { b -> b.clearMediaItems() }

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

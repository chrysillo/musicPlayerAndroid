package app.musicplayer

/**
 * Every track Android's media library knows about, arranged by storage volume and folder. Pure,
 * so the folder logic is unit-tested; [Library] fills it from MediaStore.
 */
class LibraryIndex(tracks: List<Track>, volumes: List<Volume>) {
    data class Track(
        val id: Long, val path: String, val title: String, val artist: String,
        val album: String, val durationMs: Long, val genre: String = ""
    ) {
        val dir: String get() = path.substringBeforeLast('/')
        val fileName: String get() = path.substringAfterLast('/')
    }

    /** A genre; [key] is the same however its name is spelled ("Pop/Rock", "Pop / Rock"). */
    data class Genre(val key: String, val name: String, val tracks: List<Track>)

    /** A storage volume: its top folder ("/storage/emulated/0", "/storage/9016-4EF8") and name. */
    data class Volume(val path: String, val name: String)

    private val byId = HashMap<Long, Track>()
    private val byPath = HashMap<String, Track>()
    private val tracksIn = HashMap<String, MutableList<Track>>()
    private val subdirs = HashMap<String, MutableSet<String>>()
    private val volumeList: List<Volume>
    // Tracks in each folder and everything below it.
    private val counts = HashMap<String, Int>()

    init {
        val known = volumes.associateBy { it.path.trimEnd('/') }.toMutableMap()
        for (t in tracks) {
            if (!Formats.isAudio(t.fileName, null)) continue
            val volume = known.keys.firstOrNull { t.path.startsWith("$it/") }
                ?: guessVolume(t.path)?.also { known[it] = Volume(it, defaultName(it)) }
                ?: continue
            byId[t.id] = t
            byPath[t.path] = t
            tracksIn.getOrPut(t.dir) { ArrayList() }.add(t)
            var up = t.dir
            while (up.length >= volume.length) {
                counts[up] = (counts[up] ?: 0) + 1
                if (up == volume) break
                up = up.substringBeforeLast('/')
            }
            var child = t.dir
            while (child != volume && child.length > volume.length) {
                val parent = child.substringBeforeLast('/')
                if (!subdirs.getOrPut(parent) { HashSet() }.add(child)) break
                child = parent
            }
        }
        // Only volumes with music, the phone's own storage first.
        volumeList = known.values.filter { v -> tracksIn.keys.any { it == v.path || it.startsWith(v.path + "/") } }
            .sortedBy { !it.path.startsWith("/storage/emulated/") }
    }

    val size: Int get() = byId.size

    fun volumes(): List<Volume> = volumeList

    fun track(id: Long): Track? = byId[id]

    /** The track at a file path, as a playlist names it. */
    fun trackAt(path: String): Track? = byPath[path]

    /** Whether [dir] is a volume or a folder with music somewhere inside it. */
    fun hasMusic(dir: String) = dir in tracksIn || dir in subdirs || volumeList.any { it.path == dir }

    /** Folders directly inside [dir] that hold music somewhere below, by name. */
    fun subfolders(dir: String): List<String> =
        MediaIds.sorted(subdirs[dir].orEmpty().toList(), { true }, ::nameOf)

    /** Tracks directly inside [dir], by file name. */
    fun tracks(dir: String): List<Track> =
        MediaIds.sorted(tracksIn[dir].orEmpty(), { false }, { it.fileName })

    /**
     * Every track in [dir] and below it, in browsing order: a folder's own tracks, then each
     * subfolder's in turn. At most [limit], so a whole SD card can't flood the queue.
     */
    fun tracksBelow(dir: String, limit: Int): List<Track> {
        val out = ArrayList<Track>()
        fun walk(d: String) {
            if (out.size >= limit) return
            out.addAll(tracks(d).take(limit - out.size))
            subfolders(d).forEach(::walk)
        }
        walk(dir)
        return out
    }

    /**
     * The genres inside [within] (all music when empty), by name, each with its tracks by artist, then
     * title. A song tagged with several is in each; one without a genre is in none.
     */
    fun genres(within: List<String>): List<Genre> {
        val names = HashMap<String, MutableList<String>>()
        val songs = HashMap<String, MutableSet<Track>>()
        for (t in byId.values) {
            if (within.isNotEmpty() && within.none { t.path.startsWith("$it/") }) continue
            for (name in t.genre.split(',', ';').map(String::trim)) {
                val key = genreKey(name).ifEmpty { continue }
                names.getOrPut(key) { ArrayList() }.add(name)
                songs.getOrPut(key) { LinkedHashSet() }.add(t)
            }
        }
        return songs.map { (key, tracks) ->
            // The spelling most songs use.
            val name = names.getValue(key).groupingBy { it }.eachCount().entries
                .sortedWith(compareBy({ -it.value }, { it.key })).first().key
            Genre(key, name, tracks.sortedWith { a, b ->
                MediaIds.natural(a.artist, b.artist).let { if (it != 0) it else MediaIds.natural(a.title, b.title) }
            })
        }.sortedWith { a, b -> MediaIds.natural(a.name, b.name) }
    }

    /** How many tracks are in [dir] and everything below it. */
    fun countBelow(dir: String): Int = counts[dir] ?: 0

    /** A folder's name, or the volume's name for a volume. */
    fun nameOf(dir: String): String = volumeList.firstOrNull { it.path == dir }?.name ?: dir.substringAfterLast('/')

    /**
     * Tracks whose title, artist, album or file name contain every word of [query], inside [within]
     * (all music when empty). An empty query gives the first tracks.
     */
    fun search(query: String, within: List<String>, limit: Int): List<Track> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val roots = within.map { "$it/" }
        return searchable.asSequence()
            .filter { (t, text) -> words.all { it in text } && (roots.isEmpty() || roots.any { t.path.startsWith(it) }) }
            .map { it.first }
            .take(limit)
            .toList()
    }

    // Every track with the text it's found by, in the order results come. Made at the first search, so each
    // one after only has to look through it.
    private val searchable: List<Pair<Track, String>> by lazy {
        byId.values.map { Triple(it, it.artist.lowercase(), it.album.lowercase()) }
            .sortedWith(compareBy<Triple<Track, String, String>> { it.second }.thenBy { it.third }.thenComparator { a, b -> MediaIds.natural(a.first.fileName, b.first.fileName) })
            .map { (t, _, _) -> t to "${t.title} ${t.artist} ${t.album} ${t.fileName}".lowercase() }
    }

    /**
     * Folders holding music, in or below [within] (all music when empty), whose name contains every
     * word of [query], by name. An empty query finds nothing.
     */
    fun searchFolders(query: String, within: List<String>, limit: Int): List<String> {
        val words = query.lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()
        return counts.keys.asSequence()
            .filter { d -> within.isEmpty() || within.any { d == it || d.startsWith("$it/") } }
            .filter { d -> nameOf(d).lowercase().let { n -> words.all { it in n } } }
            .sortedWith { a, b -> MediaIds.natural(nameOf(a), nameOf(b)).let { if (it != 0) it else a.compareTo(b) } }
            .take(limit)
            .toList()
    }

    companion object {
        /** A genre's name without case, spaces or punctuation. */
        fun genreKey(name: String) = name.lowercase().filter(Char::isLetterOrDigit)

        /** The volume a path sits on when Android doesn't say: "/storage/emulated/0" or "/storage/<id>". */
        fun guessVolume(path: String): String? {
            val parts = path.split('/')
            if (parts.size < 4 || parts[1] != "storage") return null
            return if (parts[2] == "emulated") {
                if (parts.size < 5) null else "/storage/emulated/${parts[3]}"
            } else {
                "/storage/${parts[2]}"
            }
        }

        fun defaultName(volume: String) = if (volume.startsWith("/storage/emulated/")) "Phone" else "SD card"
    }
}

package dev.mjahome

import android.content.Context
import android.os.Build
import android.os.Environment
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Movies & TV library: scans folders the user picked, reads their HTTP stream list,
 * matches titles against TMDB (never scraping), caches posters on the phone and streams
 * media with byte ranges for the dashboard and external players.
 *
 * The phone is the only device that talks to TMDB. The web page fetches posters and video
 * through these endpoints, so the dashboard's CSP stays closed and the TMDB key never
 * reaches the browser. See [LibraryCore] for the pure parsing and signing rules.
 */
class Library(private val ctx: Context, private val paths: Paths) {
    class Problem(message: String) : Exception(message)

    private val prefs = ctx.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val secrets = SecretStore(prefs)
    private val dir = File(ctx.filesDir, "library")
    private val posterDir = File(dir, "posters")
    private val cacheFile = File(dir, "tmdb.json")
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "library").apply { isDaemon = true } }

    private val secret: ByteArray by lazy {
        val stored = prefs.getString("secret", null)
        if (stored != null) {
            runCatching { Base64.getDecoder().decode(stored) }.getOrNull()?.takeIf { it.size >= 16 } ?: newSecret()
        } else newSecret()
    }

    private fun newSecret(): ByteArray {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        prefs.edit().putString("secret", Base64.getEncoder().encodeToString(bytes)).apply()
        return bytes
    }

    // --- settings -----------------------------------------------------------------------

    fun hasKey(): Boolean = !secrets.get(KEY).isNullOrBlank()

    fun tmdbKey(): String? = secrets.get(KEY)?.takeIf { it.isNotBlank() }

    fun folders(): List<String> {
        if (!prefs.contains("folders")) {
            val suggested = suggestedFolders()
            prefs.edit().putString("folders", JSONArray(suggested).toString()).apply()
            return suggested
        }
        return runCatching {
            val array = JSONArray(prefs.getString("folders", "[]"))
            (0 until array.length()).mapNotNull { array.optString(it).takeIf { p -> p.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    fun streamsText(): String = prefs.getString("streams", "").orEmpty()

    /** Common media folders, so a fresh install shows something without typing a path. */
    private fun suggestedFolders(): List<String> {
        @Suppress("DEPRECATION")
        val base = Environment.getExternalStorageDirectory() ?: return emptyList()
        return listOf("Movies", "TV Shows", "TV", "Download", "DCIM/Camera", "MjaHome/Media", "MjaHome/Media/Movies", "MjaHome/Media/TV Shows")
            .map { File(base, it) }
            .filter { it.isDirectory }
            .mapNotNull { runCatching { it.canonicalPath }.getOrNull() }
            .distinct()
            .take(LibraryCore.MAX_FOLDERS)
    }

    fun settingsJson(): JSONObject = JSONObject()
        .put("folders", JSONArray(folders()))
        .put("streams", streamsText())
        .put("hasKey", hasKey())
        .put("storage", storageJson())

    private fun storageJson(): JSONObject {
        val cached = volumes
        return JSONObject().put("access", Storage.hasAccess(ctx)).put("volumes", cached)
    }

    @Volatile private var volumeCache: Pair<Long, JSONArray>? = null

    private val volumes: JSONArray
        get() {
            volumeCache?.let { (at, value) -> if (System.currentTimeMillis() - at < 60_000) return value }
            val array = JSONArray()
            runCatching {
                Storage.volumes(ctx).forEach { v ->
                    val label = v.label.ifBlank { "Storage" }
                    val root = if (v.appDirOnly) v.appDir else v.root
                    if (root != null) array.put(JSONObject().put("label", label).put("path", runCatching { root.canonicalPath }.getOrDefault(root.path)))
                }
            }
            volumeCache = System.currentTimeMillis() to array
            return array
        }

    fun saveSettings(body: JSONObject): JSONObject {
        if (body.has("folders")) {
            val incoming = body.opt("folders")
            val raw = when (incoming) {
                is JSONArray -> (0 until incoming.length()).map { incoming.optString(it) }
                is String -> incoming.lines()
                else -> throw Problem("Folders must be a list of paths")
            }
            val clean = raw.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            if (clean.size > LibraryCore.MAX_FOLDERS) throw Problem("Use at most ${LibraryCore.MAX_FOLDERS} folders")
            val folders = clean.map { path -> allowedFolder(path) ?: throw Problem("Can't read the folder $path") }.distinct()
            prefs.edit().putString("folders", JSONArray(folders).toString()).apply()
        }
        if (body.has("streams")) {
            val text = body.optString("streams", "")
            if (text.length > LibraryCore.MAX_STREAM_TEXT) throw Problem("The stream list is too large")
            val streams = LibraryCore.parseStreams(text)
            if (streams.size > LibraryCore.MAX_STREAMS) throw Problem("Use at most ${LibraryCore.MAX_STREAMS} streams")
            prefs.edit().putString("streams", text).apply()
        }
        if (body.has("tmdbKey")) {
            val key = body.optString("tmdbKey", "").trim()
            if (key.isEmpty()) secrets.remove(KEY)
            else {
                if (!LibraryCore.validTmdbKey(key)) throw Problem("That doesn't look like a TMDB API key")
                secrets.put(KEY, key)
            }
        }
        invalidate()
        return settingsJson()
    }

    /** A folder the user may read: inside app storage or a mounted volume, never "/". */
    private fun allowedFolder(raw: String): String? {
        val file = runCatching { File(raw).canonicalFile }.getOrNull() ?: return null
        if (!file.isDirectory || !file.canRead()) return null
        val root = paths.root.canonicalPath
        val base = runCatching { Environment.getExternalStorageDirectory().canonicalPath }.getOrNull()
        val allowed = buildList {
            add(root)
            base?.let(::add)
            add("/storage")
            add("/mnt/media_rw")
            runCatching {
                Storage.volumes(ctx).forEach { v ->
                    v.root.canonicalPath.takeIf { it.isNotBlank() }?.let(::add)
                    v.appDir?.canonicalPath?.takeIf { it.isNotBlank() }?.let(::add)
                }
            }
        }
        val path = file.path
        if (path == "/") return null
        return if (allowed.any { path == it || path.startsWith("$it/") }) path else null
    }

    // --- scanning -----------------------------------------------------------------------

    data class Item(
        val id: String,
        val title: String,
        val series: String,
        val kind: String, // "movie" or "episode"
        val season: Int?,
        val episode: Int?,
        val year: Int?,
        val file: File?,
        val url: String?,
        val size: Long,
        val modified: Long,
        val source: String, // "folder" or "stream"
    )

    private data class Scan(val items: List<Item>, val at: Long, val error: String?)

    @Volatile private var scanCache: Scan? = null
    @Volatile private var scanning = false
    @Volatile private var rescanQueued = false
    @Volatile private var matching = false

    fun invalidate() {
        scanCache = null
        scanAsync(force = true)
    }

    fun scanAsync(force: Boolean = false) {
        if (scanning) {
            if (force) rescanQueued = true
            return
        }
        scanning = true
        worker.execute {
            try {
                scanCache = scanNow()
                scanCache?.items?.let { maybeMatch(it) }
            } catch (e: Exception) {
                scanCache = Scan(emptyList(), System.currentTimeMillis(), e.message ?: e.javaClass.simpleName)
            } finally {
                scanning = false
                if (rescanQueued) {
                    rescanQueued = false
                    scanAsync()
                }
            }
        }
    }

    private fun scanNow(): Scan {
        val items = ArrayList<Item>()
        val seen = HashSet<String>()
        val errors = ArrayList<String>()
        for (folder in folders()) {
            val root = runCatching { File(folder).canonicalFile }.getOrNull() ?: continue
            if (!root.isDirectory) continue
            try {
                scanFolder(root, items, seen)
            } catch (e: Exception) {
                errors.add("${root.name}: ${e.message ?: e.javaClass.simpleName}")
            }
            if (items.size >= LibraryCore.MAX_ITEMS) break
        }
        for (stream in LibraryCore.parseStreams(streamsText())) {
            if (items.size >= LibraryCore.MAX_ITEMS) break
            val id = LibraryCore.opaqueId("stream:${stream.url}")
            if (!seen.add(id)) continue
            val episode = LibraryCore.episodeFromFileName(stream.title)
            val kind = if (episode != null) "episode" else "movie"
            val title = if (episode != null) {
                episode.series.ifBlank { LibraryCore.titleFromFileName(stream.title) }.ifBlank { stream.title }
            } else {
                LibraryCore.titleFromFileName(stream.title).ifBlank { stream.title }
            }
            items.add(
                Item(id, title, if (episode != null) title else "", kind, episode?.season, episode?.episode,
                    LibraryCore.yearFromFileName(stream.title), null, stream.url, 0, 0, "stream"),
            )
        }
        scanCache?.let { old -> if (items.isEmpty() && old.items.isNotEmpty()) return old }
        return Scan(items, System.currentTimeMillis(), errors.takeIf { it.isNotEmpty() }?.joinToString("; "))
    }

    private fun scanFolder(root: File, items: MutableList<Item>, seen: HashSet<String>) {
        val rootPath = root.canonicalPath
        val stack = ArrayDeque<Pair<File, Int>>()
        stack.add(root to 0)
        while (stack.isNotEmpty() && items.size < LibraryCore.MAX_ITEMS) {
            val (dir, depth) = stack.removeLast()
            val canonical = runCatching { dir.canonicalFile }.getOrNull() ?: continue
            if (!inside(canonical.path, rootPath) || !seen.add(canonical.path)) continue
            val children = canonical.listFiles() ?: continue
            for (file in children) {
                if (items.size >= LibraryCore.MAX_ITEMS) break
                if (file.name.startsWith(".") || file.name.lowercase() in SKIP_FOLDERS) continue
                if (file.isDirectory) {
                    if (depth < MAX_DEPTH) stack.add(file to depth + 1)
                } else if (file.isFile && LibraryCore.mediaKind(file.name) != null) {
                    addFile(rootPath, file, items)
                }
            }
        }
    }

    private fun addFile(rootPath: String, file: File, items: MutableList<Item>) {
        val canonical = runCatching { file.canonicalFile }.getOrNull() ?: return
        if (!inside(canonical.path, rootPath)) return
        val id = LibraryCore.opaqueId("file:${canonical.path}")
        if (items.any { it.id == id }) return
        val episode = LibraryCore.episodeFromFileName(file.name)
        val parent = canonical.parentFile
        val series = if (episode != null) episode.series.ifBlank { seriesFromPath(parent, rootPath) } else ""
        val title = if (episode != null) {
            series.ifBlank { LibraryCore.titleFromFileName(file.name) }
        } else {
            val fromFile = LibraryCore.titleFromFileName(file.name)
            if (fromFile.isBlank() || fromFile.lowercase() in GENERIC_TITLES) {
                parent?.let { LibraryCore.titleFromFolder(it.name) }?.ifBlank { fromFile } ?: fromFile
            } else fromFile
        }
        val year = LibraryCore.yearFromFileName(file.name)
            ?: parent?.takeIf { episode == null }?.let { LibraryCore.yearFromFileName(it.name) }
        items.add(
            Item(id, title, series, if (episode != null) "episode" else "movie", episode?.season, episode?.episode,
                year, canonical, null, canonical.length(), canonical.lastModified(), "folder"),
        )
    }

    /** "Show/Season 1/S01E02.mkv" -> "Show"; skips season folders and the picked root. */
    private fun seriesFromPath(start: File?, rootPath: String): String {
        var dir = start
        while (dir != null && dir.path != rootPath) {
            val name = LibraryCore.titleFromFolder(dir.name)
            if (name.isNotBlank() && !SEASON_FOLDER.matches(dir.name)) return name
            dir = dir.parentFile
        }
        return ""
    }

    private fun inside(path: String, root: String) = path == root || path.startsWith("$root/")

    // --- the view -----------------------------------------------------------------------

    fun view(): JSONObject {
        val current = scanCache
        if (current == null || System.currentTimeMillis() - current.at > SCAN_TTL) scanAsync()
        val items = current?.items.orEmpty().sortedWith(ITEM_ORDER)
        val array = JSONArray()
        for (item in items) array.put(itemJson(item))
        return JSONObject()
            .put("items", array)
            .put("settings", settingsJson())
            .put("scanning", scanning || current == null)
            .put("matching", matching)
            .put("error", current?.error ?: JSONObject.NULL)
            .put("total", items.size)
            .put("scannedAt", current?.at ?: 0)
    }

    private fun itemJson(item: Item): JSONObject {
        val info = this.meta.optJSONObject(metaKey(item))?.takeIf { !it.optBoolean("miss") }
        val o = JSONObject()
            .put("id", item.id)
            .put("title", item.title)
            .put("series", item.series)
            .put("kind", item.kind)
            .put("season", item.season ?: JSONObject.NULL)
            .put("episode", item.episode ?: JSONObject.NULL)
            .put("year", item.year ?: JSONObject.NULL)
            .put("source", item.source)
            .put("size", item.size)
            .put("modified", item.modified)
            .put("ext", if (item.url != null) "" else LibraryCore.extension(item.file?.name.orEmpty()))
            .put("mime", if (item.url != null) "video/mp4" else LibraryCore.contentType(item.file?.name.orEmpty()))
        if (info != null) {
            o.put("meta", info)
            o.put("displayTitle", info.optString("title", item.title))
            o.put("displayYear", info.optInt("year", item.year ?: 0).takeIf { it > 0 } ?: JSONObject.NULL)
        } else {
            o.put("displayTitle", item.title)
            o.put("displayYear", item.year ?: JSONObject.NULL)
        }
        progressEntry(item.id)?.let { p ->
            val duration = p.optDouble("duration", 0.0)
            val seconds = p.optDouble("seconds", 0.0)
            o.put("position", seconds)
            o.put("duration", duration)
            o.put("watched", duration > 0 && seconds / duration >= 0.95)
        }
        return o
    }

    private fun itemById(id: String): Item? = scanCache?.items?.firstOrNull { it.id == id }

    // --- progress -----------------------------------------------------------------------

    @Volatile private var progress: JSONObject = runCatching {
        JSONObject(prefs.getString("progress", "{}"))
    }.getOrDefault(JSONObject())

    private fun progressEntry(id: String): JSONObject? = progress.optJSONObject(id)

    fun saveProgress(body: JSONObject): JSONObject {
        val id = body.optString("id")
        if (id.isBlank() || id.length > 64) throw Problem("Invalid item")
        val seconds = body.optDouble("seconds", 0.0).takeIf { it.isFinite() }?.coerceIn(0.0, 1_000_000.0) ?: 0.0
        val duration = body.optDouble("duration", 0.0).takeIf { it.isFinite() }?.coerceIn(0.0, 1_000_000.0) ?: 0.0
        synchronized(this) {
            val next = JSONObject(progress.toString())
            if (seconds < 5) next.remove(id) else next.put(
                id,
                JSONObject().put("seconds", seconds).put("duration", duration).put("at", System.currentTimeMillis() / 1000),
            )
            if (next.length() > MAX_PROGRESS) {
                val entries = next.keys().asSequence().toList().mapNotNull { key ->
                    next.optJSONObject(key)?.optLong("at", 0)?.let { key to it }
                }.sortedByDescending { it.second }
                val trimmed = JSONObject()
                entries.take(MAX_PROGRESS).forEach { (key, _) -> next.optJSONObject(key)?.let { trimmed.put(key, it) } }
                progress = trimmed
            } else progress = next
            prefs.edit().putString("progress", progress.toString()).apply()
        }
        return JSONObject().put("ok", true)
    }

    // --- TMDB metadata ------------------------------------------------------------------

    @Volatile private var meta: JSONObject = runCatching {
        if (cacheFile.isFile) JSONObject(cacheFile.readText()) else JSONObject()
    }.getOrDefault(JSONObject())

    private fun metaKey(item: Item): String {
        val base = (if (item.kind == "episode") item.series.ifBlank { item.title } else item.title)
            .trim().lowercase()
        val year = item.year?.toString().orEmpty()
        return "$base|$year|${if (item.kind == "episode") "tv" else "movie"}"
    }

    private fun storeMeta(key: String, value: JSONObject) {
        synchronized(this) {
            val next = JSONObject(meta.toString())
            next.put(key, value)
            meta = next
            runCatching {
                dir.mkdirs()
                val tmp = File(dir, "tmdb.json.tmp")
                tmp.writeText(next.toString())
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(next.toString())
                    tmp.delete()
                }
            }
        }
    }

    private fun maybeMatch(items: List<Item>) {
        if (!hasKey() || matching) return
        val now = System.currentTimeMillis() / 1000
        val pending = items.asSequence()
            .filter { it.title.isNotBlank() || it.series.isNotBlank() }
            .map { it to metaKey(it) }
            .filter { (_, key) -> meta.optJSONObject(key)?.let { it.optLong("at", 0) < now - META_TTL } ?: true }
            .distinctBy { it.second }
            .take(MAX_MATCH_PER_RUN)
            .toList()
        if (pending.isEmpty()) return
        matching = true
        worker.execute {
            try {
                for ((item, key) in pending) {
                    fetchAndStore(item, key, force = false)
                    Thread.sleep(120)
                }
            } finally { matching = false }
        }
    }

    /** Fetches metadata for [item]; [force] bypasses a cached miss or a match the user dislikes. */
    private fun fetchAndStore(item: Item, key: String, force: Boolean, queryOverride: String? = null, typeOverride: String? = null): JSONObject? {
        val apiKey = tmdbKey() ?: return null
        val now = System.currentTimeMillis() / 1000
        if (!force) {
            meta.optJSONObject(key)?.let { cached ->
                if (cached.optBoolean("miss")) {
                    if (cached.optLong("at", 0) > now - MISS_TTL) return null
                } else if (cached.optLong("at", 0) > now - META_TTL) return cached
            }
        }
        val query = queryOverride?.trim().takeUnless { it.isNullOrEmpty() }
            ?: if (item.kind == "episode") item.series.ifBlank { item.title } else item.title
        if (query.isBlank()) return null
        val type = typeOverride ?: if (item.kind == "episode") "tv" else "multi"
        val found = try {
            searchTmdb(apiKey, query, item.year, type)
        } catch (e: Exception) {
            storeMeta(key, JSONObject().put("miss", true).put("at", now).put("error", e.message ?: "TMDB request failed"))
            return null
        }
        if (found == null) {
            storeMeta(key, JSONObject().put("miss", true).put("at", now))
            return null
        }
        storeMeta(key, found)
        return found
    }

    private fun searchTmdb(apiKey: String, query: String, year: Int?, type: String): JSONObject? {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val kind = type.takeIf { it in setOf("movie", "tv", "multi") } ?: "multi"
        val yearParam = when {
            year == null -> ""
            kind == "movie" -> "&year=$year"
            kind == "tv" -> "&first_air_date_year=$year"
            else -> ""
        }
        val url = "https://api.themoviedb.org/3/search/$kind" +
            "?query=$encoded&include_adult=false&language=en-US&page=1$yearParam"
        val body = getJson(url, apiKey)
        val results = body.optJSONArray("results") ?: return null
        val best = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
            .filter { kind != "multi" || it.optString("media_type") in setOf("movie", "tv") }
            .maxByOrNull { candidate ->
                val title = candidate.optString(if (candidate.optString("media_type") == "tv") "name" else "title")
                val date = candidate.optString(if (candidate.optString("media_type") == "tv") "first_air_date" else "release_date")
                val candidateYear = date.take(4).toIntOrNull()
                var score = 0.0
                when {
                    title.equals(query, true) -> score += 50
                    title.startsWith(query, true) -> score += 20
                    title.contains(query, true) -> score += 8
                }
                if (year != null && candidateYear != null) score += when {
                    candidateYear == year -> 20.0
                    kotlin.math.abs(candidateYear - year) == 1 -> 8.0
                    else -> -kotlin.math.abs(candidateYear - year).toDouble()
                }
                score += (candidate.optDouble("vote_count", 0.0)).coerceAtMost(5000.0) / 500.0
                score += candidate.optDouble("popularity", 0.0).coerceAtMost(200.0) / 100.0
                if (kind == "tv" && candidate.optString("media_type") == "tv") score += 15
                if (kind == "movie" && candidate.optString("media_type") == "movie") score += 15
                score
            } ?: return null
        val mediaType = if (kind == "multi") best.optString("media_type").ifBlank { "movie" } else kind
        val id = best.optInt("id", 0)
        if (id <= 0) return null
        val details = getJson("https://api.themoviedb.org/3/$mediaType/$id?language=en-US", apiKey)
        val title = details.optString(if (mediaType == "tv") "name" else "title").ifBlank { best.optString("name", best.optString("title")) }
        val date = details.optString(if (mediaType == "tv") "first_air_date" else "release_date")
        val posterPath = details.optString("poster_path", best.optString("poster_path"))
        val poster = posterFile(mediaType, id, posterPath)
        val genres = JSONArray()
        details.optJSONArray("genres")?.let { list -> for (i in 0 until list.length()) list.optJSONObject(i)?.optString("name")?.let { genres.put(it) } }
        return JSONObject()
            .put("tmdbId", id)
            .put("type", mediaType)
            .put("title", title)
            .put("year", date.take(4).toIntOrNull() ?: JSONObject.NULL)
            .put("overview", details.optString("overview", best.optString("overview")))
            .put("rating", details.optDouble("vote_average", best.optDouble("vote_average", 0.0)))
            .put("genres", genres)
            .put("runtime", if (mediaType == "movie") details.optInt("runtime", 0) else details.optInt("episode_run_time", 0))
            .put("seasons", if (mediaType == "tv") details.optInt("number_of_seasons", 0) else JSONObject.NULL)
            .put("poster", poster ?: JSONObject.NULL)
            .put("posterPath", posterPath)
            .put("at", System.currentTimeMillis() / 1000)
            .put("miss", false)
    }

    private fun posterFile(type: String, id: Int, path: String): String? {
        if (path.isBlank()) return null
        val name = LibraryCore.posterName("$type:$id:$path")
        val file = File(posterDir, name)
        if (file.isFile && file.length() > 0) return name
        return try {
            posterDir.mkdirs()
            val conn = (URL("https://image.tmdb.org/t/p/w342$path").openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent())
            }
            try {
                if (conn.responseCode !in 200..299) return null
                if (conn.contentLengthLong > MAX_POSTER_BYTES) return null
                val tmp = File(posterDir, "$name.tmp")
                conn.inputStream.use { input -> tmp.outputStream().use { output -> input.copyTo(output, 1 shl 16) } }
                if (tmp.length() == 0L || tmp.length() > MAX_POSTER_BYTES) {
                    tmp.delete()
                    return null
                }
                if (!tmp.renameTo(file)) {
                    tmp.delete()
                    return null
                }
                name
            } finally { conn.disconnect() }
        } catch (_: Exception) {
            null
        }
    }

    private fun getJson(url: String, key: String? = null): JSONObject {
        // A v3 API key rides in the query; a v4 Read Access Token goes in the Authorization header.
        val bearer = key != null && LibraryCore.isAccessToken(key)
        val authed = if (key != null && !bearer) {
            url + (if ('?' in url) "&" else "?") + "api_key=" + URLEncoder.encode(key, "UTF-8")
        } else url
        val conn = (URL(authed).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", userAgent())
            if (bearer) setRequestProperty("Authorization", "Bearer $key")
        }
        try {
            if (conn.responseCode !in 200..299) throw IOException("TMDB answered ${conn.responseCode}")
            val text = conn.inputStream.bufferedReader().use { reader ->
                val out = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val n = reader.read(buffer)
                    if (n < 0) break
                    out.append(buffer, 0, n)
                    if (out.length > MAX_JSON_CHARS) throw IOException("TMDB answer is too large")
                }
                out.toString()
            }
            return JSONObject(text)
        } finally { conn.disconnect() }
    }

    private fun userAgent(): String {
        val version = runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "1"
        return "MjaHome/$version (Android; library)"
    }

    fun testKey(candidate: String?): JSONObject {
        val key = candidate?.trim()?.takeIf { it.isNotEmpty() } ?: tmdbKey()
        if (key.isNullOrEmpty()) return JSONObject().put("ok", false).put("error", "Add a TMDB API key first")
        if (!LibraryCore.validTmdbKey(key)) return JSONObject().put("ok", false).put("error", "That doesn't look like a TMDB API key")
        return try {
            getJson("https://api.themoviedb.org/3/configuration", key)
            JSONObject().put("ok", true)
        } catch (e: Exception) {
            JSONObject().put("ok", false).put("error", e.message ?: "TMDB did not accept the key")
        }
    }

    fun match(body: JSONObject): JSONObject {
        val item = itemById(body.optString("id")) ?: throw Problem("That title isn't in the library any more")
        if (!hasKey()) throw Problem("Add a TMDB API key first")
        val key = metaKey(item)
        val query = body.optString("query").trim().ifEmpty {
            if (item.kind == "episode") item.series.ifBlank { item.title } else item.title
        }
        if (query.isBlank()) throw Problem("Enter a title to search for")
        val type = body.optString("type").takeIf { it in setOf("movie", "tv", "multi") }
            ?: if (item.kind == "episode") "tv" else "multi"
        val found = fetchAndStore(item, key, force = true, queryOverride = query, typeOverride = type)
            ?: throw Problem("No match found")
        return itemJson(itemByItem(item, found))
    }

    /** Keeps the scan item but shows freshly matched metadata without waiting for a refresh. */
    private fun itemByItem(item: Item, found: JSONObject): Item {
        storeMeta(metaKey(item), found)
        return item
    }

    fun forget(body: JSONObject): JSONObject {
        val item = itemById(body.optString("id")) ?: throw Problem("That title isn't in the library any more")
        synchronized(this) {
            val next = JSONObject(meta.toString())
            next.remove(metaKey(item))
            meta = next
            runCatching { cacheFile.writeText(next.toString()) }
        }
        return itemJson(item)
    }

    // --- playback -----------------------------------------------------------------------

    fun link(body: JSONObject): JSONObject {
        val item = itemById(body.optString("id")) ?: throw Problem("That title isn't in the library any more")
        val expires = System.currentTimeMillis() / 1000 + LINK_TTL
        val signature = LibraryCore.sign(secret, "${item.id}:$expires")
        val path = "/api/library/stream/${URLEncoder.encode(item.id, "UTF-8")}?e=$expires&s=$signature"
        return JSONObject().put("path", path).put("title", item.title).put("mime", if (item.url != null) "video/mp4" else LibraryCore.contentType(item.file?.name.orEmpty()))
            .put("expires", expires)
    }

    /** A valid, unexpired playback signature, checked before the dashboard asks for a session. */
    fun streamAllowed(r: Request): Boolean {
        val id = r.path.removePrefix("/api/library/stream/")
        if (id.isEmpty() || id.length > 64) return false
        val expires = r.query["e"]?.toLongOrNull() ?: return false
        val signature = r.query["s"] ?: return false
        return expires > System.currentTimeMillis() / 1000 - 300 &&
            LibraryCore.verify(secret, "$id:$expires", signature)
    }

    private fun stream(r: Request, id: String): Response {
        val item = itemById(id) ?: return Response.error(404, "That title isn't in the library any more (rescan if you moved it)")
        val download = r.query["download"] == "1"
        val disposition = (if (download) "attachment" else "inline") + "; filename*=UTF-8''" + encodeFileName(item.title)
        return if (item.url != null) remoteStream(r, item, disposition) else localStream(r, item, disposition)
    }

    private fun localStream(r: Request, item: Item, disposition: String): Response {
        val file = item.file ?: return Response.error(404, "That file is gone")
        if (!file.isFile) return Response.error(404, "That file is gone")
        val size = file.length()
        val headers = mutableMapOf(
            "Accept-Ranges" to "bytes",
            "Content-Disposition" to disposition,
            "Cache-Control" to "no-store",
        )
        val requested = r.headers["range"]
        val range = LibraryCore.range(requested, size)
        if (requested != null && range == null) {
            return Response(416, ByteArray(0), headers = headers + ("Content-Range" to "bytes */$size"))
        }
        val start = range?.start ?: 0
        val end = range?.end ?: (size - 1).coerceAtLeast(0)
        val status = if (range != null) 206 else 200
        if (range != null) headers["Content-Range"] = "bytes $start-$end/$size"
        val count = if (size == 0L) 0 else end - start + 1
        return Response(status, ByteArray(0), LibraryCore.contentType(file.name), headers, stream = { out ->
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(start)
                val buffer = ByteArray(1 shl 16)
                var left = count
                while (left > 0) {
                    val n = raf.read(buffer, 0, minOf(buffer.size.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    left -= n
                }
            }
        }, length = count)
    }

    private fun remoteStream(r: Request, item: Item, disposition: String): Response {
        val url = item.url ?: return Response.error(404, "That stream is gone")
        val conn = try {
            (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 45_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent())
                setRequestProperty("Accept", "video/*,application/octet-stream,*/*")
                r.headers["range"]?.let { setRequestProperty("Range", it) }
            }
        } catch (e: Exception) {
            return Response.error(502, "Couldn't open that stream: ${e.message ?: "bad address"}")
        }
        val status = try {
            conn.responseCode
        } catch (e: Exception) {
            conn.disconnect()
            return Response.error(502, "Couldn't reach that stream: ${e.message ?: "bad address"}")
        }
        if (status !in 200..299) {
            conn.disconnect()
            return Response.error(if (status == 416) 416 else 502, "The stream answered HTTP $status")
        }
        val headers = mutableMapOf(
            "Accept-Ranges" to (conn.getHeaderField("Accept-Ranges") ?: "bytes"),
            "Content-Disposition" to disposition,
            "Cache-Control" to "no-store",
        )
        conn.getHeaderField("Content-Range")?.let { headers["Content-Range"] = it }
        val length = conn.contentLengthLong.takeIf { it >= 0 }
        val type = conn.contentType?.substringBefore(';')?.trim()?.takeIf { it.startsWith("video/") }
            ?: LibraryCore.contentType(item.title)
        return Response(status, ByteArray(0), type, headers, stream = { out ->
            conn.inputStream.use { input -> input.copyTo(out, 1 shl 16) }
        }, length = length, onClose = { runCatching { conn.disconnect() } })
    }

    private fun poster(name: String): Response {
        if (!LibraryCore.validPosterName(name)) return Response.error(404, "not found")
        val file = File(posterDir, name)
        if (!file.isFile) return Response.error(404, "not found")
        return Response(200, file.readBytes(), "image/jpeg", mapOf("Cache-Control" to "max-age=604800, immutable"))
    }

    private fun encodeFileName(name: String): String =
        URLEncoder.encode(name.ifBlank { "video" }, "UTF-8").replace("+", "%20")

    // --- routing ------------------------------------------------------------------------

    fun handle(r: Request, seg: List<String>): Response {
        return try {
            when {
                r.method == "GET" && seg.isEmpty() -> Response.json(view())
                r.method == "GET" && seg == listOf("settings") -> Response.json(settingsJson())
                r.method == "POST" && seg == listOf("settings") -> Response.json(saveSettings(r.json()))
                r.method == "POST" && seg == listOf("scan") -> {
                    invalidate()
                    Response.json(JSONObject().put("ok", true).put("scanning", true))
                }
                r.method == "POST" && seg == listOf("match") -> Response.json(match(r.json()))
                r.method == "POST" && seg == listOf("forget") -> Response.json(forget(r.json()))
                r.method == "POST" && seg == listOf("link") -> Response.json(link(r.json()))
                r.method == "POST" && seg == listOf("progress") -> Response.json(saveProgress(r.json()))
                r.method == "POST" && seg == listOf("test") -> Response.json(testKey(r.json().optString("key")))
                r.method == "GET" && seg.size == 2 && seg[0] == "stream" -> stream(r, seg[1])
                r.method == "GET" && seg.size == 2 && seg[0] == "poster" -> poster(seg[1])
                else -> Response.error(404, "No such library endpoint")
            }
        } catch (e: Problem) {
            Response.error(400, e.message ?: "Invalid library request")
        }
    }

    companion object {
        private const val KEY = "tmdb"
        private const val SCAN_TTL = 60_000L
        private const val META_TTL = 30L * 24 * 3600
        private const val MISS_TTL = 7L * 24 * 3600
        private const val LINK_TTL = 6L * 3600
        private const val MAX_DEPTH = 8
        private const val MAX_MATCH_PER_RUN = 20
        private const val MAX_PROGRESS = 1000
        private const val MAX_POSTER_BYTES = 4L * 1024 * 1024
        private const val MAX_JSON_CHARS = 2 * 1024 * 1024

        private val SKIP_FOLDERS = setOf("lost+found", "\$recycle.bin", "system volume information", "@eadir", "#recycle")
        private val GENERIC_TITLES = setOf("movie", "video", "film", "track", "title", "untitled", "index")
        private val SEASON_FOLDER = Regex("""(?i)^(season|series)[ ._-]?\d+$""")
        private val ITEM_ORDER = compareBy<Item>({ it.kind }, { (it.series.ifBlank { it.title }).lowercase() }, { it.season ?: 0 }, { it.episode ?: 0 }, { it.title.lowercase() })
    }
}

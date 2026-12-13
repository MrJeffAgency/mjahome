package dev.mjahome

import java.net.URI
import java.net.URLDecoder
import java.security.MessageDigest
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure rules for the Movies & TV library: recognising video files, reading the user's
 * "Title | URL" or M3U stream list, matching episode names, parsing HTTP ranges and signing
 * short-lived playback links.
 *
 * Nothing here touches Android, the filesystem or the network, so [LibraryCoreTest] can run it
 * on a plain JVM. Folder scanning, TMDB requests and streaming live in `Library.kt`.
 */
object LibraryCore {
    const val MAX_ITEMS = 5000
    const val MAX_STREAMS = 2000
    const val MAX_FOLDERS = 20
    const val MAX_STREAM_TEXT = 200 * 1024

    private val VIDEO_EXTENSIONS = setOf(
        "mp4", "mkv", "webm", "avi", "mov", "m4v", "ts", "m2ts", "mpg", "mpeg",
        "ogv", "3gp", "flv", "wmv", "vob", "divx",
    )

    private val MIME_TYPES = mapOf(
        "mp4" to "video/mp4", "m4v" to "video/mp4", "mkv" to "video/x-matroska",
        "webm" to "video/webm", "avi" to "video/x-msvideo", "mov" to "video/quicktime",
        "ts" to "video/mp2t", "m2ts" to "video/mp2t", "mpg" to "video/mpeg",
        "mpeg" to "video/mpeg", "ogv" to "video/ogg", "3gp" to "video/3gpp",
        "flv" to "video/x-flv", "wmv" to "video/x-ms-wmv", "vob" to "video/dvd",
        "divx" to "video/divx",
    )

    data class StreamEntry(val title: String, val url: String)

    /** A file that looks like `S01E02`, `1x02` or `Season 1 Episode 2`. */
    data class Episode(val series: String, val season: Int, val episode: Int)

    /** An inclusive byte range. */
    data class ByteRange(val start: Long, val end: Long) {
        val length: Long get() = end - start + 1
    }

    fun extension(name: String): String =
        name.substringAfterLast('/').substringAfterLast('\\').substringAfterLast('.', "").lowercase()

    /** "video" for a known video extension, otherwise null. Audio and other files are ignored. */
    fun mediaKind(name: String): String? = if (extension(name) in VIDEO_EXTENSIONS) "video" else null

    fun contentType(name: String): String = MIME_TYPES[extension(name)] ?: "application/octet-stream"

    /**
     * Reads the stream list the user pasted. Supported on every line:
     *  - `Title | https://example.com/movie.mp4`
     *  - a plain URL (the file name becomes the title)
     *  - M3U `#EXTINF:…,Title` followed by a URL
     * Blank lines and other `#` comments are skipped, and only http(s) URLs are accepted.
     */
    fun parseStreams(text: String): List<StreamEntry> {
        val out = LinkedHashMap<String, StreamEntry>()
        var pending: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {
                if (line.startsWith("#EXTINF", ignoreCase = true)) pending = extinfTitle(line)
                continue
            }
            val split = line.split('|', limit = 2)
            val title: String
            val url: String
            if (split.size == 2) {
                title = split[0].trim()
                url = split[1].trim()
            } else {
                title = pending.orEmpty()
                url = line
            }
            val fromList = pending
            pending = null
            if (!isHttpUrl(url)) continue
            val name = title.ifEmpty { fromList.orEmpty() }.ifEmpty { titleFromUrl(url) }
            out.putIfAbsent(url, StreamEntry(cleanLabel(name).ifBlank { titleFromUrl(url) }, url))
        }
        return out.values.take(MAX_STREAMS)
    }

    private fun extinfTitle(line: String): String {
        val afterComma = line.substringAfterLast(',', "").trim()
        if (afterComma.isNotEmpty()) return afterComma
        return Regex("""tvg-name\s*=\s*"([^"]*)"""", RegexOption.IGNORE_CASE).find(line)?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun isHttpUrl(value: String): Boolean {
        if (value.isEmpty() || value.length > 2048 || value.any { it.isWhitespace() || it.isISOControl() }) return false
        return try {
            val uri = URI(value)
            (uri.scheme.equals("http", true) || uri.scheme.equals("https", true)) && !uri.host.isNullOrEmpty()
        } catch (_: Exception) {
            false
        }
    }

    private fun titleFromUrl(url: String): String {
        val path = try { URI(url).path.orEmpty() } catch (_: Exception) { "" }
        val name = path.substringAfterLast('/').ifBlank { try { URI(url).host.orEmpty() } catch (_: Exception) { "" } }
        val decoded = try { URLDecoder.decode(name, "UTF-8") } catch (_: Exception) { name }
        return cleanLabel(stripExtension(decoded)).ifBlank { "Stream" }
    }

    /** The series title from an episode file, or the movie title without tags and the year. */
    fun titleFromFileName(name: String): String {
        val base = stripExtension(name.substringAfterLast('/').substringAfterLast('\\'))
        episodeFromFileName(base)?.let { return it.series.ifBlank { cleanLabel(base) } }
        var value = base
        value = value.replace(Regex("""\[[^\]]*]"""), " ")
        value = value.replace(Regex("""\(([^)]*)\)""")) { match ->
            if (looksLikeTag(match.groupValues[1])) " " else match.value
        }
        val beforeCut = cleanLabel(value)
        val afterCut = cutAtQuality(beforeCut)
        value = if (afterCut != beforeCut) {
            // The year sat before a release tag ("The.Matrix.1999.1080p"), so it is not part of the title.
            afterCut.replace(Regex("""\s+(19\d{2}|20\d{2})\s*$"""), "")
        } else afterCut
        value = value.replace(Regex("""\s+[-\u2013]\s+\d{2,4}\s*$"""), "")
        return cleanLabel(value).ifBlank { cleanLabel(base) }
    }

    fun episodeFromFileName(name: String): Episode? {
        val base = stripExtension(name.substringAfterLast('/').substringAfterLast('\\'))
        val text = base.replace('.', ' ').replace('_', ' ').replace(Regex("\\s+"), " ")
        val patterns = listOf(
            Regex("""^(.*?)\bS(\d{1,2})[ ._-]?E(\d{1,3})(?:[ ._-]?E\d{1,3})?(?:\b|$)""", RegexOption.IGNORE_CASE),
            Regex("""^(.*?)\b(\d{1,2})x(\d{2,3})\b""", RegexOption.IGNORE_CASE),
            Regex("""^(.*?)\bSeason[ ._-]?(\d{1,2})[ ._-]?(?:Episode|Ep)[ ._-]?(\d{1,3})\b""", RegexOption.IGNORE_CASE),
        )
        for (pattern in patterns) {
            val match = pattern.find(text) ?: continue
            val season = match.groupValues[2].toIntOrNull() ?: continue
            val episode = match.groupValues[3].toIntOrNull() ?: continue
            if (season !in 0..99 || episode !in 0..999) continue
            val series = cleanLabel(match.groupValues[1]).trim('-', ' ', '.', ':')
            return Episode(series, season, episode)
        }
        return null
    }

    fun yearFromFileName(name: String): Int? {
        val base = stripExtension(name.substringAfterLast('/').substringAfterLast('\\'))
        return Regex("""(?<!\d)(19\d{2}|20\d{2})(?!\d)""").findAll(base).lastOrNull()?.value?.toIntOrNull()
    }

    /** The parent folder of a movie or episode file, cleaned. */
    fun titleFromFolder(name: String): String {
        var value = name
        value = value.replace(Regex("""\[[^\]]*]"""), " ")
        value = value.replace(Regex("""\(([^)]*)\)""")) { match ->
            if (looksLikeTag(match.groupValues[1])) " " else match.value
        }
        val beforeCut = cleanLabel(value)
        val afterCut = cutAtQuality(beforeCut)
        value = if (afterCut != beforeCut) afterCut.replace(Regex("""\s+(19\d{2}|20\d{2})\s*$"""), "") else afterCut
        value = value.replace(Regex("""(?i)^season[ ._-]?\d+$"""), "")
        return cleanLabel(value)
    }

    private fun looksLikeTag(value: String): Boolean = Regex(
        """(?i)^\s*(\d{3,4}p|4k|uhd|hdr10?|dv|dolby|blu-?ray|bdrip|brrip|web-?dl|webrip|hdtv|dvdrip|remux|x26[45]|h\.?26[45]|hevc|av1|aac|dts|ddp?|atmos|19\d{2}|20\d{2})\s*$""",
    ).matches(value)

    private fun cutAtQuality(value: String): String {
        val match = QUALITY.find(value) ?: return value
        return value.substring(0, match.range.first)
    }

    private val QUALITY = Regex(
        """(?i)\b(480p|576p|720p|1080p|1440p|2160p|4k|uhd|hdr10?|dolby\s*vision|blu-?ray|bdrip|brrip|web-?dl|webrip|hdtv|dvdrip|remux|x26[45]|h\.?26[45]|hevc|av1|aac\d?|dts(?:-hd)?|ddp?\d?(?:\.\d)?|atmos)\b""",
    )

    /** "The.Matrix_1999" -> "The Matrix 1999" without touching the year here. */
    fun cleanLabel(value: String): String = value
        .replace('.', ' ')
        .replace('_', ' ')
        .replace(Regex("\\s+"), " ")
        .trim()
        .trim('-', '\u2013', ':', ';')

    private fun stripExtension(name: String): String {
        val i = name.lastIndexOf('.')
        if (i <= 0 || name.length - i - 1 !in 1..5) return name
        val suffix = name.substring(i + 1)
        return if (suffix.all { it.isLetterOrDigit() }) name.substring(0, i) else name
    }

    /** A stable, opaque 24-character id for a file path or stream URL. */
    fun opaqueId(seed: String): String = hex(seed).take(24)

    fun posterName(seed: String): String = hex(seed).take(32) + ".jpg"

    private fun hex(seed: String): String =
        MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun validPosterName(name: String): Boolean = Regex("""^[a-f0-9]{32}\.jpg$""").matches(name)

    fun validTmdbKey(key: String): Boolean =
        key.length in 20..400 && key.none { it.isWhitespace() || it.isISOControl() }

    /** TMDB's v4 Read Access Token (a JWT): it goes in an Authorization header, not the v3 api_key. */
    fun isAccessToken(key: String): Boolean = key.startsWith("eyJ") && key.count { it == '.' } == 2

    /**
     * Parses a single `Range` header. Returns null when the header is malformed or the range is
     * outside the file, so the caller can answer 416.
     */
    fun range(header: String?, size: Long): ByteRange? {
        if (size <= 0) return null
        val match = Regex("""^bytes=(\d*)-(\d*)$""", RegexOption.IGNORE_CASE).matchEntire(header?.trim().orEmpty()) ?: return null
        val first = match.groupValues[1]
        val second = match.groupValues[2]
        if (first.isEmpty() && second.isEmpty()) return null
        return if (first.isEmpty()) {
            val suffix = second.toLongOrNull() ?: return null
            if (suffix <= 0) null else ByteRange(maxOf(0, size - suffix), size - 1)
        } else {
            val start = first.toLongOrNull() ?: return null
            if (start < 0 || start >= size) return null
            val end = if (second.isEmpty()) size - 1 else second.toLongOrNull() ?: return null
            if (end < start) null else ByteRange(start, minOf(size - 1, end))
        }
    }

    /** HMAC-SHA256, lowercase hex: the signature in a short-lived playback link. */
    fun sign(secret: ByteArray, value: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(secret, "HmacSHA256"))
        return mac.doFinal(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun verify(secret: ByteArray, value: String, signature: String): Boolean {
        if (signature.length != 64 || signature.any { it !in "0123456789abcdefABCDEF" }) return false
        return MessageDigest.isEqual(sign(secret, value).toByteArray(), signature.lowercase().toByteArray())
    }
}

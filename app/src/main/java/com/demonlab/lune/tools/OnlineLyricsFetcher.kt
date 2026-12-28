package com.demonlab.lune.tools

import android.text.Html
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.regex.Pattern
import kotlin.math.abs

data class OnlineLyricsResult(
    val lyrics: String,
    val source: String,
    val isSynced: Boolean
)

/**
 * Fetches lyrics from 3 online databases in priority order:
 * 1. LRCLIB (prefers synced LRC timestamps, falls back to plain)
 * 2. Yandex Music (prefers synced if present, falls back to plain)
 * 3. Genius (plain text parsed cleanly from lyrics containers)
 */
object OnlineLyricsFetcher {

    private const val TAG = "OnlineLyricsFetcher"
    private const val CONNECT_TIMEOUT_MS = 5500
    private const val READ_TIMEOUT_MS = 6500
    private const val LRCLIB_USER_AGENT = "MPLoc/1.5.7 (https://github.com/windex-paster/MPLoc)"
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val TIME_TAG_REGEX = Regex("[\\[<]\\d{1,2}:\\d{2}[.:]\\d{1,3}[\\]>]")
    private val FILE_EXT_REGEX = Regex("\\.(mp3|flac|m4a|ogg|wav|opus|aac|wma|wv|alac)$", RegexOption.IGNORE_CASE)
    private val NOISE_BRACKETS_REGEX = Regex(
        "\\s*[(\\[](?:official\\s*(?:music\\s*)?(?:video|audio|lyric(?:s)?\\s*video|visualizer)|lyrics?|audio|video|hd|hq|4k|remaster(?:ed)?(?:\\s+\\d{4})?|\\d{3,4}\\s*kbps|explicit|clean|original\\s*mix|radio\\s*edit|slowed(?:\\s*\\+\\s*reverb)?|sped\\s*up|nightcore)[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val FEAT_REGEX = Regex("\\s*[(\\[\\-]*\\s*(?:feat\\.?|ft\\.?|featuring)\\b.*$", RegexOption.IGNORE_CASE)
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val MULTI_BLANK_LINES_REGEX = Regex("\\n{3,}")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val BR_TAG_REGEX = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val DIV_TAG_PATTERN = Pattern.compile("<(/?)div\\b[^>]*>", Pattern.CASE_INSENSITIVE)
    private val LYRICS_CONTAINER_PATTERN = Pattern.compile(
        "<div\\b[^>]*data-lyrics-container\\s*=\\s*[\"']true[\"'][^>]*>",
        Pattern.CASE_INSENSITIVE
    )
    private val EXCLUDE_BLOCK_PATTERN = Pattern.compile(
        "<div\\b[^>]*data-exclude-from-selection\\s*=\\s*[\"']true[\"'][^>]*>",
        Pattern.CASE_INSENSITIVE
    )

    fun fetchLyrics(song: Song): OnlineLyricsResult? {
        val (artist, title) = normalizeSongQuery(song)
        if (title.isBlank()) return null

        val primaryArtist = stripFeaturedArtists(artist)
        val cleanTitle = stripFeaturedArtists(title).ifBlank { title }

        // 1. LRCLIB (best source for synced LRC lyrics)
        val lrcLibResult = try {
            fetchFromLrcLib(artist, title, song.album, song.duration)
                ?: if (primaryArtist != artist || cleanTitle != title) {
                    fetchFromLrcLib(primaryArtist, cleanTitle, "", song.duration)
                } else null
        } catch (e: Throwable) {
            Log.w(TAG, "LRCLIB failed: ${e.message}")
            null
        }
        if (lrcLibResult?.isSynced == true) {
            return lrcLibResult
        }

        var bestPlain: OnlineLyricsResult? = lrcLibResult

        // 2. Yandex Music
        val yandexResult = try {
            fetchFromYandexMusic(artist, title)
                ?: if (primaryArtist != artist || cleanTitle != title) {
                    fetchFromYandexMusic(primaryArtist, cleanTitle)
                } else null
        } catch (e: Throwable) {
            Log.w(TAG, "Yandex Music failed: ${e.message}")
            null
        }
        if (yandexResult?.isSynced == true) {
            return yandexResult
        }
        if (bestPlain == null && yandexResult != null) {
            bestPlain = yandexResult
        }

        // 3. Genius (fallback if neither returned lyrics)
        if (bestPlain == null) {
            val geniusResult = try {
                fetchFromGenius(artist, title)
                    ?: if (primaryArtist != artist || cleanTitle != title) {
                        fetchFromGenius(primaryArtist, cleanTitle)
                    } else null
            } catch (e: Throwable) {
                Log.w(TAG, "Genius failed: ${e.message}")
                null
            }
            if (geniusResult != null) {
                bestPlain = geniusResult
            }
        }

        return bestPlain
    }

    fun normalizeSongQuery(song: Song): Pair<String, String> {
        var rawTitle = song.title
            .replace(FILE_EXT_REGEX, "")
            .replace(NOISE_BRACKETS_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        var rawArtist = song.artist
            .replace(WHITESPACE_REGEX, " ")
            .trim()

        if (rawArtist.equals("<unknown>", ignoreCase = true) ||
            rawArtist.equals("unknown artist", ignoreCase = true) ||
            rawArtist.equals("unknown", ignoreCase = true) ||
            rawArtist.equals("неизвестный исполнитель", ignoreCase = true)
        ) {
            rawArtist = ""
        }

        if (rawArtist.isBlank() && rawTitle.contains(" - ")) {
            val parts = rawTitle.split(" - ", limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                rawArtist = parts[0].trim()
                rawTitle = parts[1].trim()
            }
        }

        return rawArtist to rawTitle
    }

    private fun stripFeaturedArtists(input: String): String {
        val noFeat = input.replace(FEAT_REGEX, "").trim()
        val firstArtist = noFeat.split(",", "&", ";").firstOrNull()?.trim().orEmpty()
        return if (firstArtist.isNotBlank()) firstArtist else noFeat
    }

    private fun fetchFromLrcLib(
        artist: String,
        title: String,
        album: String,
        durationMs: Long
    ): OnlineLyricsResult? {
        val headers = mapOf(
            "User-Agent" to LRCLIB_USER_AGENT,
            "Accept" to "application/json"
        )

        // Primary exact match lookup
        if (artist.isNotBlank() && title.isNotBlank()) {
            val params = mutableListOf(
                "artist_name=${encode(artist)}",
                "track_name=${encode(title)}"
            )
            val cleanAlbum = album.trim()
            if (cleanAlbum.isNotBlank() &&
                !cleanAlbum.equals("<unknown>", ignoreCase = true) &&
                !cleanAlbum.equals("unknown album", ignoreCase = true)
            ) {
                params.add("album_name=${encode(cleanAlbum)}")
            }
            if (durationMs > 1000L) {
                params.add("duration=${durationMs / 1000L}")
            }
            val getUrl = "https://lrclib.net/api/get?${params.joinToString("&")}"
            val response = httpGet(getUrl, headers)
            if (!response.isNullOrBlank()) {
                val obj = JSONObject(response)
                parseLrcLibObject(obj)?.let { return it }
            }
        }

        // Fallback search lookup
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        val searchUrl = "https://lrclib.net/api/search?q=${encode(query)}"
        val searchResp = httpGet(searchUrl, headers) ?: return null
        val arr = JSONArray(searchResp)
        if (arr.length() == 0) return null

        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0
        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)

        var bestResult: OnlineLyricsResult? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val candidate = parseLrcLibObject(item) ?: continue

            val candTitle = normalizeCompare(item.optString("trackName", ""))
            val candArtist = normalizeCompare(item.optString("artistName", ""))
            val candDur = item.optDouble("duration", -1.0)

            var score = 0
            if (candidate.isSynced) score += 60
            if (candTitle == normTitle) score += 45
            else if (normTitle.isNotBlank() && (candTitle.contains(normTitle) || normTitle.contains(candTitle))) score += 25

            if (normArtist.isNotBlank()) {
                if (candArtist == normArtist) score += 35
                else if (candArtist.contains(normArtist) || normArtist.contains(candArtist)) score += 18
                else score -= 15
            }

            if (targetSec > 0 && candDur > 0) {
                val diff = abs(candDur - targetSec)
                when {
                    diff <= 3.0 -> score += 25
                    diff <= 12.0 -> score += 12
                    diff > 35.0 -> score -= 25
                }
            }

            if (score > bestScore) {
                bestScore = score
                bestResult = candidate
            }
        }

        return if (bestScore >= 15) bestResult else null
    }

    private fun parseLrcLibObject(obj: JSONObject): OnlineLyricsResult? {
        if (obj.optBoolean("instrumental", false)) return null
        val synced = obj.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null) {
            return OnlineLyricsResult(lyrics = synced.trim(), source = "LRCLIB", isSynced = true)
        }
        val plain = obj.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        if (plain != null) {
            return OnlineLyricsResult(lyrics = plain.trim(), source = "LRCLIB", isSynced = false)
        }
        return null
    }

    private fun fetchFromYandexMusic(artist: String, title: String): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "application/json",
            "Referer" to "https://music.yandex.ru/",
            "X-Retpath-Y" to "https://music.yandex.ru/"
        )

        val searchUrl = "https://music.yandex.ru/handlers/music-search.jsx?text=${encode(query)}&type=tracks&page=0"
        val searchBody = httpGet(searchUrl, headers) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val root = JSONObject(searchBody)
        val items = root.optJSONObject("tracks")?.optJSONArray("items") ?: return null
        if (items.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)

        var chosenTrackId: String? = null
        var chosenAlbumId: String? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until minOf(items.length(), 8)) {
            val item = items.optJSONObject(i) ?: continue
            val itemId = item.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
            val itemTitle = normalizeCompare(item.optString("title", ""))
            val artistsArr = item.optJSONArray("artists")
            val itemArtist = buildString {
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        if (j > 0) append(' ')
                        append(artistsArr.optJSONObject(j)?.optString("name", "").orEmpty())
                    }
                }
            }.let { normalizeCompare(it) }

            var score = 0
            if (itemTitle == normTitle) score += 50
            else if (normTitle.isNotBlank() && (itemTitle.contains(normTitle) || normTitle.contains(itemTitle))) score += 25
            if (normArtist.isNotBlank()) {
                if (itemArtist.contains(normArtist) || normArtist.contains(itemArtist)) score += 35
                else score -= 15
            }

            if (score > bestScore) {
                bestScore = score
                chosenTrackId = itemId
                val albumObj = item.optJSONArray("albums")?.optJSONObject(0)
                chosenAlbumId = albumObj?.opt("id")?.toString()?.takeIf { it.isNotBlank() }
            }
        }

        if (chosenTrackId == null || bestScore < 10) return null

        val trackParam = if (!chosenAlbumId.isNullOrBlank()) "$chosenTrackId:$chosenAlbumId" else chosenTrackId
        val trackUrl = "https://music.yandex.ru/handlers/track.jsx?track=${encode(trackParam)}"
        val trackBody = httpGet(trackUrl, headers) ?: return null
        if (!trackBody.trimStart().startsWith("{")) return null

        val trackJson = JSONObject(trackBody)
        val lyricArr = trackJson.optJSONArray("lyric") ?: return null
        for (i in 0 until lyricArr.length()) {
            val lyricObj = lyricArr.optJSONObject(i) ?: continue
            val fullLyrics = lyricObj.optString("fullLyrics", "").trim()
            if (fullLyrics.isNotBlank() && fullLyrics != "null") {
                val isSynced = TIME_TAG_REGEX.containsMatchIn(fullLyrics)
                return OnlineLyricsResult(
                    lyrics = fullLyrics,
                    source = "Yandex Music",
                    isSynced = isSynced
                )
            }
        }
        return null
    }

    private fun fetchFromGenius(artist: String, title: String): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "application/json"
        )

        val searchUrl = "https://genius.com/api/search/multi?q=${encode(query)}"
        val searchBody = httpGet(searchUrl, headers) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val sections = JSONObject(searchBody)
            .optJSONObject("response")
            ?.optJSONArray("sections")
            ?: return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        var bestUrl: String? = null
        var bestScore = Int.MIN_VALUE

        for (s in 0 until sections.length()) {
            val section = sections.optJSONObject(s) ?: continue
            val sectionType = section.optString("type", "")
            if (sectionType != "top_hit" && sectionType != "song") continue
            val hits = section.optJSONArray("hits") ?: continue

            for (h in 0 until hits.length()) {
                val hit = hits.optJSONObject(h) ?: continue
                if (hit.optString("type", "") != "song") continue
                val result = hit.optJSONObject("result") ?: continue
                val url = result.optString("url", "")
                if (!url.startsWith("https://genius.com/")) continue

                val candTitle = normalizeCompare(result.optString("title", ""))
                val candArtist = normalizeCompare(result.optString("artist_names", ""))

                var score = 0
                if (candTitle == normTitle) score += 50
                else if (normTitle.isNotBlank() && (candTitle.contains(normTitle) || normTitle.contains(candTitle))) score += 25
                if (normArtist.isNotBlank()) {
                    if (candArtist.contains(normArtist) || normArtist.contains(candArtist)) score += 35
                    else score -= 15
                }

                if (score > bestScore) {
                    bestScore = score
                    bestUrl = url
                }
            }
        }

        val songUrl = bestUrl ?: return null
        if (bestScore < 10) return null

        val htmlHeaders = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "text/html,application/xhtml+xml"
        )
        val html = httpGet(songUrl, htmlHeaders) ?: return null
        val extracted = extractGeniusLyricsFromHtml(html) ?: return null
        return OnlineLyricsResult(lyrics = extracted, source = "Genius", isSynced = false)
    }

    private fun extractGeniusLyricsFromHtml(html: String): String? {
        val containers = extractBalancedDivContents(html, LYRICS_CONTAINER_PATTERN)
        if (containers.isEmpty()) return null

        val combined = buildString {
            for ((index, block) in containers.withIndex()) {
                val cleanedBlock = removeBalancedDivBlocks(block, EXCLUDE_BLOCK_PATTERN)
                val withNewlines = cleanedBlock
                    .replace(BR_TAG_REGEX, "\n")
                    .replace(Regex("</p\\s*>", RegexOption.IGNORE_CASE), "\n\n")
                    .replace(Regex("</div\\s*>", RegexOption.IGNORE_CASE), "\n")
                val stripped = withNewlines.replace(HTML_TAG_REGEX, "")
                val decoded = decodeHtmlEntitiesPreservingNewlines(stripped).trim()
                if (decoded.isNotBlank()) {
                    if (index > 0 && isNotEmpty()) append("\n\n")
                    append(decoded)
                }
            }
        }

        val normalized = combined
            .lines()
            .joinToString("\n") { it.trimEnd() }
            .replace(MULTI_BLANK_LINES_REGEX, "\n\n")
            .trim()

        return normalized.takeIf { it.length >= 10 }
    }

    private fun extractBalancedDivContents(html: String, startPattern: Pattern): List<String> {
        val results = mutableListOf<String>()
        val startMatcher = startPattern.matcher(html)
        var searchFrom = 0

        while (startMatcher.find(searchFrom)) {
            val contentStart = startMatcher.end()
            val divMatcher = DIV_TAG_PATTERN.matcher(html)
            divMatcher.region(contentStart, html.length)

            var depth = 1
            var contentEnd = -1
            var nextSearchFrom = contentStart

            while (divMatcher.find()) {
                val isClosing = divMatcher.group(1) == "/"
                if (isClosing) {
                    depth--
                    if (depth == 0) {
                        contentEnd = divMatcher.start()
                        nextSearchFrom = divMatcher.end()
                        break
                    }
                } else {
                    depth++
                }
            }

            if (contentEnd > contentStart) {
                results.add(html.substring(contentStart, contentEnd))
                searchFrom = nextSearchFrom
            } else {
                break
            }
        }
        return results
    }

    private fun removeBalancedDivBlocks(input: String, blockStartPattern: Pattern): String {
        val sb = StringBuilder(input.length)
        val startMatcher = blockStartPattern.matcher(input)
        var cursor = 0

        while (startMatcher.find(cursor)) {
            val blockStart = startMatcher.start()
            sb.append(input, cursor, blockStart)

            val divMatcher = DIV_TAG_PATTERN.matcher(input)
            divMatcher.region(startMatcher.end(), input.length)

            var depth = 1
            var blockEnd = input.length
            while (divMatcher.find()) {
                val isClosing = divMatcher.group(1) == "/"
                if (isClosing) {
                    depth--
                    if (depth == 0) {
                        blockEnd = divMatcher.end()
                        break
                    }
                } else {
                    depth++
                }
            }
            cursor = blockEnd
        }

        if (cursor < input.length) {
            sb.append(input, cursor, input.length)
        }
        return sb.toString()
    }

    private fun decodeHtmlEntitiesPreservingNewlines(text: String): String {
        val sentinel = "___MPLOC_NL___"
        val escaped = text
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace("\n", sentinel)
        return Html.fromHtml(escaped, Html.FROM_HTML_MODE_LEGACY)
            .toString()
            .replace(sentinel, "\n")
    }

    private fun normalizeCompare(s: String): String {
        return s.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
    }

    private fun encode(value: String): String {
        return URLEncoder.encode(value, "UTF-8")
    }

    private fun httpGet(urlStr: String, headers: Map<String, String>): String? {
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            val code = conn.responseCode
            if (code in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } else {
                Log.d(TAG, "HTTP $code for $urlStr")
                null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "Request error for $urlStr: ${e.message}")
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {}
        }
    }
}

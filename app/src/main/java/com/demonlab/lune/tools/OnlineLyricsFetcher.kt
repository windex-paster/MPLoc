package com.demonlab.lune.tools

import android.text.Html
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.math.abs

data class OnlineLyricsResult(
    val lyrics: String,
    val source: String,
    val isSynced: Boolean,
    val qualityScore: Int = 0
)

data class LyricsSourceInfo(
    val id: String,
    val displayName: String,
    val isSyncedSource: Boolean
)

/**
 * Fetches lyrics across 17 online databases with equal priority (no single-provider bias):
 *
 * Synced-capable databases (12, queried concurrently and scored equally by match & sync quality):
 *  - Apple Music (word/line synced via LyricsPlus multi-mirror)
 *  - Spotify (line synced via LyricsPlus multi-mirror)
 *  - LyricsPlus (word/line synced + Musixmatch-word)
 *  - Musixmatch (direct synced + plain)
 *  - Yandex Music (synced + plain)
 *  - LRCLIB (synced + plain)
 *  - NetEase Cloud Music (synced + plain)
 *  - Kugou Music (synced)
 *  - QQ Music (synced)
 *  - Kuwo Music (synced)
 *  - SimpMusic (synced + plain)
 *  - Megalobiz (synced)
 *
 * Plain-text fallback databases (5, queried concurrently when no synced DB matches, or directly on demand):
 *  - Genius, AZLyrics, Lyrist, Lyrics.ovh, ChartLyrics
 */
object OnlineLyricsFetcher {

    const val SOURCE_AUTO = "AUTO"
    const val SOURCE_APPLE = "APPLE_MUSIC"
    const val SOURCE_SPOTIFY = "SPOTIFY"
    const val SOURCE_LYRICSPLUS = "LYRICSPLUS"
    const val SOURCE_MUSIXMATCH = "MUSIXMATCH"
    const val SOURCE_YANDEX = "YANDEX"
    const val SOURCE_LRCLIB = "LRCLIB"
    const val SOURCE_NETEASE = "NETEASE"
    const val SOURCE_KUGOU = "KUGOU"
    const val SOURCE_QQ = "QQ_MUSIC"
    const val SOURCE_KUWO = "KUWO"
    const val SOURCE_SIMPMUSIC = "SIMPMUSIC"
    const val SOURCE_MEGALOBIZ = "MEGALOBIZ"
    const val SOURCE_GENIUS = "GENIUS"
    const val SOURCE_AZLYRICS = "AZLYRICS"
    const val SOURCE_LYRIST = "LYRIST"
    const val SOURCE_LYRICS_OVH = "LYRICS_OVH"
    const val SOURCE_CHARTLYRICS = "CHARTLYRICS"

    val ALL_SOURCES: List<LyricsSourceInfo> = listOf(
        LyricsSourceInfo(SOURCE_APPLE, "Apple Music", true),
        LyricsSourceInfo(SOURCE_SPOTIFY, "Spotify", true),
        LyricsSourceInfo(SOURCE_LYRICSPLUS, "LyricsPlus", true),
        LyricsSourceInfo(SOURCE_MUSIXMATCH, "Musixmatch", true),
        LyricsSourceInfo(SOURCE_YANDEX, "Yandex Music", true),
        LyricsSourceInfo(SOURCE_LRCLIB, "LRCLIB", true),
        LyricsSourceInfo(SOURCE_NETEASE, "NetEase", true),
        LyricsSourceInfo(SOURCE_KUGOU, "Kugou", true),
        LyricsSourceInfo(SOURCE_QQ, "QQ Music", true),
        LyricsSourceInfo(SOURCE_KUWO, "Kuwo", true),
        LyricsSourceInfo(SOURCE_SIMPMUSIC, "SimpMusic", true),
        LyricsSourceInfo(SOURCE_MEGALOBIZ, "Megalobiz", true),
        LyricsSourceInfo(SOURCE_GENIUS, "Genius", false),
        LyricsSourceInfo(SOURCE_AZLYRICS, "AZLyrics", false),
        LyricsSourceInfo(SOURCE_LYRIST, "Lyrist", false),
        LyricsSourceInfo(SOURCE_LYRICS_OVH, "Lyrics.ovh", false),
        LyricsSourceInfo(SOURCE_CHARTLYRICS, "ChartLyrics", false)
    )

    fun displayNameForSourceId(sourceId: String): String {
        return ALL_SOURCES.firstOrNull { it.id == sourceId }?.displayName ?: sourceId
    }

    private const val TAG = "OnlineLyricsFetcher"
    private const val CONNECT_TIMEOUT_MS = 4200
    private const val READ_TIMEOUT_MS = 5200
    private const val TIER1_DEADLINE_MS = 6500L
    private const val TIER2_DEADLINE_MS = 5500L
    private const val APP_USER_AGENT = "MPLoc/1.5.7 (https://github.com/windex-paster/MPLoc)"
    private const val BROWSER_USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val LYRICSPLUS_MIRRORS = listOf(
        "https://lyricsplus.binimum.org",
        "https://lyricsplus.atomix.one",
        "https://lyricsplus.prjktla.workers.dev",
        "https://lyricsplus-seven.vercel.app",
        "https://lyrics-plus-backend.vercel.app"
    )

    private val executor = Executors.newFixedThreadPool(12, ThreadFactory { r ->
        Thread(r, "mploc-lyrics-io").apply { isDaemon = true }
    })

    @Volatile
    private var cachedMusixmatchToken: String? = null

    @Volatile
    private var cachedMusixmatchTokenExpiryMs: Long = 0L

    private val musixmatchTokenLock = Any()

    private val TIME_TAG_REGEX = Regex("[\\[<]\\d{1,2}:\\d{2}[.:]\\d{1,3}[\\]>]")
    private val WORD_TAG_REGEX = Regex("<\\d{1,2}:\\d{2}[.:]\\d{1,3}>")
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
    private val MEGALOBIZ_RESULT_PATTERN = Pattern.compile(
        "<a[^>]+class\\s*=\\s*[\"'][^\"']*entity_name[^\"']*[\"'][^>]+href\\s*=\\s*[\"'](/lrc/maker/[^\"']+)[\"'][^>]*title\\s*=\\s*[\"']([^\"']+)[\"']",
        Pattern.CASE_INSENSITIVE
    )
    private val MEGALOBIZ_LYRICS_PATTERN = Pattern.compile(
        "<span[^>]+id\\s*=\\s*[\"']lrc_\\d+_lyrics[\"'][^>]*>([\\s\\S]*?)</span>",
        Pattern.CASE_INSENSITIVE
    )
    private val CHARTLYRICS_PATTERN = Pattern.compile(
        "<Lyric>([\\s\\S]*?)</Lyric>",
        Pattern.CASE_INSENSITIVE
    )
    private val AZLYRICS_MARKER = "<!-- Usage of azlyrics.com content"
    private val MUSIXMATCH_WATERMARK_REGEX = Regex(
        "\\*{5,}\\s*This Lyrics is NOT for Commercial use[\\s\\S]*$",
        RegexOption.IGNORE_CASE
    )
    private val LYRICS_OVH_HEADER_REGEX = Regex("^Paroles de la chanson[^\\n]*\\n+", RegexOption.IGNORE_CASE)
    private val CJK_CHAR_REGEX = Regex("[\\u4E00-\\u9FFF\\u3040-\\u30FF\\uAC00-\\uD7AF]")

    /**
     * Fetch lyrics either from a specific user-chosen source or across all 17 sources equally.
     */
    fun fetchLyrics(
        song: Song,
        preferredSource: String = SOURCE_AUTO,
        allowFallbackOnSpecific: Boolean = false
    ): OnlineLyricsResult? {
        val (artist, title) = normalizeSongQuery(song)
        if (title.isBlank()) return null

        val primaryArtist = stripFeaturedArtists(artist)
        val cleanTitle = stripFeaturedArtists(title).ifBlank { title }
        val hasAltQuery = primaryArtist != artist || cleanTitle != title
        val queryHasCjk = CJK_CHAR_REGEX.containsMatchIn("$artist $title")

        if (preferredSource.isNotBlank() && preferredSource != SOURCE_AUTO) {
            val direct = runSingleSource(
                sourceId = preferredSource,
                song = song,
                artist = artist,
                title = title,
                primaryArtist = primaryArtist,
                cleanTitle = cleanTitle,
                hasAltQuery = hasAltQuery,
                queryHasCjk = queryHasCjk
            )
            if (direct != null || !allowFallbackOnSpecific) {
                return direct
            }
        }

        // ── Equal-priority Auto mode: query ALL 12 synced-capable databases concurrently ──
        val syncedSourceIds = ALL_SOURCES.filter { it.isSyncedSource }.map { it.id }
        val tier1Results = runSourcesConcurrently(
            sourceIds = syncedSourceIds,
            song = song,
            artist = artist,
            title = title,
            primaryArtist = primaryArtist,
            cleanTitle = cleanTitle,
            hasAltQuery = hasAltQuery,
            queryHasCjk = queryHasCjk,
            deadlineMs = TIER1_DEADLINE_MS
        )

        // Pick highest-scoring synced result (ALL databases compete equally — no LRCLIB bias!)
        val bestSynced = tier1Results
            .filter { it.isSynced }
            .maxByOrNull { computeFinalRankingScore(it) }
        if (bestSynced != null) {
            return bestSynced
        }

        // Keep best plain result from Tier 1 if any
        val bestTier1Plain = tier1Results.maxByOrNull { computeFinalRankingScore(it) }
        if (bestTier1Plain != null) {
            return bestTier1Plain
        }

        // ── Tier 2: 5 plain-text databases queried concurrently with equal scoring ──
        val plainSourceIds = ALL_SOURCES.filter { !it.isSyncedSource }.map { it.id }
        val tier2Results = runSourcesConcurrently(
            sourceIds = plainSourceIds,
            song = song,
            artist = artist,
            title = title,
            primaryArtist = primaryArtist,
            cleanTitle = cleanTitle,
            hasAltQuery = hasAltQuery,
            queryHasCjk = queryHasCjk,
            deadlineMs = TIER2_DEADLINE_MS
        )

        return tier2Results.maxByOrNull { computeFinalRankingScore(it) }
    }

    /**
     * Queries all 12 synced-capable databases concurrently and returns every synced match sorted
     * by overall quality score (used by AutoLyricsSyncEngine for cross-database timestamp transfer).
     */
    fun fetchAllSyncedCandidates(song: Song): List<OnlineLyricsResult> {
        val (artist, title) = normalizeSongQuery(song)
        if (title.isBlank()) return emptyList()

        val primaryArtist = stripFeaturedArtists(artist)
        val cleanTitle = stripFeaturedArtists(title).ifBlank { title }
        val hasAltQuery = primaryArtist != artist || cleanTitle != title
        val queryHasCjk = CJK_CHAR_REGEX.containsMatchIn("$artist $title")

        val syncedSourceIds = ALL_SOURCES.filter { it.isSyncedSource }.map { it.id }
        return runSourcesConcurrently(
            sourceIds = syncedSourceIds,
            song = song,
            artist = artist,
            title = title,
            primaryArtist = primaryArtist,
            cleanTitle = cleanTitle,
            hasAltQuery = hasAltQuery,
            queryHasCjk = queryHasCjk,
            deadlineMs = TIER1_DEADLINE_MS
        )
            .filter { it.isSynced }
            .sortedByDescending { computeFinalRankingScore(it) }
    }

    private fun computeFinalRankingScore(res: OnlineLyricsResult): Int {
        var score = res.qualityScore
        if (res.isSynced) {
            score += 100
            if (WORD_TAG_REGEX.containsMatchIn(res.lyrics)) {
                score += 40 // Word-by-word karaoke timestamps
            }
            val timedLines = res.lyrics.lines().count { TIME_TAG_REGEX.containsMatchIn(it) }
            score += minOf(timedLines, 60) / 2
        } else {
            val lineCount = res.lyrics.lines().count { it.isNotBlank() }
            score += minOf(lineCount, 60) / 3
        }
        return score
    }

    private fun runSourcesConcurrently(
        sourceIds: List<String>,
        song: Song,
        artist: String,
        title: String,
        primaryArtist: String,
        cleanTitle: String,
        hasAltQuery: Boolean,
        queryHasCjk: Boolean,
        deadlineMs: Long
    ): List<OnlineLyricsResult> {
        val futures = sourceIds.map { id ->
            id to executor.submit(Callable {
                runSingleSource(id, song, artist, title, primaryArtist, cleanTitle, hasAltQuery, queryHasCjk)
            })
        }

        val deadline = System.currentTimeMillis() + deadlineMs
        val collected = mutableListOf<OnlineLyricsResult>()
        try {
            for ((_, future) in futures) {
                val res = awaitFuture(future, deadline)
                if (res != null) {
                    collected.add(res)
                }
            }
        } finally {
            cancelAll(futures)
        }
        return collected
    }

    private fun runSingleSource(
        sourceId: String,
        song: Song,
        artist: String,
        title: String,
        primaryArtist: String,
        cleanTitle: String,
        hasAltQuery: Boolean,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        return try {
            when (sourceId) {
                SOURCE_APPLE -> fetchFromLyricsPlus(artist, title, song.album, song.duration, "apple", "Apple Music")
                    ?: if (hasAltQuery) fetchFromLyricsPlus(primaryArtist, cleanTitle, "", song.duration, "apple", "Apple Music") else null
                SOURCE_SPOTIFY -> fetchFromLyricsPlus(artist, title, song.album, song.duration, "spotify", "Spotify")
                    ?: if (hasAltQuery) fetchFromLyricsPlus(primaryArtist, cleanTitle, "", song.duration, "spotify", "Spotify") else null
                SOURCE_LYRICSPLUS -> fetchFromLyricsPlus(artist, title, song.album, song.duration, "lyricsplus,musixmatch-word", "LyricsPlus")
                    ?: if (hasAltQuery) fetchFromLyricsPlus(primaryArtist, cleanTitle, "", song.duration, "lyricsplus,musixmatch-word", "LyricsPlus") else null
                SOURCE_MUSIXMATCH -> fetchFromMusixmatch(artist, title, song.duration)
                    ?: if (hasAltQuery) fetchFromMusixmatch(primaryArtist, cleanTitle, song.duration) else null
                SOURCE_YANDEX -> fetchFromYandexMusic(artist, title)
                    ?: if (hasAltQuery) fetchFromYandexMusic(primaryArtist, cleanTitle) else null
                SOURCE_LRCLIB -> fetchFromLrcLib(artist, title, song.album, song.duration)
                    ?: if (hasAltQuery) fetchFromLrcLib(primaryArtist, cleanTitle, "", song.duration) else null
                SOURCE_NETEASE -> fetchFromNetEase(artist, title, song.duration, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromNetEase(primaryArtist, cleanTitle, song.duration, queryHasCjk) else null
                SOURCE_KUGOU -> fetchFromKugou(artist, title, song.duration, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromKugou(primaryArtist, cleanTitle, song.duration, queryHasCjk) else null
                SOURCE_QQ -> fetchFromQQMusic(artist, title, song.duration, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromQQMusic(primaryArtist, cleanTitle, song.duration, queryHasCjk) else null
                SOURCE_KUWO -> fetchFromKuwo(artist, title, song.duration, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromKuwo(primaryArtist, cleanTitle, song.duration, queryHasCjk) else null
                SOURCE_SIMPMUSIC -> fetchFromSimpMusic(artist, title, song.duration)
                    ?: if (hasAltQuery) fetchFromSimpMusic(primaryArtist, cleanTitle, song.duration) else null
                SOURCE_MEGALOBIZ -> fetchFromMegalobiz(artist, title)
                    ?: if (hasAltQuery) fetchFromMegalobiz(primaryArtist, cleanTitle) else null
                SOURCE_GENIUS -> fetchFromGenius(artist, title)
                    ?: if (hasAltQuery) fetchFromGenius(primaryArtist, cleanTitle) else null
                SOURCE_AZLYRICS -> fetchFromAzLyrics(artist, title)
                    ?: if (hasAltQuery) fetchFromAzLyrics(primaryArtist, cleanTitle) else null
                SOURCE_LYRIST -> fetchFromLyrist(artist, title)
                    ?: if (hasAltQuery) fetchFromLyrist(primaryArtist, cleanTitle) else null
                SOURCE_LYRICS_OVH -> fetchFromLyricsOvh(artist, title)
                    ?: if (hasAltQuery) fetchFromLyricsOvh(primaryArtist, cleanTitle) else null
                SOURCE_CHARTLYRICS -> fetchFromChartLyrics(artist, title)
                    ?: if (hasAltQuery) fetchFromChartLyrics(primaryArtist, cleanTitle) else null
                else -> null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "$sourceId failed: ${e.message}")
            null
        }
    }

    private fun awaitFuture(future: Future<OnlineLyricsResult?>, deadlineMs: Long): OnlineLyricsResult? {
        val remaining = (deadlineMs - System.currentTimeMillis()).coerceAtLeast(30L)
        return try {
            future.get(remaining, TimeUnit.MILLISECONDS)
        } catch (_: Throwable) {
            null
        }
    }

    private fun cancelAll(futures: List<Pair<String, Future<OnlineLyricsResult?>>>) {
        for ((_, f) in futures) {
            if (!f.isDone) {
                f.cancel(true)
            }
        }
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

    // ─────────────────────────────────────────────────────────────────────────
    // 1-3. LyricsPlus Multi-Mirror (Apple Music / Spotify / LyricsPlus + Word Sync)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLyricsPlus(
        artist: String,
        title: String,
        album: String,
        durationMs: Long,
        sourceParam: String,
        label: String
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val params = mutableListOf(
            "title=${encode(title)}",
            "source=${encode(sourceParam)}"
        )
        if (artist.isNotBlank()) params.add("artist=${encode(artist)}")
        val cleanAlbum = album.trim()
        if (cleanAlbum.isNotBlank() &&
            !cleanAlbum.equals("<unknown>", ignoreCase = true) &&
            !cleanAlbum.equals("unknown album", ignoreCase = true)
        ) {
            params.add("album=${encode(cleanAlbum)}")
        }
        if (durationMs > 1000L) {
            params.add("duration=${durationMs / 1000L}")
        }
        val queryString = params.joinToString("&")
        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/json",
            "X-Client-Package" to APP_USER_AGENT
        )

        for (mirror in LYRICSPLUS_MIRRORS) {
            val body = httpGet("$mirror/v2/lyrics/get?$queryString", headers) ?: continue
            if (!body.trimStart().startsWith("{")) continue
            val parsed = parseLyricsPlusV2Json(body, label)
            if (parsed != null) return parsed
        }
        return null
    }

    private fun parseLyricsPlusV2Json(body: String, fallbackLabel: String): OnlineLyricsResult? {
        val root = JSONObject(body)
        val lyricsArr = root.optJSONArray("lyrics") ?: return null
        if (lyricsArr.length() < 3) return null

        val type = root.optString("type", "")
        val metaSource = root.optJSONObject("metadata")?.optString("source", "")?.trim().orEmpty()
        val displaySource = when {
            fallbackLabel == "Apple Music" || metaSource.equals("Apple", ignoreCase = true) -> "Apple Music"
            fallbackLabel == "Spotify" || metaSource.equals("Spotify", ignoreCase = true) -> "Spotify"
            metaSource.isNotBlank() -> metaSource
            else -> fallbackLabel
        }

        val sb = StringBuilder()
        var validLines = 0
        var hasWordTags = false

        for (i in 0 until lyricsArr.length()) {
            val item = lyricsArr.optJSONObject(i) ?: continue
            val lineTime = item.optLong("time", -1L)
            val lineText = item.optString("text", "").trim()
            val syllabus = item.optJSONArray("syllabus")

            if (lineTime < 0L) continue
            val lineTag = LyricsStorageManager.formatLrcTimestamp(lineTime)

            if (syllabus != null && syllabus.length() > 0) {
                val wordSb = StringBuilder()
                var wordsAdded = 0
                for (w in 0 until syllabus.length()) {
                    val wordObj = syllabus.optJSONObject(w) ?: continue
                    val wTime = wordObj.optLong("time", lineTime)
                    val wText = wordObj.optString("text", "")
                    if (wText.isEmpty()) continue
                    if (wordsAdded > 0 && !wText.startsWith(" ") && !wordSb.endsWith(" ")) {
                        // Preserve spacing if syllabus chunks don't include trailing spaces
                    }
                    wordSb.append(formatWordTimestamp(wTime)).append(wText)
                    wordsAdded++
                }
                if (wordsAdded > 0) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(lineTag).append(" ").append(wordSb)
                    validLines++
                    hasWordTags = true
                    continue
                }
            }

            if (lineText.isNotBlank()) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(lineTag).append(" ").append(lineText)
                validLines++
            }
        }

        if (validLines < 3) return null
        val lrc = sb.toString().trim()
        if (!isValidLyricsText(lrc, expectSynced = true)) return null
        val baseScore = if (hasWordTags || type.equals("Word", ignoreCase = true)) 95 else 82
        return OnlineLyricsResult(
            lyrics = lrc,
            source = displaySource,
            isSynced = true,
            qualityScore = baseScore
        )
    }

    private fun formatWordTimestamp(timeMs: Long): String {
        val safeMs = timeMs.coerceAtLeast(0L)
        val totalSeconds = safeMs / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val centis = (safeMs % 1000L) / 10L
        return String.format(Locale.US, "<%02d:%02d.%02d>", minutes, seconds, centis)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 4. LRCLIB (Synced LRC + Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLrcLib(
        artist: String,
        title: String,
        album: String,
        durationMs: Long
    ): OnlineLyricsResult? {
        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/json"
        )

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
                parseLrcLibObject(obj, matchScore = 88)?.let { return it }
            }
        }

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
            val candTitle = normalizeCompare(item.optString("trackName", ""))
            val candArtist = normalizeCompare(item.optString("artistName", ""))
            val candDur = item.optDouble("duration", -1.0)
            val matchScore = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candDur)
            val candidate = parseLrcLibObject(item, matchScore = matchScore) ?: continue

            val rank = matchScore + if (candidate.isSynced) 60 else 0
            if (rank > bestScore) {
                bestScore = rank
                bestResult = candidate
            }
        }

        return if (bestScore >= 15) bestResult else null
    }

    private fun parseLrcLibObject(obj: JSONObject, matchScore: Int): OnlineLyricsResult? {
        if (obj.optBoolean("instrumental", false)) return null
        val synced = obj.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        if (synced != null && isValidLyricsText(synced, expectSynced = true)) {
            return OnlineLyricsResult(lyrics = synced.trim(), source = "LRCLIB", isSynced = true, qualityScore = matchScore)
        }
        val plain = obj.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
        if (plain != null && isValidLyricsText(plain, expectSynced = false)) {
            return OnlineLyricsResult(lyrics = plain.trim(), source = "LRCLIB", isSynced = false, qualityScore = matchScore)
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. Musixmatch (Synced LRC + Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun getMusixmatchToken(): String? {
        val now = System.currentTimeMillis()
        cachedMusixmatchToken?.let { tok ->
            if (now < cachedMusixmatchTokenExpiryMs) return tok
        }
        synchronized(musixmatchTokenLock) {
            cachedMusixmatchToken?.let { tok ->
                if (System.currentTimeMillis() < cachedMusixmatchTokenExpiryMs) return tok
            }
            val headers = mapOf(
                "User-Agent" to BROWSER_USER_AGENT,
                "Accept" to "application/json",
                "Origin" to "https://www.musixmatch.com",
                "Referer" to "https://www.musixmatch.com/",
                "Cookie" to "AWSELB=0; x-mxm-user-id="
            )
            val body = httpGet(
                "https://apic-desktop.musixmatch.com/ws/1.1/token.get?app_id=web-desktop-app-v1.0",
                headers
            ) ?: return null
            if (!body.trimStart().startsWith("{")) return null
            val json = JSONObject(body)
            val statusCode = json.optJSONObject("message")?.optJSONObject("header")?.optInt("status_code", 0) ?: 0
            if (statusCode != 200) return null
            val token = json.optJSONObject("message")
                ?.optJSONObject("body")
                ?.optString("user_token", "")
                ?.takeIf { it.isNotBlank() && !it.contains("UpgradeOnly", ignoreCase = true) }
                ?: return null
            cachedMusixmatchToken = token
            cachedMusixmatchTokenExpiryMs = System.currentTimeMillis() + 10L * 60L * 1000L
            return token
        }
    }

    private fun fetchFromMusixmatch(artist: String, title: String, durationMs: Long): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val token = getMusixmatchToken() ?: return null
        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "application/json",
            "Origin" to "https://www.musixmatch.com",
            "Referer" to "https://www.musixmatch.com/",
            "Cookie" to "AWSELB=0; x-mxm-user-id="
        )
        val params = mutableListOf(
            "format=json",
            "namespace=lyrics_richsynched",
            "subtitle_format=lrc",
            "app_id=web-desktop-app-v1.0",
            "q_track=${encode(title)}",
            "usertoken=${encode(token)}"
        )
        if (artist.isNotBlank()) params.add("q_artist=${encode(artist)}")
        if (durationMs > 1000L) params.add("f_subtitle_length=${durationMs / 1000L}")

        val url = "https://apic-desktop.musixmatch.com/ws/1.1/macro.subtitles.get?${params.joinToString("&")}"
        val body = httpGet(url, headers) ?: return null
        if (!body.trimStart().startsWith("{")) return null

        val root = JSONObject(body)
        val statusCode = root.optJSONObject("message")?.optJSONObject("header")?.optInt("status_code", 0) ?: 0
        if (statusCode == 401 || statusCode == 402) {
            cachedMusixmatchToken = null
            cachedMusixmatchTokenExpiryMs = 0L
            return null
        }
        if (statusCode != 200) return null

        val macroCalls = root.optJSONObject("message")
            ?.optJSONObject("body")
            ?.optJSONObject("macro_calls")
            ?: return null

        var matchScore = 75
        val matchedTrack = macroCalls.optJSONObject("matcher.track.get")
            ?.optJSONObject("message")
            ?.optJSONObject("body")
            ?.optJSONObject("track")
        if (matchedTrack != null) {
            if (matchedTrack.optInt("instrumental", 0) == 1) return null
            val candTitle = normalizeCompare(matchedTrack.optString("track_name", ""))
            val candArtist = normalizeCompare(matchedTrack.optString("artist_name", ""))
            matchScore = scoreMatch(normalizeCompare(title), normalizeCompare(artist), candTitle, candArtist, -1.0, -1.0)
            if (matchScore < 10) return null
        }

        val subtitleBody = macroCalls.optJSONObject("track.subtitles.get")
            ?.optJSONObject("message")
            ?.optJSONObject("body")
            ?.optJSONArray("subtitle_list")
            ?.optJSONObject(0)
            ?.optJSONObject("subtitle")
            ?.optString("subtitle_body", "")
            ?.trim()
            .orEmpty()
        if (subtitleBody.isNotBlank() && isValidLyricsText(subtitleBody, expectSynced = true)) {
            return OnlineLyricsResult(lyrics = subtitleBody, source = "Musixmatch", isSynced = true, qualityScore = matchScore)
        }

        val lyricsBody = macroCalls.optJSONObject("track.lyrics.get")
            ?.optJSONObject("message")
            ?.optJSONObject("body")
            ?.optJSONObject("lyrics")
            ?.optString("lyrics_body", "")
            ?.replace(MUSIXMATCH_WATERMARK_REGEX, "")
            ?.trim()
            .orEmpty()
        if (lyricsBody.isNotBlank() && isValidLyricsText(lyricsBody, expectSynced = false)) {
            return OnlineLyricsResult(lyrics = lyricsBody, source = "Musixmatch", isSynced = false, qualityScore = matchScore)
        }

        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. Yandex Music (Synced + Plain)
    // ─────────────────────────────────────────────────────────────────────────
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

            val score = scoreMatch(normTitle, normArtist, itemTitle, itemArtist, -1.0, -1.0)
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
                if (isValidLyricsText(fullLyrics, expectSynced = isSynced)) {
                    return OnlineLyricsResult(
                        lyrics = fullLyrics,
                        source = "Yandex Music",
                        isSynced = isSynced,
                        qualityScore = bestScore
                    )
                }
            }
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 7. NetEase Cloud Music 163 (Synced LRC + Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromNetEase(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "application/json",
            "Referer" to "https://music.163.com/",
            "Origin" to "https://music.163.com"
        )

        val searchUrl = "https://music.163.com/api/search/get/web?s=${encode(query)}&type=1&offset=0&limit=6"
        val searchBody = httpGet(searchUrl, headers) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val songs = JSONObject(searchBody)
            .optJSONObject("result")
            ?.optJSONArray("songs")
            ?: return null
        if (songs.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        val scoredIds = mutableListOf<Pair<Long, Int>>()
        for (i in 0 until minOf(songs.length(), 6)) {
            val item = songs.optJSONObject(i) ?: continue
            val id = item.optLong("id", -1L)
            if (id <= 0L) continue
            val candTitle = normalizeCompare(item.optString("name", ""))
            val artistsArr = item.optJSONArray("artists")
            val candArtist = buildString {
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        if (j > 0) append(' ')
                        append(artistsArr.optJSONObject(j)?.optString("name", "").orEmpty())
                    }
                }
            }.let { normalizeCompare(it) }
            val candSec = item.optLong("duration", -1L).let { if (it > 1000L) it / 1000.0 else -1.0 }
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)
            if (score >= 20) {
                scoredIds.add(id to score)
            }
        }

        val topCandidate = scoredIds.maxByOrNull { it.second } ?: return null
        val lyricUrl = "https://music.163.com/api/song/lyric?id=${topCandidate.first}&lv=1&kv=1&tv=-1"
        val lyricBody = httpGet(lyricUrl, headers) ?: return null
        if (!lyricBody.trimStart().startsWith("{")) return null

        val lyricJson = JSONObject(lyricBody)
        if (lyricJson.optBoolean("nolyric", false) || lyricJson.optBoolean("uncollected", false)) return null
        val lrcText = lyricJson.optJSONObject("lrc")?.optString("lyric", "")?.trim().orEmpty()
        if (lrcText.isBlank()) return null

        if (!queryHasCjk && isMostlyCjk(lrcText)) return null

        val isSynced = TIME_TAG_REGEX.containsMatchIn(lrcText)
        if (!isValidLyricsText(lrcText, expectSynced = isSynced)) return null
        return OnlineLyricsResult(lyrics = lrcText, source = "NetEase", isSynced = isSynced, qualityScore = topCandidate.second)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 8. Kugou Music (Synced LRC, Base64 decoded)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromKugou(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val keyword = if (artist.isNotBlank()) "$artist - $title" else title
        if (keyword.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "application/json"
        )
        val durParam = if (durationMs > 1000L) "&duration=$durationMs" else ""
        val searchUrl = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=${encode(keyword)}$durParam"
        val searchBody = httpGet(searchUrl, headers) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val candidates = JSONObject(searchBody).optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        var bestId: String? = null
        var bestKey: String? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until minOf(candidates.length(), 6)) {
            val c = candidates.optJSONObject(i) ?: continue
            val id = c.optString("id", "").takeIf { it.isNotBlank() } ?: continue
            val accessKey = c.optString("accesskey", "").takeIf { it.isNotBlank() } ?: continue
            val candTitle = normalizeCompare(c.optString("song", ""))
            val candArtist = normalizeCompare(c.optString("singer", ""))
            val candSec = c.optLong("duration", -1L).let { if (it > 1000L) it / 1000.0 else -1.0 }
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec) +
                (c.optInt("score", 0) / 10)
            if (score > bestScore) {
                bestScore = score
                bestId = id
                bestKey = accessKey
            }
        }

        if (bestId == null || bestKey == null || bestScore < 25) return null

        val dlUrl = "https://krcs.kugou.com/download?ver=1&man=yes&client=pc&fmt=lrc&id=${encode(bestId)}&accesskey=${encode(bestKey)}"
        val dlBody = httpGet(dlUrl, headers) ?: return null
        if (!dlBody.trimStart().startsWith("{")) return null

        val encodedContent = JSONObject(dlBody).optString("content", "").trim()
        if (encodedContent.isBlank()) return null

        val decoded = try {
            String(Base64.decode(encodedContent, Base64.DEFAULT), Charsets.UTF_8)
                .replace("\uFEFF", "")
                .replace("\r\n", "\n")
                .trim()
        } catch (_: Throwable) {
            return null
        }

        if (!queryHasCjk && isMostlyCjk(decoded)) return null

        val isSynced = TIME_TAG_REGEX.containsMatchIn(decoded)
        if (!isValidLyricsText(decoded, expectSynced = isSynced)) return null
        return OnlineLyricsResult(lyrics = decoded, source = "Kugou", isSynced = isSynced, qualityScore = bestScore)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 9. QQ Music (Synced LRC)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromQQMusic(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "application/json",
            "Referer" to "https://y.qq.com/"
        )
        val searchUrl = "https://c.y.qq.com/soso/fcgi-bin/client_search_cp?w=${encode(query)}&format=json&n=6&p=1"
        val searchBody = httpGet(searchUrl, headers) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val list = JSONObject(searchBody)
            .optJSONObject("data")
            ?.optJSONObject("song")
            ?.optJSONArray("list")
            ?: return null
        if (list.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        var bestMid: String? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until minOf(list.length(), 6)) {
            val item = list.optJSONObject(i) ?: continue
            val songMid = item.optString("songmid", "").takeIf { it.isNotBlank() } ?: continue
            val candTitle = normalizeCompare(item.optString("songname", ""))
            val singersArr = item.optJSONArray("singer")
            val candArtist = buildString {
                if (singersArr != null) {
                    for (j in 0 until singersArr.length()) {
                        if (j > 0) append(' ')
                        append(singersArr.optJSONObject(j)?.optString("name", "").orEmpty())
                    }
                }
            }.let { normalizeCompare(it) }
            val candSec = item.optInt("interval", -1).let { if (it > 0) it.toDouble() else -1.0 }
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)
            if (score > bestScore) {
                bestScore = score
                bestMid = songMid
            }
        }

        if (bestMid == null || bestScore < 20) return null

        val lyricUrl = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${encode(bestMid)}&format=json&nobase64=1"
        val lyricBody = httpGet(lyricUrl, headers) ?: return null
        if (!lyricBody.trimStart().startsWith("{")) return null

        val rawLyric = JSONObject(lyricBody).optString("lyric", "").trim()
        if (rawLyric.isBlank()) return null

        val decoded = decodeHtmlEntitiesPreservingNewlines(rawLyric).trim()
        if (!queryHasCjk && isMostlyCjk(decoded)) return null

        val isSynced = TIME_TAG_REGEX.containsMatchIn(decoded)
        if (!isValidLyricsText(decoded, expectSynced = isSynced)) return null
        return OnlineLyricsResult(lyrics = decoded, source = "QQ Music", isSynced = isSynced, qualityScore = bestScore)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 10. Kuwo Music (Synced LRC)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromKuwo(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "application/json",
            "Referer" to "https://www.kuwo.cn/"
        )
        val searchUrl = "https://search.kuwo.cn/r.s?all=${encode(query)}&ft=music&itemset=web_2013&client=kt&pn=0&rn=6&rformat=json&encoding=utf8"
        val rawSearch = httpGet(searchUrl, headers)?.replace("'", "\"") ?: return null
        if (!rawSearch.trimStart().startsWith("{")) return null

        val absList = JSONObject(rawSearch).optJSONArray("abslist") ?: return null
        if (absList.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        var bestMusicId: String? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until minOf(absList.length(), 6)) {
            val item = absList.optJSONObject(i) ?: continue
            val rid = item.optString("MUSICRID", "").removePrefix("MUSIC_").trim()
            if (rid.isBlank()) continue
            val candTitle = normalizeCompare(item.optString("SONGNAME", item.optString("NAME", "")))
            val candArtist = normalizeCompare(item.optString("ARTIST", ""))
            val candSec = item.optString("DURATION", "-1").toDoubleOrNull() ?: -1.0
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)
            if (score > bestScore) {
                bestScore = score
                bestMusicId = rid
            }
        }

        if (bestMusicId == null || bestScore < 20) return null

        val lrcUrl = "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=${encode(bestMusicId)}"
        val lrcBody = httpGet(lrcUrl, headers) ?: return null
        if (!lrcBody.trimStart().startsWith("{")) return null

        val lrcList = JSONObject(lrcBody)
            .optJSONObject("data")
            ?.optJSONArray("lrclist")
            ?: return null
        if (lrcList.length() < 3) return null

        val sb = StringBuilder()
        for (i in 0 until lrcList.length()) {
            val row = lrcList.optJSONObject(i) ?: continue
            val sec = row.optString("time", "").toDoubleOrNull() ?: continue
            val text = row.optString("lineLyric", "").trim()
            if (text.isBlank()) continue
            if (sb.isNotEmpty()) sb.append("\n")
            sb.append(LyricsStorageManager.formatLrcTimestamp((sec * 1000.0).toLong()))
                .append(" ")
                .append(text)
        }
        val lrc = sb.toString().trim()
        if (!queryHasCjk && isMostlyCjk(lrc)) return null
        if (!isValidLyricsText(lrc, expectSynced = true)) return null
        return OnlineLyricsResult(lyrics = lrc, source = "Kuwo", isSynced = true, qualityScore = bestScore)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 11. SimpMusic Community Lyrics API (Synced LRC + Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromSimpMusic(artist: String, title: String, durationMs: Long): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/json"
        )
        val url = "https://api-lyrics.simpmusic.org/v1/search?q=${encode(query)}"
        val body = httpGet(url, headers) ?: return null
        val trimmed = body.trimStart()

        val items: JSONArray = when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> JSONObject(trimmed).optJSONArray("data") ?: return null
            else -> return null
        }
        if (items.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        var bestResult: OnlineLyricsResult? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until minOf(items.length(), 8)) {
            val item = items.optJSONObject(i) ?: continue
            val candTitle = normalizeCompare(item.optString("title", item.optString("trackName", "")))
            val candArtist = normalizeCompare(item.optString("artist", item.optString("artistName", "")))
            val candSec = item.optDouble("durationSeconds", item.optDouble("duration", -1.0))
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)

            val synced = item.optString("syncedLyrics", "").takeIf { it.isNotBlank() && it != "null" }
            val plain = item.optString("plainLyrics", "").takeIf { it.isNotBlank() && it != "null" }
            val candidate = when {
                synced != null && isValidLyricsText(synced, expectSynced = true) ->
                    OnlineLyricsResult(synced.trim(), "SimpMusic", isSynced = true, qualityScore = score)
                plain != null && isValidLyricsText(plain, expectSynced = false) ->
                    OnlineLyricsResult(plain.trim(), "SimpMusic", isSynced = false, qualityScore = score)
                else -> null
            } ?: continue

            val rank = score + if (candidate.isSynced) 60 else 0
            if (rank > bestScore) {
                bestScore = rank
                bestResult = candidate
            }
        }

        return if (bestScore >= 15) bestResult else null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 12. Megalobiz (Community Synced LRC)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromMegalobiz(artist: String, title: String): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "text/html,application/xhtml+xml"
        )
        val searchUrl = "https://www.megalobiz.com/search/all?qry=${encode(query)}"
        val searchHtml = httpGet(searchUrl, headers) ?: return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val matcher = MEGALOBIZ_RESULT_PATTERN.matcher(searchHtml)

        var bestHref: String? = null
        var bestScore = Int.MIN_VALUE
        var seen = 0

        while (matcher.find() && seen < 10) {
            seen++
            val href = matcher.group(1) ?: continue
            val rawLabel = decodeHtmlEntitiesPreservingNewlines(matcher.group(2) ?: "")
            val normLabel = normalizeCompare(rawLabel)

            var score = 0
            if (normTitle.isNotBlank() && normLabel.contains(normTitle)) score += 45
            if (normArtist.isNotBlank()) {
                if (normLabel.contains(normArtist)) score += 35
                else score -= 15
            }
            if (score > bestScore) {
                bestScore = score
                bestHref = href
            }
        }

        val targetHref = bestHref ?: return null
        if (bestScore < 35) return null

        val pageHtml = httpGet("https://www.megalobiz.com$targetHref", headers) ?: return null
        val lyricsMatcher = MEGALOBIZ_LYRICS_PATTERN.matcher(pageHtml)
        if (!lyricsMatcher.find()) return null

        val rawSpan = lyricsMatcher.group(1) ?: return null
        val cleaned = decodeHtmlEntitiesPreservingNewlines(
            rawSpan.replace(BR_TAG_REGEX, "\n").replace(HTML_TAG_REGEX, "")
        ).trim()

        val isSynced = TIME_TAG_REGEX.containsMatchIn(cleaned)
        if (!isValidLyricsText(cleaned, expectSynced = isSynced)) return null
        return OnlineLyricsResult(lyrics = cleaned, source = "Megalobiz", isSynced = isSynced, qualityScore = bestScore)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 13. Genius (Plain)
    // ─────────────────────────────────────────────────────────────────────────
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

                val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, -1.0, -1.0)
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
        if (!isValidLyricsText(extracted, expectSynced = false)) return null
        return OnlineLyricsResult(lyrics = extracted, source = "Genius", isSynced = false, qualityScore = bestScore)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 14. AZLyrics (Direct URL Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromAzLyrics(artist: String, title: String): OnlineLyricsResult? {
        if (artist.isBlank() || title.isBlank()) return null
        var slugArtist = artist.lowercase(Locale.ROOT).trim()
        if (slugArtist.startsWith("the ")) slugArtist = slugArtist.removePrefix("the ")
        slugArtist = slugArtist.replace(Regex("[^a-z0-9]"), "")
        val slugTitle = title.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (slugArtist.length < 2 || slugTitle.length < 2) return null

        val headers = mapOf(
            "User-Agent" to BROWSER_USER_AGENT,
            "Accept" to "text/html,application/xhtml+xml"
        )
        val html = httpGet("https://www.azlyrics.com/lyrics/$slugArtist/$slugTitle.html", headers) ?: return null
        val markerIdx = html.indexOf(AZLYRICS_MARKER)
        if (markerIdx < 0) return null
        val commentEnd = html.indexOf("-->", markerIdx)
        if (commentEnd < 0) return null
        val divEnd = html.indexOf("</div>", commentEnd)
        if (divEnd <= commentEnd) return null

        val rawBlock = html.substring(commentEnd + 3, divEnd)
        val cleaned = decodeHtmlEntitiesPreservingNewlines(
            rawBlock.replace(BR_TAG_REGEX, "\n").replace(HTML_TAG_REGEX, "")
        )
            .lines()
            .joinToString("\n") { it.trim() }
            .replace(MULTI_BLANK_LINES_REGEX, "\n\n")
            .trim()

        if (!isValidLyricsText(cleaned, expectSynced = false)) return null
        return OnlineLyricsResult(lyrics = cleaned, source = "AZLyrics", isSynced = false, qualityScore = 70)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 15. Lyrist (Plain JSON API)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLyrist(artist: String, title: String): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/json"
        )
        val url = if (artist.isNotBlank()) {
            "https://lyrist.vercel.app/api/${encodePathSegment(title)}/${encodePathSegment(artist)}"
        } else {
            "https://lyrist.vercel.app/api/${encodePathSegment(title)}"
        }
        val body = httpGet(url, headers) ?: return null
        if (!body.trimStart().startsWith("{")) return null
        val json = JSONObject(body)
        val lyrics = json.optString("lyrics", "").trim()
        if (lyrics.isBlank() || lyrics == "null") return null

        var score = 60
        val returnedTitle = normalizeCompare(json.optString("title", ""))
        val returnedArtist = normalizeCompare(json.optString("artist", ""))
        if (returnedTitle.isNotBlank()) {
            score = scoreMatch(normalizeCompare(title), normalizeCompare(artist), returnedTitle, returnedArtist, -1.0, -1.0)
            if (score < 10) return null
        }

        if (!isValidLyricsText(lyrics, expectSynced = false)) return null
        return OnlineLyricsResult(lyrics = lyrics, source = "Lyrist", isSynced = false, qualityScore = score)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 16. Lyrics.ovh (Plain JSON API)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLyricsOvh(artist: String, title: String): OnlineLyricsResult? {
        if (artist.isBlank() || title.isBlank()) return null
        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/json"
        )
        val url = "https://api.lyrics.ovh/v1/${encodePathSegment(artist)}/${encodePathSegment(title)}"
        val body = httpGet(url, headers) ?: return null
        if (!body.trimStart().startsWith("{")) return null
        val raw = JSONObject(body).optString("lyrics", "").trim()
        if (raw.isBlank() || raw == "null") return null

        val cleaned = raw
            .replace("\r\n", "\n")
            .replace(LYRICS_OVH_HEADER_REGEX, "")
            .replace(MULTI_BLANK_LINES_REGEX, "\n\n")
            .trim()
        if (!isValidLyricsText(cleaned, expectSynced = false)) return null
        return OnlineLyricsResult(lyrics = cleaned, source = "Lyrics.ovh", isSynced = false, qualityScore = 62)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 17. ChartLyrics (Plain XML API)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromChartLyrics(artist: String, title: String): OnlineLyricsResult? {
        if (artist.isBlank() || title.isBlank()) return null
        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/xml,text/xml"
        )
        val url = "https://api.chartlyrics.com/apiv1.asmx/SearchLyricDirect?artist=${encode(artist)}&song=${encode(title)}"
        val xml = httpGet(url, headers) ?: return null
        val matcher = CHARTLYRICS_PATTERN.matcher(xml)
        if (!matcher.find()) return null
        val raw = matcher.group(1)?.trim().orEmpty()
        if (raw.isBlank()) return null
        val decoded = decodeHtmlEntitiesPreservingNewlines(raw)
            .replace(MULTI_BLANK_LINES_REGEX, "\n\n")
            .trim()
        if (!isValidLyricsText(decoded, expectSynced = false)) return null
        return OnlineLyricsResult(lyrics = decoded, source = "ChartLyrics", isSynced = false, qualityScore = 58)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Shared scoring, validation & HTML parsing helpers
    // ─────────────────────────────────────────────────────────────────────────
    private fun scoreMatch(
        normTitle: String,
        normArtist: String,
        candTitle: String,
        candArtist: String,
        targetSec: Double,
        candSec: Double
    ): Int {
        var score = 0
        if (normTitle.isNotBlank()) {
            when {
                candTitle == normTitle -> score += 50
                candTitle.contains(normTitle) || normTitle.contains(candTitle) -> score += 26
                else -> score -= 20
            }
        }
        if (normArtist.isNotBlank()) {
            when {
                candArtist == normArtist -> score += 35
                candArtist.contains(normArtist) || normArtist.contains(candArtist) -> score += 20
                else -> score -= 18
            }
        }
        if (targetSec > 0.0 && candSec > 0.0) {
            val diff = abs(candSec - targetSec)
            when {
                diff <= 3.0 -> score += 22
                diff <= 12.0 -> score += 10
                diff > 35.0 -> score -= 25
            }
        }
        return score
    }

    private fun isValidLyricsText(text: String, expectSynced: Boolean): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 25) return false
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.contains("纯音乐，请欣赏") ||
            lower.contains("此歌曲为没有填词的纯音乐") ||
            lower.contains("we do not have the lyrics for") ||
            lower.contains("unfortunately, we are not licensed")
        ) {
            return false
        }
        if (expectSynced) {
            val nonMetaTimedLines = trimmed.lines().count { line ->
                TIME_TAG_REGEX.containsMatchIn(line) &&
                    TIME_TAG_REGEX.replace(line, "").trim().let { body ->
                        body.isNotBlank() &&
                            !body.startsWith("作词") &&
                            !body.startsWith("作曲") &&
                            !body.startsWith("编曲")
                    }
            }
            return nonMetaTimedLines >= 3
        }
        val nonEmptyLines = trimmed.lines().count { it.trim().length >= 2 }
        return nonEmptyLines >= 3
    }

    private fun isMostlyCjk(text: String): Boolean {
        val plain = TIME_TAG_REGEX.replace(text, "")
        var letters = 0
        var cjk = 0
        for (ch in plain) {
            if (ch.isLetter()) {
                letters++
                if (ch in '\u4E00'..'\u9FFF' || ch in '\u3040'..'\u30FF' || ch in '\uAC00'..'\uD7AF') {
                    cjk++
                }
            }
        }
        return letters >= 12 && (cjk.toFloat() / letters.toFloat()) > 0.65f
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

    private fun encodePathSegment(value: String): String {
        return URLEncoder.encode(value, "UTF-8").replace("+", "%20")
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

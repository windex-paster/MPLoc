package com.demonlab.lune.tools

import android.text.Html
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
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

enum class LyricsServiceStatus {
    WORKING,
    NOT_FOUND,
    GEO_BLOCKED,
    TIMEOUT,
    ERROR
}

data class LyricsServiceCheckResult(
    val source: LyricsSourceInfo,
    val status: LyricsServiceStatus,
    val latencyMs: Long,
    val isSynced: Boolean = false,
    val hasWordSync: Boolean = false,
    val lineCount: Int = 0,
    val previewLine: String = "",
    val httpCode: Int? = null,
    val detail: String = ""
)

/**
 * Fetches lyrics across 13 live-verified online databases with equal priority (no LRCLIB bias):
 *
 * Synced-capable databases (11, queried concurrently and scored equally by match & sync quality):
 *  - Apple Music (word/line synced via lyricsplus.binimum.org?source=apple)
 *  - BetterLyrics (Apple Music TTML word/line synced via lyrics-api.boidu.dev with duration)
 *  - LyricsPlus (word/line/plain via lyricsplus.binimum.org?source=qq + auto fallback)
 *  - Deezer (official anonymous JWT + GraphQL word/line/plain lyrics)
 *  - Megalobiz (official public synced LRC API api.megalobiz.com/api/public/v1)
 *  - NetEase Cloud Music (search/get + cloudsearch/pc fallback + lyric/v1 YRC word-sync & LRC)
 *  - Kugou Music (krcs.kugou.com search + Base64 LRC download)
 *  - QQ Music (smartbox_new.fcg search + fcg_query_lyric_new.fcg synced LRC)
 *  - Lrc.cx (api.lrc.cx/jsonapi TTML word-sync & LRC + /lyrics fallback)
 *  - LRCLIB (lrclib.net synced LRC + plain)
 *  - Yandex Music (mobile API api.music.yandex.net for RU/CIS tracks)
 *
 * Plain-text fallback databases (2, queried concurrently if no synced DB matches, or on demand):
 *  - Popcat (api.popcat.xyz/lyrics)
 *  - Lyrics.ovh (api.lyrics.ovh/v1 + /suggest canonical lookup fallback)
 */
object OnlineLyricsFetcher {

    const val SOURCE_AUTO = "AUTO"
    const val SOURCE_APPLE = "APPLE_MUSIC"
    const val SOURCE_BETTERLYRICS = "BETTERLYRICS"
    const val SOURCE_LYRICSPLUS = "LYRICSPLUS"
    const val SOURCE_DEEZER = "DEEZER"
    const val SOURCE_MEGALOBIZ = "MEGALOBIZ"
    const val SOURCE_NETEASE = "NETEASE"
    const val SOURCE_KUGOU = "KUGOU"
    const val SOURCE_QQ = "QQ_MUSIC"
    const val SOURCE_LRCCX = "LRC_CX"
    const val SOURCE_YANDEX = "YANDEX"
    const val SOURCE_LRCLIB = "LRCLIB"
    const val SOURCE_POPCAT = "POPCAT"
    const val SOURCE_LYRICS_OVH = "LYRICS_OVH"

    val ALL_SOURCES: List<LyricsSourceInfo> = listOf(
        LyricsSourceInfo(SOURCE_APPLE, "Apple Music", true),
        LyricsSourceInfo(SOURCE_BETTERLYRICS, "BetterLyrics", true),
        LyricsSourceInfo(SOURCE_LYRICSPLUS, "LyricsPlus", true),
        LyricsSourceInfo(SOURCE_DEEZER, "Deezer", true),
        LyricsSourceInfo(SOURCE_MEGALOBIZ, "Megalobiz", true),
        LyricsSourceInfo(SOURCE_NETEASE, "NetEase", true),
        LyricsSourceInfo(SOURCE_KUGOU, "Kugou", true),
        LyricsSourceInfo(SOURCE_QQ, "QQ Music", true),
        LyricsSourceInfo(SOURCE_LRCCX, "Lrc.cx", true),
        LyricsSourceInfo(SOURCE_LRCLIB, "LRCLIB", true),
        LyricsSourceInfo(SOURCE_YANDEX, "Yandex Music", true),
        LyricsSourceInfo(SOURCE_POPCAT, "Popcat", false),
        LyricsSourceInfo(SOURCE_LYRICS_OVH, "Lyrics.ovh", false)
    )

    fun displayNameForSourceId(sourceId: String): String {
        return ALL_SOURCES.firstOrNull { it.id == sourceId }?.displayName ?: sourceId
    }

    private const val TAG = "OnlineLyricsFetcher"
    private const val CONNECT_TIMEOUT_MS = 5000
    private const val READ_TIMEOUT_MS = 6500
    private const val TIER1_DEADLINE_MS = 8500L
    private const val TIER2_DEADLINE_MS = 6000L
    private const val APP_USER_AGENT = "MPLoc/1.5.7 (https://github.com/windex-paster/MPLoc)"
    private const val DESKTOP_BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val LYRICSPLUS_BASE = "https://lyricsplus.binimum.org"

    private val executor = Executors.newFixedThreadPool(12, ThreadFactory { r ->
        Thread(r, "mploc-lyrics-io").apply { isDaemon = true }
    })

    // In-memory cache for Deezer anonymous JWT (~4 min TTL)
    private val deezerJwtLock = Any()
    @Volatile
    private var cachedDeezerJwt: String? = null
    @Volatile
    private var cachedDeezerJwtExpiryMs: Long = 0L

    private class HttpProbeTracker {
        var lastHttpCode: Int? = null
        var any2xx: Boolean = false
        var sawTimeout: Boolean = false
        var sawNetworkError: Boolean = false
        var lastError: String? = null
    }

    private val probeTracker = ThreadLocal<HttpProbeTracker?>()

    private val TIME_TAG_REGEX = Regex("[\\[<]\\d{1,2}:\\d{2}[.:]\\d{1,3}[\\]>]")
    private val WORD_TAG_REGEX = Regex("<\\d{1,2}:\\d{2}[.:]\\d{1,3}>")
    private val FILE_EXT_REGEX = Regex("\\.(mp3|flac|m4a|ogg|wav|opus|aac|wma|wv|alac)$", RegexOption.IGNORE_CASE)
    private val NOISE_BRACKETS_REGEX = Regex(
        "\\s*[(\\[](?:official\\s*(?:music\\s*)?(?:video|audio|lyric(?:s)?\\s*video|visualizer)|lyrics?|audio|video|hd|hq|4k|remaster(?:ed)?(?:\\s+\\d{4})?|\\d{3,4}\\s*kbps|explicit|clean|original\\s*mix|radio\\s*edit|slowed(?:\\s*\\+\\s*reverb)?|sped\\s*up|nightcore|prod\\.?[^)\\]]*|bass\\s*boosted)[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val FEAT_REGEX = Regex(
        "\\s*[(\\[\\-]*\\s*(?:feat\\.?|ft\\.?|featuring|при\\s+уч\\.?|уч\\.?)\\b.*$",
        RegexOption.IGNORE_CASE
    )
    private val ARTIST_SPLIT_REGEX = Regex("\\s*(?:/|,|&|;|×|\\+|\\bx\\b|\\bfeat\\.?\\b|\\bft\\.?\\b|\\bпри\\s+уч\\.?\\b)\\s*", RegexOption.IGNORE_CASE)
    private val WHITESPACE_REGEX = Regex("\\s+")
    private val MULTI_BLANK_LINES_REGEX = Regex("\\n{3,}")
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val TTML_P_PATTERN = Pattern.compile("<p\\b([^>]*)>([\\s\\S]*?)</p>", Pattern.CASE_INSENSITIVE)
    private val TTML_SPAN_PATTERN = Pattern.compile("<span\\b([^>]*)>([\\s\\S]*?)</span>", Pattern.CASE_INSENSITIVE)
    private val TTML_BEGIN_ATTR = Pattern.compile("\\bbegin\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
    private val YRC_LINE_PATTERN = Pattern.compile("^\\[(\\d+),(\\d+)](.*)$")
    private val YRC_WORD_PATTERN = Pattern.compile("\\((\\d+),(\\d+),\\d+\\)")
    private val LYRICS_OVH_HEADER_REGEX = Regex("^Paroles de la chanson[^\\n]*\\n+", RegexOption.IGNORE_CASE)
    private val CJK_CHAR_REGEX = Regex("[\\u4E00-\\u9FFF\\u3040-\\u30FF\\uAC00-\\uD7AF]")
    private val LRC_META_TAG_REGEX = Regex("^\\[(?:ti|ar|al|by|au|length|offset|re|ve):.*]$", RegexOption.IGNORE_CASE)

    /**
     * Fetch lyrics either from a specific user-chosen source or across all 13 live-verified sources equally.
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
                artist = artist,
                title = title,
                album = song.album,
                durationMs = song.duration,
                primaryArtist = primaryArtist,
                cleanTitle = cleanTitle,
                hasAltQuery = hasAltQuery,
                queryHasCjk = queryHasCjk
            )
            if (direct != null || !allowFallbackOnSpecific) {
                return direct
            }
        }

        // ── Equal-priority Auto mode: query ALL 11 synced-capable databases concurrently ──
        val syncedSourceIds = ALL_SOURCES.filter { it.isSyncedSource }.map { it.id }
        val tier1Results = runSourcesConcurrently(
            sourceIds = syncedSourceIds,
            artist = artist,
            title = title,
            album = song.album,
            durationMs = song.duration,
            primaryArtist = primaryArtist,
            cleanTitle = cleanTitle,
            hasAltQuery = hasAltQuery,
            queryHasCjk = queryHasCjk,
            deadlineMs = TIER1_DEADLINE_MS
        )

        val bestSynced = tier1Results
            .filter { it.isSynced }
            .maxByOrNull { computeFinalRankingScore(it) }
        if (bestSynced != null) {
            return bestSynced
        }

        val bestTier1Plain = tier1Results.maxByOrNull { computeFinalRankingScore(it) }
        if (bestTier1Plain != null) {
            return bestTier1Plain
        }

        // ── Tier 2: Plain-text databases queried concurrently with equal scoring ──
        val plainSourceIds = ALL_SOURCES.filter { !it.isSyncedSource }.map { it.id }
        val tier2Results = runSourcesConcurrently(
            sourceIds = plainSourceIds,
            artist = artist,
            title = title,
            album = song.album,
            durationMs = song.duration,
            primaryArtist = primaryArtist,
            cleanTitle = cleanTitle,
            hasAltQuery = hasAltQuery,
            queryHasCjk = queryHasCjk,
            deadlineMs = TIER2_DEADLINE_MS
        )

        return tier2Results.maxByOrNull { computeFinalRankingScore(it) }
    }

    /**
     * Queries all synced-capable databases concurrently and returns every synced match sorted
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
            artist = artist,
            title = title,
            album = song.album,
            durationMs = song.duration,
            primaryArtist = primaryArtist,
            cleanTitle = cleanTitle,
            hasAltQuery = hasAltQuery,
            queryHasCjk = queryHasCjk,
            deadlineMs = TIER1_DEADLINE_MS
        )
            .filter { it.isSynced }
            .sortedByDescending { computeFinalRankingScore(it) }
    }

    /**
     * Runs a live health check against a single lyrics source and returns rich diagnostic details
     * (working/not-found/geo-blocked/timeout/error, latency, sync type, line count, preview).
     */
    fun testSource(
        sourceId: String,
        artist: String,
        title: String,
        durationMs: Long = 0L
    ): LyricsServiceCheckResult {
        val info = ALL_SOURCES.firstOrNull { it.id == sourceId }
            ?: LyricsSourceInfo(sourceId, sourceId, false)

        val cleanArtist = artist.replace(WHITESPACE_REGEX, " ").trim()
        val cleanTitleInput = title.replace(FILE_EXT_REGEX, "")
            .replace(NOISE_BRACKETS_REGEX, "")
            .replace(WHITESPACE_REGEX, " ")
            .trim()
        if (cleanTitleInput.isBlank()) {
            return LyricsServiceCheckResult(
                source = info,
                status = LyricsServiceStatus.ERROR,
                latencyMs = 0L,
                detail = "Empty query"
            )
        }

        val primaryArtist = stripFeaturedArtists(cleanArtist)
        val cleanTitle = stripFeaturedArtists(cleanTitleInput).ifBlank { cleanTitleInput }
        val hasAltQuery = primaryArtist != cleanArtist || cleanTitle != cleanTitleInput
        val queryHasCjk = CJK_CHAR_REGEX.containsMatchIn("$cleanArtist $cleanTitleInput")

        val diag = HttpProbeTracker()
        probeTracker.set(diag)
        val startMs = System.currentTimeMillis()
        return try {
            val result = runSingleSource(
                sourceId = sourceId,
                artist = cleanArtist,
                title = cleanTitleInput,
                album = "",
                durationMs = durationMs,
                primaryArtist = primaryArtist,
                cleanTitle = cleanTitle,
                hasAltQuery = hasAltQuery,
                queryHasCjk = queryHasCjk
            )
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            if (result != null) {
                val hasWordSync = WORD_TAG_REGEX.containsMatchIn(result.lyrics)
                val cleanLines = result.lyrics.lines()
                    .map { it.trim() }
                    .filter { it.isNotBlank() && !LRC_META_TAG_REGEX.matches(it) }
                    .map { TIME_TAG_REGEX.replace(it, "").trim() }
                    .filter { it.isNotBlank() }
                val preview = cleanLines.firstOrNull { it.length >= 4 } ?: cleanLines.firstOrNull().orEmpty()
                LyricsServiceCheckResult(
                    source = info,
                    status = LyricsServiceStatus.WORKING,
                    latencyMs = elapsed,
                    isSynced = result.isSynced,
                    hasWordSync = hasWordSync,
                    lineCount = cleanLines.size,
                    previewLine = preview.take(90),
                    httpCode = diag.lastHttpCode ?: 200
                )
            } else {
                val code = diag.lastHttpCode
                val status = when {
                    code == 451 -> LyricsServiceStatus.GEO_BLOCKED
                    diag.sawTimeout -> LyricsServiceStatus.TIMEOUT
                    code == 401 || code == 403 || code == 429 || (code != null && code >= 500) -> LyricsServiceStatus.ERROR
                    diag.sawNetworkError && !diag.any2xx -> LyricsServiceStatus.ERROR
                    else -> LyricsServiceStatus.NOT_FOUND
                }
                val detail = when {
                    code == 451 -> "HTTP 451"
                    code != null && code !in 200..299 && code != 404 -> "HTTP $code"
                    !diag.lastError.isNullOrBlank() && status != LyricsServiceStatus.NOT_FOUND -> diag.lastError!!.take(80)
                    code != null -> "HTTP $code"
                    else -> ""
                }
                LyricsServiceCheckResult(
                    source = info,
                    status = status,
                    latencyMs = elapsed,
                    httpCode = code,
                    detail = detail
                )
            }
        } catch (e: Throwable) {
            val elapsed = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
            LyricsServiceCheckResult(
                source = info,
                status = if (e is SocketTimeoutException) LyricsServiceStatus.TIMEOUT else LyricsServiceStatus.ERROR,
                latencyMs = elapsed,
                httpCode = diag.lastHttpCode,
                detail = e.message?.take(80).orEmpty()
            )
        } finally {
            probeTracker.remove()
        }
    }

    private fun computeFinalRankingScore(res: OnlineLyricsResult): Int {
        var score = res.qualityScore
        if (res.isSynced) {
            score += 100
            if (WORD_TAG_REGEX.containsMatchIn(res.lyrics)) {
                score += 35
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
        artist: String,
        title: String,
        album: String,
        durationMs: Long,
        primaryArtist: String,
        cleanTitle: String,
        hasAltQuery: Boolean,
        queryHasCjk: Boolean,
        deadlineMs: Long
    ): List<OnlineLyricsResult> {
        val futures = sourceIds.map { id ->
            id to executor.submit(Callable {
                runSingleSource(id, artist, title, album, durationMs, primaryArtist, cleanTitle, hasAltQuery, queryHasCjk)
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
        artist: String,
        title: String,
        album: String,
        durationMs: Long,
        primaryArtist: String,
        cleanTitle: String,
        hasAltQuery: Boolean,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        return try {
            when (sourceId) {
                SOURCE_APPLE -> fetchFromLyricsPlus(artist, title, "apple", "Apple Music", queryHasCjk)
                    ?: if (hasAltQuery) fetchFromLyricsPlus(primaryArtist, cleanTitle, "apple", "Apple Music", queryHasCjk) else null
                SOURCE_BETTERLYRICS -> fetchFromBetterLyrics(artist, title, durationMs, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromBetterLyrics(primaryArtist, cleanTitle, durationMs, queryHasCjk) else null
                SOURCE_LYRICSPLUS -> fetchFromLyricsPlusAggregated(artist, title, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromLyricsPlusAggregated(primaryArtist, cleanTitle, queryHasCjk) else null
                SOURCE_DEEZER -> fetchFromDeezer(artist, title, durationMs, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromDeezer(primaryArtist, cleanTitle, durationMs, queryHasCjk) else null
                SOURCE_MEGALOBIZ -> fetchFromMegalobiz(artist, title, durationMs, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromMegalobiz(primaryArtist, cleanTitle, durationMs, queryHasCjk) else null
                SOURCE_NETEASE -> fetchFromNetEase(artist, title, durationMs, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromNetEase(primaryArtist, cleanTitle, durationMs, queryHasCjk) else null
                SOURCE_KUGOU -> fetchFromKugou(artist, title, durationMs, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromKugou(primaryArtist, cleanTitle, durationMs, queryHasCjk) else null
                SOURCE_QQ -> fetchFromQQMusic(artist, title, durationMs, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromQQMusic(primaryArtist, cleanTitle, durationMs, queryHasCjk) else null
                SOURCE_LRCCX -> fetchFromLrcCx(artist, title, durationMs, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromLrcCx(primaryArtist, cleanTitle, durationMs, queryHasCjk) else null
                SOURCE_YANDEX -> fetchFromYandexMusic(artist, title)
                    ?: if (hasAltQuery) fetchFromYandexMusic(primaryArtist, cleanTitle) else null
                SOURCE_LRCLIB -> fetchFromLrcLib(artist, title, album, durationMs)
                    ?: if (hasAltQuery) fetchFromLrcLib(primaryArtist, cleanTitle, "", durationMs) else null
                SOURCE_POPCAT -> fetchFromPopcat(artist, title, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromPopcat(primaryArtist, cleanTitle, queryHasCjk) else null
                SOURCE_LYRICS_OVH -> fetchFromLyricsOvh(artist, title)
                    ?: if (hasAltQuery) fetchFromLyricsOvh(primaryArtist, cleanTitle) else null
                else -> null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "$sourceId failed: ${e.message}")
            probeTracker.get()?.let {
                if (e is SocketTimeoutException) it.sawTimeout = true
                else it.sawNetworkError = true
                if (it.lastError.isNullOrBlank()) it.lastError = e.message
            }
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

        // Handle "Artist - Title" embedded inside title tag (common in VK/Telegram/Murglar files)
        if (rawTitle.contains(" - ")) {
            val parts = rawTitle.split(" - ", limit = 2)
            if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                if (rawArtist.isBlank()) {
                    rawArtist = parts[0].trim()
                    rawTitle = parts[1].trim()
                } else {
                    val normPart0 = normalizeCompare(parts[0])
                    val normArt = normalizeCompare(rawArtist)
                    if (normPart0.isNotBlank() && (normPart0 == normArt || normArt.contains(normPart0) || normPart0.contains(normArt))) {
                        rawTitle = parts[1].trim()
                    }
                }
            }
        }

        return rawArtist to rawTitle
    }

    private fun stripFeaturedArtists(input: String): String {
        val noFeat = input.replace(FEAT_REGEX, "").trim()
        val firstArtist = noFeat.split(ARTIST_SPLIT_REGEX).firstOrNull()?.trim().orEmpty()
        return if (firstArtist.isNotBlank()) firstArtist else noFeat
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 1 & 3. LyricsPlus (lyricsplus.binimum.org -> Apple Music / QQ / Auto)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLyricsPlusAggregated(
        artist: String,
        title: String,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        return fetchFromLyricsPlus(artist, title, "qq", "LyricsPlus", queryHasCjk)
            ?: fetchFromLyricsPlus(artist, title, null, "LyricsPlus", queryHasCjk)
    }

    private fun fetchFromLyricsPlus(
        artist: String,
        title: String,
        sourceParam: String?,
        label: String,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val params = mutableListOf("title=${encode(title)}")
        if (artist.isNotBlank()) params.add("artist=${encode(artist)}")
        if (!sourceParam.isNullOrBlank()) params.add("source=${encode(sourceParam)}")
        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json",
            "X-Client-Package" to APP_USER_AGENT
        )
        val body = httpGet("$LYRICSPLUS_BASE/v2/lyrics/get?${params.joinToString("&")}", headers) ?: return null
        if (!body.trimStart().startsWith("{")) return null
        return parseLyricsPlusV2Json(body, label, queryHasCjk)
    }

    private fun parseLyricsPlusV2Json(
        body: String,
        fallbackLabel: String,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val root = JSONObject(body)
        val type = root.optString("type", "")
        val lyricsArr = root.optJSONArray("lyrics") ?: return null
        if (lyricsArr.length() < 3) return null

        val syncedSb = StringBuilder()
        val plainSb = StringBuilder()
        var validTimedLines = 0
        var nonZeroTimeLines = 0
        var validPlainLines = 0
        var hasWordTags = false

        for (i in 0 until lyricsArr.length()) {
            val item = lyricsArr.optJSONObject(i) ?: continue
            val lineTime = item.optLong("time", -1L)
            val lineText = item.optString("text", "").trim()
            val syllabus = item.optJSONArray("syllabus")

            if (lineText.isNotBlank()) {
                if (plainSb.isNotEmpty()) plainSb.append("\n")
                plainSb.append(lineText)
                validPlainLines++
            }

            if (lineTime < 0L) continue
            if (lineTime > 0L) nonZeroTimeLines++
            val lineTag = LyricsStorageManager.formatLrcTimestamp(lineTime)

            if (syllabus != null && syllabus.length() > 0) {
                val wordSb = StringBuilder()
                var wordsAdded = 0
                for (w in 0 until syllabus.length()) {
                    val wordObj = syllabus.optJSONObject(w) ?: continue
                    val wTime = wordObj.optLong("time", lineTime)
                    val wText = wordObj.optString("text", "")
                    if (wText.isEmpty()) continue
                    wordSb.append(formatWordTimestamp(wTime)).append(wText)
                    wordsAdded++
                }
                if (wordsAdded > 0) {
                    if (syncedSb.isNotEmpty()) syncedSb.append("\n")
                    syncedSb.append(lineTag).append(" ").append(wordSb)
                    validTimedLines++
                    hasWordTags = true
                    continue
                }
            }

            if (lineText.isNotBlank()) {
                if (syncedSb.isNotEmpty()) syncedSb.append("\n")
                syncedSb.append(lineTag).append(" ").append(lineText)
                validTimedLines++
            }
        }

        if (!type.equals("None", ignoreCase = true) && validTimedLines >= 3 && nonZeroTimeLines >= validTimedLines / 2) {
            val lrc = syncedSb.toString().trim()
            if ((queryHasCjk || !isMostlyCjk(lrc)) && isValidLyricsText(lrc, expectSynced = true)) {
                val baseScore = if (hasWordTags || type.equals("Word", ignoreCase = true)) 92 else 84
                return OnlineLyricsResult(
                    lyrics = lrc,
                    source = fallbackLabel,
                    isSynced = true,
                    qualityScore = baseScore
                )
            }
        }

        // Plain fallback when LyricsPlus returns type="None" (e.g. LyricFind/Deezer plain text)
        if (validPlainLines >= 3) {
            val plain = plainSb.toString().trim()
            if ((queryHasCjk || !isMostlyCjk(plain)) && isValidLyricsText(plain, expectSynced = false)) {
                return OnlineLyricsResult(
                    lyrics = plain,
                    source = fallbackLabel,
                    isSynced = false,
                    qualityScore = 70
                )
            }
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. BetterLyrics (Apple Music TTML Word/Line Synced — requires d=duration)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromBetterLyrics(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json"
        )

        var durationSec = if (durationMs > 1000L) (durationMs / 1000L).toInt() else 0
        if (durationSec <= 0) {
            durationSec = lookupTrackDurationSecQuietly(artist, title)
        }

        val candidates = mutableListOf<String>()
        if (durationSec > 0) {
            val p = mutableListOf("s=${encode(title)}")
            if (artist.isNotBlank()) p.add("a=${encode(artist)}")
            p.add("d=$durationSec")
            candidates.add("https://lyrics-api.boidu.dev/getLyrics?${p.joinToString("&")}")
        } else {
            val p = mutableListOf("s=${encode(title)}")
            if (artist.isNotBlank()) p.add("a=${encode(artist)}")
            candidates.add("https://lyrics-api.boidu.dev/getLyrics?${p.joinToString("&")}")
        }

        for (url in candidates) {
            val body = httpGet(url, headers) ?: continue
            if (!body.trimStart().startsWith("{")) continue
            val ttml = JSONObject(body).optString("ttml", "").trim()
            if (ttml.isBlank()) continue
            parseTtmlToLrc(ttml, "BetterLyrics", queryHasCjk)?.let { return it }
        }
        return null
    }

    private fun lookupTrackDurationSecQuietly(artist: String, title: String): Int {
        val q = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (q.isBlank()) return 0
        val savedTracker = probeTracker.get()
        probeTracker.set(null)
        return try {
            val headers = mapOf("User-Agent" to DESKTOP_BROWSER_UA, "Accept" to "application/json")
            val body = httpGet("https://api.deezer.com/search?q=${encode(q)}&limit=3", headers) ?: return 0
            if (!body.trimStart().startsWith("{")) return 0
            val data = JSONObject(body).optJSONArray("data") ?: return 0
            val normTitle = normalizeCompare(title)
            val normArtist = normalizeCompare(artist)
            var bestDur = 0
            var bestScore = Int.MIN_VALUE
            for (i in 0 until minOf(data.length(), 3)) {
                val item = data.optJSONObject(i) ?: continue
                val dur = item.optInt("duration", 0)
                if (dur <= 0) continue
                val cTitle = normalizeCompare(item.optString("title", ""))
                val cArtist = normalizeCompare(item.optJSONObject("artist")?.optString("name", "").orEmpty())
                val sc = scoreMatch(normTitle, normArtist, cTitle, cArtist, -1.0, -1.0)
                if (sc > bestScore) {
                    bestScore = sc
                    bestDur = dur
                }
            }
            if (bestScore >= 10) bestDur else 0
        } catch (_: Throwable) {
            0
        } finally {
            probeTracker.set(savedTracker)
        }
    }

    private fun parseTtmlToLrc(ttml: String, sourceLabel: String, queryHasCjk: Boolean): OnlineLyricsResult? {
        val pMatcher = TTML_P_PATTERN.matcher(ttml)
        val sb = StringBuilder()
        var validLines = 0
        var hasWords = false

        while (pMatcher.find()) {
            val attrs = pMatcher.group(1).orEmpty()
            val inner = pMatcher.group(2).orEmpty()
            val beginStr = extractAttr(TTML_BEGIN_ATTR, attrs) ?: continue
            val lineMs = parseTtmlTimeMs(beginStr) ?: continue
            val lineTag = LyricsStorageManager.formatLrcTimestamp(lineMs)

            val spanMatcher = TTML_SPAN_PATTERN.matcher(inner)
            val wordSb = StringBuilder()
            var spanCount = 0
            while (spanMatcher.find()) {
                val sAttrs = spanMatcher.group(1).orEmpty()
                val sInner = spanMatcher.group(2).orEmpty()
                val sBegin = extractAttr(TTML_BEGIN_ATTR, sAttrs)?.let { parseTtmlTimeMs(it) } ?: continue
                val wordText = decodeHtmlEntitiesPreservingNewlines(sInner.replace(HTML_TAG_REGEX, ""))
                if (wordText.isBlank()) continue
                if (spanCount > 0) wordSb.append(' ')
                wordSb.append(formatWordTimestamp(sBegin)).append(wordText.trim())
                spanCount++
            }

            if (spanCount > 0) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(lineTag).append(" ").append(wordSb)
                validLines++
                hasWords = true
            } else {
                val plainLine = decodeHtmlEntitiesPreservingNewlines(inner.replace(HTML_TAG_REGEX, "")).trim()
                if (plainLine.isNotBlank()) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(lineTag).append(" ").append(plainLine)
                    validLines++
                }
            }
        }

        if (validLines < 3) return null
        val lrc = sb.toString().trim()
        if (!queryHasCjk && isMostlyCjk(lrc)) return null
        if (!isValidLyricsText(lrc, expectSynced = true)) return null
        return OnlineLyricsResult(
            lyrics = lrc,
            source = sourceLabel,
            isSynced = true,
            qualityScore = if (hasWords) 94 else 84
        )
    }

    private fun extractAttr(pattern: Pattern, attrs: String): String? {
        val m = pattern.matcher(attrs)
        return if (m.find()) m.group(1) else null
    }

    private fun parseTtmlTimeMs(raw: String): Long? {
        val s = raw.trim().removeSuffix("s")
        val parts = s.split(":")
        return try {
            when (parts.size) {
                1 -> (parts[0].toDouble() * 1000.0).toLong()
                2 -> ((parts[0].toLong() * 60.0 + parts[1].toDouble()) * 1000.0).toLong()
                3 -> ((parts[0].toLong() * 3600.0 + parts[1].toLong() * 60.0 + parts[2].toDouble()) * 1000.0).toLong()
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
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
    // 4. Deezer (Official Anonymous JWT + Search + Pipe GraphQL Word/Line/Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun getDeezerAnonymousJwt(): String? {
        val now = System.currentTimeMillis()
        val existing = cachedDeezerJwt
        if (!existing.isNullOrBlank() && now < cachedDeezerJwtExpiryMs) {
            return existing
        }
        synchronized(deezerJwtLock) {
            val again = cachedDeezerJwt
            if (!again.isNullOrBlank() && System.currentTimeMillis() < cachedDeezerJwtExpiryMs) {
                return again
            }
            val headers = mapOf("User-Agent" to DESKTOP_BROWSER_UA, "Accept" to "application/json")
            val body = httpGet("https://auth.deezer.com/login/anonymous?jo=p&rto=c&i=c", headers) ?: return null
            if (!body.trimStart().startsWith("{")) return null
            val jwt = JSONObject(body).optString("jwt", "").trim()
            if (jwt.isBlank()) return null
            cachedDeezerJwt = jwt
            cachedDeezerJwtExpiryMs = System.currentTimeMillis() + 240_000L
            return jwt
        }
    }

    private fun fetchFromDeezer(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val searchHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json"
        )
        val searchBody = httpGet("https://api.deezer.com/search?q=${encode(query)}&limit=6", searchHeaders) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null
        val data = JSONObject(searchBody).optJSONArray("data") ?: return null
        if (data.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        val candidates = mutableListOf<Pair<String, Int>>()
        for (i in 0 until minOf(data.length(), 6)) {
            val item = data.optJSONObject(i) ?: continue
            val id = item.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
            val candTitle = normalizeCompare(item.optString("title", ""))
            val candArtist = normalizeCompare(item.optJSONObject("artist")?.optString("name", "").orEmpty())
            val candSec = item.optInt("duration", -1).let { if (it > 0) it.toDouble() else -1.0 }
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)
            if (score >= 15) {
                candidates.add(id to score)
            }
        }
        if (candidates.isEmpty()) return null

        val jwt = getDeezerAnonymousJwt() ?: return null
        val gqlHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Authorization" to "Bearer $jwt",
            "Content-Type" to "application/json",
            "Accept" to "application/json"
        )
        val gqlQuery = "query GetLyrics(\$trackId: String!) { track(trackId: \$trackId) { id lyrics { id text synchronizedLines { lrcTimestamp line milliseconds duration } synchronizedWordByWordLines { start end words { start end word } } } } }"

        for ((trackId, score) in candidates.sortedByDescending { it.second }.take(2)) {
            val payload = JSONObject().apply {
                put("query", gqlQuery)
                put("variables", JSONObject().apply { put("trackId", trackId) })
            }.toString()
            val respBody = httpPost("https://pipe.deezer.com/api", gqlHeaders, payload) ?: continue
            if (!respBody.trimStart().startsWith("{")) continue

            val lyricsObj = JSONObject(respBody)
                .optJSONObject("data")
                ?.optJSONObject("track")
                ?.optJSONObject("lyrics")
                ?: continue

            // 1. Prefer word-by-word synced lines
            val wordLines = lyricsObj.optJSONArray("synchronizedWordByWordLines")
            if (wordLines != null && wordLines.length() >= 3) {
                val sb = StringBuilder()
                var valid = 0
                for (i in 0 until wordLines.length()) {
                    val lineObj = wordLines.optJSONObject(i) ?: continue
                    val lineStart = lineObj.optLong("start", -1L)
                    val words = lineObj.optJSONArray("words") ?: continue
                    if (lineStart < 0L || words.length() == 0) continue
                    val wordSb = StringBuilder()
                    var wCount = 0
                    for (w in 0 until words.length()) {
                        val wObj = words.optJSONObject(w) ?: continue
                        val wStart = wObj.optLong("start", lineStart)
                        val wText = wObj.optString("word", "").trim()
                        if (wText.isEmpty()) continue
                        if (wCount > 0) wordSb.append(' ')
                        wordSb.append(formatWordTimestamp(wStart)).append(wText)
                        wCount++
                    }
                    if (wCount > 0) {
                        if (sb.isNotEmpty()) sb.append("\n")
                        sb.append(LyricsStorageManager.formatLrcTimestamp(lineStart)).append(" ").append(wordSb)
                        valid++
                    }
                }
                if (valid >= 3) {
                    val lrc = sb.toString().trim()
                    if ((queryHasCjk || !isMostlyCjk(lrc)) && isValidLyricsText(lrc, expectSynced = true)) {
                        return OnlineLyricsResult(lyrics = lrc, source = "Deezer", isSynced = true, qualityScore = maxOf(score, 90))
                    }
                }
            }

            // 2. Line-synced fallback
            val syncLines = lyricsObj.optJSONArray("synchronizedLines")
            if (syncLines != null && syncLines.length() >= 3) {
                val sb = StringBuilder()
                var valid = 0
                for (i in 0 until syncLines.length()) {
                    val lineObj = syncLines.optJSONObject(i) ?: continue
                    val text = lineObj.optString("line", "").trim()
                    if (text.isBlank()) continue
                    val ts = lineObj.optString("lrcTimestamp", "").trim().ifBlank {
                        val ms = lineObj.optLong("milliseconds", -1L)
                        if (ms >= 0L) LyricsStorageManager.formatLrcTimestamp(ms) else ""
                    }
                    if (ts.isBlank()) continue
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(ts).append(" ").append(text)
                    valid++
                }
                if (valid >= 3) {
                    val lrc = sb.toString().trim()
                    if ((queryHasCjk || !isMostlyCjk(lrc)) && isValidLyricsText(lrc, expectSynced = true)) {
                        return OnlineLyricsResult(lyrics = lrc, source = "Deezer", isSynced = true, qualityScore = maxOf(score, 84))
                    }
                }
            }

            // 3. Plain text fallback
            val plain = lyricsObj.optString("text", "")
                .replace("\r\n", "\n")
                .replace(MULTI_BLANK_LINES_REGEX, "\n\n")
                .trim()
            if (plain.isNotBlank() && (queryHasCjk || !isMostlyCjk(plain)) && isValidLyricsText(plain, expectSynced = false)) {
                return OnlineLyricsResult(lyrics = plain, source = "Deezer", isSynced = false, qualityScore = score)
            }
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 5. Megalobiz (Official Public Synced LRC API v1)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromMegalobiz(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/json"
        )
        val params = mutableListOf("title=${encode(title)}", "limit=6")
        if (artist.isNotBlank()) params.add("artist=${encode(artist)}")
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0
        if (targetSec > 0.0) params.add("duration=${targetSec.toInt()}")

        var searchBody = httpGet("https://api.megalobiz.com/api/public/v1/search?${params.joinToString("&")}", headers)
        var results = searchBody?.takeIf { it.trimStart().startsWith("{") }?.let { JSONObject(it).optJSONArray("results") }

        if (results == null || results.length() == 0) {
            val q = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
            searchBody = httpGet("https://api.megalobiz.com/api/public/v1/search?q=${encode(q)}&limit=6", headers)
            results = searchBody?.takeIf { it.trimStart().startsWith("{") }?.let { JSONObject(it).optJSONArray("results") }
        }
        if (results == null || results.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)

        val ranked = mutableListOf<Pair<Long, Int>>()
        for (i in 0 until minOf(results.length(), 6)) {
            val item = results.optJSONObject(i) ?: continue
            val id = item.optLong("id", -1L)
            if (id <= 0L) continue
            val rawCandTitle = item.optString("title", "")
            val rawCandArtist = item.optString("artist", "")
            val candTitle = normalizeCompare(rawCandTitle)
            val candArtist = normalizeCompare(rawCandArtist)
            val candSec = item.optDouble("duration", -1.0)
            // Megalobiz sometimes stores "Artist - Title" in title with empty artist
            val matchScore = if (candArtist.isBlank() && rawCandTitle.contains(" - ")) {
                val parts = rawCandTitle.split(" - ", limit = 2)
                scoreMatch(normTitle, normArtist, normalizeCompare(parts[1]), normalizeCompare(parts[0]), targetSec, candSec)
            } else {
                scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)
            }
            val apiBonus = (item.optDouble("score", 0.0) * 15.0).toInt()
            val total = matchScore + apiBonus
            if (total >= 15) {
                ranked.add(id to total)
            }
        }

        val lrcHeaders = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "text/plain, */*"
        )
        for ((id, score) in ranked.sortedByDescending { it.second }.take(2)) {
            val lrc = httpGet("https://api.megalobiz.com/api/public/v1/lrc/$id?format=lrc", lrcHeaders)
                ?.replace("\r\n", "\n")
                ?.trim()
                ?: continue
            if (lrc.startsWith("{") || lrc.startsWith("<")) continue
            if (!queryHasCjk && isMostlyCjk(lrc)) continue
            val isSynced = TIME_TAG_REGEX.containsMatchIn(lrc)
            if (isValidLyricsText(lrc, expectSynced = isSynced)) {
                return OnlineLyricsResult(lyrics = lrc, source = "Megalobiz", isSynced = isSynced, qualityScore = score)
            }
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 6. NetEase Cloud Music 163 (search/get + cloudsearch/pc + YRC word-sync/LRC)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromNetEase(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val searchHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json",
            "Referer" to "https://music.163.com/",
            "Origin" to "https://music.163.com",
            "Cookie" to "appver=1.5.0.75771; os=pc",
            "Content-Type" to "application/x-www-form-urlencoded"
        )
        val formBody = "s=${encode(query)}&type=1&offset=0&limit=6"

        var songs: JSONArray? = null
        for (endpoint in listOf("https://music.163.com/api/search/get", "https://music.163.com/api/cloudsearch/pc")) {
            val searchBody = httpPost(endpoint, searchHeaders, formBody) ?: continue
            if (!searchBody.trimStart().startsWith("{")) continue
            val arr = JSONObject(searchBody).optJSONObject("result")?.optJSONArray("songs")
            if (arr != null && arr.length() > 0) {
                songs = arr
                break
            }
        }
        if (songs == null || songs.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        val candidates = mutableListOf<Pair<Long, Int>>()
        for (i in 0 until minOf(songs.length(), 6)) {
            val item = songs.optJSONObject(i) ?: continue
            val id = item.optLong("id", -1L)
            if (id <= 0L) continue
            val candTitle = normalizeCompare(item.optString("name", ""))
            val artistsArr = item.optJSONArray("artists") ?: item.optJSONArray("ar")
            val candArtist = buildString {
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        if (j > 0) append(' ')
                        append(artistsArr.optJSONObject(j)?.optString("name", "").orEmpty())
                    }
                }
            }.let { normalizeCompare(it) }
            val rawDur = item.optLong("duration", item.optLong("dt", -1L))
            val candSec = if (rawDur > 1000L) rawDur / 1000.0 else -1.0
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)
            if (score >= 15) {
                candidates.add(id to score)
            }
        }

        val lyricHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json",
            "Referer" to "https://music.163.com/"
        )
        for ((songId, score) in candidates.sortedByDescending { it.second }.take(2)) {
            val lyricUrl = "https://music.163.com/api/song/lyric/v1?id=$songId&cp=false&tv=0&lv=0&rv=0&kv=0&yv=0&ytv=0&yrv=0"
            val lyricBody = httpGet(lyricUrl, lyricHeaders)
                ?: httpGet("https://music.163.com/api/song/lyric?id=$songId&lv=1&kv=1&tv=-1", lyricHeaders)
                ?: continue
            if (!lyricBody.trimStart().startsWith("{")) continue

            val lyricJson = JSONObject(lyricBody)
            if (lyricJson.optBoolean("nolyric", false) || lyricJson.optBoolean("uncollected", false)) continue

            // Try YRC word-level synced lyrics first
            val yrcRaw = lyricJson.optJSONObject("yrc")?.optString("lyric", "")?.trim().orEmpty()
            if (yrcRaw.isNotBlank()) {
                val parsedYrc = parseNetEaseYrc(yrcRaw)
                if (parsedYrc != null && (queryHasCjk || !isMostlyCjk(parsedYrc)) && isValidLyricsText(parsedYrc, expectSynced = true)) {
                    return OnlineLyricsResult(lyrics = parsedYrc, source = "NetEase", isSynced = true, qualityScore = maxOf(score, 88))
                }
            }

            // Standard LRC fallback
            val lrcText = lyricJson.optJSONObject("lrc")?.optString("lyric", "")?.trim().orEmpty()
            if (lrcText.isBlank()) continue
            if (!queryHasCjk && isMostlyCjk(lrcText)) continue

            val isSynced = TIME_TAG_REGEX.containsMatchIn(lrcText)
            if (isValidLyricsText(lrcText, expectSynced = isSynced)) {
                return OnlineLyricsResult(lyrics = lrcText, source = "NetEase", isSynced = isSynced, qualityScore = score)
            }
        }
        return null
    }

    private fun parseNetEaseYrc(yrcRaw: String): String? {
        val sb = StringBuilder()
        var validLines = 0
        for (rawLine in yrcRaw.lines()) {
            val line = rawLine.trim()
            if (line.isBlank() || line.startsWith("{")) continue
            val lm = YRC_LINE_PATTERN.matcher(line)
            if (!lm.matches()) continue
            val lineStartMs = lm.group(1)?.toLongOrNull() ?: continue
            val body = lm.group(3).orEmpty()
            if (body.isBlank()) continue

            val wm = YRC_WORD_PATTERN.matcher(body)
            val tokenStarts = mutableListOf<Triple<Long, Int, Int>>() // wordStartMs, matchStart, matchEnd
            while (wm.find()) {
                val wStart = wm.group(1)?.toLongOrNull() ?: continue
                tokenStarts.add(Triple(wStart, wm.start(), wm.end()))
            }
            if (tokenStarts.isEmpty()) continue

            val wordSb = StringBuilder()
            var wordsAdded = 0
            for (idx in tokenStarts.indices) {
                val (wStart, _, textStart) = tokenStarts[idx]
                val textEnd = if (idx + 1 < tokenStarts.size) tokenStarts[idx + 1].second else body.length
                val chunk = body.substring(textStart, textEnd)
                if (chunk.isEmpty()) continue
                wordSb.append(formatWordTimestamp(wStart)).append(chunk)
                wordsAdded++
            }
            if (wordsAdded > 0) {
                if (sb.isNotEmpty()) sb.append("\n")
                sb.append(LyricsStorageManager.formatLrcTimestamp(lineStartMs)).append(" ").append(wordSb.toString().trimEnd())
                validLines++
            }
        }
        return if (validLines >= 3) sb.toString().trim() else null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 7. Kugou Music (Synced LRC, Base64 decoded)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromKugou(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val keywords = buildList {
            if (artist.isNotBlank()) add("$artist - $title")
            val spaceJoined = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
            if (spaceJoined.isNotBlank() && spaceJoined !in this) add(spaceJoined)
        }
        if (keywords.isEmpty()) return null

        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json"
        )

        var candidates: JSONArray? = null
        for (kw in keywords) {
            val searchUrl = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=${encode(kw)}"
            val searchBody = httpGet(searchUrl, headers) ?: continue
            if (!searchBody.trimStart().startsWith("{")) continue
            val arr = JSONObject(searchBody).optJSONArray("candidates")
            if (arr != null && arr.length() > 0) {
                candidates = arr
                break
            }
        }
        if (candidates == null || candidates.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        val ranked = mutableListOf<Triple<String, String, Int>>()
        for (i in 0 until minOf(candidates.length(), 6)) {
            val c = candidates.optJSONObject(i) ?: continue
            val id = c.optString("id", "").takeIf { it.isNotBlank() } ?: continue
            val accessKey = c.optString("accesskey", "").takeIf { it.isNotBlank() } ?: continue
            val candTitle = normalizeCompare(c.optString("song", ""))
            val candArtist = normalizeCompare(c.optString("singer", ""))
            val candSec = c.optLong("duration", -1L).let { if (it > 1000L) it / 1000.0 else -1.0 }
            val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec) +
                (c.optInt("score", 0) / 12)
            if (score >= 15) {
                ranked.add(Triple(id, accessKey, score))
            }
        }

        for ((id, accessKey, score) in ranked.sortedByDescending { it.third }.take(2)) {
            val dlUrl = "https://krcs.kugou.com/download?ver=1&man=yes&client=pc&fmt=lrc&id=${encode(id)}&accesskey=${encode(accessKey)}"
            val dlBody = httpGet(dlUrl, headers) ?: continue
            if (!dlBody.trimStart().startsWith("{")) continue

            val encodedContent = JSONObject(dlBody).optString("content", "").trim()
            if (encodedContent.isBlank()) continue

            val decoded = try {
                String(Base64.decode(encodedContent, Base64.DEFAULT), Charsets.UTF_8)
                    .replace("\uFEFF", "")
                    .replace("\r\n", "\n")
                    .trim()
            } catch (_: Throwable) {
                continue
            }

            if (!queryHasCjk && isMostlyCjk(decoded)) continue
            val isSynced = TIME_TAG_REGEX.containsMatchIn(decoded)
            if (isValidLyricsText(decoded, expectSynced = isSynced)) {
                return OnlineLyricsResult(lyrics = decoded, source = "Kugou", isSynced = isSynced, qualityScore = score)
            }
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 8. QQ Music (smartbox_new.fcg search + fcg_query_lyric_new.fcg synced LRC)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromQQMusic(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val queries = buildList {
            val joined = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
            if (joined.isNotBlank()) add(joined)
            if (title.isNotBlank() && title !in this) add(title)
        }
        if (queries.isEmpty()) return null

        val getHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json",
            "Referer" to "https://y.qq.com/"
        )

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val candidates = mutableListOf<Pair<String, Int>>()

        for (q in queries) {
            val searchUrl = "https://c.y.qq.com/splcloud/fcgi-bin/smartbox_new.fcg?key=${encode(q)}&format=json"
            val searchBody = httpGet(searchUrl, getHeaders) ?: continue
            if (!searchBody.trimStart().startsWith("{")) continue

            val items = JSONObject(searchBody)
                .optJSONObject("data")
                ?.optJSONObject("song")
                ?.optJSONArray("itemlist")
                ?: continue
            if (items.length() == 0) continue

            for (i in 0 until minOf(items.length(), 6)) {
                val item = items.optJSONObject(i) ?: continue
                val songMid = item.optString("mid", "").takeIf { it.isNotBlank() } ?: continue
                val candTitle = normalizeCompare(item.optString("name", ""))
                val candArtist = normalizeCompare(item.optString("singer", ""))
                val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, -1.0, -1.0)
                if (score >= 15) {
                    candidates.add(songMid to score)
                }
            }
            if (candidates.isNotEmpty()) break
        }

        if (candidates.isEmpty()) return null

        for ((songMid, score) in candidates.sortedByDescending { it.second }.distinctBy { it.first }.take(2)) {
            val lyricUrl = "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=${encode(songMid)}&format=json&nobase64=1"
            val lyricBody = httpGet(lyricUrl, getHeaders) ?: continue
            if (!lyricBody.trimStart().startsWith("{")) continue

            val rawLyric = JSONObject(lyricBody).optString("lyric", "").trim()
            if (rawLyric.isBlank()) continue

            val decoded = decodeHtmlEntitiesPreservingNewlines(rawLyric).trim()
            if (!queryHasCjk && isMostlyCjk(decoded)) continue

            val isSynced = TIME_TAG_REGEX.containsMatchIn(decoded)
            if (isValidLyricsText(decoded, expectSynced = isSynced)) {
                return OnlineLyricsResult(lyrics = decoded, source = "QQ Music", isSynced = isSynced, qualityScore = score)
            }
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 9. Lrc.cx (jsonapi with TTML word-sync + LRC, fast fail on 404)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLrcCx(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val params = mutableListOf("title=${encode(title)}")
        if (artist.isNotBlank()) params.add("artist=${encode(artist)}")
        val queryString = params.joinToString("&")

        val jsonHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json"
        )
        val (jsonCode, jsonBody) = httpGetWithCode("https://api.lrc.cx/jsonapi?$queryString", jsonHeaders)
        if (!jsonBody.isNullOrBlank() && jsonBody.trimStart().startsWith("[")) {
            val arr = JSONArray(jsonBody)
            if (arr.length() > 0) {
                val normTitle = normalizeCompare(title)
                val normArtist = normalizeCompare(artist)
                val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

                val ranked = mutableListOf<Pair<JSONObject, Int>>()
                for (i in 0 until minOf(arr.length(), 8)) {
                    val item = arr.optJSONObject(i) ?: continue
                    val candTitle = normalizeCompare(item.optString("title", ""))
                    val candArtist = normalizeCompare(item.optString("artist", ""))
                    val candSec = item.optDouble("duration", -1.0)
                    val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, targetSec, candSec)
                    if (score >= 15) {
                        ranked.add(item to score)
                    }
                }

                for ((item, score) in ranked.sortedByDescending { it.second }.take(2)) {
                    val ttml = item.optString("lrc_ttml", "").trim()
                    if (ttml.isNotBlank()) {
                        parseTtmlToLrc(ttml, "Lrc.cx", queryHasCjk)?.let {
                            return it.copy(qualityScore = maxOf(it.qualityScore, score))
                        }
                    }
                    val lrc = item.optString("lrc", "").replace("\r\n", "\n").trim()
                    if (lrc.isNotBlank() && (queryHasCjk || !isMostlyCjk(lrc))) {
                        val isSynced = TIME_TAG_REGEX.containsMatchIn(lrc)
                        if (isValidLyricsText(lrc, expectSynced = isSynced)) {
                            return OnlineLyricsResult(lyrics = lrc, source = "Lrc.cx", isSynced = isSynced, qualityScore = score)
                        }
                    }
                }
            }
            return null
        }

        // If jsonapi cleanly returned 404, don't hang waiting on /lyrics
        if (jsonCode == 404) return null

        val plainHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "text/plain, */*"
        )
        val raw = httpGet("https://api.lrc.cx/lyrics?$queryString", plainHeaders)?.trim() ?: return null
        if (raw.startsWith("{") || raw.startsWith("<")) return null
        if (!queryHasCjk && isMostlyCjk(raw)) return null
        val isSynced = TIME_TAG_REGEX.containsMatchIn(raw)
        if (!isValidLyricsText(raw, expectSynced = isSynced)) return null
        return OnlineLyricsResult(lyrics = raw, source = "Lrc.cx", isSynced = isSynced, qualityScore = 76)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 10. Yandex Music (Mobile JSON API api.music.yandex.net — RU/CIS tracks)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromYandexMusic(artist: String, title: String): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val apiHeaders = mapOf(
            "User-Agent" to "Yandex-Music-API",
            "Accept" to "application/json",
            "Accept-Language" to "ru"
        )
        val searchUrl = "https://api.music.yandex.net/search?text=${encode(query)}&type=track&page=0"
        val searchBody = httpGet(searchUrl, apiHeaders)
        if (!searchBody.isNullOrBlank() && searchBody.trimStart().startsWith("{")) {
            val tracks = JSONObject(searchBody)
                .optJSONObject("result")
                ?.optJSONObject("tracks")
                ?.optJSONArray("results")
            if (tracks != null && tracks.length() > 0) {
                val normTitle = normalizeCompare(title)
                val normArtist = normalizeCompare(artist)
                var chosenId: String? = null
                var bestScore = Int.MIN_VALUE

                for (i in 0 until minOf(tracks.length(), 8)) {
                    val item = tracks.optJSONObject(i) ?: continue
                    val id = item.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
                    val candTitle = normalizeCompare(item.optString("title", ""))
                    val artistsArr = item.optJSONArray("artists")
                    val candArtist = buildString {
                        if (artistsArr != null) {
                            for (j in 0 until artistsArr.length()) {
                                if (j > 0) append(' ')
                                append(artistsArr.optJSONObject(j)?.optString("name", "").orEmpty())
                            }
                        }
                    }.let { normalizeCompare(it) }
                    val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, -1.0, -1.0)
                    if (score > bestScore) {
                        bestScore = score
                        chosenId = id
                    }
                }

                if (chosenId != null && bestScore >= 10) {
                    val supBody = httpGet("https://api.music.yandex.net/tracks/$chosenId/supplement", apiHeaders)
                    if (!supBody.isNullOrBlank() && supBody.trimStart().startsWith("{")) {
                        val lyricsObj = JSONObject(supBody)
                            .optJSONObject("result")
                            ?.optJSONObject("lyrics")
                        val fullLyrics = lyricsObj?.optString("fullLyrics", "")?.trim().orEmpty()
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
                }
            }
        }
        return null
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 11. LRCLIB (Synced LRC + Plain, equal scoring)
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
            if (!response.isNullOrBlank() && response.trimStart().startsWith("{")) {
                parseLrcLibObject(JSONObject(response), matchScore = 82)?.let { return it }
            }
        }

        val searchUrls = buildList {
            if (artist.isNotBlank() && title.isNotBlank()) {
                add("https://lrclib.net/api/search?track_name=${encode(title)}&artist_name=${encode(artist)}")
            }
            val q = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
            if (q.isNotBlank()) {
                add("https://lrclib.net/api/search?q=${encode(q)}")
            }
        }

        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0
        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)

        for (searchUrl in searchUrls) {
            val searchResp = httpGet(searchUrl, headers) ?: continue
            if (!searchResp.trimStart().startsWith("[")) continue
            val arr = JSONArray(searchResp)
            if (arr.length() == 0) continue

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

            if (bestResult != null && bestScore >= 15) return bestResult
        }

        return null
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
    // 12. Popcat Lyrics (Fast EN + RU Plain JSON API)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromPopcat(artist: String, title: String, queryHasCjk: Boolean): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json"
        )
        val body = httpGet("https://api.popcat.xyz/lyrics?song=${encode(query)}", headers) ?: return null
        if (!body.trimStart().startsWith("{")) return null

        val root = JSONObject(body)
        val raw = root.optString("lyrics", "").trim()
        if (raw.isBlank() || raw == "null") return null

        val candTitle = normalizeCompare(root.optString("title", ""))
        val candArtist = normalizeCompare(root.optString("artist", ""))
        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val score = scoreMatch(normTitle, normArtist, candTitle, candArtist, -1.0, -1.0)
        if (score < 10) return null

        val cleaned = raw
            .replace("\r\n", "\n")
            .replace(MULTI_BLANK_LINES_REGEX, "\n\n")
            .trim()
        if (!queryHasCjk && isMostlyCjk(cleaned)) return null
        if (!isValidLyricsText(cleaned, expectSynced = false)) return null
        return OnlineLyricsResult(lyrics = cleaned, source = "Popcat", isSynced = false, qualityScore = score)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 13. Lyrics.ovh (Plain JSON API + /suggest canonical spelling fallback)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLyricsOvh(artist: String, title: String): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val headers = mapOf(
            "User-Agent" to APP_USER_AGENT,
            "Accept" to "application/json"
        )

        if (artist.isNotBlank()) {
            fetchLyricsOvhDirect(artist, title, headers)?.let { return it }
        }

        // Canonical artist/title lookup via /suggest/ when direct spelling misses
        val q = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        val suggestBody = httpGet("https://api.lyrics.ovh/suggest/${encodePathSegment(q)}", headers) ?: return null
        if (!suggestBody.trimStart().startsWith("{")) return null
        val data = JSONObject(suggestBody).optJSONArray("data") ?: return null
        if (data.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        var bestPair: Pair<String, String>? = null
        var bestScore = Int.MIN_VALUE

        for (i in 0 until minOf(data.length(), 5)) {
            val item = data.optJSONObject(i) ?: continue
            val cTitleRaw = item.optString("title", "").trim()
            val cArtistRaw = item.optJSONObject("artist")?.optString("name", "")?.trim().orEmpty()
            if (cTitleRaw.isBlank() || cArtistRaw.isBlank()) continue
            val score = scoreMatch(normTitle, normArtist, normalizeCompare(cTitleRaw), normalizeCompare(cArtistRaw), -1.0, -1.0)
            if (score > bestScore) {
                bestScore = score
                bestPair = cArtistRaw to cTitleRaw
            }
        }

        val (canonArtist, canonTitle) = bestPair ?: return null
        if (bestScore < 15) return null
        if (canonArtist.equals(artist, ignoreCase = true) && canonTitle.equals(title, ignoreCase = true)) {
            return null
        }
        return fetchLyricsOvhDirect(canonArtist, canonTitle, headers)
    }

    private fun fetchLyricsOvhDirect(
        artist: String,
        title: String,
        headers: Map<String, String>
    ): OnlineLyricsResult? {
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
        return OnlineLyricsResult(lyrics = cleaned, source = "Lyrics.ovh", isSynced = false, qualityScore = 66)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Shared scoring, validation & HTTP helpers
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
                candTitle.contains(normTitle) || normTitle.contains(candTitle) -> score += 28
                else -> score -= 18
            }
        }
        if (normArtist.isNotBlank()) {
            when {
                candArtist == normArtist -> score += 35
                candArtist.contains(normArtist) || normArtist.contains(candArtist) -> score += 22
                else -> score -= 12
            }
        }
        if (targetSec > 0.0 && candSec > 0.0) {
            val diff = abs(candSec - targetSec)
            when {
                diff <= 3.0 -> score += 20
                diff <= 14.0 -> score += 10
                diff > 40.0 -> score -= 20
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
            .replace('ё', 'е')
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
        return httpGetWithCode(urlStr, headers).second
    }

    private fun httpGetWithCode(urlStr: String, headers: Map<String, String>): Pair<Int?, String?> {
        var conn: HttpURLConnection? = null
        val tracker = probeTracker.get()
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
            tracker?.lastHttpCode = code
            if (code in 200..299) {
                tracker?.any2xx = true
                code to BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } else {
                Log.d(TAG, "HTTP $code for $urlStr")
                code to null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "GET error for $urlStr: ${e.message}")
            if (tracker != null) {
                if (e is SocketTimeoutException) tracker.sawTimeout = true
                else tracker.sawNetworkError = true
                tracker.lastError = e.message ?: e.javaClass.simpleName
            }
            null to null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {}
        }
    }

    private fun httpPost(urlStr: String, headers: Map<String, String>, body: String): String? {
        var conn: HttpURLConnection? = null
        val tracker = probeTracker.get()
        return try {
            val url = URL(urlStr)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                doOutput = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            conn.outputStream.use { os ->
                os.write(body.toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            tracker?.lastHttpCode = code
            if (code in 200..299) {
                tracker?.any2xx = true
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } else {
                Log.d(TAG, "HTTP POST $code for $urlStr")
                null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "POST error for $urlStr: ${e.message}")
            if (tracker != null) {
                if (e is SocketTimeoutException) tracker.sawTimeout = true
                else tracker.sawNetworkError = true
                tracker.lastError = e.message ?: e.javaClass.simpleName
            }
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {}
        }
    }
}

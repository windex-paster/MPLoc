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
 * Fetches lyrics across 13 live-verified online databases with equal priority (no LRCLIB bias):
 *
 * Synced-capable databases (9, queried concurrently and scored equally by match & sync quality):
 *  - Apple Music (word/line synced via lyricsplus.binimum.org?source=apple)
 *  - BetterLyrics (Apple Music TTML word/line synced via lyrics-api.boidu.dev)
 *  - LyricsPlus (word/line synced via lyricsplus.binimum.org?source=qq)
 *  - NetEase Cloud Music (POST /api/search/get + /api/song/lyric)
 *  - Kugou Music (krcs.kugou.com search + Base64 LRC download)
 *  - QQ Music (POST u.y.qq.com/cgi-bin/musicu.fcg + fcg_query_lyric_new.fcg)
 *  - Lrc.cx (api.lrc.cx/lyrics synced LRC)
 *  - LRCLIB (lrclib.net synced LRC + plain)
 *  - Yandex Music (mobile API api.music.yandex.net + web fallback)
 *
 * Plain-text fallback databases (4, queried concurrently if no synced DB matches, or on demand):
 *  - Genius, Lyrics.ovh, AZLyrics, ChartLyrics
 */
object OnlineLyricsFetcher {

    const val SOURCE_AUTO = "AUTO"
    const val SOURCE_APPLE = "APPLE_MUSIC"
    const val SOURCE_BETTERLYRICS = "BETTERLYRICS"
    const val SOURCE_LYRICSPLUS = "LYRICSPLUS"
    const val SOURCE_NETEASE = "NETEASE"
    const val SOURCE_KUGOU = "KUGOU"
    const val SOURCE_QQ = "QQ_MUSIC"
    const val SOURCE_LRCCX = "LRC_CX"
    const val SOURCE_LRCLIB = "LRCLIB"
    const val SOURCE_YANDEX = "YANDEX"
    const val SOURCE_GENIUS = "GENIUS"
    const val SOURCE_LYRICS_OVH = "LYRICS_OVH"
    const val SOURCE_AZLYRICS = "AZLYRICS"
    const val SOURCE_CHARTLYRICS = "CHARTLYRICS"

    val ALL_SOURCES: List<LyricsSourceInfo> = listOf(
        LyricsSourceInfo(SOURCE_APPLE, "Apple Music", true),
        LyricsSourceInfo(SOURCE_BETTERLYRICS, "BetterLyrics", true),
        LyricsSourceInfo(SOURCE_LYRICSPLUS, "LyricsPlus", true),
        LyricsSourceInfo(SOURCE_NETEASE, "NetEase", true),
        LyricsSourceInfo(SOURCE_KUGOU, "Kugou", true),
        LyricsSourceInfo(SOURCE_QQ, "QQ Music", true),
        LyricsSourceInfo(SOURCE_LRCCX, "Lrc.cx", true),
        LyricsSourceInfo(SOURCE_YANDEX, "Yandex Music", true),
        LyricsSourceInfo(SOURCE_LRCLIB, "LRCLIB", true),
        LyricsSourceInfo(SOURCE_GENIUS, "Genius", false),
        LyricsSourceInfo(SOURCE_LYRICS_OVH, "Lyrics.ovh", false),
        LyricsSourceInfo(SOURCE_AZLYRICS, "AZLyrics", false),
        LyricsSourceInfo(SOURCE_CHARTLYRICS, "ChartLyrics", false)
    )

    fun displayNameForSourceId(sourceId: String): String {
        return ALL_SOURCES.firstOrNull { it.id == sourceId }?.displayName ?: sourceId
    }

    private const val TAG = "OnlineLyricsFetcher"
    private const val CONNECT_TIMEOUT_MS = 4500
    private const val READ_TIMEOUT_MS = 5500
    private const val TIER1_DEADLINE_MS = 7500L
    private const val TIER2_DEADLINE_MS = 6000L
    private const val APP_USER_AGENT = "MPLoc/1.5.7 (https://github.com/windex-paster/MPLoc)"
    private const val DESKTOP_BROWSER_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private const val LYRICSPLUS_BASE = "https://lyricsplus.binimum.org"

    private val executor = Executors.newFixedThreadPool(10, ThreadFactory { r ->
        Thread(r, "mploc-lyrics-io").apply { isDaemon = true }
    })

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
    private val TTML_P_PATTERN = Pattern.compile("<p\\b([^>]*)>([\\s\\S]*?)</p>", Pattern.CASE_INSENSITIVE)
    private val TTML_SPAN_PATTERN = Pattern.compile("<span\\b([^>]*)>([\\s\\S]*?)</span>", Pattern.CASE_INSENSITIVE)
    private val TTML_BEGIN_ATTR = Pattern.compile("\\bbegin\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE)
    private val CHARTLYRICS_PATTERN = Pattern.compile("<Lyric>([\\s\\S]*?)</Lyric>", Pattern.CASE_INSENSITIVE)
    private val AZLYRICS_MARKER = "<!-- Usage of azlyrics.com content"
    private val LYRICS_OVH_HEADER_REGEX = Regex("^Paroles de la chanson[^\\n]*\\n+", RegexOption.IGNORE_CASE)
    private val CJK_CHAR_REGEX = Regex("[\\u4E00-\\u9FFF\\u3040-\\u30FF\\uAC00-\\uD7AF]")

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

        // ── Equal-priority Auto mode: query ALL 9 synced-capable databases concurrently ──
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
     * Queries all 9 synced-capable databases concurrently and returns every synced match sorted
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
                SOURCE_APPLE -> fetchFromLyricsPlus(artist, title, "apple", "Apple Music", queryHasCjk)
                    ?: if (hasAltQuery) fetchFromLyricsPlus(primaryArtist, cleanTitle, "apple", "Apple Music", queryHasCjk) else null
                SOURCE_BETTERLYRICS -> fetchFromBetterLyrics(artist, title, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromBetterLyrics(primaryArtist, cleanTitle, queryHasCjk) else null
                SOURCE_LYRICSPLUS -> fetchFromLyricsPlus(artist, title, "qq", "LyricsPlus", queryHasCjk)
                    ?: if (hasAltQuery) fetchFromLyricsPlus(primaryArtist, cleanTitle, "qq", "LyricsPlus", queryHasCjk) else null
                SOURCE_NETEASE -> fetchFromNetEase(artist, title, song.duration, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromNetEase(primaryArtist, cleanTitle, song.duration, queryHasCjk) else null
                SOURCE_KUGOU -> fetchFromKugou(artist, title, song.duration, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromKugou(primaryArtist, cleanTitle, song.duration, queryHasCjk) else null
                SOURCE_QQ -> fetchFromQQMusic(artist, title, song.duration, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromQQMusic(primaryArtist, cleanTitle, song.duration, queryHasCjk) else null
                SOURCE_LRCCX -> fetchFromLrcCx(artist, title, queryHasCjk)
                    ?: if (hasAltQuery) fetchFromLrcCx(primaryArtist, cleanTitle, queryHasCjk) else null
                SOURCE_YANDEX -> fetchFromYandexMusic(artist, title)
                    ?: if (hasAltQuery) fetchFromYandexMusic(primaryArtist, cleanTitle) else null
                SOURCE_LRCLIB -> fetchFromLrcLib(artist, title, song.album, song.duration)
                    ?: if (hasAltQuery) fetchFromLrcLib(primaryArtist, cleanTitle, "", song.duration) else null
                SOURCE_GENIUS -> fetchFromGenius(artist, title)
                    ?: if (hasAltQuery) fetchFromGenius(primaryArtist, cleanTitle) else null
                SOURCE_LYRICS_OVH -> fetchFromLyricsOvh(artist, title)
                    ?: if (hasAltQuery) fetchFromLyricsOvh(primaryArtist, cleanTitle) else null
                SOURCE_AZLYRICS -> fetchFromAzLyrics(artist, title)
                    ?: if (hasAltQuery) fetchFromAzLyrics(primaryArtist, cleanTitle) else null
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
    // 1 & 3. LyricsPlus (lyricsplus.binimum.org -> Apple Music / QQ Word-Sync)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLyricsPlus(
        artist: String,
        title: String,
        sourceParam: String,
        label: String,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val params = mutableListOf(
            "title=${encode(title)}",
            "source=${encode(sourceParam)}"
        )
        if (artist.isNotBlank()) params.add("artist=${encode(artist)}")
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
        if (type.equals("None", ignoreCase = true)) return null

        val lyricsArr = root.optJSONArray("lyrics") ?: return null
        if (lyricsArr.length() < 3) return null

        val sb = StringBuilder()
        var validLines = 0
        var nonZeroTimeLines = 0
        var hasWordTags = false

        for (i in 0 until lyricsArr.length()) {
            val item = lyricsArr.optJSONObject(i) ?: continue
            val lineTime = item.optLong("time", -1L)
            val lineText = item.optString("text", "").trim()
            val syllabus = item.optJSONArray("syllabus")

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

        // Reject bogus all-zero timestamp payloads
        if (validLines < 3 || nonZeroTimeLines < validLines / 2) return null
        val lrc = sb.toString().trim()
        if (!queryHasCjk && isMostlyCjk(lrc)) return null
        if (!isValidLyricsText(lrc, expectSynced = true)) return null

        val baseScore = if (hasWordTags || type.equals("Word", ignoreCase = true)) 92 else 84
        return OnlineLyricsResult(
            lyrics = lrc,
            source = fallbackLabel,
            isSynced = true,
            qualityScore = baseScore
        )
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 2. BetterLyrics (Apple Music TTML Word/Line Synced)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromBetterLyrics(
        artist: String,
        title: String,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val params = mutableListOf("s=${encode(title)}")
        if (artist.isNotBlank()) params.add("a=${encode(artist)}")
        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json"
        )
        val body = httpGet("https://lyrics-api.boidu.dev/getLyrics?${params.joinToString("&")}", headers) ?: return null
        if (!body.trimStart().startsWith("{")) return null
        val ttml = JSONObject(body).optString("ttml", "").trim()
        if (ttml.isBlank()) return null
        return parseTtmlToLrc(ttml, "BetterLyrics", queryHasCjk)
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
    // 4. NetEase Cloud Music 163 (POST /api/search/get + /api/song/lyric)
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
        val searchBody = httpPost("https://music.163.com/api/search/get", searchHeaders, formBody) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val resultObj = JSONObject(searchBody).optJSONObject("result") ?: return null
        val songs = resultObj.optJSONArray("songs") ?: return null
        if (songs.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        val candidates = mutableListOf<Pair<Long, Int>>()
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
            val lyricUrl = "https://music.163.com/api/song/lyric?id=$songId&lv=1&kv=1&tv=-1"
            val lyricBody = httpGet(lyricUrl, lyricHeaders) ?: continue
            if (!lyricBody.trimStart().startsWith("{")) continue

            val lyricJson = JSONObject(lyricBody)
            if (lyricJson.optBoolean("nolyric", false) || lyricJson.optBoolean("uncollected", false)) continue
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

    // ─────────────────────────────────────────────────────────────────────────
    // 5. Kugou Music (Synced LRC, Base64 decoded — no strict duration rejection)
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
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json"
        )
        val searchUrl = "https://krcs.kugou.com/search?ver=1&man=yes&client=mobi&keyword=${encode(keyword)}"
        val searchBody = httpGet(searchUrl, headers) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val candidates = JSONObject(searchBody).optJSONArray("candidates") ?: return null
        if (candidates.length() == 0) return null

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
    // 6. QQ Music (POST u.y.qq.com/cgi-bin/musicu.fcg + fcg_query_lyric_new.fcg)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromQQMusic(
        artist: String,
        title: String,
        durationMs: Long,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val payload = JSONObject().apply {
            put("req", JSONObject().apply {
                put("module", "music.search.SearchCgiService")
                put("method", "DoSearchForQQMusicDesktop")
                put("param", JSONObject().apply {
                    put("query", query)
                    put("num_per_page", 6)
                    put("page_num", 1)
                    put("search_type", 0)
                })
            })
        }.toString()

        val postHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json",
            "Referer" to "https://y.qq.com/",
            "Content-Type" to "application/json"
        )
        val searchBody = httpPost("https://u.y.qq.com/cgi-bin/musicu.fcg", postHeaders, payload) ?: return null
        if (!searchBody.trimStart().startsWith("{")) return null

        val list = JSONObject(searchBody)
            .optJSONObject("req")
            ?.optJSONObject("data")
            ?.optJSONObject("body")
            ?.optJSONObject("song")
            ?.optJSONArray("list")
            ?: return null
        if (list.length() == 0) return null

        val normTitle = normalizeCompare(title)
        val normArtist = normalizeCompare(artist)
        val targetSec = if (durationMs > 1000L) (durationMs / 1000L).toDouble() else -1.0

        val candidates = mutableListOf<Pair<String, Int>>()
        for (i in 0 until minOf(list.length(), 6)) {
            val item = list.optJSONObject(i) ?: continue
            val songMid = item.optString("mid", item.optString("songmid", "")).takeIf { it.isNotBlank() } ?: continue
            val candTitle = normalizeCompare(item.optString("name", item.optString("songname", "")))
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
            if (score >= 15) {
                candidates.add(songMid to score)
            }
        }

        val getHeaders = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json",
            "Referer" to "https://y.qq.com/"
        )
        for ((songMid, score) in candidates.sortedByDescending { it.second }.take(2)) {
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
    // 7. Lrc.cx (Public Synced LRC API)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromLrcCx(
        artist: String,
        title: String,
        queryHasCjk: Boolean
    ): OnlineLyricsResult? {
        if (title.isBlank()) return null
        val params = mutableListOf("title=${encode(title)}")
        if (artist.isNotBlank()) params.add("artist=${encode(artist)}")
        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "text/plain, */*"
        )
        val raw = httpGet("https://api.lrc.cx/lyrics?${params.joinToString("&")}", headers)?.trim() ?: return null
        if (raw.startsWith("{") || raw.startsWith("<")) return null
        if (!queryHasCjk && isMostlyCjk(raw)) return null
        val isSynced = TIME_TAG_REGEX.containsMatchIn(raw)
        if (!isValidLyricsText(raw, expectSynced = isSynced)) return null
        return OnlineLyricsResult(lyrics = raw, source = "Lrc.cx", isSynced = isSynced, qualityScore = 76)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 8. Yandex Music (Mobile JSON API api.music.yandex.net + web fallback)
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
    // 9. LRCLIB (Synced LRC + Plain, equal scoring)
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

        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null
        val searchUrl = "https://lrclib.net/api/search?q=${encode(query)}"
        val searchResp = httpGet(searchUrl, headers) ?: return null
        if (!searchResp.trimStart().startsWith("[")) return null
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
    // 10. Genius (Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromGenius(artist: String, title: String): OnlineLyricsResult? {
        val query = listOf(artist, title).filter { it.isNotBlank() }.joinToString(" ")
        if (query.isBlank()) return null

        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "application/json",
            "Accept-Language" to "ru-RU,ru;q=0.9,en-US;q=0.8",
            "Referer" to "https://genius.com/"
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
            "User-Agent" to DESKTOP_BROWSER_UA,
            "Accept" to "text/html,application/xhtml+xml",
            "Accept-Language" to "ru-RU,ru;q=0.9,en-US;q=0.8"
        )
        val html = httpGet(songUrl, htmlHeaders) ?: return null
        val extracted = extractGeniusLyricsFromHtml(html) ?: return null
        if (!isValidLyricsText(extracted, expectSynced = false)) return null
        return OnlineLyricsResult(lyrics = extracted, source = "Genius", isSynced = false, qualityScore = bestScore)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 11. Lyrics.ovh (Plain JSON API)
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
        return OnlineLyricsResult(lyrics = cleaned, source = "Lyrics.ovh", isSynced = false, qualityScore = 66)
    }

    // ─────────────────────────────────────────────────────────────────────────
    // 12. AZLyrics (Direct URL Plain)
    // ─────────────────────────────────────────────────────────────────────────
    private fun fetchFromAzLyrics(artist: String, title: String): OnlineLyricsResult? {
        if (artist.isBlank() || title.isBlank()) return null
        var slugArtist = artist.lowercase(Locale.ROOT).trim()
        if (slugArtist.startsWith("the ")) slugArtist = slugArtist.removePrefix("the ")
        slugArtist = slugArtist.replace(Regex("[^a-z0-9]"), "")
        val slugTitle = title.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (slugArtist.length < 2 || slugTitle.length < 2) return null

        val headers = mapOf(
            "User-Agent" to DESKTOP_BROWSER_UA,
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
    // 13. ChartLyrics (Plain XML API)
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
            Log.d(TAG, "GET error for $urlStr: ${e.message}")
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {}
        }
    }

    private fun httpPost(urlStr: String, headers: Map<String, String>, body: String): String? {
        var conn: HttpURLConnection? = null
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
            if (code in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } else {
                Log.d(TAG, "HTTP POST $code for $urlStr")
                null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "POST error for $urlStr: ${e.message}")
            null
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Throwable) {}
        }
    }
}

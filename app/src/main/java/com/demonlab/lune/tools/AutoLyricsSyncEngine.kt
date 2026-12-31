package com.demonlab.lune.tools

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.util.Log
import com.demonlab.lune.R
import com.demonlab.lune.ui.lyrics.TIME_TAG_PATTERN
import com.demonlab.lune.ui.lyrics.parseLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteOrder
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class AutoSyncMethod {
    ONLINE_MATCH,
    AUDIO_VOCAL_ANALYSIS,
    SYLLABLE_ESTIMATE
}

data class AutoSyncResult(
    val lrc: String,
    val method: AutoSyncMethod,
    val sourceName: String? = null
)

/**
 * Automatic lyrics synchronization engine (v2):
 *
 * Stage 1 (when allowOnlineLookup = true):
 *   Queries ALL 12 synced online databases concurrently (Apple Music, Spotify, LyricsPlus,
 *   Musixmatch, Yandex Music, LRCLIB, NetEase, Kugou, QQ Music, Kuwo, SimpMusic, Megalobiz)
 *   and transfers exact timestamps onto the user's plain text via fuzzy LCS anchor matching.
 *
 * Stage 2 (On-device Vocal Analysis + Viterbi Dynamic Programming):
 *   Decodes the audio file via MediaExtractor + MediaCodec and extracts a 50ms multi-feature
 *   acoustic envelope:
 *   - Center-channel vocal isolation (Mid - 0.55 * Side in 350–3200 Hz via cascaded 2nd-order bandpass)
 *   - Sub-bass (<180 Hz) & high-percussion (>4500 Hz) rejection to separate singing from beats/intros
 *   - Hysteresis Vocal Activity Detection (VAD) to pinpoint real vocal phrases & instrumental breaks
 *   - Global Monotonic Viterbi DP aligning each lyric line's expected syllable/stanza cadence
 *     directly onto detected vocal phrase onsets and sustained singing windows.
 */
object AutoLyricsSyncEngine {

    private const val TAG = "AutoLyricsSyncEngine"
    private const val FRAME_MS = 50
    private const val MAX_TRACK_ANALYSIS_MS = 10L * 60L * 1000L
    private const val MAX_DECODE_WALL_MS = 32_000L

    private val META_TAG_REGEX = Regex("^\\[(ti|ar|al|by|offset|re|ve|length|source):.*\\]$", RegexOption.IGNORE_CASE)
    private val SECTION_HEADER_REGEX = Regex("^\\[[^\\]]+\\]$")
    private val VOWEL_REGEX = Regex("[aeiouyаеёиоуыэюя]+", RegexOption.IGNORE_CASE)
    private val WORD_CLEAN_REGEX = Regex("[^\\p{L}\\p{N}\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private data class ParsedPlainLine(
        val text: String,
        val syllableWeight: Double,
        val precededByStanzaBreak: Boolean,
        val endsWithPause: Boolean
    )

    private data class AudioEnvelope(
        val frameMs: Int,
        val vocalPresence: FloatArray, // Center-isolated vocal-vs-instrument presence
        val vocalOnset: FloatArray,    // Positive log-energy vocal flux
        val vocalActive: BooleanArray, // Hysteresis VAD mask (true = singing)
        val phraseStart: BooleanArray, // Rising edges of vocal phrases
        val durationMs: Long
    )

    suspend fun autoSync(
        context: Context,
        song: Song,
        rawInputLyrics: String?,
        allowOnlineLookup: Boolean = true,
        onProgress: (stageResId: Int, progress: Float) -> Unit = { _, _ -> }
    ): AutoSyncResult? = withContext(Dispatchers.IO) {
        val cleanedPlain = stripTimestampsAndMeta(rawInputLyrics.orEmpty())
        val parsedLines = parsePlainLines(cleanedPlain)

        // Stage 1: Try ALL 12 synced databases concurrently for exact/transferred timestamps
        if (allowOnlineLookup) {
            onProgress(R.string.auto_sync_searching_online, 0.12f)
            val syncedCandidates = runCatching { OnlineLyricsFetcher.fetchAllSyncedCandidates(song) }
                .getOrDefault(emptyList())

            if (syncedCandidates.isNotEmpty()) {
                if (parsedLines.isEmpty()) {
                    val best = syncedCandidates.first()
                    onProgress(R.string.auto_sync_aligning_lines, 1f)
                    return@withContext AutoSyncResult(
                        lrc = best.lyrics,
                        method = AutoSyncMethod.ONLINE_MATCH,
                        sourceName = best.source
                    )
                }

                // Try transferring timestamps from the best-matching synced candidate
                var bestTransferred: Pair<String, Pair<String, Float>>? = null
                for (candidate in syncedCandidates) {
                    val transfer = tryTransferOnlineTimestamps(parsedLines, candidate.lyrics, song.duration)
                    if (transfer != null) {
                        val (lrc, coverage) = transfer
                        if (bestTransferred == null || coverage > bestTransferred.second.second) {
                            bestTransferred = lrc to (candidate.source to coverage)
                        }
                        if (coverage >= 0.72f) break
                    }
                }
                if (bestTransferred != null) {
                    onProgress(R.string.auto_sync_aligning_lines, 1f)
                    return@withContext AutoSyncResult(
                        lrc = bestTransferred.first,
                        method = AutoSyncMethod.ONLINE_MATCH,
                        sourceName = bestTransferred.second.first
                    )
                }
            }
        }

        if (parsedLines.isEmpty()) return@withContext null

        coroutineContext.ensureActive()

        // Stage 2: Upgraded On-Device Stereo Center-Vocal VAD + Viterbi DP Alignment
        onProgress(R.string.auto_sync_analyzing_audio, 0.24f)
        val envelope = runCatching {
            extractAudioEnvelope(context, song) { decodeFrac ->
                onProgress(R.string.auto_sync_analyzing_audio, 0.24f + decodeFrac * 0.56f)
            }
        }.onFailure {
            Log.w(TAG, "Audio envelope extraction failed: ${it.message}")
        }.getOrNull()

        coroutineContext.ensureActive()
        onProgress(R.string.auto_sync_aligning_lines, 0.86f)

        val lrc: String
        val method: AutoSyncMethod
        if (envelope != null && envelope.vocalPresence.size >= 25) {
            lrc = alignLinesViterbi(parsedLines, envelope, song.duration)
            method = AutoSyncMethod.AUDIO_VOCAL_ANALYSIS
        } else {
            lrc = estimateLinesBySyllables(parsedLines, song.duration)
            method = AutoSyncMethod.SYLLABLE_ESTIMATE
        }

        onProgress(R.string.auto_sync_aligning_lines, 1f)
        AutoSyncResult(lrc = lrc, method = method, sourceName = null)
    }

    private fun stripTimestampsAndMeta(raw: String): String {
        return raw.lines()
            .filterNot { META_TAG_REGEX.matches(it.trim()) }
            .joinToString("\n") { line ->
                TIME_TAG_PATTERN.matcher(line).replaceAll("").trim()
            }
    }

    private fun parsePlainLines(plain: String): List<ParsedPlainLine> {
        val out = mutableListOf<ParsedPlainLine>()
        var pendingBreak = false
        for (rawLine in plain.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                if (out.isNotEmpty()) pendingBreak = true
                continue
            }
            if (SECTION_HEADER_REGEX.matches(trimmed)) {
                if (out.isNotEmpty()) pendingBreak = true
                continue
            }
            val weight = computeLineWeight(trimmed)
            val endsPause = trimmed.endsWith(".") || trimmed.endsWith("!") || trimmed.endsWith("?") || trimmed.endsWith("…")
            out.add(
                ParsedPlainLine(
                    text = trimmed,
                    syllableWeight = weight,
                    precededByStanzaBreak = pendingBreak,
                    endsWithPause = endsPause
                )
            )
            pendingBreak = false
        }
        return out
    }

    private fun computeLineWeight(line: String): Double {
        val vowelGroups = VOWEL_REGEX.findAll(line).count()
        val words = line.split(MULTI_SPACE_REGEX).count { it.isNotBlank() }
        val commas = line.count { it == ',' || it == ';' || it == '—' || it == '-' }
        val endPause = if (line.endsWith(".") || line.endsWith("!") || line.endsWith("?")) 0.7 else 0.0
        val effectiveSyllables = max(vowelGroups, max(2, line.count { it.isLetterOrDigit() } / 3))
        // Spoken/sung line pacing: base line breath + syllables + light word/comma rhythm
        return (1.8 + effectiveSyllables * 0.88 + words * 0.28 + commas * 0.45 + endPause)
            .coerceIn(2.5, 28.0)
    }

    private fun normalizeLine(line: String): String {
        return line.lowercase(Locale.ROOT)
            .replace('ё', 'е')
            .replace(WORD_CLEAN_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
    }

    private fun lineSimilarity(aRaw: String, bRaw: String): Float {
        val aNorm = normalizeLine(aRaw)
        val bNorm = normalizeLine(bRaw)
        if (aNorm.isEmpty() || bNorm.isEmpty()) return 0f
        if (aNorm == bNorm) return 1f

        val aTokens = aNorm.split(' ').filter { it.length >= 2 }.toSet()
        val bTokens = bNorm.split(' ').filter { it.length >= 2 }.toSet()
        val tokenSim = if (aTokens.isNotEmpty() && bTokens.isNotEmpty()) {
            val inter = aTokens.count { it in bTokens }
            val union = aTokens.size + bTokens.size - inter
            if (union > 0) inter.toFloat() / union.toFloat() else 0f
        } else 0f

        // Character bigram Dice similarity catches minor typos / inflection differences
        val aBi = buildBigrams(aNorm)
        val bBi = buildBigrams(bNorm)
        val biSim = if (aBi.isNotEmpty() && bBi.isNotEmpty()) {
            val inter = aBi.count { it in bBi }
            (2f * inter) / (aBi.size + bBi.size).toFloat()
        } else 0f

        return max(tokenSim, biSim * 0.92f)
    }

    private fun buildBigrams(s: String): Set<String> {
        val compact = s.replace(" ", "")
        if (compact.length < 2) return emptySet()
        val out = HashSet<String>(compact.length)
        for (i in 0 until compact.length - 1) {
            out.add(compact.substring(i, i + 2))
        }
        return out
    }

    /**
     * Fuzzy monotonic anchor transfer from an online synced LRC onto user's plain text.
     * Returns (formattedLrc, anchorCoverageRatio) or null if coverage is too low.
     */
    private fun tryTransferOnlineTimestamps(
        userLines: List<ParsedPlainLine>,
        syncedLrc: String,
        trackDurationMs: Long
    ): Pair<String, Float>? {
        val onlineParsed = parseLyrics(syncedLrc).filter { it.text.isNotBlank() }
        if (onlineParsed.size < 3) return null

        val uCount = userLines.size
        val oCount = onlineParsed.size
        val dp = Array(uCount + 1) { FloatArray(oCount + 1) }

        for (i in 1..uCount) {
            val uText = userLines[i - 1].text
            for (j in 1..oCount) {
                val sim = lineSimilarity(uText, onlineParsed[j - 1].text)
                val matchScore = if (sim >= 0.42f) dp[i - 1][j - 1] + sim else -1f
                val bestSkip = max(dp[i - 1][j], dp[i][j - 1])
                dp[i][j] = max(matchScore, bestSkip)
            }
        }

        val anchorTimes = LongArray(uCount) { -1L }
        var matchedCount = 0
        var i = uCount
        var j = oCount
        while (i > 0 && j > 0) {
            val sim = lineSimilarity(userLines[i - 1].text, onlineParsed[j - 1].text)
            if (sim >= 0.42f && abs(dp[i][j] - (dp[i - 1][j - 1] + sim)) < 0.001f) {
                anchorTimes[i - 1] = onlineParsed[j - 1].timeMs
                matchedCount++
                i--
                j--
            } else if (dp[i - 1][j] >= dp[i][j - 1]) {
                i--
            } else {
                j--
            }
        }

        val coverage = matchedCount.toFloat() / uCount.toFloat()
        if (matchedCount < 3 || coverage < 0.32f) {
            return null
        }

        val duration = max(trackDurationMs, (onlineParsed.last().timeMs + 4000L)).coerceAtLeast(10_000L)
        val finalTimes = anchorTimes.copyOf()

        val firstAnchor = finalTimes.indexOfFirst { it >= 0L }
        val lastAnchor = finalTimes.indexOfLast { it >= 0L }

        if (firstAnchor > 0) {
            val anchorT = finalTimes[firstAnchor]
            val estStart = max(0L, anchorT - firstAnchor * 3000L)
            distributeRange(userLines, finalTimes, 0, firstAnchor - 1, estStart, max(estStart + 400L, anchorT - 350L))
        }

        var prevAnchor = firstAnchor
        for (idx in (firstAnchor + 1)..lastAnchor) {
            if (finalTimes[idx] >= 0L) {
                if (idx - prevAnchor > 1) {
                    val startT = finalTimes[prevAnchor] + 350L
                    val endT = max(startT + 350L, finalTimes[idx] - 300L)
                    distributeRange(userLines, finalTimes, prevAnchor + 1, idx - 1, startT, endT)
                }
                prevAnchor = idx
            }
        }

        if (lastAnchor < userLines.lastIndex) {
            val startT = finalTimes[lastAnchor] + 1600L
            val remainingCount = userLines.lastIndex - lastAnchor
            val endT = min(duration - 500L, startT + remainingCount * 3200L).coerceAtLeast(startT + remainingCount * 500L)
            distributeRange(userLines, finalTimes, lastAnchor + 1, userLines.lastIndex, startT, endT)
        }

        enforceMonotonic(finalTimes, duration)
        return formatLrc(userLines, finalTimes) to coverage
    }

    private fun distributeRange(
        lines: List<ParsedPlainLine>,
        outTimes: LongArray,
        fromIdx: Int,
        toIdx: Int,
        startMs: Long,
        endMs: Long
    ) {
        if (fromIdx > toIdx) return
        val span = (endMs - startMs).coerceAtLeast(350L * (toIdx - fromIdx + 1))
        var totalW = 0.0
        for (i in fromIdx..toIdx) {
            totalW += lines[i].syllableWeight + if (i > fromIdx && lines[i].precededByStanzaBreak) 2.2 else 0.0
        }
        var acc = 0.0
        for (i in fromIdx..toIdx) {
            if (i > fromIdx && lines[i].precededByStanzaBreak) acc += 2.2
            outTimes[i] = startMs + ((acc / totalW.coerceAtLeast(1.0)) * span).toLong()
            acc += lines[i].syllableWeight
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Multi-Band Stereo Center-Vocal Feature Extraction (MediaCodec)
    // ─────────────────────────────────────────────────────────────────────────
    private suspend fun extractAudioEnvelope(
        context: Context,
        song: Song,
        onDecodeProgress: (Float) -> Unit
    ): AudioEnvelope? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            var sourceSet = false
            try {
                extractor.setDataSource(context, song.uri, null)
                sourceSet = true
            } catch (_: Throwable) {
                if (song.path.isNotBlank() && File(song.path).exists()) {
                    extractor.setDataSource(song.path)
                    sourceSet = true
                }
            }
            if (!sourceSet) return null

            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val mime = trackFormat.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = trackFormat
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) return null

            extractor.selectTrack(audioTrackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else 44100
            var channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
            } else 2
            val formatDurationMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION) / 1000L
            } else song.duration
            val expectedDurationMs = max(formatDurationMs, song.duration).coerceIn(1000L, MAX_TRACK_ANALYSIS_MS)

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            fun hpAlpha(sr: Int, cutoffHz: Double): Float {
                val rc = (1.0 / (2.0 * PI * cutoffHz)).toFloat()
                val dt = 1f / sr.coerceAtLeast(8000).toFloat()
                return rc / (rc + dt)
            }
            fun lpAlpha(sr: Int, cutoffHz: Double): Float {
                val rc = (1.0 / (2.0 * PI * cutoffHz)).toFloat()
                val dt = 1f / sr.coerceAtLeast(8000).toFloat()
                return dt / (rc + dt)
            }

            // Cascaded 2-stage vocal bandpass (350..3200 Hz) + sub-bass LPF (<180 Hz)
            var aHp350 = hpAlpha(sampleRate, 350.0)
            var aLp3200 = lpAlpha(sampleRate, 3200.0)
            var aLp180 = lpAlpha(sampleRate, 180.0)

            // Mid (center) filter states
            var mRawPrev = 0f; var mHp1 = 0f; var mHp1Prev = 0f; var mHp2 = 0f
            var mLp1 = 0f; var mLp2 = 0f
            var bassLp = 0f

            // Side (stereo-panned instrument) vocal-band states
            var sRawPrev = 0f; var sHp1 = 0f; var sLp1 = 0f

            var samplesPerFrame = (sampleRate * FRAME_MS / 1000).coerceAtLeast(64)
            var frameSamples = 0
            var midVocSq = 0.0
            var sideVocSq = 0.0
            var bassSq = 0.0
            var totalSq = 0.0

            val cap = (expectedDurationMs / FRAME_MS).toInt().coerceIn(64, 16000)
            val midVocList = ArrayList<Float>(cap)
            val sideVocList = ArrayList<Float>(cap)
            val bassList = ArrayList<Float>(cap)
            val totalList = ArrayList<Float>(cap)

            val bufferInfo = MediaCodec.BufferInfo()
            var sawInputEos = false
            var sawOutputEos = false
            val wallStart = System.currentTimeMillis()
            var lastProgressMs = 0L

            while (!sawOutputEos) {
                coroutineContext.ensureActive()
                if (System.currentTimeMillis() - wallStart > MAX_DECODE_WALL_MS) break
                if (totalList.size * FRAME_MS >= MAX_TRACK_ANALYSIS_MS) break

                if (!sawInputEos) {
                    val inIndex = codec.dequeueInputBuffer(10_000L)
                    if (inIndex >= 0) {
                        val inBuf = codec.getInputBuffer(inIndex)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                sawInputEos = true
                            } else {
                                codec.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIndex = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIndex >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIndex)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val totalShorts = shortBuf.remaining()
                            val step = channelCount.coerceAtLeast(1)
                            var idx = 0
                            while (idx + step <= totalShorts) {
                                val mid: Float
                                val side: Float
                                if (step >= 2) {
                                    val l = shortBuf.get(idx).toFloat() / 32768f
                                    val r = shortBuf.get(idx + 1).toFloat() / 32768f
                                    mid = (l + r) * 0.5f
                                    side = (l - r) * 0.5f
                                } else {
                                    mid = shortBuf.get(idx).toFloat() / 32768f
                                    side = 0f
                                }

                                // 2-stage HPF (350 Hz) + 2-stage LPF (3200 Hz) on Mid channel
                                val hp1 = aHp350 * (mHp1 + mid - mRawPrev)
                                mRawPrev = mid
                                val hp2 = aHp350 * (mHp2 + hp1 - mHp1Prev)
                                mHp1Prev = hp1
                                mHp1 = hp1
                                mHp2 = hp2
                                mLp1 += aLp3200 * (hp2 - mLp1)
                                mLp2 += aLp3200 * (mLp1 - mLp2)

                                // Sub-bass (<180 Hz)
                                bassLp += aLp180 * (mid - bassLp)

                                // Side vocal-band (panned guitars/synths/reverb)
                                val sHp = aHp350 * (sHp1 + side - sRawPrev)
                                sRawPrev = side
                                sHp1 = sHp
                                sLp1 += aLp3200 * (sHp - sLp1)

                                midVocSq += (mLp2 * mLp2).toDouble()
                                sideVocSq += (sLp1 * sLp1).toDouble()
                                bassSq += (bassLp * bassLp).toDouble()
                                totalSq += (mid * mid).toDouble()
                                frameSamples++

                                if (frameSamples >= samplesPerFrame) {
                                    val inv = 1.0 / frameSamples
                                    midVocList.add(sqrt(midVocSq * inv).toFloat())
                                    sideVocList.add(sqrt(sideVocSq * inv).toFloat())
                                    bassList.add(sqrt(bassSq * inv).toFloat())
                                    totalList.add(sqrt(totalSq * inv).toFloat())
                                    frameSamples = 0
                                    midVocSq = 0.0
                                    sideVocSq = 0.0
                                    bassSq = 0.0
                                    totalSq = 0.0
                                }
                                idx += step
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                        val decodedMs = totalList.size.toLong() * FRAME_MS
                        if (decodedMs - lastProgressMs >= 1800L) {
                            lastProgressMs = decodedMs
                            onDecodeProgress((decodedMs.toFloat() / expectedDurationMs.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            aHp350 = hpAlpha(sampleRate, 350.0)
                            aLp3200 = lpAlpha(sampleRate, 3200.0)
                            aLp180 = lpAlpha(sampleRate, 180.0)
                            samplesPerFrame = (sampleRate * FRAME_MS / 1000).coerceAtLeast(64)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                }
            }

            if (frameSamples > samplesPerFrame / 3) {
                val inv = 1.0 / frameSamples
                midVocList.add(sqrt(midVocSq * inv).toFloat())
                sideVocList.add(sqrt(sideVocSq * inv).toFloat())
                bassList.add(sqrt(bassSq * inv).toFloat())
                totalList.add(sqrt(totalSq * inv).toFloat())
            }

            val n = totalList.size
            if (n < 25) return null

            // Build center-isolated vocal presence curve:
            // Emphasizes center vocal energy while suppressing wide-panned instruments and heavy bass-only beats
            val rawPresence = FloatArray(n)
            for (i in 0 until n) {
                val m = midVocList[i]
                val s = sideVocList[i]
                val b = bassList[i]
                val centerIsolated = (m - s * 0.52f).coerceAtLeast(m * 0.25f)
                // Vocal-to-bass clarity ratio: beats without vocals have high b, low m
                val vocalRatio = (m / (m + b * 0.85f + 0.008f)).coerceIn(0.15f, 1f)
                rawPresence[i] = centerIsolated * (0.45f + 0.55f * vocalRatio)
            }

            // Smooth with 5-frame (~250ms) Hann-like kernel to remove snare/hi-hat transients
            val smooth = FloatArray(n)
            val weights = floatArrayOf(0.12f, 0.22f, 0.32f, 0.22f, 0.12f)
            for (i in 0 until n) {
                var acc = 0f
                var wSum = 0f
                for (k in -2..2) {
                    val j = i + k
                    if (j in 0 until n) {
                        val w = weights[k + 2]
                        acc += rawPresence[j] * w
                        wSum += w
                    }
                }
                smooth[i] = if (wSum > 0f) acc / wSum else rawPresence[i]
            }

            // Adaptive percentiles for hysteresis VAD
            val sorted = smooth.copyOf().also { it.sort() }
            val p15 = sorted[(n * 0.15f).toInt().coerceIn(0, n - 1)]
            val p50 = sorted[(n * 0.50f).toInt().coerceIn(0, n - 1)]
            val p85 = sorted[(n * 0.85f).toInt().coerceIn(0, n - 1)]
            val dynRange = (p85 - p15).coerceAtLeast(0.003f)
            val highThresh = p15 + dynRange * 0.42f
            val lowThresh = p15 + dynRange * 0.24f

            // Normalize vocal presence into [0..1]
            val normPresence = FloatArray(n) { i ->
                ((smooth[i] - p15) / dynRange).coerceIn(0f, 1.4f)
            }

            // Log-energy vocal onset flux (sharply catches syllable/line starts even in quiet sections)
            val onset = FloatArray(n)
            val eps = (p15 * 0.5f).coerceAtLeast(0.001f)
            for (i in 2 until n) {
                val curLog = ln(smooth[i] + eps)
                val prevLog = (ln(smooth[i - 1] + eps) + ln(smooth[i - 2] + eps)) * 0.5f
                onset[i] = max(0f, curLog - prevLog)
            }
            val maxOnset = (onset.maxOrNull() ?: 1f).coerceAtLeast(0.15f)
            for (i in 0 until n) onset[i] = (onset[i] / maxOnset).coerceIn(0f, 1f)

            // Hysteresis VAD mask
            val active = BooleanArray(n)
            var inVoice = false
            for (i in 0 until n) {
                inVoice = if (inVoice) {
                    smooth[i] >= lowThresh
                } else {
                    smooth[i] >= highThresh
                }
                active[i] = inVoice
            }

            // Morphological close: bridge short breath pauses (<= 300ms = 6 frames)
            val maxBridge = 6
            var i = 0
            while (i < n) {
                if (!active[i]) {
                    var j = i
                    while (j < n && !active[j]) j++
                    if (i > 0 && j < n && (j - i) <= maxBridge) {
                        for (k in i until j) active[k] = true
                    }
                    i = j
                } else {
                    i++
                }
            }
            // Morphological open: discard isolated percussion spikes (< 200ms = 4 frames)
            val minVoice = 4
            i = 0
            while (i < n) {
                if (active[i]) {
                    var j = i
                    while (j < n && active[j]) j++
                    if ((j - i) < minVoice) {
                        for (k in i until j) active[k] = false
                    }
                    i = j
                } else {
                    i++
                }
            }

            // Mark rising edges of vocal phrases
            val phraseStart = BooleanArray(n)
            for (f in 1 until n) {
                if (active[f] && !active[f - 1]) {
                    phraseStart[f] = true
                }
            }
            if (active[0]) phraseStart[0] = true

            return AudioEnvelope(
                frameMs = FRAME_MS,
                vocalPresence = normPresence,
                vocalOnset = onset,
                vocalActive = active,
                phraseStart = phraseStart,
                durationMs = max(expectedDurationMs, n.toLong() * FRAME_MS)
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    // ─────────────────────────────────────────────────────────────────────────
    // Global Monotonic Viterbi DP Line-to-Vocal Alignment
    // ─────────────────────────────────────────────────────────────────────────
    private fun alignLinesViterbi(
        lines: List<ParsedPlainLine>,
        env: AudioEnvelope,
        trackDurationMs: Long
    ): String {
        val nLines = lines.size
        val nFrames = env.vocalPresence.size
        val durationMs = max(trackDurationMs, env.durationMs).coerceAtLeast(5000L)

        // Find real vocal boundaries (allow up to 42% intro for long instrumental openings!)
        val maxIntro = (nFrames * 0.42f).toInt().coerceAtLeast(1)
        var startFrame = env.vocalActive.indexOfFirst { it }
        if (startFrame < 0 || startFrame > maxIntro) {
            startFrame = (nFrames * 0.05f).toInt()
        } else {
            startFrame = max(0, startFrame - 2)
        }

        val minOutro = (nFrames * 0.58f).toInt().coerceIn(startFrame + 10, nFrames - 1)
        var endFrame = env.vocalActive.indexOfLast { it }
        if (endFrame < minOutro) {
            endFrame = (nFrames * 0.94f).toInt().coerceAtLeast(startFrame + 20)
        } else {
            endFrame = min(nFrames - 1, endFrame + 2)
        }

        // Subsample DP grid to 100ms (step = 2 frames) for fast, smooth global optimality
        val step = 2
        val gridFrames = mutableListOf<Int>()
        var f = startFrame
        while (f <= endFrame) {
            gridFrames.add(f)
            f += step
        }
        val m = gridFrames.size
        if (m <= nLines + 2) {
            return estimateLinesBySyllables(lines, durationMs)
        }

        // Prefix sum of active vocal frames so we know how much real singing exists in any interval
        val activePrefix = IntArray(nFrames + 1)
        for (idx in 0 until nFrames) {
            activePrefix[idx + 1] = activePrefix[idx] + if (env.vocalActive[idx]) 1 else 0
        }
        val totalActiveFrames = (activePrefix[endFrame + 1] - activePrefix[startFrame])
            .coerceAtLeast(((endFrame - startFrame) * 0.35f).toInt())

        // Compute expected singing frames per line & expected stanza pause frames
        val totalSyllableW = lines.sumOf { it.syllableWeight }.coerceAtLeast(1.0)
        val expectedVoiceFrames = DoubleArray(nLines) { i ->
            ((lines[i].syllableWeight / totalSyllableW) * totalActiveFrames.toDouble())
                .coerceIn(10.0, 200.0) // 0.5s .. 10s of singing per line
        }
        val totalSpanFrames = (endFrame - startFrame).coerceAtLeast(nLines * 8)
        val avgGapFrames = ((totalSpanFrames - totalActiveFrames).toDouble() /
            max(1, lines.count { it.precededByStanzaBreak } + 1)).coerceIn(8.0, 120.0)

        // Precompute frame emission score: rewards phrase starts + vocal onset + sustained singing ahead
        val emission = FloatArray(m)
        for (g in 0 until m) {
            val fr = gridFrames[g]
            val localOnset = max(env.vocalOnset[fr], if (fr + 1 < nFrames) env.vocalOnset[fr + 1] else 0f)
            val localPresence = env.vocalPresence[fr]
            // Look ahead 400ms (8 frames) to verify singing continues after this start frame
            val lookEnd = min(nFrames, fr + 8)
            val aheadVoiceFrac = (activePrefix[lookEnd] - activePrefix[fr]).toFloat() / (lookEnd - fr).coerceAtLeast(1)
            // Phrase rising edge bonus (within ±150ms)
            var isPhraseEdge = false
            for (k in max(0, fr - 2)..min(nFrames - 1, fr + 2)) {
                if (env.phraseStart[k]) {
                    isPhraseEdge = true
                    break
                }
            }
            val silencePenalty = if (!env.vocalActive[fr] && aheadVoiceFrac < 0.35f) -2.4f else 0f
            emission[g] = localOnset * 2.1f +
                (if (isPhraseEdge) 1.7f else 0f) +
                aheadVoiceFrac * 1.3f +
                min(localPresence, 1f) * 0.6f +
                silencePenalty
        }

        // Viterbi DP tables: dp[i][g] = best total score placing line i at grid index g
        val negInf = -1e9f
        val dp = Array(nLines) { FloatArray(m) { negInf } }
        val parent = Array(nLines) { IntArray(m) { -1 } }

        // First line should start near the beginning of detected vocals (within first 20% of grid)
        val firstLineMaxG = min(m - 1, max(8, (m * 0.22f).toInt()))
        for (g in 0..firstLineMaxG) {
            val earlyBias = -abs(g).toFloat() * 0.06f
            dp[0][g] = emission[g] * 1.35f + earlyBias
        }

        // Cumulative weight fraction for soft global drift anchor (prevents runaway drift on long songs)
        val cumWeight = DoubleArray(nLines)
        var cw = 0.0
        for (i in 0 until nLines) {
            if (i > 0 && lines[i].precededByStanzaBreak) cw += 2.5
            cumWeight[i] = cw
            cw += lines[i].syllableWeight
        }
        val totalCw = cw.coerceAtLeast(1.0)

        for (i in 1 until nLines) {
            val prevVoiceExp = expectedVoiceFrames[i - 1]
            val stanzaBonus = if (lines[i].precededByStanzaBreak) avgGapFrames * 0.65 else 0.0
            val pauseBonus = if (lines[i - 1].endsWithPause) 4.0 else 0.0
            val expectedDeltaFrames = (prevVoiceExp + stanzaBonus + pauseBonus).coerceAtLeast(9.0)
            val minDeltaGrid = max(4, (prevVoiceExp * 0.32 / step).toInt())
            val maxDeltaGrid = min(m - 1, max(minDeltaGrid + 12, ((expectedDeltaFrames * 2.8 + (if (lines[i].precededByStanzaBreak) 140.0 else 30.0)) / step).toInt()))

            val expectedGlobalFrac = (cumWeight[i] / totalCw).toFloat()
            val expectedGlobalG = expectedGlobalFrac * (m - 1)

            for (g in i until m) {
                val curFrame = gridFrames[g]
                val pLo = max(i - 1, g - maxDeltaGrid)
                val pHi = min(g - minDeltaGrid, g - 1)
                if (pLo > pHi) continue

                var bestVal = negInf
                var bestP = -1
                val driftPenalty = -abs(g - expectedGlobalG) / max(12f, m * 0.22f) * 1.15f

                for (p in pLo..pHi) {
                    val prevScore = dp[i - 1][p]
                    if (prevScore <= negInf * 0.5f) continue

                    val prevFrame = gridFrames[p]
                    val actualDeltaFrames = (curFrame - prevFrame).toDouble()
                    val voicedInSpan = (activePrefix[curFrame] - activePrefix[prevFrame]).toDouble()

                    // How well does the actual amount of vocal activity between prevFrame..curFrame
                    // match line (i-1)'s expected singing duration?
                    val voiceRatio = (voicedInSpan / prevVoiceExp.coerceAtLeast(6.0)).coerceIn(0.1, 4.0)
                    val voiceMatchScore = -abs(ln(voiceRatio)).toFloat() * 2.35f

                    // Tempo pacing penalty (relaxed across stanza breaks so instrumental solos fit naturally!)
                    val timeRatio = (actualDeltaFrames / expectedDeltaFrames).coerceIn(0.15, 5.0)
                    val timeWeight = if (lines[i].precededByStanzaBreak) 0.55f else 1.25f
                    val timeMatchScore = -abs(ln(timeRatio)).toFloat() * timeWeight

                    // Reward aligning stanza breaks across real instrumental silence gaps
                    val silenceFrames = (actualDeltaFrames - voicedInSpan).coerceAtLeast(0.0)
                    val stanzaAlignmentBonus = if (lines[i].precededByStanzaBreak && silenceFrames >= 10.0) {
                        min(1.6f, (silenceFrames / 20.0).toFloat())
                    } else 0f

                    val cand = prevScore + voiceMatchScore + timeMatchScore + stanzaAlignmentBonus
                    if (cand > bestVal) {
                        bestVal = cand
                        bestP = p
                    }
                }

                if (bestP >= 0) {
                    dp[i][g] = bestVal + emission[g] + driftPenalty
                    parent[i][g] = bestP
                }
            }
        }

        // Backtrack from best ending grid point (prefer ending within last 30% of vocal span)
        val lastLineMinG = max(nLines - 1, (m * 0.65f).toInt())
        var bestLastG = -1
        var bestLastScore = negInf
        for (g in lastLineMinG until m) {
            if (dp[nLines - 1][g] > bestLastScore) {
                bestLastScore = dp[nLines - 1][g]
                bestLastG = g
            }
        }
        if (bestLastG < 0) {
            for (g in (nLines - 1) until m) {
                if (dp[nLines - 1][g] > bestLastScore) {
                    bestLastScore = dp[nLines - 1][g]
                    bestLastG = g
                }
            }
        }
        if (bestLastG < 0) {
            return estimateLinesBySyllables(lines, durationMs)
        }

        val chosenGrid = IntArray(nLines)
        var curG = bestLastG
        for (i in nLines - 1 downTo 0) {
            chosenGrid[i] = curG
            curG = parent[i][curG]
            if (i > 0 && curG < 0) {
                return estimateLinesBySyllables(lines, durationMs)
            }
        }

        // Refine each chosen frame within ±200ms (4 frames) to sharpest local vocal onset
        val timestamps = LongArray(nLines)
        for (i in 0 until nLines) {
            val baseFr = gridFrames[chosenGrid[i]]
            val rLo = max(startFrame, baseFr - 4)
            val rHi = min(endFrame, baseFr + 4)
            var bestFr = baseFr
            var bestLocal = -1f
            for (fr in rLo..rHi) {
                val score = env.vocalOnset[fr] + (if (env.phraseStart[fr]) 0.45f else 0f) - abs(fr - baseFr) * 0.06f
                if (score > bestLocal) {
                    bestLocal = score
                    bestFr = fr
                }
            }
            timestamps[i] = (bestFr.toLong() * env.frameMs).coerceIn(0L, durationMs - 400L)
        }

        enforceMonotonic(timestamps, durationMs)
        return formatLrc(lines, timestamps)
    }

    private fun estimateLinesBySyllables(
        lines: List<ParsedPlainLine>,
        trackDurationMs: Long
    ): String {
        val durationMs = trackDurationMs.coerceAtLeast(15_000L)
        val introMs = (durationMs * 0.07).toLong().coerceIn(2_000L, 14_000L)
        val outroMs = (durationMs * 0.93).toLong().coerceAtLeast(introMs + 5_000L)
        val out = LongArray(lines.size)
        distributeRange(lines, out, 0, lines.lastIndex, introMs, outroMs)
        enforceMonotonic(out, durationMs)
        return formatLrc(lines, out)
    }

    private fun enforceMonotonic(times: LongArray, durationMs: Long) {
        if (times.isEmpty()) return
        val maxTime = (durationMs - 300L).coerceAtLeast(500L)
        times[0] = times[0].coerceIn(0L, maxTime)
        for (i in 1 until times.size) {
            val minAllowed = times[i - 1] + 350L
            times[i] = max(times[i], minAllowed).coerceAtMost(maxTime)
        }
    }

    private fun formatLrc(lines: List<ParsedPlainLine>, times: LongArray): String {
        val sb = StringBuilder()
        for (i in lines.indices) {
            sb.append(LyricsStorageManager.formatLrcTimestamp(times[i]))
                .append(" ")
                .append(lines[i].text)
            if (i < lines.lastIndex) sb.append("\n")
        }
        return sb.toString()
    }
}

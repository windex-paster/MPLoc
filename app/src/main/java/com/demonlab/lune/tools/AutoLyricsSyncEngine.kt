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
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlin.math.abs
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
 * Automatic lyrics synchronization engine:
 * 1. Tries to match or transfer timestamps from online synced LRC databases (LRCLIB / Yandex Music).
 * 2. Decodes local audio via MediaExtractor + MediaCodec into a 50ms vocal-band (300-3400 Hz)
 *    energy & onset envelope, aligning plain lyrics lines by syllable weight + stanza gaps + vocal onsets.
 * 3. Falls back to syllable-weighted estimation if audio decoding is unavailable.
 */
object AutoLyricsSyncEngine {

    private const val TAG = "AutoLyricsSyncEngine"
    private const val FRAME_MS = 50
    private const val MAX_DECODE_WALL_MS = 12_000L
    private const val MAX_TRACK_ANALYSIS_MS = 12 * 60 * 1000L

    private val SECTION_HEADER_REGEX = Regex(
        "^\\s*\\[(?:verse|chorus|bridge|intro|outro|pre-?chorus|post-?chorus|hook|refrain|instrumental|solo|interlude|куплет|припев|бридж|интро|аутро|проигрыш|переход|вступление|финал|часть)[^\\]]*]\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val METADATA_TAG_REGEX = Regex(
        "^\\s*\\[(?:ti|ar|al|by|offset|length|re|ve|source):.*]\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val VOWELS = setOf(
        'a', 'e', 'i', 'o', 'u', 'y',
        'а', 'е', 'ё', 'и', 'о', 'у', 'ы', 'э', 'ю', 'я',
        'і', 'ї', 'є', 'á', 'é', 'í', 'ó', 'ú', 'ä', 'ö', 'ü'
    )
    private val NON_WORD_REGEX = Regex("[^\\p{L}\\p{Nd}\\s]")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    private data class ParsedPlainLine(
        val text: String,
        val precededByStanzaBreak: Boolean,
        val syllableWeight: Double
    )

    private data class AudioEnvelope(
        val frameMs: Int,
        val totalRms: FloatArray,
        val vocalRms: FloatArray,
        val vocalOnset: FloatArray,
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

        // Stage 1: Try online synced LRC lookup (exact or transfer timestamps onto user's text)
        if (allowOnlineLookup) {
            onProgress(R.string.auto_sync_searching_online, 0.12f)
            val online = runCatching { OnlineLyricsFetcher.fetchLyrics(song) }.getOrNull()
            if (online != null && online.isSynced && online.lyrics.isNotBlank()) {
                if (parsedLines.isEmpty()) {
                    onProgress(R.string.auto_sync_aligning_lines, 1f)
                    return@withContext AutoSyncResult(
                        lrc = online.lyrics,
                        method = AutoSyncMethod.ONLINE_MATCH,
                        sourceName = online.source
                    )
                }
                val transferred = tryTransferOnlineTimestamps(parsedLines, online.lyrics, song.duration)
                if (transferred != null) {
                    onProgress(R.string.auto_sync_aligning_lines, 1f)
                    return@withContext AutoSyncResult(
                        lrc = transferred,
                        method = AutoSyncMethod.ONLINE_MATCH,
                        sourceName = online.source
                    )
                }
            }
        }

        if (parsedLines.isEmpty()) return@withContext null

        coroutineContext.ensureActive()

        // Stage 2: On-device vocal-band audio analysis
        onProgress(R.string.auto_sync_analyzing_audio, 0.28f)
        val envelope = runCatching {
            extractAudioEnvelope(context, song) { decodeFrac ->
                onProgress(R.string.auto_sync_analyzing_audio, 0.28f + decodeFrac * 0.56f)
            }
        }.onFailure {
            Log.w(TAG, "Audio envelope extraction failed: ${it.message}")
        }.getOrNull()

        coroutineContext.ensureActive()
        onProgress(R.string.auto_sync_aligning_lines, 0.88f)

        val lrc: String
        val method: AutoSyncMethod
        if (envelope != null && envelope.vocalRms.size >= 20) {
            lrc = alignLinesToAudioEnvelope(parsedLines, envelope, song.duration)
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
            .filterNot { METADATA_TAG_REGEX.matches(it) }
            .joinToString("\n") { line ->
                TIME_TAG_PATTERN.matcher(line).replaceAll("").trim()
            }
    }

    private fun parsePlainLines(plain: String): List<ParsedPlainLine> {
        val result = mutableListOf<ParsedPlainLine>()
        var pendingBreak = false
        for (rawLine in plain.lines()) {
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) {
                if (result.isNotEmpty()) pendingBreak = true
                continue
            }
            if (SECTION_HEADER_REGEX.matches(trimmed)) {
                if (result.isNotEmpty()) pendingBreak = true
                continue
            }
            val weight = computeLineWeight(trimmed)
            result.add(
                ParsedPlainLine(
                    text = trimmed,
                    precededByStanzaBreak = pendingBreak,
                    syllableWeight = weight
                )
            )
            pendingBreak = false
        }
        return result
    }

    private fun computeLineWeight(line: String): Double {
        val lower = line.lowercase()
        var syllables = 0
        var prevWasVowel = false
        for (ch in lower) {
            val isVowel = ch in VOWELS
            if (isVowel && !prevWasVowel) {
                syllables++
            }
            prevWasVowel = isVowel
        }
        if (syllables == 0) {
            syllables = (lower.count { it.isLetterOrDigit() } / 3).coerceAtLeast(2)
        }
        var punctuationPause = 0.0
        for (ch in line) {
            when (ch) {
                ',' -> punctuationPause += 0.35
                '.', '!', '?', ';' -> punctuationPause += 0.65
                '—', '-' -> punctuationPause += 0.30
            }
        }
        // Small base weight so very short lines ("Oh", "Yeah") still get breathing room
        return 1.35 + syllables.toDouble() + punctuationPause.coerceAtMost(2.5)
    }

    private fun normalizeLineTokens(line: String): Set<String> {
        return line.lowercase()
            .replace(NON_WORD_REGEX, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .trim()
            .split(" ")
            .filter { it.length >= 2 }
            .toSet()
    }

    private fun tokenSimilarity(a: Set<String>, b: Set<String>): Float {
        if (a.isEmpty() || b.isEmpty()) return 0f
        var common = 0
        for (tok in a) {
            if (tok in b) common++
        }
        return (2f * common) / (a.size + b.size).toFloat()
    }

    private fun tryTransferOnlineTimestamps(
        userLines: List<ParsedPlainLine>,
        onlineSyncedLrc: String,
        trackDurationMs: Long
    ): String? {
        val onlineParsed = parseLyrics(onlineSyncedLrc).filter { it.text.isNotBlank() }
        if (onlineParsed.size < 3) return null

        val userTokens = userLines.map { normalizeLineTokens(it.text) }
        val onlineTokens = onlineParsed.map { normalizeLineTokens(it.text) }

        // Greedy monotonic matching with a sliding lookahead window
        val matchedTimes = arrayOfNulls<Long>(userLines.size)
        var onlineCursor = 0
        var matchedCount = 0

        for (uIdx in userLines.indices) {
            val uTok = userTokens[uIdx]
            if (uTok.isEmpty()) continue
            val searchEnd = min(onlineParsed.size, onlineCursor + 12)
            var bestJ = -1
            var bestSim = 0.42f
            for (j in onlineCursor until searchEnd) {
                val sim = tokenSimilarity(uTok, onlineTokens[j])
                if (sim > bestSim) {
                    bestSim = sim
                    bestJ = j
                }
            }
            if (bestJ >= 0) {
                matchedTimes[uIdx] = onlineParsed[bestJ].timeMs
                onlineCursor = bestJ + 1
                matchedCount++
            }
        }

        val matchRatio = matchedCount.toFloat() / userLines.size.toFloat()
        if (matchRatio < 0.42f || matchedCount < 3) return null

        // Fill unmatched user lines by interpolating between matched anchors using syllable weight
        val duration = max(trackDurationMs, (onlineParsed.lastOrNull()?.timeMs ?: 0L) + 4000L)
        val finalTimes = LongArray(userLines.size)
        val anchorIndices = matchedTimes.indices.filter { matchedTimes[it] != null }

        for (k in anchorIndices.indices) {
            val idx = anchorIndices[k]
            finalTimes[idx] = matchedTimes[idx]!!
        }

        // Before first anchor
        val firstAnchor = anchorIndices.first()
        if (firstAnchor > 0) {
            val endT = finalTimes[firstAnchor]
            val startT = max(0L, endT - firstAnchor * 2800L)
            distributeRange(userLines, finalTimes, 0, firstAnchor - 1, startT, endT)
        }

        // Between anchors
        for (k in 0 until anchorIndices.size - 1) {
            val a = anchorIndices[k]
            val b = anchorIndices[k + 1]
            if (b - a > 1) {
                distributeRange(userLines, finalTimes, a + 1, b - 1, finalTimes[a] + 400L, finalTimes[b])
            }
        }

        // After last anchor
        val lastAnchor = anchorIndices.last()
        if (lastAnchor < userLines.lastIndex) {
            val startT = finalTimes[lastAnchor] + 500L
            val remainingCount = userLines.lastIndex - lastAnchor
            val endT = min(duration - 500L, startT + remainingCount * 3200L).coerceAtLeast(startT + remainingCount * 500L)
            distributeRange(userLines, finalTimes, lastAnchor + 1, userLines.lastIndex, startT, endT)
        }

        enforceMonotonic(finalTimes, duration)
        return formatLrc(userLines, finalTimes)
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
            totalW += lines[i].syllableWeight + if (i > fromIdx && lines[i].precededByStanzaBreak) 1.8 else 0.0
        }
        var acc = 0.0
        for (i in fromIdx..toIdx) {
            if (i > fromIdx && lines[i].precededByStanzaBreak) acc += 1.8
            outTimes[i] = startMs + ((acc / totalW.coerceAtLeast(1.0)) * span).toLong()
            acc += lines[i].syllableWeight
        }
    }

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

            // First-order IIR vocal bandpass (300 Hz HPF + 3400 Hz LPF)
            fun computeAlphaHp(sr: Int): Float {
                val rc = (1.0 / (2.0 * PI * 300.0)).toFloat()
                val dt = 1f / sr.coerceAtLeast(8000).toFloat()
                return rc / (rc + dt)
            }
            fun computeAlphaLp(sr: Int): Float {
                val rc = (1.0 / (2.0 * PI * 3400.0)).toFloat()
                val dt = 1f / sr.coerceAtLeast(8000).toFloat()
                return dt / (rc + dt)
            }

            var alphaHp = computeAlphaHp(sampleRate)
            var alphaLp = computeAlphaLp(sampleRate)
            var prevRaw = 0f
            var prevHp = 0f
            var prevLp = 0f

            var samplesPerFrame = (sampleRate * FRAME_MS / 1000).coerceAtLeast(64)
            var frameSamples = 0
            var frameTotalSq = 0.0
            var frameVocalSq = 0.0

            val totalList = ArrayList<Float>((expectedDurationMs / FRAME_MS).toInt().coerceIn(64, 16000))
            val vocalList = ArrayList<Float>((expectedDurationMs / FRAME_MS).toInt().coerceIn(64, 16000))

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
                                val pts = extractor.sampleTime
                                codec.queueInputBuffer(inIndex, 0, sampleSize, pts, 0)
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
                                var mono = 0f
                                for (ch in 0 until step) {
                                    mono += shortBuf.get(idx + ch).toFloat()
                                }
                                mono /= (step * 32768f)

                                // Vocal bandpass IIR
                                val hp = alphaHp * (prevHp + mono - prevRaw)
                                prevRaw = mono
                                prevHp = hp
                                val lp = prevLp + alphaLp * (hp - prevLp)
                                prevLp = lp

                                frameTotalSq += (mono * mono).toDouble()
                                frameVocalSq += (lp * lp).toDouble()
                                frameSamples++

                                if (frameSamples >= samplesPerFrame) {
                                    totalList.add(sqrt(frameTotalSq / frameSamples).toFloat())
                                    vocalList.add(sqrt(frameVocalSq / frameSamples).toFloat())
                                    frameSamples = 0
                                    frameTotalSq = 0.0
                                    frameVocalSq = 0.0
                                }
                                idx += step
                            }
                        }
                        codec.releaseOutputBuffer(outIndex, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            sawOutputEos = true
                        }
                        val decodedMs = totalList.size.toLong() * FRAME_MS
                        if (decodedMs - lastProgressMs >= 2000L) {
                            lastProgressMs = decodedMs
                            onDecodeProgress((decodedMs.toFloat() / expectedDurationMs.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            alphaHp = computeAlphaHp(sampleRate)
                            alphaLp = computeAlphaLp(sampleRate)
                            samplesPerFrame = (sampleRate * FRAME_MS / 1000).coerceAtLeast(64)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                    }
                }
            }

            if (frameSamples > samplesPerFrame / 3) {
                totalList.add(sqrt(frameTotalSq / frameSamples).toFloat())
                vocalList.add(sqrt(frameVocalSq / frameSamples).toFloat())
            }

            if (totalList.size < 20) return null

            val totalArr = totalList.toFloatArray()
            val vocalArr = vocalList.toFloatArray()
            val onsetArr = FloatArray(vocalArr.size)
            for (i in 1 until vocalArr.size) {
                val prevAvg = if (i >= 3) {
                    (vocalArr[i - 1] + vocalArr[i - 2] + vocalArr[i - 3]) / 3f
                } else {
                    vocalArr[i - 1]
                }
                onsetArr[i] = max(0f, vocalArr[i] - prevAvg)
            }

            return AudioEnvelope(
                frameMs = FRAME_MS,
                totalRms = totalArr,
                vocalRms = vocalArr,
                vocalOnset = onsetArr,
                durationMs = max(expectedDurationMs, totalArr.size.toLong() * FRAME_MS)
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun alignLinesToAudioEnvelope(
        lines: List<ParsedPlainLine>,
        env: AudioEnvelope,
        trackDurationMs: Long
    ): String {
        val nFrames = env.vocalRms.size
        val durationMs = max(trackDurationMs, env.durationMs).coerceAtLeast(5000L)

        // Smooth vocal RMS with a 5-frame (~250ms) moving average to suppress single-hit percussion spikes
        val smoothVocal = FloatArray(nFrames)
        for (i in 0 until nFrames) {
            var sum = 0f
            var cnt = 0
            for (k in max(0, i - 2)..min(nFrames - 1, i + 2)) {
                sum += env.vocalRms[k]
                cnt++
            }
            smoothVocal[i] = if (cnt > 0) sum / cnt else env.vocalRms[i]
        }

        // Compute dynamic vocal activity threshold from 65th percentile of vocal RMS
        val sortedVocal = smoothVocal.copyOf().also { it.sort() }
        val p20 = sortedVocal[(nFrames * 0.20f).toInt().coerceIn(0, nFrames - 1)]
        val p75 = sortedVocal[(nFrames * 0.75f).toInt().coerceIn(0, nFrames - 1)]
        val p92 = sortedVocal[(nFrames * 0.92f).toInt().coerceIn(0, nFrames - 1)]
        val vocalFloor = (p20 + (p75 - p20) * 0.35f).coerceAtLeast(0.004f)
        val peakRef = p92.coerceAtLeast(vocalFloor * 1.5f)

        // Detect first sustained vocal activity (skip intro silence / low-energy intro)
        val maxIntroFrame = (nFrames * 0.28f).toInt().coerceAtLeast(1)
        var startFrame = 0
        for (i in 0 until maxIntroFrame) {
            var activeInWindow = 0
            val wEnd = min(nFrames, i + 8) // 400ms window
            for (j in i until wEnd) {
                if (smoothVocal[j] >= vocalFloor) activeInWindow++
            }
            if (activeInWindow >= 5) {
                startFrame = max(0, i - 1)
                break
            }
        }

        // Detect last sustained vocal activity (skip trailing outro/silence)
        val minOutroFrame = (nFrames * 0.72f).toInt().coerceIn(startFrame + 10, nFrames - 1)
        var endFrame = nFrames - 1
        for (i in nFrames - 1 downTo minOutroFrame) {
            var activeInWindow = 0
            val wStart = max(0, i - 8)
            for (j in wStart..i) {
                if (smoothVocal[j] >= vocalFloor) activeInWindow++
            }
            if (activeInWindow >= 4) {
                endFrame = i
                break
            }
        }
        if (endFrame - startFrame < max(20, lines.size * 3)) {
            startFrame = (nFrames * 0.05f).toInt()
            endFrame = (nFrames * 0.94f).toInt().coerceAtLeast(startFrame + 20)
        }

        // Build cumulative vocal-energy curve across [startFrame..endFrame]
        // Instrumental breaks have lower vocal weight -> lyrics stretch naturally across breaks!
        val spanFrames = endFrame - startFrame + 1
        val cumEnergy = DoubleArray(spanFrames)
        var running = 0.0
        for (i in 0 until spanFrames) {
            val v = smoothVocal[startFrame + i]
            val normV = ((v - vocalFloor * 0.55f) / (peakRef - vocalFloor * 0.55f).coerceAtLeast(0.001f))
                .coerceIn(0f, 1.35f)
            // Keep a small baseline (0.14) so even quiet whispered sections advance steadily
            val frameWeight = 0.14 + normV.toDouble() * 0.86
            running += frameWeight
            cumEnergy[i] = running
        }
        val totalEnergy = running.coerceAtLeast(1.0)

        // Compute cumulative syllable + stanza gap weights
        val stanzaGapWeight = 2.6
        val lineStartWeights = DoubleArray(lines.size)
        var accW = 0.0
        for (i in lines.indices) {
            if (i > 0 && lines[i].precededByStanzaBreak) {
                accW += stanzaGapWeight
            }
            lineStartWeights[i] = accW
            accW += lines[i].syllableWeight
        }
        val totalWeight = accW.coerceAtLeast(1.0)

        // Map each line start onto the cumulative vocal-energy timeline, then snap to nearby vocal onset
        val timestamps = LongArray(lines.size)
        val snapRadiusFrames = (650 / env.frameMs).coerceAtLeast(4)

        for (i in lines.indices) {
            val targetEnergy = (lineStartWeights[i] / totalWeight) * totalEnergy
            // Binary search frame matching targetEnergy
            var lo = 0
            var hi = spanFrames - 1
            while (lo < hi) {
                val mid = (lo + hi) ushr 1
                if (cumEnergy[mid] < targetEnergy) lo = mid + 1 else hi = mid
            }
            val predictedFrame = startFrame + lo

            // Snap softly toward strongest vocal onset within ±650ms
            val sLo = max(startFrame, predictedFrame - snapRadiusFrames)
            val sHi = min(endFrame, predictedFrame + snapRadiusFrames)
            var bestFrame = predictedFrame
            var bestScore = -1f
            for (f in sLo..sHi) {
                val distPenalty = 1f - (abs(f - predictedFrame).toFloat() / (snapRadiusFrames + 1f)) * 0.45f
                val onsetScore = env.vocalOnset[f] * distPenalty
                if (onsetScore > bestScore) {
                    bestScore = onsetScore
                    bestFrame = f
                }
            }

            val blendedFrame = if (bestScore > vocalFloor * 0.12f) {
                (predictedFrame * 0.35f + bestFrame * 0.65f).toInt()
            } else {
                predictedFrame
            }
            timestamps[i] = (blendedFrame.toLong() * env.frameMs).coerceIn(0L, durationMs - 400L)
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

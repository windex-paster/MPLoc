package com.demonlab.lune.ui.components

import androidx.annotation.StringRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.demonlab.lune.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

object ProgressBarStyle {
    const val WAVE = 0
    const val LINE = 1
    const val CAPSULE = 2
    const val WAVEFORM = 3
    const val GLOW = 4
    const val SEGMENTED = 5

    val ALL = listOf(WAVE, LINE, CAPSULE, WAVEFORM, GLOW, SEGMENTED)

    @StringRes
    fun nameRes(style: Int): Int = when (style) {
        WAVE -> R.string.progress_bar_wave
        LINE -> R.string.progress_bar_line
        CAPSULE -> R.string.progress_bar_capsule
        WAVEFORM -> R.string.progress_bar_waveform
        GLOW -> R.string.progress_bar_glow
        SEGMENTED -> R.string.progress_bar_segmented
        else -> R.string.progress_bar_line
    }
}

/**
 * Pixel-perfect, single-Canvas track seekbar supporting 6 distinct visual styles.
 * Track and thumb share the exact same coordinate center (`size.height / 2f`) and
 * horizontal travel bounds, eliminating M3 Slider vertical/horizontal misalignment.
 * Consumes horizontal scrub gestures on [PointerEventPass.Initial] so scrubbing never
 * conflicts with surrounding [HorizontalPager] tab swipes.
 */
@Composable
fun TrackProgressBar(
    progress: Float,
    onProgressChange: (Float) -> Unit,
    style: Int,
    isPlaying: Boolean,
    activeColor: Color,
    trackColor: Color,
    modifier: Modifier = Modifier,
    songSeed: Long = 0L,
    interactive: Boolean = true,
    compact: Boolean = false,
    barHeight: Dp = if (compact) 22.dp else 32.dp
) {
    val clampedExternal = progress.coerceIn(0f, 1f)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(clampedExternal) }
    val displayProgress = if (isDragging) dragFraction else clampedExternal

    val latestOnChange by rememberUpdatedState(onProgressChange)
    val latestInteractive by rememberUpdatedState(interactive)

    // Smooth press/drag expansion factor (0f idle -> 1f actively scrubbing)
    val dragBoost by animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = spring(
            dampingRatio = 0.72f,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "seekbarDragBoost"
    )

    // Smooth wave amplitude animation (animates flat on pause, flows when playing)
    val waveAmplitude by animateFloatAsState(
        targetValue = if (style == ProgressBarStyle.WAVE && isPlaying) 1f else 0f,
        animationSpec = tween(durationMillis = 360),
        label = "seekbarWaveAmp"
    )

    val wavePhase = if (style == ProgressBarStyle.WAVE && (isPlaying || waveAmplitude > 0.01f)) {
        val infiniteTransition = rememberInfiniteTransition(label = "seekbarWavePhase")
        val phase by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "seekbarWavePhaseVal"
        )
        phase
    } else {
        0f
    }

    // Deterministic organic waveform bar heights seeded by song ID
    val waveformBars = remember(songSeed, compact) {
        val count = if (compact) 24 else 42
        FloatArray(count) { idx ->
            val t = idx.toFloat() / (count - 1).coerceAtLeast(1)
            val env = sin(t * PI).toFloat().coerceIn(0.28f, 1f)
            val h1 = ((songSeed * 31L + idx * 17L) xor (idx * 97L + 13L))
            val pseudo = ((h1 and 0x7FFFFFFFL) % 1000L) / 1000f
            val wave = (0.5f + 0.5f * sin(idx * 0.65f + (songSeed % 17L) * 0.4f))
            (0.22f + (0.45f * pseudo + 0.33f * wave) * env).coerceIn(0.20f, 1.0f)
        }
    }

    val gestureModifier = if (interactive) {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial
                )
                if (!latestInteractive) return@awaitEachGesture

                val widthPx = size.width.toFloat().coerceAtLeast(1f)
                val padPx = 8.dp.toPx()
                val usableW = (widthPx - padPx * 2f).coerceAtLeast(1f)
                fun fractionForX(x: Float): Float = ((x - padPx) / usableW).coerceIn(0f, 1f)

                val pointerId = down.id
                val startPos = down.position
                var captured = false

                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) {
                            if (!captured) {
                                // Clean single tap on bar -> seek directly
                                val tapped = fractionForX(change.position.x)
                                dragFraction = tapped
                                latestOnChange(tapped)
                                change.consume()
                            } else {
                                change.consume()
                            }
                            break
                        }

                        val dx = change.position.x - startPos.x
                        val dy = change.position.y - startPos.y
                        if (!captured) {
                            if (abs(dx) > 4f && abs(dx) >= abs(dy) * 0.7f) {
                                captured = true
                                isDragging = true
                                change.consume()
                                val frac = fractionForX(change.position.x)
                                dragFraction = frac
                                latestOnChange(frac)
                            } else if (abs(dy) > viewConfiguration.touchSlop * 1.4f && abs(dy) > abs(dx) * 1.5f) {
                                // Vertical drag (e.g. pull down to dismiss player) -> yield
                                break
                            }
                        } else {
                            change.consume()
                            val frac = fractionForX(change.position.x)
                            dragFraction = frac
                            latestOnChange(frac)
                        }
                    }
                } finally {
                    isDragging = false
                }
            }
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
            .then(gestureModifier),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight)
        ) {
            val centerY = size.height / 2f
            val padX = when (style) {
                ProgressBarStyle.CAPSULE, ProgressBarStyle.WAVEFORM, ProgressBarStyle.SEGMENTED ->
                    if (compact) 2.dp.toPx() else 3.dp.toPx()
                else -> if (compact) 5.dp.toPx() else 7.dp.toPx()
            }
            val startX = padX
            val endX = (size.width - padX).coerceAtLeast(startX + 1f)
            val totalWidth = endX - startX
            val activeX = startX + totalWidth * displayProgress

            when (style) {
                ProgressBarStyle.WAVE -> {
                    val strokePx = (if (compact) 2.8.dp else 3.4.dp).toPx()
                    val thumbW = (if (compact) 3.dp else 4.dp).toPx() + dragBoost * 1.5.dp.toPx()
                    val thumbH = (if (compact) 11.dp else 15.dp).toPx() + dragBoost * 3.dp.toPx()
                    val gap = if (compact) 4.dp.toPx() else 6.dp.toPx()

                    // Inactive straight track on the right
                    val trackStart = (activeX + gap).coerceAtMost(endX)
                    if (trackStart < endX) {
                        drawLine(
                            color = trackColor,
                            start = Offset(trackStart, centerY),
                            end = Offset(endX, centerY),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }

                    // Active wavy (or smooth flat when paused) line on the left
                    val waveEnd = (activeX - gap * 0.5f).coerceAtLeast(startX)
                    if (waveEnd > startX + 0.5f) {
                        val ampPx = (if (compact) 2.6.dp else 3.4.dp).toPx() * waveAmplitude
                        val wavelength = (if (compact) 16.dp else 22.dp).toPx()
                        if (ampPx < 0.25f) {
                            drawLine(
                                color = activeColor,
                                start = Offset(startX, centerY),
                                end = Offset(waveEnd, centerY),
                                strokeWidth = strokePx,
                                cap = StrokeCap.Round
                            )
                        } else {
                            val path = Path()
                            val step = 2.5f
                            var x = startX
                            var first = true
                            val fadeZone = (if (compact) 10.dp else 14.dp).toPx()
                            while (x <= waveEnd) {
                                val distFromStart = (x - startX).coerceAtLeast(0f)
                                val distFromEnd = (waveEnd - x).coerceAtLeast(0f)
                                val edgeAtten = (minOf(distFromStart, distFromEnd) / fadeZone).coerceIn(0f, 1f)
                                val angle = ((x - startX) / wavelength) * (2.0 * PI).toFloat() - wavePhase
                                val y = centerY + sin(angle) * ampPx * edgeAtten
                                if (first) {
                                    path.moveTo(x, y)
                                    first = false
                                } else {
                                    path.lineTo(x, y)
                                }
                                x += step
                            }
                            path.lineTo(waveEnd, centerY)
                            drawPath(
                                path = path,
                                color = activeColor,
                                style = Stroke(
                                    width = strokePx,
                                    cap = StrokeCap.Round,
                                    join = StrokeJoin.Round
                                )
                            )
                        }
                    }

                    // Centered vertical pill thumb
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(activeX - thumbW / 2f, centerY - thumbH / 2f),
                        size = Size(thumbW, thumbH),
                        cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f)
                    )
                }

                ProgressBarStyle.CAPSULE -> {
                    val baseH = (if (compact) 5.5.dp else 7.dp).toPx()
                    val h = baseH + dragBoost * (if (compact) 2.dp else 4.dp).toPx()
                    val corner = CornerRadius(h / 2f, h / 2f)

                    drawRoundRect(
                        color = trackColor,
                        topLeft = Offset(startX, centerY - h / 2f),
                        size = Size(totalWidth, h),
                        cornerRadius = corner
                    )
                    val filledW = (activeX - startX).coerceAtLeast(if (displayProgress > 0f) h else 0f).coerceAtMost(totalWidth)
                    if (filledW > 0.5f) {
                        drawRoundRect(
                            color = activeColor,
                            topLeft = Offset(startX, centerY - h / 2f),
                            size = Size(filledW, h),
                            cornerRadius = corner
                        )
                    }
                }

                ProgressBarStyle.WAVEFORM -> {
                    val count = waveformBars.size
                    val slotW = totalWidth / count
                    val barW = (slotW * 0.56f).coerceIn(2.dp.toPx(), 4.5.dp.toPx())
                    val maxBarH = (if (compact) 15.dp else 24.dp).toPx()
                    val minBarH = (if (compact) 3.dp else 4.dp).toPx()

                    for (i in 0 until count) {
                        val barCenterX = startX + slotW * (i + 0.5f)
                        val barFrac = i.toFloat() / (count - 1).coerceAtLeast(1)
                        val isPlayed = barFrac <= displayProgress
                        val nearPlayhead = (1f - (abs(barFrac - displayProgress) * 14f).coerceIn(0f, 1f)) * dragBoost
                        val h = (minBarH + (maxBarH - minBarH) * waveformBars[i] * (1f + nearPlayhead * 0.18f))
                            .coerceAtMost(size.height - 2f)
                        drawRoundRect(
                            color = if (isPlayed) activeColor else trackColor,
                            topLeft = Offset(barCenterX - barW / 2f, centerY - h / 2f),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }

                    // Crisp centered playhead pill
                    val headW = (if (compact) 2.2.dp else 2.8.dp).toPx()
                    val headH = (if (compact) 16.dp else 24.dp).toPx()
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(activeX - headW / 2f, centerY - headH / 2f),
                        size = Size(headW, headH),
                        cornerRadius = CornerRadius(headW / 2f, headW / 2f)
                    )
                }

                ProgressBarStyle.GLOW -> {
                    val strokePx = (if (compact) 3.dp else 3.8.dp).toPx()
                    val thumbRadius = (if (compact) 4.5.dp else 6.dp).toPx() + dragBoost * 2.dp.toPx()

                    // Inactive track
                    drawLine(
                        color = trackColor,
                        start = Offset(startX, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )

                    if (activeX > startX + 0.5f) {
                        // Multi-pass soft outer glow halo along active bar
                        drawLine(
                            color = activeColor.copy(alpha = 0.14f + dragBoost * 0.08f),
                            start = Offset(startX, centerY),
                            end = Offset(activeX, centerY),
                            strokeWidth = strokePx * 3.8f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = activeColor.copy(alpha = 0.28f + dragBoost * 0.10f),
                            start = Offset(startX, centerY),
                            end = Offset(activeX, centerY),
                            strokeWidth = strokePx * 2.1f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = activeColor,
                            start = Offset(startX, centerY),
                            end = Offset(activeX, centerY),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }

                    // Luminous centered orb thumb
                    drawCircle(
                        color = activeColor.copy(alpha = 0.24f + dragBoost * 0.12f),
                        radius = thumbRadius * 1.75f,
                        center = Offset(activeX, centerY)
                    )
                    drawCircle(
                        color = activeColor,
                        radius = thumbRadius,
                        center = Offset(activeX, centerY)
                    )
                }

                ProgressBarStyle.SEGMENTED -> {
                    val segmentCount = if (compact) 14 else 22
                    val gap = (if (compact) 3.dp else 4.dp).toPx()
                    val segW = ((totalWidth - gap * (segmentCount - 1)) / segmentCount).coerceAtLeast(3f)
                    val segH = (if (compact) 3.5.dp else 4.5.dp).toPx() + dragBoost * 1.5.dp.toPx()
                    val radius = CornerRadius(segH / 2f, segH / 2f)

                    for (i in 0 until segmentCount) {
                        val left = startX + i * (segW + gap)
                        val segCenter = left + segW / 2f
                        val isFilled = segCenter <= activeX
                        drawRoundRect(
                            color = if (isFilled) activeColor else trackColor,
                            topLeft = Offset(left, centerY - segH / 2f),
                            size = Size(segW, segH),
                            cornerRadius = radius
                        )
                    }

                    val thumbW = (if (compact) 3.dp else 4.dp).toPx() + dragBoost * 1.dp.toPx()
                    val thumbH = (if (compact) 11.dp else 15.dp).toPx() + dragBoost * 3.dp.toPx()
                    drawRoundRect(
                        color = activeColor,
                        topLeft = Offset(activeX - thumbW / 2f, centerY - thumbH / 2f),
                        size = Size(thumbW, thumbH),
                        cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f)
                    )
                }

                else -> {
                    // ProgressBarStyle.LINE (Classic sleek straight bar with dead-center thumb)
                    val strokePx = (if (compact) 2.8.dp else 3.5.dp).toPx()
                    val thumbRadius = (if (compact) 4.5.dp else 6.dp).toPx() + dragBoost * 2.dp.toPx()

                    // Full inactive track
                    drawLine(
                        color = trackColor,
                        start = Offset(startX, centerY),
                        end = Offset(endX, centerY),
                        strokeWidth = strokePx,
                        cap = StrokeCap.Round
                    )

                    // Active track
                    if (activeX > startX + 0.5f) {
                        drawLine(
                            color = activeColor,
                            start = Offset(startX, centerY),
                            end = Offset(activeX, centerY),
                            strokeWidth = strokePx,
                            cap = StrokeCap.Round
                        )
                    }

                    // Dead-center circular thumb (exact same centerY as track!)
                    drawCircle(
                        color = activeColor,
                        radius = thumbRadius,
                        center = Offset(activeX, centerY)
                    )
                }
            }
        }
    }
}

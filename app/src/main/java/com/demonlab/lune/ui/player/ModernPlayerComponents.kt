package com.demonlab.lune.ui.player

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Vibrator
import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.demonlab.lune.R
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.tools.toArtwork
import com.demonlab.lune.ui.activities.EqualizerActivity
import com.demonlab.lune.ui.components.SongCoverImage
import com.demonlab.lune.ui.components.VinylRecordAsyncCover
import com.demonlab.lune.ui.lyrics.LyricsEditorSheet
import com.demonlab.lune.ui.lyrics.TIME_TAG_PATTERN
import com.demonlab.lune.ui.lyrics.parseLyrics
import com.demonlab.lune.ui.sheets.AddToPlaylistDialog
import com.demonlab.lune.ui.sheets.AudioDetailsBottomSheet
import com.demonlab.lune.ui.sheets.CustomRepeatDialog
import com.demonlab.lune.ui.sheets.FilterDurationDialog
import com.demonlab.lune.ui.sheets.GoToArtistOrAlbumBottomSheet
import com.demonlab.lune.ui.theme.getControlsPrimaryColor
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.formatDuration
import com.demonlab.lune.ui.utils.songSwipeGestures
import com.demonlab.lune.ui.utils.triggerLightVibration
import com.demonlab.lune.ui.viewmodels.MusicViewModel
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.round

private fun formatRemainingTime(remainingMs: Long): String {
    val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return if (h > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(Locale.US, "%02d:%02d", m, s)
    }
}

private fun formatDurationPickerLabel(
    hours: Int,
    minutes: Int,
    hourShort: String,
    minShort: String
): String {
    return when {
        hours > 0 && minutes > 0 -> "$hours $hourShort $minutes $minShort"
        hours > 0 -> "$hours $hourShort"
        else -> "$minutes $minShort"
    }
}

private fun formatSpeedValue(speed: Float): String {
    val rounded = round(speed * 100f) / 100f
    return when {
        abs(rounded - rounded.toInt()) < 0.005f -> "${rounded.toInt()}×"
        abs(rounded * 10f - round(rounded * 10f)) < 0.01f ->
            String.format(Locale.getDefault(), "%.1f×", rounded)
        else -> String.format(Locale.getDefault(), "%.2f×", rounded)
    }
}

private fun openMediaOutputSwitcher(context: Context) {
    try {
        val outputIntent = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG").apply {
            putExtra("package_name", context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(outputIntent)
        return
    } catch (_: Exception) {}

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        try {
            val panelIntent = Intent(Settings.Panel.ACTION_VOLUME).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(panelIntent)
            return
        } catch (_: Exception) {}
    }

    try {
        val btIntent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(btIntent)
    } catch (_: Exception) {}
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun ModernFullPlayer(
    song: Song,
    isPlaying: Boolean,
    progress: Float,
    onProgressChange: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onMinimize: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onRefreshSongs: (() -> Unit)? = null,
    onSyncFavorite: ((Long, Boolean) -> Unit)? = null,
    coverShape: Int,
    coverScale: Float,
    coverSpin: Boolean,
    coverVinylEffect: Boolean,
    controlsIconStyle: Int,
    isControlsFilled: Boolean,
    useCustomControlsColor: Boolean,
    controlsColorPalette: Int,
    onShowLyrics: () -> Unit,
    onArtistClick: ((String) -> Unit)? = null,
    onAlbumClick: ((String) -> Unit)? = null,
    isPlayerGradientBackgroundEnabled: Boolean = false,
    expansionFraction: Float = 1f,
    miniCoverBounds: Rect? = null,
    onCoverPositioned: ((Rect) -> Unit)? = null
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val playbackManager = remember { PlaybackManager.getInstance(context) }
    val vibrator = remember(context) { context.getSystemService(Vibrator::class.java) }
    val activity = context as? Activity
    val density = LocalDensity.current

    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemDark
    }
    val isAmoled = isDarkTheme && settingsManager.useAmoledPitchBlack
    val hasBlurBackground = settingsManager.isBlurEnabled &&
        (if (isDarkTheme) settingsManager.isBlurDarkMode else settingsManager.isBlurLightMode)
    val isGradientEnabled = isPlayerGradientBackgroundEnabled || settingsManager.isPlayerGradientBackgroundEnabled
    val coverPalette = rememberCoverPalette(song = song, isDarkTheme = isDarkTheme)

    val useDarkVisuals = isDarkTheme || hasBlurBackground
    val baseBg = when {
        isAmoled -> Color.Black
        isDarkTheme -> Color(0xFF0E0E10)
        else -> MaterialTheme.colorScheme.surface
    }
    val cardBg = if (useDarkVisuals) {
        if (hasBlurBackground) Color.Black.copy(alpha = 0.42f) else Color(0xFF1A1A1E)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val cardBorder = if (useDarkVisuals) {
        BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
    }
    val tabTrackBg = if (useDarkVisuals) {
        if (hasBlurBackground) Color.Black.copy(alpha = 0.45f) else Color(0xFF18181C)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val tabSelectedBg = if (useDarkVisuals) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surface
    val textPrimary = if (useDarkVisuals) Color.White else MaterialTheme.colorScheme.onSurface
    val textSecondary = if (useDarkVisuals) Color.White.copy(alpha = 0.65f) else MaterialTheme.colorScheme.onSurfaceVariant
    val activeAccent = if (useCustomControlsColor && controlsColorPalette != 0) {
        getControlsPrimaryColor(useCustomControlsColor, controlsColorPalette)
    } else {
        if (useDarkVisuals) Color(0xFFADC6FF) else MaterialTheme.colorScheme.primary
    }
    val playIconTint = if (activeAccent.luminance() > 0.45f) Color(0xFF101318) else Color.White

    var selectedTab by remember { mutableIntStateOf(0) } // 0=Player, 1=Lyrics, 2=Queue
    var showFilterDurationDialog by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showCustomRepeatDialog by remember { mutableStateOf(false) }
    var showArtistOrAlbumSheet by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showAudioDetailsSheet by remember { mutableStateOf(false) }

    val infiniteSpinTransition = rememberInfiniteTransition(label = "ModernCoverSpin")
    val spinRotation by infiniteSpinTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ModernCoverSpinAnim"
    )

    // Keep system status bar icons readable
    DisposableEffect(useDarkVisuals) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !useDarkVisuals
        }
        onDispose {}
    }

    // Track whether the current song is in any playlist for bookmark highlight
    LaunchedEffect(song.id) {
        playbackManager.checkPlaylistStatus()
    }

    // Subtle slide/fade expansion from bottom
    val bgAlpha = expansionFraction.coerceIn(0f, 1f)
    val slideOffsetY = (1f - bgAlpha) * with(density) { 120.dp.toPx() }
    var dragDownOffset by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = bgAlpha
                translationY = slideOffsetY + dragDownOffset.coerceAtLeast(0f)
            }
            .background(baseBg)
            .pointerInput(selectedTab) {
                if (selectedTab != 0) return@pointerInput
                detectVerticalDragGestures(
                    onDragEnd = {
                        if (dragDownOffset > with(density) { 90.dp.toPx() }) {
                            onMinimize()
                        }
                        dragDownOffset = 0f
                    },
                    onDragCancel = { dragDownOffset = 0f },
                    onVerticalDrag = { change, dragAmount ->
                        if (dragDownOffset + dragAmount > 0f) {
                            change.consume()
                            dragDownOffset = (dragDownOffset + dragAmount).coerceAtLeast(0f)
                        }
                    }
                )
            }
    ) {
        if (hasBlurBackground) {
            Crossfade(
                targetState = song.toArtwork(),
                animationSpec = tween(durationMillis = 350, easing = LinearOutSlowInEasing),
                label = "ModernBlurCrossfade"
            ) { targetSong ->
                val blurRequest = remember(targetSong.id, targetSong.coverUrl) {
                    ImageRequest.Builder(context)
                        .data(targetSong.coverUrl ?: targetSong.uri)
                        .size(200, 200)
                        .fallback(R.drawable.ic_artwork_fallback)
                        .error(R.drawable.ic_artwork_fallback)
                        .build()
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    AsyncImage(
                        model = blurRequest,
                        contentDescription = null,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(65.dp)
                            .alpha(if (isDarkTheme) 0.25f else 0.35f),
                        contentScale = ContentScale.Crop
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = if (isDarkTheme) 0.58f else 0.30f))
                    )
                }
            }
        } else if (isGradientEnabled) {
            PlayerGradientBackground(
                colors = coverPalette,
                hasBlurBackground = false,
                isDarkTheme = isDarkTheme,
                alpha = 0.85f,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.statusBars
                        .union(WindowInsets.displayCutout)
                        .only(WindowInsetsSides.Top)
                )
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp)
        ) {
            // Drag handle indicator
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(textPrimary.copy(alpha = 0.22f))
                )
            }

            // Top bar: Collapse chevron | Tabs (Плеер | Текст | Очередь) | Filter icon (#5)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .bounceClick()
                        .clickable { onMinimize() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = textPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }

                // Segmented tab pill
                val tabs = listOf(
                    stringResource(R.string.player_tab_player),
                    stringResource(R.string.player_tab_lyrics),
                    stringResource(R.string.player_tab_queue)
                )
                Surface(
                    shape = CircleShape,
                    color = tabTrackBg,
                    border = cardBorder,
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        tabs.forEachIndexed { idx, label ->
                            val isSelected = selectedTab == idx
                            Surface(
                                onClick = { selectedTab = idx },
                                shape = CircleShape,
                                color = if (isSelected) tabSelectedBg else Color.Transparent,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = label,
                                        color = if (isSelected) textPrimary else textSecondary,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // #5: Filter icon opening existing FilterDurationDialog
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .bounceClick()
                        .clickable { showFilterDurationDialog = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.FilterAlt,
                        contentDescription = stringResource(R.string.option_filter_short_audios),
                        tint = if (settingsManager.isFilterDurationEnabled) activeAccent else textPrimary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Tab body
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(tween(180)) togetherWith fadeOut(tween(140))
                },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "ModernPlayerTabContent"
            ) { tab ->
                when (tab) {
                    0 -> {
                        // TAB 0: Main Player
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Album Cover
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                val activeCoverShape = when (coverShape) {
                                    1 -> RoundedCornerShape(0.dp)
                                    2 -> CircleShape
                                    else -> RoundedCornerShape(20.dp)
                                }
                                val isVinylActive = coverShape == 2 && coverVinylEffect
                                val isSpinActive = coverShape == 2 && coverSpin && isPlaying

                                Box(
                                    modifier = Modifier
                                        .fillMaxHeight()
                                        .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                        .widthIn(max = 360.dp)
                                        .scale(coverScale.coerceIn(0.75f, 1.0f))
                                        .onGloballyPositioned { coords ->
                                            val b = coords.boundsInRoot()
                                            if (b.width > 0 && b.height > 0) {
                                                onCoverPositioned?.invoke(b)
                                            }
                                        }
                                        .songSwipeGestures(
                                            enabled = settingsManager.isGesturesEnabled && expansionFraction >= 0.95f,
                                            onNext = onNext,
                                            onPrevious = onPrevious
                                        )
                                ) {
                                    Crossfade(
                                        targetState = song.toArtwork(),
                                        animationSpec = tween(durationMillis = 300, easing = LinearOutSlowInEasing),
                                        label = "ModernCoverCrossfade"
                                    ) { targetSong ->
                                        if (isVinylActive) {
                                            VinylRecordAsyncCover(
                                                model = targetSong.coverUrl ?: targetSong.uri,
                                                rotation = if (isSpinActive) spinRotation else 0f,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Surface(
                                                shape = activeCoverShape,
                                                color = cardBg,
                                                shadowElevation = 10.dp,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .rotate(if (isSpinActive) spinRotation else 0f)
                                            ) {
                                                SongCoverImage(
                                                    coverUrl = targetSong.coverUrl ?: targetSong.uri,
                                                    contentDescription = song.title,
                                                    modifier = Modifier.fillMaxSize(),
                                                    shape = activeCoverShape,
                                                    iconScale = 0.6f
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            // Track Info + 4 action icons row (#1, #2, #3, #4)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 6.dp)
                                        .clickable {
                                            if (onAlbumClick != null || onArtistClick != null) {
                                                showArtistOrAlbumSheet = true
                                            }
                                        }
                                ) {
                                    Text(
                                        text = song.title,
                                        color = textPrimary,
                                        fontSize = 20.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        modifier = Modifier.basicMarquee()
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            imageVector = playbackManager.currentOutputIcon,
                                            contentDescription = null,
                                            tint = textSecondary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Spacer(modifier = Modifier.width(5.dp))
                                        Text(
                                            text = song.artist,
                                            color = textSecondary,
                                            fontSize = 14.sp,
                                            maxLines = 1,
                                            modifier = Modifier.basicMarquee()
                                        )
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // 1) Add to playlist
                                    IconButton(
                                        onClick = { showAddToPlaylist = true },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .bounceClick()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.BookmarkBorder,
                                            contentDescription = stringResource(R.string.add_to_playlist),
                                            tint = textPrimary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }

                                    // 2) Share (right-pointing curved arrow)
                                    IconButton(
                                        onClick = {
                                            try {
                                                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                                                    type = "audio/*"
                                                    putExtra(Intent.EXTRA_STREAM, song.uri)
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                                }
                                                context.startActivity(
                                                    Intent.createChooser(
                                                        shareIntent,
                                                        context.getString(R.string.option_share)
                                                    )
                                                )
                                            } catch (e: Exception) {
                                                e.printStackTrace()
                                            }
                                        },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .bounceClick()
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.Reply,
                                            contentDescription = stringResource(R.string.option_share),
                                            tint = textPrimary,
                                            modifier = Modifier
                                                .size(22.dp)
                                                .scale(scaleX = -1f, scaleY = 1f)
                                        )
                                    }

                                    // 3) Like / Favorite
                                    IconButton(
                                        onClick = {
                                            playbackManager.toggleFavorite { updatedSong ->
                                                onSyncFavorite?.invoke(updatedSong.id, updatedSong.isFavorite)
                                            }
                                            if (settingsManager.isHapticVibrationEnabled) {
                                                vibrator?.triggerLightVibration()
                                            }
                                        },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .bounceClick()
                                    ) {
                                        Icon(
                                            imageVector = if (song.isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                            contentDescription = stringResource(R.string.option_favorite),
                                            tint = if (song.isFavorite) activeAccent else textPrimary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }

                                    // 4) Crossfade
                                    IconButton(
                                        onClick = {
                                            playbackManager.toggleCrossfade()
                                            if (settingsManager.isHapticVibrationEnabled) {
                                                vibrator?.triggerLightVibration()
                                            }
                                        },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .bounceClick()
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CompareArrows,
                                            contentDescription = stringResource(R.string.option_crossfade),
                                            tint = if (playbackManager.isCrossfade) activeAccent else textSecondary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            // Thin progress slider + timestamps
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Slider(
                                    value = progress.coerceIn(0f, 1f),
                                    onValueChange = onProgressChange,
                                    colors = SliderDefaults.colors(
                                        thumbColor = activeAccent,
                                        activeTrackColor = activeAccent,
                                        inactiveTrackColor = textPrimary.copy(alpha = 0.16f)
                                    ),
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .offset(y = (-6).dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = formatDuration((song.duration * progress).toLong()),
                                        color = textSecondary,
                                        fontSize = 12.sp
                                    )
                                    Text(
                                        text = formatDuration(song.duration),
                                        color = textSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }

                            // Transport row: Shuffle | Prev | Play/Pause | Next | Repeat
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    onClick = { playbackManager.toggleShuffle() },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (playbackManager.isShuffle) textPrimary.copy(alpha = 0.14f) else Color.Transparent,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .bounceClick()
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = Icons.Default.Shuffle,
                                            contentDescription = stringResource(R.string.option_shuffle),
                                            tint = if (playbackManager.isShuffle) activeAccent else textSecondary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(CircleShape)
                                        .bounceClick()
                                        .clickable { onPrevious() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    ReusableSkipIcon(
                                        isNext = false,
                                        controlsIconStyle = controlsIconStyle,
                                        isControlsFilled = isControlsFilled,
                                        tint = textPrimary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }

                                Surface(
                                    onClick = onTogglePlay,
                                    shape = CircleShape,
                                    color = activeAccent,
                                    modifier = Modifier
                                        .size(66.dp)
                                        .bounceClick()
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                            contentDescription = stringResource(R.string.cd_play_pause),
                                            tint = playIconTint,
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                }

                                Box(
                                    modifier = Modifier
                                        .size(50.dp)
                                        .clip(CircleShape)
                                        .bounceClick()
                                        .clickable { onNext() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    ReusableSkipIcon(
                                        isNext = true,
                                        controlsIconStyle = controlsIconStyle,
                                        isControlsFilled = isControlsFilled,
                                        tint = textPrimary,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (playbackManager.repeatMode > 0) textPrimary.copy(alpha = 0.14f) else Color.Transparent,
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .bounceClick()
                                        .combinedClickable(
                                            onClick = { playbackManager.toggleRepeatMode() },
                                            onLongClick = { showCustomRepeatDialog = true }
                                        )
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = if (playbackManager.repeatMode == 1) Icons.Default.RepeatOne else Icons.Default.Repeat,
                                            contentDescription = stringResource(R.string.option_repeat),
                                            tint = if (playbackManager.repeatMode > 0) activeAccent else textSecondary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            // 3 quick cards: Speed | Equalizer | Sleep Timer
                            val effectLabel = when (playbackManager.audioEffectMode) {
                                PlaybackManager.AUDIO_EFFECT_SPED_UP -> stringResource(R.string.effect_sped_up)
                                PlaybackManager.AUDIO_EFFECT_SLOWED -> stringResource(R.string.effect_slowed)
                                PlaybackManager.AUDIO_EFFECT_8D -> stringResource(R.string.effect_8d)
                                PlaybackManager.AUDIO_EFFECT_16D -> stringResource(R.string.effect_16d)
                                PlaybackManager.AUDIO_EFFECT_CONCERT -> stringResource(R.string.effect_concert)
                                else -> null
                            }
                            val speedCardValue = when {
                                playbackManager.audioEffectMode in listOf(
                                    PlaybackManager.AUDIO_EFFECT_8D,
                                    PlaybackManager.AUDIO_EFFECT_16D,
                                    PlaybackManager.AUDIO_EFFECT_CONCERT
                                ) -> effectLabel ?: formatSpeedValue(playbackManager.playbackSpeed)
                                else -> formatSpeedValue(playbackManager.playbackSpeed)
                            }
                            val eqCardValue = when {
                                !playbackManager.isEqEnabled -> stringResource(R.string.player_off)
                                playbackManager.activeEqPresetName.isNotBlank() -> playbackManager.activeEqPresetName
                                else -> stringResource(R.string.player_manual)
                            }
                            val timerCardValue = when {
                                playbackManager.sleepTimerEndOfTrack -> stringResource(R.string.player_track_short)
                                playbackManager.sleepTimerRemainingMs > 0L -> formatRemainingTime(playbackManager.sleepTimerRemainingMs)
                                playbackManager.sleepTimerMinutes > 0 -> "${playbackManager.sleepTimerMinutes}m"
                                else -> stringResource(R.string.player_off)
                            }
                            val isSpeedActive = playbackManager.audioEffectMode != PlaybackManager.AUDIO_EFFECT_NONE ||
                                abs(playbackManager.playbackSpeed - 1.0f) > 0.01f
                            val isTimerActive = playbackManager.isSleepTimerActive()

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                ModernQuickCard(
                                    icon = Icons.Default.Speed,
                                    value = speedCardValue,
                                    label = stringResource(R.string.player_speed),
                                    isActive = isSpeedActive,
                                    activeColor = activeAccent,
                                    cardBg = cardBg,
                                    cardBorder = cardBorder,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { showSpeedSheet = true },
                                    modifier = Modifier.weight(1f)
                                )
                                ModernQuickCard(
                                    icon = Icons.Default.GraphicEq,
                                    value = eqCardValue,
                                    label = stringResource(R.string.player_equalizer),
                                    isActive = playbackManager.isEqEnabled,
                                    activeColor = activeAccent,
                                    cardBg = cardBg,
                                    cardBorder = cardBorder,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = {
                                        context.startActivity(Intent(context, EqualizerActivity::class.java))
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                ModernQuickCard(
                                    icon = Icons.Default.HourglassEmpty,
                                    value = timerCardValue,
                                    label = stringResource(R.string.player_sleep_timer),
                                    isActive = isTimerActive,
                                    activeColor = activeAccent,
                                    cardBg = cardBg,
                                    cardBorder = cardBorder,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { showSleepTimerSheet = true },
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            // Bottom Audio Output Pill
                            Surface(
                                onClick = { openMediaOutputSwitcher(context) },
                                shape = RoundedCornerShape(16.dp),
                                color = cardBg,
                                border = cardBorder,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(46.dp)
                                    .bounceClick(0.98f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .background(Color(0xFF4ADE80), CircleShape)
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Icon(
                                        imageVector = playbackManager.currentOutputIcon,
                                        contentDescription = null,
                                        tint = textPrimary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = playbackManager.currentOutputName,
                                        color = textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.player_switch_output),
                                        color = textSecondary,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                        tint = textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    1 -> {
                        // TAB 1: Embedded Lyrics (no jumping, glow-only highlight)
                        ModernLyricsTab(
                            song = song,
                            playbackManager = playbackManager,
                            settingsManager = settingsManager,
                            isPlaying = isPlaying,
                            useDarkVisuals = useDarkVisuals,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            activeAccent = activeAccent,
                            onEditLyrics = { showLyricsEditor = true },
                            onOpenFullLyrics = onShowLyrics,
                            onPrevious = onPrevious,
                            onTogglePlay = onTogglePlay,
                            onNext = onNext,
                            playIconTint = playIconTint
                        )
                    }

                    else -> {
                        // TAB 2: Embedded Queue
                        ModernQueueTab(
                            song = song,
                            playbackManager = playbackManager,
                            isPlaying = isPlaying,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            activeAccent = activeAccent,
                            playIconTint = playIconTint,
                            onPrevious = onPrevious,
                            onTogglePlay = onTogglePlay,
                            onNext = onNext
                        )
                    }
                }
            }
        }

        // Dialogs & Sheets
        if (showFilterDurationDialog) {
            FilterDurationDialog(
                currentSong = song,
                settingsManager = settingsManager,
                onDismiss = { showFilterDurationDialog = false },
                onRefreshSongs = onRefreshSongs
            )
        }

        if (showAddToPlaylist) {
            val musicViewModel: MusicViewModel = viewModel()
            LaunchedEffect(Unit) { musicViewModel.loadPlaylists() }
            AddToPlaylistDialog(
                song = song,
                viewModel = musicViewModel,
                playbackManager = playbackManager,
                onDismiss = {
                    showAddToPlaylist = false
                    playbackManager.checkPlaylistStatus()
                    onRefreshSongs?.invoke()
                }
            )
        }

        if (showSleepTimerSheet) {
            SleepTimerBottomSheet(
                playbackManager = playbackManager,
                onDismiss = { showSleepTimerSheet = false }
            )
        }

        if (showSpeedSheet) {
            SpeedAndEffectsBottomSheet(
                playbackManager = playbackManager,
                onDismiss = { showSpeedSheet = false }
            )
        }

        if (showCustomRepeatDialog) {
            CustomRepeatDialog(
                playbackManager = playbackManager,
                currentSong = song,
                onDismiss = { showCustomRepeatDialog = false }
            )
        }

        if (showArtistOrAlbumSheet) {
            GoToArtistOrAlbumBottomSheet(
                song = song,
                onDismiss = { showArtistOrAlbumSheet = false },
                onGoToArtist = { artistName ->
                    showArtistOrAlbumSheet = false
                    onArtistClick?.invoke(artistName)
                },
                onGoToAlbum = { albumName ->
                    showArtistOrAlbumSheet = false
                    onAlbumClick?.invoke(albumName)
                }
            )
        }

        if (showAudioDetailsSheet) {
            AudioDetailsBottomSheet(
                song = song,
                sampleRate = song.sampleRate,
                bitDepth = song.bitDepth,
                bitrate = song.bitrate,
                onDismiss = { showAudioDetailsSheet = false }
            )
        }

        if (showLyricsEditor) {
            LyricsEditorSheet(
                song = song,
                initialLyrics = playbackManager.currentLyrics,
                onDismiss = { showLyricsEditor = false },
                onLyricsSaved = { showLyricsEditor = false }
            )
        }
    }
}

@Composable
private fun ModernQuickCard(
    icon: ImageVector,
    value: String,
    label: String,
    isActive: Boolean,
    activeColor: Color,
    cardBg: Color,
    cardBorder: BorderStroke,
    textPrimary: Color,
    textSecondary: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isActive) activeColor.copy(alpha = 0.16f) else cardBg,
        border = if (isActive) BorderStroke(1.dp, activeColor.copy(alpha = 0.35f)) else cardBorder,
        modifier = modifier
            .height(62.dp)
            .bounceClick(0.96f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = if (isActive) activeColor else textPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = value,
                    color = if (isActive) activeColor else textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            Text(
                text = label,
                color = textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ModernLyricsTab(
    song: Song,
    playbackManager: PlaybackManager,
    settingsManager: SettingsManager,
    isPlaying: Boolean,
    useDarkVisuals: Boolean,
    cardBg: Color,
    cardBorder: BorderStroke,
    textPrimary: Color,
    textSecondary: Color,
    activeAccent: Color,
    onEditLyrics: () -> Unit,
    onOpenFullLyrics: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    playIconTint: Color
) {
    val context = LocalContext.current
    val vibrator = remember(context) { context.getSystemService(Vibrator::class.java) }
    val rawLyrics = playbackManager.currentLyrics
    var userOffsetMs by remember(song.id) { mutableLongStateOf(0L) }
    var showOffsetControl by remember { mutableStateOf(false) }
    var textAlignIndex by remember { mutableIntStateOf(settingsManager.lyricsTextAlignment) }
    val textAlign = if (textAlignIndex == 1) TextAlign.Center else TextAlign.Start
    val horizontalAlignment = if (textAlignIndex == 1) Alignment.CenterHorizontally else Alignment.Start

    val lyricsLines = remember(rawLyrics, userOffsetMs, song.id) {
        parseLyrics(rawLyrics, userOffsetMs)
    }

    var currentProgress by remember(song.id) { mutableFloatStateOf(playbackManager.getProgress()) }
    LaunchedEffect(song.id, isPlaying) {
        while (true) {
            currentProgress = playbackManager.getProgress()
            delay(50)
        }
    }
    val currentPositionMs = (song.duration * currentProgress).toLong()
    val activeIndex = remember(currentPositionMs, lyricsLines) {
        if (lyricsLines.isEmpty()) -1
        else lyricsLines.indexOfLast { it.timeMs <= currentPositionMs }.coerceAtLeast(0)
    }
    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0 && lyricsLines.isNotEmpty()) {
            listState.animateScrollToItem((activeIndex - 2).coerceAtLeast(0))
        }
    }

    val glowBase = if (useDarkVisuals) Color.White else activeAccent

    Column(modifier = Modifier.fillMaxSize()) {
        // Sleek dark lyrics toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = song.title,
                    color = textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.basicMarquee()
                )
                Text(
                    text = song.artist,
                    color = textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    shape = CircleShape,
                    color = cardBg,
                    border = cardBorder,
                    modifier = Modifier.height(36.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable {
                                    val next = (textAlignIndex + 1) % 2
                                    textAlignIndex = next
                                    settingsManager.lyricsTextAlignment = next
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = if (textAlignIndex == 0) Icons.AutoMirrored.Filled.FormatAlignLeft else Icons.Default.FormatAlignCenter,
                                contentDescription = stringResource(R.string.align_lyrics),
                                tint = textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(16.dp)
                                .background(textPrimary.copy(alpha = 0.14f))
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (showOffsetControl || userOffsetMs != 0L) textPrimary.copy(alpha = 0.14f) else Color.Transparent)
                                .clickable { showOffsetControl = !showOffsetControl }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Tune,
                                contentDescription = "Offset",
                                tint = if (userOffsetMs != 0L) activeAccent else textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(16.dp)
                                .background(textPrimary.copy(alpha = 0.14f))
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { onOpenFullLyrics() }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.OpenInFull,
                                contentDescription = stringResource(R.string.open_full_lyrics),
                                tint = textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                Surface(
                    onClick = onEditLyrics,
                    shape = RoundedCornerShape(12.dp),
                    color = cardBg,
                    border = cardBorder,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = stringResource(R.string.edit_lyrics),
                            tint = textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        AnimatedVisibility(visible = showOffsetControl) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cardBg,
                border = cardBorder,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${if (userOffsetMs > 0) "+" else ""}${userOffsetMs} ms",
                        color = textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-500L to "-0.5s", -100L to "-0.1s", 100L to "+0.1s", 500L to "+0.5s").forEach { (delta, lbl) ->
                            Surface(
                                onClick = { userOffsetMs += delta },
                                shape = RoundedCornerShape(8.dp),
                                color = textPrimary.copy(alpha = 0.08f)
                            ) {
                                Text(
                                    text = lbl,
                                    color = textPrimary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Lyrics body (glow-only, constant size/weight — zero jumping)
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (lyricsLines.size < 2 && !rawLyrics.isNullOrBlank()) {
                val displayLines = remember(rawLyrics) {
                    rawLyrics.lines()
                        .map { TIME_TAG_PATTERN.matcher(it).replaceAll("").trim() }
                        .filter { it.isNotBlank() }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 24.dp, horizontal = 6.dp),
                    horizontalAlignment = horizontalAlignment
                ) {
                    displayLines.forEach { line ->
                        Text(
                            text = line,
                            color = textPrimary.copy(alpha = 0.88f),
                            fontSize = 21.sp,
                            lineHeight = 29.sp,
                            fontWeight = FontWeight.Medium,
                            textAlign = textAlign,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 6.dp)
                        )
                    }
                }
            } else if (lyricsLines.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(
                        imageVector = Icons.Default.Lyrics,
                        contentDescription = null,
                        tint = textSecondary,
                        modifier = Modifier.size(40.dp)
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.no_lyrics_title),
                        color = textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 16.sp
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    FilledTonalButton(
                        onClick = onEditLyrics,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = cardBg,
                            contentColor = textPrimary
                        )
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.add_lyrics))
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 60.dp, bottom = 120.dp, start = 4.dp, end = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    horizontalAlignment = horizontalAlignment
                ) {
                    itemsIndexed(lyricsLines) { index, line ->
                        val isActive = index == activeIndex
                        val lineColor by animateColorAsState(
                            targetValue = if (isActive) textPrimary else textPrimary.copy(alpha = 0.34f),
                            animationSpec = tween(260),
                            label = "ModernLyricColor"
                        )
                        val glowAlpha by animateFloatAsState(
                            targetValue = if (isActive) 0.55f else 0f,
                            animationSpec = tween(280),
                            label = "ModernLyricGlow"
                        )
                        val lineShadow = if (glowAlpha > 0.01f) {
                            Shadow(color = glowBase.copy(alpha = glowAlpha), offset = Offset.Zero, blurRadius = 18f)
                        } else null

                        val onSeek = {
                            playbackManager.seekToTimeMs(line.timeMs)
                            if (song.duration > 0) {
                                currentProgress = (line.timeMs.toFloat() / song.duration.toFloat()).coerceIn(0f, 1f)
                            }
                            vibrator?.triggerLightVibration()
                            Unit
                        }

                        if (line.text.isBlank()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 8.dp)
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { onSeek() },
                                contentAlignment = if (textAlignIndex == 1) Alignment.Center else Alignment.CenterStart
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = lineColor,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        } else if (isActive && line.words.isNotEmpty()) {
                            val annotated = buildAnnotatedString {
                                for (word in line.words) {
                                    val passed = word.timeMs <= currentPositionMs
                                    withStyle(
                                        SpanStyle(
                                            color = if (passed) textPrimary else textPrimary.copy(alpha = 0.5f),
                                            fontWeight = FontWeight.SemiBold,
                                            shadow = if (passed) lineShadow else null
                                        )
                                    ) {
                                        append(word.text)
                                    }
                                }
                            }
                            Text(
                                text = annotated,
                                fontSize = 21.sp,
                                lineHeight = 29.sp,
                                textAlign = textAlign,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { onSeek() }
                            )
                        } else {
                            Text(
                                text = line.text,
                                color = lineColor,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = 21.sp,
                                    lineHeight = 29.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = textAlign,
                                    shadow = lineShadow
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) { onSeek() }
                            )
                        }
                    }
                }
            }
        }

        // Compact capsule controls at bottom
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cardBg,
            border = cardBorder,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(top = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(onClick = onPrevious, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = null, tint = textPrimary)
                }
                Surface(
                    onClick = onTogglePlay,
                    shape = CircleShape,
                    color = activeAccent,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = playIconTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.SkipNext, contentDescription = null, tint = textPrimary)
                }
            }
        }
    }
}

@Composable
private fun ModernQueueTab(
    song: Song,
    playbackManager: PlaybackManager,
    isPlaying: Boolean,
    cardBg: Color,
    cardBorder: BorderStroke,
    textPrimary: Color,
    textSecondary: Color,
    activeAccent: Color,
    playIconTint: Color,
    onPrevious: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit
) {
    val fullQueue = playbackManager.getCurrentQueue()
    val currentIdx = fullQueue.indexOfFirst { it.id == song.id }
    val upNext = remember(fullQueue, currentIdx) {
        if (currentIdx >= 0 && currentIdx < fullQueue.lastIndex) {
            fullQueue.subList(currentIdx + 1, fullQueue.size)
        } else emptyList()
    }
    var showRecent by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(vertical = 6.dp)
        ) {
            // Now Playing
            item {
                Text(
                    text = stringResource(R.string.player_tab_player),
                    color = textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = activeAccent.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SongCoverImage(
                            coverUrl = song.coverUrl ?: song.uri,
                            contentDescription = song.title,
                            modifier = Modifier.size(44.dp),
                            shape = RoundedCornerShape(10.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(song.title, color = textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(song.artist, color = textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Icon(
                            imageVector = Icons.Default.GraphicEq,
                            contentDescription = null,
                            tint = activeAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Recently Played collapsible
            if (playbackManager.recentlyPlayed.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showRecent = !showRecent }
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${stringResource(R.string.recently_played)} (${playbackManager.recentlyPlayed.size})",
                            color = textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Icon(
                            imageVector = if (showRecent) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (showRecent) {
                    itemsIndexed(playbackManager.recentlyPlayed) { _, item ->
                        ModernQueueRow(
                            song = item,
                            cardBg = cardBg,
                            cardBorder = cardBorder,
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            onClick = { playbackManager.play(item, fromQueue = true) }
                        )
                    }
                }
            }

            // Up Next
            if (upNext.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${stringResource(R.string.player_tab_queue)} (${upNext.size})",
                        color = textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                    )
                }
                itemsIndexed(upNext) { _, item ->
                    ModernQueueRow(
                        song = item,
                        cardBg = cardBg,
                        cardBorder = cardBorder,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        onClick = { playbackManager.play(item, fromQueue = true) }
                    )
                }
            }
        }

        // Compact bottom transport bar
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cardBg,
            border = cardBorder,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .padding(top = 4.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                IconButton(onClick = onPrevious, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = null, tint = textPrimary)
                }
                Surface(
                    onClick = onTogglePlay,
                    shape = CircleShape,
                    color = activeAccent,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = null,
                            tint = playIconTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                IconButton(onClick = onNext, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Default.SkipNext, contentDescription = null, tint = textPrimary)
                }
            }
        }
    }
}

@Composable
private fun ModernQueueRow(
    song: Song,
    cardBg: Color,
    cardBorder: BorderStroke,
    textPrimary: Color,
    textSecondary: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = cardBg,
        border = cardBorder,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SongCoverImage(
                coverUrl = song.coverUrl ?: song.uri,
                contentDescription = song.title,
                modifier = Modifier.size(40.dp),
                shape = RoundedCornerShape(9.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(song.title, color = textPrimary, fontWeight = FontWeight.Medium, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(song.artist, color = textSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
                text = formatDuration(song.duration),
                color = textSecondary,
                fontSize = 11.sp
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerBottomSheet(
    playbackManager: PlaybackManager,
    onDismiss: () -> Unit
) {
    val isDark = true
    val sheetBg = Color(0xFF141416)
    val cardBg = Color(0xFF1F1F23)
    val selectedBg = Color(0xFF34343A)
    val textPrimary = Color.White
    val textSecondary = Color.White.copy(alpha = 0.62f)
    val minShort = stringResource(R.string.sleep_timer_min_short)
    val hourShort = stringResource(R.string.sleep_timer_hour_short)
    val secShort = stringResource(R.string.sleep_timer_sec_short)

    var showCustomPicker by remember { mutableStateOf(false) }
    var pickedHours by remember { mutableIntStateOf(0) }
    var pickedMinutes by remember { mutableIntStateOf(30) }
    val isTimerActive = playbackManager.isSleepTimerActive()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetBg,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.28f)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            // Header: < Таймер сна   [Выключить]
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = textPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.player_sleep_timer),
                    color = textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f)
                )
                if (isTimerActive) {
                    Surface(
                        onClick = { playbackManager.cancelSleepTimer() },
                        shape = CircleShape,
                        color = selectedBg,
                        modifier = Modifier.bounceClick()
                    ) {
                        Text(
                            text = stringResource(R.string.sleep_timer_turn_off),
                            color = textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }

            // Active status banner
            AnimatedVisibility(visible = isTimerActive) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 18.dp)
                ) {
                    if (playbackManager.sleepTimerEndOfTrack) {
                        Text(
                            text = stringResource(R.string.sleep_timer_end_of_track),
                            color = textPrimary,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 34.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.sleep_timer_end_of_track_desc),
                            color = textSecondary,
                            fontSize = 13.sp
                        )
                    } else {
                        val rem = formatRemainingTime(playbackManager.sleepTimerRemainingMs)
                        Text(
                            text = rem,
                            color = textPrimary,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.sleep_timer_stops_in, rem),
                            color = textSecondary,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Presets section: Выключить музыку через
            Text(
                text = stringResource(R.string.sleep_timer_turn_off_in),
                color = textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 10.dp)
            )
            val presets = listOf(
                15 to ("15" to minShort),
                30 to ("30" to minShort),
                45 to ("45" to minShort),
                60 to ("1" to hourShort),
                90 to ("1,5" to hourShort)
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    presets.forEach { (minutes, pair) ->
                        val isSelected = !playbackManager.sleepTimerEndOfTrack && playbackManager.sleepTimerMinutes == minutes
                        Surface(
                            onClick = { playbackManager.setCustomSleepTimer(minutes) },
                            shape = RoundedCornerShape(15.dp),
                            color = if (isSelected) selectedBg else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .bounceClick(0.95f)
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = pair.first,
                                    color = textPrimary,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = pair.second,
                                    color = textSecondary,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Grouped card: До конца трека | Своё
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // End of track row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { playbackManager.startSleepTimerEndOfTrack() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.sleep_timer_end_of_track),
                            color = textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        if (playbackManager.sleepTimerEndOfTrack) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        thickness = 0.7.dp,
                        color = Color.White.copy(alpha = 0.08f)
                    )

                    // Custom row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCustomPicker = !showCustomPicker }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = null,
                            tint = textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            text = stringResource(R.string.sleep_timer_custom),
                            color = textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showCustomPicker) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = null,
                            tint = textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            // Inline wheel picker when Своё is expanded
            AnimatedVisibility(
                visible = showCustomPicker,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        WheelNumberPicker(
                            range = 0..23,
                            selectedValue = pickedHours,
                            onValueSelected = { pickedHours = it },
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            modifier = Modifier.width(72.dp)
                        )
                        Text(
                            text = hourShort,
                            color = textSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        WheelNumberPicker(
                            range = 0..59,
                            selectedValue = pickedMinutes,
                            onValueSelected = { pickedMinutes = it },
                            textPrimary = textPrimary,
                            textSecondary = textSecondary,
                            modifier = Modifier.width(72.dp)
                        )
                        Text(
                            text = minShort,
                            color = textSecondary,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    val totalCustomMinutes = pickedHours * 60 + pickedMinutes
                    val label = formatDurationPickerLabel(pickedHours, pickedMinutes, hourShort, minShort)
                    Surface(
                        onClick = {
                            if (totalCustomMinutes > 0) {
                                playbackManager.setCustomSleepTimer(totalCustomMinutes)
                                showCustomPicker = false
                            }
                        },
                        shape = CircleShape,
                        color = if (totalCustomMinutes > 0) selectedBg else cardBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .bounceClick(0.98f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.sleep_timer_start_for, label),
                                color = if (totalCustomMinutes > 0) textPrimary else textSecondary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Fade out section (NO Premium badges, NO Alarm!)
            Text(
                text = stringResource(R.string.sleep_timer_fade_title),
                color = textSecondary,
                fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 10.dp)
            )
            Surface(
                shape = CircleShape,
                color = cardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val fadeOptions = listOf(
                        0 to stringResource(R.string.sleep_timer_no_fade),
                        10 to "10 $secShort",
                        30 to "30 $secShort"
                    )
                    fadeOptions.forEach { (sec, label) ->
                        val isSelected = playbackManager.sleepTimerFadeSeconds == sec
                        Surface(
                            onClick = { playbackManager.setSleepTimerFade(sec) },
                            shape = CircleShape,
                            color = if (isSelected) selectedBg else Color.Transparent,
                            modifier = Modifier
                                .weight(if (sec == 0) 1.5f else 1f)
                                .bounceClick(0.96f)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 11.dp, horizontal = 8.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = if (isSelected) textPrimary else textSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WheelNumberPicker(
    range: IntRange,
    selectedValue: Int,
    onValueSelected: (Int) -> Unit,
    textPrimary: Color,
    textSecondary: Color,
    modifier: Modifier = Modifier
) {
    val values = remember(range) { range.toList() }
    val itemHeight = 44.dp
    val initialIndex = values.indexOf(selectedValue).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = initialIndex)
    val snapBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    LaunchedEffect(listState.firstVisibleItemIndex, listState.isScrollInProgress) {
        if (!listState.isScrollInProgress) {
            val idx = listState.firstVisibleItemIndex.coerceIn(values.indices)
            val newVal = values[idx]
            if (newVal != selectedValue) {
                onValueSelected(newVal)
            }
        }
    }

    Box(
        modifier = modifier.height(itemHeight * 3),
        contentAlignment = Alignment.Center
    ) {
        LazyColumn(
            state = listState,
            flingBehavior = snapBehavior,
            contentPadding = PaddingValues(vertical = itemHeight),
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize()
        ) {
            itemsIndexed(values) { idx, value ->
                val isCenter = idx == listState.firstVisibleItemIndex
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (range.last > 23) String.format(Locale.US, "%02d", value) else value.toString(),
                        color = if (isCenter) textPrimary else textSecondary.copy(alpha = 0.45f),
                        fontSize = if (isCenter) 28.sp else 20.sp,
                        fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedAndEffectsBottomSheet(
    playbackManager: PlaybackManager,
    onDismiss: () -> Unit
) {
    val sheetBg = Color(0xFF141416)
    val cardBg = Color(0xFF1F1F23)
    val selectedBg = Color(0xFF34343A)
    val textPrimary = Color.White
    val textSecondary = Color.White.copy(alpha = 0.62f)

    var sliderSpeed by remember { mutableFloatStateOf(playbackManager.playbackSpeed.coerceIn(0.5f, 2.0f)) }
    LaunchedEffect(playbackManager.playbackSpeed) {
        sliderSpeed = playbackManager.playbackSpeed.coerceIn(0.5f, 2.0f)
    }

    val effectMode = playbackManager.audioEffectMode
    val statusText = when (effectMode) {
        PlaybackManager.AUDIO_EFFECT_SPED_UP -> stringResource(R.string.effect_sped_up_desc)
        PlaybackManager.AUDIO_EFFECT_SLOWED -> stringResource(R.string.effect_slowed_desc)
        PlaybackManager.AUDIO_EFFECT_8D -> stringResource(R.string.effect_8d_desc)
        PlaybackManager.AUDIO_EFFECT_16D -> stringResource(R.string.effect_16d_desc)
        PlaybackManager.AUDIO_EFFECT_CONCERT -> stringResource(R.string.effect_concert_desc)
        else -> if (abs(sliderSpeed - 1.0f) < 0.01f) {
            stringResource(R.string.speed_as_recorded)
        } else {
            stringResource(R.string.speed_custom_desc)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = sheetBg,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.28f)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            // Header: < Скорость
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = textPrimary
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = stringResource(R.string.player_speed),
                    color = textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            // Big readout
            Text(
                text = formatSpeedValue(sliderSpeed),
                color = textPrimary,
                fontSize = 44.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = statusText,
                color = textSecondary,
                fontSize = 14.sp
            )

            Spacer(modifier = Modifier.height(18.dp))

            // Speed slider: 0.5x to 2.0x
            Slider(
                value = sliderSpeed,
                onValueChange = { raw ->
                    sliderSpeed = raw
                    playbackManager.updateSpeedFromSlider(raw)
                },
                valueRange = 0.5f..2.0f,
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = Color.White.copy(alpha = 0.18f)
                ),
                modifier = Modifier.fillMaxWidth()
            )
            // Tick labels aligned accurately: 1.0x sits at (1.0-0.5)/(2.0-0.5) = 1/3 width
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .offset(y = (-6).dp)
            ) {
                Text(
                    text = formatSpeedValue(0.5f),
                    color = textSecondary,
                    fontSize = 12.sp
                )
                Spacer(modifier = Modifier.weight(1f))
                Text(
                    text = formatSpeedValue(1.0f),
                    color = if (abs(sliderSpeed - 1.0f) < 0.03f) textPrimary else textSecondary,
                    fontSize = 12.sp,
                    fontWeight = if (abs(sliderSpeed - 1.0f) < 0.03f) FontWeight.Bold else FontWeight.Normal
                )
                Spacer(modifier = Modifier.weight(2f))
                Text(
                    text = formatSpeedValue(2.0f),
                    color = textSecondary,
                    fontSize = 12.sp
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.speed_effects_title),
                color = textSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            val row1 = listOf(
                PlaybackManager.AUDIO_EFFECT_NONE to stringResource(R.string.effect_none),
                PlaybackManager.AUDIO_EFFECT_SPED_UP to stringResource(R.string.effect_sped_up),
                PlaybackManager.AUDIO_EFFECT_SLOWED to stringResource(R.string.effect_slowed)
            )
            val row2 = listOf(
                PlaybackManager.AUDIO_EFFECT_8D to stringResource(R.string.effect_8d),
                PlaybackManager.AUDIO_EFFECT_16D to stringResource(R.string.effect_16d),
                PlaybackManager.AUDIO_EFFECT_CONCERT to stringResource(R.string.effect_concert)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row1.forEach { (mode, label) ->
                    val isSelected = effectMode == mode
                    Surface(
                        onClick = { playbackManager.applyAudioEffect(mode) },
                        shape = CircleShape,
                        color = if (isSelected) selectedBg else cardBg,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .bounceClick(0.95f)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                            Text(
                                text = label,
                                color = if (isSelected) textPrimary else textSecondary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row2.forEach { (mode, label) ->
                    val isSelected = effectMode == mode
                    Surface(
                        onClick = { playbackManager.applyAudioEffect(mode) },
                        shape = CircleShape,
                        color = if (isSelected) selectedBg else cardBg,
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                            .bounceClick(0.95f)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 6.dp)) {
                            Text(
                                text = label,
                                color = if (isSelected) textPrimary else textSecondary,
                                fontSize = 13.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = statusText,
                color = textSecondary.copy(alpha = 0.78f),
                fontSize = 12.sp
            )
        }
    }
}

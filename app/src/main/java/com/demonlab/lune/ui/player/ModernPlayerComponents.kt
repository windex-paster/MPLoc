package com.demonlab.lune.ui.player
import com.demonlab.lune.ui.icons.SolarIcons

import android.app.Activity
import android.content.Intent
import android.os.Vibrator
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import android.content.res.Configuration
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.demonlab.lune.R
import com.demonlab.lune.tools.AudioOutputDevice
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.tools.toArtwork
import com.demonlab.lune.ui.activities.EqualizerActivity
import com.demonlab.lune.ui.components.SongCoverImage
import com.demonlab.lune.ui.components.TrackProgressBar
import com.demonlab.lune.ui.components.VinylRecordAsyncCover
import com.demonlab.lune.ui.lyrics.LyricsShareCardSheet
import com.demonlab.lune.ui.lyrics.TIME_TAG_PATTERN
import com.demonlab.lune.ui.lyrics.parseLyrics
import com.demonlab.lune.ui.sheets.AddToPlaylistDialog
import com.demonlab.lune.ui.sheets.CustomRepeatDialog
import com.demonlab.lune.ui.sheets.FilterDurationDialog
import com.demonlab.lune.ui.sheets.GoToArtistOrAlbumBottomSheet
import com.demonlab.lune.ui.theme.getControlsPrimaryColor
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.formatDuration
import com.demonlab.lune.ui.utils.rememberReorderableState
import com.demonlab.lune.ui.utils.reorderableHandleBounds
import com.demonlab.lune.ui.utils.reorderableHandleHost
import com.demonlab.lune.ui.utils.reorderableItem
import com.demonlab.lune.ui.utils.triggerLightVibration
import com.demonlab.lune.ui.viewmodels.MusicViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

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
    val playerBgMode = settingsManager.playerBackgroundMode // 0 = Pure Black, 1 = Gradient, 2 = Blur, 3 = Breathing Mesh
    val showBlurBg = playerBgMode == 2
    val showGradientBg = playerBgMode == 1
    val showMeshBg = playerBgMode == 3
    val liveCoverShape = settingsManager.coverShape
    val liveCoverScale = settingsManager.coverScale.coerceIn(0.68f, 1.0f)
    val liveCoverSpin = settingsManager.coverSpin
    val liveCoverVinyl = settingsManager.coverVinylEffect
    val liveCoverRadius = settingsManager.playerCoverCornerRadius.dp
    val liveCoverGlow = settingsManager.playerCoverAmbientGlow
    val liveCoverSwipeStyle = settingsManager.coverSwipeStyle
    val liveVisualizerStyle = settingsManager.playerVisualizerStyle
    val liveControlsIconStyle = settingsManager.controlsIconStyle
    val liveIsControlsFilled = settingsManager.isControlsFilled
    val liveUseCustomControlsColor = settingsManager.useCustomControlsColor
    val liveControlsColorPalette = settingsManager.controlsColorPalette
    val liveDoubleTapAction = settingsManager.playerDoubleTapCoverAction
    val liveShowQuickCards = settingsManager.playerShowQuickCards
    val liveShowOutputBar = settingsManager.playerShowOutputBar
    val liveShowBitrate = settingsManager.isBitrateOnPlayer
    val liveShowRemainingTime = settingsManager.playerShowRemainingTime

    val coverPalette = rememberCoverPalette(song = song, isDarkTheme = isDarkTheme)
    val visualizerData by playbackManager.visualizerData.collectAsState()
    val configuration = LocalConfiguration.current
    val isLandscape = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE &&
        configuration.screenWidthDp >= 560

    val useDarkVisuals = isDarkTheme || showBlurBg || showMeshBg
    val baseBg = if (isDarkTheme) Color.Black else MaterialTheme.colorScheme.surface
    val cardBg = if (useDarkVisuals) {
        if (showBlurBg || showMeshBg) Color(0xFF161618).copy(alpha = 0.72f) else Color(0xFF141416)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val cardActiveBg = if (useDarkVisuals) {
        if (showBlurBg || showMeshBg) Color(0xFF202024).copy(alpha = 0.85f) else Color(0xFF1F1F24)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val tabTrackBg = if (useDarkVisuals) {
        if (showBlurBg || showMeshBg) Color(0xFF141416).copy(alpha = 0.80f) else Color(0xFF121214)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val tabSelectedBg = if (useDarkVisuals) Color(0xFF2A2A2E) else MaterialTheme.colorScheme.surface
    val textPrimary = if (useDarkVisuals) Color(0xFFEAEAEF) else MaterialTheme.colorScheme.onSurface
    val textSecondary = if (useDarkVisuals) Color(0xFF7D7D84) else MaterialTheme.colorScheme.onSurfaceVariant
    val mutedIconTint = if (useDarkVisuals) Color(0xFFA0A0A6) else MaterialTheme.colorScheme.onSurfaceVariant
    val skipIconTint = if (useDarkVisuals) Color(0xFFD0D0D5) else MaterialTheme.colorScheme.onSurface
    val activeAccent = if (liveUseCustomControlsColor) {
        val chosen = getControlsPrimaryColor(true, liveControlsColorPalette, isDarkTheme)
        if (useDarkVisuals && chosen.luminance() < 0.08f) Color.White else chosen
    } else {
        if (useDarkVisuals) Color(0xFFADC6FF) else MaterialTheme.colorScheme.primary
    }
    val playIconTint = if (activeAccent.luminance() > 0.45f) Color(0xFF0E1116) else Color.White

    val tabPagerState = rememberPagerState(initialPage = 0, pageCount = { 3 })
    var isCoverDragging by remember { mutableStateOf(false) }
    val tabCoroutineScope = rememberCoroutineScope()
    var showFilterDurationDialog by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showSpeedSheet by remember { mutableStateOf(false) }
    var showOutputSheet by remember { mutableStateOf(false) }
    var showCrossfadeSheet by remember { mutableStateOf(false) }
    var showCustomRepeatDialog by remember { mutableStateOf(false) }
    var showArtistOrAlbumSheet by remember { mutableStateOf(false) }
    var showShareCardSheet by remember { mutableStateOf(false) }
    var doubleTapHeartTrigger by remember { mutableIntStateOf(0) }
    var isDownloadingMurglarTrack by remember(song.id) { mutableStateOf(false) }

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

    DisposableEffect(useDarkVisuals) {
        val window = activity?.window
        if (window != null) {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !useDarkVisuals
        }
        onDispose {}
    }

    LaunchedEffect(song.id) {
        playbackManager.checkPlaylistStatus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(baseBg)
    ) {
        if (showMeshBg) {
            BreathingMeshBackground(
                colors = coverPalette,
                isDarkTheme = isDarkTheme,
                modifier = Modifier.fillMaxSize()
            )
        } else if (showBlurBg) {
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
                            .background(Color.Black.copy(alpha = if (isDarkTheme) 0.62f else 0.30f))
                    )
                }
            }
        } else if (showGradientBg) {
            PlayerGradientBackground(
                colors = coverPalette,
                hasBlurBackground = false,
                isDarkTheme = isDarkTheme,
                alpha = 0.85f,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isLandscape) {
            ModernLandscapeStandByLayout(
                song = song,
                isPlaying = isPlaying,
                progress = progress,
                onProgressChange = onProgressChange,
                onTogglePlay = onTogglePlay,
                onNext = onNext,
                onPrevious = onPrevious,
                onMinimize = onMinimize,
                playbackManager = playbackManager,
                settingsManager = settingsManager,
                coverPalette = coverPalette,
                visualizerData = visualizerData,
                visualizerStyle = liveVisualizerStyle,
                activeAccent = activeAccent,
                playIconTint = playIconTint,
                textPrimary = textPrimary,
                textSecondary = textSecondary,
                skipIconTint = skipIconTint,
                cardBg = cardBg,
                isDarkTheme = isDarkTheme,
                useDarkVisuals = useDarkVisuals,
                liveCoverShape = liveCoverShape,
                liveCoverRadius = liveCoverRadius,
                liveCoverVinyl = liveCoverVinyl,
                liveCoverSpin = liveCoverSpin,
                spinRotation = spinRotation,
                liveControlsIconStyle = liveControlsIconStyle,
                liveIsControlsFilled = liveIsControlsFilled,
                onShareCard = { showShareCardSheet = true }
            )
        } else {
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
                        .background(textPrimary.copy(alpha = 0.20f))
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
                        imageVector = SolarIcons.ChevronDown,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = textPrimary,
                        modifier = Modifier.size(28.dp)
                    )
                }

                // Squarer segmented tab bar synced 1:1 with HorizontalPager (Плеер | Текст | Очередь)
                val tabs = listOf(
                    0 to stringResource(R.string.player_tab_player),
                    1 to stringResource(R.string.player_tab_lyrics),
                    2 to stringResource(R.string.player_tab_queue)
                )
                val activeTabTextColor = if (useDarkVisuals) Color.White else MaterialTheme.colorScheme.onSurface
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = tabTrackBg,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp)
                ) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(3.dp)
                    ) {
                        val tabWidthDp = maxWidth / tabs.size
                        val tabWidthPx = with(density) { tabWidthDp.toPx() }
                        val pagePos = (tabPagerState.currentPage + tabPagerState.currentPageOffsetFraction)
                            .coerceIn(0f, (tabs.size - 1).toFloat())

                        // Smoothly sliding squarer selection pill
                        Box(
                            modifier = Modifier
                                .width(tabWidthDp)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    translationX = pagePos * tabWidthPx
                                }
                                .background(tabSelectedBg, RoundedCornerShape(11.dp))
                        )

                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            tabs.forEach { (tabId, label) ->
                                val selectedFrac = (1f - abs(pagePos - tabId)).coerceIn(0f, 1f)
                                val labelColor = lerp(textSecondary, activeTabTextColor, selectedFrac)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(11.dp))
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            tabCoroutineScope.launch {
                                                tabPagerState.animateScrollToPage(tabId)
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = labelColor,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp),
                                        fontWeight = if (selectedFrac > 0.5f) FontWeight.Bold else FontWeight.Medium,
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
                        imageVector = SolarIcons.Filter,
                        contentDescription = stringResource(R.string.option_filter_short_audios),
                        tint = if (settingsManager.isFilterDurationEnabled) textPrimary else mutedIconTint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            // Swipeable tab body (0 = Player, 1 = Lyrics, 2 = Queue)
            HorizontalPager(
                state = tabPagerState,
                beyondViewportPageCount = 1,
                userScrollEnabled = !isCoverDragging,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { tab ->
                if (tab == 0) {
                    // TAB 0: Main Player
                    val prevSwipeSong = remember(song.id, playbackManager.activePlaylist, playbackManager.isShuffle, playbackManager.repeatMode, playbackManager.queueRevision) {
                        playbackManager.getPreviousSongForSwipe()
                    }
                    val nextSwipeSong = remember(song.id, playbackManager.activePlaylist, playbackManager.isShuffle, playbackManager.repeatMode, playbackManager.queueRevision) {
                        playbackManager.getNextSongForSwipe()
                    }
                    val handleCoverSwipePrevious: () -> Unit = {
                        if (settingsManager.isHapticVibrationEnabled) {
                            vibrator?.triggerLightVibration()
                        }
                        playbackManager.playPreviousFromService(forcePrevious = true)
                    }

                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Swipeable Album Cover Carousel (peeks next/previous cover)
                        val activeCoverShape = when (liveCoverShape) {
                            1 -> RoundedCornerShape(0.dp)
                            2 -> CircleShape
                            else -> RoundedCornerShape(liveCoverRadius)
                        }
                        val isVinylActive = liveCoverShape == 2 && liveCoverVinyl
                        val isSpinActive = liveCoverShape == 2 && liveCoverSpin && isPlaying

                        val handleCoverDoubleTap: () -> Unit = {
                            when (liveDoubleTapAction) {
                                0 -> {
                                    onTogglePlay()
                                    if (settingsManager.isHapticVibrationEnabled) {
                                        vibrator?.triggerLightVibration()
                                    }
                                }
                                1 -> {
                                    playbackManager.toggleFavorite { updatedSong ->
                                        onSyncFavorite?.invoke(updatedSong.id, updatedSong.isFavorite)
                                    }
                                    doubleTapHeartTrigger++
                                    if (settingsManager.isHapticVibrationEnabled) {
                                        vibrator?.triggerLightVibration()
                                    }
                                }
                            }
                        }

                        var showDoubleTapHeart by remember { mutableStateOf(false) }
                        LaunchedEffect(doubleTapHeartTrigger) {
                            if (doubleTapHeartTrigger > 0) {
                                showDoubleTapHeart = true
                                kotlinx.coroutines.delay(650L)
                                showDoubleTapHeart = false
                            }
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            if (liveCoverGlow) {
                                val glowColor = coverPalette.primary
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize(0.86f)
                                        .background(
                                            Brush.radialGradient(
                                                colors = listOf(
                                                    glowColor.copy(alpha = 0.34f),
                                                    glowColor.copy(alpha = 0.12f),
                                                    Color.Transparent
                                                )
                                            )
                                        )
                                )
                            }

                            if (liveVisualizerStyle == 1) {
                                PlayerAudioVisualizer(
                                    style = 1,
                                    visualizerData = visualizerData,
                                    isPlaying = isPlaying,
                                    accentColor = activeAccent,
                                    secondaryColor = coverPalette.primary,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }

                            SwipeableAlbumCoverCarousel(
                                currentSong = song,
                                previousSong = prevSwipeSong,
                                nextSong = nextSwipeSong,
                                enabled = true,
                                coverScale = liveCoverScale,
                                swipeStyle = liveCoverSwipeStyle,
                                onSwipeNext = onNext,
                                onSwipePrevious = handleCoverSwipePrevious,
                                onDoubleTap = if (liveDoubleTapAction != 2) handleCoverDoubleTap else null,
                                onDragStateChange = { isCoverDragging = it },
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(vertical = 8.dp)
                            ) { targetSong, isCurrent, itemMod ->
                                val fixedCoverRequest = remember(targetSong.id, targetSong.coverUrl, targetSong.uri) {
                                    ImageRequest.Builder(context)
                                        .data(targetSong.coverUrl ?: targetSong.uri)
                                        .size(1000)
                                        .precision(coil.size.Precision.INEXACT)
                                        .build()
                                }
                                Box(
                                    modifier = itemMod
                                        .then(
                                            if (isCurrent && onCoverPositioned != null) {
                                                Modifier.onGloballyPositioned { coords ->
                                                    val b = coords.boundsInRoot()
                                                    if (b.width > 0 && b.height > 0) {
                                                        onCoverPositioned.invoke(b)
                                                    }
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    if (isVinylActive) {
                                        VinylRecordAsyncCover(
                                            model = fixedCoverRequest,
                                            rotation = if (isCurrent && isSpinActive) spinRotation else 0f,
                                            isPlaying = isCurrent && isPlaying,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Surface(
                                            shape = activeCoverShape,
                                            color = cardBg,
                                            shadowElevation = 10.dp,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .rotate(if (isCurrent && isSpinActive) spinRotation else 0f)
                                        ) {
                                            SongCoverImage(
                                                coverUrl = fixedCoverRequest,
                                                contentDescription = targetSong.title,
                                                modifier = Modifier.fillMaxSize(),
                                                shape = activeCoverShape,
                                                iconScale = 0.6f
                                            )
                                        }
                                    }
                                }
                            }

                            if (liveVisualizerStyle == 2 || liveVisualizerStyle == 3) {
                                PlayerAudioVisualizer(
                                    style = liveVisualizerStyle,
                                    visualizerData = visualizerData,
                                    isPlaying = isPlaying,
                                    accentColor = activeAccent,
                                    secondaryColor = coverPalette.primary,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .height(34.dp)
                                        .padding(horizontal = 8.dp)
                                )
                            }

                            androidx.compose.animation.AnimatedVisibility(
                                visible = showDoubleTapHeart,
                                enter = scaleIn(initialScale = 0.4f, animationSpec = spring(dampingRatio = 0.55f)) + fadeIn(tween(150)),
                                exit = scaleOut(targetScale = 1.3f, animationSpec = tween(260)) + fadeOut(tween(260))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(84.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.52f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (song.isFavorite) SolarIcons.Heart else SolarIcons.HeartBorder,
                                        contentDescription = null,
                                        tint = activeAccent,
                                        modifier = Modifier.size(44.dp)
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Track Info + optional quality badge + 4 soft rounded action icons (#1, #2, #3, #4)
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
                                Text(
                                    text = song.artist,
                                    color = textSecondary,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    modifier = Modifier.basicMarquee()
                                )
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
                                        imageVector = SolarIcons.BookmarkBorder,
                                        contentDescription = stringResource(R.string.add_to_playlist),
                                        tint = mutedIconTint,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }

                                // 2) Download to folder (for Murglar Pass tracks) or Share (tap = poster card / long-press = audio file, or tap = audio / long-press = card)
                                if (com.demonlab.lune.tools.MurglarBridge.isMurglarSong(song)) {
                                    IconButton(
                                        onClick = {
                                            if (!isDownloadingMurglarTrack) {
                                                isDownloadingMurglarTrack = true
                                                tabCoroutineScope.launch {
                                                    val res = com.demonlab.lune.tools.MurglarBridge.downloadSongToFolder(context, song)
                                                    isDownloadingMurglarTrack = false
                                                    res.onSuccess { info ->
                                                        onRefreshSongs?.invoke()
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            context.getString(R.string.murglar_download_done, info.folderLabel),
                                                            android.widget.Toast.LENGTH_LONG
                                                        ).show()
                                                    }.onFailure { err ->
                                                        android.widget.Toast.makeText(
                                                            context,
                                                            context.getString(R.string.murglar_download_failed, err.message ?: "Error"),
                                                            android.widget.Toast.LENGTH_LONG
                                                        ).show()
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .size(36.dp)
                                            .bounceClick()
                                    ) {
                                        if (isDownloadingMurglarTrack) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(18.dp),
                                                strokeWidth = 2.dp,
                                                color = activeAccent
                                            )
                                        } else {
                                            Icon(
                                                imageVector = SolarIcons.Download,
                                                contentDescription = stringResource(R.string.murglar_download_track),
                                                tint = activeAccent,
                                                modifier = Modifier.size(23.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .bounceClick()
                                            .combinedClickable(
                                                onClick = {
                                                    showShareCardSheet = true
                                                    if (settingsManager.isHapticVibrationEnabled) {
                                                        vibrator?.triggerLightVibration()
                                                    }
                                                },
                                                onLongClick = {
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
                                                }
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = SolarIcons.Reply,
                                            contentDescription = stringResource(R.string.share_quote_card),
                                            tint = mutedIconTint,
                                            modifier = Modifier.size(23.dp)
                                        )
                                    }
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
                                        imageVector = if (song.isFavorite) SolarIcons.Heart else SolarIcons.HeartBorder,
                                        contentDescription = stringResource(R.string.option_favorite),
                                        tint = if (song.isFavorite) activeAccent else mutedIconTint,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }

                                // 4) Crossfade
                                IconButton(
                                    onClick = {
                                        showCrossfadeSheet = true
                                        if (settingsManager.isHapticVibrationEnabled) {
                                            vibrator?.triggerLightVibration()
                                        }
                                    },
                                    modifier = Modifier
                                        .size(36.dp)
                                        .bounceClick()
                                ) {
                                    Icon(
                                        imageVector = SolarIcons.Crossfade,
                                        contentDescription = stringResource(R.string.option_crossfade),
                                        tint = if (playbackManager.isCrossfade && playbackManager.crossfadeDurationSeconds > 0) activeAccent else mutedIconTint,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }
                            }
                        }

                        // Aligned multi-style progress bar (Wave, Line, Capsule, Waveform, Glow, Segmented)
                        Column(modifier = Modifier.fillMaxWidth()) {
                            TrackProgressBar(
                                progress = progress,
                                onProgressChange = onProgressChange,
                                style = settingsManager.progressBarStyle,
                                isPlaying = isPlaying,
                                activeColor = activeAccent,
                                trackColor = textPrimary.copy(alpha = 0.16f),
                                songSeed = song.id,
                                barHeight = 32.dp,
                                modifier = Modifier.fillMaxWidth()
                            )
                            val elapsedMs = (song.duration * progress).toLong()
                            val rightTimeLabel = if (liveShowRemainingTime) {
                                "-${formatDuration((song.duration - elapsedMs).coerceAtLeast(0L))}"
                            } else {
                                formatDuration(song.duration)
                            }
                            val qualityBadgeLabel = remember(song.format, song.bitrate) {
                                buildString {
                                    if (song.format.isNotBlank()) append(song.format.uppercase())
                                    val br = song.bitrate ?: 0
                                    if (br > 0) {
                                        val kbps = if (br >= 1000) br / 1000 else br
                                        if (kbps > 0) {
                                            if (isNotEmpty()) append(" • ")
                                            append("$kbps kbps")
                                        }
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp)
                            ) {
                                Text(
                                    text = formatDuration(elapsedMs),
                                    color = textSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                                if (liveShowBitrate && qualityBadgeLabel.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (useDarkVisuals) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainerHighest,
                                        modifier = Modifier.align(Alignment.Center)
                                    ) {
                                        Text(
                                            text = qualityBadgeLabel,
                                            color = textSecondary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = rightTimeLabel,
                                    color = textSecondary,
                                    fontSize = 12.sp,
                                    modifier = Modifier
                                        .align(Alignment.CenterEnd)
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            settingsManager.playerShowRemainingTime = !liveShowRemainingTime
                                        }
                                        .padding(horizontal = 4.dp)
                                )
                            }
                        }

                        // Transport row wired to controlsIconStyle, isControlsFilled, and activeAccent
                        val activeChipBg = if (liveUseCustomControlsColor) {
                            activeAccent.copy(alpha = 0.22f)
                        } else if (useDarkVisuals) {
                            Color(0xFF2C2C32)
                        } else {
                            MaterialTheme.colorScheme.secondaryContainer
                        }
                        val activeChipIconTint = if (liveUseCustomControlsColor) {
                            activeAccent
                        } else if (useDarkVisuals) {
                            Color.White
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .bounceClick()
                                    .clickable { playbackManager.toggleShuffle() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (playbackManager.isShuffle) {
                                    Surface(
                                        shape = RoundedCornerShape(9.dp),
                                        color = activeChipBg,
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = SolarIcons.Shuffle,
                                                contentDescription = stringResource(R.string.option_shuffle),
                                                tint = activeChipIconTint,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Icon(
                                        imageVector = SolarIcons.Shuffle,
                                        contentDescription = stringResource(R.string.option_shuffle),
                                        tint = mutedIconTint,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .bounceClick()
                                    .clickable { onPrevious() },
                                contentAlignment = Alignment.Center
                            ) {
                                ReusableSkipIcon(
                                    isNext = false,
                                    controlsIconStyle = liveControlsIconStyle,
                                    isControlsFilled = liveIsControlsFilled,
                                    tint = skipIconTint,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            Surface(
                                onClick = onTogglePlay,
                                shape = CircleShape,
                                color = activeAccent,
                                modifier = Modifier
                                    .size(68.dp)
                                    .bounceClick()
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPlaying) SolarIcons.PauseBold else SolarIcons.PlayBold,
                                        contentDescription = stringResource(R.string.cd_play_pause),
                                        tint = playIconTint,
                                        modifier = Modifier.size(38.dp)
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(CircleShape)
                                    .bounceClick()
                                    .clickable { onNext() },
                                contentAlignment = Alignment.Center
                            ) {
                                ReusableSkipIcon(
                                    isNext = true,
                                    controlsIconStyle = liveControlsIconStyle,
                                    isControlsFilled = liveIsControlsFilled,
                                    tint = skipIconTint,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .bounceClick()
                                    .combinedClickable(
                                        onClick = { playbackManager.toggleRepeatMode() },
                                        onLongClick = { showCustomRepeatDialog = true }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (playbackManager.repeatMode > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(9.dp),
                                        color = activeChipBg,
                                        modifier = Modifier.size(30.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = if (playbackManager.repeatMode == 1) SolarIcons.RepeatOne else SolarIcons.Repeat,
                                                contentDescription = stringResource(R.string.option_repeat),
                                                tint = activeChipIconTint,
                                                modifier = Modifier.size(19.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Icon(
                                        imageVector = SolarIcons.Repeat,
                                        contentDescription = stringResource(R.string.option_repeat),
                                        tint = mutedIconTint,
                                        modifier = Modifier.size(23.dp)
                                    )
                                }
                            }
                        }

                        if (liveShowQuickCards) {
                            Spacer(modifier = Modifier.height(6.dp))

                            // 3 flat dark-gray quick cards: Speed | Equalizer | Sleep Timer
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
                                    icon = SolarIcons.Stopwatch,
                                    value = speedCardValue,
                                    label = stringResource(R.string.player_speed),
                                    isActive = isSpeedActive,
                                    cardBg = cardBg,
                                    cardActiveBg = cardActiveBg,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { showSpeedSheet = true },
                                    modifier = Modifier.weight(1f)
                                )
                                ModernQuickCard(
                                    icon = SolarIcons.EqualizerSquare,
                                    value = eqCardValue,
                                    label = stringResource(R.string.player_equalizer),
                                    isActive = playbackManager.isEqEnabled,
                                    cardBg = cardBg,
                                    cardActiveBg = cardActiveBg,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = {
                                        context.startActivity(Intent(context, EqualizerActivity::class.java))
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                ModernQuickCard(
                                    icon = SolarIcons.Hourglass,
                                    value = timerCardValue,
                                    label = stringResource(R.string.player_sleep_timer),
                                    isActive = isTimerActive,
                                    cardBg = cardBg,
                                    cardActiveBg = cardActiveBg,
                                    textPrimary = textPrimary,
                                    textSecondary = textSecondary,
                                    onClick = { showSleepTimerSheet = true },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        if (liveShowOutputBar) {
                            Spacer(modifier = Modifier.height(8.dp))

                            // Bottom Audio Output Pill (opens custom MPLoc Connect sheet!)
                            Surface(
                                onClick = { showOutputSheet = true },
                                shape = RoundedCornerShape(16.dp),
                                color = cardBg,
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
                                        imageVector = SolarIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = textSecondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                } else if (tab == 1) {
                    // TAB 1: Unified Lyrics Screen (Align, Sync Offset, Editor, 3 online DBs + Google Search)
                    ModernLyricsTab(
                        song = song,
                        playbackManager = playbackManager,
                        isPlaying = isPlaying,
                        isDarkTheme = isDarkTheme,
                        hasBlurBackground = showBlurBg,
                        isGradientEnabled = showGradientBg,
                        isAmoled = isDarkTheme,
                        cardBg = cardBg,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        activeAccent = activeAccent,
                        useDarkVisuals = useDarkVisuals,
                        onTogglePlay = onTogglePlay,
                        onPrevious = onPrevious,
                        onNext = onNext
                    )
                } else {
                    // TAB 2: Smooth Zero-Bug Queue Tab
                    ModernQueueTab(
                        song = song,
                        playbackManager = playbackManager,
                        isPlaying = isPlaying,
                        progress = progress,
                        onProgressChange = onProgressChange,
                        cardBg = cardBg,
                        textPrimary = textPrimary,
                        textSecondary = textSecondary,
                        mutedIconTint = mutedIconTint,
                        activeAccent = activeAccent,
                        useDarkVisuals = useDarkVisuals,
                        onTogglePlay = onTogglePlay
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

        if (showOutputSheet) {
            AudioOutputBottomSheet(
                playbackManager = playbackManager,
                onDismiss = { showOutputSheet = false }
            )
        }

        if (showCrossfadeSheet) {
            CrossfadeBottomSheet(
                playbackManager = playbackManager,
                onDismiss = { showCrossfadeSheet = false }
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

        if (showShareCardSheet) {
            val rawLyrics = playbackManager.currentLyrics
            val shareLines = remember(rawLyrics, song.id) {
                if (rawLyrics.isNullOrBlank()) emptyList()
                else if (TIME_TAG_PATTERN.matcher(rawLyrics).find()) {
                    parseLyrics(rawLyrics).map { it.text }.filter { it.isNotBlank() }
                } else {
                    rawLyrics.lines()
                        .map { TIME_TAG_PATTERN.matcher(it).replaceAll("").trim() }
                        .filterNot { it.isBlank() || it.startsWith("[ti:") || it.startsWith("[ar:") || it.startsWith("[al:") || it.startsWith("[by:") || it.startsWith("[offset:") || it.startsWith("[source:") }
                }
            }
            LyricsShareCardSheet(
                song = song,
                allLines = shareLines,
                onDismiss = { showShareCardSheet = false }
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
    cardBg: Color,
    cardActiveBg: Color,
    textPrimary: Color,
    textSecondary: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isActive) cardActiveBg else cardBg,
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
                    tint = textPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = value,
                    color = textPrimary,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModernQueueTab(
    song: Song,
    playbackManager: PlaybackManager,
    isPlaying: Boolean,
    progress: Float,
    onProgressChange: (Float) -> Unit,
    cardBg: Color,
    textPrimary: Color,
    textSecondary: Color,
    mutedIconTint: Color,
    activeAccent: Color,
    useDarkVisuals: Boolean,
    onTogglePlay: () -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val vibrator = remember(context) { context.getSystemService(Vibrator::class.java) }

    val queueRev = playbackManager.queueRevision
    val fullQueue = remember(queueRev, playbackManager.activePlaylist, playbackManager.isShuffle, song.id) {
        playbackManager.getCurrentQueue()
    }
    val currentIdx = playbackManager.getCurrentQueueIndex(song)
    val upNext = remember(fullQueue, currentIdx) {
        if (currentIdx >= 0 && currentIdx < fullQueue.lastIndex) {
            fullQueue.subList(currentIdx + 1, fullQueue.size)
        } else emptyList()
    }
    val keyedUpNext = remember(upNext) {
        val counts = HashMap<Long, Int>(upNext.size)
        upNext.map { item ->
            val occ = counts.getOrDefault(item.id, 0)
            counts[item.id] = occ + 1
            "${item.id}_$occ" to item
        }
    }

    val headerOffset = 2 // 0 = NOW PLAYING card, 1 = TRACKS IN QUEUE header
    val listState = rememberLazyListState()
    val reorderState = rememberReorderableState(
        listState = listState,
        canDragOver = { it >= headerOffset && it < headerOffset + upNext.size },
        onDragStart = {
            if (settingsManager.isHapticVibrationEnabled) {
                vibrator?.triggerLightVibration()
            }
        },
        onItemSwap = {
            if (settingsManager.isHapticVibrationEnabled) {
                vibrator?.triggerLightVibration()
            }
        },
        onDragEnd = {
            playbackManager.savePlaybackState()
        },
        onMove = { from, to ->
            val fromIdx = from - headerOffset
            val toIdx = to - headerOffset
            if (fromIdx in upNext.indices && toIdx in upNext.indices && currentIdx >= 0) {
                playbackManager.reorderQueue(fromIdx + currentIdx + 1, toIdx + currentIdx + 1, saveState = false)
            }
        }
    )

    val playBtnBg = activeAccent
    val playBtnIcon = if (activeAccent.luminance() > 0.45f) Color(0xFF141416) else Color.White
    val progressColor = activeAccent
    val trackColor = if (useDarkVisuals) Color.White.copy(alpha = 0.22f) else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .reorderableHandleHost(reorderState),
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp)
    ) {
        // Item 0: СЕЙЧАС ИГРАЕТ + Card
        item(key = "queue_now_playing_card") {
            Text(
                text = stringResource(R.string.modern_queue_now_playing),
                color = textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp,
                modifier = Modifier.padding(start = 2.dp, bottom = 10.dp)
            )
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = if (useDarkVisuals) Color(0xFF1A1A1D) else cardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        SongCoverImage(
                            coverUrl = song.coverUrl ?: song.uri,
                            contentDescription = song.title,
                            modifier = Modifier.size(52.dp),
                            shape = RoundedCornerShape(12.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                color = textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = song.artist,
                                color = textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Surface(
                            onClick = onTogglePlay,
                            shape = CircleShape,
                            color = playBtnBg,
                            modifier = Modifier
                                .size(46.dp)
                                .bounceClick()
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isPlaying) SolarIcons.PauseBold else SolarIcons.PlayBold,
                                    contentDescription = stringResource(R.string.cd_play_pause),
                                    tint = playBtnIcon,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    TrackProgressBar(
                        progress = progress,
                        onProgressChange = onProgressChange,
                        style = settingsManager.progressBarStyle,
                        isPlaying = isPlaying,
                        activeColor = progressColor,
                        trackColor = trackColor,
                        songSeed = song.id,
                        compact = true,
                        barHeight = 20.dp,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = formatDuration((song.duration * progress).toLong()),
                            color = textSecondary,
                            fontSize = 11.sp
                        )
                        Text(
                            text = formatDuration(song.duration),
                            color = textSecondary,
                            fontSize = 11.sp
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(22.dp))
        }

        // Item 1: ТРЕКИ В ОЧЕРЕДИ header
        item(key = "queue_up_next_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 2.dp, end = 2.dp, bottom = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.queue_tracks_header),
                    color = textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
                Text(
                    text = stringResource(R.string.queue_tracks_count, upNext.size),
                    color = textSecondary,
                    fontSize = 12.sp
                )
            }
        }

        // Queue items (flat dark list, NO borders, NO 3-dots, smooth drag handle to reorder)
        itemsIndexed(
            items = keyedUpNext,
            key = { _, pair -> pair.first }
        ) { index, (itemKey, item) ->
            val lazyIndex = index + headerOffset
            val isDragged = reorderState.isItemDragged(itemKey, lazyIndex)
            val isDraggedOrSettling = reorderState.isItemDraggedOrSettling(itemKey, lazyIndex)
            val rowBgColor by animateColorAsState(
                targetValue = if (isDragged) {
                    if (useDarkVisuals) Color(0xFF232329) else cardBg
                } else {
                    Color.Transparent
                },
                animationSpec = tween(180),
                label = "queueRowBg"
            )
            val handleTint by animateColorAsState(
                targetValue = if (isDragged) textPrimary else mutedIconTint,
                animationSpec = tween(180),
                label = "queueHandleTint"
            )

            Box(
                modifier = Modifier
                    .then(
                        if (isDraggedOrSettling) Modifier
                        else Modifier.animateItem(
                            fadeInSpec = null,
                            fadeOutSpec = null,
                            placementSpec = spring(
                                dampingRatio = 0.88f,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                    )
                    .reorderableItem(reorderState, itemKey, lazyIndex)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(rowBgColor)
                        .clickable { playbackManager.play(item, fromQueue = true) }
                        .padding(vertical = 7.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SongCoverImage(
                        coverUrl = item.coverUrl ?: item.uri,
                        contentDescription = item.title,
                        modifier = Modifier.size(46.dp),
                        shape = RoundedCornerShape(10.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            color = textPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = SolarIcons.MusicNote,
                                contentDescription = null,
                                tint = textSecondary,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = item.artist,
                                color = textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(42.dp)
                            .height(44.dp)
                            .reorderableHandleBounds(reorderState, itemKey),
                        contentAlignment = Alignment.CenterEnd
                    ) {
                        Icon(
                            imageVector = SolarIcons.DragHandle,
                            contentDescription = null,
                            tint = handleTint,
                            modifier = Modifier
                                .size(24.dp)
                                .padding(end = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioOutputBottomSheet(
    playbackManager: PlaybackManager,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetBg = Color(0xFF141416)
    val selectedCardBg = Color(0xFF1F1F23)
    val iconBadgeBg = Color(0xFF232328)
    val textPrimary = Color.White
    val textSecondary = Color.White.copy(alpha = 0.58f)

    val devices = remember { playbackManager.getAvailableOutputDevices() }
    val selectedId = playbackManager.selectedOutputDeviceId ?: devices.firstOrNull {
        it.name == playbackManager.currentOutputName
    }?.id ?: devices.lastOrNull { !it.isSpeaker }?.id ?: devices.firstOrNull()?.id

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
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
            Text(
                text = stringResource(R.string.output_connect_title),
                color = textPrimary,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = stringResource(R.string.output_connect_subtitle),
                color = textSecondary,
                fontSize = 14.sp
            )

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = stringResource(R.string.output_section_title),
                color = textSecondary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 10.dp)
            )

            devices.forEach { device ->
                val isSelected = device.id == selectedId
                Surface(
                    onClick = {
                        playbackManager.selectOutputDevice(device)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(18.dp),
                    color = if (isSelected) selectedCardBg else Color.Transparent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp)
                        .bounceClick(0.98f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = iconBadgeBg,
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (device.isSpeaker) SolarIcons.Smartphone else device.icon,
                                    contentDescription = null,
                                    tint = textPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = device.name,
                                color = textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = device.subtitle,
                                color = textSecondary,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                        if (isSelected) {
                            Spacer(modifier = Modifier.width(8.dp))
                            Surface(
                                shape = CircleShape,
                                color = Color.White,
                                modifier = Modifier.size(26.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = SolarIcons.Check,
                                        contentDescription = null,
                                        tint = Color(0xFF141416),
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerBottomSheet(
    playbackManager: PlaybackManager,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
        sheetState = sheetState,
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = SolarIcons.ArrowBack,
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

            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { playbackManager.startSleepTimerEndOfTrack() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = SolarIcons.MusicNote,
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
                                imageVector = SolarIcons.Check,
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

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { showCustomPicker = !showCustomPicker }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = SolarIcons.Edit,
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
                            imageVector = if (showCustomPicker) SolarIcons.ChevronDown else SolarIcons.ChevronRight,
                            contentDescription = null,
                            tint = textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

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
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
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
        sheetState = sheetState,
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = SolarIcons.ArrowBack,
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrossfadeBottomSheet(
    playbackManager: PlaybackManager,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val vibrator = remember(context) { context.getSystemService(Vibrator::class.java) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val sheetBg = Color(0xFF141414)
    val previewCardBg = Color(0xFF222224)
    val presetTrackBg = Color(0xFF1F1F21)
    val presetSelectedBg = Color(0xFF2C2C2F)
    val textPrimary = Color.White
    val textSecondary = Color(0xFF8E8E93)

    val secShort = stringResource(R.string.sleep_timer_sec_short)
    val offLabel = stringResource(R.string.player_off)

    var durationSec by remember {
        mutableIntStateOf(
            if (playbackManager.isCrossfade) playbackManager.crossfadeDurationSeconds.coerceIn(0, 12) else 0
        )
    }
    LaunchedEffect(playbackManager.isCrossfade, playbackManager.crossfadeDurationSeconds) {
        val synced = if (playbackManager.isCrossfade) playbackManager.crossfadeDurationSeconds.coerceIn(0, 12) else 0
        if (synced != durationSec) {
            durationSec = synced
        }
    }

    val sliderState = remember { SliderState((durationSec / 12f).coerceIn(0f, 1f)) }
    LaunchedEffect(durationSec) {
        sliderState.value = (durationSec / 12f).coerceIn(0f, 1f)
    }

    val overlapFraction by animateFloatAsState(
        targetValue = (durationSec / 12f) * 0.42f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "CrossfadeOverlapAnim"
    )

    val applyDuration: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, 12)
        if (clamped != durationSec) {
            durationSec = clamped
            playbackManager.setCrossfadeDuration(clamped)
            if (settingsManager.isHapticVibrationEnabled) {
                vibrator?.triggerLightVibration()
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        dragHandle = {
            BottomSheetDefaults.DragHandle(
                color = Color(0xFF3A3A3C),
                width = 36.dp,
                height = 4.dp
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 26.dp)
        ) {
            Text(
                text = stringResource(R.string.crossfade_sheet_title),
                color = textPrimary,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.crossfade_sheet_subtitle),
                color = textSecondary,
                fontSize = 15.sp
            )

            Spacer(modifier = Modifier.height(22.dp))

            // Transition overlap preview card
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = previewCardBg,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.crossfade_current_track),
                            color = textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal
                        )
                        Text(
                            text = stringResource(R.string.crossfade_next_track),
                            color = textSecondary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Normal
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(32.dp)
                    ) {
                        val barH = 6.dp.toPx()
                        val radius = CornerRadius(barH / 2f, barH / 2f)
                        val w = size.width

                        val bar1EndFrac = if (overlapFraction <= 0.001f) 0.495f else (0.50f + overlapFraction / 2f).coerceAtMost(0.75f)
                        val bar2StartFrac = if (overlapFraction <= 0.001f) 0.505f else (0.50f - overlapFraction / 2f).coerceAtLeast(0.25f)

                        val bar1Width = (w * bar1EndFrac).coerceAtLeast(barH)
                        val bar2StartX = w * bar2StartFrac
                        val bar2Width = (w - bar2StartX).coerceAtLeast(barH)

                        val brightTone = if (durationSec > 0) Color(0xFFDCDCE0) else Color(0xFFB5B5B9)
                        val midTone = if (durationSec > 0) Color(0xFF9A9AA0) else Color(0xFF7D7D82)
                        val dimTone = Color(0xFF3B3B3E)

                        if (overlapFraction > 0.005f) {
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.05f),
                                topLeft = Offset(bar2StartX, 0f),
                                size = Size((bar1Width - bar2StartX).coerceAtLeast(0f), size.height),
                                cornerRadius = CornerRadius(8.dp.toPx(), 8.dp.toPx())
                            )
                        }

                        // Current track bar (top, fades out to right)
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                0.0f to brightTone,
                                0.55f to midTone,
                                1.0f to dimTone,
                                startX = 0f,
                                endX = bar1Width
                            ),
                            topLeft = Offset(0f, 3.dp.toPx()),
                            size = Size(bar1Width, barH),
                            cornerRadius = radius
                        )

                        // Next track bar (bottom, fades in from left)
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                0.0f to dimTone,
                                0.45f to midTone,
                                1.0f to brightTone,
                                startX = bar2StartX,
                                endX = w
                            ),
                            topLeft = Offset(bar2StartX, size.height - barH - 3.dp.toPx()),
                            size = Size(bar2Width, barH),
                            cornerRadius = radius
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(26.dp))

            // Duration label + current value
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.crossfade_duration_label),
                    color = textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = if (durationSec == 0) offLabel else "$durationSec $secShort",
                    color = textPrimary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Clean thin ticked slider (0..12 seconds)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(36.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp)
                        .height(12.dp)
                ) {
                    val centerY = size.height / 2f
                    val trackH = 2.5.dp.toPx()
                    val activeFrac = (durationSec / 12f).coerceIn(0f, 1f)
                    drawRoundRect(
                        color = Color(0xFF2C2C2E),
                        topLeft = Offset(0f, centerY - trackH / 2f),
                        size = Size(size.width, trackH),
                        cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                    )
                    if (activeFrac > 0f) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(0f, centerY - trackH / 2f),
                            size = Size(size.width * activeFrac, trackH),
                            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                        )
                    }
                    val dotRadius = 1.1.dp.toPx()
                    for (i in 0..12) {
                        val x = (i / 12f) * size.width
                        val isPassed = i <= durationSec
                        drawCircle(
                            color = if (isPassed) Color.Black.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.55f),
                            radius = dotRadius,
                            center = Offset(x, centerY)
                        )
                    }
                }
                Slider(
                    state = sliderState,
                    onValueChange = { raw ->
                        val sec = (raw * 12f).roundToInt().coerceIn(0, 12)
                        sliderState.value = sec / 12f
                        applyDuration(sec)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    thumb = { _ ->
                        Box(
                            modifier = Modifier
                                .size(20.dp)
                                .background(Color.White, CircleShape)
                        )
                    },
                    colors = SliderDefaults.colors(
                        activeTrackColor = Color.Transparent,
                        inactiveTrackColor = Color.Transparent,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent
                    )
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Preset selector bar: Выкл | 3 с | 6 с | 12 с
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = presetTrackBg,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val presets = listOf(
                        0 to offLabel,
                        3 to "3 $secShort",
                        6 to "6 $secShort",
                        12 to "12 $secShort"
                    )
                    presets.forEach { (sec, label) ->
                        val isSelected = durationSec == sec
                        Surface(
                            onClick = { applyDuration(sec) },
                            shape = RoundedCornerShape(14.dp),
                            color = if (isSelected) presetSelectedBg else Color.Transparent,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .bounceClick(0.96f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = label,
                                    color = if (isSelected) textPrimary else textSecondary,
                                    fontSize = 15.sp,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            Text(
                text = stringResource(R.string.crossfade_hint),
                color = textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp
            )
        }
    }
}

@Composable
fun SwipeableAlbumCoverCarousel(
    currentSong: Song,
    previousSong: Song?,
    nextSong: Song?,
    enabled: Boolean,
    coverScale: Float = 1f,
    swipeStyle: Int = 0,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    onDoubleTap: (() -> Unit)? = null,
    onDragStateChange: ((Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
    coverContent: @Composable (song: Song, isCurrent: Boolean, modifier: Modifier) -> Unit
) {
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()
    // Signed progress: 0f = centered current track, -1f = fully transitioned to next, +1f = fully transitioned to previous
    val animProgress = remember { Animatable(0f) }
    val rubberBandX = remember { Animatable(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }
    var dragRubberX by remember { mutableFloatStateOf(0f) }
    var isCommitting by remember { mutableStateOf(false) }

    val currentPrevSong by rememberUpdatedState(previousSong)
    val currentNextSong by rememberUpdatedState(nextSong)
    val currentOnNext by rememberUpdatedState(onSwipeNext)
    val currentOnPrevious by rememberUpdatedState(onSwipePrevious)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnDragStateChange by rememberUpdatedState(onDragStateChange)
    val currentEnabled by rememberUpdatedState(enabled)

    DisposableEffect(Unit) {
        onDispose {
            currentOnDragStateChange?.invoke(false)
        }
    }

    LaunchedEffect(currentSong.id) {
        if (!isDragging && !isCommitting) {
            animProgress.snapTo(0f)
            dragProgress = 0f
            rubberBandX.snapTo(0f)
            dragRubberX = 0f
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth(),
        contentAlignment = Alignment.Center
    ) {
        val maxW = with(density) { maxWidth.toPx() }
        val maxH = with(density) { maxHeight.toPx() }
        val maxCoverCapPx = with(density) { 360.dp.toPx() }
        val coverDimPx = (minOf(maxW, maxH, maxCoverCapPx) * coverScale.coerceIn(0.65f, 1.0f)).coerceAtLeast(1f)
        val coverDimDp = with(density) { coverDimPx.toDp() }
        val maxGapDp = 12.dp
        val maxRubberPx = with(density) { 22.dp.toPx() }
        val flingVelocityPx = with(density) { 380.dp.toPx() }
        val currentCoverDimPx by rememberUpdatedState(coverDimPx)

        val liveProgress = (if (isDragging) dragProgress else animProgress.value).coerceIn(-1f, 1f)
        val liveRubberX = if (isDragging) dragRubberX else rubberBandX.value

        val finishDrag: (Float, Float, Float, Boolean) -> Unit = { startP, startRubber, velocityX, wasCancelled ->
            val dim = currentCoverDimPx.coerceAtLeast(1f)
            val commitNext = !wasCancelled && currentNextSong != null &&
                (velocityX < -flingVelocityPx || startP < -0.28f)
            val commitPrev = !wasCancelled && currentPrevSong != null &&
                (velocityX > flingVelocityPx || startP > 0.28f)

            coroutineScope.launch {
                if (abs(startRubber) > 0.5f) {
                    launch {
                        rubberBandX.snapTo(startRubber)
                        rubberBandX.animateTo(
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 420f
                            )
                        )
                        dragRubberX = 0f
                    }
                } else {
                    rubberBandX.snapTo(0f)
                    dragRubberX = 0f
                }

                animProgress.snapTo(startP)
                val velProgress = (velocityX / dim).coerceIn(-12f, 12f)
                when {
                    commitNext -> {
                        isCommitting = true
                        try {
                            animProgress.animateTo(
                                targetValue = -1f,
                                initialVelocity = velProgress.coerceAtMost(0f),
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = 420f
                                )
                            )
                            currentOnNext()
                            animProgress.snapTo(0f)
                            dragProgress = 0f
                        } finally {
                            isCommitting = false
                        }
                    }
                    commitPrev -> {
                        isCommitting = true
                        try {
                            animProgress.animateTo(
                                targetValue = 1f,
                                initialVelocity = velProgress.coerceAtLeast(0f),
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                    stiffness = 420f
                                )
                            )
                            currentOnPrevious()
                            animProgress.snapTo(0f)
                            dragProgress = 0f
                        } finally {
                            isCommitting = false
                        }
                    }
                    else -> {
                        animProgress.animateTo(
                            targetValue = 0f,
                            initialVelocity = if (wasCancelled) 0f else velProgress,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = 420f
                            )
                        )
                        dragProgress = 0f
                    }
                }
            }
        }
        val currentFinishDrag by rememberUpdatedState(finishDrag)

        val dragModifier = Modifier.pointerInput(Unit) {
            val velocityTracker = VelocityTracker()
            val touchSlop = viewConfiguration.touchSlop
            val doubleTapTimeoutMs = 300L
            val doubleTapSlopPx = 48.dp.toPx()
            var lastTapTimeMs = 0L
            var lastTapPos = Offset.Zero

            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (isCommitting) return@awaitEachGesture

                var accumX = 0f
                var accumY = 0f
                var horizontalLocked = false
                var rawTotalX = 0f
                var pointerId = down.id

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break

                    if (!change.pressed) {
                        if (horizontalLocked) {
                            change.consume()
                            lastTapTimeMs = 0L
                            val velX = velocityTracker.calculateVelocity().x
                            val sp = dragProgress
                            val sr = dragRubberX
                            isDragging = false
                            currentOnDragStateChange?.invoke(false)
                            currentFinishDrag(sp, sr, velX, false)
                        } else if (!change.isConsumed && currentOnDoubleTap != null) {
                            val dist = (change.position - lastTapPos).getDistance()
                            val dt = change.uptimeMillis - lastTapTimeMs
                            val tapDuration = change.uptimeMillis - down.uptimeMillis
                            if (tapDuration < 260L && abs(accumX) < touchSlop && abs(accumY) < touchSlop) {
                                if (lastTapTimeMs > 0L && dt in 1L..doubleTapTimeoutMs && dist < doubleTapSlopPx) {
                                    lastTapTimeMs = 0L
                                    currentOnDoubleTap?.invoke()
                                } else {
                                    lastTapTimeMs = change.uptimeMillis
                                    lastTapPos = change.position
                                }
                            } else {
                                lastTapTimeMs = 0L
                            }
                        }
                        break
                    }

                    val delta = change.position - change.previousPosition

                    if (!horizontalLocked) {
                        if (change.isConsumed) break
                        accumX += delta.x
                        accumY += delta.y

                        if (!currentEnabled) continue

                        // Yield immediately to parent vertical sheet collapse if vertical drag wins
                        if (abs(accumY) > touchSlop && abs(accumY) > abs(accumX)) {
                            break
                        }

                        // Claim horizontal swipe early (0.45x touchSlop) before parent HorizontalPager can intercept
                        if (abs(accumX) > touchSlop * 0.45f && abs(accumX) >= abs(accumY) * 0.85f) {
                            horizontalLocked = true
                            currentOnDragStateChange?.invoke(true)
                            lastTapTimeMs = 0L
                            change.consume()
                            coroutineScope.launch {
                                animProgress.stop()
                                rubberBandX.stop()
                            }
                            val dim = currentCoverDimPx.coerceAtLeast(1f)
                            val baseX = animProgress.value * dim
                            isDragging = true
                            rawTotalX = baseX + accumX
                            velocityTracker.resetTracking()
                            velocityTracker.addPosition(down.uptimeMillis, Offset(baseX, 0f))
                            velocityTracker.addPosition(change.uptimeMillis, Offset(rawTotalX, 0f))
                            when {
                                rawTotalX < 0f && currentNextSong == null -> {
                                    dragProgress = 0f
                                    dragRubberX = (rawTotalX * 0.20f).coerceAtLeast(-maxRubberPx)
                                }
                                rawTotalX > 0f && currentPrevSong == null -> {
                                    dragProgress = 0f
                                    dragRubberX = (rawTotalX * 0.20f).coerceAtMost(maxRubberPx)
                                }
                                else -> {
                                    dragRubberX = 0f
                                    dragProgress = (rawTotalX / dim).coerceIn(-1f, 1f)
                                }
                            }
                        }
                    } else {
                        change.consume()
                        rawTotalX += delta.x
                        velocityTracker.addPosition(change.uptimeMillis, Offset(rawTotalX, 0f))
                        val dim = currentCoverDimPx.coerceAtLeast(1f)
                        when {
                            rawTotalX < 0f && currentNextSong == null -> {
                                dragProgress = 0f
                                dragRubberX = (rawTotalX * 0.20f).coerceAtLeast(-maxRubberPx)
                            }
                            rawTotalX > 0f && currentPrevSong == null -> {
                                dragProgress = 0f
                                dragRubberX = (rawTotalX * 0.20f).coerceAtMost(maxRubberPx)
                            }
                            else -> {
                                dragRubberX = 0f
                                dragProgress = (rawTotalX / dim).coerceIn(-1f, 1f)
                            }
                        }
                    }
                }

                // Safety settle if pointer disappeared abnormally while locked
                if (horizontalLocked && isDragging) {
                    val sp = dragProgress
                    val sr = dragRubberX
                    isDragging = false
                    currentOnDragStateChange?.invoke(false)
                    currentFinishDrag(sp, sr, 0f, true)
                }
            }
        }

        // Full-width hit container so swiping anywhere across the cover region triggers cover morph
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(dragModifier),
            contentAlignment = Alignment.Center
        ) {
            val absP = abs(liveProgress)
            val isSplittingNext = liveProgress < -0.002f && nextSong != null
            val isSplittingPrev = liveProgress > 0.002f && previousSong != null
            val isSplitting = isSplittingNext || isSplittingPrev
            val incomingSong = when {
                isSplittingNext -> nextSong
                isSplittingPrev -> previousSong
                else -> null
            }

            when (swipeStyle) {
                1 -> {
                    // Style 1: 3D Coverflow Carousel
                    val camDist = 14f * density.density
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(coverDimDp)
                            .graphicsLayer { translationX = liveRubberX },
                        contentAlignment = Alignment.Center
                    ) {
                        if (incomingSong != null) {
                            val dir = if (isSplittingNext) 1f else -1f
                            key(incomingSong.id) {
                                Box(
                                    modifier = Modifier
                                        .size(coverDimDp)
                                        .graphicsLayer {
                                            cameraDistance = camDist
                                            translationX = dir * coverDimPx * (1f - absP) * 0.88f
                                            rotationY = -dir * 34f * (1f - absP)
                                            val sc = 0.78f + 0.22f * absP
                                            scaleX = sc
                                            scaleY = sc
                                            alpha = (0.35f + 0.65f * absP).coerceIn(0f, 1f)
                                        }
                                ) {
                                    coverContent(incomingSong, false, Modifier.fillMaxSize())
                                }
                            }
                        }
                        key(currentSong.id) {
                            Box(
                                modifier = Modifier
                                    .size(coverDimDp)
                                    .graphicsLayer {
                                        cameraDistance = camDist
                                        translationX = liveProgress * coverDimPx * 0.88f
                                        rotationY = -liveProgress * 34f
                                        val sc = 1f - 0.22f * absP
                                        scaleX = sc
                                        scaleY = sc
                                        alpha = (1f - 0.45f * absP).coerceIn(0.35f, 1f)
                                    }
                            ) {
                                coverContent(currentSong, true, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                2 -> {
                    // Style 2: Card Stack (Tinder-style top card fling + rising deck card underneath)
                    Box(
                        modifier = Modifier
                            .size(coverDimDp)
                            .graphicsLayer { translationX = liveRubberX },
                        contentAlignment = Alignment.Center
                    ) {
                        if (incomingSong != null) {
                            key(incomingSong.id) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val sc = 0.86f + 0.14f * absP
                                            scaleX = sc
                                            scaleY = sc
                                            translationY = (1f - absP) * with(density) { 18.dp.toPx() }
                                            alpha = (0.55f + 0.45f * absP).coerceIn(0f, 1f)
                                        }
                                ) {
                                    coverContent(incomingSong, false, Modifier.fillMaxSize())
                                }
                            }
                        }
                        key(currentSong.id) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        translationX = liveProgress * coverDimPx * 1.05f
                                        translationY = absP * with(density) { 16.dp.toPx() }
                                        rotationZ = liveProgress * 12f
                                        alpha = (1f - 0.65f * absP).coerceIn(0f, 1f)
                                    }
                            ) {
                                coverContent(currentSong, true, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                3 -> {
                    // Style 3: Depth Zoom Crossfade
                    Box(
                        modifier = Modifier
                            .size(coverDimDp)
                            .graphicsLayer { translationX = liveRubberX },
                        contentAlignment = Alignment.Center
                    ) {
                        if (incomingSong != null) {
                            val dir = if (isSplittingNext) 1f else -1f
                            key(incomingSong.id) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val sc = 0.80f + 0.20f * absP
                                            scaleX = sc
                                            scaleY = sc
                                            translationX = dir * (1f - absP) * coverDimPx * 0.30f
                                            alpha = absP.coerceIn(0f, 1f)
                                        }
                                ) {
                                    coverContent(incomingSong, false, Modifier.fillMaxSize())
                                }
                            }
                        }
                        key(currentSong.id) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val sc = 1f + 0.14f * absP
                                        scaleX = sc
                                        scaleY = sc
                                        translationX = liveProgress * coverDimPx * 0.30f
                                        alpha = (1f - absP).coerceIn(0f, 1f)
                                    }
                            ) {
                                coverContent(currentSong, true, Modifier.fillMaxSize())
                            }
                        }
                    }
                }
                else -> {
                    // Style 0: Classic Slide / Split Morph
                    val gapFactor = if (isSplitting) minOf(absP * 7f, (1f - absP) * 7f).coerceIn(0f, 1f) else 0f
                    val gapDp = maxGapDp * gapFactor
                    val availableDp = (coverDimDp - gapDp).coerceAtLeast(0.dp)

                    val currentWidth = if (isSplitting) availableDp * (1f - absP) else coverDimDp
                    val currentAlignment = if (isSplittingPrev) Alignment.CenterEnd else Alignment.CenterStart
                    val currentAlpha = if (isSplitting) (1f - 0.28f * absP).coerceIn(0.65f, 1f) else 1f

                    Box(
                        modifier = Modifier
                            .size(coverDimDp)
                            .graphicsLayer { translationX = liveRubberX }
                    ) {
                        if (currentWidth > 1.dp) {
                            key(currentSong.id) {
                                Box(
                                    modifier = Modifier
                                        .align(currentAlignment)
                                        .width(currentWidth)
                                        .fillMaxHeight()
                                        .clipToBounds()
                                        .graphicsLayer { alpha = currentAlpha }
                                ) {
                                    coverContent(currentSong, true, Modifier.fillMaxSize())
                                }
                            }
                        }

                        if (isSplittingNext && nextSong != null) {
                            val nextWidth = availableDp * absP
                            val inAlpha = (0.78f + 0.22f * absP).coerceIn(0.75f, 1f)
                            if (nextWidth > 1.dp) {
                                key(nextSong.id) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterEnd)
                                            .width(nextWidth)
                                            .fillMaxHeight()
                                            .clipToBounds()
                                            .graphicsLayer { alpha = inAlpha }
                                    ) {
                                        coverContent(nextSong, false, Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }

                        if (isSplittingPrev && previousSong != null) {
                            val prevWidth = availableDp * absP
                            val inAlpha = (0.78f + 0.22f * absP).coerceIn(0.75f, 1f)
                            if (prevWidth > 1.dp) {
                                key(previousSong.id) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.CenterStart)
                                            .width(prevWidth)
                                            .fillMaxHeight()
                                            .clipToBounds()
                                            .graphicsLayer { alpha = inAlpha }
                                    ) {
                                        coverContent(previousSong, false, Modifier.fillMaxSize())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Live audio-reactive visualizer for ModernFullPlayer:
 * style 1 = Pulsing Halo Ring around cover
 * style 2 = Minimalist Spectrum Bars
 * style 3 = Smooth Ambient Wave
 */
@Composable
private fun PlayerAudioVisualizer(
    style: Int,
    visualizerData: FloatArray,
    isPlaying: Boolean,
    accentColor: Color,
    secondaryColor: Color,
    modifier: Modifier = Modifier
) {
    if (style !in 1..3) return

    val hasRealSignal = isPlaying && visualizerData.isNotEmpty() && visualizerData.any { it > 0.14f }
    val infinite = rememberInfiniteTransition(label = "PlayerVisFallback")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "PlayerVisPhase"
    )
    val activeFactor by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = tween(260),
        label = "PlayerVisActive"
    )

    val bassEnergy = remember(visualizerData, hasRealSignal, phase, activeFactor) {
        if (hasRealSignal) {
            val takeN = minOf(8, visualizerData.size)
            var sum = 0f
            for (i in 0 until takeN) sum += visualizerData[i]
            ((sum / takeN.coerceAtLeast(1) - 0.1f) / 0.75f).coerceIn(0f, 1f)
        } else {
            activeFactor * (0.30f + 0.35f * ((sin(phase * 1.4f) + 1f) * 0.5f))
        }
    }
    val smoothBass by animateFloatAsState(
        targetValue = bassEnergy,
        animationSpec = tween(if (hasRealSignal) 75 else 180),
        label = "PlayerVisBass"
    )

    Canvas(modifier = modifier) {
        when (style) {
            1 -> {
                // Pulsing radial halo ring around album cover
                val center = Offset(size.width / 2f, size.height / 2f)
                val baseRadius = size.minDimension * 0.44f
                val pulseRadius = baseRadius * (1.0f + 0.14f * smoothBass)
                drawCircle(
                    brush = Brush.radialGradient(
                        0.55f to secondaryColor.copy(alpha = 0.0f),
                        0.78f to accentColor.copy(alpha = (0.14f + 0.26f * smoothBass) * activeFactor.coerceAtLeast(0.25f)),
                        1.00f to Color.Transparent,
                        center = center,
                        radius = pulseRadius * 1.18f
                    ),
                    center = center,
                    radius = pulseRadius * 1.18f
                )
                drawCircle(
                    color = accentColor.copy(alpha = (0.18f + 0.38f * smoothBass) * activeFactor.coerceAtLeast(0.2f)),
                    radius = pulseRadius,
                    center = center,
                    style = Stroke(width = (1.5f + 2.5f * smoothBass).dp.toPx())
                )
            }
            2 -> {
                // Minimalist Spectrum Bars
                val barCount = 28
                val gap = size.width * 0.012f
                val barWidth = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
                val corner = CornerRadius(barWidth / 2f, barWidth / 2f)
                for (i in 0 until barCount) {
                    val sample = if (hasRealSignal) {
                        val idx = (i * visualizerData.size / barCount).coerceIn(0, visualizerData.lastIndex)
                        ((visualizerData[idx] - 0.08f) / 0.85f).coerceIn(0f, 1f)
                    } else {
                        val centerWeight = 1f - abs((i - barCount / 2f) / (barCount / 2f)) * 0.55f
                        val wave = (sin(phase * 1.6f + i * 0.55f) + 1f) * 0.5f
                        val wave2 = (cos(phase * 0.9f - i * 0.32f) + 1f) * 0.5f
                        activeFactor * centerWeight * (0.18f + 0.72f * (wave * 0.6f + wave2 * 0.4f))
                    }
                    val h = (size.height * (0.14f + 0.84f * sample)).coerceIn(3f, size.height)
                    val x = i * (barWidth + gap)
                    val colorMix = lerp(secondaryColor, accentColor, i.toFloat() / barCount)
                    drawRoundRect(
                        color = colorMix.copy(alpha = 0.55f + 0.40f * sample),
                        topLeft = Offset(x, size.height - h),
                        size = Size(barWidth, h),
                        cornerRadius = corner
                    )
                }
            }
            3 -> {
                // Smooth Ambient Dual Wave
                val points = 40
                val midY = size.height * 0.55f
                val amp = size.height * 0.40f * (0.25f + 0.75f * smoothBass)
                val path1 = Path()
                val path2 = Path()
                for (i in 0..points) {
                    val t = i.toFloat() / points
                    val x = t * size.width
                    val env = sin(t * PI).toFloat()
                    val dataBoost = if (hasRealSignal && visualizerData.isNotEmpty()) {
                        val idx = (t * (visualizerData.size - 1)).toInt().coerceIn(0, visualizerData.lastIndex)
                        0.5f + visualizerData[idx] * 0.8f
                    } else 1f
                    val y1 = midY + sin(t * 10f + phase * 1.4f) * amp * env * dataBoost
                    val y2 = midY + cos(t * 7f - phase * 1.1f) * (amp * 0.7f) * env * dataBoost
                    if (i == 0) {
                        path1.moveTo(x, y1)
                        path2.moveTo(x, y2)
                    } else {
                        path1.lineTo(x, y1)
                        path2.lineTo(x, y2)
                    }
                }
                drawPath(
                    path = path2,
                    color = secondaryColor.copy(alpha = 0.42f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                )
                drawPath(
                    path = path1,
                    color = accentColor.copy(alpha = 0.88f),
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
        }
    }
}

/**
 * Landscape / StandBy Desk Mode for ModernFullPlayer:
 * Left pane: large cover art + live StandBy digital clock.
 * Right pane: title/artist, progress bar, transport controls, and toggleable synced lyrics.
 */
@Composable
private fun ModernLandscapeStandByLayout(
    song: Song,
    isPlaying: Boolean,
    progress: Float,
    onProgressChange: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onMinimize: () -> Unit,
    playbackManager: PlaybackManager,
    settingsManager: SettingsManager,
    coverPalette: CoverPalette,
    visualizerData: FloatArray,
    visualizerStyle: Int,
    activeAccent: Color,
    playIconTint: Color,
    textPrimary: Color,
    textSecondary: Color,
    skipIconTint: Color,
    cardBg: Color,
    isDarkTheme: Boolean,
    useDarkVisuals: Boolean,
    liveCoverShape: Int,
    liveCoverRadius: androidx.compose.ui.unit.Dp,
    liveCoverVinyl: Boolean,
    liveCoverSpin: Boolean,
    spinRotation: Float,
    liveControlsIconStyle: Int,
    liveIsControlsFilled: Boolean,
    onShareCard: () -> Unit
) {
    val context = LocalContext.current
    var showLyricsPane by remember { mutableStateOf(false) }
    var clockText by remember {
        mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
    }
    LaunchedEffect(Unit) {
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(15_000L)
        }
    }

    val activeCoverShape = when (liveCoverShape) {
        1 -> RoundedCornerShape(0.dp)
        2 -> CircleShape
        else -> RoundedCornerShape(liveCoverRadius)
    }
    val isVinylActive = liveCoverShape == 2 && liveCoverVinyl
    val isSpinActive = liveCoverShape == 2 && liveCoverSpin && isPlaying

    val coverRequest = remember(song.id, song.coverUrl, song.uri) {
        ImageRequest.Builder(context)
            .data(song.coverUrl ?: song.uri)
            .size(1000)
            .build()
    }

    Row(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left Pane: Large cover + live clock badge
        Box(
            modifier = Modifier
                .weight(0.45f)
                .fillMaxHeight(),
            contentAlignment = Alignment.Center
        ) {
            if (visualizerStyle == 1) {
                PlayerAudioVisualizer(
                    style = 1,
                    visualizerData = visualizerData,
                    isPlaying = isPlaying,
                    accentColor = activeAccent,
                    secondaryColor = coverPalette.primary,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxHeight(0.84f)
                    .aspectRatio(1f),
                contentAlignment = Alignment.Center
            ) {
                if (isVinylActive) {
                    VinylRecordAsyncCover(
                        model = coverRequest,
                        rotation = if (isSpinActive) spinRotation else 0f,
                        isPlaying = isPlaying,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Surface(
                        shape = activeCoverShape,
                        color = cardBg,
                        shadowElevation = 12.dp,
                        modifier = Modifier
                            .fillMaxSize()
                            .rotate(if (isSpinActive) spinRotation else 0f)
                    ) {
                        SongCoverImage(
                            coverUrl = coverRequest,
                            contentDescription = song.title,
                            modifier = Modifier.fillMaxSize(),
                            shape = activeCoverShape,
                            iconScale = 0.6f
                        )
                    }
                }
            }

            // StandBy Clock pill top-left
            Surface(
                shape = CircleShape,
                color = cardBg.copy(alpha = 0.84f),
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Text(
                    text = clockText,
                    color = textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Right Pane: Top actions + Controls OR Synced Lyrics
        Column(
            modifier = Modifier
                .weight(0.55f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar: Minimize, Lyrics/Controls toggle, Share Card
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onMinimize,
                    modifier = Modifier.size(38.dp).bounceClick()
                ) {
                    Icon(
                        imageVector = SolarIcons.ChevronDown,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = textPrimary,
                        modifier = Modifier.size(26.dp)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(
                        onClick = { showLyricsPane = !showLyricsPane },
                        shape = CircleShape,
                        color = if (showLyricsPane) activeAccent.copy(alpha = 0.22f) else cardBg,
                        modifier = Modifier.bounceClick(0.95f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = if (showLyricsPane) SolarIcons.PlayCircle else SolarIcons.Lyrics,
                                contentDescription = null,
                                tint = if (showLyricsPane) activeAccent else textPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(if (showLyricsPane) R.string.landscape_show_controls else R.string.landscape_show_lyrics),
                                color = if (showLyricsPane) activeAccent else textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Surface(
                        onClick = onShareCard,
                        shape = CircleShape,
                        color = cardBg,
                        modifier = Modifier.size(34.dp).bounceClick(0.95f)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = SolarIcons.Reply,
                                contentDescription = stringResource(R.string.share_quote_card),
                                tint = textPrimary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }
                }
            }

            if (showLyricsPane) {
                CoverLyricsView(
                    song = song,
                    playbackManager = playbackManager,
                    isDarkTheme = isDarkTheme,
                    hasBlurBackground = useDarkVisuals,
                    isGradientEnabled = settingsManager.playerBackgroundMode == 1,
                    isAmoled = settingsManager.useAmoledPitchBlack,
                    activeAccent = activeAccent,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                )
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = song.title,
                        color = textPrimary,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee()
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = song.artist,
                        color = textSecondary,
                        fontSize = 15.sp,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee()
                    )
                    if (visualizerStyle == 2 || visualizerStyle == 3) {
                        Spacer(modifier = Modifier.height(10.dp))
                        PlayerAudioVisualizer(
                            style = visualizerStyle,
                            visualizerData = visualizerData,
                            isPlaying = isPlaying,
                            accentColor = activeAccent,
                            secondaryColor = coverPalette.primary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
                        )
                    }
                }

                // Progress bar + timestamps
                Column(modifier = Modifier.fillMaxWidth()) {
                    TrackProgressBar(
                        progress = progress,
                        onProgressChange = onProgressChange,
                        style = settingsManager.progressBarStyle,
                        isPlaying = isPlaying,
                        activeColor = activeAccent,
                        trackColor = textPrimary.copy(alpha = 0.16f),
                        songSeed = song.id,
                        barHeight = 28.dp,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        val elapsedMs = (song.duration * progress).toLong()
                        Text(text = formatDuration(elapsedMs), color = textSecondary, fontSize = 12.sp)
                        Text(text = formatDuration(song.duration), color = textSecondary, fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Transport controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { playbackManager.toggleShuffle() }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = SolarIcons.Shuffle,
                            contentDescription = null,
                            tint = if (playbackManager.isShuffle) activeAccent else textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp).bounceClick()) {
                        ReusableSkipIcon(
                            isNext = false,
                            controlsIconStyle = liveControlsIconStyle,
                            isControlsFilled = liveIsControlsFilled,
                            tint = skipIconTint,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    Surface(
                        onClick = onTogglePlay,
                        shape = CircleShape,
                        color = activeAccent,
                        modifier = Modifier.size(60.dp).bounceClick()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (isPlaying) SolarIcons.PauseBold else SolarIcons.PlayBold,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                tint = playIconTint,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                    IconButton(onClick = onNext, modifier = Modifier.size(48.dp).bounceClick()) {
                        ReusableSkipIcon(
                            isNext = true,
                            controlsIconStyle = liveControlsIconStyle,
                            isControlsFilled = liveIsControlsFilled,
                            tint = skipIconTint,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                    IconButton(onClick = { playbackManager.toggleRepeatMode() }, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = if (playbackManager.repeatMode == 1) SolarIcons.RepeatOne else SolarIcons.Repeat,
                            contentDescription = null,
                            tint = if (playbackManager.repeatMode > 0) activeAccent else textSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ModernLyricsTab(
    song: Song,
    playbackManager: PlaybackManager,
    isPlaying: Boolean,
    isDarkTheme: Boolean,
    hasBlurBackground: Boolean,
    isGradientEnabled: Boolean,
    isAmoled: Boolean,
    cardBg: Color,
    textPrimary: Color,
    textSecondary: Color,
    activeAccent: Color,
    useDarkVisuals: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    val playBtnBg = activeAccent
    val playBtnIcon = if (activeAccent.luminance() > 0.45f) Color(0xFF141416) else Color.White

    Column(
        modifier = Modifier.fillMaxSize()
    ) {
        CoverLyricsView(
            song = song,
            playbackManager = playbackManager,
            isDarkTheme = isDarkTheme,
            hasBlurBackground = hasBlurBackground,
            isGradientEnabled = isGradientEnabled,
            isAmoled = isAmoled,
            activeAccent = activeAccent,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(8.dp))

        // Compact playback footer while reading lyrics
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = if (useDarkVisuals) Color(0xFF1A1A1D) else cardBg,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SongCoverImage(
                    coverUrl = song.coverUrl ?: song.uri,
                    contentDescription = song.title,
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(10.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        color = textPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song.artist,
                        color = textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onPrevious,
                    modifier = Modifier.size(36.dp).bounceClick()
                ) {
                    Icon(
                        imageVector = SolarIcons.SkipPreviousBold,
                        contentDescription = "Previous",
                        tint = textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
                Surface(
                    onClick = onTogglePlay,
                    shape = CircleShape,
                    color = playBtnBg,
                    modifier = Modifier.size(40.dp).bounceClick()
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (isPlaying) SolarIcons.PauseBold else SolarIcons.PlayBold,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = playBtnIcon,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onNext,
                    modifier = Modifier.size(36.dp).bounceClick()
                ) {
                    Icon(
                        imageVector = SolarIcons.SkipNextBold,
                        contentDescription = "Next",
                        tint = textPrimary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }
    }
}

package com.demonlab.lune.ui.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.demonlab.lune.R
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.ui.components.AppBlurBackdrop
import com.demonlab.lune.ui.components.BouncySwitch
import com.demonlab.lune.ui.components.ProgressBarStyle
import com.demonlab.lune.ui.components.TrackProgressBar
import com.demonlab.lune.ui.icons.SolarIcons
import com.demonlab.lune.ui.player.PlayerGradientBackground
import com.demonlab.lune.ui.player.ReusableSkipIcon
import com.demonlab.lune.ui.player.rememberCoverPalette
import com.demonlab.lune.ui.theme.LuneTheme
import com.demonlab.lune.ui.theme.getControlsPrimaryColor
import com.demonlab.lune.ui.utils.bounceClick
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

class PlayerCustomizationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settingsManager = SettingsManager.getInstance(this)
        enableEdgeToEdge()
        setContent {
            val themeMode = settingsManager.themeMode
            val systemInDarkTheme = isSystemInDarkTheme()
            val targetDarkTheme = when (themeMode) {
                1 -> false
                2 -> true
                else -> systemInDarkTheme
            }

            var useCustomColors by remember { mutableStateOf(settingsManager.useCustomColors) }
            var customColorPalette by remember { mutableIntStateOf(settingsManager.customColorPalette) }
            var useAmoledPitchBlack by remember { mutableStateOf(settingsManager.useAmoledPitchBlack) }

            val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                    if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                        useCustomColors = settingsManager.useCustomColors
                        customColorPalette = settingsManager.customColorPalette
                        useAmoledPitchBlack = settingsManager.useAmoledPitchBlack
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LuneTheme(
                darkTheme = targetDarkTheme,
                useCustomColors = useCustomColors,
                customColorPalette = customColorPalette,
                useAmoledPitchBlack = useAmoledPitchBlack
            ) {
                PlayerCustomizationScreen(
                    onBack = { finish() },
                    settingsManager = settingsManager
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerCustomizationScreen(
    onBack: () -> Unit,
    settingsManager: SettingsManager
) {
    val context = LocalContext.current
    val playbackManager = remember { PlaybackManager.getInstance(context) }
    val currentSong = playbackManager.currentSong
    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val hasBlurBackground = settingsManager.isBlurEnabled &&
        ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))
    val isBlurActive = hasBlurBackground && currentSong != null
    val useDark = isDarkTheme || hasBlurBackground
    val useAmoled = settingsManager.useAmoledPitchBlack

    // Monochrome palette matching SettingsActivity & WidgetCustomizationActivity
    val screenBg = when {
        isBlurActive -> Color.Transparent
        isDarkTheme && useAmoled -> Color.Black
        isDarkTheme -> Color(0xFF0A0A0A)
        else -> Color(0xFFF3F3F5)
    }
    val cardBg = when {
        hasBlurBackground && isDarkTheme -> Color(0xFF1B1B1B).copy(alpha = 0.88f)
        hasBlurBackground -> Color.Black.copy(alpha = 0.22f)
        isDarkTheme -> Color(0xFF1B1B1B)
        else -> Color.White
    }
    val cardBorder = if (useDark) Color(0xFF262626) else Color(0xFFE5E5EA)
    val tileInactiveBg = if (useDark) Color(0xFF262626) else Color(0xFFF0F0F4)
    val tileActiveBg = if (useDark) Color.White else Color(0xFF141416)
    val tileActiveFg = if (useDark) Color(0xFF111113) else Color.White
    val tileInactiveFg = if (useDark) Color(0xFFD0D0D5) else Color(0xFF3A3A3C)
    val titleColor = if (useDark) Color.White else Color(0xFF111113)
    val subColor = if (useDark) Color(0xFF8E8E93) else Color(0xFF6E6E73)
    val trackBg = if (useDark) Color(0xFF262626) else Color(0xFFEAEAEF)

    var playerStyle by remember { mutableIntStateOf(settingsManager.playerStyle) }
    var playerBackgroundMode by remember { mutableIntStateOf(settingsManager.playerBackgroundMode) }
    var coverShape by remember { mutableIntStateOf(settingsManager.coverShape) }
    var coverScale by remember { mutableFloatStateOf(settingsManager.coverScale) }
    var coverCornerRadius by remember { mutableIntStateOf(settingsManager.playerCoverCornerRadius) }
    var coverAmbientGlow by remember { mutableStateOf(settingsManager.playerCoverAmbientGlow) }
    var coverSpin by remember { mutableStateOf(settingsManager.coverSpin) }
    var coverVinylEffect by remember { mutableStateOf(settingsManager.coverVinylEffect) }

    var progressBarStyle by remember { mutableIntStateOf(settingsManager.progressBarStyle) }

    var controlsIconStyle by remember { mutableIntStateOf(settingsManager.controlsIconStyle) }
    var isControlsFilled by remember { mutableStateOf(settingsManager.isControlsFilled) }
    var useCustomControlsColor by remember { mutableStateOf(settingsManager.useCustomControlsColor) }
    var controlsColorPalette by remember { mutableIntStateOf(settingsManager.controlsColorPalette) }

    var showQuickCards by remember { mutableStateOf(settingsManager.playerShowQuickCards) }
    var showOutputBar by remember { mutableStateOf(settingsManager.playerShowOutputBar) }
    var showAudioBadge by remember { mutableStateOf(settingsManager.isBitrateOnPlayer) }
    var showRemainingTime by remember { mutableStateOf(settingsManager.playerShowRemainingTime) }
    var doubleTapAction by remember { mutableIntStateOf(settingsManager.playerDoubleTapCoverAction) }

    var isOnlineLyricsEnabled by remember { mutableStateOf(settingsManager.isOnlineLyricsEnabled) }
    var lyricsFontSize by remember { mutableIntStateOf(settingsManager.lyricsFontSize) }
    var lyricsKeepScreenOn by remember { mutableStateOf(settingsManager.lyricsKeepScreenOn) }
    var isLyricsOnCoverEnabled by remember { mutableStateOf(settingsManager.isLyricsOnCoverEnabled) }
    var lyricsBlurInactive by remember { mutableStateOf(settingsManager.lyricsBlurInactive) }
    var lyricsKaraokeFill by remember { mutableStateOf(settingsManager.lyricsKaraokeFill) }
    var coverSwipeStyle by remember { mutableIntStateOf(settingsManager.coverSwipeStyle) }
    var playerVisualizerStyle by remember { mutableIntStateOf(settingsManager.playerVisualizerStyle) }
    var miniPlayerStyle by remember { mutableIntStateOf(settingsManager.miniPlayerStyle) }
    var playerOpenAnimation by remember { mutableIntStateOf(settingsManager.playerOpenAnimation) }
    var playlistCoverStyle by remember { mutableIntStateOf(settingsManager.playlistCoverStyle) }
    var gridColumns by remember { mutableIntStateOf(settingsManager.gridColumns) }
    var listDensity by remember { mutableIntStateOf(settingsManager.listDensity) }

    var useQuickPlayer by remember { mutableStateOf(settingsManager.useQuickPlayer) }
    var isGesturesEnabled by remember { mutableStateOf(settingsManager.isGesturesEnabled) }
    var swipeUpAction by remember { mutableIntStateOf(settingsManager.swipeUpAction) }
    var showSwipeUpOptions by remember { mutableStateOf(false) }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val infiniteTransition = rememberInfiniteTransition(label = "CoverSpinRotation")
    val rotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(12000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "SpinAnimation"
    )

    val activeAccent = if (useCustomControlsColor) {
        val chosen = getControlsPrimaryColor(true, controlsColorPalette, isDarkTheme)
        if (useDark && chosen.luminance() < 0.08f) Color.White else chosen
    } else {
        if (useDark) Color(0xFFADC6FF) else MaterialTheme.colorScheme.primary
    }
    val playIconTint = if (activeAccent.luminance() > 0.45f) Color(0xFF0E1116) else Color.White
    val previewPalette = rememberCoverPalette(song = currentSong, isDarkTheme = isDarkTheme)

    val previewUseDark = isDarkTheme || playerBackgroundMode == 2
    val previewBaseBg = when {
        playerBackgroundMode == 0 -> if (isDarkTheme) Color.Black else Color.White
        isDarkTheme -> Color.Black
        else -> Color(0xFF101014)
    }
    val previewTextPrimary = if (previewUseDark || playerBackgroundMode == 1) Color.White else Color(0xFF111113)
    val previewTextSecondary = if (previewUseDark || playerBackgroundMode == 1) {
        Color.White.copy(alpha = 0.62f)
    } else {
        Color(0xFF6E6E73)
    }
    val previewProgressTrack = if (previewUseDark || playerBackgroundMode == 1) {
        Color.White.copy(alpha = 0.22f)
    } else {
        Color.Black.copy(alpha = 0.14f)
    }
    val previewChipBg = if (previewUseDark || playerBackgroundMode == 1) {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color.Black.copy(alpha = 0.07f)
    }

    AppBlurBackdrop(
        hasBlurBackground = hasBlurBackground,
        isDarkTheme = isDarkTheme,
        currentSong = currentSong
    ) {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
            containerColor = screenBg,
            topBar = {
                LargeTopAppBar(
                    title = {
                        Text(
                            stringResource(R.string.player_customization),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.headlineLarge,
                            color = titleColor
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.bounceClick()
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = cardBg,
                                border = BorderStroke(1.dp, cardBorder),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        SolarIcons.ArrowBack,
                                        contentDescription = stringResource(R.string.cd_back),
                                        tint = titleColor,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                    },
                    scrollBehavior = scrollBehavior,
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = screenBg,
                        scrolledContainerColor = screenBg,
                        titleContentColor = titleColor
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // Unified Live Preview Card
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = previewBaseBg,
                    border = BorderStroke(1.dp, cardBorder)
                ) {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        when (playerBackgroundMode) {
                            1 -> {
                                PlayerGradientBackground(
                                    colors = previewPalette,
                                    hasBlurBackground = false,
                                    isDarkTheme = isDarkTheme,
                                    alpha = 0.85f,
                                    modifier = Modifier.matchParentSize()
                                )
                            }
                            2 -> {
                                val blurModel = remember(currentSong?.id, currentSong?.coverUrl, currentSong?.uri) {
                                    ImageRequest.Builder(context)
                                        .data(currentSong?.coverUrl ?: currentSong?.uri ?: R.drawable.mploc_artwork_fallback)
                                        .size(200, 200)
                                        .fallback(R.drawable.mploc_artwork_fallback)
                                        .error(R.drawable.mploc_artwork_fallback)
                                        .build()
                                }
                                AsyncImage(
                                    model = blurModel,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .blur(45.dp)
                                        .alpha(0.32f)
                                )
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(Color.Black.copy(alpha = 0.56f))
                                )
                            }
                            3 -> {
                                com.demonlab.lune.ui.player.BreathingMeshBackground(
                                    colors = previewPalette,
                                    isDarkTheme = isDarkTheme,
                                    modifier = Modifier.matchParentSize()
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = stringResource(R.string.cover_preview),
                                style = MaterialTheme.typography.labelMedium,
                                color = previewTextSecondary
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            // Live Cover Preview
                            val mockCoverPainter = painterResource(R.drawable.mploc_logo_transparent)
                            val mockVinylPainter = painterResource(R.drawable.mploc_artwork_fallback)
                            Box(
                                modifier = Modifier.size(188.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (coverAmbientGlow) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize(1.08f)
                                            .background(
                                                Brush.radialGradient(
                                                    colors = listOf(
                                                        previewPalette.primary.copy(alpha = 0.42f),
                                                        previewPalette.primary.copy(alpha = 0.14f),
                                                        Color.Transparent
                                                    )
                                                )
                                            )
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .size(164.dp)
                                        .scale(coverScale),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (coverShape == 2 && coverVinylEffect) {
                                        VinylRecordCover(
                                            painter = mockVinylPainter,
                                            rotation = if (coverSpin) rotation else 0f,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        val activeShape = when (coverShape) {
                                            1 -> RoundedCornerShape(0.dp)
                                            2 -> CircleShape
                                            else -> RoundedCornerShape(coverCornerRadius.dp)
                                        }
                                        Surface(
                                            shape = activeShape,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .rotate(if (coverShape == 2 && coverSpin) rotation else 0f),
                                            color = Color(0xFF111114),
                                            tonalElevation = 0.dp
                                        ) {
                                            Image(
                                                painter = mockCoverPainter,
                                                contentDescription = null,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(26.dp),
                                                contentScale = ContentScale.Fit
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            // Song Info
                            Text(
                                text = currentSong?.title?.takeIf { it.isNotBlank() } ?: "Starlight Sonata",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                color = previewTextPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = currentSong?.artist?.takeIf { it.isNotBlank() } ?: "MPLoc",
                                style = MaterialTheme.typography.bodySmall,
                                color = previewTextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )

                            Spacer(modifier = Modifier.height(16.dp))

                            // Live Progress Bar Preview (interactive)
                            var previewProgress by remember { mutableFloatStateOf(0.37f) }

                            TrackProgressBar(
                                progress = previewProgress,
                                onProgressChange = { previewProgress = it },
                                style = progressBarStyle,
                                isPlaying = true,
                                activeColor = activeAccent,
                                trackColor = previewProgressTrack,
                                songSeed = 42L,
                                barHeight = 28.dp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 6.dp)
                            )

                            Spacer(modifier = Modifier.height(4.dp))

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp)
                            ) {
                                Text(
                                    text = "1:24",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = previewTextSecondary,
                                    modifier = Modifier.align(Alignment.CenterStart)
                                )
                                if (showAudioBadge) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = previewChipBg,
                                        modifier = Modifier.align(Alignment.Center)
                                    ) {
                                        Text(
                                            text = "FLAC • 984 kbps",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = previewTextSecondary,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = if (showRemainingTime) "-2:21" else "3:45",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = previewTextSecondary,
                                    modifier = Modifier.align(Alignment.CenterEnd)
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            // Live Controls Preview
                            var mockIsPlaying by remember { mutableStateOf(false) }
                            var mockShowLabel by remember { mutableStateOf(false) }
                            var mockFirstComp by remember { mutableStateOf(true) }
                            var mockTrigger by remember { mutableIntStateOf(0) }

                            LaunchedEffect(mockIsPlaying, mockTrigger) {
                                if (mockFirstComp) {
                                    mockFirstComp = false
                                    return@LaunchedEffect
                                }
                                mockShowLabel = true
                                delay(1200L)
                                mockShowLabel = false
                            }

                            val mockPlayWidth by animateDpAsState(
                                targetValue = if (mockShowLabel) 148.dp else 92.dp,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow
                                ),
                                label = "MockPlayWidth"
                            )

                            val skipContainerColor = if (useCustomControlsColor) {
                                activeAccent.copy(alpha = 0.18f)
                            } else {
                                previewChipBg
                            }
                            val skipIconTint = if (useCustomControlsColor) activeAccent else previewTextPrimary

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = skipContainerColor,
                                    modifier = Modifier.size(62.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        ReusableSkipIcon(
                                            isNext = false,
                                            controlsIconStyle = controlsIconStyle,
                                            isControlsFilled = isControlsFilled,
                                            tint = skipIconTint,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }

                                Surface(
                                    onClick = {
                                        mockTrigger++
                                        mockIsPlaying = !mockIsPlaying
                                    },
                                    shape = RoundedCornerShape(28.dp),
                                    color = activeAccent,
                                    modifier = Modifier
                                        .height(62.dp)
                                        .width(mockPlayWidth)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.fillMaxSize()
                                    ) {
                                        Row(
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (mockIsPlaying) SolarIcons.PauseBold else SolarIcons.PlayBold,
                                                contentDescription = null,
                                                tint = playIconTint,
                                                modifier = Modifier.size(32.dp)
                                            )
                                            AnimatedVisibility(
                                                visible = mockShowLabel,
                                                enter = fadeIn(animationSpec = spring(stiffness = Spring.StiffnessMediumLow)) +
                                                    expandHorizontally(
                                                        expandFrom = Alignment.Start,
                                                        animationSpec = spring(
                                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                                            stiffness = Spring.StiffnessMediumLow
                                                        )
                                                    ),
                                                exit = fadeOut(animationSpec = tween(150)) +
                                                    shrinkHorizontally(
                                                        shrinkTowards = Alignment.Start,
                                                        animationSpec = spring(stiffness = Spring.StiffnessMedium)
                                                    )
                                            ) {
                                                Text(
                                                    text = stringResource(
                                                        if (mockIsPlaying) R.string.play_state_play else R.string.play_state_pause
                                                    ),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = playIconTint,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Clip,
                                                    modifier = Modifier.padding(start = 6.dp, end = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = skipContainerColor,
                                    modifier = Modifier.size(62.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        ReusableSkipIcon(
                                            isNext = true,
                                            controlsIconStyle = controlsIconStyle,
                                            isControlsFilled = isControlsFilled,
                                            tint = skipIconTint,
                                            modifier = Modifier.size(30.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 1. Player Style (Classic vs Modern)
                SettingsSection(title = stringResource(R.string.player_style_title)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val styles = listOf(
                                0 to (stringResource(R.string.player_style_classic) to SolarIcons.MusicNote),
                                1 to (stringResource(R.string.player_style_modern) to SolarIcons.Category)
                            )
                            styles.forEach { (idx, data) ->
                                val (label, icon) = data
                                val isSelected = playerStyle == idx
                                MonochromeOptionTile(
                                    label = label,
                                    icon = icon,
                                    selected = isSelected,
                                    activeBg = tileActiveBg,
                                    activeFg = tileActiveFg,
                                    inactiveBg = tileInactiveBg,
                                    inactiveFg = tileInactiveFg,
                                    onClick = {
                                        playerStyle = idx
                                        settingsManager.playerStyle = idx
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 2. Player Background (Pure Black / Gradient / Blur)
                SettingsSection(title = stringResource(R.string.player_background_section)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val bgModes = listOf(
                                Triple(0, stringResource(R.string.player_bg_pure_black), SolarIcons.DarkMode),
                                Triple(1, stringResource(R.string.player_bg_gradient), SolarIcons.Gradient),
                                Triple(2, stringResource(R.string.player_bg_blur), SolarIcons.Blur),
                                Triple(3, stringResource(R.string.player_bg_mesh), SolarIcons.Sparkles)
                            )
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                bgModes.chunked(2).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        rowItems.forEach { (mode, label, icon) ->
                                            MonochromeOptionTile(
                                                label = label,
                                                icon = icon,
                                                selected = playerBackgroundMode == mode,
                                                activeBg = tileActiveBg,
                                                activeFg = tileActiveFg,
                                                inactiveBg = tileInactiveBg,
                                                inactiveFg = tileInactiveFg,
                                                onClick = {
                                                    playerBackgroundMode = mode
                                                    settingsManager.playerBackgroundMode = mode
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 2b. Cover Swipe Animation & Audio Visualizer
                SettingsSection(title = stringResource(R.string.cover_swipe_style_title)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.cover_swipe_style_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0 to stringResource(R.string.cover_swipe_slide),
                                    1 to stringResource(R.string.cover_swipe_coverflow),
                                    2 to stringResource(R.string.cover_swipe_stack),
                                    3 to stringResource(R.string.cover_swipe_zoom)
                                ),
                                selected = coverSwipeStyle,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    coverSwipeStyle = it
                                    settingsManager.coverSwipeStyle = it
                                }
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 22.dp, bottomEnd = 22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.player_visualizer_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0 to stringResource(R.string.player_visualizer_off),
                                    1 to stringResource(R.string.player_visualizer_halo),
                                    2 to stringResource(R.string.player_visualizer_bars),
                                    3 to stringResource(R.string.player_visualizer_wave)
                                ),
                                selected = playerVisualizerStyle,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    playerVisualizerStyle = it
                                    settingsManager.playerVisualizerStyle = it
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 3. Cover Shape, Roundness, Size, Glow & Circular Effects
                SettingsSection(title = stringResource(R.string.cover_shape_title)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 18.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val shapes = listOf(
                                0 to (stringResource(R.string.shape_default) to RoundedCornerShape(10.dp)),
                                1 to (stringResource(R.string.shape_square) to RoundedCornerShape(0.dp)),
                                2 to (stringResource(R.string.shape_circular) to CircleShape)
                            )
                            shapes.forEach { (index, data) ->
                                val (label, shape) = data
                                val isSelected = coverShape == index
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .bounceClick()
                                        .clickable {
                                            coverShape = index
                                            settingsManager.coverShape = index
                                        }
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected) tileActiveBg else tileInactiveBg,
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                            Surface(
                                                shape = shape,
                                                color = if (isSelected) tileActiveFg else tileInactiveFg,
                                                modifier = Modifier.size(30.dp)
                                            ) {}
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) titleColor else subColor
                                    )
                                }
                            }
                        }
                    }

                    // Corner radius slider (visible for rounded default cover)
                    AnimatedVisibility(
                        visible = coverShape == 0,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp),
                            shape = RoundedCornerShape(0.dp),
                            color = cardBg,
                            tonalElevation = 0.dp
                        ) {
                            Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.player_cover_radius),
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.Medium,
                                            color = titleColor
                                        )
                                        Text(
                                            text = stringResource(R.string.player_cover_radius_desc),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = subColor
                                        )
                                    }
                                    Text(
                                        text = "${coverCornerRadius} dp",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = titleColor
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Slider(
                                    value = coverCornerRadius.toFloat(),
                                    onValueChange = {
                                        val next = it.roundToInt().coerceIn(4, 32)
                                        coverCornerRadius = next
                                        settingsManager.playerCoverCornerRadius = next
                                    },
                                    valueRange = 4f..32f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = tileActiveBg,
                                        activeTrackColor = tileActiveBg,
                                        inactiveTrackColor = tileInactiveBg
                                    )
                                )
                            }
                        }
                    }

                    // Cover Size selector
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(0.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.cover_size),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0.70f to "70%",
                                    0.85f to "85%",
                                    1.0f to "100%"
                                ),
                                selected = coverScale,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    coverScale = it
                                    settingsManager.coverScale = it
                                }
                            )
                        }
                    }

                    // Ambient Glow switch
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.player_cover_glow),
                        supportingText = stringResource(R.string.player_cover_glow_desc),
                        icon = SolarIcons.Sparkles,
                        position = if (coverShape == 2) SectionPosition.MIDDLE else SectionPosition.LAST,
                        trailingContent = {
                            BouncySwitch(
                                checked = coverAmbientGlow,
                                onCheckedChange = {
                                    coverAmbientGlow = it
                                    settingsManager.playerCoverAmbientGlow = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (coverAmbientGlow) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    // Circular Effects (visible when coverShape == 2)
                    AnimatedVisibility(
                        visible = coverShape == 2,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column {
                            SettingsPreferenceItem(
                                headlineText = stringResource(R.string.cover_spin),
                                supportingText = stringResource(R.string.cover_spin_desc),
                                icon = SolarIcons.Refresh,
                                position = SectionPosition.MIDDLE,
                                trailingContent = {
                                    BouncySwitch(
                                        checked = coverSpin,
                                        onCheckedChange = {
                                            coverSpin = it
                                            settingsManager.coverSpin = it
                                        },
                                        thumbContent = {
                                            Icon(
                                                imageVector = if (coverSpin) SolarIcons.Check else SolarIcons.Close,
                                                contentDescription = null,
                                                modifier = Modifier.size(SwitchDefaults.IconSize)
                                            )
                                        }
                                    )
                                }
                            )
                            SettingsPreferenceItem(
                                headlineText = stringResource(R.string.cover_vinyl),
                                supportingText = stringResource(R.string.cover_vinyl_desc),
                                icon = SolarIcons.Album,
                                position = SectionPosition.LAST,
                                trailingContent = {
                                    BouncySwitch(
                                        checked = coverVinylEffect,
                                        onCheckedChange = {
                                            coverVinylEffect = it
                                            settingsManager.coverVinylEffect = it
                                        },
                                        thumbContent = {
                                            Icon(
                                                imageVector = if (coverVinylEffect) SolarIcons.Check else SolarIcons.Close,
                                                contentDescription = null,
                                                modifier = Modifier.size(SwitchDefaults.IconSize)
                                            )
                                        }
                                    )
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 4. Progress Bar Style (6 styles in 2x3 monochrome grid)
                SettingsSection(title = stringResource(R.string.progress_bar_style_title)) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val cardShape = RoundedCornerShape(16.dp)
                            val styleRows = ProgressBarStyle.ALL.chunked(2)

                            styleRows.forEach { rowStyles ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    rowStyles.forEach { styleId ->
                                        val isSelected = progressBarStyle == styleId
                                        val tileBg = if (isSelected) tileActiveBg else tileInactiveBg
                                        val fg = if (isSelected) tileActiveFg else tileInactiveFg
                                        val barTrack = if (isSelected) {
                                            tileActiveFg.copy(alpha = 0.24f)
                                        } else {
                                            if (useDark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.12f)
                                        }

                                        Surface(
                                            onClick = {
                                                progressBarStyle = styleId
                                                settingsManager.progressBarStyle = styleId
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .bounceClick(0.96f)
                                                .clip(cardShape),
                                            shape = cardShape,
                                            color = tileBg
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = stringResource(ProgressBarStyle.nameRes(styleId)),
                                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                        style = MaterialTheme.typography.titleSmall,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        color = fg,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Surface(
                                                        shape = CircleShape,
                                                        color = if (isSelected) tileActiveFg else Color.Transparent,
                                                        border = if (!isSelected) {
                                                            BorderStroke(1.5.dp, subColor.copy(alpha = 0.5f))
                                                        } else null,
                                                        modifier = Modifier.size(18.dp)
                                                    ) {
                                                        if (isSelected) {
                                                            Box(contentAlignment = Alignment.Center) {
                                                                Icon(
                                                                    imageVector = SolarIcons.Check,
                                                                    contentDescription = null,
                                                                    tint = tileActiveBg,
                                                                    modifier = Modifier.size(12.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                                Spacer(modifier = Modifier.height(10.dp))
                                                TrackProgressBar(
                                                    progress = 0.62f,
                                                    onProgressChange = {},
                                                    style = styleId,
                                                    isPlaying = isSelected,
                                                    activeColor = fg,
                                                    trackColor = barTrack,
                                                    songSeed = 42L,
                                                    interactive = false,
                                                    compact = true,
                                                    barHeight = 22.dp,
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 5. Player Interface (new settings)
                SettingsSection(title = stringResource(R.string.player_interface_section)) {
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.player_show_quick_cards),
                        supportingText = stringResource(R.string.player_show_quick_cards_desc),
                        icon = SolarIcons.Category,
                        position = SectionPosition.FIRST,
                        trailingContent = {
                            BouncySwitch(
                                checked = showQuickCards,
                                onCheckedChange = {
                                    showQuickCards = it
                                    settingsManager.playerShowQuickCards = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (showQuickCards) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.player_show_output_bar),
                        supportingText = stringResource(R.string.player_show_output_bar_desc),
                        icon = SolarIcons.Headphones,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = showOutputBar,
                                onCheckedChange = {
                                    showOutputBar = it
                                    settingsManager.playerShowOutputBar = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (showOutputBar) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.player_show_audio_badge),
                        supportingText = stringResource(R.string.player_show_audio_badge_desc),
                        icon = SolarIcons.HighQuality,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = showAudioBadge,
                                onCheckedChange = {
                                    showAudioBadge = it
                                    settingsManager.isBitrateOnPlayer = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (showAudioBadge) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.player_show_remaining_time),
                        supportingText = stringResource(R.string.player_show_remaining_time_desc),
                        icon = SolarIcons.Clock,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = showRemainingTime,
                                onCheckedChange = {
                                    showRemainingTime = it
                                    settingsManager.playerShowRemainingTime = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (showRemainingTime) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.player_double_tap_cover),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0 to stringResource(R.string.player_double_tap_play_pause),
                                    1 to stringResource(R.string.player_double_tap_favorite),
                                    2 to stringResource(R.string.player_double_tap_off)
                                ),
                                selected = doubleTapAction,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    doubleTapAction = it
                                    settingsManager.playerDoubleTapCoverAction = it
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 6. Controls Button Style & Color
                SettingsSection(title = stringResource(R.string.controls_style_title)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 18.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val styles = listOf(
                                0 to stringResource(R.string.shape_default),
                                1 to "Play 2",
                                2 to "Play 3"
                            )
                            styles.forEach { (index, label) ->
                                val isSelected = controlsIconStyle == index
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .bounceClick()
                                        .clickable {
                                            controlsIconStyle = index
                                            settingsManager.controlsIconStyle = index
                                        }
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected) tileActiveBg else tileInactiveBg,
                                        modifier = Modifier.size(64.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                            ReusableSkipIcon(
                                                isNext = true,
                                                controlsIconStyle = index,
                                                isControlsFilled = isControlsFilled,
                                                tint = if (isSelected) tileActiveFg else tileInactiveFg,
                                                modifier = Modifier.size(30.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                        color = if (isSelected) titleColor else subColor
                                    )
                                }
                            }
                        }
                    }

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.controls_filled),
                        supportingText = stringResource(R.string.controls_filled_desc),
                        icon = SolarIcons.CheckCircle,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = isControlsFilled,
                                onCheckedChange = {
                                    isControlsFilled = it
                                    settingsManager.isControlsFilled = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (isControlsFilled) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.controls_custom_color),
                        supportingText = stringResource(R.string.controls_custom_color_desc),
                        icon = SolarIcons.Palette,
                        position = if (useCustomControlsColor) SectionPosition.MIDDLE else SectionPosition.LAST,
                        trailingContent = {
                            BouncySwitch(
                                checked = useCustomControlsColor,
                                onCheckedChange = {
                                    useCustomControlsColor = it
                                    settingsManager.useCustomControlsColor = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (useCustomControlsColor) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    if (useCustomControlsColor) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp),
                            shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                            color = cardBg,
                            tonalElevation = 0.dp
                        ) {
                            Column(modifier = Modifier.padding(18.dp)) {
                                Text(
                                    text = stringResource(R.string.color_palette),
                                    fontWeight = FontWeight.SemiBold,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = titleColor
                                )
                                Spacer(modifier = Modifier.height(14.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    val palettes = listOf(
                                        0 to MaterialTheme.colorScheme.primary,
                                        1 to Color(0xFFB04B38),
                                        2 to Color(0xFF386B52),
                                        3 to Color(0xFF2E6580),
                                        4 to Color(0xFF6E568F),
                                        5 to Color(0xFF7F5700),
                                        6 to (if (isDarkTheme) Color(0xFF1E1E22) else Color(0xFF141316))
                                    )
                                    palettes.forEach { (index, color) ->
                                        val isSelected = controlsColorPalette == index
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(color)
                                                .then(
                                                    if (isSelected) {
                                                        Modifier.border(2.dp, titleColor, CircleShape)
                                                    } else if (index == 6) {
                                                        Modifier.border(1.dp, subColor.copy(alpha = 0.45f), CircleShape)
                                                    } else Modifier
                                                )
                                                .bounceClick()
                                                .clickable {
                                                    controlsColorPalette = index
                                                    settingsManager.controlsColorPalette = index
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    SolarIcons.Check,
                                                    contentDescription = null,
                                                    tint = if (color.luminance() > 0.55f) Color.Black else Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 7. Lyrics Settings (Online Search, Keep Screen On, Font Size, Cover Lyrics)
                SettingsSection(title = stringResource(R.string.option_lyrics)) {
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.lyrics_auto_online),
                        supportingText = stringResource(R.string.lyrics_auto_online_desc),
                        icon = SolarIcons.CloudDownload,
                        position = SectionPosition.FIRST,
                        trailingContent = {
                            BouncySwitch(
                                checked = isOnlineLyricsEnabled,
                                onCheckedChange = {
                                    isOnlineLyricsEnabled = it
                                    settingsManager.isOnlineLyricsEnabled = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (isOnlineLyricsEnabled) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.lyrics_keep_screen_on),
                        supportingText = stringResource(R.string.lyrics_keep_screen_on_desc),
                        icon = SolarIcons.LightMode,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = lyricsKeepScreenOn,
                                onCheckedChange = {
                                    lyricsKeepScreenOn = it
                                    settingsManager.lyricsKeepScreenOn = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (lyricsKeepScreenOn) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.lyrics_blur_inactive_title),
                        supportingText = stringResource(R.string.lyrics_blur_inactive_desc),
                        icon = SolarIcons.Blur,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = lyricsBlurInactive,
                                onCheckedChange = {
                                    lyricsBlurInactive = it
                                    settingsManager.lyricsBlurInactive = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (lyricsBlurInactive) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.lyrics_karaoke_fill_title),
                        supportingText = stringResource(R.string.lyrics_karaoke_fill_desc),
                        icon = SolarIcons.Sparkles,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = lyricsKaraokeFill,
                                onCheckedChange = {
                                    lyricsKaraokeFill = it
                                    settingsManager.lyricsKaraokeFill = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (lyricsKaraokeFill) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.lyrics_on_cover_title),
                        supportingText = stringResource(R.string.lyrics_on_cover_desc),
                        icon = SolarIcons.Lyrics,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = isLyricsOnCoverEnabled,
                                onCheckedChange = {
                                    isLyricsOnCoverEnabled = it
                                    settingsManager.isLyricsOnCoverEnabled = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (isLyricsOnCoverEnabled) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.lyrics_font_size_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0 to stringResource(R.string.widget_text_compact),
                                    1 to stringResource(R.string.widget_text_standard),
                                    2 to stringResource(R.string.widget_text_large)
                                ),
                                selected = lyricsFontSize,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    lyricsFontSize = it
                                    settingsManager.lyricsFontSize = it
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 7b. Miniplayer, Playlist Mosaic, Grid Columns & List Density
                SettingsSection(title = stringResource(R.string.library_visuals_section)) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 4.dp, bottomEnd = 4.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.mini_player_style_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0 to stringResource(R.string.mini_player_style_classic),
                                    1 to stringResource(R.string.mini_player_style_capsule)
                                ),
                                selected = miniPlayerStyle,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    miniPlayerStyle = it
                                    settingsManager.miniPlayerStyle = it
                                }
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(4.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.player_open_anim_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            val openAnimOptions = listOf(
                                0 to stringResource(R.string.player_open_anim_slide),
                                1 to stringResource(R.string.player_open_anim_depth),
                                2 to stringResource(R.string.player_open_anim_morph),
                                3 to stringResource(R.string.player_open_anim_zoom),
                                4 to stringResource(R.string.player_open_anim_tilt)
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(trackBg)
                                    .horizontalScroll(rememberScrollState())
                                    .padding(3.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                openAnimOptions.forEach { (value, label) ->
                                    val isSelected = playerOpenAnimation == value
                                    Box(
                                        modifier = Modifier
                                            .height(36.dp)
                                            .clip(RoundedCornerShape(11.dp))
                                            .background(if (isSelected) tileActiveBg else Color.Transparent)
                                            .bounceClick(0.96f)
                                            .clickable {
                                                playerOpenAnimation = value
                                                settingsManager.playerOpenAnimation = value
                                            }
                                            .padding(horizontal = 14.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) tileActiveFg else tileInactiveFg,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(4.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.playlist_cover_style_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0 to stringResource(R.string.playlist_cover_rotating),
                                    1 to stringResource(R.string.playlist_cover_mosaic)
                                ),
                                selected = playlistCoverStyle,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    playlistCoverStyle = it
                                    settingsManager.playlistCoverStyle = it
                                }
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(4.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.grid_columns_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    2 to stringResource(R.string.grid_columns_2),
                                    3 to stringResource(R.string.grid_columns_3)
                                ),
                                selected = gridColumns,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    gridColumns = it
                                    settingsManager.gridColumns = it
                                }
                            )
                        }
                    }

                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 1.dp),
                        shape = RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 22.dp, bottomEnd = 22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
                            Text(
                                text = stringResource(R.string.list_density_title),
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = titleColor
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MonochromeSegmentedRow(
                                options = listOf(
                                    0 to stringResource(R.string.list_density_compact),
                                    1 to stringResource(R.string.list_density_standard),
                                    2 to stringResource(R.string.list_density_large)
                                ),
                                selected = listDensity,
                                trackBg = trackBg,
                                activeBg = tileActiveBg,
                                activeFg = tileActiveFg,
                                inactiveFg = tileInactiveFg,
                                onSelect = {
                                    listDensity = it
                                    settingsManager.listDensity = it
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 8. Gestures
                SettingsSection(title = stringResource(R.string.gesture)) {
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.enable_gestures),
                        supportingText = stringResource(R.string.enable_gestures_desc),
                        icon = SolarIcons.Gesture,
                        position = if (isGesturesEnabled) SectionPosition.FIRST else SectionPosition.SINGLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = isGesturesEnabled,
                                onCheckedChange = {
                                    isGesturesEnabled = it
                                    settingsManager.isGesturesEnabled = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (isGesturesEnabled) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    AnimatedVisibility(
                        visible = isGesturesEnabled,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        val actionLabel = when (swipeUpAction) {
                            1 -> stringResource(R.string.open_queue)
                            2 -> stringResource(R.string.eq_title)
                            3 -> stringResource(R.string.add_to_playlist)
                            4 -> stringResource(R.string.option_share)
                            else -> stringResource(R.string.disabled)
                        }
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.change_gesture),
                            supportingText = actionLabel,
                            icon = SolarIcons.ArrowUp,
                            position = SectionPosition.LAST,
                            onClick = { showSwipeUpOptions = true }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 9. Player Modes
                SettingsSection(title = stringResource(R.string.player_modes_title)) {
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.quick_player),
                        supportingText = stringResource(R.string.use_quick_player_desc),
                        icon = SolarIcons.Stopwatch,
                        position = SectionPosition.SINGLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = useQuickPlayer,
                                onCheckedChange = {
                                    useQuickPlayer = it
                                    settingsManager.useQuickPlayer = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (useQuickPlayer) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))
            }

            if (showSwipeUpOptions) {
                val swipeUpOptions = listOf(
                    stringResource(R.string.disabled),
                    stringResource(R.string.open_queue),
                    stringResource(R.string.eq_title),
                    stringResource(R.string.add_to_playlist),
                    stringResource(R.string.option_share)
                )
                ModalBottomSheet(
                    onDismissRequest = { showSwipeUpOptions = false },
                    containerColor = if (useDark) Color(0xFF141416) else Color.White,
                    dragHandle = {
                        BottomSheetDefaults.DragHandle(color = subColor.copy(alpha = 0.5f))
                    }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(bottom = 24.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.change_gesture),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = titleColor,
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)
                        )
                        swipeUpOptions.forEachIndexed { index, title ->
                            val isSelected = swipeUpAction == index
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        swipeUpAction = index
                                        settingsManager.swipeUpAction = index
                                        showSwipeUpOptions = false
                                    }
                                    .padding(horizontal = 24.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = isSelected,
                                    onClick = null,
                                    colors = RadioButtonDefaults.colors(
                                        selectedColor = tileActiveBg,
                                        unselectedColor = subColor
                                    )
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Text(
                                    text = title,
                                    color = titleColor,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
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
private fun MonochromeOptionTile(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    activeBg: Color,
    activeFg: Color,
    inactiveBg: Color,
    inactiveFg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) activeBg else inactiveBg,
        modifier = modifier.bounceClick(0.96f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 13.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (selected) activeFg else inactiveFg,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) activeFg else inactiveFg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun <T> MonochromeSegmentedRow(
    options: List<Pair<T, String>>,
    selected: T,
    trackBg: Color,
    activeBg: Color,
    activeFg: Color,
    inactiveFg: Color,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(trackBg)
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        options.forEach { (value, label) ->
            val isSelected = selected == value
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (isSelected) activeBg else Color.Transparent)
                    .bounceClick(0.96f)
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) activeFg else inactiveFg,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
        }
    }
}

package com.demonlab.lune.ui.activities
import com.demonlab.lune.ui.icons.SolarIcons

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Edit
import com.demonlab.lune.R
import com.demonlab.lune.ui.lyrics.LyricsEditorSheet
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.ui.theme.LuneTheme
import androidx.compose.foundation.isSystemInDarkTheme
import com.demonlab.lune.tools.SettingsManager
import kotlinx.coroutines.delay
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import coil.request.ImageRequest
import android.os.Vibrator
import com.demonlab.lune.ui.player.DockedMiniPlayerContent
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.smoothCenterItem
import com.demonlab.lune.ui.utils.triggerLightVibration
import com.demonlab.lune.ui.theme.getControlsPrimaryColor
import com.demonlab.lune.ui.lyrics.LyricWord
import com.demonlab.lune.ui.lyrics.LyricsLine
import com.demonlab.lune.ui.lyrics.parseLyrics
import com.demonlab.lune.ui.lyrics.TIME_TAG_PATTERN
import java.util.regex.Pattern
import kotlin.math.abs

class LyricsActivity : ComponentActivity() {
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
            val useCustomColors = settingsManager.useCustomColors
            val customColorPalette = settingsManager.customColorPalette

            LuneTheme(
                darkTheme = targetDarkTheme,
                useCustomColors = useCustomColors,
                customColorPalette = customColorPalette
            ) {
                LyricsScreen(onBack = { finish() }, isDarkTheme = targetDarkTheme)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LyricsScreen(onBack: () -> Unit, isDarkTheme: Boolean = false) {
    val context = LocalContext.current
    val playbackManager = remember { PlaybackManager.getInstance(context) }
    val song = playbackManager.currentSong ?: return
    val rawLyrics = playbackManager.currentLyrics
    
    var showLyricsEditor by remember { mutableStateOf(false) }
    
    val isPlaying = playbackManager.isPlaying
    
    var currentProgress by remember { mutableStateOf(playbackManager.getProgress()) }
    val currentPositionMs = (song.duration * currentProgress).toLong()
    
    var userOffsetMs by remember(song.id) { mutableLongStateOf(0L) }
    var showOffsetControl by remember { mutableStateOf(false) }

    val lyricsLines = remember(rawLyrics, userOffsetMs) { 
        val lines = parseLyrics(rawLyrics, userOffsetMs)
        Log.i("LyricsActivity", "Parsed ${lines.size} synced lines")
        lines
    }
    val lyricsSettings = remember { SettingsManager.getInstance(context) }
    val listState = rememberLazyListState()
    val vibrator = remember(context) { context.getSystemService(Vibrator::class.java) }
    var textAlignIndex by remember { mutableIntStateOf(lyricsSettings.lyricsTextAlignment) }
    var speedIndex by remember { mutableIntStateOf(lyricsSettings.lyricsSpeedIndex) }
    val alignments = listOf(TextAlign.Start, TextAlign.Center)
    val speedOptions = listOf("1", "2", "3", "5")
    var isLyricsMiniPlayerMinimized by remember { mutableStateOf(false) }
    val playNext: () -> Unit = { playbackManager.playNextFromService() }
    val playPrevious: () -> Unit = { playbackManager.playPreviousFromService() }
    var keepScreenOn by remember { mutableStateOf(lyricsSettings.keepScreenOn) }

    LaunchedEffect(keepScreenOn) {
        val window = (context as? androidx.activity.ComponentActivity)?.window
        if (keepScreenOn) {
            window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    
    // Sync progress periodically. This runs constantly to keep the playback position updated.
    LaunchedEffect(Unit) {
        while (true) {
            currentProgress = playbackManager.getProgress()
            delay(50)
        }
    }
    
    // Auto-scroll to current line
    val speedMultiplier = speedOptions[speedIndex].toFloat()
    val adjustedPositionMs = (currentPositionMs * speedMultiplier).toLong().coerceAtMost(song.duration)
    val activeIndex = remember(adjustedPositionMs, lyricsLines) {
        lyricsLines.indexOfLast { it.timeMs <= adjustedPositionMs }.coerceAtLeast(0)
    }
    
    val isUserDragged by listState.interactionSource.collectIsDraggedAsState()
    var isUserInteracting by remember { mutableStateOf(false) }
    var lastInteractionTime by remember { mutableLongStateOf(0L) }
    var seekTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(isUserDragged) {
        if (isUserDragged) {
            isUserInteracting = true
            lastInteractionTime = System.currentTimeMillis()
        } else if (isUserInteracting) {
            lastInteractionTime = System.currentTimeMillis()
        }
    }

    LaunchedEffect(isUserDragged, lastInteractionTime) {
        if (!isUserDragged && isUserInteracting && lyricsLines.isNotEmpty()) {
            delay(3200L)
            if (!isUserDragged) {
                isUserInteracting = false
                listState.smoothCenterItem(activeIndex, durationMs = 560)
            }
        }
    }

    LaunchedEffect(activeIndex, lyricsLines.size, song.id, seekTrigger) {
        if (lyricsLines.isNotEmpty()) {
            val now = System.currentTimeMillis()
            if (!isUserInteracting || (now - lastInteractionTime > 3200L)) {
                isUserInteracting = false
                listState.smoothCenterItem(activeIndex, durationMs = 520)
            }
        }
    }

    val isBlurActive = lyricsSettings.isBlurEnabled && if (isDarkTheme) lyricsSettings.isBlurDarkMode else lyricsSettings.isBlurLightMode
    val lyricsTextColor = if (isBlurActive) (if (isDarkTheme) Color.White else Color(0xFF1C1C1E)) else MaterialTheme.colorScheme.onSurface
    val lyricsMutedColor = if (isBlurActive) (if (isDarkTheme) Color.White.copy(alpha = 0.3f) else Color(0xFF1C1C1E).copy(alpha = 0.35f)) else MaterialTheme.colorScheme.onSurfaceVariant
    val lyricsMuted2Color = if (isBlurActive) (if (isDarkTheme) Color.White.copy(alpha = 0.7f) else Color(0xFF1C1C1E).copy(alpha = 0.65f)) else MaterialTheme.colorScheme.onSurfaceVariant
    val lyricsMuted08Color = if (isBlurActive) (if (isDarkTheme) Color.White.copy(alpha = 0.8f) else Color(0xFF1C1C1E).copy(alpha = 0.8f)) else MaterialTheme.colorScheme.onSurface

    Box(modifier = Modifier.fillMaxSize()) {
        if (isBlurActive) {
            // Blurred Background
            Box(modifier = Modifier.fillMaxSize()) {
                AsyncImage(
                    model = song.coverUrl ?: song.uri,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(50.dp)
                        .alpha(0.5f),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = if (isDarkTheme) {
                                    listOf(
                                        Color.Black.copy(alpha = 0.6f),
                                        Color.Black.copy(alpha = 0.8f)
                                    )
                                } else {
                                    listOf(
                                        Color.White.copy(alpha = 0.65f),
                                        Color.White.copy(alpha = 0.85f)
                                    )
                                }
                            )
                        )
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surface)
            )
        }

        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            // Header
            val useDarkChrome = isDarkTheme
            val headerControlBg = if (useDarkChrome) {
                if (isBlurActive) Color(0xFF141416).copy(alpha = 0.78f) else Color(0xFF1A1A1E)
            } else {
                if (isBlurActive) Color.Black.copy(alpha = 0.10f) else MaterialTheme.colorScheme.surfaceContainerHigh
            }
            val headerControlBorder = if (useDarkChrome) {
                Color.White.copy(alpha = 0.14f)
            } else {
                if (isBlurActive) Color.Black.copy(alpha = 0.12f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f)
            }
            val headerDivider = if (useDarkChrome) {
                Color.White.copy(alpha = 0.14f)
            } else {
                if (isBlurActive) Color.Black.copy(alpha = 0.15f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
            }
            val headerIconTint = if (useDarkChrome) Color.White else lyricsTextColor

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Surface(
                        shape = CircleShape,
                        color = headerControlBg,
                        border = BorderStroke(1.dp, headerControlBorder),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                SolarIcons.ArrowBack,
                                contentDescription = "Back",
                                tint = headerIconTint,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        song.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = lyricsTextColor,
                        maxLines = 1
                    )
                    Text(
                        song.artist,
                        style = MaterialTheme.typography.bodySmall,
                        color = lyricsMuted2Color,
                        maxLines = 1
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Divided Pill Container (matches dark player palette)
                    Surface(
                        shape = CircleShape,
                        color = headerControlBg,
                        border = BorderStroke(1.dp, headerControlBorder),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            // 1. Alignment toggle
                            Box(
                                modifier = Modifier
                                    .bounceClick(0.92f)
                                    .clip(CircleShape)
                                    .clickable {
                                        val next = (textAlignIndex + 1) % alignments.size
                                        textAlignIndex = next
                                        lyricsSettings.lyricsTextAlignment = next
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (alignments[textAlignIndex] == TextAlign.Start) SolarIcons.AlignLeft else SolarIcons.AlignCenter,
                                    contentDescription = "Alineación",
                                    tint = headerIconTint,
                                    modifier = Modifier.size(17.dp)
                                )
                            }

                            // Divider
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(16.dp)
                                    .background(headerDivider)
                            )

                            // 2. Playback speed toggle
                            Box(
                                modifier = Modifier
                                    .bounceClick(0.92f)
                                    .clip(CircleShape)
                                    .clickable {
                                        val next = (speedIndex + 1) % speedOptions.size
                                        speedIndex = next
                                        lyricsSettings.lyricsSpeedIndex = next
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${speedOptions[speedIndex]}x",
                                    color = headerIconTint,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Divider
                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(16.dp)
                                    .background(headerDivider)
                            )

                            // 3. Timing offset adjustment
                            val isOffsetActive = showOffsetControl || userOffsetMs != 0L
                            Box(
                                modifier = Modifier
                                    .bounceClick(0.92f)
                                    .clip(CircleShape)
                                    .background(
                                        if (isOffsetActive) {
                                            if (useDarkChrome) Color.White.copy(alpha = 0.16f)
                                            else MaterialTheme.colorScheme.primaryContainer
                                        } else Color.Transparent
                                    )
                                    .clickable { showOffsetControl = !showOffsetControl }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = SolarIcons.Tune,
                                    contentDescription = "Ajustar sincronización",
                                    tint = if (isOffsetActive && !useDarkChrome) MaterialTheme.colorScheme.onPrimaryContainer else headerIconTint,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                    }

                    // Adjacent Squircle Button: Edit lyrics (dark player color)
                    val squircleBg = if (showLyricsEditor) {
                        if (useDarkChrome) Color.White.copy(alpha = 0.22f) else MaterialTheme.colorScheme.primaryContainer
                    } else {
                        headerControlBg
                    }

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = squircleBg,
                        border = BorderStroke(1.dp, headerControlBorder),
                        modifier = Modifier
                            .size(38.dp)
                            .bounceClick(0.92f)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { showLyricsEditor = true }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                SolarIcons.Edit,
                                contentDescription = stringResource(R.string.edit_lyrics),
                                tint = if (showLyricsEditor && !useDarkChrome) MaterialTheme.colorScheme.onPrimaryContainer else headerIconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = showOffsetControl,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = if (useDarkChrome) Color(0xFF1A1A1E).copy(alpha = if (isBlurActive) 0.85f else 1f) else MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, headerControlBorder),
                    tonalElevation = 0.dp
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Offset: ${if (userOffsetMs > 0) "+$userOffsetMs" else "$userOffsetMs"} ms",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isBlurActive) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = FontWeight.Bold
                            )
                            if (userOffsetMs != 0L) {
                                TextButton(onClick = { userOffsetMs = 0L }) {
                                    Text("Reset", color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { userOffsetMs -= 500L },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("-0.5s", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { userOffsetMs -= 100L },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("-0.1s", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { userOffsetMs += 100L },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("+0.1s", fontSize = 12.sp)
                            }
                            OutlinedButton(
                                onClick = { userOffsetMs += 500L },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Text("+0.5s", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f)) {
                val isTransitioning = playbackManager.isTransitioning
                
                androidx.compose.animation.AnimatedVisibility(
                    visible = isTransitioning,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically()
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            val infiniteTransition = rememberInfiniteTransition(label = "MixingAnimation")
                            val rotation by infiniteTransition.animateFloat(
                                initialValue = 0f,
                                targetValue = 360f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(2000, easing = LinearEasing),
                                    repeatMode = RepeatMode.Restart
                                ),
                                label = "LogoRotation"
                            )
                            val bounceOffset by infiniteTransition.animateFloat(
                                initialValue = 0f,
                                targetValue = -20f,
                                animationSpec = infiniteRepeatable(
                                    animation = tween(1000, easing = FastOutSlowInEasing),
                                    repeatMode = RepeatMode.Reverse
                                ),
                                label = "TextBounce"
                            )
                            
                            Box(modifier = Modifier.size(96.dp), contentAlignment = Alignment.Center) {
                                androidx.compose.foundation.Image(
                                    painter = painterResource(id = com.demonlab.lune.R.drawable.mploc_logo_transparent),
                                    contentDescription = "MPLoc",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            
                            Spacer(modifier = Modifier.height(24.dp))
                            
                            val transitionText = if (playbackManager.isAutomix) {
                                stringResource(com.demonlab.lune.R.string.transition_mixing)
                            } else {
                                stringResource(com.demonlab.lune.R.string.transition_crossfade)
                            }
                            
                            Text(
                                text = transitionText,
                                style = MaterialTheme.typography.headlineMedium,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.graphicsLayer {
                                    translationY = bounceOffset
                                }
                            )
                        }
                    }
                }
                
                androidx.compose.animation.AnimatedVisibility(
                    visible = !isTransitioning,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {

            if (lyricsLines.size < 2 && !rawLyrics.isNullOrBlank()) {
                // If we found 0 or only 1 synced line, but we have a raw string, show it.
                val displayLines = rawLyrics.lines()
                    .map { TIME_TAG_PATTERN.matcher(it).replaceAll("").trim() }
                    .filter { it.isNotBlank() }
                
                Box(
                    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        displayLines.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontSize = 20.sp,
                                    lineHeight = 28.sp,
                                    textAlign = alignments[textAlignIndex]
                                ),
                                color = lyricsMuted08Color,
                                modifier = Modifier.padding(vertical = 4.dp)
                            )
                        }
                    }
                }
            } else if (lyricsLines.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (isBlurActive) Color.White.copy(alpha = 0.12f) else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                            modifier = Modifier.size(72.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    SolarIcons.Lyrics,
                                    contentDescription = null,
                                    tint = if (isBlurActive) Color.White else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = stringResource(R.string.no_lyrics_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = lyricsTextColor,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.no_lyrics_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = lyricsMuted2Color,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(20.dp))
                        Button(
                            onClick = { showLyricsEditor = true },
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isBlurActive) Color.White.copy(alpha = 0.2f) else MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(SolarIcons.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.add_lyrics),
                                fontWeight = FontWeight.SemiBold,
                                color = if (isBlurActive) Color.White else MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            } else {
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val verticalCenterPad = (maxHeight / 2f - 32.dp).coerceAtLeast(64.dp)
                    val lineTransformOrigin = if (alignments[textAlignIndex] == TextAlign.Center) {
                        TransformOrigin(0.5f, 0.5f)
                    } else {
                        TransformOrigin(0f, 0.5f)
                    }

                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0.00f to Color.Transparent,
                                        0.14f to Color.Black,
                                        0.86f to Color.Black,
                                        1.00f to Color.Transparent
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            },
                        contentPadding = PaddingValues(
                            top = verticalCenterPad,
                            bottom = verticalCenterPad,
                            start = 24.dp,
                            end = 24.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(26.dp)
                    ) {
                        itemsIndexed(lyricsLines) { index, line ->
                            val isActive = index == activeIndex
                            val distance = abs(index - activeIndex)
                            val targetAlpha = when {
                                isActive -> 1f
                                distance == 1 -> 0.48f
                                distance == 2 -> 0.32f
                                else -> 0.20f
                            }
                            val lineAlpha by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = tween(420, easing = FastOutSlowInEasing),
                                label = "LyricAlpha"
                            )
                            val lineScale by animateFloatAsState(
                                targetValue = if (isActive) 1.04f else 0.95f,
                                animationSpec = spring(
                                    dampingRatio = 0.80f,
                                    stiffness = Spring.StiffnessLow
                                ),
                                label = "LyricScale"
                            )
                            val glowAlpha by animateFloatAsState(
                                targetValue = if (isActive) 0.55f else 0f,
                                animationSpec = tween(460, easing = FastOutSlowInEasing),
                                label = "LyricGlow"
                            )
                            val glowBase = if (isDarkTheme || isBlurActive) Color.White else MaterialTheme.colorScheme.primary
                            val lineShadow = if (glowAlpha > 0.01f) {
                                Shadow(
                                    color = glowBase.copy(alpha = glowAlpha),
                                    offset = Offset.Zero,
                                    blurRadius = 18f
                                )
                            } else null

                            val onLineSeek = {
                                isUserInteracting = false
                                playbackManager.seekToTimeMs(line.timeMs)
                                if (song.duration > 0) {
                                    currentProgress = (line.timeMs.toFloat() / song.duration.toFloat()).coerceIn(0f, 1f)
                                }
                                seekTrigger++
                                vibrator?.triggerLightVibration()
                                Unit
                            }

                            val lineTransformModifier = Modifier.graphicsLayer {
                                scaleX = lineScale
                                scaleY = lineScale
                                alpha = lineAlpha
                                transformOrigin = lineTransformOrigin
                            }

                            if (line.text.isBlank()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(lineTransformModifier)
                                        .padding(vertical = 16.dp)
                                        .clickable(
                                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                            indication = null
                                        ) { onLineSeek() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = SolarIcons.MusicNote,
                                        contentDescription = null,
                                        tint = lyricsTextColor,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            } else if (isActive && line.words.isNotEmpty()) {
                                val annotatedText = buildAnnotatedString {
                                    for (word in line.words) {
                                        val isPassed = word.timeMs <= adjustedPositionMs
                                        withStyle(
                                            SpanStyle(
                                                color = if (isPassed) lyricsTextColor else lyricsMuted2Color,
                                                fontWeight = FontWeight.SemiBold,
                                                shadow = if (isPassed) lineShadow else null
                                            )
                                        ) {
                                            append(word.text)
                                        }
                                    }
                                }
                                Text(
                                    text = annotatedText,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = 24.sp,
                                        textAlign = alignments[textAlignIndex]
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(lineTransformModifier)
                                        .clickable(
                                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                            indication = null
                                        ) { onLineSeek() }
                                )
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(lineTransformModifier)
                                        .clickable(
                                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                                            indication = null
                                        ) { onLineSeek() },
                                    horizontalAlignment = if (alignments[textAlignIndex] == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start
                                ) {
                                    Text(
                                        text = line.text,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            textAlign = alignments[textAlignIndex],
                                            shadow = lineShadow
                                        ),
                                        color = lyricsTextColor,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (!line.translation.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = line.translation,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontSize = 16.sp,
                                                fontWeight = FontWeight.Normal,
                                                textAlign = alignments[textAlignIndex]
                                            ),
                                            color = lyricsTextColor.copy(alpha = if (isActive) 0.85f else 0.65f),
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
        }
        }

        // Compact Capsule Mini Player (matches main screen dock style)
        val capsuleBg = if (isDarkTheme || isBlurActive) {
            Color(0xFF141416).copy(alpha = if (isBlurActive) 0.82f else 1f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val capsuleBorder = if (isDarkTheme || isBlurActive) {
            BorderStroke(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.White.copy(alpha = 0.06f)
                    )
                )
            )
        } else {
            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            contentAlignment = Alignment.BottomCenter
        ) {
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = capsuleBg,
                border = capsuleBorder,
                shadowElevation = if (isBlurActive) 0.dp else 6.dp,
                modifier = Modifier.fillMaxWidth()
            ) {
                DockedMiniPlayerContent(
                    song = song,
                    isPlaying = isPlaying,
                    progress = currentProgress,
                    showWaveform = false,
                    visualizerData = FloatArray(0),
                    currentOutputIcon = playbackManager.currentOutputIcon,
                    coverShape = lyricsSettings.coverShape,
                    coverScale = lyricsSettings.coverScale,
                    coverSpin = lyricsSettings.coverSpin,
                    coverVinylEffect = lyricsSettings.coverVinylEffect,
                    controlsIconStyle = lyricsSettings.controlsIconStyle,
                    isControlsFilled = lyricsSettings.isControlsFilled,
                    useCustomControlsColor = lyricsSettings.useCustomControlsColor,
                    controlsColorPalette = lyricsSettings.controlsColorPalette,
                    hasBlurBackground = isBlurActive,
                    isDarkTheme = isDarkTheme,
                    onTogglePlay = {
                        if (lyricsSettings.isHapticVibrationEnabled) {
                            vibrator?.triggerLightVibration()
                        }
                        if (isPlaying) playbackManager.pause() else playbackManager.resume()
                    },
                    onExpand = { onBack() },
                    onPrevious = playPrevious,
                    onNext = playNext,
                    onDismiss = {
                        playbackManager.dismissPlayback()
                        onBack()
                    }
                )
            }
        }

        if (showLyricsEditor) {
            LyricsEditorSheet(
                song = song,
                initialLyrics = rawLyrics,
                onDismiss = { showLyricsEditor = false },
                onLyricsSaved = {
                    showLyricsEditor = false
                }
            )
        }
    }
}

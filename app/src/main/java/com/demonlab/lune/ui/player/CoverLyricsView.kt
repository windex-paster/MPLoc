package com.demonlab.lune.ui.player

import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demonlab.lune.R
import com.demonlab.lune.tools.AutoLyricsSyncEngine
import com.demonlab.lune.tools.AutoSyncMethod
import com.demonlab.lune.tools.LyricsStorageManager
import com.demonlab.lune.tools.OnlineLyricsFetcher
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.ui.icons.SolarIcons
import com.demonlab.lune.ui.lyrics.LyricsEditorSheet
import com.demonlab.lune.ui.lyrics.LyricsShareCardSheet
import com.demonlab.lune.ui.lyrics.TIME_TAG_PATTERN
import com.demonlab.lune.ui.lyrics.parseLyrics
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.smoothCenterItem
import com.demonlab.lune.ui.utils.triggerLightVibration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CoverLyricsView(
    song: Song,
    playbackManager: PlaybackManager,
    isDarkTheme: Boolean,
    hasBlurBackground: Boolean,
    isGradientEnabled: Boolean,
    isAmoled: Boolean,
    onOpenFullLyrics: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    activeAccent: Color = Color(0xFF7EA8FF),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vibrator = remember(context) {
        context.getSystemService(android.os.Vibrator::class.java)
    }
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val lyricsStorage = remember(context) { LyricsStorageManager.getInstance(context) }
    val blurInactiveLines = settingsManager.lyricsBlurInactive
    val karaokeFillEnabled = settingsManager.lyricsKaraokeFill

    var textAlignIndex by remember { mutableIntStateOf(settingsManager.lyricsTextAlignment) }
    LaunchedEffect(settingsManager.lyricsTextAlignment) {
        textAlignIndex = settingsManager.lyricsTextAlignment
    }

    var userOffsetMs by remember(song.id) { mutableLongStateOf(lyricsStorage.getLyricsOffset(song)) }
    LaunchedEffect(song.id, lyricsStorage.offsetRevision) {
        userOffsetMs = lyricsStorage.getLyricsOffset(song)
    }
    var showOffsetControl by remember { mutableStateOf(false) }
    var showLyricsEditor by remember { mutableStateOf(false) }
    var showShareCardSheet by remember { mutableStateOf(false) }
    var showSourceMenu by remember { mutableStateOf(false) }
    var shareCardInitialIndices by remember(song.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var isAutoSyncing by remember(song.id) { mutableStateOf(false) }
    var autoSyncStageRes by remember(song.id) { mutableIntStateOf(R.string.auto_sync_analyzing_audio) }
    var autoSyncProgress by remember(song.id) { mutableFloatStateOf(0f) }

    // Keep screen awake while lyrics view is active if enabled
    val lyricsKeepScreenOn = settingsManager.lyricsKeepScreenOn
    DisposableEffect(lyricsKeepScreenOn, context) {
        val window = (context as? ComponentActivity)?.window
        val hadGlobalKeep = settingsManager.keepScreenOn
        if (lyricsKeepScreenOn && !hadGlobalKeep) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (lyricsKeepScreenOn && !hadGlobalKeep) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    val currentTextAlign = if (textAlignIndex == 1) TextAlign.Center else TextAlign.Start
    val currentHorizontalAlignment = if (textAlignIndex == 1) Alignment.CenterHorizontally else Alignment.Start
    val currentContentAlignment = if (textAlignIndex == 1) Alignment.Center else Alignment.CenterStart
    val currentTransformOrigin = if (textAlignIndex == 1) TransformOrigin(0.5f, 0.5f) else TransformOrigin(0f, 0.5f)

    val isLightMode = !isDarkTheme && !hasBlurBackground
    val useDarkChrome = isDarkTheme || hasBlurBackground
    val activeTextColor = if (isLightMode) MaterialTheme.colorScheme.onSurface else Color.White
    val inactiveTextColor = if (isLightMode) {
        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.42f)
    } else {
        Color.White.copy(alpha = 0.44f)
    }
    val controlBg = if (useDarkChrome) {
        if (hasBlurBackground) Color(0xFF141416).copy(alpha = 0.78f) else Color(0xFF161618)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val controlBorder = if (useDarkChrome) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f)
    }
    val controlDivider = if (useDarkChrome) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    val controlIconTint = if (useDarkChrome) Color.White else MaterialTheme.colorScheme.onSurface

    val (lyricFontSp, lyricLineHeightSp) = when (settingsManager.lyricsFontSize) {
        0 -> 18.sp to 25.sp
        2 -> 25.sp to 34.sp
        else -> 21.sp to 29.sp
    }

    val textShadow = if (isLightMode) null else Shadow(
        color = Color.Black.copy(alpha = 0.50f),
        offset = Offset(0f, 2f),
        blurRadius = 8f
    )

    val rawLyrics = playbackManager.currentLyrics
    val isLoading = playbackManager.isLyricsLoading
    val lyricsSource = playbackManager.currentLyricsSource

    val hasSyncedTimestamps = remember(rawLyrics) {
        !rawLyrics.isNullOrBlank() && TIME_TAG_PATTERN.matcher(rawLyrics).find()
    }
    val lyricsLines = remember(rawLyrics, song.id, userOffsetMs) {
        parseLyrics(rawLyrics, userOffsetMs)
    }

    var currentProgress by remember { mutableFloatStateOf(playbackManager.getProgress()) }
    LaunchedEffect(song.id, playbackManager.isPlaying) {
        while (true) {
            currentProgress = playbackManager.getProgress()
            delay(50)
        }
    }
    val currentPositionMs = (song.duration * currentProgress).toLong()

    val activeIndex = remember(currentPositionMs, lyricsLines, hasSyncedTimestamps) {
        if (!hasSyncedTimestamps || lyricsLines.isEmpty()) -1
        else lyricsLines.indexOfLast { it.timeMs <= currentPositionMs }.coerceAtLeast(0)
    }

    val listState = rememberLazyListState()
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
        if (!isUserDragged && isUserInteracting && activeIndex >= 0 && lyricsLines.isNotEmpty()) {
            delay(3200L)
            if (!isUserDragged) {
                isUserInteracting = false
                listState.smoothCenterItem(activeIndex, durationMs = 560)
            }
        }
    }

    LaunchedEffect(activeIndex, lyricsLines.size, song.id, seekTrigger) {
        if (hasSyncedTimestamps && activeIndex >= 0 && lyricsLines.isNotEmpty()) {
            val now = System.currentTimeMillis()
            if (!isUserInteracting || (now - lastInteractionTime > 3200L)) {
                isUserInteracting = false
                listState.smoothCenterItem(activeIndex, durationMs = 520)
            }
        }
    }

    val runAutoSync: (Boolean) -> Unit = { allowOnlineLookup ->
        if (!isAutoSyncing) {
            if (rawLyrics.isNullOrBlank() && !allowOnlineLookup) {
                Toast.makeText(context, context.getString(R.string.auto_sync_failed), Toast.LENGTH_SHORT).show()
            } else {
                isAutoSyncing = true
                autoSyncProgress = 0.05f
                autoSyncStageRes = if (allowOnlineLookup) {
                    R.string.auto_sync_searching_online
                } else {
                    R.string.auto_sync_analyzing_audio
                }
                scope.launch {
                    try {
                        val res = AutoLyricsSyncEngine.autoSync(
                            context = context,
                            song = song,
                            rawInputLyrics = rawLyrics,
                            allowOnlineLookup = allowOnlineLookup,
                            onProgress = { st, pr ->
                                autoSyncStageRes = st
                                autoSyncProgress = pr
                            }
                        )
                        if (res != null && res.lrc.isNotBlank()) {
                            val resolvedSource = res.sourceName ?: context.getString(R.string.lyrics_source_vocal)
                            lyricsStorage.saveLyrics(song, res.lrc)
                            playbackManager.updateLyrics(res.lrc, source = resolvedSource)
                            vibrator?.triggerLightVibration()
                            val msg = when (res.method) {
                                AutoSyncMethod.ONLINE_MATCH ->
                                    context.getString(R.string.auto_sync_done_online, res.sourceName ?: "LRCLIB")
                                AutoSyncMethod.AUDIO_VOCAL_ANALYSIS ->
                                    context.getString(R.string.auto_sync_done_audio)
                                AutoSyncMethod.SYLLABLE_ESTIMATE ->
                                    context.getString(R.string.auto_sync_done_estimate)
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        } else {
                            Toast.makeText(context, context.getString(R.string.auto_sync_failed), Toast.LENGTH_SHORT).show()
                        }
                    } finally {
                        isAutoSyncing = false
                        autoSyncProgress = 0f
                    }
                }
            }
        }
    }

    val preferredSourceId = settingsManager.preferredLyricsSource
    val displayedSourceLabel = lyricsSource?.takeIf { it.isNotBlank() }
        ?: if (preferredSourceId != OnlineLyricsFetcher.SOURCE_AUTO) {
            OnlineLyricsFetcher.displayNameForSourceId(preferredSourceId)
        } else if (!rawLyrics.isNullOrBlank()) {
            stringResource(R.string.lyrics_source_local)
        } else {
            stringResource(R.string.lyrics_source_auto_short)
        }

    Column(modifier = modifier.fillMaxSize()) {
        // Unified top controls row: Always-accessible clickable source pill on left; Align|Tune, compact Auto-Sync, circular Share & Edit on right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = controlBg,
                border = BorderStroke(1.dp, controlBorder),
                modifier = Modifier
                    .weight(1f, fill = false)
                    .height(38.dp)
                    .bounceClick(0.94f)
                    .clip(CircleShape)
                    .clickable {
                        showSourceMenu = true
                        vibrator?.triggerLightVibration()
                    }
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = displayedSourceLabel,
                        color = if (useDarkChrome) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Icon(
                        imageVector = SolarIcons.ChevronDown,
                        contentDescription = stringResource(R.string.lyrics_source_menu_title),
                        tint = inactiveTextColor,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Divided pill: Align | Sync offset
                Surface(
                    shape = CircleShape,
                    color = controlBg,
                    border = BorderStroke(1.dp, controlBorder),
                    modifier = Modifier.height(38.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .bounceClick(0.92f)
                                .clip(CircleShape)
                                .clickable {
                                    val next = (textAlignIndex + 1) % 2
                                    textAlignIndex = next
                                    settingsManager.lyricsTextAlignment = next
                                    vibrator?.triggerLightVibration()
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (textAlignIndex == 0) SolarIcons.AlignLeft else SolarIcons.AlignCenter,
                                contentDescription = stringResource(R.string.align_lyrics),
                                tint = controlIconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .height(16.dp)
                                .background(controlDivider)
                        )

                        val isOffsetActive = showOffsetControl || userOffsetMs != 0L
                        Box(
                            modifier = Modifier
                                .bounceClick(0.92f)
                                .clip(CircleShape)
                                .background(
                                    if (isOffsetActive) {
                                        if (useDarkChrome) Color.White.copy(alpha = 0.14f)
                                        else MaterialTheme.colorScheme.primaryContainer
                                    } else Color.Transparent
                                )
                                .clickable {
                                    showOffsetControl = !showOffsetControl
                                    vibrator?.triggerLightVibration()
                                }
                                .padding(horizontal = 9.dp, vertical = 6.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = SolarIcons.Tune,
                                contentDescription = stringResource(R.string.lyrics_sync_offset),
                                tint = if (isOffsetActive && !useDarkChrome) MaterialTheme.colorScheme.onPrimaryContainer else controlIconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Compact circular Auto-Sync button for unsynced plain lyrics
                if (!rawLyrics.isNullOrBlank() && !hasSyncedTimestamps) {
                    Surface(
                        shape = CircleShape,
                        color = activeAccent.copy(alpha = if (useDarkChrome) 0.22f else 0.16f),
                        border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .size(38.dp)
                            .bounceClick(0.92f)
                            .clip(CircleShape)
                            .clickable(enabled = !isAutoSyncing) {
                                vibrator?.triggerLightVibration()
                                runAutoSync(true)
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (isAutoSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = activeAccent
                                )
                            } else {
                                Icon(
                                    imageVector = SolarIcons.Sparkles,
                                    contentDescription = stringResource(R.string.auto_sync_lyrics),
                                    tint = activeAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                // Circular Share quote card button
                if (!rawLyrics.isNullOrBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = controlBg,
                        border = BorderStroke(1.dp, controlBorder),
                        modifier = Modifier
                            .size(38.dp)
                            .bounceClick(0.92f)
                            .clip(CircleShape)
                            .clickable {
                                shareCardInitialIndices = if (hasSyncedTimestamps && activeIndex >= 0) {
                                    setOf(activeIndex)
                                } else {
                                    emptySet()
                                }
                                showShareCardSheet = true
                                vibrator?.triggerLightVibration()
                            }
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = SolarIcons.Reply,
                                contentDescription = stringResource(R.string.share_quote_card),
                                tint = controlIconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                // Circular Edit lyrics button
                Surface(
                    shape = CircleShape,
                    color = if (showLyricsEditor) {
                        if (useDarkChrome) Color.White.copy(alpha = 0.22f) else MaterialTheme.colorScheme.primaryContainer
                    } else controlBg,
                    border = BorderStroke(1.dp, controlBorder),
                    modifier = Modifier
                        .size(38.dp)
                        .bounceClick(0.92f)
                        .clip(CircleShape)
                        .clickable {
                            showLyricsEditor = true
                            vibrator?.triggerLightVibration()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = SolarIcons.Edit,
                            contentDescription = stringResource(R.string.edit_lyrics),
                            tint = controlIconTint,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Compact live progress strip shown only while auto-sync / offline vocal analysis is running
        AnimatedVisibility(
            visible = isAutoSyncing,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 1.8.dp,
                        color = activeAccent
                    )
                    Text(
                        text = stringResource(autoSyncStageRes),
                        color = inactiveTextColor,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { autoSyncProgress.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(CircleShape),
                    color = activeAccent,
                    trackColor = controlBorder
                )
            }
        }

        // Collapsible sync offset tuner
        AnimatedVisibility(
            visible = showOffsetControl,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                shape = RoundedCornerShape(16.dp),
                color = controlBg,
                border = BorderStroke(1.dp, controlBorder),
                tonalElevation = 0.dp
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${stringResource(R.string.lyrics_sync_offset)}: ${if (userOffsetMs > 0) "+$userOffsetMs" else "$userOffsetMs"} ms",
                            style = MaterialTheme.typography.labelLarge,
                            color = activeTextColor,
                            fontWeight = FontWeight.Bold
                        )
                        if (userOffsetMs != 0L) {
                            Text(
                                text = stringResource(R.string.lyrics_offset_reset),
                                color = activeAccent,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        userOffsetMs = 0L
                                        lyricsStorage.saveLyricsOffset(song, 0L)
                                        vibrator?.triggerLightVibration()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(-500L to "-0.5s", -100L to "-0.1s", 100L to "+0.1s", 500L to "+0.5s").forEach { (delta, label) ->
                            Surface(
                                onClick = {
                                    userOffsetMs += delta
                                    lyricsStorage.saveLyricsOffset(song, userOffsetMs)
                                    vibrator?.triggerLightVibration()
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (useDarkChrome) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surface,
                                border = BorderStroke(1.dp, controlBorder),
                                modifier = Modifier.weight(1f).bounceClick(0.95f)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                ) {
                                    Text(
                                        text = label,
                                        color = activeTextColor,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Main lyrics body
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (isLoading) {
                // Case 1: Online lyrics searching indicator
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(
                        color = activeAccent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = stringResource(R.string.lyrics_searching),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = activeTextColor
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.lyrics_sources_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = inactiveTextColor
                    )
                }
            } else if (!rawLyrics.isNullOrBlank() && !hasSyncedTimestamps) {
                // Case 2: Plain (unsynced) lyrics (compact Auto-Sync button lives in the top toolbar)
                val displayLines = remember(rawLyrics) {
                    rawLyrics.lines()
                        .map { TIME_TAG_PATTERN.matcher(it).replaceAll("").trim() }
                        .filterNot { it.startsWith("[ti:") || it.startsWith("[ar:") || it.startsWith("[al:") || it.startsWith("[by:") || it.startsWith("[offset:") || it.startsWith("[source:") }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0.00f to Color.Transparent,
                                    0.10f to Color.Black,
                                    0.90f to Color.Black,
                                    1.00f to Color.Transparent
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                        .verticalScroll(rememberScrollState()),
                    contentAlignment = if (displayLines.size < 10) currentContentAlignment else Alignment.TopCenter
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 24.dp, bottom = 48.dp, start = 10.dp, end = 10.dp),
                        horizontalAlignment = currentHorizontalAlignment
                    ) {
                        displayLines.forEachIndexed { lineIdx, line ->
                            if (line.isBlank()) {
                                Spacer(modifier = Modifier.height(14.dp))
                            } else {
                                Text(
                                    text = line,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = lyricFontSp,
                                        lineHeight = lyricLineHeightSp,
                                        fontWeight = FontWeight.SemiBold,
                                        textAlign = currentTextAlign,
                                        shadow = textShadow
                                    ),
                                    color = activeTextColor,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = {},
                                            onLongClick = {
                                                shareCardInitialIndices = setOf(lineIdx)
                                                showShareCardSheet = true
                                                vibrator?.triggerLightVibration()
                                            }
                                        )
                                        .padding(vertical = 5.dp)
                                )
                            }
                        }
                    }
                }
            } else if (rawLyrics.isNullOrBlank() || lyricsLines.isEmpty()) {
                // Case 4: Lyrics Not Found (matches user mockup)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Surface(
                        shape = CircleShape,
                        color = if (isLightMode) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f) else Color(0xFF161618),
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = SolarIcons.Lyrics,
                                contentDescription = null,
                                tint = if (isLightMode) MaterialTheme.colorScheme.onSurfaceVariant else Color.White.copy(alpha = 0.45f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Text(
                        text = stringResource(R.string.no_lyrics_found_title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = activeTextColor,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.lyrics_sources_subtitle),
                        fontSize = 13.sp,
                        color = inactiveTextColor,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(22.dp))

                    // Retry search pill button
                    Surface(
                        onClick = {
                            vibrator?.triggerLightVibration()
                            playbackManager.fetchOnlineLyrics(song, forceRefresh = true)
                        },
                        shape = CircleShape,
                        color = if (isLightMode) MaterialTheme.colorScheme.secondaryContainer else Color(0xFF202024),
                        modifier = Modifier.bounceClick(0.95f)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = SolarIcons.Refresh,
                                contentDescription = null,
                                tint = activeTextColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.lyrics_retry_search),
                                color = activeTextColor,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(14.dp))

                    // "Search on the web" Google search link
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .bounceClick(0.95f)
                            .clickable {
                                try {
                                    val cleanArtist = if (
                                        song.artist.equals("<unknown>", ignoreCase = true) ||
                                        song.artist.equals("unknown artist", ignoreCase = true)
                                    ) "" else song.artist.trim()
                                    val query = listOf(cleanArtist, song.title.trim(), "текст песни")
                                        .filter { it.isNotBlank() }
                                        .joinToString(" ")
                                    val url = "https://www.google.com/search?q=${Uri.encode(query)}"
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                } catch (_: Throwable) {}
                            }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = SolarIcons.Search,
                            contentDescription = null,
                            tint = activeAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.lyrics_search_web),
                            color = activeAccent,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else {
                // Case 3: Smooth vertically-centered synced lyrics
                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val verticalCenterPad = (maxHeight / 2f - 28.dp).coerceAtLeast(48.dp)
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
                                        0.16f to Color.Black,
                                        0.84f to Color.Black,
                                        1.00f to Color.Transparent
                                    ),
                                    blendMode = BlendMode.DstIn
                                )
                            },
                        contentPadding = PaddingValues(
                            top = verticalCenterPad,
                            bottom = verticalCenterPad,
                            start = 10.dp,
                            end = 10.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(22.dp),
                        horizontalAlignment = currentHorizontalAlignment
                    ) {
                        itemsIndexed(lyricsLines) { index, line ->
                            val isActive = index == activeIndex
                            val distance = abs(index - activeIndex)
                            val targetAlpha = when {
                                isActive -> 1f
                                distance == 1 -> 0.50f
                                distance == 2 -> 0.34f
                                else -> 0.22f
                            }
                            val lineAlpha by animateFloatAsState(
                                targetValue = if (isUserInteracting) targetAlpha.coerceAtLeast(0.55f) else targetAlpha,
                                animationSpec = tween(420, easing = FastOutSlowInEasing),
                                label = "CoverLyricAlpha"
                            )
                            val lineScale by animateFloatAsState(
                                targetValue = if (isActive) 1.05f else 0.95f,
                                animationSpec = spring(
                                    dampingRatio = 0.78f,
                                    stiffness = Spring.StiffnessLow
                                ),
                                label = "CoverLyricScale"
                            )
                            val targetBlur = when {
                                !blurInactiveLines || isUserInteracting || isActive -> 0.dp
                                distance == 1 -> 1.1.dp
                                distance == 2 -> 2.3.dp
                                else -> 3.6.dp
                            }
                            val lineBlurDp by animateDpAsState(
                                targetValue = targetBlur,
                                animationSpec = tween(380, easing = FastOutSlowInEasing),
                                label = "CoverLyricBlur"
                            )
                            val glowAlpha by animateFloatAsState(
                                targetValue = if (isActive) 0.55f else 0f,
                                animationSpec = tween(460, easing = FastOutSlowInEasing),
                                label = "CoverLyricGlow"
                            )
                            val glowBase = if (isLightMode) MaterialTheme.colorScheme.primary else Color.White
                            val lineShadow = if (glowAlpha > 0.01f) {
                                Shadow(
                                    color = glowBase.copy(alpha = glowAlpha),
                                    offset = Offset.Zero,
                                    blurRadius = 18f
                                )
                            } else {
                                textShadow
                            }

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
                            val onLineShare = {
                                shareCardInitialIndices = setOf(index)
                                showShareCardSheet = true
                                vibrator?.triggerLightVibration()
                                Unit
                            }

                            val lineTransformModifier = Modifier
                                .graphicsLayer {
                                    scaleX = lineScale
                                    scaleY = lineScale
                                    alpha = lineAlpha
                                    transformOrigin = currentTransformOrigin
                                }
                                .then(
                                    if (lineBlurDp > 0.1.dp) Modifier.blur(lineBlurDp) else Modifier
                                )

                            if (line.text.isBlank()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(lineTransformModifier)
                                        .padding(vertical = 8.dp)
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) { onLineSeek() },
                                    contentAlignment = currentContentAlignment
                                ) {
                                    Icon(
                                        imageVector = SolarIcons.MusicNote,
                                        contentDescription = null,
                                        tint = activeTextColor,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            } else if (isActive && line.words.isNotEmpty()) {
                                val annotatedText = buildAnnotatedString {
                                    for (word in line.words) {
                                        val isPassed = word.timeMs <= currentPositionMs
                                        withStyle(
                                            SpanStyle(
                                                color = if (isPassed) activeTextColor else activeTextColor.copy(alpha = 0.45f),
                                                fontWeight = FontWeight.Bold,
                                                shadow = if (isPassed) lineShadow else textShadow
                                            )
                                        ) {
                                            append(word.text)
                                        }
                                    }
                                }
                                Text(
                                    text = annotatedText,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontSize = lyricFontSp,
                                        lineHeight = lyricLineHeightSp,
                                        textAlign = currentTextAlign
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(lineTransformModifier)
                                        .combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { onLineSeek() },
                                            onLongClick = { onLineShare() }
                                        )
                                )
                            } else if (isActive && karaokeFillEnabled && line.text.isNotEmpty()) {
                                val nextLineTime = lyricsLines.getOrNull(index + 1)?.timeMs
                                    ?: (line.timeMs + 4200L).coerceAtMost(song.duration.coerceAtLeast(line.timeMs + 2000L))
                                val lineDurMs = (nextLineTime - line.timeMs).coerceIn(900L, 12_000L)
                                val lineProgress = ((currentPositionMs - line.timeMs).toFloat() / lineDurMs.toFloat())
                                    .coerceIn(0f, 1f)
                                val textLen = line.text.length
                                val sweepPos = lineProgress * (textLen + 3f)
                                val karaokeAnnotated = buildAnnotatedString {
                                    val fullEnd = (sweepPos - 3f).toInt().coerceIn(0, textLen)
                                    val fadeEnd = sweepPos.toInt().coerceIn(fullEnd, textLen)
                                    if (fullEnd > 0) {
                                        withStyle(
                                            SpanStyle(
                                                color = activeTextColor,
                                                fontWeight = FontWeight.Bold,
                                                shadow = lineShadow
                                            )
                                        ) {
                                            append(line.text.substring(0, fullEnd))
                                        }
                                    }
                                    for (chIdx in fullEnd until fadeEnd) {
                                        val frac = ((sweepPos - chIdx) / 3f).coerceIn(0f, 1f)
                                        val chAlpha = 0.42f + frac * 0.58f
                                        withStyle(
                                            SpanStyle(
                                                color = activeTextColor.copy(alpha = chAlpha),
                                                fontWeight = FontWeight.Bold,
                                                shadow = if (frac > 0.5f) lineShadow else textShadow
                                            )
                                        ) {
                                            append(line.text[chIdx])
                                        }
                                    }
                                    if (fadeEnd < textLen) {
                                        withStyle(
                                            SpanStyle(
                                                color = activeTextColor.copy(alpha = 0.42f),
                                                fontWeight = FontWeight.SemiBold,
                                                shadow = textShadow
                                            )
                                        ) {
                                            append(line.text.substring(fadeEnd))
                                        }
                                    }
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(lineTransformModifier)
                                        .combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { onLineSeek() },
                                            onLongClick = { onLineShare() }
                                        ),
                                    horizontalAlignment = currentHorizontalAlignment
                                ) {
                                    Text(
                                        text = karaokeAnnotated,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontSize = lyricFontSp,
                                            lineHeight = lyricLineHeightSp,
                                            textAlign = currentTextAlign
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (!line.translation.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = line.translation,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontSize = (lyricFontSp.value * 0.74f).sp,
                                                textAlign = currentTextAlign
                                            ),
                                            color = activeTextColor.copy(alpha = 0.85f),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            } else {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .then(lineTransformModifier)
                                        .combinedClickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null,
                                            onClick = { onLineSeek() },
                                            onLongClick = { onLineShare() }
                                        ),
                                    horizontalAlignment = currentHorizontalAlignment
                                ) {
                                    Text(
                                        text = line.text,
                                        style = MaterialTheme.typography.headlineSmall.copy(
                                            fontSize = lyricFontSp,
                                            lineHeight = lyricLineHeightSp,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                                            textAlign = currentTextAlign,
                                            shadow = lineShadow
                                        ),
                                        color = activeTextColor,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    if (!line.translation.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(3.dp))
                                        Text(
                                            text = line.translation,
                                            style = MaterialTheme.typography.bodyLarge.copy(
                                                fontSize = (lyricFontSp.value * 0.74f).sp,
                                                textAlign = currentTextAlign
                                            ),
                                            color = activeTextColor.copy(alpha = if (isActive) 0.85f else 0.65f),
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

    if (showLyricsEditor) {
        LyricsEditorSheet(
            song = song,
            initialLyrics = rawLyrics,
            onDismiss = { showLyricsEditor = false },
            onLyricsSaved = { saved ->
                playbackManager.updateLyrics(saved, source = null)
                showLyricsEditor = false
            }
        )
    }

    if (showShareCardSheet) {
        val shareLines = remember(rawLyrics, hasSyncedTimestamps, lyricsLines) {
            if (hasSyncedTimestamps) {
                lyricsLines.map { it.text }
            } else {
                rawLyrics.orEmpty().lines()
                    .map { TIME_TAG_PATTERN.matcher(it).replaceAll("").trim() }
                    .filterNot { it.startsWith("[ti:") || it.startsWith("[ar:") || it.startsWith("[al:") || it.startsWith("[by:") || it.startsWith("[offset:") || it.startsWith("[source:") }
            }
        }
        LyricsShareCardSheet(
            song = song,
            allLines = shareLines,
            initialSelectedIndices = shareCardInitialIndices,
            onDismiss = { showShareCardSheet = false }
        )
    }

    if (showSourceMenu) {
        val sheetBg = if (useDarkChrome) Color(0xFF141416) else MaterialTheme.colorScheme.surface
        val sheetOnSurface = if (useDarkChrome) Color.White else MaterialTheme.colorScheme.onSurface
        val sheetSubText = if (useDarkChrome) Color.White.copy(alpha = 0.62f) else MaterialTheme.colorScheme.onSurfaceVariant
        val sheetCardBg = if (useDarkChrome) Color(0xFF1D1D21) else MaterialTheme.colorScheme.surfaceContainerLow
        val sheetCardBorder = if (useDarkChrome) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

        ModalBottomSheet(
            onDismissRequest = { showSourceMenu = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = sheetBg,
            contentColor = sheetOnSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            dragHandle = { BottomSheetDefaults.DragHandle(color = sheetSubText.copy(alpha = 0.4f)) }
        ) {
            val syncedSources = remember { OnlineLyricsFetcher.ALL_SOURCES.filter { it.isSyncedSource } }
            val plainSources = remember { OnlineLyricsFetcher.ALL_SOURCES.filter { !it.isSyncedSource } }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.lyrics_source_menu_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = sheetOnSurface
                    )
                    Surface(
                        shape = CircleShape,
                        color = activeAccent.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.35f))
                    ) {
                        Text(
                            text = displayedSourceLabel,
                            color = activeAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                // ── User-selectable Lyrics Databases (Synced LRC + Plain) ──
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = sheetCardBg,
                    border = BorderStroke(1.dp, sheetCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.lyrics_pick_database_title),
                                color = sheetOnSurface,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.lyrics_synced_tag_hint),
                                color = activeAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        // Row 1: Auto (all 17 equal) + 12 Synced-capable databases
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val isAutoSelected = preferredSourceId == OnlineLyricsFetcher.SOURCE_AUTO
                            Surface(
                                onClick = {
                                    settingsManager.preferredLyricsSource = OnlineLyricsFetcher.SOURCE_AUTO
                                    showSourceMenu = false
                                    vibrator?.triggerLightVibration()
                                    playbackManager.fetchOnlineLyrics(
                                        song = song,
                                        forceRefresh = true,
                                        sourceOverride = OnlineLyricsFetcher.SOURCE_AUTO
                                    )
                                },
                                shape = CircleShape,
                                color = if (isAutoSelected) activeAccent.copy(alpha = 0.22f) else sheetBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (isAutoSelected) activeAccent else sheetCardBorder
                                ),
                                modifier = Modifier.bounceClick(0.95f)
                            ) {
                                Text(
                                    text = stringResource(R.string.lyrics_source_auto_all),
                                    color = if (isAutoSelected) activeAccent else sheetOnSurface,
                                    fontSize = 12.sp,
                                    fontWeight = if (isAutoSelected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }

                            syncedSources.forEach { src ->
                                val isSelected = preferredSourceId == src.id
                                Surface(
                                    onClick = {
                                        settingsManager.preferredLyricsSource = src.id
                                        showSourceMenu = false
                                        vibrator?.triggerLightVibration()
                                        playbackManager.fetchOnlineLyrics(
                                            song = song,
                                            forceRefresh = true,
                                            sourceOverride = src.id
                                        )
                                    },
                                    shape = CircleShape,
                                    color = if (isSelected) activeAccent.copy(alpha = 0.22f) else sheetBg,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) activeAccent else sheetCardBorder
                                    ),
                                    modifier = Modifier.bounceClick(0.95f)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(6.dp)
                                                .clip(CircleShape)
                                                .background(if (isSelected) activeAccent else activeAccent.copy(alpha = 0.65f))
                                        )
                                        Text(
                                            text = src.displayName,
                                            color = if (isSelected) activeAccent else sheetOnSurface,
                                            fontSize = 12.sp,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }

                        // Row 2: 5 Plain-text databases
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            plainSources.forEach { src ->
                                val isSelected = preferredSourceId == src.id
                                Surface(
                                    onClick = {
                                        settingsManager.preferredLyricsSource = src.id
                                        showSourceMenu = false
                                        vibrator?.triggerLightVibration()
                                        playbackManager.fetchOnlineLyrics(
                                            song = song,
                                            forceRefresh = true,
                                            sourceOverride = src.id
                                        )
                                    },
                                    shape = CircleShape,
                                    color = if (isSelected) activeAccent.copy(alpha = 0.22f) else sheetBg,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) activeAccent else sheetCardBorder
                                    ),
                                    modifier = Modifier.bounceClick(0.95f)
                                ) {
                                    Text(
                                        text = src.displayName,
                                        color = if (isSelected) activeAccent else sheetSubText,
                                        fontSize = 12.sp,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // 1. Offline vocal analysis in audio
                LyricsSourceMenuItem(
                    icon = SolarIcons.Mic,
                    title = stringResource(R.string.lyrics_offline_vocal_sync),
                    subtitle = stringResource(R.string.lyrics_offline_vocal_sync_desc),
                    accentColor = activeAccent,
                    highlighted = true,
                    cardBg = sheetCardBg,
                    cardBorder = sheetCardBorder,
                    titleColor = sheetOnSurface,
                    subtitleColor = sheetSubText,
                    enabled = !isAutoSyncing,
                    onClick = {
                        showSourceMenu = false
                        vibrator?.triggerLightVibration()
                        runAutoSync(false)
                    }
                )

                // 2. Smart auto-sync (All synced databases + improved vocal alignment)
                LyricsSourceMenuItem(
                    icon = SolarIcons.Sparkles,
                    title = stringResource(R.string.lyrics_smart_auto_sync),
                    subtitle = stringResource(R.string.lyrics_smart_auto_sync_desc),
                    accentColor = activeAccent,
                    highlighted = false,
                    cardBg = sheetCardBg,
                    cardBorder = sheetCardBorder,
                    titleColor = sheetOnSurface,
                    subtitleColor = sheetSubText,
                    enabled = !isAutoSyncing,
                    onClick = {
                        showSourceMenu = false
                        vibrator?.triggerLightVibration()
                        runAutoSync(true)
                    }
                )

                // 3. Refresh from selected online databases
                LyricsSourceMenuItem(
                    icon = SolarIcons.Refresh,
                    title = stringResource(R.string.lyrics_refresh_online),
                    subtitle = stringResource(R.string.lyrics_refresh_online_desc),
                    accentColor = sheetOnSurface,
                    highlighted = false,
                    cardBg = sheetCardBg,
                    cardBorder = sheetCardBorder,
                    titleColor = sheetOnSurface,
                    subtitleColor = sheetSubText,
                    enabled = !isAutoSyncing,
                    onClick = {
                        showSourceMenu = false
                        vibrator?.triggerLightVibration()
                        playbackManager.fetchOnlineLyrics(song, forceRefresh = true)
                    }
                )

                // 4. Strip timings back to plain text (only when currently synced)
                if (hasSyncedTimestamps) {
                    LyricsSourceMenuItem(
                        icon = SolarIcons.Close,
                        title = stringResource(R.string.lyrics_strip_to_plain),
                        subtitle = stringResource(R.string.lyrics_strip_to_plain_desc),
                        accentColor = Color(0xFFFF6B6B),
                        highlighted = false,
                        cardBg = sheetCardBg,
                        cardBorder = sheetCardBorder,
                        titleColor = sheetOnSurface,
                        subtitleColor = sheetSubText,
                        enabled = !isAutoSyncing,
                        onClick = {
                            showSourceMenu = false
                            val stripped = LyricsStorageManager.stripTimestamps(rawLyrics.orEmpty())
                            if (stripped.isNotBlank()) {
                                lyricsStorage.saveLyrics(song, stripped)
                                playbackManager.updateLyrics(
                                    stripped,
                                    source = context.getString(R.string.lyrics_source_local)
                                )
                                vibrator?.triggerLightVibration()
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun LyricsSourceMenuItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    accentColor: Color,
    highlighted: Boolean,
    cardBg: Color,
    cardBorder: Color,
    titleColor: Color,
    subtitleColor: Color,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(18.dp),
        color = if (highlighted) accentColor.copy(alpha = 0.14f) else cardBg,
        border = BorderStroke(
            width = 1.dp,
            color = if (highlighted) accentColor.copy(alpha = 0.42f) else cardBorder
        ),
        modifier = Modifier
            .fillMaxWidth()
            .bounceClick(0.97f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = if (highlighted) 0.22f else 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    color = titleColor,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = subtitleColor,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}


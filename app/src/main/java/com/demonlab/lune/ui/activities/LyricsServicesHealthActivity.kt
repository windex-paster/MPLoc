package com.demonlab.lune.ui.activities

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demonlab.lune.R
import com.demonlab.lune.tools.LyricsServiceCheckResult
import com.demonlab.lune.tools.LyricsServiceStatus
import com.demonlab.lune.tools.LyricsSourceInfo
import com.demonlab.lune.tools.OnlineLyricsFetcher
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.ui.components.AppBlurBackdrop
import com.demonlab.lune.ui.icons.SolarIcons
import com.demonlab.lune.ui.theme.LuneTheme
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.triggerLightVibration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LyricsServicesHealthActivity : ComponentActivity() {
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

            LuneTheme(
                darkTheme = targetDarkTheme,
                dynamicColor = true,
                useCustomColors = settingsManager.useCustomColors,
                customColorPalette = settingsManager.customColorPalette,
                useAmoledPitchBlack = settingsManager.useAmoledPitchBlack
            ) {
                LyricsServicesHealthScreen(
                    onBack = { finish() },
                    settingsManager = settingsManager
                )
            }
        }
    }
}

private sealed class ServiceHealthUiState {
    object Idle : ServiceHealthUiState()
    object Checking : ServiceHealthUiState()
    data class Done(val result: LyricsServiceCheckResult) : ServiceHealthUiState()
}

private data class HealthScreenPalette(
    val pageBg: Color,
    val cardBg: Color,
    val innerBg: Color,
    val border: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val activePillBg: Color,
    val activePillFg: Color,
    val chipBg: Color,
    val isBlurActive: Boolean
)

@Composable
private fun rememberHealthPalette(
    isDarkTheme: Boolean,
    isBlurActive: Boolean
): HealthScreenPalette {
    val primary = MaterialTheme.colorScheme.primary
    return remember(isDarkTheme, isBlurActive, primary) {
        when {
            isBlurActive -> HealthScreenPalette(
                pageBg = Color.Transparent,
                cardBg = if (isDarkTheme) Color.Black.copy(alpha = 0.36f) else Color.Black.copy(alpha = 0.25f),
                innerBg = Color.White.copy(alpha = 0.10f),
                border = Color.White.copy(alpha = 0.18f),
                textPrimary = Color.White,
                textSecondary = Color.White.copy(alpha = 0.72f),
                activePillBg = Color.White,
                activePillFg = Color(0xFF0E0E11),
                chipBg = Color.White.copy(alpha = 0.13f),
                isBlurActive = true
            )
            isDarkTheme -> HealthScreenPalette(
                pageBg = Color(0xFF000000),
                cardBg = Color(0xFF111114),
                innerBg = Color(0xFF1A1A20),
                border = Color.White.copy(alpha = 0.08f),
                textPrimary = Color.White,
                textSecondary = Color.White.copy(alpha = 0.62f),
                activePillBg = Color.White,
                activePillFg = Color(0xFF0B0B0E),
                chipBg = Color(0xFF1D1D23),
                isBlurActive = false
            )
            else -> HealthScreenPalette(
                pageBg = Color(0xFFFFFFFF),
                cardBg = Color(0xFFF6F6F9),
                innerBg = Color(0xFFECECF2),
                border = Color.Black.copy(alpha = 0.07f),
                textPrimary = Color(0xFF101014),
                textSecondary = Color(0xFF101014).copy(alpha = 0.60f),
                activePillBg = Color(0xFF101014),
                activePillFg = Color.White,
                chipBg = Color(0xFFE7E7EE),
                isBlurActive = false
            )
        }
    }
}

private data class QueryPreset(
    val label: String,
    val artist: String,
    val title: String,
    val durationMs: Long
)

@Composable
private fun LyricsServicesHealthScreen(
    onBack: () -> Unit,
    settingsManager: SettingsManager
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()

    val themeMode = settingsManager.themeMode
    val isDarkTheme = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val currentSong = PlaybackManager.currentSong
    val hasBlurBackground = settingsManager.isBlurEnabled &&
        currentSong != null &&
        (currentSong.albumArtUri != null || currentSong.coverUrl != null)

    val palette = rememberHealthPalette(isDarkTheme = isDarkTheme, isBlurActive = hasBlurBackground)

    val allSources = remember { OnlineLyricsFetcher.ALL_SOURCES }
    val syncedSources = remember(allSources) { allSources.filter { it.isSyncedSource } }
    val plainSources = remember(allSources) { allSources.filter { !it.isSyncedSource } }

    var artistInput by remember { mutableStateOf("Imagine Dragons") }
    var titleInput by remember { mutableStateOf("Believer") }
    var durationMsInput by remember { mutableStateOf(204_000L) }

    val states = remember {
        mutableStateMapOf<String, ServiceHealthUiState>().apply {
            allSources.forEach { put(it.id, ServiceHealthUiState.Idle) }
        }
    }
    var isRunningAll by remember { mutableStateOf(false) }
    var activeBatchJob by remember { mutableStateOf<Job?>(null) }

    val preferredSourceId = settingsManager.preferredLyricsSource

    fun checkSingle(sourceId: String, artist: String, title: String, durationMs: Long) {
        if (title.isBlank()) return
        states[sourceId] = ServiceHealthUiState.Checking
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                OnlineLyricsFetcher.testSource(
                    sourceId = sourceId,
                    artist = artist,
                    title = title,
                    durationMs = durationMs
                )
            }
            states[sourceId] = ServiceHealthUiState.Done(result)
        }
    }

    fun checkAll(artist: String = artistInput, title: String = titleInput, durationMs: Long = durationMsInput) {
        if (title.isBlank()) return
        focusManager.clearFocus()
        activeBatchJob?.cancel()
        isRunningAll = true
        allSources.forEach { states[it.id] = ServiceHealthUiState.Checking }
        activeBatchJob = scope.launch {
            try {
                allSources.map { src ->
                    async(Dispatchers.IO) {
                        val res = OnlineLyricsFetcher.testSource(
                            sourceId = src.id,
                            artist = artist,
                            title = title,
                            durationMs = durationMs
                        )
                        withContext(Dispatchers.Main) {
                            states[src.id] = ServiceHealthUiState.Done(res)
                        }
                    }
                }.awaitAll()
            } finally {
                isRunningAll = false
            }
        }
    }

    // Automatically run a live check on open so the user sees fresh statuses right away
    LaunchedEffect(Unit) {
        checkAll(artistInput, titleInput, durationMsInput)
    }

    val doneResults = allSources.mapNotNull { (states[it.id] as? ServiceHealthUiState.Done)?.result }
    val workingCount = doneResults.count { it.status == LyricsServiceStatus.WORKING }
    val notFoundCount = doneResults.count { it.status == LyricsServiceStatus.NOT_FOUND }
    val issueCount = doneResults.count {
        it.status == LyricsServiceStatus.ERROR ||
            it.status == LyricsServiceStatus.TIMEOUT ||
            it.status == LyricsServiceStatus.GEO_BLOCKED
    }
    val completedCount = doneResults.size
    val avgLatencyMs = remember(doneResults) {
        val working = doneResults.filter { it.status == LyricsServiceStatus.WORKING }
        if (working.isEmpty()) 0L else working.sumOf { it.latencyMs } / working.size
    }

    val currentTrackLabel = stringResource(R.string.lyrics_health_preset_current)
    val presets = remember(currentSong, currentTrackLabel) {
        buildList {
            if (currentSong != null) {
                val (normA, normT) = OnlineLyricsFetcher.normalizeSongQuery(currentSong)
                if (normT.isNotBlank()) {
                    add(QueryPreset(currentTrackLabel, normA, normT, currentSong.duration))
                }
            }
            add(QueryPreset("Believer (EN)", "Imagine Dragons", "Believer", 204_000L))
            add(QueryPreset("Группа крови (RU)", "Кино", "Группа крови", 284_000L))
            add(QueryPreset("Blinding Lights", "The Weeknd", "Blinding Lights", 200_000L))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (hasBlurBackground) Color.Black else palette.pageBg)
    ) {
        if (hasBlurBackground && currentSong != null) {
            AppBlurBackdrop(
                artworkUri = currentSong.albumArtUri,
                artworkUrl = currentSong.coverUrl,
                isDarkTheme = isDarkTheme,
                blurIntensity = settingsManager.blurIntensity,
                darknessFactor = 0.56f,
                modifier = Modifier.fillMaxSize()
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
        ) {
            // ── Top Bar ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = palette.cardBg,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier
                        .size(42.dp)
                        .bounceClick {
                            triggerLightVibration(context)
                            onBack()
                        }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = SolarIcons.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = palette.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.lyrics_health_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.lyrics_health_subtitle, allSources.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = palette.activePillBg,
                    modifier = Modifier.bounceClick {
                        triggerLightVibration(context)
                        checkAll()
                    }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (isRunningAll) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = palette.activePillFg
                            )
                        } else {
                            Icon(
                                imageVector = SolarIcons.Refresh,
                                contentDescription = null,
                                tint = palette.activePillFg,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                        Text(
                            text = stringResource(
                                if (isRunningAll) R.string.lyrics_health_checking
                                else R.string.lyrics_health_check_all
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.activePillFg
                        )
                    }
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = 4.dp,
                    bottom = 32.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ── Summary & Test Query Hero Card ──
                item(key = "summary_card") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = palette.cardBg,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Live summary stats row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = if (completedCount == 0 && !isRunningAll) {
                                            stringResource(R.string.lyrics_health_ready)
                                        } else {
                                            stringResource(
                                                R.string.lyrics_health_summary_working,
                                                workingCount,
                                                allSources.size
                                            )
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = palette.textPrimary
                                    )
                                    val subLine = if (avgLatencyMs > 0L) {
                                        stringResource(R.string.lyrics_health_avg_latency, avgLatencyMs)
                                    } else {
                                        stringResource(R.string.lyrics_health_test_query_hint)
                                    }
                                    Text(
                                        text = subLine,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    SummaryCounterPill(
                                        count = workingCount,
                                        color = Color(0xFF34C759),
                                        bgAlpha = if (isDarkTheme || hasBlurBackground) 0.18f else 0.14f
                                    )
                                    if (notFoundCount > 0) {
                                        SummaryCounterPill(
                                            count = notFoundCount,
                                            color = Color(0xFFF5A623),
                                            bgAlpha = if (isDarkTheme || hasBlurBackground) 0.18f else 0.14f
                                        )
                                    }
                                    if (issueCount > 0) {
                                        SummaryCounterPill(
                                            count = issueCount,
                                            color = Color(0xFFFF453A),
                                            bgAlpha = if (isDarkTheme || hasBlurBackground) 0.18f else 0.14f
                                        )
                                    }
                                }
                            }

                            AnimatedVisibility(
                                visible = isRunningAll,
                                enter = fadeIn(tween(180)),
                                exit = fadeOut(tween(180))
                            ) {
                                LinearProgressIndicator(
                                    progress = { (completedCount.toFloat() / allSources.size.coerceAtLeast(1)).coerceIn(0.05f, 1f) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = Color(0xFF34C759),
                                    trackColor = palette.innerBg
                                )
                            }

                            // Editable Artist & Title test query inputs
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = artistInput,
                                    onValueChange = {
                                        artistInput = it
                                        durationMsInput = 0L
                                    },
                                    label = { Text(stringResource(R.string.lyrics_health_artist_label), fontSize = 11.sp) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = palette.textPrimary.copy(alpha = 0.6f),
                                        unfocusedBorderColor = palette.border,
                                        focusedLabelColor = palette.textPrimary,
                                        unfocusedLabelColor = palette.textSecondary,
                                        cursorColor = palette.textPrimary,
                                        focusedContainerColor = palette.innerBg,
                                        unfocusedContainerColor = palette.innerBg
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = titleInput,
                                    onValueChange = {
                                        titleInput = it
                                        durationMsInput = 0L
                                    },
                                    label = { Text(stringResource(R.string.lyrics_health_track_label), fontSize = 11.sp) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.textPrimary),
                                    shape = RoundedCornerShape(14.dp),
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { checkAll() }),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = palette.textPrimary.copy(alpha = 0.6f),
                                        unfocusedBorderColor = palette.border,
                                        focusedLabelColor = palette.textPrimary,
                                        unfocusedLabelColor = palette.textSecondary,
                                        cursorColor = palette.textPrimary,
                                        focusedContainerColor = palette.innerBg,
                                        unfocusedContainerColor = palette.innerBg
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            // Quick test presets
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                presets.forEach { preset ->
                                    val isSelected = artistInput.equals(preset.artist, ignoreCase = true) &&
                                        titleInput.equals(preset.title, ignoreCase = true)
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (isSelected) palette.activePillBg else palette.chipBg,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isSelected) palette.activePillBg else palette.border
                                        ),
                                        modifier = Modifier.clickable {
                                            triggerLightVibration(context)
                                            artistInput = preset.artist
                                            titleInput = preset.title
                                            durationMsInput = preset.durationMs
                                            checkAll(preset.artist, preset.title, preset.durationMs)
                                        }
                                    ) {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            color = if (isSelected) palette.activePillFg else palette.textPrimary,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Synced-capable databases section ──
                item(key = "header_synced") {
                    Text(
                        text = stringResource(R.string.lyrics_health_section_synced, syncedSources.size),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(start = 6.dp, top = 8.dp, bottom = 2.dp)
                    )
                }

                items(syncedSources, key = { it.id }) { source ->
                    LyricsServiceHealthRow(
                        source = source,
                        state = states[source.id] ?: ServiceHealthUiState.Idle,
                        isPreferred = preferredSourceId == source.id,
                        palette = palette,
                        onRecheck = {
                            triggerLightVibration(context)
                            checkSingle(source.id, artistInput, titleInput, durationMsInput)
                        }
                    )
                }

                // ── Plain-text fallback databases section ──
                item(key = "header_plain") {
                    Text(
                        text = stringResource(R.string.lyrics_health_section_plain, plainSources.size),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textSecondary,
                        modifier = Modifier.padding(start = 6.dp, top = 10.dp, bottom = 2.dp)
                    )
                }

                items(plainSources, key = { it.id }) { source ->
                    LyricsServiceHealthRow(
                        source = source,
                        state = states[source.id] ?: ServiceHealthUiState.Idle,
                        isPreferred = preferredSourceId == source.id,
                        palette = palette,
                        onRecheck = {
                            triggerLightVibration(context)
                            checkSingle(source.id, artistInput, titleInput, durationMsInput)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SummaryCounterPill(
    count: Int,
    color: Color,
    bgAlpha: Float
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = color.copy(alpha = bgAlpha)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = color
            )
        }
    }
}

@Composable
private fun LyricsServiceHealthRow(
    source: LyricsSourceInfo,
    state: ServiceHealthUiState,
    isPreferred: Boolean,
    palette: HealthScreenPalette,
    onRecheck: () -> Unit
) {
    val accentColorTarget = when (state) {
        is ServiceHealthUiState.Idle -> palette.textSecondary
        is ServiceHealthUiState.Checking -> palette.textPrimary
        is ServiceHealthUiState.Done -> when (state.result.status) {
            LyricsServiceStatus.WORKING -> Color(0xFF34C759)
            LyricsServiceStatus.NOT_FOUND -> Color(0xFFF5A623)
            LyricsServiceStatus.GEO_BLOCKED -> Color(0xFFFF9500)
            LyricsServiceStatus.TIMEOUT, LyricsServiceStatus.ERROR -> Color(0xFFFF453A)
        }
    }
    val accentColor by animateColorAsState(
        targetValue = accentColorTarget,
        animationSpec = tween(220),
        label = "service_status_color"
    )

    val statusText = when (state) {
        is ServiceHealthUiState.Idle -> stringResource(R.string.lyrics_health_status_idle)
        is ServiceHealthUiState.Checking -> stringResource(R.string.lyrics_health_checking)
        is ServiceHealthUiState.Done -> {
            val res = state.result
            when (res.status) {
                LyricsServiceStatus.WORKING -> {
                    val syncTag = when {
                        res.hasWordSync -> stringResource(R.string.lyrics_health_type_word)
                        res.isSynced -> stringResource(R.string.lyrics_health_type_synced)
                        else -> stringResource(R.string.lyrics_health_type_plain)
                    }
                    stringResource(
                        R.string.lyrics_health_status_working_fmt,
                        res.latencyMs,
                        syncTag,
                        res.lineCount
                    )
                }
                LyricsServiceStatus.NOT_FOUND -> {
                    stringResource(R.string.lyrics_health_status_not_found_fmt, res.latencyMs)
                }
                LyricsServiceStatus.GEO_BLOCKED -> {
                    stringResource(R.string.lyrics_health_status_geo_fmt, res.latencyMs)
                }
                LyricsServiceStatus.TIMEOUT -> {
                    stringResource(R.string.lyrics_health_status_timeout_fmt, res.latencyMs)
                }
                LyricsServiceStatus.ERROR -> {
                    val errDetail = res.detail.ifBlank { "Error" }
                    stringResource(R.string.lyrics_health_status_error_fmt, errDetail, res.latencyMs)
                }
            }
        }
    }

    val previewLine = (state as? ServiceHealthUiState.Done)
        ?.result
        ?.takeIf { it.status == LyricsServiceStatus.WORKING && it.previewLine.isNotBlank() }
        ?.previewLine
        .orEmpty()

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = palette.cardBg,
        border = BorderStroke(
            width = 1.dp,
            color = if (state is ServiceHealthUiState.Done && state.result.status == LyricsServiceStatus.WORKING) {
                Color(0xFF34C759).copy(alpha = 0.28f)
            } else {
                palette.border
            }
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRecheck)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Status icon container
            Surface(
                shape = CircleShape,
                color = accentColor.copy(alpha = 0.14f),
                modifier = Modifier.size(38.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when (state) {
                        is ServiceHealthUiState.Checking -> {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = palette.textPrimary
                            )
                        }
                        is ServiceHealthUiState.Idle -> {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(palette.textSecondary.copy(alpha = 0.5f))
                            )
                        }
                        is ServiceHealthUiState.Done -> {
                            val icon = when (state.result.status) {
                                LyricsServiceStatus.WORKING -> SolarIcons.CheckCircle
                                LyricsServiceStatus.NOT_FOUND -> SolarIcons.Info
                                LyricsServiceStatus.GEO_BLOCKED -> SolarIcons.Warning
                                LyricsServiceStatus.TIMEOUT, LyricsServiceStatus.ERROR -> SolarIcons.CloseCircle
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = source.displayName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isPreferred) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = palette.chipBg
                        ) {
                            Text(
                                text = stringResource(R.string.lyrics_health_selected_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.textPrimary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (state is ServiceHealthUiState.Done) FontWeight.Medium else FontWeight.Normal,
                    color = if (state is ServiceHealthUiState.Done) accentColor else palette.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                if (previewLine.isNotBlank()) {
                    Text(
                        text = "«$previewLine»",
                        style = MaterialTheme.typography.bodySmall,
                        fontStyle = FontStyle.Italic,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            Surface(
                shape = CircleShape,
                color = palette.innerBg,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier
                    .size(36.dp)
                    .bounceClick(onClick = onRecheck)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = SolarIcons.Refresh,
                        contentDescription = stringResource(R.string.lyrics_health_recheck_one),
                        tint = palette.textPrimary,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }
    }
}

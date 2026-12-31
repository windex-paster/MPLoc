package com.demonlab.lune.ui.lyrics
import com.demonlab.lune.ui.icons.SolarIcons

import android.content.ClipboardManager
import android.content.Context
import android.os.Vibrator
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import android.view.WindowManager
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import coil.compose.AsyncImage
import com.demonlab.lune.tools.SettingsManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.demonlab.lune.R
import com.demonlab.lune.tools.CharsetUtils
import com.demonlab.lune.tools.LyricsStorageManager
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.triggerLightVibration
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.regex.Pattern

private data class SyncLine(
    val id: Int,
    var text: String,
    var timeMs: Long? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsEditorSheet(
    song: Song,
    initialLyrics: String?,
    onDismiss: () -> Unit,
    onLyricsSaved: (String) -> Unit
) {
    val context = LocalContext.current
    val vibrator = remember(context) { context.getSystemService(Vibrator::class.java) }
    val playbackManager = remember { PlaybackManager.getInstance(context) }
    val lyricsStorage = remember { LyricsStorageManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemDark
    }
    val hasBlurBackground = settingsManager.isBlurEnabled && ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))

    val sheetTextColor = if (hasBlurBackground) {
        if (isDarkTheme) Color.White else Color(0xFF1C1C1E)
    } else MaterialTheme.colorScheme.onSurface

    val sheetTextSecondaryColor = if (hasBlurBackground) {
        if (isDarkTheme) Color.White.copy(alpha = 0.70f) else Color(0xFF1C1C1E).copy(alpha = 0.65f)
    } else MaterialTheme.colorScheme.onSurfaceVariant

    val sheetCardBg = if (hasBlurBackground) {
        if (isDarkTheme) Color.White.copy(alpha = 0.10f) else Color.Black.copy(alpha = 0.06f)
    } else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)

    val sheetCardActiveBg = if (hasBlurBackground) {
        if (isDarkTheme) Color.White.copy(alpha = 0.22f) else Color.Black.copy(alpha = 0.14f)
    } else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)

    val sheetBorderColor = if (hasBlurBackground) {
        if (isDarkTheme) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.12f)
    } else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    val tabIndicatorColor = if (hasBlurBackground) {
        if (isDarkTheme) Color.White else Color(0xFF1C1C1E)
    } else MaterialTheme.colorScheme.primary

    // Pin the song that was open when editing began so automatic track transitions
    // never cause timings or edits to be saved onto the next track.
    val targetSong = remember { song }
    val isTargetSongActive = playbackManager.currentSong?.id == targetSong.id

    var selectedTab by remember { mutableIntStateOf(0) }
    var textContent by remember { mutableStateOf(initialLyrics ?: "") }
    val hasCustomLyrics = remember(targetSong.id) { lyricsStorage.hasCustomLyrics(targetSong) }

    // Synchronizer state
    val syncLines = remember { mutableStateListOf<SyncLine>() }
    var activeSyncIndex by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()

    // Function to parse raw text into SyncLine items
    fun parseTextToSyncLines(raw: String) {
        syncLines.clear()
        val timeRegex = Pattern.compile("[\\[<](\\d{1,2}):(\\d{2})[.:](\\d{1,3})[\\]>]")
        var counter = 0
        raw.lines().forEach { rawLine ->
            val trimmed = rawLine.trim()
            if (trimmed.isEmpty()) return@forEach
            if (trimmed.startsWith("[ti:", ignoreCase = true) ||
                trimmed.startsWith("[ar:", ignoreCase = true) ||
                trimmed.startsWith("[al:", ignoreCase = true) ||
                trimmed.startsWith("[by:", ignoreCase = true) ||
                trimmed.startsWith("[offset:", ignoreCase = true) ||
                trimmed.startsWith("[source:", ignoreCase = true)
            ) return@forEach

            val matcher = timeRegex.matcher(trimmed)
            var foundTime: Long? = null
            if (matcher.find()) {
                val m = matcher.group(1)?.toLongOrNull() ?: 0L
                val s = matcher.group(2)?.toLongOrNull() ?: 0L
                val msStr = matcher.group(3) ?: "0"
                val ms = when (msStr.length) {
                    1 -> (msStr.toLongOrNull() ?: 0L) * 100
                    2 -> (msStr.toLongOrNull() ?: 0L) * 10
                    else -> msStr.take(3).toLongOrNull() ?: 0L
                }
                foundTime = (m * 60 * 1000) + (s * 1000) + ms
            }
            val cleanText = timeRegex.matcher(trimmed).replaceAll("").trim()
            if (cleanText.isNotEmpty() || foundTime != null) {
                syncLines.add(SyncLine(id = counter++, text = cleanText, timeMs = foundTime))
            }
        }
        activeSyncIndex = syncLines.indexOfFirst { it.timeMs == null }.coerceAtLeast(0)
    }

    // Initialize sync lines from current textContent
    LaunchedEffect(Unit) {
        parseTextToSyncLines(textContent)
    }

    // Convert sync lines back to LRC string
    fun buildLrcFromSyncLines(): String {
        val sb = StringBuilder()
        for (line in syncLines) {
            val t = line.timeMs
            if (t != null) {
                sb.append(LyricsStorageManager.formatLrcTimestamp(t))
                if (line.text.isNotEmpty()) {
                    sb.append(" ").append(line.text)
                }
            } else {
                sb.append(line.text)
            }
            sb.append("\n")
        }
        return sb.toString().trim()
    }

    // Auto-sync state
    var isAutoSyncing by remember(targetSong.id) { mutableStateOf(false) }
    var autoSyncStageRes by remember(targetSong.id) { mutableIntStateOf(R.string.auto_sync_searching_online) }
    var autoSyncProgress by remember(targetSong.id) { mutableFloatStateOf(0f) }

    fun triggerAutoSync() {
        if (isAutoSyncing) return
        val sourceText = if (selectedTab == 1) buildLrcFromSyncLines() else textContent
        isAutoSyncing = true
        autoSyncProgress = 0.05f
        autoSyncStageRes = R.string.auto_sync_searching_online
        scope.launch {
            try {
                val res = com.demonlab.lune.tools.AutoLyricsSyncEngine.autoSync(
                    context = context,
                    song = targetSong,
                    rawInputLyrics = sourceText,
                    allowOnlineLookup = true,
                    onProgress = { stageRes, prog ->
                        autoSyncStageRes = stageRes
                        autoSyncProgress = prog
                    }
                )
                if (res != null && res.lrc.isNotBlank()) {
                    textContent = res.lrc
                    parseTextToSyncLines(res.lrc)
                    vibrator?.triggerLightVibration()
                    val msg = when (res.method) {
                        com.demonlab.lune.tools.AutoSyncMethod.ONLINE_MATCH ->
                            context.getString(R.string.auto_sync_done_online, res.sourceName ?: "LRCLIB")
                        com.demonlab.lune.tools.AutoSyncMethod.AUDIO_VOCAL_ANALYSIS ->
                            context.getString(R.string.auto_sync_done_audio)
                        com.demonlab.lune.tools.AutoSyncMethod.SYLLABLE_ESTIMATE ->
                            context.getString(R.string.auto_sync_done_estimate)
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(context, context.getString(R.string.auto_sync_failed), Toast.LENGTH_SHORT).show()
                }
            } catch (_: Throwable) {
                Toast.makeText(context, context.getString(R.string.auto_sync_failed), Toast.LENGTH_SHORT).show()
            } finally {
                isAutoSyncing = false
                autoSyncProgress = 0f
            }
        }
    }

    // Playback progress ticker for live sync (only tracks progress while targetSong is active)
    var currentProgress by remember {
        mutableFloatStateOf(if (playbackManager.currentSong?.id == targetSong.id) playbackManager.getProgress() else 0f)
    }
    var isScrubbing by remember(targetSong.id) { mutableStateOf(false) }
    var scrubPositionMs by remember(targetSong.id) { mutableLongStateOf(0L) }
    val isPlaying = isTargetSongActive && playbackManager.isPlaying
    LaunchedEffect(selectedTab, isTargetSongActive) {
        while (selectedTab == 1 && isTargetSongActive) {
            if (!isScrubbing) {
                currentProgress = playbackManager.getProgress()
            }
            delay(50)
        }
    }

    val totalDurationMs = targetSong.duration.coerceAtLeast(1L)
    val currentPositionMs = if (isScrubbing) {
        scrubPositionMs.coerceIn(0L, totalDurationMs)
    } else {
        (totalDurationMs * currentProgress).toLong().coerceIn(0L, totalDurationMs)
    }

    // Import .lrc launcher
    val importLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            try {
                context.contentResolver.openInputStream(it)?.use { stream ->
                    val bytes = stream.readBytes()
                    val decoded = CharsetUtils.decodeBytes(bytes)
                    if (decoded.isNotBlank()) {
                        textContent = decoded
                        parseTextToSyncLines(decoded)
                        Toast.makeText(context, context.getString(R.string.import_success), Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.export_error), Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Export .lrc launcher
    val exportLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        uri?.let {
            try {
                context.contentResolver.openOutputStream(it)?.use { stream ->
                    val contentToExport = if (selectedTab == 1) buildLrcFromSyncLines() else textContent
                    stream.write(contentToExport.toByteArray(Charsets.UTF_8))
                    Toast.makeText(context, context.getString(R.string.export_success), Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, context.getString(R.string.export_error), Toast.LENGTH_SHORT).show()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val view = LocalView.current
        SideEffect {
            var parent = view.parent
            while (parent != null) {
                if (parent is DialogWindowProvider) {
                    @Suppress("DEPRECATION")
                    parent.window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                    break
                }
                parent = parent.parent
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            if (hasBlurBackground) {
                // Blurred Background with album art
                AsyncImage(
                    model = targetSong.coverUrl ?: targetSong.albumArtUri ?: targetSong.uri,
                    contentDescription = null,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(50.dp)
                        .alpha(0.55f),
                    contentScale = ContentScale.Crop
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = if (isDarkTheme) {
                                    listOf(
                                        Color.Black.copy(alpha = 0.65f),
                                        Color.Black.copy(alpha = 0.85f)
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
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .imePadding()
                    .navigationBarsPadding()
            ) {
                // Top Bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.bounceClick()
                    ) {
                        Surface(
                            shape = CircleShape,
                            color = if (hasBlurBackground) (if (isDarkTheme) Color.White.copy(alpha = 0.15f) else Color.Black.copy(alpha = 0.08f)) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    SolarIcons.Close,
                                    contentDescription = "Close",
                                    tint = sheetTextColor,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.lyrics_editor),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = sheetTextColor,
                            maxLines = 1
                        )
                        Text(
                            text = "${targetSong.title} • ${targetSong.artist}",
                            style = MaterialTheme.typography.bodySmall,
                            color = sheetTextSecondaryColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (hasCustomLyrics) {
                        IconButton(
                            onClick = {
                                lyricsStorage.deleteCustomLyrics(targetSong)
                                if (playbackManager.currentSong?.id == targetSong.id) {
                                    playbackManager.updateLyrics(null)
                                }
                                Toast.makeText(context, context.getString(R.string.lyrics_deleted), Toast.LENGTH_SHORT).show()
                                onDismiss()
                            },
                            modifier = Modifier.bounceClick()
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        SolarIcons.Delete,
                                        contentDescription = stringResource(R.string.delete_custom_lyrics),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                    }

                    Button(
                        onClick = {
                            val finalContent = if (selectedTab == 1) buildLrcFromSyncLines() else textContent
                            if (finalContent.isNotBlank()) {
                                lyricsStorage.saveLyrics(targetSong, finalContent)
                                if (playbackManager.currentSong?.id == targetSong.id) {
                                    playbackManager.updateLyrics(finalContent)
                                }
                                onLyricsSaved(finalContent)
                                Toast.makeText(context, context.getString(R.string.lyrics_saved), Toast.LENGTH_SHORT).show()
                                onDismiss()
                            }
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (hasBlurBackground) {
                                if (isDarkTheme) Color.White else Color(0xFF1C1C1E)
                            } else MaterialTheme.colorScheme.primary,
                            contentColor = if (hasBlurBackground) {
                                if (isDarkTheme) Color.Black else Color.White
                            } else MaterialTheme.colorScheme.onPrimary
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                        modifier = Modifier.bounceClick()
                    ) {
                        Text(stringResource(R.string.save), fontWeight = FontWeight.Bold)
                    }
                }

                // Tabs: Text / LRC & Live Sync
                PrimaryTabRow(
                    selectedTabIndex = selectedTab,
                    containerColor = Color.Transparent,
                    contentColor = sheetTextColor,
                    indicator = {
                        TabRowDefaults.PrimaryIndicator(
                            modifier = Modifier.tabIndicatorOffset(selectedTab),
                            color = tabIndicatorColor,
                            width = 48.dp,
                            height = 3.dp,
                            shape = RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp)
                        )
                    },
                    divider = {}
                ) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = {
                            if (selectedTab == 1) {
                                textContent = buildLrcFromSyncLines()
                            }
                            selectedTab = 0
                        },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    SolarIcons.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (selectedTab == 0) tabIndicatorColor else sheetTextSecondaryColor
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.tab_text_lrc),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selectedTab == 0) tabIndicatorColor else sheetTextSecondaryColor
                                )
                            }
                        }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = {
                            parseTextToSyncLines(textContent)
                            selectedTab = 1
                        },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    SolarIcons.Stopwatch,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                    tint = if (selectedTab == 1) tabIndicatorColor else sheetTextSecondaryColor
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    stringResource(R.string.tab_sync),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selectedTab == 1) tabIndicatorColor else sheetTextSecondaryColor
                                )
                            }
                        }
                    )
                }

                HorizontalDivider(color = sheetBorderColor)

                // Content for Tab 0: Text / LRC
                if (selectedTab == 0) {
                    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
                    val isSmallHeight = screenHeight < 680.dp

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp, vertical = if (isSmallHeight) 8.dp else 16.dp)
                    ) {
                        // Action Bar Chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(bottom = if (isSmallHeight) 6.dp else 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val chipColors = AssistChipDefaults.assistChipColors(
                                containerColor = sheetCardBg,
                                labelColor = sheetTextColor,
                                leadingIconContentColor = sheetTextColor
                            )
                            val chipBorder = AssistChipDefaults.assistChipBorder(
                                enabled = true,
                                borderColor = sheetBorderColor
                            )

                            // Paste Chip
                            AssistChip(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val clip = cm?.primaryClip?.getItemAt(0)?.text?.toString()
                                    if (!clip.isNullOrBlank()) {
                                        textContent = clip
                                        parseTextToSyncLines(clip)
                                    }
                                },
                                label = { Text(stringResource(R.string.paste_clipboard)) },
                                leadingIcon = {
                                    Icon(SolarIcons.Paste, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                colors = chipColors,
                                border = chipBorder,
                                shape = RoundedCornerShape(12.dp)
                            )

                            // Clear Chip
                            AssistChip(
                                onClick = {
                                    textContent = ""
                                    syncLines.clear()
                                },
                                label = { Text(stringResource(R.string.clear_lyrics)) },
                                leadingIcon = {
                                    Icon(SolarIcons.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                colors = chipColors,
                                border = chipBorder,
                                shape = RoundedCornerShape(12.dp)
                            )

                            // Strip Timestamps Chip
                            AssistChip(
                                onClick = {
                                    val stripped = LyricsStorageManager.stripTimestamps(textContent)
                                    textContent = stripped
                                    parseTextToSyncLines(stripped)
                                },
                                label = { Text(stringResource(R.string.strip_timestamps)) },
                                colors = chipColors,
                                border = chipBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                        }

                        // Text Field
                        OutlinedTextField(
                            value = textContent,
                            onValueChange = {
                                textContent = it
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            placeholder = {
                                Text(
                                    "Paste lyrics or write lines here...\n\nExample:\n[00:12.30]First line of song\n[00:16.45]Second line of song\n\nOr plain text without timestamps to sync in the Live Sync tab!",
                                    color = sheetTextSecondaryColor.copy(alpha = 0.6f)
                                )
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = sheetTextColor,
                                unfocusedTextColor = sheetTextColor,
                                focusedContainerColor = if (hasBlurBackground) (if (isDarkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.04f)) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.2f),
                                unfocusedContainerColor = if (hasBlurBackground) (if (isDarkTheme) Color.White.copy(alpha = 0.05f) else Color.Black.copy(alpha = 0.03f)) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.1f),
                                focusedBorderColor = if (hasBlurBackground) sheetTextColor else MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = sheetBorderColor,
                                cursorColor = sheetTextColor
                            )
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Bottom Actions: Import & Export .lrc
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    importLrcLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*"))
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, sheetBorderColor),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = sheetTextColor
                                )
                            ) {
                                Icon(SolarIcons.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.import_lrc_file))
                            }

                            OutlinedButton(
                                onClick = {
                                    val safeFileName = LyricsStorageManager.getInstance(context).sanitizeForFileName("${targetSong.title}.lrc")
                                    exportLrcLauncher.launch(safeFileName)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                border = androidx.compose.foundation.BorderStroke(1.dp, sheetBorderColor),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = sheetTextColor
                                )
                            ) {
                                Icon(SolarIcons.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(stringResource(R.string.export_lrc_file))
                            }
                        }
                    }
                }

                // Content for Tab 1: Live Tap-to-Sync Mode
                if (selectedTab == 1) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        // Instruction banner
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            color = if (hasBlurBackground) {
                                if (isDarkTheme) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
                            } else MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                            shape = RoundedCornerShape(12.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, sheetBorderColor)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        SolarIcons.Info,
                                        contentDescription = null,
                                        tint = sheetTextColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = if (isAutoSyncing) stringResource(autoSyncStageRes) else stringResource(R.string.sync_instruction),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = sheetTextColor,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Surface(
                                        onClick = { triggerAutoSync() },
                                        enabled = !isAutoSyncing,
                                        shape = RoundedCornerShape(10.dp),
                                        color = sheetCardActiveBg,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, sheetBorderColor),
                                        modifier = Modifier.bounceClick(0.95f)
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            if (isAutoSyncing) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(13.dp),
                                                    strokeWidth = 2.dp,
                                                    color = tabIndicatorColor
                                                )
                                            } else {
                                                Icon(
                                                    SolarIcons.Sparkles,
                                                    contentDescription = null,
                                                    tint = tabIndicatorColor,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            Text(
                                                text = stringResource(R.string.auto_sync_lyrics),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold,
                                                color = sheetTextColor
                                            )
                                        }
                                    }
                                }
                                AnimatedVisibility(visible = isAutoSyncing) {
                                    LinearProgressIndicator(
                                        progress = { autoSyncProgress.coerceIn(0f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp)
                                            .height(4.dp)
                                            .clip(CircleShape),
                                        color = tabIndicatorColor,
                                        trackColor = sheetBorderColor
                                    )
                                }
                            }
                        }

                        // Verses list
                        if (syncLines.isEmpty()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "No lines to sync. Switch to the Text/LRC tab and paste lyrics first!",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = sheetTextSecondaryColor,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(24.dp)
                                )
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(syncLines) { index, line ->
                                    val isCurrent = index == activeSyncIndex
                                    val isStamped = line.timeMs != null

                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                activeSyncIndex = index
                                                vibrator?.triggerLightVibration()
                                            },
                                        shape = RoundedCornerShape(12.dp),
                                        color = if (isCurrent) {
                                            sheetCardActiveBg
                                        } else if (isStamped) {
                                            sheetCardBg
                                        } else {
                                            if (hasBlurBackground) Color.Transparent else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.15f)
                                        },
                                        border = if (isCurrent) {
                                            androidx.compose.foundation.BorderStroke(
                                                1.5.dp,
                                                if (hasBlurBackground) sheetTextColor else MaterialTheme.colorScheme.primary
                                            )
                                        } else if (hasBlurBackground) {
                                            androidx.compose.foundation.BorderStroke(1.dp, sheetBorderColor.copy(alpha = if (isStamped) 0.5f else 0.25f))
                                        } else null
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            // Timestamp badge
                                            if (line.timeMs != null) {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (hasBlurBackground) {
                                                        if (isDarkTheme) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.1f)
                                                    } else MaterialTheme.colorScheme.primary.copy(alpha = 0.15f),
                                                    modifier = Modifier.clickable {
                                                        val targetMs = line.timeMs ?: 0L
                                                        if (isTargetSongActive) {
                                                            playbackManager.seekToTimeMs(targetMs)
                                                        } else {
                                                            playbackManager.play(targetSong, fromQueue = true)
                                                            scope.launch {
                                                                delay(220)
                                                                if (playbackManager.currentSong?.id == targetSong.id) {
                                                                    playbackManager.seekToTimeMs(targetMs)
                                                                }
                                                            }
                                                        }
                                                    }
                                                ) {
                                                    Text(
                                                        text = LyricsStorageManager.formatLrcTimestamp(line.timeMs ?: 0L),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = sheetTextColor,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            } else {
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = if (hasBlurBackground) {
                                                        if (isDarkTheme) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)
                                                    } else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f)
                                                ) {
                                                    Text(
                                                        text = "--:--.--",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = sheetTextSecondaryColor.copy(alpha = 0.5f),
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }

                                            Spacer(modifier = Modifier.width(10.dp))

                                            // Text
                                            Text(
                                                text = if (line.text.isBlank()) "(Instrumental)" else line.text,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                                color = if (isCurrent) sheetTextColor else sheetTextSecondaryColor,
                                                modifier = Modifier.weight(1f)
                                            )

                                            // Fine tuning (+/- 100ms) & remove time
                                            if (line.timeMs != null) {
                                                IconButton(
                                                    onClick = {
                                                        line.timeMs = ((line.timeMs ?: 0L) - 100L).coerceAtLeast(0L)
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Text("-0.1", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = sheetTextColor)
                                                }
                                                IconButton(
                                                    onClick = {
                                                        line.timeMs = (line.timeMs ?: 0L) + 100L
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Text("+0.1", fontSize = 10.sp, fontWeight = FontWeight.Bold, color = sheetTextColor)
                                                }
                                                IconButton(
                                                    onClick = {
                                                        line.timeMs = null
                                                    },
                                                    modifier = Modifier.size(28.dp)
                                                ) {
                                                    Icon(SolarIcons.Close, contentDescription = "Clear", tint = sheetTextSecondaryColor, modifier = Modifier.size(16.dp))
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Bottom Control Panel: Playback Controls & Big Stamp Button
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            color = if (hasBlurBackground) {
                                if (isDarkTheme) Color.Black.copy(alpha = 0.65f) else Color.White.copy(alpha = 0.75f)
                            } else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            border = androidx.compose.foundation.BorderStroke(1.dp, sheetBorderColor),
                            tonalElevation = 6.dp
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                AnimatedVisibility(visible = !isTargetSongActive) {
                                    Surface(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp),
                                        shape = RoundedCornerShape(10.dp),
                                        color = sheetCardActiveBg,
                                        border = androidx.compose.foundation.BorderStroke(1.dp, sheetBorderColor)
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Text(
                                                text = stringResource(R.string.lyrics_editor_track_changed_notice, targetSong.title),
                                                style = MaterialTheme.typography.labelMedium,
                                                color = sheetTextColor,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Surface(
                                                onClick = {
                                                    playbackManager.play(targetSong, fromQueue = true)
                                                    vibrator?.triggerLightVibration()
                                                },
                                                shape = RoundedCornerShape(8.dp),
                                                color = if (hasBlurBackground) {
                                                    if (isDarkTheme) Color.White else Color(0xFF1C1C1E)
                                                } else MaterialTheme.colorScheme.primary
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.lyrics_editor_return_to_track),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (hasBlurBackground) {
                                                        if (isDarkTheme) Color.Black else Color.White
                                                    } else MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                // Progress & time row
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val totalSec = (totalDurationMs / 1000L).coerceAtLeast(0L)
                                    val totalFormatted = String.format(java.util.Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = LyricsStorageManager.formatLrcTimestamp(currentPositionMs),
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = sheetTextColor
                                        )
                                        Text(
                                            text = " / $totalFormatted",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = sheetTextSecondaryColor
                                        )
                                    }

                                    TextButton(
                                        onClick = {
                                            syncLines.forEach { it.timeMs = null }
                                            activeSyncIndex = 0
                                        }
                                    ) {
                                        Text(
                                            stringResource(R.string.sync_reset),
                                            fontSize = 12.sp,
                                            color = sheetTextSecondaryColor
                                        )
                                    }
                                }

                                val seekbarAccent = if (hasBlurBackground) {
                                    if (isDarkTheme) Color.White else Color(0xFF1C1C1E)
                                } else {
                                    MaterialTheme.colorScheme.primary
                                }
                                Slider(
                                    value = currentPositionMs.toFloat(),
                                    onValueChange = { newVal ->
                                        isScrubbing = true
                                        scrubPositionMs = newVal.toLong().coerceIn(0L, totalDurationMs)
                                    },
                                    onValueChangeFinished = {
                                        val target = scrubPositionMs.coerceIn(0L, totalDurationMs)
                                        currentProgress = target.toFloat() / totalDurationMs.toFloat()
                                        if (isTargetSongActive) {
                                            playbackManager.seekToTimeMs(target)
                                        } else {
                                            playbackManager.play(targetSong, fromQueue = true)
                                            scope.launch {
                                                delay(220)
                                                if (playbackManager.currentSong?.id == targetSong.id) {
                                                    playbackManager.seekToTimeMs(target)
                                                }
                                            }
                                        }
                                        isScrubbing = false
                                    },
                                    valueRange = 0f..totalDurationMs.toFloat(),
                                    colors = SliderDefaults.colors(
                                        thumbColor = seekbarAccent,
                                        activeTrackColor = seekbarAccent,
                                        inactiveTrackColor = if (hasBlurBackground) {
                                            if (isDarkTheme) Color.White.copy(alpha = 0.24f) else Color.Black.copy(alpha = 0.16f)
                                        } else {
                                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                                        }
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(28.dp)
                                )

                                Spacer(modifier = Modifier.height(6.dp))

                                // Controls: Rewind 3s, Big Stamp Button, Play/Pause
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Rewind 3s
                                    IconButton(
                                        onClick = {
                                            val target = (currentPositionMs - 3000L).coerceAtLeast(0L)
                                            currentProgress = target.toFloat() / totalDurationMs.toFloat()
                                            if (isTargetSongActive) {
                                                playbackManager.seekToTimeMs(target)
                                            } else {
                                                playbackManager.play(targetSong, fromQueue = true)
                                                scope.launch {
                                                    delay(220)
                                                    if (playbackManager.currentSong?.id == targetSong.id) {
                                                        playbackManager.seekToTimeMs(target)
                                                    }
                                                }
                                            }
                                            vibrator?.triggerLightVibration()
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            SolarIcons.Restart,
                                            contentDescription = "-3s",
                                            tint = sheetTextColor,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }

                                    // BIG STAMP BUTTON
                                    Button(
                                        onClick = {
                                            if (syncLines.isNotEmpty() && activeSyncIndex in syncLines.indices) {
                                                syncLines[activeSyncIndex].timeMs = currentPositionMs
                                                vibrator?.triggerLightVibration()
                                                if (activeSyncIndex < syncLines.size - 1) {
                                                    activeSyncIndex++
                                                    scope.launch {
                                                        listState.animateScrollToItem((activeSyncIndex - 2).coerceAtLeast(0))
                                                    }
                                                }
                                            }
                                        },
                                        modifier = Modifier
                                            .height(56.dp)
                                            .weight(1f)
                                            .padding(horizontal = 12.dp)
                                            .bounceClick(),
                                        shape = RoundedCornerShape(16.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (hasBlurBackground) {
                                                if (isDarkTheme) Color.White else Color(0xFF1C1C1E)
                                            } else MaterialTheme.colorScheme.primary,
                                            contentColor = if (hasBlurBackground) {
                                                if (isDarkTheme) Color.Black else Color.White
                                            } else MaterialTheme.colorScheme.onPrimary
                                        )
                                    ) {
                                        Icon(SolarIcons.TouchApp, contentDescription = null, modifier = Modifier.size(24.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            stringResource(R.string.sync_tap_button),
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    // Play / Pause
                                    IconButton(
                                        onClick = {
                                            if (!isTargetSongActive) {
                                                playbackManager.play(targetSong, fromQueue = true)
                                            } else if (isPlaying) {
                                                playbackManager.pause()
                                            } else {
                                                playbackManager.resume()
                                            }
                                            vibrator?.triggerLightVibration()
                                        },
                                        modifier = Modifier.size(48.dp)
                                    ) {
                                        Icon(
                                            if (isPlaying) SolarIcons.PauseBold else SolarIcons.PlayBold,
                                            contentDescription = "Play/Pause",
                                            tint = sheetTextColor,
                                            modifier = Modifier.size(32.dp)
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

package com.demonlab.lune.ui.activities
import com.demonlab.lune.ui.icons.SolarIcons

import android.os.Bundle
import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.BorderStroke
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ViewAgenda
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.filled.AllInclusive
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.demonlab.lune.tools.normalizeForSearch
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.compose.material3.*
import com.demonlab.lune.ui.components.BouncySwitch
import androidx.compose.runtime.*
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.app.Activity
import android.widget.Toast
import kotlinx.coroutines.launch
import com.demonlab.lune.tools.MurglarBridge
import com.demonlab.lune.tools.PlaylistBackupManager
import com.demonlab.lune.tools.MusicProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.demonlab.lune.R
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.tools.AppIconManager
import com.demonlab.lune.BuildConfig
import com.demonlab.lune.tools.PlaybackManager
import androidx.compose.ui.graphics.vector.ImageVector
import com.demonlab.lune.ui.theme.LuneTheme
import com.demonlab.lune.ui.utils.bounceClick

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settingsManager = SettingsManager.getInstance(this)
        enableEdgeToEdge()
        setContent {
            var themeMode by remember { mutableIntStateOf(settingsManager.themeMode) }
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
                        themeMode = settingsManager.themeMode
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
                SettingsScreen(
                    onBack = { finish() },
                    onThemeModeChanged = { themeMode = it },
                    onCustomColorsChanged = { useCustomColors = it },
                    onPaletteChanged = { customColorPalette = it },
                    onAmoledChanged = { useAmoledPitchBlack = it }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onThemeModeChanged: ((Int) -> Unit)? = null,
    onCustomColorsChanged: ((Boolean) -> Unit)? = null,
    onPaletteChanged: ((Int) -> Unit)? = null,
    onAmoledChanged: ((Boolean) -> Unit)? = null
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val playbackManager = remember { PlaybackManager.getInstance(context) }
    val currentSong = playbackManager.currentSong

    // ─── Section 1: Tema y Apariencia ───
    var themeMode by remember { mutableIntStateOf(settingsManager.themeMode) }
    var useAmoledPitchBlack by remember { mutableStateOf(settingsManager.useAmoledPitchBlack) }
    var useCustomColors by remember { mutableStateOf(settingsManager.useCustomColors) }
    var customColorPalette by remember { mutableIntStateOf(settingsManager.customColorPalette) }
    var appIconKey by remember { mutableStateOf(AppIconManager.getCurrentIcon(context)) }
    var showAppIconDialog by remember { mutableStateOf(false) }

    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemDark
    }
    val hasBlurBackground = settingsManager.isBlurEnabled && ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))
    val isBlurActive = hasBlurBackground && currentSong != null

    // ─── Section 2: Reproductor (Now Playing) ───
    var isCinematicPlayerEnabled by remember { mutableStateOf(settingsManager.isCinematicPlayerEnabled) }
    var coverShape by remember { mutableIntStateOf(settingsManager.coverShape) }
    var progressBarStyle by remember { mutableIntStateOf(settingsManager.progressBarStyle) }
    var isPlayerGradientBackgroundEnabled by remember { mutableStateOf(settingsManager.isPlayerGradientBackgroundEnabled) }
    var coverSpin by remember { mutableStateOf(settingsManager.coverSpin) }
    var coverVinylEffect by remember { mutableStateOf(settingsManager.coverVinylEffect) }
    var useQuickPlayer by remember { mutableStateOf(settingsManager.useQuickPlayer) }
    var showCoverShapeDialog by remember { mutableStateOf(false) }

    // ─── Section 3: Audio y Reproducción ───
    var enableHiFi by remember { mutableStateOf(settingsManager.enableHiFi) }
    var is32BitFloatEnabled by remember { mutableStateOf(settingsManager.is32BitFloatEnabled) }
    var isExclusiveModeEnabled by remember { mutableStateOf(settingsManager.isExclusiveModeEnabled) }
    var isCrossfade by remember { mutableStateOf(settingsManager.isCrossfade) }
    var crossfadeDurationSeconds by remember { mutableIntStateOf(settingsManager.crossfadeDurationSeconds) }
    var seamlessLooping by remember { mutableStateOf(settingsManager.seamlessLooping) }
    var keepScreenOn by remember { mutableStateOf(settingsManager.keepScreenOn) }
    var stopOnTaskRemoved by remember { mutableStateOf(settingsManager.stopOnTaskRemoved) }
    var showCrossfadeDialog by remember { mutableStateOf(false) }

    // ─── Section 4: Biblioteca y Organización ───
    var isScanningLibrary by remember { mutableStateOf(false) }
    var defaultAlbumSort by remember { mutableStateOf(settingsManager.defaultAlbumSortOption) }
    var defaultArtistSort by remember { mutableStateOf(settingsManager.defaultArtistSortOption) }
    var defaultPlaylistSort by remember { mutableStateOf(settingsManager.defaultPlaylistSortOption) }
    var isSectionCustomizationEnabled by remember { mutableStateOf(settingsManager.isSectionCustomizationEnabled) }
    var hiddenSectionTabs by remember { mutableStateOf(settingsManager.hiddenSectionTabs) }
    var showAlbumSortDialog by remember { mutableStateOf(false) }
    var showArtistSortDialog by remember { mutableStateOf(false) }
    var showPlaylistSortDialog by remember { mutableStateOf(false) }
    var showSectionCustomizationDialog by remember { mutableStateOf(false) }
    var musicFolderUri by remember { mutableStateOf(settingsManager.musicFolderUri) }
    var murglarTreeUris by remember { mutableStateOf(settingsManager.murglarTreeUris) }
    var murglarDownloadFolderUri by remember { mutableStateOf(settingsManager.murglarDownloadFolderUri) }
    var isMurglarInstalled by remember { mutableStateOf(MurglarBridge.isMurglarInstalled(context)) }
    var isMurglarA11yEnabled by remember { mutableStateOf(com.demonlab.lune.tools.MurglarAutoSearchCoordinator.isServiceEnabled(context)) }

    // ─── Section 5: Copia de Seguridad y Datos ───
    val backupManager = remember { PlaylistBackupManager(context) }
    val musicProvider = remember { MusicProvider(context) }
    var autoSyncBackupUri by remember { mutableStateOf(settingsManager.autoSyncBackupUri) }
    var isAutoSyncEnabled by remember { mutableStateOf(settingsManager.isAutoSyncBackupEnabled) }
    var showBackupWarning by remember { mutableStateOf(settingsManager.showBackupWarning) }

    // ─── Section 6: Privacidad e Inteligencia Artificial ───
    var showAiSection by remember { mutableStateOf(settingsManager.showAiSection) }
    var showResetAiDialog by remember { mutableStateOf(false) }

    // ─── Section 7: Sistema y Acerca de ───
    var isHapticVibrationEnabled by remember { mutableStateOf(settingsManager.isHapticVibrationEnabled) }
    var isScrollToTopEnabled by remember { mutableStateOf(settingsManager.isScrollToTopEnabled) }
    var showLanguageDialog by remember { mutableStateOf(false) }
    val currentLanguage = settingsManager.language

    val scope = rememberCoroutineScope()

    // Sincronización continua de estados al volver de otras pantallas
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                themeMode = settingsManager.themeMode
                useAmoledPitchBlack = settingsManager.useAmoledPitchBlack
                useCustomColors = settingsManager.useCustomColors
                customColorPalette = settingsManager.customColorPalette
                appIconKey = AppIconManager.getCurrentIcon(context)
                isCinematicPlayerEnabled = settingsManager.isCinematicPlayerEnabled
                coverShape = settingsManager.coverShape
                progressBarStyle = settingsManager.progressBarStyle
                isPlayerGradientBackgroundEnabled = settingsManager.isPlayerGradientBackgroundEnabled
                coverSpin = settingsManager.coverSpin
                coverVinylEffect = settingsManager.coverVinylEffect
                useQuickPlayer = settingsManager.useQuickPlayer
                enableHiFi = settingsManager.enableHiFi
                is32BitFloatEnabled = settingsManager.is32BitFloatEnabled
                isExclusiveModeEnabled = settingsManager.isExclusiveModeEnabled
                isCrossfade = settingsManager.isCrossfade
                crossfadeDurationSeconds = settingsManager.crossfadeDurationSeconds
                seamlessLooping = settingsManager.seamlessLooping
                keepScreenOn = settingsManager.keepScreenOn
                stopOnTaskRemoved = settingsManager.stopOnTaskRemoved
                defaultAlbumSort = settingsManager.defaultAlbumSortOption
                defaultArtistSort = settingsManager.defaultArtistSortOption
                defaultPlaylistSort = settingsManager.defaultPlaylistSortOption
                isSectionCustomizationEnabled = settingsManager.isSectionCustomizationEnabled
                hiddenSectionTabs = settingsManager.hiddenSectionTabs
                musicFolderUri = settingsManager.musicFolderUri
                murglarTreeUris = settingsManager.murglarTreeUris
                murglarDownloadFolderUri = settingsManager.murglarDownloadFolderUri
                isMurglarInstalled = MurglarBridge.isMurglarInstalled(context)
                isMurglarA11yEnabled = com.demonlab.lune.tools.MurglarAutoSearchCoordinator.isServiceEnabled(context)
                autoSyncBackupUri = settingsManager.autoSyncBackupUri
                isAutoSyncEnabled = settingsManager.isAutoSyncBackupEnabled
                showAiSection = settingsManager.showAiSection
                isHapticVibrationEnabled = settingsManager.isHapticVibrationEnabled
                isScrollToTopEnabled = settingsManager.isScrollToTopEnabled
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Buscador
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val searchFocusRequester = remember { FocusRequester() }
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(isSearchActive) {
        if (isSearchActive) {
            searchFocusRequester.requestFocus()
        }
    }

    BackHandler(enabled = isSearchActive) {
        isSearchActive = false
        searchQuery = ""
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(searchQuery) {
        scrollState.scrollTo(0)
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val albumSortOptions = remember {
        listOf(
            "TRACK_NUMBER" to R.string.sort_track_number,
            "ALPHABETICAL" to R.string.sort_alphabetical,
            "DATE_ADDED" to R.string.sort_date_added,
            "DURATION" to R.string.sort_duration
        )
    }
    val artistSortOptions = remember {
        listOf(
            "ALPHABETICAL" to R.string.sort_alphabetical,
            "ALBUM" to R.string.sort_album,
            "DATE_ADDED" to R.string.sort_date_added,
            "DURATION" to R.string.sort_duration
        )
    }
    val playlistSortOptions = remember {
        listOf(
            "CUSTOM" to R.string.sort_custom,
            "ALPHABETICAL" to R.string.sort_alphabetical,
            "DATE_ADDED" to R.string.sort_date_added,
            "TRACK_NUMBER" to R.string.sort_track_number,
            "DURATION" to R.string.sort_duration
        )
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        uri?.let {
            try {
                context.contentResolver.takePersistableUriPermission(
                    it,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {}
            settingsManager.autoSyncBackupUri = it.toString()
            autoSyncBackupUri = it.toString()
            scope.launch {
                context.contentResolver.openOutputStream(it)?.use { outputStream ->
                    val success = backupManager.exportPlaylists(outputStream)
                    Toast.makeText(
                        context,
                        if (success) context.getString(R.string.export_success) else context.getString(R.string.export_error),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            scope.launch {
                context.contentResolver.openInputStream(it)?.use { inputStream ->
                    val success = backupManager.importPlaylists(inputStream)
                    Toast.makeText(
                        context,
                        if (success) context.getString(R.string.import_success) else context.getString(R.string.import_error),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    val murglarTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val treeUri = result.data?.data ?: return@rememberLauncherForActivityResult
            if (MurglarBridge.addMurglarTree(context, treeUri)) {
                murglarTreeUris = settingsManager.murglarTreeUris
                Toast.makeText(
                    context,
                    context.getString(R.string.murglar_connected_success),
                    Toast.LENGTH_SHORT
                ).show()
                scope.launch {
                    isScanningLibrary = true
                    val songs = musicProvider.refreshLibrary()
                    isScanningLibrary = false
                    Toast.makeText(
                        context,
                        context.getString(R.string.rescan_library_success, songs.size),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            } else {
                Toast.makeText(
                    context,
                    context.getString(R.string.murglar_wrong_provider_hint),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val murglarDownloadFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val treeUri = result.data?.data ?: return@rememberLauncherForActivityResult
            MurglarBridge.setDownloadFolder(context, treeUri)
            murglarDownloadFolderUri = settingsManager.murglarDownloadFolderUri
            val label = MurglarBridge.formatDownloadFolderLabel(context, murglarDownloadFolderUri)
            Toast.makeText(
                context,
                context.getString(R.string.murglar_download_folder_set, label),
                Toast.LENGTH_SHORT
            ).show()
            scope.launch {
                musicProvider.refreshLibrary()
            }
        }
    }

    // ─── Diálogos Modales ───

    if (showAppIconDialog) {
        AppIconDialog(
            currentIcon = appIconKey,
            currentSong = currentSong,
            onDismiss = { showAppIconDialog = false },
            onSelectIcon = { newIcon ->
                appIconKey = newIcon
                showAppIconDialog = false
                AppIconManager.applyAppIcon(context, newIcon)
                Toast.makeText(context, context.getString(R.string.app_icon_applied), Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showCoverShapeDialog) {
        AlertDialog(
            onDismissRequest = { showCoverShapeDialog = false },
            confirmButton = {},
            containerColor = if (hasBlurBackground) (if (isDarkTheme) Color(0xFF1E1E1E).copy(alpha = 0.95f) else Color(0xFFF5F5F5).copy(alpha = 0.95f)) else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    stringResource(R.string.cover_shape_title),
                    color = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    val shapes = listOf(
                        0 to stringResource(R.string.shape_default),
                        1 to stringResource(R.string.shape_square),
                        2 to stringResource(R.string.shape_circular)
                    )
                    shapes.forEach { (index, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    settingsManager.coverShape = index
                                    coverShape = index
                                    showCoverShapeDialog = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = coverShape == index,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.primary,
                                    unselectedColor = if (hasBlurBackground) Color.White.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                label,
                                color = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            shape = RoundedCornerShape(28.dp)
        )
    }

    if (showCrossfadeDialog) {
        val pm = remember { PlaybackManager.getInstance(context) }
        com.demonlab.lune.ui.player.CrossfadeBottomSheet(
            playbackManager = pm,
            onDismiss = {
                crossfadeDurationSeconds = pm.crossfadeDurationSeconds
                isCrossfade = pm.isCrossfade
                showCrossfadeDialog = false
            }
        )
    }

    if (showSectionCustomizationDialog) {
        var tempHiddenTabs by remember { mutableStateOf(hiddenSectionTabs) }
        val sectionItems = listOf(
            "ALL" to (stringResource(R.string.tab_all) to SolarIcons.MusicNote),
            "FAVORITES" to (stringResource(R.string.tab_favorites) to SolarIcons.Heart),
            "PLAYLISTS" to (stringResource(R.string.playlists) to SolarIcons.QueueMusic),
            "ALBUMS" to (stringResource(R.string.tab_albums_real) to SolarIcons.Album),
            "ARTISTS" to (stringResource(R.string.tab_artists) to SolarIcons.Person),
            "GENRES" to (stringResource(R.string.tab_genres) to SolarIcons.Category),
            "FOLDERS" to (stringResource(R.string.tab_folders) to SolarIcons.Folder)
        )

        AlertDialog(
            onDismissRequest = { showSectionCustomizationDialog = false },
            containerColor = if (hasBlurBackground) (if (isDarkTheme) Color(0xFF1E1E1E).copy(alpha = 0.95f) else Color(0xFFF5F5F5).copy(alpha = 0.95f)) else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    stringResource(R.string.section_customization),
                    fontWeight = FontWeight.Bold,
                    color = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    sectionItems.forEach { (key, data) ->
                        val (label, icon) = data
                        val isVisible = key !in tempHiddenTabs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val newSet = tempHiddenTabs.toMutableSet()
                                    if (isVisible) newSet.add(key) else newSet.remove(key)
                                    tempHiddenTabs = newSet
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = isVisible,
                                onCheckedChange = { checked ->
                                    val newSet = tempHiddenTabs.toMutableSet()
                                    if (!checked) newSet.add(key) else newSet.remove(key)
                                    tempHiddenTabs = newSet
                                },
                                colors = CheckboxDefaults.colors(
                                    checkedColor = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.primary,
                                    checkmarkColor = if (hasBlurBackground) Color.Black else MaterialTheme.colorScheme.onPrimary,
                                    uncheckedColor = if (hasBlurBackground) Color.White.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Icon(
                                icon,
                                contentDescription = null,
                                tint = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                label,
                                color = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        hiddenSectionTabs = tempHiddenTabs
                        settingsManager.hiddenSectionTabs = tempHiddenTabs
                        settingsManager.isSectionCustomizationEnabled = true
                        showSectionCustomizationDialog = false
                    },
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.primary,
                        contentColor = if (hasBlurBackground) Color.Black else MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(stringResource(R.string.save), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Button(
                    onClick = { showSectionCustomizationDialog = false },
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasBlurBackground) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            shape = RoundedCornerShape(28.dp)
        )
    }

    if (showResetAiDialog) {
        AlertDialog(
            onDismissRequest = { showResetAiDialog = false },
            containerColor = if (hasBlurBackground) (if (isDarkTheme) Color(0xFF1E1E1E).copy(alpha = 0.95f) else Color(0xFFF5F5F5).copy(alpha = 0.95f)) else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    stringResource(R.string.reset_ai_habits),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error
                )
            },
            text = {
                Text(
                    stringResource(R.string.reset_ai_habits_confirm),
                    color = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        com.demonlab.lune.ai.LuneAiEngine.getInstance(context).resetLearning()
                        showResetAiDialog = false
                        Toast.makeText(context, context.getString(R.string.reset_ai_habits_success), Toast.LENGTH_SHORT).show()
                    },
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text(stringResource(R.string.delete_song).substringBefore(" "), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Button(
                    onClick = { showResetAiDialog = false },
                    shape = RoundedCornerShape(percent = 50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (hasBlurBackground) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Text(stringResource(R.string.cancel))
                }
            },
            shape = RoundedCornerShape(28.dp)
        )
    }

    if (showLanguageDialog) {
        AlertDialog(
            onDismissRequest = { showLanguageDialog = false },
            confirmButton = {},
            containerColor = if (hasBlurBackground) (if (isDarkTheme) Color(0xFF1E1E1E).copy(alpha = 0.95f) else Color(0xFFF5F5F5).copy(alpha = 0.95f)) else MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    stringResource(R.string.select_language),
                    color = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column {
                    val languages = listOf(
                        "system" to stringResource(R.string.lang_system),
                        "en" to stringResource(R.string.lang_english),
                        "es" to stringResource(R.string.lang_spanish),
                        "pt-BR" to stringResource(R.string.lang_portuguese),
                        "fr" to stringResource(R.string.lang_french),
                        "zh" to stringResource(R.string.lang_chinese),
                        "de" to stringResource(R.string.lang_german),
                        "ru" to stringResource(R.string.lang_russian),
                        "fa" to stringResource(R.string.lang_persian),
                        "ar" to stringResource(R.string.lang_arabic),
                        "pl" to stringResource(R.string.lang_polish)
                    )
                    languages.forEach { (code, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    settingsManager.language = code
                                    val appLocales: LocaleListCompat = if (code == "system") {
                                        LocaleListCompat.getEmptyLocaleList()
                                    } else {
                                        LocaleListCompat.forLanguageTags(code)
                                    }
                                    AppCompatDelegate.setApplicationLocales(appLocales)
                                    showLanguageDialog = false
                                }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = currentLanguage == code,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.primary,
                                    unselectedColor = if (hasBlurBackground) Color.White.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                label,
                                color = if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            shape = RoundedCornerShape(28.dp)
        )
    }

    if (showAlbumSortDialog) {
        SortOptionDialog(
            title = stringResource(R.string.default_album_sorting),
            currentOption = defaultAlbumSort,
            options = albumSortOptions,
            hasBlurBackground = hasBlurBackground,
            isDarkTheme = isDarkTheme,
            onOptionSelected = {
                defaultAlbumSort = it
                settingsManager.defaultAlbumSortOption = it
            },
            onDismiss = { showAlbumSortDialog = false }
        )
    }

    if (showArtistSortDialog) {
        SortOptionDialog(
            title = stringResource(R.string.default_artist_sorting),
            currentOption = defaultArtistSort,
            options = artistSortOptions,
            hasBlurBackground = hasBlurBackground,
            isDarkTheme = isDarkTheme,
            onOptionSelected = {
                defaultArtistSort = it
                settingsManager.defaultArtistSortOption = it
            },
            onDismiss = { showArtistSortDialog = false }
        )
    }

    if (showPlaylistSortDialog) {
        SortOptionDialog(
            title = stringResource(R.string.default_playlist_sorting),
            currentOption = defaultPlaylistSort,
            options = playlistSortOptions,
            hasBlurBackground = hasBlurBackground,
            isDarkTheme = isDarkTheme,
            onOptionSelected = {
                defaultPlaylistSort = it
                settingsManager.defaultPlaylistSortOption = it
            },
            onDismiss = { showPlaylistSortDialog = false }
        )
    }

    // ─── Títulos de Secciones Unificadas ───
    val themeSectionTitle = stringResource(R.string.theme)
    val playerSectionTitle = stringResource(R.string.media_player)
    val audioSettingsSectionTitle = stringResource(R.string.audio_settings)
    val murglarSectionTitle = stringResource(R.string.murglar_section_title)
    val librarySectionTitle = stringResource(R.string.library_organization)
    val backupSectionTitle = stringResource(R.string.backup)
    val privacyAiSectionTitle = stringResource(R.string.privacy_ai_title)
    val systemSectionTitle = stringResource(R.string.system)
    val aboutSectionTitle = stringResource(R.string.about)

    // ─── Índice Completo de Búsqueda ───
    val allSearchableSettings = remember(
        themeMode,
        useAmoledPitchBlack,
        useCustomColors,
        customColorPalette,
        appIconKey,
        isCinematicPlayerEnabled,
        coverShape,
        progressBarStyle,
        isPlayerGradientBackgroundEnabled,
        coverSpin,
        coverVinylEffect,
        useQuickPlayer,
        enableHiFi,
        is32BitFloatEnabled,
        isExclusiveModeEnabled,
        isCrossfade,
        crossfadeDurationSeconds,
        seamlessLooping,
        keepScreenOn,
        stopOnTaskRemoved,
        isScanningLibrary,
        defaultAlbumSort,
        defaultArtistSort,
        defaultPlaylistSort,
        isSectionCustomizationEnabled,
        hiddenSectionTabs,
        murglarTreeUris,
        murglarDownloadFolderUri,
        isMurglarInstalled,
        autoSyncBackupUri,
        isAutoSyncEnabled,
        showAiSection,
        isHapticVibrationEnabled,
        isScrollToTopEnabled,
        currentLanguage,
        themeSectionTitle,
        playerSectionTitle,
        audioSettingsSectionTitle,
        murglarSectionTitle,
        librarySectionTitle,
        backupSectionTitle,
        privacyAiSectionTitle,
        systemSectionTitle,
        aboutSectionTitle
    ) {
        val hasExportDestination = !autoSyncBackupUri.isNullOrBlank()
        val hiddenCount = settingsManager.hiddenSongIds.size

        listOf(
            // ── 1. TEMA Y APARIENCIA ──
            SearchableSetting(
                id = "theme_mode",
                title = context.getString(R.string.theme_mode_title),
                description = when (themeMode) {
                    1 -> context.getString(R.string.theme_light)
                    2 -> context.getString(R.string.theme_dark)
                    else -> context.getString(R.string.theme_auto)
                },
                section = themeSectionTitle,
                icon = if (isDarkTheme) SolarIcons.DarkMode else SolarIcons.LightMode,
                keywords = listOf("tema", "theme", "modo oscuro", "modo claro", "dark", "light", "sistema"),
                onClick = { context.startActivity(Intent(context, ThemeSettingsActivity::class.java)) }
            ),
            SearchableSetting(
                id = "amoled_pitch_black",
                title = context.getString(R.string.amoled_pitch_black),
                description = context.getString(R.string.amoled_pitch_black_desc),
                section = themeSectionTitle,
                icon = SolarIcons.Smartphone,
                keywords = listOf("amoled", "pitch black", "negro", "puro", "oscuro", "bateria", "oled"),
                onClick = { context.startActivity(Intent(context, ThemeSettingsActivity::class.java)) }
            ),
            SearchableSetting(
                id = "use_custom_colors",
                title = context.getString(R.string.use_custom_colors),
                description = context.getString(R.string.use_custom_colors_desc),
                section = themeSectionTitle,
                icon = SolarIcons.Palette,
                keywords = listOf("colores", "colors", "paleta", "palette", "acento", "accent", "personalizado"),
                onClick = { context.startActivity(Intent(context, ThemeSettingsActivity::class.java)) }
            ),
            SearchableSetting(
                id = "blur",
                title = context.getString(R.string.blur),
                description = context.getString(R.string.blur_desc),
                section = themeSectionTitle,
                icon = SolarIcons.Blur,
                keywords = listOf("blur", "desenfoque", "efecto blur", "vidrio", "glass", "fondo desenfocado"),
                onClick = { context.startActivity(Intent(context, ThemeSettingsActivity::class.java)) }
            ),
            SearchableSetting(
                id = "font_customization",
                title = context.getString(R.string.font_customization),
                description = context.getString(R.string.font_customization_desc),
                section = themeSectionTitle,
                icon = SolarIcons.TextFields,
                keywords = listOf("font", "fuente", "tipografia", "typography", "letras", "tamano"),
                onClick = { context.startActivity(Intent(context, FontCustomizationActivity::class.java)) }
            ),
            SearchableSetting(
                id = "app_icon",
                title = context.getString(R.string.app_icon_title),
                description = when (appIconKey) {
                    AppIconManager.ICON_DYNAMIC -> context.getString(R.string.app_icon_dynamic)
                    AppIconManager.ICON_MONO_WHITE -> context.getString(R.string.app_icon_mono_white)
                    AppIconManager.ICON_MONO_BLACK -> context.getString(R.string.app_icon_mono_black)
                    else -> context.getString(R.string.app_icon_default)
                },
                section = themeSectionTitle,
                icon = SolarIcons.Apps,
                keywords = listOf("icon", "icono", "app icon", "logo", "launcher"),
                onClick = { showAppIconDialog = true }
            ),

            // ── 2. REPRODUCTOR (NOW PLAYING) ──
            SearchableSetting(
                id = "player_customization",
                title = context.getString(R.string.player_customization),
                description = context.getString(R.string.player_customization_desc),
                section = playerSectionTitle,
                icon = SolarIcons.PlayCircle,
                keywords = listOf("player", "reproductor", "caratula", "cover", "onda", "waveform", "controles", "personalizar"),
                onClick = { context.startActivity(Intent(context, PlayerCustomizationActivity::class.java)) }
            ),
            SearchableSetting(
                id = "lyrics_on_cover",
                title = context.getString(R.string.lyrics_on_cover_title),
                description = context.getString(R.string.lyrics_on_cover_desc),
                section = playerSectionTitle,
                icon = SolarIcons.Lyrics,
                keywords = listOf("lyrics", "letras", "cover", "caratula", "portada", "lrc", "sincronizadas"),
                onClick = { context.startActivity(Intent(context, PlayerCustomizationActivity::class.java)) }
            ),
            SearchableSetting(
                id = "cinematic_player",
                title = context.getString(R.string.cinematic_player),
                description = context.getString(R.string.cinematic_player_desc),
                section = playerSectionTitle,
                icon = SolarIcons.Movie,
                keywords = listOf("cinematic", "cinematico", "pantalla completa", "inmersivo", "capa em tela cheia"),
                onClick = {
                    val newVal = !isCinematicPlayerEnabled
                    isCinematicPlayerEnabled = newVal
                    settingsManager.isCinematicPlayerEnabled = newVal
                }
            ),
            SearchableSetting(
                id = "cover_shape",
                title = context.getString(R.string.cover_shape_title),
                description = when (coverShape) {
                    1 -> context.getString(R.string.shape_square)
                    2 -> context.getString(R.string.shape_circular)
                    else -> context.getString(R.string.shape_default)
                },
                section = playerSectionTitle,
                icon = SolarIcons.Album,
                keywords = listOf("cover shape", "forma caratula", "squircle", "cuadrada", "circulo", "redondeada"),
                onClick = { showCoverShapeDialog = true }
            ),
            SearchableSetting(
                id = "progress_bar_style",
                title = context.getString(R.string.progress_bar_style_title),
                description = context.getString(com.demonlab.lune.ui.components.ProgressBarStyle.nameRes(progressBarStyle)),
                section = playerSectionTitle,
                icon = SolarIcons.EqualizerSquare,
                keywords = listOf("progress bar", "barra de progreso", "onda", "wave", "lineal", "capsule", "waveform", "glow", "шкала", "волна", "капсула", "эквалайзер", "неон", "пунктир"),
                onClick = {
                    val newStyle = (progressBarStyle + 1) % com.demonlab.lune.ui.components.ProgressBarStyle.ALL.size
                    progressBarStyle = newStyle
                    settingsManager.progressBarStyle = newStyle
                }
            ),
            SearchableSetting(
                id = "player_gradient_background",
                title = context.getString(R.string.player_gradient_background),
                description = context.getString(R.string.player_gradient_background_desc),
                section = playerSectionTitle,
                icon = SolarIcons.Gradient,
                keywords = listOf("degradado", "gradient", "fondo reproductor", "ambient", "ambiental", "desfoque"),
                onClick = {
                    val newVal = !isPlayerGradientBackgroundEnabled
                    isPlayerGradientBackgroundEnabled = newVal
                    settingsManager.isPlayerGradientBackgroundEnabled = newVal
                }
            ),
            SearchableSetting(
                id = "cover_spin",
                title = context.getString(R.string.cover_spin),
                description = context.getString(R.string.cover_spin_desc),
                section = playerSectionTitle,
                icon = SolarIcons.Refresh,
                keywords = listOf("girar", "rotar", "spin", "animacion caratula", "disco giratorio"),
                onClick = {
                    val newVal = !coverSpin
                    coverSpin = newVal
                    settingsManager.coverSpin = newVal
                }
            ),
            SearchableSetting(
                id = "cover_vinyl",
                title = context.getString(R.string.cover_vinyl),
                description = context.getString(R.string.cover_vinyl_desc),
                section = playerSectionTitle,
                icon = SolarIcons.Album,
                keywords = listOf("vinilo", "vinyl", "disco vinilo", "anillo vinilo"),
                onClick = {
                    val newVal = !coverVinylEffect
                    coverVinylEffect = newVal
                    settingsManager.coverVinylEffect = newVal
                }
            ),
            SearchableSetting(
                id = "quick_player",
                title = context.getString(R.string.quick_player),
                description = context.getString(R.string.use_quick_player_desc),
                section = playerSectionTitle,
                icon = SolarIcons.Stopwatch,
                keywords = listOf("quick player", "reproductor rapido", "mini", "modal", "flotante"),
                onClick = {
                    val newVal = !useQuickPlayer
                    useQuickPlayer = newVal
                    settingsManager.useQuickPlayer = newVal
                }
            ),
            SearchableSetting(
                id = "gesture",
                title = context.getString(R.string.gesture),
                description = context.getString(R.string.enable_gestures_desc),
                section = playerSectionTitle,
                icon = SolarIcons.Gesture,
                keywords = listOf("gestos", "gesture", "swipe", "deslizar", "mini reproductor"),
                onClick = { context.startActivity(Intent(context, PlayerCustomizationActivity::class.java)) }
            ),

            // ── 3. AUDIO Y REPRODUCCIÓN ──
            SearchableSetting(
                id = "equalizer",
                title = context.getString(R.string.eq_title),
                description = context.getString(R.string.audio_settings_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.EqualizerSquare,
                keywords = listOf("equalizer", "ecualizador", "eq", "bass", "graves", "presets", "sonido", "audio"),
                onClick = { context.startActivity(Intent(context, EqualizerActivity::class.java)) }
            ),
            SearchableSetting(
                id = "advanced_audio_settings",
                title = context.getString(R.string.advanced_audio_settings),
                description = context.getString(R.string.advanced_audio_settings_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.Tune,
                keywords = listOf("audio", "avanzado", "hifi", "32bit", "exclusive", "crossfade", "loop"),
                onClick = { context.startActivity(Intent(context, AudioSettingsActivity::class.java)) }
            ),
            SearchableSetting(
                id = "hifi_badge",
                title = context.getString(R.string.hifi_badge),
                description = context.getString(R.string.hifi_badge_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.HighQuality,
                keywords = listOf("hifi", "hi-res", "badge", "insignia", "etiqueta", "lossless", "flac"),
                onClick = {
                    val newVal = !enableHiFi
                    enableHiFi = newVal
                    settingsManager.enableHiFi = newVal
                }
            ),
            SearchableSetting(
                id = "audio_32bit_float",
                title = context.getString(R.string.audio_32bit_float),
                description = context.getString(R.string.audio_32bit_float_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.EqualizerSquare,
                keywords = listOf("32bit", "32 bits", "float", "flotante", "precision", "dsp"),
                onClick = {
                    val newVal = !is32BitFloatEnabled
                    is32BitFloatEnabled = newVal
                    settingsManager.is32BitFloatEnabled = newVal
                }
            ),
            SearchableSetting(
                id = "audio_exclusive_mode",
                title = context.getString(R.string.audio_exclusive_mode),
                description = context.getString(R.string.audio_exclusive_mode_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.MusicNote,
                keywords = listOf("exclusivo", "exclusive", "focus", "enfoque de audio", "aaudio"),
                onClick = {
                    val newVal = !isExclusiveModeEnabled
                    isExclusiveModeEnabled = newVal
                    settingsManager.isExclusiveModeEnabled = newVal
                }
            ),
            SearchableSetting(
                id = "crossfade_time",
                title = context.getString(R.string.crossfade_time),
                description = if (crossfadeDurationSeconds > 0) "${crossfadeDurationSeconds}s" else context.getString(R.string.disabled),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.Tune,
                keywords = listOf("crossfade", "transicion", "desvanecer", "fundido", "mezcla"),
                onClick = { showCrossfadeDialog = true }
            ),
            SearchableSetting(
                id = "seamless_looping",
                title = context.getString(R.string.seamless_looping),
                description = context.getString(R.string.seamless_looping_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.Repeat,
                keywords = listOf("seamless", "loop", "bucle", "continuo", "gapless", "sin pausas"),
                onClick = {
                    val newVal = !seamlessLooping
                    seamlessLooping = newVal
                    settingsManager.seamlessLooping = newVal
                    PlaybackManager.getInstance(context).updateLoopingState()
                }
            ),
            SearchableSetting(
                id = "keep_screen_on",
                title = context.getString(R.string.keep_screen_on),
                description = context.getString(R.string.keep_screen_on_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.LightMode,
                keywords = listOf("screen", "display", "pantalla", "luz", "encendida", "awake"),
                onClick = {
                    val newVal = !keepScreenOn
                    keepScreenOn = newVal
                    settingsManager.keepScreenOn = newVal
                }
            ),
            SearchableSetting(
                id = "stop_on_task_removed",
                title = context.getString(R.string.stop_on_task_removed),
                description = context.getString(R.string.stop_on_task_removed_desc),
                section = audioSettingsSectionTitle,
                icon = SolarIcons.ExitToApp,
                keywords = listOf("recientes", "recent apps", "cerrar app", "stop", "detener", "task removed"),
                onClick = {
                    val newVal = !stopOnTaskRemoved
                    stopOnTaskRemoved = newVal
                    settingsManager.stopOnTaskRemoved = newVal
                }
            ),

            // ── MURGLAR PASS ──
            SearchableSetting(
                id = "murglar_download_folder",
                title = context.getString(R.string.murglar_download_folder_title),
                description = MurglarBridge.formatDownloadFolderLabel(context, murglarDownloadFolderUri),
                section = murglarSectionTitle,
                icon = SolarIcons.FolderOpen,
                keywords = listOf("murglar", "download", "folder", "папка", "скачивание", "скачать", "треки"),
                onClick = {
                    try {
                        murglarDownloadFolderLauncher.launch(MurglarBridge.buildDownloadFolderPickerIntent(context))
                    } catch (e: Throwable) {
                        Toast.makeText(context, e.message ?: "Error", Toast.LENGTH_SHORT).show()
                    }
                }
            ),
            SearchableSetting(
                id = "murglar_connect_folder",
                title = context.getString(R.string.murglar_connect_folder),
                description = context.getString(R.string.murglar_connect_folder_desc),
                section = murglarSectionTitle,
                icon = SolarIcons.CloudDownload,
                keywords = listOf("murglar", "pass", "vk", "yandex", "deezer", "tidal", "qobuz", "подключить", "сервис"),
                onClick = {
                    try {
                        murglarTreeLauncher.launch(MurglarBridge.buildMurglarTreePickerIntent())
                    } catch (_: Throwable) {
                        Toast.makeText(context, context.getString(R.string.murglar_status_not_installed), Toast.LENGTH_SHORT).show()
                    }
                }
            ),

            // ── 4. BIBLIOTECA Y ORGANIZACIÓN ──
            SearchableSetting(
                id = "rescan_library",
                title = context.getString(R.string.rescan_library),
                description = context.getString(R.string.rescan_library_desc),
                section = librarySectionTitle,
                icon = SolarIcons.Refresh,
                keywords = listOf("scan", "escanear", "sync", "sincronizar", "refresh", "actualizar", "biblioteca"),
                onClick = {
                    if (!isScanningLibrary) {
                        scope.launch {
                            isScanningLibrary = true
                            val songs = musicProvider.refreshLibrary()
                            isScanningLibrary = false
                            Toast.makeText(
                                context,
                                context.getString(R.string.rescan_library_success, songs.size),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            ),
            SearchableSetting(
                id = "manage_audio_folders",
                title = context.getString(R.string.manage_audio_folders),
                description = context.getString(R.string.manage_audio_folders_desc),
                section = librarySectionTitle,
                icon = SolarIcons.Folder,
                keywords = listOf("carpetas", "folders", "dossiers", "archivos", "excluir", "exclure", "exclude", "recordings", "importar", "directorio"),
                onClick = { context.startActivity(Intent(context, FolderBrowserActivity::class.java)) }
            ),
            SearchableSetting(
                id = "hidden_songs",
                title = context.getString(R.string.hidden_songs),
                description = if (hiddenCount > 0) {
                    context.getString(R.string.hidden_songs_count, hiddenCount)
                } else {
                    context.getString(R.string.hidden_songs_desc)
                },
                section = librarySectionTitle,
                icon = SolarIcons.VisibilityOff,
                keywords = listOf("ocultas", "hidden", "ocultar", "hide", "unhide", "desocultar"),
                onClick = { context.startActivity(Intent(context, HiddenSongsActivity::class.java)) }
            ),
            SearchableSetting(
                id = "sort_album",
                title = context.getString(R.string.default_album_sorting),
                description = when (defaultAlbumSort) {
                    "TRACK_NUMBER" -> context.getString(R.string.sort_track_number)
                    "ALPHABETICAL" -> context.getString(R.string.sort_alphabetical)
                    "ARTIST" -> context.getString(R.string.sort_artist)
                    "ALBUM" -> context.getString(R.string.sort_album)
                    "DURATION" -> context.getString(R.string.sort_duration)
                    "DATE_ADDED" -> context.getString(R.string.sort_date_added)
                    "CUSTOM" -> context.getString(R.string.sort_custom)
                    else -> context.getString(R.string.sort_alphabetical)
                },
                section = librarySectionTitle,
                icon = SolarIcons.Album,
                keywords = listOf("album", "albums", "sort", "ordenar", "albumes"),
                onClick = { showAlbumSortDialog = true }
            ),
            SearchableSetting(
                id = "sort_artist",
                title = context.getString(R.string.default_artist_sorting),
                description = when (defaultArtistSort) {
                    "TRACK_NUMBER" -> context.getString(R.string.sort_track_number)
                    "ALPHABETICAL" -> context.getString(R.string.sort_alphabetical)
                    "ARTIST" -> context.getString(R.string.sort_artist)
                    "ALBUM" -> context.getString(R.string.sort_album)
                    "DURATION" -> context.getString(R.string.sort_duration)
                    "DATE_ADDED" -> context.getString(R.string.sort_date_added)
                    "CUSTOM" -> context.getString(R.string.sort_custom)
                    else -> context.getString(R.string.sort_alphabetical)
                },
                section = librarySectionTitle,
                icon = SolarIcons.Person,
                keywords = listOf("artist", "artistas", "sort", "ordenar"),
                onClick = { showArtistSortDialog = true }
            ),
            SearchableSetting(
                id = "sort_playlist",
                title = context.getString(R.string.default_playlist_sorting),
                description = when (defaultPlaylistSort) {
                    "TRACK_NUMBER" -> context.getString(R.string.sort_track_number)
                    "ALPHABETICAL" -> context.getString(R.string.sort_alphabetical)
                    "ARTIST" -> context.getString(R.string.sort_artist)
                    "ALBUM" -> context.getString(R.string.sort_album)
                    "DURATION" -> context.getString(R.string.sort_duration)
                    "DATE_ADDED" -> context.getString(R.string.sort_date_added)
                    "CUSTOM" -> context.getString(R.string.sort_custom)
                    else -> context.getString(R.string.sort_alphabetical)
                },
                section = librarySectionTitle,
                icon = SolarIcons.PlaylistPlay,
                keywords = listOf("playlist", "playlists", "listas", "sort", "ordenar"),
                onClick = { showPlaylistSortDialog = true }
            ),
            SearchableSetting(
                id = "section_customization",
                title = context.getString(R.string.section_customization),
                description = context.getString(R.string.section_customization_desc),
                section = librarySectionTitle,
                icon = SolarIcons.ViewAgenda,
                keywords = listOf("secciones", "sections", "tabs", "pestanas", "ocultar pestanas", "inicio"),
                onClick = { showSectionCustomizationDialog = true }
            ),

            // ── 5. COPIA DE SEGURIDAD Y DATOS ──
            SearchableSetting(
                id = "export_playlists",
                title = context.getString(R.string.export_playlists),
                description = context.getString(R.string.export_playlists_desc),
                section = backupSectionTitle,
                icon = SolarIcons.CloudDownload,
                keywords = listOf("export", "exportar", "backup", "copia", "seguridad", "guardar"),
                onClick = { exportLauncher.launch("playlists_backup.json") }
            ),
            SearchableSetting(
                id = "import_playlists",
                title = context.getString(R.string.import_playlists),
                description = context.getString(R.string.import_playlists_desc),
                section = backupSectionTitle,
                icon = SolarIcons.Refresh,
                keywords = listOf("import", "importar", "restore", "restaurar", "backup", "cargar"),
                onClick = { importLauncher.launch(arrayOf("application/json", "application/octet-stream")) }
            ),
            SearchableSetting(
                id = "auto_sync_backup",
                title = context.getString(R.string.auto_sync_backup),
                description = if (hasExportDestination) {
                    context.getString(R.string.auto_sync_backup_desc)
                } else {
                    context.getString(R.string.auto_sync_requires_export)
                },
                section = backupSectionTitle,
                icon = SolarIcons.Refresh,
                keywords = listOf("auto", "sync", "sincronizacion", "automatica", "backup", "respaldo"),
                onClick = if (hasExportDestination) {
                    {
                        val newVal = !isAutoSyncEnabled
                        isAutoSyncEnabled = newVal
                        settingsManager.isAutoSyncBackupEnabled = newVal
                        if (newVal) backupManager.triggerAutoSync()
                    }
                } else null
            ),

            // ── 6. PRIVACIDAD E INTELIGENCIA ARTIFICIAL ──
            SearchableSetting(
                id = "show_ai_section",
                title = context.getString(R.string.show_ai_section),
                description = context.getString(R.string.show_ai_section_desc),
                section = privacyAiSectionTitle,
                icon = SolarIcons.Sparkles,
                keywords = listOf("ai", "ia", "inteligencia artificial", "recomendaciones", "mezclas", "mixes"),
                onClick = {
                    val newVal = !showAiSection
                    showAiSection = newVal
                    settingsManager.showAiSection = newVal
                }
            ),
            SearchableSetting(
                id = "reset_ai_habits",
                title = context.getString(R.string.reset_ai_habits),
                description = context.getString(R.string.reset_ai_habits_desc),
                section = privacyAiSectionTitle,
                icon = SolarIcons.DeleteForever,
                keywords = listOf("redefinir", "reset", "restablecer", "habitos", "aprendizaje", "ai", "ia"),
                onClick = { showResetAiDialog = true }
            ),

            // ── 7. SISTEMA ──
            SearchableSetting(
                id = "haptic_vibration",
                title = context.getString(R.string.haptic_vibration),
                description = context.getString(R.string.haptic_vibration_desc),
                section = systemSectionTitle,
                icon = SolarIcons.Smartphone,
                keywords = listOf("vibracion", "vibration", "haptico", "haptic", "tactil"),
                onClick = {
                    val newVal = !isHapticVibrationEnabled
                    isHapticVibrationEnabled = newVal
                    settingsManager.isHapticVibrationEnabled = newVal
                }
            ),
            SearchableSetting(
                id = "scroll_to_top_button",
                title = context.getString(R.string.scroll_to_top_button),
                description = context.getString(R.string.scroll_to_top_button_desc),
                section = systemSectionTitle,
                icon = SolarIcons.ChevronUp,
                keywords = listOf("scroll", "arriba", "volver arriba", "boton arriba"),
                onClick = {
                    val newVal = !isScrollToTopEnabled
                    isScrollToTopEnabled = newVal
                    settingsManager.isScrollToTopEnabled = newVal
                }
            ),
            SearchableSetting(
                id = "widget_customization",
                title = context.getString(R.string.widget_customization),
                description = context.getString(R.string.widget_customization_desc),
                section = systemSectionTitle,
                icon = SolarIcons.Widgets,
                keywords = listOf("widget", "widgets", "pantalla inicio", "home screen"),
                onClick = { context.startActivity(Intent(context, WidgetCustomizationActivity::class.java)) }
            ),
            SearchableSetting(
                id = "language",
                title = context.getString(R.string.language),
                description = when (currentLanguage) {
                    "en" -> context.getString(R.string.lang_english)
                    "es" -> context.getString(R.string.lang_spanish)
                    "pt-BR" -> context.getString(R.string.lang_portuguese)
                    "fr" -> context.getString(R.string.lang_french)
                    "zh" -> context.getString(R.string.lang_chinese)
                    "de" -> context.getString(R.string.lang_german)
                    "ru" -> context.getString(R.string.lang_russian)
                    "fa" -> context.getString(R.string.lang_persian)
                    "ar" -> context.getString(R.string.lang_arabic)
                    "pl" -> context.getString(R.string.lang_polish)
                    else -> context.getString(R.string.lang_system)
                },
                section = systemSectionTitle,
                icon = SolarIcons.Language,
                keywords = listOf("idioma", "language", "lenguaje", "traduccion"),
                onClick = { showLanguageDialog = true }
            ),
            SearchableSetting(
                id = "permissions",
                title = context.getString(R.string.permissions),
                description = context.getString(R.string.permissions_desc),
                section = aboutSectionTitle,
                icon = SolarIcons.Security,
                keywords = listOf("permissions", "permisos", "storage", "notifications", "security"),
                onClick = { context.startActivity(Intent(context, PermissionsActivity::class.java)) }
            ),
            SearchableSetting(
                id = "about",
                title = context.getString(R.string.about),
                description = "MPLoc v${BuildConfig.VERSION_NAME}",
                section = aboutSectionTitle,
                icon = SolarIcons.Info,
                keywords = listOf("about", "acerca", "info", "version", "changelog", "github"),
                onClick = { context.startActivity(Intent(context, AboutActivity::class.java)) }
            )
        )
    }

    val isFiltering = isSearchActive
    val normalizedQuery = remember(searchQuery) { searchQuery.normalizeForSearch() }
    val searchTerms = remember(normalizedQuery) {
        normalizedQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
    }

    val matchedSettings = remember(allSearchableSettings, searchTerms, isFiltering) {
        if (!isFiltering) emptyList()
        else if (searchTerms.isEmpty()) allSearchableSettings
        else {
            allSearchableSettings.filter { item ->
                val titleNorm = item.title.normalizeForSearch()
                val descNorm = item.description?.normalizeForSearch() ?: ""
                val sectionNorm = item.section.normalizeForSearch()
                val parentNorm = item.parentTitle?.normalizeForSearch() ?: ""
                val combined = "$titleNorm $descNorm $sectionNorm $parentNorm ${item.keywords.joinToString(" ") { it.normalizeForSearch() }}"
                searchTerms.all { term -> combined.contains(term) }
            }
        }
    }

    val useDarkSettings = isDarkTheme || isBlurActive
    val settingsScreenBg = when {
        isBlurActive -> Color.Transparent
        isDarkTheme && useAmoledPitchBlack -> Color.Black
        isDarkTheme -> Color(0xFF0A0A0A)
        else -> Color(0xFFF3F3F5)
    }
    val settingsTitleColor = if (useDarkSettings) Color.White else Color(0xFF111113)
    val settingsActionBg = if (useDarkSettings) Color(0xFF1B1B1B) else Color.White
    val settingsSubColor = if (useDarkSettings) Color(0xFF8E8E93) else Color(0xFF6E6E73)

    com.demonlab.lune.ui.components.AppBlurBackdrop(
        hasBlurBackground = hasBlurBackground,
        isDarkTheme = isDarkTheme,
        currentSong = currentSong
    ) {
        Scaffold(
            modifier = if (!isSearchActive) Modifier.nestedScroll(scrollBehavior.nestedScrollConnection) else Modifier,
            containerColor = settingsScreenBg,
            topBar = {
                AnimatedContent(
                    targetState = isSearchActive,
                    transitionSpec = {
                        fadeIn(tween(180)) togetherWith fadeOut(tween(180))
                    },
                    label = "SettingsTopBarTransition"
                ) { active ->
                    if (active) {
                        TopAppBar(
                            title = {
                                OutlinedTextField(
                                    value = searchQuery,
                                    onValueChange = { searchQuery = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(end = 8.dp)
                                        .focusRequester(searchFocusRequester),
                                    placeholder = {
                                        Text(
                                            stringResource(R.string.search_settings),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            color = settingsSubColor
                                        )
                                    },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                    keyboardActions = KeyboardActions(onSearch = { keyboardController?.hide() }),
                                    colors = TextFieldDefaults.colors(
                                        focusedTextColor = settingsTitleColor,
                                        unfocusedTextColor = settingsTitleColor,
                                        cursorColor = settingsTitleColor,
                                        focusedIndicatorColor = Color.Transparent,
                                        unfocusedIndicatorColor = Color.Transparent,
                                        focusedContainerColor = Color.Transparent,
                                        unfocusedContainerColor = Color.Transparent
                                    )
                                )
                            },
                            navigationIcon = {
                                IconButton(
                                    onClick = {
                                        isSearchActive = false
                                        searchQuery = ""
                                    },
                                    modifier = Modifier.bounceClick()
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = settingsActionBg,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                SolarIcons.ArrowBack,
                                                contentDescription = stringResource(R.string.cd_back),
                                                tint = settingsTitleColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            },
                            actions = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.bounceClick()
                                    ) {
                                        Surface(
                                            shape = CircleShape,
                                            color = settingsActionBg,
                                            modifier = Modifier.size(40.dp)
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Icon(
                                                    SolarIcons.Close,
                                                    contentDescription = "Clear",
                                                    tint = settingsTitleColor,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = settingsScreenBg,
                                scrolledContainerColor = settingsScreenBg,
                                titleContentColor = settingsTitleColor
                            )
                        )
                    } else {
                        LargeTopAppBar(
                            title = {
                                Text(
                                    stringResource(R.string.settings),
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.headlineLarge,
                                    color = settingsTitleColor
                                )
                            },
                            navigationIcon = {
                                IconButton(
                                    onClick = onBack,
                                    modifier = Modifier.bounceClick()
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = settingsActionBg,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                SolarIcons.ArrowBack,
                                                contentDescription = stringResource(R.string.cd_back),
                                                tint = settingsTitleColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = { isSearchActive = true },
                                    modifier = Modifier.bounceClick()
                                ) {
                                    Surface(
                                        shape = CircleShape,
                                        color = settingsActionBg,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                SolarIcons.Search,
                                                contentDescription = stringResource(R.string.search_settings),
                                                tint = settingsTitleColor,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }
                            },
                            scrollBehavior = scrollBehavior,
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = settingsScreenBg,
                                scrolledContainerColor = settingsScreenBg,
                                titleContentColor = settingsTitleColor
                            )
                        )
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                if (isFiltering) {
                    if (matchedSettings.isEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 64.dp, bottom = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = if (isBlurActive) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                                modifier = Modifier.size(72.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = SolarIcons.Search,
                                        contentDescription = null,
                                        tint = if (isBlurActive) Color.White else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(36.dp)
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = stringResource(R.string.no_settings_found),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (isBlurActive) Color.White else MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.no_settings_found_desc),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (isBlurActive) Color.White.copy(alpha = 0.75f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        val grouped = matchedSettings.groupBy { it.section }
                        grouped.forEach { (sectionTitle, items) ->
                            SettingsSection(title = sectionTitle) {
                                items.forEachIndexed { index, item ->
                                    val pos = when {
                                        items.size == 1 -> SectionPosition.SINGLE
                                        index == 0 -> SectionPosition.FIRST
                                        index == items.size - 1 -> SectionPosition.LAST
                                        else -> SectionPosition.MIDDLE
                                    }
                                    val displayText = if (item.parentTitle != null && item.parentTitle != sectionTitle) {
                                        if (!item.description.isNullOrBlank()) "${item.parentTitle} • ${item.description}" else item.parentTitle
                                    } else {
                                        item.description
                                    }
                                    SettingsPreferenceItem(
                                        headlineText = item.title,
                                        supportingText = displayText,
                                        icon = item.icon,
                                        position = pos,
                                        onClick = item.onClick,
                                        trailingContent = item.trailingContent
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                        }
                    }
                } else {
                    // ──────────────────────────────────────────────
                    // 1. TEMA Y APARIENCIA
                    // ──────────────────────────────────────────────
                    SettingsSection(title = themeSectionTitle) {
                        val themeCardBg = when {
                            hasBlurBackground && isDarkTheme -> Color(0xFF1B1B1B).copy(alpha = 0.88f)
                            hasBlurBackground -> Color.Black.copy(alpha = 0.22f)
                            isDarkTheme -> Color(0xFF1B1B1B)
                            else -> Color.White
                        }
                        val themeDividerColor = if (useDarkSettings) Color(0xFF262626) else Color(0xFFEAEAEF)
                        val themeIconBg = if (useDarkSettings) Color(0xFF262626) else Color(0xFFF0F0F4)
                        val themeIconTint = if (useDarkSettings) Color(0xFFEAEAEF) else Color(0xFF1C1C1E)
                        val themeOptions = listOf(
                            Triple(1, stringResource(R.string.theme_light), SolarIcons.LightMode),
                            Triple(2, stringResource(R.string.theme_dark), SolarIcons.DarkMode),
                            Triple(0, stringResource(R.string.theme_auto), SolarIcons.BrightnessAuto)
                        )
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                            color = themeCardBg,
                            tonalElevation = 0.dp
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { context.startActivity(Intent(context, ThemeSettingsActivity::class.java)) }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(12.dp),
                                        color = themeIconBg,
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = when (themeMode) {
                                                    1 -> SolarIcons.LightMode
                                                    2 -> SolarIcons.DarkMode
                                                    else -> SolarIcons.BrightnessAuto
                                                },
                                                contentDescription = null,
                                                tint = themeIconTint,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.width(14.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.theme_mode_title),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = settingsTitleColor
                                        )
                                        Text(
                                            text = when (themeMode) {
                                                1 -> stringResource(R.string.theme_light)
                                                2 -> stringResource(R.string.theme_dark)
                                                else -> stringResource(R.string.theme_auto)
                                            },
                                            fontSize = 13.sp,
                                            lineHeight = 17.sp,
                                            color = settingsSubColor
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Icon(
                                        imageVector = SolarIcons.ChevronRight,
                                        contentDescription = null,
                                        tint = Color(0xFF6E6E73),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    themeOptions.forEach { (mode, label, icon) ->
                                        val isSelected = themeMode == mode
                                        val tileBg = if (isSelected) {
                                            if (useDarkSettings) Color.White else Color(0xFF141416)
                                        } else {
                                            if (useDarkSettings) Color(0xFF262626) else Color(0xFFF0F0F4)
                                        }
                                        val tileContent = if (isSelected) {
                                            if (useDarkSettings) Color.Black else Color.White
                                        } else {
                                            if (useDarkSettings) Color(0xFF9E9E9E) else Color(0xFF6E6E73)
                                        }
                                        Surface(
                                            modifier = Modifier
                                                .weight(1f)
                                                .bounceClick()
                                                .clickable {
                                                    themeMode = mode
                                                    settingsManager.themeMode = mode
                                                    onThemeModeChanged?.invoke(mode)
                                                },
                                            shape = RoundedCornerShape(14.dp),
                                            color = tileBg
                                        ) {
                                            Column(
                                                modifier = Modifier.padding(vertical = 12.dp, horizontal = 6.dp),
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    imageVector = icon,
                                                    contentDescription = null,
                                                    tint = tileContent,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                                Spacer(modifier = Modifier.height(6.dp))
                                                Text(
                                                    text = label,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    color = tileContent,
                                                    maxLines = 1,
                                                    softWrap = false,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                                HorizontalDivider(
                                    thickness = 0.8.dp,
                                    color = themeDividerColor
                                )
                            }
                        }

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.font_customization),
                            supportingText = stringResource(R.string.font_customization_desc),
                            icon = SolarIcons.TextFields,
                            position = SectionPosition.MIDDLE,
                            onClick = { context.startActivity(Intent(context, FontCustomizationActivity::class.java)) }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.app_icon_title),
                            supportingText = when (appIconKey) {
                                AppIconManager.ICON_DYNAMIC -> stringResource(R.string.app_icon_dynamic)
                                AppIconManager.ICON_MONO_WHITE -> stringResource(R.string.app_icon_mono_white)
                                AppIconManager.ICON_MONO_BLACK -> stringResource(R.string.app_icon_mono_black)
                                else -> stringResource(R.string.app_icon_default)
                            },
                            icon = SolarIcons.Apps,
                            position = SectionPosition.LAST,
                            onClick = { showAppIconDialog = true }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // 2. REPRODUCTOR (NOW PLAYING)
                    // ──────────────────────────────────────────────
                    SettingsSection(title = playerSectionTitle) {
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.player_customization),
                            supportingText = stringResource(R.string.player_customization_desc),
                            icon = SolarIcons.PlayCircle,
                            position = SectionPosition.FIRST,
                            onClick = { context.startActivity(Intent(context, PlayerCustomizationActivity::class.java)) }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.cinematic_player),
                            supportingText = stringResource(R.string.cinematic_player_desc),
                            icon = SolarIcons.Movie,
                            position = SectionPosition.MIDDLE,
                            trailingContent = {
                                SettingsMonochromeSwitch(
                                    checked = isCinematicPlayerEnabled,
                                    onCheckedChange = {
                                        isCinematicPlayerEnabled = it
                                        settingsManager.isCinematicPlayerEnabled = it
                                    }
                                )
                            }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.player_gradient_background),
                            supportingText = stringResource(R.string.player_gradient_background_desc),
                            icon = SolarIcons.Gradient,
                            position = SectionPosition.LAST,
                            trailingContent = {
                                SettingsMonochromeSwitch(
                                    checked = isPlayerGradientBackgroundEnabled,
                                    onCheckedChange = {
                                        isPlayerGradientBackgroundEnabled = it
                                        settingsManager.isPlayerGradientBackgroundEnabled = it
                                    }
                                )
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // 3. AUDIO Y REPRODUCCIÓN
                    // ──────────────────────────────────────────────
                    SettingsSection(title = audioSettingsSectionTitle) {
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.advanced_audio_settings),
                            supportingText = stringResource(R.string.advanced_audio_settings_desc),
                            icon = SolarIcons.Tune,
                            position = SectionPosition.FIRST,
                            onClick = { context.startActivity(Intent(context, AudioSettingsActivity::class.java)) }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.keep_screen_on),
                            supportingText = stringResource(R.string.keep_screen_on_desc),
                            icon = SolarIcons.LightMode,
                            position = SectionPosition.LAST,
                            trailingContent = {
                                SettingsMonochromeSwitch(
                                    checked = keepScreenOn,
                                    onCheckedChange = {
                                        keepScreenOn = it
                                        settingsManager.keepScreenOn = it
                                    }
                                )
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // MURGLAR PASS & DOWNLOAD FOLDER
                    // ──────────────────────────────────────────────
                    SettingsSection(title = murglarSectionTitle) {
                        val connectedTreesList = remember(murglarTreeUris) { murglarTreeUris.toList().sorted() }
                        val downloadFolderLabel = remember(murglarDownloadFolderUri) {
                            MurglarBridge.formatDownloadFolderLabel(context, murglarDownloadFolderUri)
                        }
                        val murglarStatusPrefix = stringResource(
                            if (isMurglarInstalled) R.string.murglar_status_installed
                            else R.string.murglar_status_not_installed
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.murglar_a11y_settings_title),
                            supportingText = stringResource(
                                if (isMurglarA11yEnabled) R.string.murglar_a11y_status_on
                                else R.string.murglar_a11y_status_off
                            ),
                            icon = SolarIcons.Search,
                            position = SectionPosition.FIRST,
                            onClick = {
                                com.demonlab.lune.tools.MurglarAutoSearchCoordinator.openAccessibilitySettings(context)
                            }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.murglar_download_folder_title),
                            supportingText = downloadFolderLabel,
                            icon = SolarIcons.FolderOpen,
                            position = SectionPosition.MIDDLE,
                            onClick = {
                                try {
                                    murglarDownloadFolderLauncher.launch(
                                        MurglarBridge.buildDownloadFolderPickerIntent(context)
                                    )
                                } catch (e: Throwable) {
                                    Toast.makeText(context, e.message ?: "Error", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.murglar_connect_folder),
                            supportingText = "$murglarStatusPrefix • ${stringResource(R.string.murglar_connect_folder_desc)}",
                            icon = SolarIcons.CloudDownload,
                            position = if (connectedTreesList.isEmpty()) SectionPosition.LAST else SectionPosition.MIDDLE,
                            onClick = {
                                try {
                                    murglarTreeLauncher.launch(MurglarBridge.buildMurglarTreePickerIntent())
                                } catch (_: Throwable) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.murglar_status_not_installed),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        )

                        connectedTreesList.forEachIndexed { idx, treeUriStr ->
                            val isLast = idx == connectedTreesList.lastIndex
                            SettingsPreferenceItem(
                                headlineText = MurglarBridge.formatMurglarTreeLabel(treeUriStr),
                                supportingText = stringResource(R.string.murglar_connected_folders, connectedTreesList.size),
                                icon = SolarIcons.MusicNote,
                                position = if (isLast) SectionPosition.LAST else SectionPosition.MIDDLE,
                                trailingContent = {
                                    IconButton(
                                        onClick = {
                                            MurglarBridge.removeMurglarTree(context, treeUriStr)
                                            murglarTreeUris = settingsManager.murglarTreeUris
                                            scope.launch {
                                                musicProvider.refreshLibrary()
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = SolarIcons.Close,
                                            contentDescription = "Remove",
                                            tint = settingsSubColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // 4. BIBLIOTECA Y ORGANIZACIÓN
                    // ──────────────────────────────────────────────
                    SettingsSection(title = librarySectionTitle) {
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.rescan_library),
                            supportingText = stringResource(R.string.rescan_library_desc),
                            icon = SolarIcons.Refresh,
                            position = SectionPosition.FIRST,
                            trailingContent = if (isScanningLibrary) {
                                {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.dp,
                                        color = settingsTitleColor
                                    )
                                }
                            } else null,
                            onClick = {
                                if (!isScanningLibrary) {
                                    scope.launch {
                                        isScanningLibrary = true
                                        val songs = musicProvider.refreshLibrary()
                                        isScanningLibrary = false
                                        Toast.makeText(
                                            context,
                                            context.getString(R.string.rescan_library_success, songs.size),
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            }
                        )

                        val currentFolderName = musicFolderUri?.let { uriStr ->
                            try {
                                val uri = Uri.parse(uriStr)
                                uri.lastPathSegment?.substringAfterLast(":") ?: uri.lastPathSegment
                            } catch (_: Exception) { null }
                        }
                        val folderSupportingText = if (!currentFolderName.isNullOrBlank()) {
                            "$currentFolderName • ${stringResource(R.string.manage_audio_folders_desc)}"
                        } else {
                            stringResource(R.string.manage_audio_folders_desc)
                        }

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.manage_audio_folders),
                            supportingText = folderSupportingText,
                            icon = SolarIcons.Folder,
                            position = SectionPosition.MIDDLE,
                            onClick = { context.startActivity(Intent(context, FolderBrowserActivity::class.java)) }
                        )

                        val hiddenCount = settingsManager.hiddenSongIds.size
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.hidden_songs),
                            supportingText = if (hiddenCount > 0) {
                                stringResource(R.string.hidden_songs_count, hiddenCount)
                            } else {
                                stringResource(R.string.hidden_songs_desc)
                            },
                            icon = SolarIcons.VisibilityOff,
                            position = SectionPosition.MIDDLE,
                            onClick = { context.startActivity(Intent(context, HiddenSongsActivity::class.java)) }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.default_album_sorting),
                            supportingText = getSortOptionLabel(defaultAlbumSort),
                            icon = SolarIcons.Album,
                            position = SectionPosition.MIDDLE,
                            onClick = { showAlbumSortDialog = true }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.default_artist_sorting),
                            supportingText = getSortOptionLabel(defaultArtistSort),
                            icon = SolarIcons.Person,
                            position = SectionPosition.MIDDLE,
                            onClick = { showArtistSortDialog = true }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.default_playlist_sorting),
                            supportingText = getSortOptionLabel(defaultPlaylistSort),
                            icon = SolarIcons.PlaylistPlay,
                            position = SectionPosition.MIDDLE,
                            onClick = { showPlaylistSortDialog = true }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.section_customization),
                            supportingText = stringResource(R.string.section_customization_desc),
                            icon = SolarIcons.ViewAgenda,
                            position = SectionPosition.LAST,
                            onClick = { showSectionCustomizationDialog = true }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // 5. COPIA DE SEGURIDAD Y DATOS
                    // ──────────────────────────────────────────────
                    SettingsSection(title = backupSectionTitle) {
                        if (showBackupWarning) {
                            BackupWarningCard(
                                onDismiss = {
                                    showBackupWarning = false
                                    settingsManager.showBackupWarning = false
                                }
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                        }

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.export_playlists),
                            supportingText = stringResource(R.string.export_playlists_desc),
                            icon = SolarIcons.CloudDownload,
                            position = SectionPosition.FIRST,
                            onClick = { exportLauncher.launch("playlists_backup.json") }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.import_playlists),
                            supportingText = stringResource(R.string.import_playlists_desc),
                            icon = SolarIcons.Refresh,
                            position = SectionPosition.MIDDLE,
                            onClick = { importLauncher.launch(arrayOf("application/json", "application/octet-stream")) }
                        )

                        val hasExportDestination = !autoSyncBackupUri.isNullOrBlank()
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.auto_sync_backup),
                            supportingText = if (hasExportDestination) {
                                stringResource(R.string.auto_sync_backup_desc)
                            } else {
                                stringResource(R.string.auto_sync_requires_export)
                            },
                            icon = SolarIcons.Refresh,
                            position = SectionPosition.LAST,
                            trailingContent = {
                                SettingsMonochromeSwitch(
                                    checked = isAutoSyncEnabled && hasExportDestination,
                                    enabled = hasExportDestination,
                                    onCheckedChange = { enabled ->
                                        isAutoSyncEnabled = enabled
                                        settingsManager.isAutoSyncBackupEnabled = enabled
                                        if (enabled) {
                                            backupManager.triggerAutoSync()
                                        }
                                    }
                                )
                            }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // 6. PRIVACIDAD E INTELIGENCIA ARTIFICIAL
                    // ──────────────────────────────────────────────
                    SettingsSection(title = privacyAiSectionTitle) {
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.show_ai_section),
                            supportingText = stringResource(R.string.show_ai_section_desc),
                            icon = SolarIcons.Sparkles,
                            position = SectionPosition.FIRST,
                            trailingContent = {
                                SettingsMonochromeSwitch(
                                    checked = showAiSection,
                                    onCheckedChange = { enabled ->
                                        showAiSection = enabled
                                        settingsManager.showAiSection = enabled
                                    }
                                )
                            }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.reset_ai_habits),
                            supportingText = stringResource(R.string.reset_ai_habits_desc),
                            icon = SolarIcons.DeleteForever,
                            position = SectionPosition.LAST,
                            isDestructive = true,
                            onClick = { showResetAiDialog = true }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // 7. SISTEMA
                    // ──────────────────────────────────────────────
                    SettingsSection(title = systemSectionTitle) {
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.haptic_vibration),
                            supportingText = stringResource(R.string.haptic_vibration_desc),
                            icon = SolarIcons.Smartphone,
                            position = SectionPosition.FIRST,
                            trailingContent = {
                                SettingsMonochromeSwitch(
                                    checked = isHapticVibrationEnabled,
                                    onCheckedChange = {
                                        isHapticVibrationEnabled = it
                                        settingsManager.isHapticVibrationEnabled = it
                                    }
                                )
                            }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.scroll_to_top_button),
                            supportingText = stringResource(R.string.scroll_to_top_button_desc),
                            icon = SolarIcons.ChevronUp,
                            position = SectionPosition.MIDDLE,
                            trailingContent = {
                                SettingsMonochromeSwitch(
                                    checked = isScrollToTopEnabled,
                                    onCheckedChange = {
                                        isScrollToTopEnabled = it
                                        settingsManager.isScrollToTopEnabled = it
                                    }
                                )
                            }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.widget_customization),
                            supportingText = stringResource(R.string.widget_customization_desc),
                            icon = SolarIcons.Widgets,
                            position = SectionPosition.MIDDLE,
                            onClick = { context.startActivity(Intent(context, WidgetCustomizationActivity::class.java)) }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.language),
                            supportingText = when (currentLanguage) {
                                "en" -> stringResource(R.string.lang_english)
                                "es" -> stringResource(R.string.lang_spanish)
                                "pt-BR" -> stringResource(R.string.lang_portuguese)
                                "fr" -> stringResource(R.string.lang_french)
                                "zh" -> stringResource(R.string.lang_chinese)
                                "de" -> stringResource(R.string.lang_german)
                                "ru" -> stringResource(R.string.lang_russian)
                                "fa" -> stringResource(R.string.lang_persian)
                                "ar" -> stringResource(R.string.lang_arabic)
                                "pl" -> stringResource(R.string.lang_polish)
                                else -> stringResource(R.string.lang_system)
                            },
                            icon = SolarIcons.Language,
                            position = SectionPosition.LAST,
                            onClick = { showLanguageDialog = true }
                        )
                    }

                    Spacer(modifier = Modifier.height(20.dp))

                    // ──────────────────────────────────────────────
                    // 8. ABOUT
                    // ──────────────────────────────────────────────
                    SettingsSection(title = aboutSectionTitle) {
                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.permissions),
                            supportingText = stringResource(R.string.permissions_desc),
                            icon = SolarIcons.Security,
                            position = SectionPosition.FIRST,
                            onClick = { context.startActivity(Intent(context, PermissionsActivity::class.java)) }
                        )

                        SettingsPreferenceItem(
                            headlineText = stringResource(R.string.about),
                            supportingText = "MPLoc v${BuildConfig.VERSION_NAME}",
                            icon = SolarIcons.Info,
                            position = SectionPosition.LAST,
                            onClick = { context.startActivity(Intent(context, AboutActivity::class.java)) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))
            }
        }
    }
}

data class SearchableSetting(
    val id: String,
    val title: String,
    val description: String? = null,
    val section: String,
    val parentTitle: String? = null,
    val icon: ImageVector,
    val keywords: List<String> = emptyList(),
    val trailingContent: (@Composable () -> Unit)? = null,
    val onClick: (() -> Unit)? = null
)

enum class SectionPosition {
    FIRST, MIDDLE, LAST, SINGLE
}

@Composable
fun SettingsMonochromeSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemDark
    }
    val hasBlurBackground = settingsManager.isBlurEnabled && ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))
    val useDark = isDarkTheme || hasBlurBackground

    val trackColor = when {
        checked && useDark -> Color.White
        checked -> Color(0xFF141416)
        useDark -> Color(0xFF2E2E32)
        else -> Color(0xFFDCDCE0)
    }
    val thumbColor = when {
        checked && useDark -> Color.Black
        checked -> Color.White
        useDark -> Color(0xFF8E8E93)
        else -> Color.White
    }
    val thumbSize by animateDpAsState(
        targetValue = if (checked) 22.dp else 20.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "monoSwitchThumbSize"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 25.dp else 4.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow),
        label = "monoSwitchThumbOffset"
    )

    Box(
        modifier = modifier
            .width(50.dp)
            .height(28.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .clip(CircleShape)
                .background(thumbColor)
        )
    }
}

@Composable
fun SettingsSection(
    title: String,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemDark
    }
    val hasBlurBackground = settingsManager.isBlurEnabled && ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))
    val useDark = isDarkTheme || hasBlurBackground

    Column {
        Text(
            text = title,
            fontSize = 15.sp,
            color = if (useDark) Color(0xFF9E9E9E) else Color(0xFF6E6E73),
            modifier = Modifier.padding(start = 6.dp, bottom = 10.dp),
            fontWeight = FontWeight.Medium
        )
        content()
    }
}

@Composable
fun SettingsPreferenceItem(
    headlineText: String,
    supportingText: String? = null,
    icon: ImageVector,
    position: SectionPosition,
    onClick: (() -> Unit)? = null,
    trailingContent: @Composable (() -> Unit)? = null,
    isDestructive: Boolean = false
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemDark
    }
    val hasBlurBackground = settingsManager.isBlurEnabled && ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))
    val useDark = isDarkTheme || hasBlurBackground

    val shape = when (position) {
        SectionPosition.FIRST -> RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
        SectionPosition.MIDDLE -> RoundedCornerShape(0.dp)
        SectionPosition.LAST -> RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp)
        SectionPosition.SINGLE -> RoundedCornerShape(22.dp)
    }

    val cardBg = when {
        hasBlurBackground && isDarkTheme -> Color(0xFF1B1B1B).copy(alpha = 0.88f)
        hasBlurBackground -> Color.Black.copy(alpha = 0.22f)
        isDarkTheme -> Color(0xFF1B1B1B)
        else -> Color.White
    }
    val dividerColor = if (useDark) Color(0xFF262626) else Color(0xFFEAEAEF)

    val iconBg = when {
        isDestructive -> MaterialTheme.colorScheme.error.copy(alpha = 0.14f)
        useDark -> Color(0xFF262626)
        else -> Color(0xFFF0F0F4)
    }
    val iconTint = when {
        isDestructive -> MaterialTheme.colorScheme.error
        useDark -> Color(0xFFEAEAEF)
        else -> Color(0xFF1C1C1E)
    }
    val headlineColor = when {
        isDestructive -> MaterialTheme.colorScheme.error
        useDark -> Color.White
        else -> Color(0xFF111113)
    }
    val supportingColor = if (useDark) Color(0xFF8E8E93) else Color(0xFF6E6E73)
    val showDivider = position == SectionPosition.FIRST || position == SectionPosition.MIDDLE

    val content = @Composable {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = iconBg,
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = headlineText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = headlineColor
                    )
                    if (!supportingText.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = supportingText,
                            fontSize = 13.sp,
                            lineHeight = 17.sp,
                            color = supportingColor
                        )
                    }
                }
                if (trailingContent != null) {
                    Spacer(modifier = Modifier.width(12.dp))
                    trailingContent()
                } else if (onClick != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = SolarIcons.ChevronRight,
                        contentDescription = null,
                        tint = Color(0xFF6E6E73),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            if (showDivider) {
                HorizontalDivider(
                    thickness = 0.8.dp,
                    color = dividerColor
                )
            }
        }
    }

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape),
            shape = shape,
            color = cardBg,
            tonalElevation = 0.dp
        ) {
            content()
        }
    } else {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape),
            shape = shape,
            color = cardBg,
            tonalElevation = 0.dp
        ) {
            content()
        }
    }
}

@Composable
fun BackupWarningCard(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val isSystemDark = isSystemInDarkTheme()
    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemDark
    }
    val hasBlurBackground = settingsManager.isBlurEnabled && ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))
    val useDark = isDarkTheme || hasBlurBackground

    val cardBg = if (useDark) Color(0xFF1B1B1B) else Color(0xFFFDE8E8)
    val borderColor = if (useDark) Color(0xFFFF6B6B).copy(alpha = 0.30f) else Color(0xFFF8B4B4)
    val titleColor = if (useDark) Color(0xFFFF8A80) else Color(0xFF9B1C1C)
    val descColor = if (useDark) Color(0xFF8E8E93) else Color(0xFF9B1C1C).copy(alpha = 0.85f)
    val iconTint = if (useDark) Color(0xFFFF8A80) else Color(0xFF9B1C1C)
    val btnBg = if (useDark) Color(0xFF262626) else Color(0xFFFBD5D5)
    val btnTint = if (useDark) Color(0xFFEAEAEF) else Color(0xFF9B1C1C)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = cardBg,
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
        ) {
            Icon(
                imageVector = SolarIcons.Info,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(24.dp)
            )

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(com.demonlab.lune.R.string.backup_warning_title),
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    color = titleColor
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(com.demonlab.lune.R.string.backup_warning_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = descColor
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .bounceClick()
                    .background(btnBg)
            ) {
                Icon(
                    imageVector = SolarIcons.Close,
                    contentDescription = "Close",
                    tint = btnTint,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun SortOptionDialog(
    title: String,
    currentOption: String,
    options: List<Pair<String, Int>>,
    hasBlurBackground: Boolean,
    isDarkTheme: Boolean,
    onOptionSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val dialogContainerColor = if (hasBlurBackground) {
        if (isDarkTheme) Color(0xFF1E1E1E).copy(alpha = 0.95f) else Color(0xFFF5F5F5).copy(alpha = 0.95f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val dialogTitleColor = if (hasBlurBackground) {
        if (isDarkTheme) Color.White else Color(0xFF141316)
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val textColor = if (hasBlurBackground) {
        if (isDarkTheme) Color.White else Color(0xFF141316)
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        containerColor = dialogContainerColor,
        shape = RoundedCornerShape(28.dp),
        title = {
            Text(
                title,
                color = dialogTitleColor,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column {
                options.forEach { (key, stringResId) ->
                    val isSelected = currentOption == key
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onOptionSelected(key)
                                onDismiss()
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(
                                selectedColor = if (hasBlurBackground) (if (isDarkTheme) Color.White else MaterialTheme.colorScheme.primary) else MaterialTheme.colorScheme.primary,
                                unselectedColor = if (hasBlurBackground) (if (isDarkTheme) Color.White.copy(alpha = 0.6f) else Color.Black.copy(alpha = 0.4f)) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(
                            stringResource(stringResId),
                            color = textColor,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun getSortOptionLabel(option: String): String {
    return when (option) {
        "TRACK_NUMBER" -> stringResource(R.string.sort_track_number)
        "ALPHABETICAL" -> stringResource(R.string.sort_alphabetical)
        "ARTIST" -> stringResource(R.string.sort_artist)
        "ALBUM" -> stringResource(R.string.sort_album)
        "DURATION" -> stringResource(R.string.sort_duration)
        "DATE_ADDED" -> stringResource(R.string.sort_date_added)
        "CUSTOM" -> stringResource(R.string.sort_custom)
        else -> stringResource(R.string.sort_alphabetical)
    }
}

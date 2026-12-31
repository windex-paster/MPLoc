package com.demonlab.lune.ui.activities
import com.demonlab.lune.ui.icons.SolarIcons

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.demonlab.lune.R
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.ui.components.AppBlurBackdrop
import com.demonlab.lune.ui.components.BouncySwitch
import com.demonlab.lune.ui.theme.LuneTheme
import com.demonlab.lune.ui.utils.bounceClick

class ThemeSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settingsManager = SettingsManager.getInstance(this)
        enableEdgeToEdge()
        setContent {
            var themeMode by remember { mutableIntStateOf(settingsManager.themeMode) }
            var useCustomColors by remember { mutableStateOf(settingsManager.useCustomColors) }
            var customColorPalette by remember { mutableIntStateOf(settingsManager.customColorPalette) }
            var useAmoledPitchBlack by remember { mutableStateOf(settingsManager.useAmoledPitchBlack) }

            val systemInDarkTheme = isSystemInDarkTheme()
            val targetDarkTheme = when (themeMode) {
                1 -> false
                2 -> true
                else -> systemInDarkTheme
            }

            LuneTheme(
                darkTheme = targetDarkTheme,
                useCustomColors = useCustomColors,
                customColorPalette = customColorPalette,
                useAmoledPitchBlack = useAmoledPitchBlack
            ) {
                ThemeSettingsScreen(
                    onBack = { finish() },
                    themeMode = themeMode,
                    onThemeModeChanged = { themeMode = it },
                    useCustomColors = useCustomColors,
                    onCustomColorsChanged = { useCustomColors = it },
                    customColorPalette = customColorPalette,
                    onColorPaletteChanged = { customColorPalette = it },
                    useAmoledPitchBlack = useAmoledPitchBlack,
                    onAmoledChanged = { useAmoledPitchBlack = it }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ThemeSettingsScreen(
    onBack: () -> Unit,
    themeMode: Int,
    onThemeModeChanged: (Int) -> Unit,
    useCustomColors: Boolean,
    onCustomColorsChanged: (Boolean) -> Unit,
    customColorPalette: Int,
    onColorPaletteChanged: (Int) -> Unit,
    useAmoledPitchBlack: Boolean,
    onAmoledChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val settingsManager = remember { SettingsManager.getInstance(context) }
    val playbackManager = remember { PlaybackManager.getInstance(context) }
    val currentSong = playbackManager.currentSong

    val isDarkTheme = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }

    var isBlurEnabled by remember { mutableStateOf(settingsManager.isBlurEnabled) }
    var isBlurDarkMode by remember { mutableStateOf(settingsManager.isBlurDarkMode) }
    var isBlurLightMode by remember { mutableStateOf(settingsManager.isBlurLightMode) }

    val hasBlurBackground = isBlurEnabled && ((isDarkTheme && isBlurDarkMode) || (!isDarkTheme && isBlurLightMode))
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val useDarkUi = isDarkTheme || hasBlurBackground
    val screenBg = when {
        hasBlurBackground && currentSong != null -> Color.Transparent
        isDarkTheme && settingsManager.useAmoledPitchBlack -> Color.Black
        isDarkTheme -> Color(0xFF0A0A0A)
        else -> Color(0xFFF3F3F5)
    }
    val cardBg = when {
        hasBlurBackground && isDarkTheme -> Color(0xFF1B1B1B).copy(alpha = 0.88f)
        hasBlurBackground -> Color.Black.copy(alpha = 0.22f)
        isDarkTheme -> Color(0xFF1B1B1B)
        else -> Color.White
    }
    val titleColor = if (useDarkUi) Color.White else Color(0xFF111113)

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
                            stringResource(R.string.theme),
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
                                color = if (useDarkUi) Color(0xFF1B1B1B) else Color.White,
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
                // 1. Modo del Tema (Claro / Oscuro / Sistema)
                SettingsSection(title = stringResource(R.string.theme_mode_title)) {
                    val options = listOf(
                        Triple(1, stringResource(R.string.theme_light), SolarIcons.LightMode),
                        Triple(2, stringResource(R.string.theme_dark), SolarIcons.DarkMode),
                        Triple(0, stringResource(R.string.theme_auto), SolarIcons.BrightnessAuto)
                    )

                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = cardBg,
                        tonalElevation = 0.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            options.forEach { (mode, label, icon) ->
                                val isSelected = themeMode == mode
                                val tileBg = if (isSelected) {
                                    if (useDarkUi) Color.White else Color(0xFF141416)
                                } else {
                                    if (useDarkUi) Color(0xFF262626) else Color(0xFFF0F0F4)
                                }
                                val tileContent = if (isSelected) {
                                    if (useDarkUi) Color.Black else Color.White
                                } else {
                                    if (useDarkUi) Color(0xFF9E9E9E) else Color(0xFF6E6E73)
                                }
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .bounceClick()
                                        .clickable {
                                            settingsManager.themeMode = mode
                                            onThemeModeChanged(mode)
                                        },
                                    shape = RoundedCornerShape(14.dp),
                                    color = tileBg
                                ) {
                                    Column(
                                        modifier = Modifier.padding(vertical = 14.dp, horizontal = 6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = tileContent,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(modifier = Modifier.height(6.dp))
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = tileContent,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 2. Modo AMOLED (Negro Puro) + Dynamic Cover Accent
                var useDynamicCoverAccent by remember { mutableStateOf(settingsManager.useDynamicCoverAccent) }
                SettingsSection(title = stringResource(R.string.amoled_pitch_black)) {
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.amoled_pitch_black),
                        supportingText = stringResource(R.string.amoled_pitch_black_desc),
                        icon = SolarIcons.DarkMode,
                        position = SectionPosition.FIRST,
                        trailingContent = {
                            BouncySwitch(
                                checked = useAmoledPitchBlack,
                                onCheckedChange = {
                                    settingsManager.useAmoledPitchBlack = it
                                    onAmoledChanged(it)
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (useAmoledPitchBlack) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.dynamic_cover_accent_title),
                        supportingText = stringResource(R.string.dynamic_cover_accent_desc),
                        icon = SolarIcons.Sparkles,
                        position = SectionPosition.LAST,
                        trailingContent = {
                            BouncySwitch(
                                checked = useDynamicCoverAccent,
                                onCheckedChange = {
                                    useDynamicCoverAccent = it
                                    settingsManager.useDynamicCoverAccent = it
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (useDynamicCoverAccent) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 3. Colores personalizados (Custom Colors)
                SettingsSection(title = stringResource(R.string.color_palette)) {
                    val position = if (useCustomColors) SectionPosition.FIRST else SectionPosition.SINGLE
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.use_custom_colors),
                        supportingText = stringResource(R.string.use_custom_colors_desc),
                        icon = SolarIcons.Palette,
                        position = position,
                        trailingContent = {
                            BouncySwitch(
                                checked = useCustomColors,
                                onCheckedChange = {
                                    settingsManager.useCustomColors = it
                                    onCustomColorsChanged(it)
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (useCustomColors) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    AnimatedVisibility(
                        visible = useCustomColors,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 1.dp)
                                .clip(RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp, topStart = 4.dp, topEnd = 4.dp)),
                            shape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp, topStart = 4.dp, topEnd = 4.dp),
                            color = if (hasBlurBackground) (if (isDarkTheme) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.22f)) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            tonalElevation = if (hasBlurBackground) 0.dp else 1.dp
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly
                                ) {
                                    val palettes = listOf(
                                        0 to Color(0xFF6650a4),
                                        1 to Color(0xFFB04B38),
                                        2 to Color(0xFF386B52),
                                        3 to Color(0xFF2E6580),
                                        4 to Color(0xFF6E568F),
                                        5 to Color(0xFF7F5700),
                                        6 to (if (isDarkTheme) Color(0xFF1E1E22) else Color(0xFF141316))
                                    )
                                    palettes.forEach { (index, color) ->
                                        val isSelected = customColorPalette == index
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CircleShape)
                                                .bounceClick()
                                                .clickable {
                                                    settingsManager.customColorPalette = index
                                                    onColorPaletteChanged(index)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Surface(
                                                shape = CircleShape,
                                                color = color,
                                                modifier = Modifier.fillMaxSize(),
                                                border = if (isSelected) BorderStroke(
                                                    3.dp,
                                                    if (hasBlurBackground) Color.White else MaterialTheme.colorScheme.onSurface
                                                ) else if (index == 6) BorderStroke(
                                                    1.5.dp,
                                                    if (hasBlurBackground) Color.White.copy(alpha = 0.45f)
                                                    else (if (isDarkTheme) Color.White.copy(alpha = 0.35f) else Color.Black.copy(alpha = 0.20f))
                                                ) else null
                                            ) {
                                                if (isSelected) {
                                                    Box(
                                                        contentAlignment = Alignment.Center,
                                                        modifier = Modifier.fillMaxSize()
                                                    ) {
                                                        Icon(
                                                            SolarIcons.Brush,
                                                            contentDescription = null,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(20.dp)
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

                Spacer(modifier = Modifier.height(16.dp))

                // 4. Efecto Blur (Desenfoque)
                SettingsSection(title = stringResource(R.string.blur)) {
                    val masterPosition = if (isBlurEnabled) SectionPosition.FIRST else SectionPosition.SINGLE
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.enable_blur),
                        supportingText = stringResource(R.string.enable_blur_desc),
                        icon = SolarIcons.Blur,
                        position = masterPosition,
                        trailingContent = {
                            BouncySwitch(
                                checked = isBlurEnabled,
                                onCheckedChange = {
                                    isBlurEnabled = it
                                    settingsManager.isBlurEnabled = it
                                    if (it) {
                                        settingsManager.isBlurCinematicMode = true
                                        settingsManager.isBlurControlsEnabled = true
                                    }
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (isBlurEnabled) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    AnimatedVisibility(
                        visible = isBlurEnabled,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Column {
                            SettingsPreferenceItem(
                                headlineText = stringResource(R.string.blur_dark_mode),
                                supportingText = stringResource(R.string.blur_dark_mode_desc),
                                icon = SolarIcons.DarkMode,
                                position = SectionPosition.MIDDLE,
                                trailingContent = {
                                    BouncySwitch(
                                        checked = isBlurDarkMode,
                                        onCheckedChange = {
                                            isBlurDarkMode = it
                                            settingsManager.isBlurDarkMode = it
                                            if (!it && !isBlurLightMode) {
                                                isBlurEnabled = false
                                                settingsManager.isBlurEnabled = false
                                            }
                                        },
                                        thumbContent = {
                                            Icon(
                                                imageVector = if (isBlurDarkMode) SolarIcons.Check else SolarIcons.Close,
                                                contentDescription = null,
                                                modifier = Modifier.size(SwitchDefaults.IconSize)
                                            )
                                        }
                                    )
                                }
                            )

                            SettingsPreferenceItem(
                                headlineText = stringResource(R.string.blur_light_mode),
                                supportingText = stringResource(R.string.blur_light_mode_desc),
                                icon = SolarIcons.LightMode,
                                position = SectionPosition.LAST,
                                trailingContent = {
                                    BouncySwitch(
                                        checked = isBlurLightMode,
                                        onCheckedChange = {
                                            isBlurLightMode = it
                                            settingsManager.isBlurLightMode = it
                                            if (!it && !isBlurDarkMode) {
                                                isBlurEnabled = false
                                                settingsManager.isBlurEnabled = false
                                            }
                                        },
                                        thumbContent = {
                                            Icon(
                                                imageVector = if (isBlurLightMode) SolarIcons.Check else SolarIcons.Close,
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

                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

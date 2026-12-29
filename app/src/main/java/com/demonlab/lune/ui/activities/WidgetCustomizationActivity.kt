package com.demonlab.lune.ui.activities

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.demonlab.lune.R
import com.demonlab.lune.tools.LuneArtCardWidgetProvider
import com.demonlab.lune.tools.LunePillWidgetProvider
import com.demonlab.lune.tools.LuneVinylWidgetProvider
import com.demonlab.lune.tools.LuneWidgetProvider
import com.demonlab.lune.tools.MusicService
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.tools.WidgetVariant
import com.demonlab.lune.ui.components.AppBlurBackdrop
import com.demonlab.lune.ui.components.BouncySwitch
import com.demonlab.lune.ui.icons.SolarIcons
import com.demonlab.lune.ui.theme.LuneTheme
import com.demonlab.lune.ui.utils.bounceClick

class WidgetCustomizationActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsManager = SettingsManager.getInstance(this)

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
                WidgetCustomizationScreen(
                    onBack = { finish() },
                    settingsManager = settingsManager
                )
            }
        }
    }
}

private val DarkBgSwatches = listOf(
    0xFF000000.toInt(),
    0xFF141418.toInt(),
    0xFF1C1C24.toInt(),
    0xFF0F172A.toInt(),
    0xFF14211D.toInt(),
    0xFF231319.toInt(),
    0xFF1E1729.toInt(),
    0xFF241D15.toInt()
)

private val LightBgSwatches = listOf(
    0xFFFFFFFF.toInt(),
    0xFFF4F4F8.toInt(),
    0xFFEAECEF.toInt(),
    0xFFEBF3FF.toInt(),
    0xFFECF8F2.toInt(),
    0xFFFDF0F3.toInt(),
    0xFFF4EEFF.toInt(),
    0xFFFBF5EA.toInt()
)

private val AccentSwatches = listOf(
    0xFFFFFFFF.toInt(),
    0xFF93C5FD.toInt(),
    0xFF6EE7B7.toInt(),
    0xFFC4B5FD.toInt(),
    0xFFFDA4AF.toInt(),
    0xFFFCD34D.toInt(),
    0xFF67E8F9.toInt(),
    0xFFFB7185.toInt()
)

@OptIn(ExperimentalMaterial3Api::class)
@Suppress("DEPRECATION")
@Composable
fun WidgetCustomizationScreen(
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
    val hasBlurBackground = settingsManager.isBlurEnabled && ((isDarkTheme && settingsManager.isBlurDarkMode) || (!isDarkTheme && settingsManager.isBlurLightMode))

    // Widget preview variant selector (0 = Classic, 1 = Pill, 2 = Art Card, 3 = Vinyl)
    var selectedVariantIndex by remember { mutableIntStateOf(0) }
    val selectedVariant = when (selectedVariantIndex) {
        1 -> WidgetVariant.PILL
        2 -> WidgetVariant.ART_CARD
        3 -> WidgetVariant.VINYL
        else -> WidgetVariant.CLASSIC
    }

    // All deep widget settings state
    var bgMode by remember { mutableIntStateOf(settingsManager.widgetBackgroundMode) }
    var darkBgColor by remember { mutableIntStateOf(settingsManager.widgetDarkBackgroundColor) }
    var lightBgColor by remember { mutableIntStateOf(settingsManager.widgetLightBackgroundColor) }
    var bgBlur by remember { mutableIntStateOf(settingsManager.widgetBackgroundBlur) }
    var bgDarkness by remember { mutableFloatStateOf(settingsManager.widgetBackgroundDarkness) }
    var bgOpacity by remember { mutableFloatStateOf(settingsManager.widgetBackgroundOpacity) }
    var cornerRadius by remember { mutableIntStateOf(settingsManager.widgetCornerRadius) }
    var showBorder by remember { mutableStateOf(settingsManager.widgetShowBorder) }

    var coverStyle by remember { mutableIntStateOf(settingsManager.widgetCoverStyle) }
    var coverCornerRadius by remember { mutableIntStateOf(settingsManager.widgetCoverCornerRadius) }

    var accentMode by remember { mutableIntStateOf(settingsManager.widgetAccentMode) }
    var customAccentColor by remember { mutableIntStateOf(settingsManager.widgetCustomAccentColor) }

    var showProgress by remember { mutableStateOf(settingsManager.widgetShowProgress) }
    var showFavorite by remember { mutableStateOf(settingsManager.widgetShowFavorite) }
    var playButtonStyle by remember { mutableIntStateOf(settingsManager.widgetPlayButtonStyle) }
    var textScale by remember { mutableIntStateOf(settingsManager.widgetTextScale) }
    var textAlignment by remember { mutableIntStateOf(settingsManager.widgetTextAlignment) }

    var previewIsNight by remember {
        mutableStateOf(
            (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        )
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    fun notifyWidgetUpdate() {
        try {
            val serviceIntent = Intent(context, MusicService::class.java).apply {
                action = MusicService.ACTION_UPDATE_WIDGET
            }
            context.startService(serviceIntent)
        } catch (_: Exception) {}

        val broadcastIntent = Intent("com.demonlab.lune.WIDGET_UPDATE").apply {
            `package` = context.packageName
        }
        context.sendBroadcast(broadcastIntent)
    }

    fun pinSelectedWidget(variant: WidgetVariant) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            if (appWidgetManager.isRequestPinAppWidgetSupported) {
                val cls = when (variant) {
                    WidgetVariant.PILL -> LunePillWidgetProvider::class.java
                    WidgetVariant.ART_CARD -> LuneArtCardWidgetProvider::class.java
                    WidgetVariant.VINYL -> LuneVinylWidgetProvider::class.java
                    WidgetVariant.CLASSIC -> LuneWidgetProvider::class.java
                }
                appWidgetManager.requestPinAppWidget(ComponentName(context, cls), null, null)
                return
            }
        }
        Toast.makeText(context, context.getString(R.string.widget_pin_unsupported), Toast.LENGTH_LONG).show()
    }

    val useDarkUi = isDarkTheme || hasBlurBackground
    val screenBg = when {
        hasBlurBackground && currentSong != null -> Color.Transparent
        isDarkTheme && settingsManager.useAmoledPitchBlack -> Color.Black
        isDarkTheme -> Color(0xFF0A0A0A)
        else -> Color(0xFFF3F3F5)
    }
    val cardContainerBg = when {
        hasBlurBackground && isDarkTheme -> Color(0xFF1B1B1B).copy(alpha = 0.88f)
        hasBlurBackground -> Color.Black.copy(alpha = 0.22f)
        isDarkTheme -> Color(0xFF1B1B1B)
        else -> Color.White
    }
    val dividerLineColor = if (useDarkUi) Color(0xFF262626) else Color(0xFFEAEAEF)
    val iconBoxBg = if (useDarkUi) Color(0xFF262626) else Color(0xFFF0F0F4)
    val iconBoxTint = if (useDarkUi) Color(0xFFEAEAEF) else Color(0xFF1C1C1E)
    val titleTextColor = if (useDarkUi) Color.White else Color(0xFF111113)
    val subtitleTextColor = if (useDarkUi) Color(0xFF8E8E93) else Color(0xFF6E6E73)
    val activePillBg = if (useDarkUi) Color.White else Color(0xFF141416)
    val activePillText = if (useDarkUi) Color(0xFF111113) else Color.White
    val inactivePillBg = if (useDarkUi) Color(0xFF262629) else Color(0xFFEFEFF4)
    val activeSliderColor = if (useDarkUi) Color.White else Color(0xFF141416)
    val inactiveSliderColor = if (useDarkUi) Color(0xFF2E2E32) else Color(0xFFDCDCE0)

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
                            stringResource(R.string.widget_customization),
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.headlineLarge,
                            color = titleTextColor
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
                                        tint = titleTextColor,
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
                        titleContentColor = titleTextColor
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
                // ================= LIVE WIDGET STUDIO PREVIEW =================
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    shape = RoundedCornerShape(22.dp),
                    color = cardContainerBg,
                    border = if (useDarkUi) BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)) else null
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        // Top bar: Light/Dark preview toggle + Add to Home Screen pin button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = inactivePillBg,
                                modifier = Modifier
                                    .bounceClick()
                                    .clickable { previewIsNight = !previewIsNight }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = if (previewIsNight) SolarIcons.DarkMode else SolarIcons.LightMode,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = titleTextColor
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = if (previewIsNight) stringResource(R.string.theme_dark) else stringResource(R.string.theme_light),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = titleTextColor
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = activePillBg,
                                modifier = Modifier
                                    .bounceClick()
                                    .clickable { pinSelectedWidget(selectedVariant) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = SolarIcons.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp),
                                        tint = activePillText
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                    Text(
                                        text = stringResource(R.string.widget_add_to_home),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = activePillText
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // 4 Widget Variant Selector Tabs
                        val variantLabels = listOf(
                            stringResource(R.string.widget_type_classic),
                            stringResource(R.string.widget_type_pill),
                            stringResource(R.string.widget_type_art_card),
                            stringResource(R.string.widget_type_vinyl)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(inactivePillBg)
                                .padding(3.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            variantLabels.forEachIndexed { idx, label ->
                                val selected = selectedVariantIndex == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(11.dp))
                                        .background(if (selected) activePillBg else Color.Transparent)
                                        .clickable { selectedVariantIndex = idx }
                                        .padding(vertical = 7.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) activePillText else subtitleTextColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Wallpaper-backed stage so Glass & Opacity settings preview accurately!
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(20.dp))
                                .background(
                                    Brush.linearGradient(
                                        colors = if (previewIsNight) {
                                            listOf(Color(0xFF1A1C2E), Color(0xFF2B1D38), Color(0xFF12232B))
                                        } else {
                                            listOf(Color(0xFFDDE7F7), Color(0xFFEBDFF5), Color(0xFFD8EFE9))
                                        }
                                    )
                                )
                                .padding(14.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            WidgetLivePreview(
                                variant = selectedVariant,
                                song = currentSong,
                                previewIsNight = previewIsNight,
                                bgMode = bgMode,
                                darkBgColor = darkBgColor,
                                lightBgColor = lightBgColor,
                                bgBlur = bgBlur,
                                bgDarkness = bgDarkness,
                                bgOpacity = bgOpacity,
                                cornerRadius = cornerRadius,
                                showBorder = showBorder,
                                coverStyle = coverStyle,
                                coverCornerRadius = coverCornerRadius,
                                accentMode = accentMode,
                                customAccentColor = customAccentColor,
                                showProgress = showProgress,
                                showFavorite = showFavorite,
                                playButtonStyle = playButtonStyle,
                                textScale = textScale,
                                textAlignment = textAlignment
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // ================= SECTION 1: BACKGROUND & GEOMETRY =================
                SettingsSection(title = stringResource(R.string.widget_background_section)) {
                    // Background Mode 4-segment card
                    WidgetSegmentedCard(
                        icon = SolarIcons.FormatColorFill,
                        title = stringResource(R.string.widget_bg_mode),
                        options = listOf(
                            stringResource(R.string.widget_bg_blur),
                            stringResource(R.string.widget_bg_gradient),
                            stringResource(R.string.widget_bg_glass),
                            stringResource(R.string.widget_bg_solid)
                        ),
                        selectedIndex = bgMode,
                        onSelect = {
                            bgMode = it
                            settingsManager.widgetBackgroundMode = it
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeBg = activePillBg,
                        activeText = activePillText,
                        inactiveBg = inactivePillBg,
                        dividerColor = dividerLineColor,
                        shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp),
                        showDivider = true
                    )

                    // Color swatches for Solid & Glass modes
                    AnimatedVisibility(
                        visible = bgMode == 2 || bgMode == 3,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        Column {
                            WidgetColorSwatchRow(
                                title = if (previewIsNight) stringResource(R.string.widget_dark_bg_color) else stringResource(R.string.widget_light_bg_color),
                                swatches = if (previewIsNight) DarkBgSwatches else LightBgSwatches,
                                selectedColor = if (previewIsNight) darkBgColor else lightBgColor,
                                onSelectColor = { colorInt ->
                                    if (previewIsNight) {
                                        darkBgColor = colorInt
                                        settingsManager.widgetDarkBackgroundColor = colorInt
                                    } else {
                                        lightBgColor = colorInt
                                        settingsManager.widgetLightBackgroundColor = colorInt
                                    }
                                    notifyWidgetUpdate()
                                },
                                cardBg = cardContainerBg,
                                titleColor = titleTextColor,
                                dividerColor = dividerLineColor,
                                useDarkUi = useDarkUi
                            )
                        }
                    }

                    // Opacity slider
                    WidgetSliderCard(
                        icon = SolarIcons.Opacity,
                        title = stringResource(R.string.widget_opacity),
                        subtitle = stringResource(R.string.widget_opacity_desc),
                        valueLabel = "${(bgOpacity * 100).toInt()}%",
                        value = bgOpacity,
                        valueRange = 0.15f..1.0f,
                        minLabel = "15%",
                        midLabel = "60%",
                        maxLabel = "100%",
                        onValueChange = {
                            bgOpacity = it
                            settingsManager.widgetBackgroundOpacity = it
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeSliderColor = activeSliderColor,
                        inactiveSliderColor = inactiveSliderColor,
                        dividerColor = dividerLineColor,
                        showDivider = true
                    )

                    // Blur slider (when Blur mode)
                    AnimatedVisibility(
                        visible = bgMode == 0,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        WidgetSliderCard(
                            icon = SolarIcons.Blur,
                            title = stringResource(R.string.widget_blur),
                            subtitle = stringResource(R.string.widget_blur_desc),
                            valueLabel = "$bgBlur%",
                            value = bgBlur.toFloat(),
                            valueRange = 5f..100f,
                            minLabel = "5%",
                            midLabel = "50%",
                            maxLabel = "100%",
                            onValueChange = {
                                bgBlur = it.toInt()
                                settingsManager.widgetBackgroundBlur = it.toInt()
                                notifyWidgetUpdate()
                            },
                            cardBg = cardContainerBg,
                            iconBg = iconBoxBg,
                            iconTint = iconBoxTint,
                            titleColor = titleTextColor,
                            subtitleColor = subtitleTextColor,
                            activeSliderColor = activeSliderColor,
                            inactiveSliderColor = inactiveSliderColor,
                            dividerColor = dividerLineColor,
                            showDivider = true
                        )
                    }

                    // Darkness slider (when Blur, Gradient, or Poster preview)
                    AnimatedVisibility(
                        visible = bgMode == 0 || bgMode == 1 || selectedVariant == WidgetVariant.ART_CARD,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        WidgetSliderCard(
                            icon = SolarIcons.Gradient,
                            title = stringResource(R.string.widget_darkness),
                            subtitle = stringResource(R.string.widget_darkness_desc),
                            valueLabel = "${(bgDarkness * 100).toInt()}%",
                            value = bgDarkness,
                            valueRange = 0.0f..0.90f,
                            minLabel = "0%",
                            midLabel = "45%",
                            maxLabel = "90%",
                            onValueChange = {
                                bgDarkness = it
                                settingsManager.widgetBackgroundDarkness = it
                                notifyWidgetUpdate()
                            },
                            cardBg = cardContainerBg,
                            iconBg = iconBoxBg,
                            iconTint = iconBoxTint,
                            titleColor = titleTextColor,
                            subtitleColor = subtitleTextColor,
                            activeSliderColor = activeSliderColor,
                            inactiveSliderColor = inactiveSliderColor,
                            dividerColor = dividerLineColor,
                            showDivider = true
                        )
                    }

                    // Outer corner radius slider
                    WidgetSliderCard(
                        icon = SolarIcons.Widgets,
                        title = stringResource(R.string.widget_corner_radius),
                        subtitle = stringResource(R.string.widget_corner_radius_desc),
                        valueLabel = "${cornerRadius}dp",
                        value = cornerRadius.toFloat(),
                        valueRange = 8f..36f,
                        minLabel = "8dp",
                        midLabel = "22dp",
                        maxLabel = "36dp",
                        onValueChange = {
                            cornerRadius = it.toInt()
                            settingsManager.widgetCornerRadius = it.toInt()
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeSliderColor = activeSliderColor,
                        inactiveSliderColor = inactiveSliderColor,
                        dividerColor = dividerLineColor,
                        showDivider = true
                    )

                    // Subtle glass border switch (LAST in section)
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.widget_show_border),
                        supportingText = stringResource(R.string.widget_show_border_desc),
                        icon = SolarIcons.CircleOutline,
                        position = SectionPosition.LAST,
                        trailingContent = {
                            BouncySwitch(
                                checked = showBorder,
                                onCheckedChange = {
                                    showBorder = it
                                    settingsManager.widgetShowBorder = it
                                    notifyWidgetUpdate()
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (showBorder) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                // ================= SECTION 2: COVER ART =================
                SettingsSection(title = stringResource(R.string.widget_cover_section)) {
                    WidgetSegmentedCard(
                        icon = SolarIcons.Album,
                        title = stringResource(R.string.widget_cover_style),
                        options = listOf(
                            stringResource(R.string.widget_cover_rounded),
                            stringResource(R.string.widget_cover_square),
                            stringResource(R.string.widget_cover_circle),
                            stringResource(R.string.widget_cover_vinyl)
                        ),
                        selectedIndex = coverStyle,
                        onSelect = {
                            coverStyle = it
                            settingsManager.widgetCoverStyle = it
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeBg = activePillBg,
                        activeText = activePillText,
                        inactiveBg = inactivePillBg,
                        dividerColor = dividerLineColor,
                        shape = if (coverStyle == 0) RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp) else RoundedCornerShape(22.dp),
                        showDivider = coverStyle == 0
                    )

                    AnimatedVisibility(
                        visible = coverStyle == 0,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        WidgetSliderCard(
                            icon = SolarIcons.Image,
                            title = stringResource(R.string.widget_cover_radius),
                            subtitle = stringResource(R.string.widget_cover_radius_desc),
                            valueLabel = "${coverCornerRadius}dp",
                            value = coverCornerRadius.toFloat(),
                            valueRange = 4f..24f,
                            minLabel = "4dp",
                            midLabel = "14dp",
                            maxLabel = "24dp",
                            onValueChange = {
                                coverCornerRadius = it.toInt()
                                settingsManager.widgetCoverCornerRadius = it.toInt()
                                notifyWidgetUpdate()
                            },
                            cardBg = cardContainerBg,
                            iconBg = iconBoxBg,
                            iconTint = iconBoxTint,
                            titleColor = titleTextColor,
                            subtitleColor = subtitleTextColor,
                            activeSliderColor = activeSliderColor,
                            inactiveSliderColor = inactiveSliderColor,
                            dividerColor = dividerLineColor,
                            shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                            showDivider = false
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // ================= SECTION 3: ACCENT COLORS =================
                SettingsSection(title = stringResource(R.string.widget_accent_section)) {
                    WidgetSegmentedCard(
                        icon = SolarIcons.Palette,
                        title = stringResource(R.string.widget_accent_mode),
                        options = listOf(
                            stringResource(R.string.widget_accent_dynamic),
                            stringResource(R.string.widget_accent_mono),
                            stringResource(R.string.widget_accent_custom)
                        ),
                        selectedIndex = accentMode,
                        onSelect = {
                            accentMode = it
                            settingsManager.widgetAccentMode = it
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeBg = activePillBg,
                        activeText = activePillText,
                        inactiveBg = inactivePillBg,
                        dividerColor = dividerLineColor,
                        shape = if (accentMode == 2) RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp) else RoundedCornerShape(22.dp),
                        showDivider = accentMode == 2
                    )

                    AnimatedVisibility(
                        visible = accentMode == 2,
                        enter = expandVertically(),
                        exit = shrinkVertically()
                    ) {
                        WidgetColorSwatchRow(
                            title = stringResource(R.string.widget_accent_custom),
                            swatches = AccentSwatches,
                            selectedColor = customAccentColor,
                            onSelectColor = { colorInt ->
                                customAccentColor = colorInt
                                settingsManager.widgetCustomAccentColor = colorInt
                                notifyWidgetUpdate()
                            },
                            cardBg = cardContainerBg,
                            titleColor = titleTextColor,
                            dividerColor = dividerLineColor,
                            useDarkUi = useDarkUi,
                            shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                            showDivider = false
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // ================= SECTION 4: ELEMENTS & CONTROLS =================
                SettingsSection(title = stringResource(R.string.widget_controls_section)) {
                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.widget_show_progress),
                        supportingText = stringResource(R.string.widget_show_progress_desc),
                        icon = SolarIcons.EqualizerSquare,
                        position = SectionPosition.FIRST,
                        trailingContent = {
                            BouncySwitch(
                                checked = showProgress,
                                onCheckedChange = {
                                    showProgress = it
                                    settingsManager.widgetShowProgress = it
                                    notifyWidgetUpdate()
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (showProgress) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    SettingsPreferenceItem(
                        headlineText = stringResource(R.string.widget_show_favorite),
                        supportingText = stringResource(R.string.widget_show_favorite_desc),
                        icon = SolarIcons.HeartBorder,
                        position = SectionPosition.MIDDLE,
                        trailingContent = {
                            BouncySwitch(
                                checked = showFavorite,
                                onCheckedChange = {
                                    showFavorite = it
                                    settingsManager.widgetShowFavorite = it
                                    notifyWidgetUpdate()
                                },
                                thumbContent = {
                                    Icon(
                                        imageVector = if (showFavorite) SolarIcons.Check else SolarIcons.Close,
                                        contentDescription = null,
                                        modifier = Modifier.size(SwitchDefaults.IconSize)
                                    )
                                }
                            )
                        }
                    )

                    WidgetSegmentedCard(
                        icon = SolarIcons.PlayCircle,
                        title = stringResource(R.string.widget_play_style),
                        options = listOf(
                            stringResource(R.string.widget_play_minimal),
                            stringResource(R.string.widget_play_filled),
                            stringResource(R.string.widget_play_glass)
                        ),
                        selectedIndex = playButtonStyle,
                        onSelect = {
                            playButtonStyle = it
                            settingsManager.widgetPlayButtonStyle = it
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeBg = activePillBg,
                        activeText = activePillText,
                        inactiveBg = inactivePillBg,
                        dividerColor = dividerLineColor,
                        shape = RoundedCornerShape(0.dp),
                        showDivider = true
                    )

                    WidgetSegmentedCard(
                        icon = SolarIcons.TextFields,
                        title = stringResource(R.string.widget_text_scale),
                        options = listOf(
                            stringResource(R.string.widget_text_compact),
                            stringResource(R.string.widget_text_standard),
                            stringResource(R.string.widget_text_large)
                        ),
                        selectedIndex = textScale,
                        onSelect = {
                            textScale = it
                            settingsManager.widgetTextScale = it
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeBg = activePillBg,
                        activeText = activePillText,
                        inactiveBg = inactivePillBg,
                        dividerColor = dividerLineColor,
                        shape = RoundedCornerShape(0.dp),
                        showDivider = true
                    )

                    WidgetSegmentedCard(
                        icon = SolarIcons.AlignCenter,
                        title = stringResource(R.string.widget_text_align),
                        options = listOf(
                            stringResource(R.string.widget_align_center),
                            stringResource(R.string.widget_align_left)
                        ),
                        selectedIndex = textAlignment,
                        onSelect = {
                            textAlignment = it
                            settingsManager.widgetTextAlignment = it
                            notifyWidgetUpdate()
                        },
                        cardBg = cardContainerBg,
                        iconBg = iconBoxBg,
                        iconTint = iconBoxTint,
                        titleColor = titleTextColor,
                        subtitleColor = subtitleTextColor,
                        activeBg = activePillBg,
                        activeText = activePillText,
                        inactiveBg = inactivePillBg,
                        dividerColor = dividerLineColor,
                        shape = RoundedCornerShape(bottomStart = 22.dp, bottomEnd = 22.dp),
                        showDivider = false
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Reset all widget settings button
                Surface(
                    onClick = {
                        settingsManager.resetWidgetSettings()
                        bgMode = settingsManager.widgetBackgroundMode
                        darkBgColor = settingsManager.widgetDarkBackgroundColor
                        lightBgColor = settingsManager.widgetLightBackgroundColor
                        bgBlur = settingsManager.widgetBackgroundBlur
                        bgDarkness = settingsManager.widgetBackgroundDarkness
                        bgOpacity = settingsManager.widgetBackgroundOpacity
                        cornerRadius = settingsManager.widgetCornerRadius
                        showBorder = settingsManager.widgetShowBorder
                        coverStyle = settingsManager.widgetCoverStyle
                        coverCornerRadius = settingsManager.widgetCoverCornerRadius
                        accentMode = settingsManager.widgetAccentMode
                        customAccentColor = settingsManager.widgetCustomAccentColor
                        showProgress = settingsManager.widgetShowProgress
                        showFavorite = settingsManager.widgetShowFavorite
                        playButtonStyle = settingsManager.widgetPlayButtonStyle
                        textScale = settingsManager.widgetTextScale
                        textAlignment = settingsManager.widgetTextAlignment
                        notifyWidgetUpdate()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .bounceClick(),
                    shape = RoundedCornerShape(18.dp),
                    color = cardContainerBg,
                    border = if (useDarkUi) BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)) else null
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 15.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = SolarIcons.Refresh,
                            contentDescription = null,
                            tint = subtitleTextColor,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.widget_reset),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = titleTextColor
                        )
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun WidgetLivePreview(
    variant: WidgetVariant,
    song: Song?,
    previewIsNight: Boolean,
    bgMode: Int,
    darkBgColor: Int,
    lightBgColor: Int,
    bgBlur: Int,
    bgDarkness: Float,
    bgOpacity: Float,
    cornerRadius: Int,
    showBorder: Boolean,
    coverStyle: Int,
    coverCornerRadius: Int,
    accentMode: Int,
    customAccentColor: Int,
    showProgress: Boolean,
    showFavorite: Boolean,
    playButtonStyle: Int,
    textScale: Int,
    textAlignment: Int
) {
    val baseSolidColor = if (previewIsNight) darkBgColor else lightBgColor
    val isLightSurface = when {
        variant == WidgetVariant.ART_CARD -> false
        bgMode == 2 || bgMode == 3 -> LuneWidgetProvider.isColorLight(baseSolidColor)
        else -> false
    }

    val primaryText = if (isLightSurface) Color(0xFF141416) else Color.White
    val secondaryText = if (isLightSurface) Color(0xFF606068) else Color(0xFFD4D4DC)
    val accentColor = when (accentMode) {
        1 -> primaryText
        2 -> Color(customAccentColor)
        else -> if (isLightSurface) Color(0xFF3B82F6) else Color(0xFF93C5FD)
    }
    val trackBg = if (isLightSurface) Color(0xFF141416).copy(alpha = 0.16f) else Color.White.copy(alpha = 0.24f)
    val scaleMult = when (textScale) {
        0 -> 0.88f
        2 -> 1.12f
        else -> 1.0f
    }
    val titleText = song?.title ?: "Midnight City"
    val artistText = song?.artist ?: "M83"
    val shape = if (variant == WidgetVariant.PILL) CircleShape else RoundedCornerShape(cornerRadius.dp)
    val borderStroke = if (showBorder) {
        BorderStroke(1.dp, if (isLightSurface) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.22f))
    } else null

    val previewModifier = when (variant) {
        WidgetVariant.PILL -> Modifier.fillMaxWidth().height(72.dp)
        WidgetVariant.ART_CARD -> Modifier.size(216.dp)
        WidgetVariant.VINYL -> Modifier.width(196.dp).height(206.dp)
        WidgetVariant.CLASSIC -> Modifier.fillMaxWidth().height(148.dp)
    }

    Surface(
        modifier = previewModifier,
        shape = shape,
        color = Color.Transparent,
        border = borderStroke,
        shadowElevation = 6.dp
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Background simulation matching LuneWidgetProvider
            if (variant == WidgetVariant.ART_CARD) {
                if (song != null) {
                    AsyncImage(
                        model = song.coverUrl ?: song.albumArtUri ?: song.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.linearGradient(listOf(Color(0xFF3A4E7A), Color(0xFF1F2235), Color(0xFF121218))))
                    )
                    Image(
                        painter = painterResource(R.drawable.mploc_logo_transparent),
                        contentDescription = null,
                        modifier = Modifier.size(92.dp).align(Alignment.Center).offset(y = (-24).dp)
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = (bgDarkness * 0.35f).coerceIn(0f, 0.45f)),
                                    Color.Black.copy(alpha = (0.30f + bgDarkness * 0.35f).coerceIn(0.25f, 0.7f)),
                                    Color.Black.copy(alpha = (0.76f + bgDarkness * 0.20f).coerceIn(0.76f, 0.96f))
                                )
                            )
                        )
                )
            } else {
                when (bgMode) {
                    1 -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color(0xFF39507A).copy(alpha = bgOpacity),
                                            Color(0xFF21263A).copy(alpha = bgOpacity),
                                            Color(0xFF101014).copy(alpha = bgOpacity)
                                        )
                                    )
                                )
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = bgDarkness * 0.45f * bgOpacity))
                        )
                    }
                    2 -> {
                        val glassAlpha = (bgOpacity * 0.62f).coerceIn(0.15f, 0.85f)
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(baseSolidColor).copy(alpha = glassAlpha))
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            Color.White.copy(alpha = if (isLightSurface) 0.28f else 0.14f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                    3 -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(baseSolidColor).copy(alpha = bgOpacity))
                        )
                    }
                    else -> {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color(0xFF141418).copy(alpha = bgOpacity))
                        )
                        if (song != null) {
                            AsyncImage(
                                model = song.coverUrl ?: song.albumArtUri ?: song.uri,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .blur((bgBlur * 0.35f).dp)
                            )
                        } else {
                            Image(
                                painter = painterResource(R.drawable.mploc_logo_default),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .blur((bgBlur * 0.35f).dp)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = (bgDarkness * 0.72f * bgOpacity).coerceIn(0f, 0.85f)))
                        )
                    }
                }
            }

            // Foreground layout per variant
            when (variant) {
                WidgetVariant.PILL -> {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PreviewCoverArt(
                            song = song,
                            size = 46.dp,
                            coverStyle = coverStyle,
                            cornerRadius = coverCornerRadius
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = titleText,
                                color = primaryText,
                                fontSize = (13.5f * scaleMult).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = artistText,
                                color = secondaryText,
                                fontSize = (11f * scaleMult).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (showProgress) {
                                Spacer(modifier = Modifier.height(4.dp))
                                PreviewProgressBar(progress = 0.58f, activeColor = accentColor, trackColor = trackBg, height = 3.5.dp)
                            }
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        if (showFavorite) {
                            Icon(
                                imageVector = SolarIcons.Heart,
                                contentDescription = null,
                                tint = accentColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                        }
                        Icon(SolarIcons.SkipPreviousBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        PreviewPlayButton(
                            size = 34.dp,
                            iconSize = 18.dp,
                            style = playButtonStyle,
                            accentColor = accentColor,
                            primaryText = primaryText,
                            isLightSurface = isLightSurface
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(SolarIcons.SkipNextBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(20.dp))
                    }
                }

                WidgetVariant.ART_CARD -> {
                    if (showFavorite) {
                        Icon(
                            imageVector = SolarIcons.Heart,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(12.dp)
                                .size(22.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalAlignment = if (textAlignment == 1) Alignment.Start else Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = titleText,
                            color = Color.White,
                            fontSize = (16f * scaleMult).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = if (textAlignment == 1) TextAlign.Start else TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = artistText,
                            color = Color(0xFFE0E0E8),
                            fontSize = (12f * scaleMult).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = if (textAlignment == 1) TextAlign.Start else TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (showProgress) {
                            Spacer(modifier = Modifier.height(8.dp))
                            PreviewProgressBar(progress = 0.62f, activeColor = accentColor, trackColor = Color.White.copy(alpha = 0.25f), height = 4.dp)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(SolarIcons.SkipPreviousBold, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                            Spacer(modifier = Modifier.width(14.dp))
                            PreviewPlayButton(
                                size = 38.dp,
                                iconSize = 20.dp,
                                style = playButtonStyle,
                                accentColor = accentColor,
                                primaryText = Color.White,
                                isLightSurface = false
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Icon(SolarIcons.SkipNextBold, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                    }
                }

                WidgetVariant.VINYL -> {
                    if (showFavorite) {
                        Icon(
                            imageVector = SolarIcons.Heart,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                                .size(18.dp)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        PreviewCoverArt(
                            song = song,
                            size = 86.dp,
                            coverStyle = 3,
                            cornerRadius = coverCornerRadius
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = titleText,
                            color = primaryText,
                            fontSize = (13f * scaleMult).sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = artistText,
                            color = secondaryText,
                            fontSize = (10.5f * scaleMult).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (showProgress) {
                            Spacer(modifier = Modifier.height(5.dp))
                            PreviewProgressBar(
                                progress = 0.55f,
                                activeColor = accentColor,
                                trackColor = trackBg,
                                height = 3.5.dp,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(SolarIcons.SkipPreviousBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(20.dp))
                            PreviewPlayButton(
                                size = 32.dp,
                                iconSize = 17.dp,
                                style = playButtonStyle,
                                accentColor = accentColor,
                                primaryText = primaryText,
                                isLightSurface = isLightSurface
                            )
                            Icon(SolarIcons.SkipNextBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(20.dp))
                        }
                    }
                }

                WidgetVariant.CLASSIC -> {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PreviewCoverArt(
                            song = song,
                            size = 108.dp,
                            coverStyle = coverStyle,
                            cornerRadius = coverCornerRadius
                        )
                        Spacer(modifier = Modifier.width(14.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = if (textAlignment == 1) Alignment.Start else Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = titleText,
                                color = primaryText,
                                fontSize = (16f * scaleMult).sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = if (textAlignment == 1) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                text = artistText,
                                color = secondaryText,
                                fontSize = (12.5f * scaleMult).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = if (textAlignment == 1) TextAlign.Start else TextAlign.Center,
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (showProgress) {
                                Spacer(modifier = Modifier.height(8.dp))
                                PreviewProgressBar(progress = 0.62f, activeColor = accentColor, trackColor = trackBg, height = 4.dp)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = if (textAlignment == 1) Arrangement.Start else Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(SolarIcons.SkipPreviousBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(24.dp))
                                Spacer(modifier = Modifier.width(10.dp))
                                PreviewPlayButton(
                                    size = 38.dp,
                                    iconSize = 20.dp,
                                    style = playButtonStyle,
                                    accentColor = accentColor,
                                    primaryText = primaryText,
                                    isLightSurface = isLightSurface
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Icon(SolarIcons.SkipNextBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(24.dp))
                                if (showFavorite) {
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Icon(SolarIcons.Heart, contentDescription = null, tint = accentColor, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewCoverArt(
    song: Song?,
    size: Dp,
    coverStyle: Int,
    cornerRadius: Int
) {
    if (coverStyle == 3) {
        // Vinyl disc
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(Color(0xFF101014)),
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.fillMaxSize(0.92f).border(1.dp, Color.White.copy(alpha = 0.09f), CircleShape))
            Box(modifier = Modifier.fillMaxSize(0.84f).border(1.dp, Color.White.copy(alpha = 0.06f), CircleShape))
            Box(modifier = Modifier.fillMaxSize(0.75f).border(1.dp, Color.White.copy(alpha = 0.09f), CircleShape))
            Surface(
                shape = CircleShape,
                modifier = Modifier.fillMaxSize(0.54f),
                color = Color(0xFF141418),
                border = BorderStroke(1.5.dp, Color(0xFF28282E))
            ) {
                if (song != null) {
                    AsyncImage(
                        model = song.coverUrl ?: song.albumArtUri ?: song.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.mploc_logo_transparent),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize().padding(6.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF101014))
                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
            )
        }
    } else {
        val coverShape = when (coverStyle) {
            1 -> RoundedCornerShape(0.dp)
            2 -> CircleShape
            else -> RoundedCornerShape(cornerRadius.dp)
        }
        Surface(
            shape = coverShape,
            color = Color(0xFF141418),
            modifier = Modifier.size(size)
        ) {
            if (song != null) {
                AsyncImage(
                    model = song.coverUrl ?: song.albumArtUri ?: song.uri,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Image(
                    painter = painterResource(R.drawable.mploc_logo_transparent),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().padding(12.dp)
                )
            }
        }
    }
}

@Composable
private fun PreviewProgressBar(
    progress: Float,
    activeColor: Color,
    trackColor: Color,
    height: Dp,
    modifier: Modifier = Modifier
) {
    val barHeight = maxOf(height, 8.dp)
    androidx.compose.foundation.Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(barHeight)
    ) {
        val w = size.width
        val h = size.height
        val trackH = h * 0.42f
        val trackTop = (h - trackH) / 2f
        val trackR = trackH / 2f
        val thumbR = h * 0.34f
        val clamped = progress.coerceIn(0f, 1f)
        val thumbX = thumbR + (w - thumbR * 2f).coerceAtLeast(1f) * clamped
        val cy = h / 2f

        drawRoundRect(
            color = trackColor,
            topLeft = androidx.compose.ui.geometry.Offset(thumbR - trackR, trackTop),
            size = androidx.compose.ui.geometry.Size((w - thumbR * 2f + trackR * 2f).coerceAtLeast(0f), trackH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackR, trackR)
        )
        if (clamped > 0.002f) {
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(activeColor.copy(alpha = 0.80f), activeColor),
                    startX = thumbR - trackR,
                    endX = thumbX
                ),
                topLeft = androidx.compose.ui.geometry.Offset(thumbR - trackR, trackTop),
                size = androidx.compose.ui.geometry.Size((thumbX - (thumbR - trackR)).coerceAtLeast(0f), trackH),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(trackR, trackR)
            )
        }
        drawCircle(
            color = activeColor.copy(alpha = 0.32f),
            radius = h * 0.50f,
            center = androidx.compose.ui.geometry.Offset(thumbX, cy)
        )
        drawCircle(
            color = Color.White,
            radius = thumbR,
            center = androidx.compose.ui.geometry.Offset(thumbX, cy)
        )
    }
}

@Composable
private fun PreviewPlayButton(
    size: Dp,
    iconSize: Dp,
    style: Int,
    accentColor: Color,
    primaryText: Color,
    isLightSurface: Boolean
) {
    when (style) {
        1 -> {
            val iconTint = if (LuneWidgetProvider.isColorLight(accentColor.toArgb())) Color(0xFF141416) else Color.White
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(accentColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(SolarIcons.PlayBold, contentDescription = null, tint = iconTint, modifier = Modifier.size(iconSize))
            }
        }
        2 -> {
            val glassFill = if (isLightSurface) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.18f)
            val glassBorder = if (isLightSurface) Color.Black.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.30f)
            Box(
                modifier = Modifier
                    .size(size)
                    .clip(CircleShape)
                    .background(glassFill)
                    .border(1.dp, glassBorder, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(SolarIcons.PlayBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(iconSize))
            }
        }
        else -> {
            Box(modifier = Modifier.size(size), contentAlignment = Alignment.Center) {
                Icon(SolarIcons.PlayBold, contentDescription = null, tint = primaryText, modifier = Modifier.size(iconSize + 6.dp))
            }
        }
    }
}

@Composable
private fun WidgetSegmentedCard(
    icon: ImageVector,
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    cardBg: Color,
    iconBg: Color,
    iconTint: Color,
    titleColor: Color,
    subtitleColor: Color,
    activeBg: Color,
    activeText: Color,
    inactiveBg: Color,
    dividerColor: Color,
    shape: RoundedCornerShape = RoundedCornerShape(0.dp),
    showDivider: Boolean = true
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = cardBg,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = iconBg,
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
                        }
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(13.dp))
                        .background(inactiveBg)
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    options.forEachIndexed { idx, label ->
                        val selected = selectedIndex == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) activeBg else Color.Transparent)
                                .clickable { onSelect(idx) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) activeText else subtitleColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            if (showDivider) {
                HorizontalDivider(thickness = 0.8.dp, color = dividerColor)
            }
        }
    }
}

@Composable
private fun WidgetColorSwatchRow(
    title: String,
    swatches: List<Int>,
    selectedColor: Int,
    onSelectColor: (Int) -> Unit,
    cardBg: Color,
    titleColor: Color,
    dividerColor: Color,
    useDarkUi: Boolean,
    shape: RoundedCornerShape = RoundedCornerShape(0.dp),
    showDivider: Boolean = true
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = cardBg,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = titleColor
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    swatches.forEach { colorInt ->
                        val isSelected = selectedColor == colorInt
                        val swatchColor = Color(colorInt)
                        val checkTint = if (LuneWidgetProvider.isColorLight(colorInt)) Color(0xFF141416) else Color.White
                        val ringColor = if (isSelected) {
                            if (useDarkUi) Color.White else Color(0xFF141416)
                        } else {
                            if (useDarkUi) Color.White.copy(alpha = 0.2f) else Color.Black.copy(alpha = 0.14f)
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(swatchColor)
                                .border(width = if (isSelected) 2.5.dp else 1.dp, color = ringColor, shape = CircleShape)
                                .clickable { onSelectColor(colorInt) },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = SolarIcons.Check,
                                    contentDescription = null,
                                    tint = checkTint,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
            if (showDivider) {
                HorizontalDivider(thickness = 0.8.dp, color = dividerColor)
            }
        }
    }
}

@Composable
private fun WidgetSliderCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    minLabel: String,
    midLabel: String,
    maxLabel: String,
    onValueChange: (Float) -> Unit,
    cardBg: Color,
    iconBg: Color,
    iconTint: Color,
    titleColor: Color,
    subtitleColor: Color,
    activeSliderColor: Color,
    inactiveSliderColor: Color,
    dividerColor: Color,
    shape: RoundedCornerShape = RoundedCornerShape(0.dp),
    showDivider: Boolean = true
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        color = cardBg,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = iconBg,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.5.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = titleColor
                            )
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 16.sp),
                                color = subtitleColor
                            )
                        }
                    }
                    Text(
                        text = valueLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp),
                        fontWeight = FontWeight.Bold,
                        color = titleColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                Slider(
                    value = value.coerceIn(valueRange.start, valueRange.endInclusive),
                    onValueChange = onValueChange,
                    valueRange = valueRange,
                    modifier = Modifier.fillMaxWidth(),
                    colors = SliderDefaults.colors(
                        thumbColor = activeSliderColor,
                        activeTrackColor = activeSliderColor,
                        inactiveTrackColor = inactiveSliderColor,
                        activeTickColor = Color.Transparent,
                        inactiveTickColor = Color.Transparent
                    )
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(minLabel, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 1, softWrap = false)
                    Text(midLabel, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 1, softWrap = false)
                    Text(maxLabel, style = MaterialTheme.typography.bodySmall, color = subtitleColor, maxLines = 1, softWrap = false)
                }
            }
            if (showDivider) {
                HorizontalDivider(thickness = 0.8.dp, color = dividerColor)
            }
        }
    }
}

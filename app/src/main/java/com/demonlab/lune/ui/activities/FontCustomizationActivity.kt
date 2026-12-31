package com.demonlab.lune.ui.activities

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.demonlab.lune.R
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.ui.components.AppBlurBackdrop
import com.demonlab.lune.ui.icons.SolarIcons
import com.demonlab.lune.ui.theme.LuneTheme
import com.demonlab.lune.ui.theme.fontCaveat
import com.demonlab.lune.ui.theme.fontComfortaa
import com.demonlab.lune.ui.theme.fontInter
import com.demonlab.lune.ui.theme.fontJetBrainsMono
import com.demonlab.lune.ui.theme.fontLora
import com.demonlab.lune.ui.theme.fontManrope
import com.demonlab.lune.ui.theme.fontMontserrat
import com.demonlab.lune.ui.theme.fontNunito
import com.demonlab.lune.ui.theme.fontOswald
import com.demonlab.lune.ui.theme.fontPacifico
import com.demonlab.lune.ui.theme.fontPlayfair
import com.demonlab.lune.ui.theme.fontRubik
import com.demonlab.lune.ui.theme.fontRussoOne
import com.demonlab.lune.ui.theme.fontUbuntu
import com.demonlab.lune.ui.theme.quicksand
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.triggerLightVibration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt

class FontCustomizationActivity : ComponentActivity() {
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
                FontCustomizationScreen(
                    onBack = { finish() },
                    settingsManager = settingsManager
                )
            }
        }
    }
}

private data class FontWheelChoice(
    val id: String,
    val label: String,
    val category: String,
    val fontFamily: FontFamily,
    val customFileName: String = ""
)

private data class FontStudioPalette(
    val pageBg: Color,
    val cardBg: Color,
    val innerBg: Color,
    val border: Color,
    val activePillBg: Color,
    val activePillFg: Color,
    val centerFrameBg: Color,
    val centerFrameBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val chipBg: Color,
    val isBlurActive: Boolean
)

@Composable
private fun rememberFontStudioPalette(
    isDarkTheme: Boolean,
    isBlurActive: Boolean
): FontStudioPalette {
    val primary = MaterialTheme.colorScheme.primary
    return remember(isDarkTheme, isBlurActive, primary) {
        when {
            isBlurActive -> FontStudioPalette(
                pageBg = Color.Transparent,
                cardBg = if (isDarkTheme) Color.Black.copy(alpha = 0.34f) else Color.Black.copy(alpha = 0.24f),
                innerBg = Color.White.copy(alpha = 0.10f),
                border = Color.White.copy(alpha = 0.18f),
                activePillBg = Color.White,
                activePillFg = Color(0xFF0E0E11),
                centerFrameBg = Color.White.copy(alpha = 0.16f),
                centerFrameBorder = Color.White.copy(alpha = 0.38f),
                textPrimary = Color.White,
                textSecondary = Color.White.copy(alpha = 0.70f),
                accent = Color.White,
                chipBg = Color.White.copy(alpha = 0.13f),
                isBlurActive = true
            )
            isDarkTheme -> FontStudioPalette(
                pageBg = Color(0xFF000000),
                cardBg = Color(0xFF111114),
                innerBg = Color(0xFF19191E),
                border = Color.White.copy(alpha = 0.08f),
                activePillBg = Color.White,
                activePillFg = Color(0xFF0B0B0E),
                centerFrameBg = Color(0xFF1C1C22),
                centerFrameBorder = Color.White.copy(alpha = 0.26f),
                textPrimary = Color(0xFFF6F6F9),
                textSecondary = Color(0xFF9393A0),
                accent = Color.White,
                chipBg = Color(0xFF1B1B20),
                isBlurActive = false
            )
            else -> FontStudioPalette(
                pageBg = Color(0xFFFFFFFF),
                cardBg = Color(0xFFF4F5F8),
                innerBg = Color(0xFFE9EBF0),
                border = Color.Black.copy(alpha = 0.07f),
                activePillBg = Color(0xFF121215),
                activePillFg = Color.White,
                centerFrameBg = Color(0xFFFFFFFF),
                centerFrameBorder = Color.Black.copy(alpha = 0.14f),
                textPrimary = Color(0xFF121215),
                textSecondary = Color(0xFF6B6B76),
                accent = Color(0xFF121215),
                chipBg = Color(0xFFE9EBF0),
                isBlurActive = false
            )
        }
    }
}

@Composable
fun FontCustomizationScreen(
    onBack: () -> Unit,
    settingsManager: SettingsManager
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val vibrator = remember(context) { context.getSystemService(android.os.Vibrator::class.java) }
    val playbackManager = remember { PlaybackManager.getInstance(context) }
    val currentSong = playbackManager.currentSong

    val isDarkTheme = when (settingsManager.themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val hasBlurBackground = settingsManager.isBlurEnabled
    val isBlurActive = hasBlurBackground && currentSong != null
    val palette = rememberFontStudioPalette(isDarkTheme = isDarkTheme, isBlurActive = isBlurActive)

    var importedFonts by remember { mutableStateOf(settingsManager.getImportedFonts()) }
    var fontToDelete by remember { mutableStateOf<File?>(null) }

    val luneDefaultName = stringResource(R.string.font_default_lune)
    val systemDefaultName = stringResource(R.string.font_system_default)
    val sansSerifName = stringResource(R.string.font_sans_serif)
    val serifName = stringResource(R.string.font_serif)
    val monoName = stringResource(R.string.font_monospace)
    val cursiveName = stringResource(R.string.font_cursive)
    val customCategory = stringResource(R.string.font_custom_section)

    val allWheelFonts = remember(
        importedFonts,
        luneDefaultName,
        systemDefaultName,
        sansSerifName,
        serifName,
        monoName,
        cursiveName,
        customCategory
    ) {
        buildList {
            add(FontWheelChoice("quicksand", luneDefaultName, "Rounded", quicksand))
            add(FontWheelChoice("montserrat", "Montserrat", "Geometric", fontMontserrat))
            add(FontWheelChoice("inter", "Inter", "Clean UI", fontInter))
            add(FontWheelChoice("manrope", "Manrope", "Modern", fontManrope))
            add(FontWheelChoice("comfortaa", "Comfortaa", "Soft Rounded", fontComfortaa))
            add(FontWheelChoice("rubik", "Rubik", "Expressive", fontRubik))
            add(FontWheelChoice("nunito", "Nunito", "Friendly", fontNunito))
            add(FontWheelChoice("ubuntu", "Ubuntu", "Humanist", fontUbuntu))
            add(FontWheelChoice("oswald", "Oswald", "Condensed", fontOswald))
            add(FontWheelChoice("russo_one", "Russo One", "Futuristic", fontRussoOne))
            add(FontWheelChoice("playfair", "Playfair Display", "Editorial Serif", fontPlayfair))
            add(FontWheelChoice("lora", "Lora", "Elegant Serif", fontLora))
            add(FontWheelChoice("jetbrains_mono", "JetBrains Mono", "Monospace", fontJetBrainsMono))
            add(FontWheelChoice("caveat", "Caveat", "Handwritten", fontCaveat))
            add(FontWheelChoice("pacifico", "Pacifico", "Brush Script", fontPacifico))
            add(FontWheelChoice("system", systemDefaultName, "Android", FontFamily.Default))
            add(FontWheelChoice("sans_serif", sansSerifName, "Android", FontFamily.SansSerif))
            add(FontWheelChoice("serif", serifName, "Android", FontFamily.Serif))
            add(FontWheelChoice("monospace", monoName, "Android", FontFamily.Monospace))
            add(FontWheelChoice("cursive", cursiveName, "Android", FontFamily.Cursive))
            importedFonts.forEach { file ->
                add(
                    FontWheelChoice(
                        id = "custom",
                        label = file.nameWithoutExtension,
                        category = customCategory,
                        fontFamily = settingsManager.getFontFamilyForFile(file),
                        customFileName = file.name
                    )
                )
            }
        }
    }

    val currentChoice = remember(settingsManager.fontType, settingsManager.customFontFileName, allWheelFonts) {
        allWheelFonts.firstOrNull { choice ->
            if (choice.id == "custom") {
                settingsManager.fontType == "custom" && settingsManager.customFontFileName == choice.customFileName
            } else {
                settingsManager.fontType == choice.id
            }
        } ?: allWheelFonts.first()
    }

    val currentIndex = remember(currentChoice, allWheelFonts) {
        allWheelFonts.indexOfFirst {
            it.id == currentChoice.id && it.customFileName == currentChoice.customFileName
        }.coerceAtLeast(0)
    }

    val isModifiedFromDefault = settingsManager.fontType != "quicksand" ||
        abs(settingsManager.fontScale - 1.0f) > 0.005f

    val importFontLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                try {
                    val rawName = getFileNameFromUri(context, uri) ?: "font_${System.currentTimeMillis()}.ttf"
                    val safeName = File(rawName).name
                    val ext = safeName.substringAfterLast('.', "").lowercase()
                    val targetName = if (ext in listOf("ttf", "otf", "ttc")) safeName else "$safeName.ttf"

                    val tempFile = File(
                        context.cacheDir,
                        "temp_import_${System.currentTimeMillis()}.${if (ext.isNotEmpty()) ext else "ttf"}"
                    )
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        tempFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }

                    if (isValidFont(tempFile)) {
                        val destinationFile = File(settingsManager.getCustomFontsDir(), targetName)
                        tempFile.copyTo(destinationFile, overwrite = true)
                        tempFile.delete()

                        withContext(Dispatchers.Main) {
                            settingsManager.fontType = "custom"
                            settingsManager.customFontFileName = targetName
                            importedFonts = settingsManager.getImportedFonts()
                            Toast.makeText(context, context.getString(R.string.font_import_success), Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        tempFile.delete()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, context.getString(R.string.font_import_invalid), Toast.LENGTH_SHORT).show()
                        }
                    }
                } catch (_: Exception) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, context.getString(R.string.font_import_invalid), Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val launchFontPicker: () -> Unit = {
        importFontLauncher.launch(
            arrayOf(
                "font/*",
                "font/ttf",
                "font/otf",
                "application/x-font-ttf",
                "application/x-font-otf",
                "application/font-sfnt",
                "application/octet-stream",
                "*/*"
            )
        )
    }

    AppBlurBackdrop(
        hasBlurBackground = hasBlurBackground,
        isDarkTheme = isDarkTheme,
        currentSong = currentSong
    ) {
        Scaffold(
            containerColor = palette.pageBg,
            topBar = {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = onBack,
                        shape = CircleShape,
                        color = palette.cardBg,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier
                            .size(42.dp)
                            .bounceClick(0.92f)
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

                    Spacer(modifier = Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.font_customization),
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.3).sp,
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.font_count_badge, allWheelFonts.size),
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary
                        )
                    }

                    AnimatedVisibility(
                        visible = isModifiedFromDefault,
                        enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.88f),
                        exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.88f)
                    ) {
                        Surface(
                            onClick = {
                                settingsManager.fontType = "quicksand"
                                settingsManager.customFontFileName = ""
                                settingsManager.fontScale = 1.0f
                                if (settingsManager.isHapticVibrationEnabled) {
                                    vibrator?.triggerLightVibration()
                                }
                            },
                            shape = CircleShape,
                            color = palette.cardBg,
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.bounceClick(0.94f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = SolarIcons.Restart,
                                    contentDescription = stringResource(R.string.font_reset_all),
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = stringResource(R.string.font_reset_all),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .padding(innerPadding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // 1. Hero Typography Specimen Card
                ModernFontPreviewCard(
                    choice = currentChoice,
                    fontScale = settingsManager.fontScale,
                    currentSong = currentSong,
                    palette = palette
                )

                // 2. 3D Vertical Wheel Carousel
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.font_carousel_section),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Surface(
                            shape = CircleShape,
                            color = palette.chipBg,
                            border = BorderStroke(1.dp, palette.border)
                        ) {
                            Text(
                                text = "${currentIndex + 1} / ${allWheelFonts.size}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textSecondary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    FontWheelCarousel(
                        fonts = allWheelFonts,
                        selectedFontType = settingsManager.fontType,
                        selectedCustomFileName = settingsManager.customFontFileName,
                        palette = palette,
                        onFontCentered = { choice ->
                            if (settingsManager.fontType != choice.id ||
                                settingsManager.customFontFileName != choice.customFileName
                            ) {
                                settingsManager.fontType = choice.id
                                settingsManager.customFontFileName = choice.customFileName
                                if (settingsManager.isHapticVibrationEnabled) {
                                    vibrator?.triggerLightVibration()
                                }
                            }
                        }
                    )
                }

                // 3. Modern Font Size Card with Quick Presets + Slider
                ModernFontSizeCard(
                    fontScale = settingsManager.fontScale,
                    palette = palette,
                    onFontScaleChange = { newScale ->
                        if (abs(settingsManager.fontScale - newScale) > 0.001f) {
                            settingsManager.fontScale = newScale
                            if (settingsManager.isHapticVibrationEnabled) {
                                vibrator?.triggerLightVibration()
                            }
                        }
                    },
                    onResetScale = {
                        settingsManager.fontScale = 1.0f
                        if (settingsManager.isHapticVibrationEnabled) {
                            vibrator?.triggerLightVibration()
                        }
                    }
                )

                // 4. Custom Imported Fonts Card
                ModernCustomFontsSection(
                    importedFonts = importedFonts,
                    selectedFontType = settingsManager.fontType,
                    selectedCustomFileName = settingsManager.customFontFileName,
                    settingsManager = settingsManager,
                    palette = palette,
                    onImportClick = launchFontPicker,
                    onSelectFont = { file ->
                        settingsManager.fontType = "custom"
                        settingsManager.customFontFileName = file.name
                        if (settingsManager.isHapticVibrationEnabled) {
                            vibrator?.triggerLightVibration()
                        }
                    },
                    onDeleteClick = { file -> fontToDelete = file }
                )
            }
        }
    }

    if (fontToDelete != null) {
        val target = fontToDelete!!
        AlertDialog(
            onDismissRequest = { fontToDelete = null },
            containerColor = if (isDarkTheme) Color(0xFF16161A) else Color.White,
            titleContentColor = palette.textPrimary,
            textContentColor = palette.textSecondary,
            shape = RoundedCornerShape(24.dp),
            title = {
                Text(
                    text = stringResource(R.string.font_delete_confirm_title),
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.font_delete_confirm_message, target.nameWithoutExtension)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val deleted = settingsManager.deleteImportedFont(target.name)
                        if (deleted) {
                            importedFonts = settingsManager.getImportedFonts()
                            Toast.makeText(context, context.getString(R.string.font_deleted), Toast.LENGTH_SHORT).show()
                        }
                        fontToDelete = null
                    }
                ) {
                    Text(
                        stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { fontToDelete = null }) {
                    Text(stringResource(R.string.cancel), color = palette.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun ModernFontPreviewCard(
    choice: FontWheelChoice,
    fontScale: Float,
    currentSong: Song?,
    palette: FontStudioPalette
) {
    val scalePercent = (fontScale * 100).roundToInt()
    val previewTitle = currentSong?.title?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.font_preview_default_title)
    val previewArtist = currentSong?.artist?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.font_preview_default_artist)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top badge row: active font pill + category + scale pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = palette.activePillBg
                    ) {
                        Text(
                            text = choice.label,
                            fontFamily = choice.fontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.activePillFg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = palette.innerBg,
                        border = BorderStroke(1.dp, palette.border)
                    ) {
                        Text(
                            text = choice.category,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = CircleShape,
                    color = palette.innerBg,
                    border = BorderStroke(1.dp, palette.border)
                ) {
                    Text(
                        text = "$scalePercent%",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Mini-player specimen row with real artwork or stylized Aa monogram
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (currentSong != null) {
                    AsyncImage(
                        model = currentSong.coverUrl ?: currentSong.albumArtUri ?: currentSong.uri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.innerBg)
                    )
                } else {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = palette.innerBg,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.size(54.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = "Аа",
                                fontFamily = choice.fontFamily,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                color = palette.textPrimary
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = previewTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = previewArtist,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Live sentence sample
            Text(
                text = stringResource(R.string.font_preview_sample_text),
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 22.sp,
                color = palette.textPrimary.copy(alpha = 0.88f)
            )

            // Recessed Cyrillic + Latin + Numerals specimen bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = palette.innerBg,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Аа Бб Вв • Aa Bb Cc",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "0123456789",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = palette.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun FontWheelCarousel(
    fonts: List<FontWheelChoice>,
    selectedFontType: String,
    selectedCustomFileName: String,
    palette: FontStudioPalette,
    onFontCentered: (FontWheelChoice) -> Unit
) {
    if (fonts.isEmpty()) return

    val wheelHeight = 286.dp
    val itemHeight = 58.dp
    val verticalPad = (wheelHeight - itemHeight) / 2

    val currentSelectedIndex = remember(fonts, selectedFontType, selectedCustomFileName) {
        fonts.indexOfFirst { choice ->
            if (choice.id == "custom") {
                selectedFontType == "custom" && selectedCustomFileName == choice.customFileName
            } else {
                selectedFontType == choice.id
            }
        }.coerceAtLeast(0)
    }

    val wheelState = rememberLazyListState(initialFirstVisibleItemIndex = currentSelectedIndex)
    val snapFling = rememberSnapFlingBehavior(lazyListState = wheelState)
    val scope = rememberCoroutineScope()

    val centeredIndex by remember(fonts.size) {
        derivedStateOf {
            val layoutInfo = wheelState.layoutInfo
            val items = layoutInfo.visibleItemsInfo
            if (items.isEmpty()) {
                currentSelectedIndex
            } else {
                val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
                items.minByOrNull { item ->
                    abs((item.offset + item.size / 2) - viewportCenter)
                }?.index?.coerceIn(0, fonts.lastIndex) ?: currentSelectedIndex
            }
        }
    }

    var hasInitialized by remember { mutableStateOf(false) }
    LaunchedEffect(centeredIndex, fonts) {
        if (!hasInitialized) {
            hasInitialized = true
            return@LaunchedEffect
        }
        val centeredChoice = fonts.getOrNull(centeredIndex) ?: return@LaunchedEffect
        onFontCentered(centeredChoice)
    }

    LaunchedEffect(currentSelectedIndex) {
        if (!wheelState.isScrollInProgress && centeredIndex != currentSelectedIndex) {
            wheelState.animateScrollToItem(currentSelectedIndex)
        }
    }

    val wheelNestedScroll = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset = available

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(wheelHeight)
                    .nestedScroll(wheelNestedScroll),
                contentAlignment = Alignment.Center
            ) {
                // Fixed center selection frame
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight),
                    shape = RoundedCornerShape(18.dp),
                    color = palette.centerFrameBg,
                    border = BorderStroke(1.2.dp, palette.centerFrameBorder)
                ) {}

                LazyColumn(
                    state = wheelState,
                    flingBehavior = snapFling,
                    contentPadding = PaddingValues(vertical = verticalPad),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = fonts,
                        key = { idx, item -> "${item.id}_${item.customFileName}_$idx" }
                    ) { index, choice ->
                        val isCenter = index == centeredIndex
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(itemHeight)
                                .graphicsLayer {
                                    val layoutInfo = wheelState.layoutInfo
                                    val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.index == index }
                                    val viewportHeight = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset)
                                        .coerceAtLeast(1)
                                    val halfViewport = viewportHeight / 2f
                                    val normDist = if (itemInfo != null) {
                                        val itemCenter = itemInfo.offset + itemInfo.size / 2f
                                        val viewportCenter = layoutInfo.viewportStartOffset + halfViewport
                                        ((itemCenter - viewportCenter) / halfViewport).coerceIn(-1.4f, 1.4f)
                                    } else {
                                        if (index < centeredIndex) -1.2f else 1.2f
                                    }
                                    val absDist = abs(normDist)
                                    val s = (1.03f - absDist * 0.22f).coerceIn(0.75f, 1.03f)
                                    scaleX = s
                                    scaleY = s
                                    alpha = (1f - absDist * 0.72f).coerceIn(0.18f, 1f)
                                    cameraDistance = 12f * this.density
                                    rotationX = (-normDist * 42f).coerceIn(-54f, 54f)
                                }
                                .clip(RoundedCornerShape(18.dp))
                                .clickable {
                                    scope.launch {
                                        wheelState.animateScrollToItem(index)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Subtle active center indicator dot
                                Box(
                                    modifier = Modifier
                                        .size(if (isCenter) 7.dp else 4.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isCenter) palette.accent else palette.textSecondary.copy(alpha = 0.28f)
                                        )
                                )

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = choice.label,
                                        fontFamily = choice.fontFamily,
                                        fontSize = if (isCenter) 18.sp else 16.sp,
                                        fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Medium,
                                        color = if (isCenter) palette.textPrimary else palette.textSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (isCenter) {
                                        Text(
                                            text = choice.category,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = palette.textSecondary,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (isCenter) palette.innerBg else Color.Transparent,
                                    border = if (isCenter) BorderStroke(1.dp, palette.border) else null
                                ) {
                                    Text(
                                        text = "Аа Bb",
                                        fontFamily = choice.fontFamily,
                                        fontSize = if (isCenter) 14.sp else 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isCenter) palette.textPrimary else palette.textSecondary.copy(alpha = 0.72f),
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Seamless edge gradient masks matching card surface
                if (!palette.isBlurActive) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .fillMaxWidth()
                            .height(58.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(palette.cardBg, palette.cardBg.copy(alpha = 0f))
                                )
                            )
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(58.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(palette.cardBg.copy(alpha = 0f), palette.cardBg)
                                )
                            )
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.font_carousel_hint, fonts.size),
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary
            )
        }
    }
}

@Composable
private fun ModernFontSizeCard(
    fontScale: Float,
    palette: FontStudioPalette,
    onFontScaleChange: (Float) -> Unit,
    onResetScale: () -> Unit
) {
    val percentage = (fontScale * 100).roundToInt()
    val presets = remember { listOf(0.85f, 1.00f, 1.15f, 1.30f) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = palette.cardBg,
        border = BorderStroke(1.dp, palette.border)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = palette.innerBg,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = SolarIcons.TextFormat,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.font_size),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = stringResource(R.string.font_preview_scale_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.textSecondary
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (percentage != 100) {
                        Surface(
                            onClick = onResetScale,
                            shape = CircleShape,
                            color = palette.innerBg,
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier
                                .size(32.dp)
                                .bounceClick(0.92f)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = SolarIcons.Restart,
                                    contentDescription = stringResource(R.string.font_size_reset),
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = CircleShape,
                        color = palette.activePillBg
                    ) {
                        Text(
                            text = "$percentage%",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.activePillFg,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            // Quick size presets segmented bar
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = palette.innerBg,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presets.forEach { preset ->
                        val isSelected = abs(fontScale - preset) < 0.025f
                        val bg by animateColorAsState(
                            targetValue = if (isSelected) palette.activePillBg else Color.Transparent,
                            animationSpec = tween(180),
                            label = "presetBg"
                        )
                        val fg by animateColorAsState(
                            targetValue = if (isSelected) palette.activePillFg else palette.textSecondary,
                            animationSpec = tween(180),
                            label = "presetFg"
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(bg)
                                .clickable { onFontScaleChange(preset) }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${(preset * 100).roundToInt()}%",
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = fg
                            )
                        }
                    }
                }
            }

            // Fine-tune slider
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "A",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary
                )
                Slider(
                    value = fontScale.coerceIn(0.80f, 1.30f),
                    onValueChange = { raw ->
                        val snapped = (raw * 20f).roundToInt() / 20f
                        onFontScaleChange(snapped.coerceIn(0.80f, 1.30f))
                    },
                    valueRange = 0.80f..1.30f,
                    steps = 9,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(
                        thumbColor = palette.accent,
                        activeTrackColor = palette.accent,
                        inactiveTrackColor = palette.innerBg,
                        activeTickColor = palette.activePillFg.copy(alpha = 0.45f),
                        inactiveTickColor = palette.textSecondary.copy(alpha = 0.35f)
                    )
                )
                Text(
                    text = "A",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
            }
        }
    }
}

@Composable
private fun ModernCustomFontsSection(
    importedFonts: List<File>,
    selectedFontType: String,
    selectedCustomFileName: String,
    settingsManager: SettingsManager,
    palette: FontStudioPalette,
    onImportClick: () -> Unit,
    onSelectFont: (File) -> Unit,
    onDeleteClick: (File) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Section header with integrated Import button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.font_custom_section),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = palette.textPrimary
            )

            Surface(
                onClick = onImportClick,
                shape = CircleShape,
                color = palette.activePillBg,
                modifier = Modifier.bounceClick(0.94f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = SolarIcons.Add,
                        contentDescription = null,
                        tint = palette.activePillFg,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = stringResource(R.string.font_import_short),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.activePillFg
                    )
                }
            }
        }

        if (importedFonts.isEmpty()) {
            Surface(
                onClick = onImportClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .bounceClick(0.98f),
                shape = RoundedCornerShape(24.dp),
                color = palette.cardBg,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = palette.innerBg,
                        border = BorderStroke(1.dp, palette.border),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = SolarIcons.Upload,
                                contentDescription = null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.font_import_button),
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = stringResource(R.string.font_import_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            }
        } else {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = palette.cardBg,
                border = BorderStroke(1.dp, palette.border)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    importedFonts.forEachIndexed { index, file ->
                        val isSelected = selectedFontType == "custom" && selectedCustomFileName == file.name
                        val fontFam = remember(file.name, file.lastModified()) {
                            settingsManager.getFontFamilyForFile(file)
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectFont(file) }
                                .padding(horizontal = 16.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(13.dp),
                                color = if (isSelected) palette.activePillBg else palette.innerBg,
                                border = if (isSelected) null else BorderStroke(1.dp, palette.border),
                                modifier = Modifier.size(42.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Aa",
                                        fontFamily = fontFam,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isSelected) palette.activePillFg else palette.textPrimary
                                    )
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = file.nameWithoutExtension,
                                    fontFamily = fontFam,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = palette.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = file.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.textSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (isSelected) {
                                Surface(
                                    shape = CircleShape,
                                    color = palette.activePillBg,
                                    modifier = Modifier.size(26.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = SolarIcons.Check,
                                            contentDescription = null,
                                            tint = palette.activePillFg,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                            }

                            Surface(
                                onClick = { onDeleteClick(file) },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
                                modifier = Modifier
                                    .size(34.dp)
                                    .bounceClick(0.92f)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = SolarIcons.Delete,
                                        contentDescription = stringResource(R.string.delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        if (index < importedFonts.lastIndex) {
                            HorizontalDivider(
                                color = palette.border,
                                modifier = Modifier.padding(horizontal = 16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun getFileNameFromUri(context: Context, uri: Uri): String? {
    var result: String? = null
    if (uri.scheme == "content") {
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIndex != -1 && cursor.moveToFirst()) {
                    result = cursor.getString(nameIndex)
                }
            }
        } catch (_: Exception) {}
    }
    if (result == null) {
        result = uri.path?.let { File(it).name }
    }
    return result
}

private fun isValidFont(file: File): Boolean {
    if (!file.exists() || file.length() < 12) return false
    return try {
        file.inputStream().use { input ->
            val header = ByteArray(4)
            if (input.read(header) != 4) return false
            val isTrueType = (header[0] == 0.toByte() && header[1] == 1.toByte() && header[2] == 0.toByte() && header[3] == 0.toByte()) ||
                (header[0] == 't'.code.toByte() && header[1] == 'r'.code.toByte() && header[2] == 'u'.code.toByte() && header[3] == 'e'.code.toByte())
            val isOpenType = header[0] == 'O'.code.toByte() && header[1] == 'T'.code.toByte() && header[2] == 'T'.code.toByte() && header[3] == 'O'.code.toByte()
            val isTtc = header[0] == 't'.code.toByte() && header[1] == 't'.code.toByte() && header[2] == 'c'.code.toByte() && header[3] == 'f'.code.toByte()
            val isWoff = header[0] == 'w'.code.toByte() && header[1] == 'O'.code.toByte() && header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()

            if (!isTrueType && !isOpenType && !isTtc && !isWoff) return false
        }
        val tf = Typeface.createFromFile(file)
        tf != null
    } catch (_: Exception) {
        false
    }
}

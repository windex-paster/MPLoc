package com.demonlab.lune.tools

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.SizeF
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.demonlab.lune.R
import com.demonlab.lune.ui.activities.Lune
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.math.max
import kotlin.math.min

enum class WidgetVariant {
    CLASSIC,
    PILL,
    ART_CARD,
    VINYL
}

open class BaseLuneWidgetProvider(private val variant: WidgetVariant) : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        val pendingResult = try { goAsync() } catch (_: Exception) { null }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                for (appWidgetId in appWidgetIds) {
                    LuneWidgetProvider.updateAppWidget(context, appWidgetManager, appWidgetId, variant)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                try {
                    pendingResult?.finish()
                } catch (_: Exception) {}
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == "com.demonlab.lune.WIDGET_UPDATE") {
            val pendingResult = try { goAsync() } catch (_: Exception) { null }
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val appWidgetManager = AppWidgetManager.getInstance(context)
                    val componentName = ComponentName(context, this@BaseLuneWidgetProvider::class.java)
                    val appWidgetIds = appWidgetManager.getAppWidgetIds(componentName)
                    if (appWidgetIds != null && appWidgetIds.isNotEmpty()) {
                        for (appWidgetId in appWidgetIds) {
                            LuneWidgetProvider.updateAppWidget(context, appWidgetManager, appWidgetId, variant)
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                } finally {
                    try {
                        pendingResult?.finish()
                    } catch (_: Exception) {}
                }
            }
        }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetId: Int,
        newOptions: android.os.Bundle
    ) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions)
        val pendingResult = try { goAsync() } catch (_: Exception) { null }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                LuneWidgetProvider.updateAppWidget(context, appWidgetManager, appWidgetId, variant)
            } catch (e: Exception) {
                e.printStackTrace()
            } finally {
                try {
                    pendingResult?.finish()
                } catch (_: Exception) {}
            }
        }
    }
}

class LunePillWidgetProvider : BaseLuneWidgetProvider(WidgetVariant.PILL)

class LuneArtCardWidgetProvider : BaseLuneWidgetProvider(WidgetVariant.ART_CARD)

class LuneVinylWidgetProvider : BaseLuneWidgetProvider(WidgetVariant.VINYL)

class LuneWidgetProvider : BaseLuneWidgetProvider(WidgetVariant.CLASSIC) {

    companion object {

        val ALL_PROVIDERS: List<Pair<Class<out AppWidgetProvider>, WidgetVariant>> = listOf(
            LuneWidgetProvider::class.java to WidgetVariant.CLASSIC,
            LunePillWidgetProvider::class.java to WidgetVariant.PILL,
            LuneArtCardWidgetProvider::class.java to WidgetVariant.ART_CARD,
            LuneVinylWidgetProvider::class.java to WidgetVariant.VINYL
        )

        fun hasAnyWidgets(context: Context): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            return ALL_PROVIDERS.any { (cls, _) ->
                val ids = manager.getAppWidgetIds(ComponentName(context, cls))
                ids != null && ids.isNotEmpty()
            }
        }

        fun updateAllWidgets(
            context: Context,
            song: Song?,
            isPlaying: Boolean,
            progress: Float,
            preloadedArt: Bitmap? = null
        ) {
            val appWidgetManager = AppWidgetManager.getInstance(context)
            val settingsManager = SettingsManager.getInstance(context)
            val art = preloadedArt ?: if (song != null) {
                runBlocking(Dispatchers.IO) { fetchAlbumArt(context, song) }
            } else null

            for ((cls, variant) in ALL_PROVIDERS) {
                val ids = appWidgetManager.getAppWidgetIds(ComponentName(context, cls))
                if (ids == null || ids.isEmpty()) continue
                for (id in ids) {
                    updateAppWidgetWithState(
                        context = context,
                        appWidgetManager = appWidgetManager,
                        appWidgetId = id,
                        variant = variant,
                        song = song,
                        isPlaying = isPlaying,
                        progress = progress,
                        art = art,
                        settingsManager = settingsManager
                    )
                }
            }
        }

        data class WidgetDimensions(
            val isSingleRow: Boolean,
            val isTwoColumns: Boolean,
            val isThreeColumns: Boolean
        )

        fun getWidgetDimensions(context: Context?, options: android.os.Bundle): WidgetDimensions {
            val colSpan = options.getInt("semAppWidgetColumnSpan", -1)
            val rowSpan = options.getInt("semAppWidgetRowSpan", -1)

            if (rowSpan > 0 && colSpan > 0) {
                return WidgetDimensions(
                    isSingleRow = rowSpan == 1,
                    isTwoColumns = colSpan <= 2,
                    isThreeColumns = colSpan == 3
                )
            }

            val isPortrait = context?.resources?.configuration?.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0)
            val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0)
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0)
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)

            val widthDp = if (isPortrait) {
                if (minW > 0) minW else maxW
            } else {
                if (maxW > 0) maxW else minW
            }.let { if (it > 0) it else 250 }

            val heightDp = if (isPortrait) {
                if (maxH > 0) maxH else minH
            } else {
                if (minH > 0) minH else maxH
            }.let { if (it > 0) it else 110 }

            val isSingleRow = heightDp < 95
            val isTwoColumns = widthDp < 170
            val isThreeColumns = widthDp in 170..245

            return WidgetDimensions(
                isSingleRow = isSingleRow,
                isTwoColumns = isTwoColumns,
                isThreeColumns = isThreeColumns
            )
        }

        fun getWidgetLayoutResId(context: Context, options: android.os.Bundle, variant: WidgetVariant = WidgetVariant.CLASSIC): Int {
            return when (variant) {
                WidgetVariant.PILL -> R.layout.lune_widget_pill_layout
                WidgetVariant.ART_CARD -> R.layout.lune_widget_art_card_layout
                WidgetVariant.VINYL -> R.layout.lune_widget_vinyl_layout
                WidgetVariant.CLASSIC -> {
                    val dims = getWidgetDimensions(context, options)
                    when {
                        !dims.isSingleRow && dims.isTwoColumns -> R.layout.lune_widget_layout_2x2
                        !dims.isSingleRow && dims.isThreeColumns -> R.layout.lune_widget_layout_2x3
                        else -> R.layout.lune_widget_layout
                    }
                }
            }
        }

        fun resolveWidgetDpSize(
            context: Context?,
            options: android.os.Bundle,
            variant: WidgetVariant
        ): Pair<Float, Float> {
            val isPortrait = context?.resources?.configuration?.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                @Suppress("DEPRECATION")
                val sizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    options.getParcelableArrayList(AppWidgetManager.OPTION_APPWIDGET_SIZES, SizeF::class.java)
                } else {
                    options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                }
                if (!sizes.isNullOrEmpty()) {
                    val chosen = if (isPortrait) {
                        sizes.minByOrNull { it.width }
                    } else {
                        sizes.maxByOrNull { it.width }
                    }
                    if (chosen != null && chosen.width > 0f && chosen.height > 0f) {
                        return chosen.width to chosen.height
                    }
                }
            }

            val minW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).toFloat()
            val maxW = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 0).toFloat()
            val minH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 0).toFloat()
            val maxH = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).toFloat()

            val widthDp = if (isPortrait) {
                if (minW > 0f) minW else maxW
            } else {
                if (maxW > 0f) maxW else minW
            }
            val heightDp = when {
                variant == WidgetVariant.PILL -> if (minH > 0f) minH else maxH
                isPortrait -> if (maxH > 0f) maxH else minH
                else -> if (minH > 0f) minH else maxH
            }

            return if (widthDp > 0f && heightDp > 0f) {
                widthDp to heightDp
            } else {
                when (variant) {
                    WidgetVariant.PILL -> 300f to 65f
                    WidgetVariant.ART_CARD -> 225f to 225f
                    WidgetVariant.VINYL -> 184f to 192f
                    WidgetVariant.CLASSIC -> {
                        val dims = getWidgetDimensions(context, options)
                        if (!dims.isSingleRow && dims.isTwoColumns) 175f to 175f else 284f to 134f
                    }
                }
            }
        }

        private fun computeLiveBitmapSize(
            context: Context,
            options: android.os.Bundle,
            variant: WidgetVariant
        ): Pair<Int, Int> {
            val (rawW, rawH) = resolveWidgetDpSize(context, options, variant)
            val aspect = (rawW / rawH.coerceAtLeast(1f)).coerceIn(0.45f, 8.0f)
            val targetMaxPx = 900f
            var pxW = rawW * 2.4f
            var pxH = rawH * 2.4f
            val largest = max(pxW, pxH)
            if (largest > targetMaxPx) {
                val scaleDown = targetMaxPx / largest
                pxW *= scaleDown
                pxH *= scaleDown
            }
            val finalW = pxW.toInt().coerceAtLeast(200)
            val finalH = (finalW / aspect).toInt().coerceIn(110, 900)
            return finalW to finalH
        }

        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            variant: WidgetVariant = WidgetVariant.CLASSIC
        ) {
            val playbackManager = PlaybackManager.getInstance(context)
            if (playbackManager.currentSong == null && !playbackManager.stateRestored) {
                try {
                    playbackManager.restorePlaybackState()
                } catch (e: Exception) {
                    android.util.Log.e("LuneWidget", "Failed to restore playback state: ${e.message}", e)
                }
            }
            val currentSong = playbackManager.currentSong
            val isPlaying = playbackManager.isPlaying
            val progress = playbackManager.getProgress().coerceIn(0f, 1f)
            val settingsManager = SettingsManager.getInstance(context)
            val art = if (currentSong != null) {
                runBlocking(Dispatchers.IO) { fetchAlbumArt(context, currentSong) }
            } else null

            updateAppWidgetWithState(
                context = context,
                appWidgetManager = appWidgetManager,
                appWidgetId = appWidgetId,
                variant = variant,
                song = currentSong,
                isPlaying = isPlaying,
                progress = progress,
                art = art,
                settingsManager = settingsManager
            )
        }

        fun updateAppWidgetWithState(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
            variant: WidgetVariant,
            song: Song?,
            isPlaying: Boolean,
            progress: Float,
            art: Bitmap?,
            settingsManager: SettingsManager
        ) {
            val options = appWidgetManager.getAppWidgetOptions(appWidgetId)
            val layoutResId = getWidgetLayoutResId(context, options, variant)
            val views = RemoteViews(context.packageName, layoutResId)
            val (actualWidthDp, _) = resolveWidgetDpSize(context, options, variant)

            val isNight = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
            val bgMode = settingsManager.widgetBackgroundMode
            val baseSolidColor = if (isNight) settingsManager.widgetDarkBackgroundColor else settingsManager.widgetLightBackgroundColor
            val isLightSurface = when {
                variant == WidgetVariant.ART_CARD -> false
                bgMode == 3 || bgMode == 2 -> isColorLight(baseSolidColor)
                else -> false
            }

            val primaryText = if (isLightSurface) Color.parseColor("#141416") else Color.WHITE
            val secondaryText = if (isLightSurface) Color.parseColor("#606068") else Color.parseColor("#D4D4DC")
            val accentColor = resolveAccentColor(art, settingsManager, isLightSurface)
            val trackBgColor = if (isLightSurface) Color.argb(46, 20, 20, 22) else Color.argb(72, 255, 255, 255)

            // 1. Render background bitmap matching exact live widget bounds so Pill ends stay perfectly round on resize
            val (bgW, bgH) = computeLiveBitmapSize(context, options, variant)
            val bgBitmap = renderWidgetBackgroundBitmap(
                variant = variant,
                art = art,
                settingsManager = settingsManager,
                baseSolidColor = baseSolidColor,
                isLightSurface = isLightSurface,
                width = bgW,
                height = bgH
            )
            views.setImageViewBitmap(R.id.widget_blur_bg, bgBitmap)
            views.setViewVisibility(R.id.widget_blur_bg, View.VISIBLE)

            // 2. Text content, scaling, alignment, colors
            val titleText = song?.title ?: context.getString(R.string.no_song_playing)
            val artistText = song?.artist ?: ""
            views.setTextViewText(R.id.widget_title, titleText)
            views.setTextViewText(R.id.widget_artist, artistText)
            views.setTextColor(R.id.widget_title, primaryText)
            views.setTextColor(R.id.widget_artist, secondaryText)

            val scaleMult = when (settingsManager.widgetTextScale) {
                0 -> 0.88f
                2 -> 1.14f
                else -> 1.0f
            }
            val (baseTitleSp, baseArtistSp) = when (variant) {
                WidgetVariant.PILL -> 14f to 11.5f
                WidgetVariant.ART_CARD -> 17.5f to 13f
                WidgetVariant.VINYL -> 13.5f to 11f
                WidgetVariant.CLASSIC -> {
                    val dims = getWidgetDimensions(context, options)
                    when {
                        !dims.isSingleRow && dims.isTwoColumns -> 13f to 11f
                        !dims.isSingleRow && dims.isThreeColumns -> 15f to 12f
                        else -> 17f to 13f
                    }
                }
            }
            views.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, baseTitleSp * scaleMult)
            views.setTextViewTextSize(R.id.widget_artist, TypedValue.COMPLEX_UNIT_SP, baseArtistSp * scaleMult)

            if (variant == WidgetVariant.CLASSIC || variant == WidgetVariant.ART_CARD) {
                val gravity = if (settingsManager.widgetTextAlignment == 1) Gravity.START else Gravity.CENTER_HORIZONTAL
                views.setInt(R.id.widget_title, "setGravity", gravity)
                views.setInt(R.id.widget_artist, "setGravity", gravity)
            }

            // 3. Cover art (for layouts that have widget_cover)
            if (variant != WidgetVariant.ART_CARD) {
                val sourceArt = art ?: decodeFallbackLogoBitmap(context)
                val coverBitmap = if (variant == WidgetVariant.VINYL) {
                    getVinylRecordBitmap(sourceArt, size = 360)
                } else {
                    when (settingsManager.widgetCoverStyle) {
                        1 -> getSquareScaledBitmap(sourceArt, maxDim = 360)
                        2 -> getCircularBitmap(sourceArt, maxDim = 360)
                        3 -> getVinylRecordBitmap(sourceArt, size = 360)
                        else -> {
                            val cornerPx = if (variant == WidgetVariant.PILL) {
                                if (settingsManager.widgetCoverCornerRadius >= 20) 180
                                else (settingsManager.widgetCoverCornerRadius * 4.5f).toInt().coerceIn(28, 180)
                            } else {
                                (settingsManager.widgetCoverCornerRadius * 3.4f).toInt().coerceIn(8, 120)
                            }
                            getRoundedSquareBitmap(
                                bitmap = sourceArt,
                                maxDim = 360,
                                cornerRadiusPx = cornerPx
                            )
                        }
                    }
                }
                views.setImageViewBitmap(R.id.widget_cover, coverBitmap)
            }

            // 4. Progress bar bitmap sized proportionally so playhead dot remains perfectly circular
            if (settingsManager.widgetShowProgress && song != null) {
                val progressWidth = when (variant) {
                    WidgetVariant.PILL -> (bgW * 0.34f).toInt().coerceIn(160, 360)
                    WidgetVariant.CLASSIC -> {
                        val dims = getWidgetDimensions(context, options)
                        if (!dims.isSingleRow && dims.isTwoColumns) {
                            (bgW * 0.78f).toInt().coerceIn(200, 360)
                        } else {
                            (bgW * 0.52f).toInt().coerceIn(220, 460)
                        }
                    }
                    WidgetVariant.VINYL, WidgetVariant.ART_CARD -> (bgW * 0.80f).toInt().coerceIn(220, 460)
                }
                views.setViewVisibility(R.id.widget_progress_img, View.VISIBLE)
                views.setImageViewBitmap(
                    R.id.widget_progress_img,
                    renderProgressBarBitmap(
                        progress = progress,
                        activeColor = accentColor,
                        trackColor = trackBgColor,
                        width = progressWidth,
                        height = 22,
                        isLightSurface = isLightSurface
                    )
                )
            } else {
                views.setViewVisibility(R.id.widget_progress_img, View.GONE)
            }

            // 5. Transport buttons & Play button style
            views.setImageViewResource(R.id.widget_prev, R.drawable.ic_widget_prev)
            views.setImageViewResource(R.id.widget_next, R.drawable.ic_widget_next)
            views.setImageViewResource(
                R.id.widget_play_pause,
                if (isPlaying && song != null) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            views.setInt(R.id.widget_prev, "setColorFilter", primaryText)
            views.setInt(R.id.widget_next, "setColorFilter", primaryText)

            when (settingsManager.widgetPlayButtonStyle) {
                1 -> {
                    // Filled accent circle
                    views.setViewVisibility(R.id.widget_play_bg, View.VISIBLE)
                    views.setImageViewBitmap(R.id.widget_play_bg, renderCircleButtonBitmap(accentColor, borderColor = null))
                    val iconTint = if (isColorLight(accentColor)) Color.parseColor("#141416") else Color.WHITE
                    views.setInt(R.id.widget_play_pause, "setColorFilter", iconTint)
                }
                2 -> {
                    // Glass circle
                    views.setViewVisibility(R.id.widget_play_bg, View.VISIBLE)
                    val glassFill = if (isLightSurface) Color.argb(30, 20, 20, 22) else Color.argb(44, 255, 255, 255)
                    val glassBorder = if (isLightSurface) Color.argb(46, 20, 20, 22) else Color.argb(72, 255, 255, 255)
                    views.setImageViewBitmap(R.id.widget_play_bg, renderCircleButtonBitmap(glassFill, borderColor = glassBorder))
                    views.setInt(R.id.widget_play_pause, "setColorFilter", primaryText)
                }
                else -> {
                    // Minimal (icon only)
                    views.setViewVisibility(R.id.widget_play_bg, View.GONE)
                    views.setInt(R.id.widget_play_pause, "setColorFilter", primaryText)
                }
            }

            // 6. Favorite heart button (present on Classic 4x2, 2x3, Pill, Art Card, Vinyl)
            val hasFavoriteView = layoutResId != R.layout.lune_widget_layout_2x2
            if (hasFavoriteView) {
                val pillTooNarrow = variant == WidgetVariant.PILL && actualWidthDp in 1f..225f
                val showFav = settingsManager.widgetShowFavorite && song != null && !pillTooNarrow
                views.setViewVisibility(R.id.widget_favorite, if (showFav) View.VISIBLE else View.GONE)
                if (showFav) {
                    val isFav = song?.isFavorite == true
                    views.setImageViewResource(
                        R.id.widget_favorite,
                        if (isFav) R.drawable.ic_widget_heart_filled else R.drawable.ic_widget_heart_outline
                    )
                    views.setInt(
                        R.id.widget_favorite,
                        "setColorFilter",
                        if (isFav) accentColor else secondaryText
                    )
                    views.setOnClickPendingIntent(R.id.widget_favorite, getServicePendingIntent(context, MusicService.ACTION_FAVORITE))
                }
            }

            // 7. Responsive visibility for Classic 1-row
            if (variant == WidgetVariant.CLASSIC) {
                val dims = getWidgetDimensions(context, options)
                if (dims.isSingleRow) {
                    views.setViewVisibility(R.id.widget_title, View.GONE)
                    views.setViewVisibility(R.id.widget_artist, View.GONE)
                    views.setViewVisibility(R.id.widget_progress_img, View.GONE)
                } else {
                    views.setViewVisibility(R.id.widget_title, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_artist, View.VISIBLE)
                }
                if (dims.isSingleRow && dims.isTwoColumns) {
                    views.setViewVisibility(R.id.widget_prev, View.GONE)
                    views.setViewVisibility(R.id.widget_next, View.GONE)
                    if (hasFavoriteView) views.setViewVisibility(R.id.widget_favorite, View.GONE)
                } else {
                    views.setViewVisibility(R.id.widget_prev, View.VISIBLE)
                    views.setViewVisibility(R.id.widget_next, View.VISIBLE)
                }
            }

            // 8. Click intents
            val openAppIntent = Intent(context, Lune::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val openAppPendingIntent = PendingIntent.getActivity(context, 0, openAppIntent, PendingIntent.FLAG_IMMUTABLE)
            views.setOnClickPendingIntent(R.id.widget_root, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_play_pause, getServicePendingIntent(context, MusicService.ACTION_PLAY_PAUSE))
            views.setOnClickPendingIntent(R.id.widget_prev, getServicePendingIntent(context, MusicService.ACTION_PREVIOUS))
            views.setOnClickPendingIntent(R.id.widget_next, getServicePendingIntent(context, MusicService.ACTION_NEXT))

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }

        fun getServicePendingIntent(context: Context, action: String): PendingIntent {
            val intent = Intent(context, MusicService::class.java).apply {
                this.action = action
            }
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    context,
                    action.hashCode(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    context,
                    action.hashCode(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
        }

        suspend fun fetchAlbumArt(context: Context, song: Song): Bitmap? {
            val loader = coil.Coil.imageLoader(context)
            val artUri = if (song.coverUrl != null) {
                Uri.parse(song.coverUrl)
            } else if (song.albumArtUri != null) {
                song.albumArtUri
            } else if (song.albumId > 0) {
                ContentUris.withAppendedId(Uri.parse("content://media/external/audio/albumart"), song.albumId)
            } else {
                song.uri
            }
            val request = coil.request.ImageRequest.Builder(context)
                .data(artUri)
                .size(512, 512)
                .allowHardware(false)
                .build()

            val result = loader.execute(request)
            var bitmap = (result as? coil.request.SuccessResult)?.drawable?.let {
                val bmp = Bitmap.createBitmap(
                    it.intrinsicWidth.coerceAtLeast(1),
                    it.intrinsicHeight.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                val canvas = Canvas(bmp)
                it.setBounds(0, 0, canvas.width, canvas.height)
                it.draw(canvas)
                bmp
            }

            if (bitmap == null) {
                try {
                    val retriever = MediaMetadataRetriever()
                    if (song.uri.scheme == "file" && song.path.isNotBlank() && java.io.File(song.path).exists()) {
                        retriever.setDataSource(song.path)
                    } else {
                        retriever.setDataSource(context, song.uri)
                    }
                    val pic = retriever.embeddedPicture
                    retriever.release()
                    if (pic != null) {
                        bitmap = BitmapFactory.decodeByteArray(pic, 0, pic.size)
                    }
                } catch (_: Exception) {}
            }

            return bitmap
        }

        private fun decodeFallbackLogoBitmap(context: Context): Bitmap {
            val bmp = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#141418") }
            canvas.drawRect(0f, 0f, 320f, 320f, bgPaint)
            try {
                val drawable = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.mploc_logo_transparent)
                if (drawable != null) {
                    val pad = 54
                    drawable.setBounds(pad, pad, 320 - pad, 320 - pad)
                    drawable.draw(canvas)
                }
            } catch (_: Exception) {}
            return bmp
        }

        fun isColorLight(color: Int): Boolean {
            val darkness = 1 - (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255
            return darkness < 0.45
        }

        fun extractPaletteColors(bitmap: Bitmap?): Pair<Int, Int> {
            if (bitmap == null) return Color.parseColor("#2A2A35") to Color.parseColor("#111116")
            return try {
                val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
                var rSum = 0L; var gSum = 0L; var bSum = 0L; var count = 0
                var bestColor = Color.parseColor("#93C5FD")
                var bestScore = -1f
                val hsv = FloatArray(3)
                for (y in 0 until small.height) {
                    for (x in 0 until small.width) {
                        val px = small.getPixel(x, y)
                        val r = Color.red(px)
                        val g = Color.green(px)
                        val b = Color.blue(px)
                        rSum += r; gSum += g; bSum += b; count++
                        Color.RGBToHSV(r, g, b, hsv)
                        val score = hsv[1] * 1.4f + (1f - kotlin.math.abs(hsv[2] - 0.65f))
                        if (hsv[2] in 0.22f..0.92f && score > bestScore) {
                            bestScore = score
                            bestColor = px
                        }
                    }
                }
                if (small != bitmap) small.recycle()
                val avg = if (count > 0) Color.rgb((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt())
                else Color.parseColor("#252530")
                bestColor to avg
            } catch (_: Exception) {
                Color.parseColor("#2A2A35") to Color.parseColor("#111116")
            }
        }

        fun resolveAccentColor(art: Bitmap?, settingsManager: SettingsManager, isLightSurface: Boolean): Int {
            return when (settingsManager.widgetAccentMode) {
                1 -> if (isLightSurface) Color.parseColor("#141416") else Color.WHITE
                2 -> settingsManager.widgetCustomAccentColor
                else -> {
                    if (art == null) {
                        if (isLightSurface) Color.parseColor("#141416") else Color.WHITE
                    } else {
                        val (vibrant, _) = extractPaletteColors(art)
                        val hsv = FloatArray(3)
                        Color.colorToHSV(vibrant, hsv)
                        if (isLightSurface) {
                            hsv[2] = hsv[2].coerceAtMost(0.55f)
                            hsv[1] = hsv[1].coerceAtLeast(0.45f)
                        } else {
                            hsv[2] = hsv[2].coerceAtLeast(0.76f)
                            hsv[1] = hsv[1].coerceIn(0.25f, 0.72f)
                        }
                        Color.HSVToColor(hsv)
                    }
                }
            }
        }

        fun renderWidgetBackgroundBitmap(
            variant: WidgetVariant,
            art: Bitmap?,
            settingsManager: SettingsManager,
            baseSolidColor: Int,
            isLightSurface: Boolean,
            width: Int,
            height: Int
        ): Bitmap {
            val output = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val rect = RectF(0f, 0f, width.toFloat(), height.toFloat())
            val radiusPx = if (variant == WidgetVariant.PILL) {
                min(width, height) / 2f
            } else {
                val scaleFactor = (min(width, height) / 145f).coerceIn(1.6f, 3.0f)
                (settingsManager.widgetCornerRadius * scaleFactor).coerceIn(12f, min(width, height) / 2f)
            }
            val path = Path().apply { addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW) }

            val saveCount = canvas.save()
            canvas.clipPath(path)

            val opacityAlpha = (settingsManager.widgetBackgroundOpacity.coerceIn(0.15f, 1.0f) * 255).toInt()
            val darkness = settingsManager.widgetBackgroundDarkness.coerceIn(0f, 0.90f)

            if (variant == WidgetVariant.ART_CARD) {
                if (art != null) {
                    val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    val srcRect = centerCropSrcRect(art.width, art.height, width, height)
                    canvas.drawBitmap(art, srcRect, Rect(0, 0, width, height), artPaint)
                } else {
                    val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f, 0f, width.toFloat(), height.toFloat(),
                            intArrayOf(Color.parseColor("#2A2A34"), Color.parseColor("#141418")),
                            null,
                            Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(rect, gradPaint)
                }
                // Cinematic bottom readability scrim
                val topAlpha = (darkness * 85f).toInt().coerceIn(0, 120)
                val bottomAlpha = (185 + darkness * 65f).toInt().coerceIn(180, 245)
                val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, 0f, height.toFloat(),
                        intArrayOf(
                            Color.argb(topAlpha, 10, 10, 14),
                            Color.argb((topAlpha + 55).coerceAtMost(160), 10, 10, 14),
                            Color.argb(bottomAlpha, 10, 10, 14)
                        ),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(rect, scrimPaint)
            } else {
                when (settingsManager.widgetBackgroundMode) {
                    1 -> {
                        // Dynamic gradient extracted from album art
                        val (vibrant, avg) = extractPaletteColors(art)
                        val c1 = darkenColor(vibrant, 0.35f + darkness * 0.45f)
                        val c2 = darkenColor(avg, 0.50f + darkness * 0.40f)
                        val c3 = Color.parseColor("#101014")
                        val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            alpha = opacityAlpha
                            shader = LinearGradient(
                                0f, 0f, width.toFloat(), height.toFloat(),
                                intArrayOf(c1, c2, c3),
                                floatArrayOf(0f, 0.55f, 1f),
                                Shader.TileMode.CLAMP
                            )
                        }
                        canvas.drawRect(rect, gradPaint)
                    }
                    2 -> {
                        // Frosted glass over launcher wallpaper
                        val glassAlpha = (opacityAlpha * 0.62f).toInt().coerceIn(38, 220)
                        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(glassAlpha, Color.red(baseSolidColor), Color.green(baseSolidColor), Color.blue(baseSolidColor))
                        }
                        canvas.drawRect(rect, basePaint)
                        val sheenColor = if (isLightSurface) Color.WHITE else Color.WHITE
                        val sheenAlpha = if (isLightSurface) 72 else 34
                        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(
                                0f, 0f, width.toFloat() * 0.8f, height.toFloat(),
                                intArrayOf(
                                    Color.argb(sheenAlpha, Color.red(sheenColor), Color.green(sheenColor), Color.blue(sheenColor)),
                                    Color.argb(0, 255, 255, 255)
                                ),
                                null,
                                Shader.TileMode.CLAMP
                            )
                        }
                        canvas.drawRect(rect, sheenPaint)
                    }
                    3 -> {
                        // Solid customizable color with opacity
                        val solidPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(opacityAlpha, Color.red(baseSolidColor), Color.green(baseSolidColor), Color.blue(baseSolidColor))
                        }
                        canvas.drawRect(rect, solidPaint)
                    }
                    else -> {
                        // Mode 0: Blurred album art
                        val basePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(opacityAlpha, 20, 20, 24)
                        }
                        canvas.drawRect(rect, basePaint)
                        if (art != null) {
                            val blurRadius = (settingsManager.widgetBackgroundBlur * 0.45f).toInt().coerceIn(2, 48)
                            val scale = 120f / max(art.width, art.height).coerceAtLeast(1)
                            val blurred = fastBlur(art, scale, blurRadius)
                            val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                                alpha = (opacityAlpha * (1f - darkness * 0.55f)).toInt().coerceIn(35, 255)
                            }
                            if (blurred != null) {
                                val src = centerCropSrcRect(blurred.width, blurred.height, width, height)
                                canvas.drawBitmap(blurred, src, Rect(0, 0, width, height), artPaint)
                                blurred.recycle()
                            } else {
                                val src = centerCropSrcRect(art.width, art.height, width, height)
                                canvas.drawBitmap(art, src, Rect(0, 0, width, height), artPaint)
                            }
                            val scrimAlpha = (darkness * 165f * (opacityAlpha / 255f)).toInt().coerceIn(0, 210)
                            if (scrimAlpha > 0) {
                                val scrimPaint = Paint().apply {
                                    color = Color.argb(scrimAlpha, 0, 0, 0)
                                }
                                canvas.drawRect(rect, scrimPaint)
                            }
                        }
                    }
                }
            }

            canvas.restoreToCount(saveCount)

            // Crisp optional hairline border along outer rounded edge
            if (settingsManager.widgetShowBorder) {
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2.5f
                    color = if (isLightSurface) Color.argb(34, 20, 20, 24) else Color.argb(52, 255, 255, 255)
                }
                val inset = 1.5f
                canvas.drawRoundRect(
                    RectF(inset, inset, width - inset, height - inset),
                    (radiusPx - inset).coerceAtLeast(4f),
                    (radiusPx - inset).coerceAtLeast(4f),
                    borderPaint
                )
            }

            return output
        }

        private fun centerCropSrcRect(srcW: Int, srcH: Int, dstW: Int, dstH: Int): Rect {
            val srcAspect = srcW.toFloat() / srcH.coerceAtLeast(1)
            val dstAspect = dstW.toFloat() / dstH.coerceAtLeast(1)
            return if (srcAspect > dstAspect) {
                val cropW = (srcH * dstAspect).toInt().coerceIn(1, srcW)
                val left = (srcW - cropW) / 2
                Rect(left, 0, left + cropW, srcH)
            } else {
                val cropH = (srcW / dstAspect).toInt().coerceIn(1, srcH)
                val top = (srcH - cropH) / 2
                Rect(0, top, srcW, top + cropH)
            }
        }

        private fun darkenColor(color: Int, factor: Float): Int {
            val keep = (1f - factor).coerceIn(0.12f, 1f)
            return Color.rgb(
                (Color.red(color) * keep).toInt().coerceIn(0, 255),
                (Color.green(color) * keep).toInt().coerceIn(0, 255),
                (Color.blue(color) * keep).toInt().coerceIn(0, 255)
            )
        }

        private fun brightenColor(color: Int, factor: Float = 0.25f): Int {
            val r = (Color.red(color) + ((255 - Color.red(color)) * factor)).toInt().coerceIn(0, 255)
            val g = (Color.green(color) + ((255 - Color.green(color)) * factor)).toInt().coerceIn(0, 255)
            val b = (Color.blue(color) + ((255 - Color.blue(color)) * factor)).toInt().coerceIn(0, 255)
            return Color.rgb(r, g, b)
        }

        fun renderProgressBarBitmap(
            progress: Float,
            activeColor: Int,
            trackColor: Int,
            width: Int = 440,
            height: Int = 22,
            isLightSurface: Boolean = false
        ): Bitmap {
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val trackH = height * 0.36f
            val trackTop = (height - trackH) / 2f
            val trackBottom = trackTop + trackH
            val trackR = trackH / 2f
            val thumbR = height * 0.32f
            val usableW = (width - thumbR * 2f).coerceAtLeast(1f)
            val clamped = progress.coerceIn(0f, 1f)
            val thumbX = thumbR + usableW * clamped
            val cy = height / 2f

            // Background track
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = trackColor }
            canvas.drawRoundRect(
                RectF(thumbR - trackR, trackTop, width - thumbR + trackR, trackBottom),
                trackR,
                trackR,
                trackPaint
            )

            // Active gradient fill
            if (clamped > 0.002f) {
                val startColor = Color.argb(
                    210,
                    Color.red(activeColor),
                    Color.green(activeColor),
                    Color.blue(activeColor)
                )
                val endColor = if (isLightSurface) activeColor else brightenColor(activeColor, 0.30f)
                val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        thumbR - trackR,
                        0f,
                        thumbX,
                        0f,
                        intArrayOf(startColor, endColor),
                        null,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(
                    RectF(thumbR - trackR, trackTop, thumbX, trackBottom),
                    trackR,
                    trackR,
                    activePaint
                )
            }

            // Soft outer glow halo around playhead dot
            val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(
                    if (isLightSurface) 54 else 82,
                    Color.red(activeColor),
                    Color.green(activeColor),
                    Color.blue(activeColor)
                )
            }
            canvas.drawCircle(thumbX, cy, height * 0.48f, glowPaint)

            // Crisp playhead dot
            val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (isLightSurface) activeColor else Color.WHITE
            }
            canvas.drawCircle(thumbX, cy, thumbR, dotPaint)

            if (isLightSurface) {
                val innerDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
                canvas.drawCircle(thumbX, cy, thumbR * 0.42f, innerDot)
            }

            return bmp
        }

        fun renderCircleButtonBitmap(fillColor: Int, borderColor: Int?, size: Int = 128): Bitmap {
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val cx = size / 2f
            val r = size / 2f - 3f
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fillColor }
            canvas.drawCircle(cx, cx, r, fillPaint)
            if (borderColor != null) {
                val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = borderColor
                }
                canvas.drawCircle(cx, cx, r, strokePaint)
            }
            return bmp
        }

        fun getRoundedSquareBitmap(bitmap: Bitmap, maxDim: Int = 360, cornerRadiusPx: Int = 44): Bitmap {
            val square = getSquareScaledBitmap(bitmap, maxDim)
            val output = Bitmap.createBitmap(square.width, square.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            val rect = RectF(0f, 0f, square.width.toFloat(), square.height.toFloat())
            val r = cornerRadiusPx.toFloat().coerceAtMost(square.width / 2f)
            canvas.drawRoundRect(rect, r, r, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(square, 0f, 0f, paint)
            if (square != bitmap) square.recycle()
            return output
        }

        fun getCircularBitmap(bitmap: Bitmap, maxDim: Int = 450): Bitmap {
            val scaledBitmap = getSquareScaledBitmap(bitmap, maxDim)
            val size = scaledBitmap.width
            val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val paint = Paint().apply { isAntiAlias = true }
            val radius = size / 2f
            canvas.drawARGB(0, 0, 0, 0)
            paint.color = Color.BLACK
            canvas.drawCircle(radius, radius, radius, paint)
            paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            canvas.drawBitmap(scaledBitmap, 0f, 0f, paint)

            if (scaledBitmap != bitmap) {
                scaledBitmap.recycle()
            }
            return output
        }

        fun getVinylRecordBitmap(bitmap: Bitmap, size: Int = 450): Bitmap {
            val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            val center = size / 2f

            // 1. Vinyl disc black base with subtle gloss
            val discPaint = Paint().apply {
                isAntiAlias = true
                shader = RadialGradient(
                    center * 0.7f, center * 0.7f, center * 1.1f,
                    intArrayOf(Color.parseColor("#242429"), Color.parseColor("#0D0D10")),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(center, center, center - 2f, discPaint)

            // 2. Concentric grooves
            val groovePaint = Paint().apply {
                isAntiAlias = true
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
            }
            val grooveFractions = floatArrayOf(0.93f, 0.86f, 0.79f, 0.72f, 0.65f)
            for (fraction in grooveFractions) {
                groovePaint.color = Color.argb(
                    if (fraction == 0.86f || fraction == 0.72f) 28 else 16,
                    255, 255, 255
                )
                canvas.drawCircle(center, center, center * fraction, groovePaint)
            }

            // 3. Center circular album art (54% diameter)
            val artSize = (size * 0.54f).toInt()
            val circularArt = getCircularBitmap(bitmap, artSize)
            val scaledArt = if (circularArt.width != artSize) {
                Bitmap.createScaledBitmap(circularArt, artSize, artSize, true)
            } else circularArt

            val artOffset = (size - artSize) / 2f
            canvas.drawBitmap(scaledArt, artOffset, artOffset, null)
            if (scaledArt != circularArt) {
                scaledArt.recycle()
            }
            circularArt.recycle()

            // 4. Subtle ring around center label
            val ringPaint = Paint().apply {
                isAntiAlias = true
                style = Paint.Style.STROKE
                strokeWidth = 2.2f
                color = Color.parseColor("#2A2A30")
            }
            canvas.drawCircle(center, center, artSize / 2f, ringPaint)

            // 5. Center spindle hole
            val holePaint = Paint().apply {
                isAntiAlias = true
                color = Color.parseColor("#101014")
            }
            val holeBorderPaint = Paint().apply {
                isAntiAlias = true
                style = Paint.Style.STROKE
                strokeWidth = 1.8f
                color = Color.argb(80, 255, 255, 255)
            }
            val holeRadius = size * 0.032f
            canvas.drawCircle(center, center, holeRadius, holePaint)
            canvas.drawCircle(center, center, holeRadius, holeBorderPaint)

            return output
        }

        fun getSquareScaledBitmap(bitmap: Bitmap, maxDim: Int = 450): Bitmap {
            val size = min(bitmap.width, bitmap.height).coerceAtLeast(1)
            val x = (bitmap.width - size) / 2
            val y = (bitmap.height - size) / 2
            val square = if (bitmap.width != bitmap.height) {
                Bitmap.createBitmap(bitmap, x, y, size, size)
            } else bitmap
            val targetSize = min(size, maxDim).coerceAtLeast(1)
            return if (square.width != targetSize) {
                val scaled = Bitmap.createScaledBitmap(square, targetSize, targetSize, true)
                if (square != bitmap) square.recycle()
                scaled
            } else {
                square
            }
        }

        fun fastBlur(sentBitmap: Bitmap, scale: Float, radius: Int): Bitmap? {
            val width = Math.round(sentBitmap.width * scale).coerceAtLeast(2)
            val height = Math.round(sentBitmap.height * scale).coerceAtLeast(2)
            val bitmap = Bitmap.createScaledBitmap(sentBitmap, width, height, false)
                .copy(Bitmap.Config.ARGB_8888, true)

            if (radius < 1) return null
            val w = bitmap.width
            val h = bitmap.height
            val pix = IntArray(w * h)
            bitmap.getPixels(pix, 0, w, 0, 0, w, h)
            val wm = w - 1
            val hm = h - 1
            val wh = w * h
            val div = radius + radius + 1
            val r = IntArray(wh)
            val g = IntArray(wh)
            val b = IntArray(wh)
            var rsum: Int; var gsum: Int; var bsum: Int; var x: Int; var y: Int; var i: Int; var p: Int; var yp: Int; var yi: Int; var yw: Int
            val vmin = IntArray(max(w, h))
            var divsum = div + 1 shr 1
            divsum *= divsum
            val dv = IntArray(256 * divsum)
            i = 0
            while (i < 256 * divsum) {
                dv[i] = i / divsum
                i++
            }
            yi = 0; yw = yi
            val stack = Array(div) { IntArray(3) }
            var stackpointer: Int; var stackstart: Int; var sir: IntArray; var rbs: Int
            val r1 = radius + 1
            var routsum: Int; var goutsum: Int; var boutsum: Int; var rinsum: Int; var ginsum: Int; var binsum: Int
            y = 0
            while (y < h) {
                bsum = 0; gsum = bsum; rsum = gsum; boutsum = rsum; goutsum = boutsum; routsum = goutsum; binsum = routsum; ginsum = binsum; rinsum = ginsum
                i = -radius
                while (i <= radius) {
                    p = pix[yi + min(wm, max(i, 0))]
                    sir = stack[i + radius]
                    sir[0] = p and 0xff0000 shr 16
                    sir[1] = p and 0x00ff00 shr 8
                    sir[2] = p and 0x0000ff
                    rbs = r1 - Math.abs(i)
                    rsum += sir[0] * rbs
                    gsum += sir[1] * rbs
                    bsum += sir[2] * rbs
                    if (i > 0) {
                        rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                    } else {
                        routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                    }
                    i++
                }
                stackpointer = radius
                x = 0
                while (x < w) {
                    r[yi] = dv[rsum]; g[yi] = dv[gsum]; b[yi] = dv[bsum]
                    rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                    stackstart = stackpointer - radius + div
                    sir = stack[stackstart % div]
                    routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                    if (y == 0) {
                        vmin[x] = min(x + radius + 1, wm)
                    }
                    p = pix[yw + vmin[x]]
                    sir[0] = p and 0xff0000 shr 16; sir[1] = p and 0x00ff00 shr 8; sir[2] = p and 0x0000ff
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                    rsum += rinsum; gsum += ginsum; bsum += binsum
                    stackpointer = (stackpointer + 1) % div
                    sir = stack[stackpointer % div]
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                    rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                    yi++; x++
                }
                yw += w; y++
            }
            x = 0
            while (x < w) {
                bsum = 0; gsum = bsum; rsum = gsum; boutsum = rsum; goutsum = boutsum; routsum = goutsum; binsum = routsum; ginsum = binsum; rinsum = ginsum
                yp = -radius * w
                i = -radius
                while (i <= radius) {
                    yi = max(0, yp) + x
                    sir = stack[i + radius]
                    sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                    rbs = r1 - Math.abs(i)
                    rsum += r[yi] * rbs; gsum += g[yi] * rbs; bsum += b[yi] * rbs
                    if (i > 0) {
                        rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                    } else {
                        routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                    }
                    if (i < hm) {
                        yp += w
                    }
                    i++
                }
                yi = x
                stackpointer = radius
                y = 0
                while (y < h) {
                    pix[yi] = -0x1000000 and pix[yi] or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                    rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                    stackstart = stackpointer - radius + div
                    sir = stack[stackstart % div]
                    routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                    if (x == 0) {
                        vmin[y] = min(y + r1, hm) * w
                    }
                    p = x + vmin[y]
                    sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                    rsum += rinsum; gsum += ginsum; bsum += binsum
                    stackpointer = (stackpointer + 1) % div
                    sir = stack[stackpointer]
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                    rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                    yi += w; y++
                }
                x++
            }
            bitmap.setPixels(pix, 0, w, 0, 0, w, h)
            return bitmap
        }
    }
}

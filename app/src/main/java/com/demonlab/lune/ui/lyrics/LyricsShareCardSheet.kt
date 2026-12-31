package com.demonlab.lune.ui.lyrics

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.demonlab.lune.R
import com.demonlab.lune.tools.Song
import com.demonlab.lune.ui.icons.SolarIcons
import com.demonlab.lune.ui.player.CoverPalette
import com.demonlab.lune.ui.player.extractPaletteFromBitmap
import com.demonlab.lune.ui.player.rememberCoverPalette
import com.demonlab.lune.ui.utils.bounceClick
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private enum class ShareCardStyle(val id: Int, val labelRes: Int) {
    GRADIENT(0, R.string.share_card_style_gradient),
    AMOLED(1, R.string.share_card_style_amoled),
    GLASS(2, R.string.share_card_style_glass),
    LIGHT(3, R.string.share_card_style_light)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LyricsShareCardSheet(
    song: Song,
    allLines: List<String>,
    initialSelectedIndices: Set<Int> = emptySet(),
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = rememberCoverPalette(song = song, isDarkTheme = true)

    var selectedStyle by remember { mutableStateOf(ShareCardStyle.GRADIENT) }
    var selectedIndices by remember(song.id) {
        mutableStateOf(
            initialSelectedIndices
                .filter { it in allLines.indices }
                .take(4)
                .toSet()
        )
    }
    var isExporting by remember { mutableStateOf(false) }

    val selectedQuoteLines = remember(selectedIndices, allLines) {
        selectedIndices.sorted().mapNotNull { allLines.getOrNull(it) }.filter { it.isNotBlank() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF121215),
        contentColor = Color.White,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.25f)) }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.share_quote_card_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
                IconButton(onClick = onDismiss, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = SolarIcons.Close,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Live Card Preview
            ShareCardPreview(
                song = song,
                quoteLines = selectedQuoteLines,
                style = selectedStyle,
                palette = palette,
                modifier = Modifier.fillMaxWidth()
            )

            // Style Picker Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ShareCardStyle.entries.forEach { style ->
                    val isSelected = selectedStyle == style
                    Surface(
                        onClick = { selectedStyle = style },
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) Color.White else Color(0xFF1E1E22),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) Color.White else Color.White.copy(alpha = 0.12f)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .bounceClick(0.95f)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(vertical = 9.dp, horizontal = 4.dp)
                        ) {
                            Text(
                                text = stringResource(style.labelRes),
                                color = if (isSelected) Color(0xFF111113) else Color.White.copy(alpha = 0.82f),
                                fontSize = 12.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Optional Line Selector (when song has lyrics)
            if (allLines.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.share_quote_select_hint),
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.sp
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 170.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1A1A1E)),
                    contentPadding = PaddingValues(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    itemsIndexed(allLines) { index, line ->
                        if (line.isNotBlank()) {
                            val isChosen = index in selectedIndices
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isChosen) Color.White.copy(alpha = 0.16f) else Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedIndices = if (isChosen) {
                                            selectedIndices - index
                                        } else if (selectedIndices.size < 4) {
                                            selectedIndices + index
                                        } else {
                                            selectedIndices.drop(1).toSet() + index
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(if (isChosen) Color.White else Color.White.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (isChosen) {
                                            Icon(
                                                imageVector = SolarIcons.Check,
                                                contentDescription = null,
                                                tint = Color.Black,
                                                modifier = Modifier.size(12.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = line,
                                        color = if (isChosen) Color.White else Color.White.copy(alpha = 0.72f),
                                        fontSize = 13.sp,
                                        fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Share Action Button
            Button(
                onClick = {
                    if (!isExporting) {
                        isExporting = true
                        scope.launch {
                            val file = renderShareCardPng(
                                context = context,
                                song = song,
                                quoteLines = selectedQuoteLines,
                                style = selectedStyle
                            )
                            isExporting = false
                            if (file != null) {
                                shareCardFile(context, file, song)
                                onDismiss()
                            } else {
                                Toast.makeText(
                                    context,
                                    context.getString(R.string.share_card_error),
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    }
                },
                enabled = !isExporting,
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color.White,
                    contentColor = Color(0xFF111113)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .bounceClick(0.97f)
            ) {
                if (isExporting) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = Color(0xFF111113)
                    )
                } else {
                    Icon(
                        imageVector = SolarIcons.Reply,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.share_card_action),
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ShareCardPreview(
    song: Song,
    quoteLines: List<String>,
    style: ShareCardStyle,
    palette: CoverPalette,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val isLight = style == ShareCardStyle.LIGHT
    val primaryText = if (isLight) Color(0xFF111113) else Color.White
    val secondaryText = if (isLight) Color(0xFF5A5A62) else Color.White.copy(alpha = 0.72f)
    val coverRequest = remember(song.id, song.coverUrl, song.uri) {
        ImageRequest.Builder(context)
            .data(song.coverUrl ?: song.albumArtUri ?: song.uri)
            .size(400, 400)
            .fallback(R.drawable.ic_artwork_fallback)
            .error(R.drawable.ic_artwork_fallback)
            .build()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .border(
                1.dp,
                if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.14f),
                RoundedCornerShape(22.dp)
            )
            .background(
                when (style) {
                    ShareCardStyle.AMOLED -> Brush.verticalGradient(listOf(Color.Black, Color(0xFF0A0A0D)))
                    ShareCardStyle.GRADIENT -> Brush.linearGradient(
                        listOf(
                            palette.primary.copy(alpha = 0.92f),
                            palette.secondary.copy(alpha = 0.88f),
                            Color(0xFF0C0C10)
                        )
                    )
                    ShareCardStyle.GLASS -> Brush.verticalGradient(listOf(Color(0xFF16161A), Color(0xFF0C0C0F)))
                    ShareCardStyle.LIGHT -> Brush.verticalGradient(listOf(Color.White, Color(0xFFF3F3F7)))
                }
            )
    ) {
        if (style == ShareCardStyle.GLASS) {
            AsyncImage(
                model = coverRequest,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .blur(32.dp)
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(Color.Black.copy(alpha = 0.50f))
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AsyncImage(
                    model = coverRequest,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(if (quoteLines.isEmpty()) 68.dp else 50.dp)
                        .clip(RoundedCornerShape(12.dp))
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        color = primaryText,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (quoteLines.isEmpty()) 17.sp else 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = song.artist,
                        color = secondaryText,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (quoteLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    quoteLines.forEach { q ->
                        Text(
                            text = q,
                            color = primaryText,
                            fontSize = 17.sp,
                            lineHeight = 23.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "MPLoc",
                    color = secondaryText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                if (song.album.isNotBlank() && !song.album.equals("<unknown>", ignoreCase = true)) {
                    Text(
                        text = song.album,
                        color = secondaryText.copy(alpha = 0.8f),
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private suspend fun renderShareCardPng(
    context: Context,
    song: Song,
    quoteLines: List<String>,
    style: ShareCardStyle
): File? = withContext(Dispatchers.IO) {
    try {
        val width = 1080
        val height = if (quoteLines.isEmpty()) 1080 else 1350
        val outBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(outBitmap)

        // Load artwork bitmap
        val coverBmp = loadArtworkBitmap(context, song)
        val palette = coverBmp?.let { extractPaletteFromBitmap(it, isDarkTheme = true) }
            ?: CoverPalette(Color(0xFF3A4A6B), Color(0xFF1E263B), Color(0xFF141824), Color(0xFFADC6FF))

        val isLight = style == ShareCardStyle.LIGHT
        val primaryInk = if (isLight) android.graphics.Color.parseColor("#111113") else android.graphics.Color.WHITE
        val secondaryInk = if (isLight) android.graphics.Color.parseColor("#5A5A62") else android.graphics.Color.argb(190, 255, 255, 255)

        // 1. Background
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (style) {
            ShareCardStyle.AMOLED -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    android.graphics.Color.BLACK,
                    android.graphics.Color.parseColor("#0B0B0F"),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
            }
            ShareCardStyle.GRADIENT -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, width.toFloat(), height.toFloat(),
                    intArrayOf(palette.primary.toArgb(), palette.secondary.toArgb(), android.graphics.Color.parseColor("#0B0B10")),
                    floatArrayOf(0f, 0.55f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        width * 0.25f, height * 0.2f, width * 0.7f,
                        palette.accent.copy(alpha = 0.28f).toArgb(),
                        android.graphics.Color.TRANSPARENT,
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), glow)
            }
            ShareCardStyle.GLASS -> {
                if (coverBmp != null) {
                    val blurred = downscaleUpscaleBlur(coverBmp, 24, width, height)
                    canvas.drawBitmap(blurred, 0f, 0f, null)
                    blurred.recycle()
                } else {
                    canvas.drawColor(android.graphics.Color.parseColor("#141418"))
                }
                val scrim = Paint().apply { color = android.graphics.Color.argb(145, 8, 8, 12) }
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), scrim)

                val cardRect = RectF(56f, 56f, width - 56f, height - 56f)
                val glassFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = android.graphics.Color.argb(58, 255, 255, 255)
                }
                canvas.drawRoundRect(cardRect, 54f, 54f, glassFill)
                val glassStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    this.style = Paint.Style.STROKE
                    strokeWidth = 3f
                    color = android.graphics.Color.argb(65, 255, 255, 255)
                }
                canvas.drawRoundRect(cardRect, 54f, 54f, glassStroke)
            }
            ShareCardStyle.LIGHT -> {
                bgPaint.shader = LinearGradient(
                    0f, 0f, 0f, height.toFloat(),
                    android.graphics.Color.WHITE,
                    android.graphics.Color.parseColor("#F1F1F6"),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
            }
        }

        val pad = if (style == ShareCardStyle.GLASS) 112f else 88f
        val contentWidth = (width - pad * 2).toInt()

        if (quoteLines.isEmpty()) {
            // Poster Mode: Large centered cover + title & artist
            val coverSize = 620f
            val coverLeft = (width - coverSize) / 2f
            val coverTop = 120f
            drawRoundedArtwork(canvas, coverBmp, RectF(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize), 52f)

            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryInk
                textSize = 54f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val titleLayout = StaticLayout.Builder.obtain(song.title, 0, song.title.length, titlePaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(2)
                .build()
            canvas.save()
            canvas.translate(pad, coverTop + coverSize + 52f)
            titleLayout.draw(canvas)
            canvas.restore()

            val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondaryInk
                textSize = 36f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val artistLayout = StaticLayout.Builder.obtain(song.artist, 0, song.artist.length, artistPaint, contentWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setMaxLines(1)
                .build()
            canvas.save()
            canvas.translate(pad, coverTop + coverSize + 52f + titleLayout.height + 16f)
            artistLayout.draw(canvas)
            canvas.restore()
        } else {
            // Quote Card Mode: Top compact artwork + title/artist, bold centered quote, bottom branding
            val artSize = 156f
            val artTop = pad + 12f
            drawRoundedArtwork(canvas, coverBmp, RectF(pad, artTop, pad + artSize, artTop + artSize), 30f)

            val metaLeft = pad + artSize + 34f
            val metaWidth = (width - pad - metaLeft).toInt().coerceAtLeast(100)
            val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryInk
                textSize = 44f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val titleLayout = StaticLayout.Builder.obtain(song.title, 0, song.title.length, titlePaint, metaWidth)
                .setMaxLines(2)
                .build()
            val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = secondaryInk
                textSize = 32f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val artistLayout = StaticLayout.Builder.obtain(song.artist, 0, song.artist.length, artistPaint, metaWidth)
                .setMaxLines(1)
                .build()
            val metaBlockH = titleLayout.height + 10f + artistLayout.height
            val metaStartY = artTop + (artSize - metaBlockH) / 2f
            canvas.save()
            canvas.translate(metaLeft, metaStartY)
            titleLayout.draw(canvas)
            canvas.translate(0f, titleLayout.height + 10f)
            artistLayout.draw(canvas)
            canvas.restore()

            val quoteText = quoteLines.joinToString("\n\n")
            val quoteTextSize = when {
                quoteText.length > 180 -> 44f
                quoteText.length > 120 -> 52f
                else -> 60f
            }
            val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = primaryInk
                textSize = quoteTextSize
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val quoteLayout = StaticLayout.Builder.obtain(quoteText, 0, quoteText.length, quotePaint, contentWidth)
                .setLineSpacing(12f, 1.08f)
                .build()
            val quoteAreaTop = artTop + artSize + 64f
            val quoteAreaBottom = height - pad - 88f
            val quoteY = quoteAreaTop + ((quoteAreaBottom - quoteAreaTop - quoteLayout.height) / 2f).coerceAtLeast(0f)
            canvas.save()
            canvas.translate(pad, quoteY)
            quoteLayout.draw(canvas)
            canvas.restore()
        }

        // Bottom MPLoc brand footer
        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondaryInk
            textSize = 30f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.08f
        }
        canvas.drawText("MPLoc", pad, height - pad + 4f, brandPaint)

        // Write PNG to cache/shared_cards
        val dir = File(context.cacheDir, "shared_cards").apply { mkdirs() }
        // Clean old generated cards
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { runCatching { it.delete() } }
        val outFile = File(dir, "mploc_card_${System.currentTimeMillis()}.png")
        FileOutputStream(outFile).use { fos ->
            outBitmap.compress(Bitmap.CompressFormat.PNG, 96, fos)
        }
        outBitmap.recycle()
        outFile
    } catch (_: Throwable) {
        null
    }
}

private suspend fun loadArtworkBitmap(context: Context, song: Song): Bitmap? {
    return try {
        val model = song.coverUrl ?: song.albumArtUri ?: song.uri
        val req = ImageRequest.Builder(context)
            .data(model)
            .size(640, 640)
            .allowHardware(false)
            .build()
        val drawable = (context.imageLoader.execute(req) as? SuccessResult)?.drawable ?: return null
        when (drawable) {
            is BitmapDrawable -> drawable.bitmap
            else -> {
                val bmp = Bitmap.createBitmap(
                    drawable.intrinsicWidth.coerceAtLeast(1),
                    drawable.intrinsicHeight.coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888
                )
                val c = Canvas(bmp)
                drawable.setBounds(0, 0, c.width, c.height)
                drawable.draw(c)
                bmp
            }
        }
    } catch (_: Throwable) {
        null
    }
}

private fun drawRoundedArtwork(canvas: Canvas, bitmap: Bitmap?, rect: RectF, radius: Float) {
    if (bitmap == null) {
        val placeholder = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(60, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, placeholder)
        return
    }
    val shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    val matrix = Matrix()
    val scale = maxOf(rect.width() / bitmap.width.toFloat(), rect.height() / bitmap.height.toFloat())
    val dx = rect.left + (rect.width() - bitmap.width * scale) / 2f
    val dy = rect.top + (rect.height() - bitmap.height * scale) / 2f
    matrix.setScale(scale, scale)
    matrix.postTranslate(dx, dy)
    shader.setLocalMatrix(matrix)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        this.shader = shader
    }
    canvas.drawRoundRect(rect, radius, radius, paint)
}

private fun downscaleUpscaleBlur(src: Bitmap, tinySize: Int, outW: Int, outH: Int): Bitmap {
    val tiny = Bitmap.createScaledBitmap(src, tinySize, tinySize, true)
    val upscaled = Bitmap.createScaledBitmap(tiny, outW, outH, true)
    tiny.recycle()
    return upscaled
}

private fun shareCardFile(context: Context, file: File, song: Song) {
    try {
        val uri = FileProvider.getUriForFile(context, "com.demonlab.lune.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "${song.artist} — ${song.title}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(
            Intent.createChooser(intent, context.getString(R.string.share_quote_card_title)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Throwable) {
        Toast.makeText(context, context.getString(R.string.share_card_error), Toast.LENGTH_SHORT).show()
    }
}

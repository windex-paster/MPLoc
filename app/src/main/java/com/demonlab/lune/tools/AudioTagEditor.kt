package com.demonlab.lune.tools

import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import coil.Coil
import com.demonlab.lune.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.StandardArtwork
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.logging.Level
import java.util.logging.Logger

data class EditableAudioTags(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val year: String,
    val trackNumber: String,
    val fileNameWithoutExt: String,
    val fileExtension: String,
    val isSafDocument: Boolean
)

data class TagEditRequest(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val genre: String,
    val year: String,
    val trackNumber: String,
    val fileNameWithoutExt: String,
    val newCoverUri: Uri?
)

sealed class TagEditResult {
    data class Success(
        val updatedSong: Song,
        val wroteToFile: Boolean,
        val renamed: Boolean
    ) : TagEditResult()

    data class NeedsWritePermission(val intentSender: IntentSender) : TagEditResult()
    data class Error(val message: String) : TagEditResult()
}

object AudioTagEditor {
    private const val TAG = "AudioTagEditor"

    init {
        try {
            Logger.getLogger("org.jaudiotagger").level = Level.OFF
        } catch (_: Throwable) {
        }
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .trim()
        return cleaned.take(160)
    }

    private fun resolveDisplayFileName(context: Context, song: Song): String {
        if (song.path.isNotBlank()) {
            val name = File(song.path).name
            if (name.isNotBlank()) return name
        }
        if (song.uri.scheme == "content") {
            try {
                context.contentResolver.query(
                    song.uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            val displayName = cursor.getString(idx)?.trim()
                            if (!displayName.isNullOrBlank()) return displayName
                        }
                    }
                }
            } catch (_: Throwable) {
            }
        }
        val fallbackExt = song.format.lowercase(Locale.ROOT).trim().trimStart('.').ifBlank { "mp3" }
        val base = sanitizeFileName(song.title).ifBlank { "track_${song.id}" }
        return "$base.$fallbackExt"
    }

    private fun splitFileName(fullName: String, fallbackFormat: String): Pair<String, String> {
        val lastDot = fullName.lastIndexOf('.')
        return if (lastDot > 0 && lastDot < fullName.length - 1) {
            fullName.substring(0, lastDot) to fullName.substring(lastDot + 1)
        } else {
            fullName to fallbackFormat.lowercase(Locale.ROOT).trim().trimStart('.')
        }
    }

    suspend fun readTags(context: Context, song: Song): EditableAudioTags = withContext(Dispatchers.IO) {
        val fullName = resolveDisplayFileName(context, song)
        val (baseName, ext) = splitFileName(fullName, song.format)
        val isSaf = try {
            DocumentsContract.isDocumentUri(context, song.uri)
        } catch (_: Throwable) {
            false
        }

        var tagTitle = ""
        var tagArtist = ""
        var tagAlbum = ""
        var tagAlbumArtist = ""
        var tagGenre = ""
        var tagYear = ""
        var tagTrack = ""

        var tempFile: File? = null
        try {
            val fileToRead = if (song.path.isNotBlank()) {
                val localFile = File(song.path)
                if (localFile.exists() && localFile.canRead()) localFile else null
            } else {
                null
            } ?: run {
                val suffix = if (ext.isNotBlank()) ".$ext" else ".tmp"
                val tmp = File(context.cacheDir, "tag_read_${System.currentTimeMillis()}$suffix")
                context.contentResolver.openInputStream(song.uri)?.use { input ->
                    tmp.outputStream().use { output -> input.copyTo(output) }
                }
                if (tmp.exists() && tmp.length() > 0L) {
                    tempFile = tmp
                    tmp
                } else {
                    tmp.delete()
                    null
                }
            }

            if (fileToRead != null) {
                val audioFile = AudioFileIO.read(fileToRead)
                val tag = audioFile.tag
                if (tag != null) {
                    tagTitle = runCatching { tag.getFirst(FieldKey.TITLE) }.getOrNull()?.trim().orEmpty()
                    tagArtist = runCatching { tag.getFirst(FieldKey.ARTIST) }.getOrNull()?.trim().orEmpty()
                    tagAlbum = runCatching { tag.getFirst(FieldKey.ALBUM) }.getOrNull()?.trim().orEmpty()
                    tagAlbumArtist = runCatching { tag.getFirst(FieldKey.ALBUM_ARTIST) }.getOrNull()?.trim().orEmpty()
                    tagGenre = runCatching { tag.getFirst(FieldKey.GENRE) }.getOrNull()?.trim().orEmpty()
                    tagYear = runCatching { tag.getFirst(FieldKey.YEAR) }.getOrNull()?.trim().orEmpty()
                    tagTrack = runCatching { tag.getFirst(FieldKey.TRACK) }.getOrNull()?.trim().orEmpty()
                }
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to read embedded tags for ${song.title}: ${t.message}")
        } finally {
            try {
                tempFile?.delete()
            } catch (_: Throwable) {
            }
        }

        val resolvedTrack = tagTrack.substringBefore('/').trim().ifBlank {
            if (song.trackNumber > 0) song.trackNumber.toString() else ""
        }

        EditableAudioTags(
            title = tagTitle.ifBlank { song.title },
            artist = tagArtist.ifBlank { song.artist },
            album = tagAlbum.ifBlank { song.album },
            albumArtist = tagAlbumArtist,
            genre = tagGenre.ifBlank { song.genre.orEmpty() },
            year = tagYear,
            trackNumber = resolvedTrack,
            fileNameWithoutExt = baseName,
            fileExtension = ext,
            isSafDocument = isSaf
        )
    }

    private fun setOrDeleteField(tag: org.jaudiotagger.tag.Tag, key: FieldKey, value: String) {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) {
            runCatching { tag.deleteField(key) }
        } else {
            try {
                tag.setField(key, trimmed)
            } catch (_: Throwable) {
                runCatching {
                    tag.deleteField(key)
                    tag.addField(key, trimmed)
                }
            }
        }
    }

    private fun createCompressedCoverTempFile(context: Context, coverUri: Uri): File? {
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(coverUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
            }
            var inSample = 1
            while (boundsOpts.outWidth / (inSample * 2) >= 1024 && boundsOpts.outHeight / (inSample * 2) >= 1024) {
                inSample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = inSample }
            val decoded = context.contentResolver.openInputStream(coverUri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return null

            val maxDim = 1024
            val scaled = if (decoded.width > maxDim || decoded.height > maxDim) {
                val ratio = decoded.width.toFloat() / decoded.height.toFloat().coerceAtLeast(1f)
                val targetW = if (ratio >= 1f) maxDim else (maxDim * ratio).toInt().coerceAtLeast(1)
                val targetH = if (ratio >= 1f) (maxDim / ratio).toInt().coerceAtLeast(1) else maxDim
                Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }

            val outStream = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 90, outStream)
            val jpegBytes = outStream.toByteArray()
            if (scaled != decoded) scaled.recycle()
            decoded.recycle()

            val jpgFile = File(context.cacheDir, "tag_cover_${System.currentTimeMillis()}.jpg")
            jpgFile.writeBytes(jpegBytes)
            jpgFile
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to prepare cover artwork for embedding: ${t.message}")
            null
        }
    }

    private fun applyTagsToFile(context: Context, targetFile: File, request: TagEditRequest): Pair<Boolean, Boolean> {
        var coverTemp: File? = null
        var wroteTags = false
        var embeddedCover = request.newCoverUri == null
        try {
            val audioFile = AudioFileIO.read(targetFile)
            val tag = audioFile.tagOrCreateAndSetDefault
            setOrDeleteField(tag, FieldKey.TITLE, request.title)
            setOrDeleteField(tag, FieldKey.ARTIST, request.artist)
            setOrDeleteField(tag, FieldKey.ALBUM, request.album)
            setOrDeleteField(tag, FieldKey.ALBUM_ARTIST, request.albumArtist)
            setOrDeleteField(tag, FieldKey.GENRE, request.genre)
            setOrDeleteField(tag, FieldKey.YEAR, request.year)
            setOrDeleteField(tag, FieldKey.TRACK, request.trackNumber)

            if (request.newCoverUri != null) {
                coverTemp = createCompressedCoverTempFile(context, request.newCoverUri)
                if (coverTemp != null && coverTemp.exists()) {
                    try {
                        val artwork = StandardArtwork.createArtworkFromFile(coverTemp)
                        tag.deleteArtworkField()
                        tag.setField(artwork)
                        embeddedCover = true
                    } catch (t: Throwable) {
                        Log.w(TAG, "Could not embed artwork into ${targetFile.name}: ${t.message}")
                        embeddedCover = false
                    }
                }
            }

            audioFile.commit()
            wroteTags = true
        } catch (t: Throwable) {
            Log.w(TAG, "AudioFileIO commit failed for ${targetFile.name}: ${t.message}")
            wroteTags = false
        } finally {
            try {
                coverTemp?.delete()
            } catch (_: Throwable) {
            }
        }
        return wroteTags to embeddedCover
    }

    private fun evictCoilCache(context: Context, song: Song, finalUri: Uri) {
        try {
            val loader = Coil.imageLoader(context)
            loader.memoryCache?.clear()
            val diskCache = loader.diskCache
            if (diskCache != null) {
                listOfNotNull(
                    song.coverUrl,
                    song.albumArtUri?.toString(),
                    song.uri.toString(),
                    finalUri.toString()
                ).distinct().forEach { key ->
                    runCatching { diskCache.remove(key) }
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun queryMediaStorePath(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(MediaStore.Audio.Media.DATA),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(MediaStore.Audio.Media.DATA)
                    if (idx >= 0) c.getString(idx)?.takeIf { it.isNotBlank() } else null
                } else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun saveTagsAndRename(
        context: Context,
        song: Song,
        request: TagEditRequest
    ): TagEditResult = withContext(Dispatchers.IO) {
        val originalFullName = resolveDisplayFileName(context, song)
        val (originalBase, ext) = splitFileName(originalFullName, song.format)
        val desiredBase = sanitizeFileName(request.fileNameWithoutExt).ifBlank { originalBase }
        val desiredFullName = if (ext.isNotBlank()) "$desiredBase.$ext" else desiredBase
        val wantsRename = desiredFullName != originalFullName

        var finalUri = song.uri
        var finalPath = song.path
        var wroteTags = false
        var embeddedCover = request.newCoverUri == null
        var renamed = false

        val isSafDoc = try {
            DocumentsContract.isDocumentUri(context, song.uri)
        } catch (_: Throwable) {
            false
        }
        val localFile = if (song.path.isNotBlank()) File(song.path) else null
        val isDirectWritable = localFile != null && localFile.exists() && localFile.canWrite() && !isSafDoc

        val tempSuffix = if (ext.isNotBlank()) ".$ext" else ".tmp"

        if (isSafDoc) {
            val tempFile = File(context.cacheDir, "tag_edit_${System.currentTimeMillis()}$tempSuffix")
            try {
                context.contentResolver.openInputStream(song.uri)?.use { input ->
                    tempFile.outputStream().use { output -> input.copyTo(output) }
                }
                if (tempFile.exists() && tempFile.length() > 0L) {
                    val (tagsOk, artOk) = applyTagsToFile(context, tempFile, request)
                    wroteTags = tagsOk
                    embeddedCover = artOk
                    if (tagsOk) {
                        context.contentResolver.openOutputStream(song.uri, "wt")?.use { output ->
                            tempFile.inputStream().use { input -> input.copyTo(output) }
                        }
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "SAF tag write failed for ${song.uri}: ${t.message}")
                wroteTags = false
            } finally {
                runCatching { tempFile.delete() }
            }

            if (wantsRename) {
                try {
                    val renamedUri = DocumentsContract.renameDocument(
                        context.contentResolver,
                        song.uri,
                        desiredFullName
                    )
                    if (renamedUri != null) {
                        finalUri = renamedUri
                        renamed = true
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "SAF rename failed for ${song.uri}: ${t.message}")
                }
            }
        } else if (isDirectWritable && localFile != null) {
            val oldPath = localFile.absolutePath
            val targetFile = if (wantsRename && localFile.parentFile != null) {
                File(localFile.parentFile, desiredFullName)
            } else {
                localFile
            }
            if (wantsRename && targetFile.exists() && targetFile.canonicalPath != localFile.canonicalPath) {
                return@withContext TagEditResult.Error(context.getString(R.string.file_rename_conflict))
            }

            val (directOk, directArtOk) = applyTagsToFile(context, localFile, request)
            if (directOk) {
                wroteTags = true
                embeddedCover = directArtOk
            } else {
                val tempFile = File(context.cacheDir, "tag_edit_${System.currentTimeMillis()}$tempSuffix")
                try {
                    localFile.copyTo(tempFile, overwrite = true)
                    val (tmpOk, tmpArtOk) = applyTagsToFile(context, tempFile, request)
                    if (tmpOk) {
                        tempFile.copyTo(localFile, overwrite = true)
                        wroteTags = true
                        embeddedCover = tmpArtOk
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Fallback temp tag write failed for $oldPath: ${t.message}")
                } finally {
                    runCatching { tempFile.delete() }
                }
            }

            if (wantsRename && localFile.parentFile != null) {
                try {
                    if (localFile.renameTo(targetFile)) {
                        finalPath = targetFile.absolutePath
                        if (song.uri.scheme == "file") {
                            finalUri = Uri.fromFile(targetFile)
                        }
                        renamed = true
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Direct rename failed for $oldPath: ${t.message}")
                }
            }

            if (song.uri.scheme == "content" && song.uri.authority == MediaStore.AUTHORITY) {
                try {
                    val values = ContentValues().apply {
                        if (renamed) {
                            put(MediaStore.Audio.Media.DISPLAY_NAME, desiredFullName)
                        }
                        if (request.title.isNotBlank()) put(MediaStore.Audio.Media.TITLE, request.title.trim())
                        if (request.artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, request.artist.trim())
                        if (request.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, request.album.trim())
                    }
                    context.contentResolver.update(song.uri, values, null, null)
                } catch (_: Throwable) {
                }
            }

            try {
                val scanPaths = if (renamed) arrayOf(oldPath, finalPath) else arrayOf(finalPath)
                MediaScannerConnection.scanFile(context, scanPaths, null, null)
            } catch (_: Throwable) {
            }
        } else if (song.uri.scheme == "content") {
            val contentResolver = context.contentResolver
            try {
                contentResolver.openFileDescriptor(song.uri, "rw")?.close()
            } catch (sec: SecurityException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val pendingIntent = MediaStore.createWriteRequest(contentResolver, listOf(song.uri))
                    return@withContext TagEditResult.NeedsWritePermission(pendingIntent.intentSender)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && sec is RecoverableSecurityException) {
                    return@withContext TagEditResult.NeedsWritePermission(sec.userAction.actionIntent.intentSender)
                } else {
                    Log.w(TAG, "No write permission for ${song.uri}: ${sec.message}")
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Probe rw failed for ${song.uri}: ${t.message}")
            }

            var canWriteContent = false
            try {
                contentResolver.openFileDescriptor(song.uri, "rw")?.use { canWriteContent = true }
            } catch (_: Throwable) {
                canWriteContent = false
            }

            if (canWriteContent) {
                val tempFile = File(context.cacheDir, "tag_edit_${System.currentTimeMillis()}$tempSuffix")
                try {
                    contentResolver.openInputStream(song.uri)?.use { input ->
                        tempFile.outputStream().use { output -> input.copyTo(output) }
                    }
                    if (tempFile.exists() && tempFile.length() > 0L) {
                        val (tagsOk, artOk) = applyTagsToFile(context, tempFile, request)
                        wroteTags = tagsOk
                        embeddedCover = artOk
                        if (tagsOk) {
                            contentResolver.openOutputStream(song.uri, "wt")?.use { output ->
                                tempFile.inputStream().use { input -> input.copyTo(output) }
                            }
                        }
                    }
                } catch (sec: SecurityException) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        runCatching { tempFile.delete() }
                        val pendingIntent = MediaStore.createWriteRequest(contentResolver, listOf(song.uri))
                        return@withContext TagEditResult.NeedsWritePermission(pendingIntent.intentSender)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "ContentStream tag write failed for ${song.uri}: ${t.message}")
                    wroteTags = false
                } finally {
                    runCatching { tempFile.delete() }
                }

                try {
                    val values = ContentValues().apply {
                        if (wantsRename) {
                            put(MediaStore.Audio.Media.DISPLAY_NAME, desiredFullName)
                        }
                        if (request.title.isNotBlank()) put(MediaStore.Audio.Media.TITLE, request.title.trim())
                        if (request.artist.isNotBlank()) put(MediaStore.Audio.Media.ARTIST, request.artist.trim())
                        if (request.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, request.album.trim())
                    }
                    val updatedRows = contentResolver.update(song.uri, values, null, null)
                    if (wantsRename && updatedRows > 0) {
                        renamed = true
                        queryMediaStorePath(context, song.uri)?.let { newPath ->
                            finalPath = newPath
                        }
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "MediaStore update/rename failed for ${song.uri}: ${t.message}")
                }

                if (finalPath.isNotBlank()) {
                    runCatching {
                        val paths = if (song.path.isNotBlank() && song.path != finalPath) {
                            arrayOf(song.path, finalPath)
                        } else {
                            arrayOf(finalPath)
                        }
                        MediaScannerConnection.scanFile(context, paths, null, null)
                    }
                }
            }
        }

        val cleanTitle = request.title.trim().ifBlank { song.title }
        val cleanArtist = request.artist.trim().ifBlank { song.artist }
        val cleanAlbum = request.album.trim().ifBlank { song.album }
        val cleanGenre = request.genre.trim().ifBlank { null }
        val parsedTrack = request.trackNumber.trim().substringBefore('/').toIntOrNull() ?: song.trackNumber

        val metadataManager = MetadataManager(context)
        var savedCoverUrl = song.coverUrl
        if (wroteTags) {
            if (request.newCoverUri != null && !embeddedCover) {
                metadataManager.updateSongMetadata(
                    songId = song.id,
                    title = cleanTitle,
                    artist = cleanArtist,
                    album = cleanAlbum,
                    genre = cleanGenre,
                    coverUri = request.newCoverUri.toString()
                )
                savedCoverUrl = request.newCoverUri.toString()
            } else {
                metadataManager.clearMetadataOverride(song.id)
                if (request.newCoverUri != null && embeddedCover) {
                    savedCoverUrl = null
                }
            }
            evictCoilCache(context, song, finalUri)
        } else {
            metadataManager.updateSongMetadata(
                songId = song.id,
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                genre = cleanGenre,
                coverUri = request.newCoverUri?.toString()
            )
            if (request.newCoverUri != null) {
                savedCoverUrl = request.newCoverUri.toString()
            }
        }

        val updatedSong = song.copy(
            title = cleanTitle,
            artist = cleanArtist,
            album = cleanAlbum,
            genre = cleanGenre ?: song.genre,
            trackNumber = parsedTrack,
            path = finalPath,
            uri = finalUri,
            coverUrl = savedCoverUrl
        )

        LyricsStorageManager.getInstance(context).migrateLyricsOffset(song, updatedSong)

        TagEditResult.Success(
            updatedSong = updatedSong,
            wroteToFile = wroteTags || renamed,
            renamed = renamed
        )
    }
}

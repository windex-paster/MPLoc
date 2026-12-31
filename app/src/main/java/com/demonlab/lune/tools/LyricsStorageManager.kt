package com.demonlab.lune.tools

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.util.Locale
import java.util.regex.Pattern

data class LyricBackupItem(
    val songTitle: String,
    val songArtist: String,
    val lrcContent: String
)

class LyricsStorageManager private constructor(private val context: Context) {

    private val lyricsDir: File by lazy {
        File(context.filesDir, "lyrics").apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    private val onlineCacheDir: File by lazy {
        File(context.filesDir, "lyrics_cache").apply {
            if (!exists()) {
                mkdirs()
            }
        }
    }

    private val offsetPrefs by lazy {
        context.applicationContext.getSharedPreferences("lune_lyrics_offsets", Context.MODE_PRIVATE)
    }

    var offsetRevision by mutableIntStateOf(0)
        private set

    fun sanitizeForFileName(name: String): String {
        return name.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(100)
    }

    private fun offsetMetaKey(song: Song): String {
        val raw = "${song.artist.trim().lowercase(Locale.ROOT)}_${song.title.trim().lowercase(Locale.ROOT)}"
        return "offset_meta_${sanitizeForFileName(raw)}"
    }

    fun getCachedOnlineLyrics(song: Song): Pair<String, String?>? {
        val file = File(onlineCacheDir, "${song.id}.lrc")
        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        return try {
            val raw = file.readText(Charsets.UTF_8)
            if (raw.isBlank()) return null
            val firstLineEnd = raw.indexOf('\n')
            if (firstLineEnd > 0) {
                val firstLine = raw.substring(0, firstLineEnd).trim()
                if (firstLine.startsWith("[source:") && firstLine.endsWith("]")) {
                    val source = firstLine.removePrefix("[source:").removeSuffix("]").trim()
                    val body = raw.substring(firstLineEnd + 1).trim()
                    if (body.isNotBlank()) return body to source.ifBlank { null }
                } else if (firstLine.startsWith("//SOURCE:")) {
                    val source = firstLine.removePrefix("//SOURCE:").trim()
                    val body = raw.substring(firstLineEnd + 1).trim()
                    if (body.isNotBlank()) return body to source.ifBlank { null }
                }
            }
            raw.trim() to null
        } catch (e: Exception) {
            Log.e("LyricsStorageManager", "Error reading cached online lyrics: ${file.name}", e)
            null
        }
    }

    fun saveCachedOnlineLyrics(song: Song, content: String, source: String) {
        try {
            if (!onlineCacheDir.exists()) onlineCacheDir.mkdirs()
            val file = File(onlineCacheDir, "${song.id}.lrc")
            file.writeText("[source:$source]\n${content.trim()}", Charsets.UTF_8)
        } catch (e: Exception) {
            Log.e("LyricsStorageManager", "Error caching online lyrics for ${song.title}", e)
        }
    }

    fun clearCachedOnlineLyrics(song: Song) {
        try {
            val file = File(onlineCacheDir, "${song.id}.lrc")
            if (file.exists()) file.delete()
        } catch (e: Exception) {
            Log.e("LyricsStorageManager", "Error clearing cached online lyrics for ${song.title}", e)
        }
    }

    fun getLyricsOffset(songId: Long): Long {
        return offsetPrefs.getLong("offset_$songId", 0L)
    }

    fun getLyricsOffset(song: Song): Long {
        val idKey = "offset_${song.id}"
        if (offsetPrefs.contains(idKey)) {
            return offsetPrefs.getLong(idKey, 0L)
        }
        return offsetPrefs.getLong(offsetMetaKey(song), 0L)
    }

    fun saveLyricsOffset(songId: Long, offsetMs: Long) {
        if (offsetMs == 0L) {
            offsetPrefs.edit().remove("offset_$songId").apply()
        } else {
            offsetPrefs.edit().putLong("offset_$songId", offsetMs).apply()
        }
        offsetRevision++
    }

    fun saveLyricsOffset(song: Song, offsetMs: Long) {
        val idKey = "offset_${song.id}"
        val metaKey = offsetMetaKey(song)
        offsetPrefs.edit().apply {
            if (offsetMs == 0L) {
                remove(idKey)
                remove(metaKey)
            } else {
                putLong(idKey, offsetMs)
                putLong(metaKey, offsetMs)
            }
        }.apply()
        offsetRevision++
    }

    fun migrateLyricsOffset(oldSong: Song, newSong: Song) {
        val existingOffset = getLyricsOffset(oldSong)
        if (existingOffset != 0L) {
            saveLyricsOffset(newSong, existingOffset)
        }
    }

    fun getCustomLyrics(song: Song): String? {
        // 1. By ID
        val idFile = File(lyricsDir, "${song.id}.lrc")
        if (idFile.exists() && idFile.isFile && idFile.length() > 0) {
            try {
                val content = CharsetUtils.readText(idFile)
                if (content.isNotBlank()) return content
            } catch (e: Exception) {
                Log.e("LyricsStorageManager", "Error reading lyrics file: ${idFile.name}", e)
            }
        }

        // 2. By Artist + Title sanitized
        val artistTitleFile = File(lyricsDir, "${sanitizeForFileName("${song.artist}_${song.title}")}.lrc")
        if (artistTitleFile.exists() && artistTitleFile.isFile && artistTitleFile.length() > 0) {
            try {
                val content = CharsetUtils.readText(artistTitleFile)
                if (content.isNotBlank()) return content
            } catch (e: Exception) {
                Log.e("LyricsStorageManager", "Error reading lyrics file: ${artistTitleFile.name}", e)
            }
        }

        return null
    }

    fun hasSidecarLrc(song: Song): Boolean {
        if (MurglarBridge.isMurglarSong(song) || song.path.isBlank()) return false
        return try {
            val songFile = File(song.path)
            val parentDir = songFile.parentFile ?: return false
            val baseName = songFile.nameWithoutExtension
            if (baseName.isBlank()) return false
            val lower = File(parentDir, "$baseName.lrc")
            val upper = File(parentDir, "$baseName.LRC")
            (lower.exists() && lower.isFile && lower.length() > 0L) ||
                (upper.exists() && upper.isFile && upper.length() > 0L)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Saves or overwrites a sidecar .lrc file directly in the track's folder.
     * Uses a 3-tier strategy so it works across Android versions and Scoped Storage:
     * 1) Direct java.io.File write (overwrites existing .lrc/.LRC or creates .lrc)
     * 2) Persisted SAF DocumentFile tree write (if the track folder is inside a granted SAF tree)
     * 3) MediaStore.Files update/insert (API 29+)
     */
    fun saveSidecarLrc(song: Song, content: String, source: String? = null): Boolean {
        if (content.isBlank() || MurglarBridge.isMurglarSong(song) || song.path.isBlank()) {
            return false
        }
        val songFile = File(song.path)
        val parentDir = songFile.parentFile ?: return false
        val baseName = songFile.nameWithoutExtension
        if (baseName.isBlank()) return false

        val cleanBody = extractSourceAndBody(content).first.trim()
        if (cleanBody.isBlank()) return false
        val withMeta = ensureMetadataHeaders(cleanBody, song.title, song.artist)
        val finalContent = if (!source.isNullOrBlank()) {
            "[source:${source.trim()}]\n$withMeta"
        } else {
            withMeta
        }

        // 1. Direct filesystem write
        try {
            if (parentDir.exists() && parentDir.isDirectory) {
                val lowerFile = File(parentDir, "$baseName.lrc")
                val upperFile = File(parentDir, "$baseName.LRC")
                val targetFile = when {
                    lowerFile.exists() && lowerFile.isFile -> lowerFile
                    upperFile.exists() && upperFile.isFile -> upperFile
                    else -> lowerFile
                }
                targetFile.writeText(finalContent, Charsets.UTF_8)
                if (targetFile.exists() && targetFile.length() > 0L) {
                    Log.d("LyricsStorageManager", "Saved sidecar .lrc directly: ${targetFile.absolutePath}")
                    return true
                }
            }
        } catch (e: Throwable) {
            Log.d("LyricsStorageManager", "Direct sidecar .lrc write failed (${e.message}), trying SAF/MediaStore")
        }

        // 2. SAF DocumentFile tree write
        if (writeSidecarViaSaf(parentDir.absolutePath, baseName, finalContent)) {
            return true
        }

        // 3. MediaStore.Files fallback (Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            if (writeSidecarViaMediaStore(parentDir.absolutePath, baseName, finalContent)) {
                return true
            }
        }

        return false
    }

    private fun resolveTreeUriToFilesystemPath(treeUri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(treeUri) ?: return null
            val parts = docId.split(":", limit = 2)
            if (parts.isEmpty()) return null
            val volume = parts[0]
            val rel = parts.getOrNull(1)?.trim('/') ?: ""
            val root = if (volume.equals("primary", ignoreCase = true)) {
                Environment.getExternalStorageDirectory().absolutePath
            } else {
                "/storage/$volume"
            }
            if (rel.isEmpty()) root else "$root/$rel"
        } catch (_: Throwable) {
            null
        }
    }

    private fun writeSidecarViaSaf(parentPath: String, baseName: String, content: String): Boolean {
        return try {
            val settings = SettingsManager.getInstance(context)
            val candidateUris = LinkedHashSet<Uri>()
            settings.musicFolderUri?.let { runCatching { Uri.parse(it) }.getOrNull() }?.let { candidateUris.add(it) }
            settings.murglarDownloadFolderUri?.let { runCatching { Uri.parse(it) }.getOrNull() }?.let { candidateUris.add(it) }
            settings.murglarTreeUris.forEach { raw ->
                runCatching { Uri.parse(raw) }.getOrNull()?.let { candidateUris.add(it) }
            }
            context.contentResolver.persistedUriPermissions
                .filter { it.isWritePermission }
                .forEach { candidateUris.add(it.uri) }

            val normalizedParent = parentPath.trimEnd('/')
            for (treeUri in candidateUris) {
                val treeFsPath = resolveTreeUriToFilesystemPath(treeUri)?.trimEnd('/') ?: continue
                val matchesExact = normalizedParent.equals(treeFsPath, ignoreCase = true)
                val matchesChild = normalizedParent.startsWith("$treeFsPath/", ignoreCase = true)
                if (!matchesExact && !matchesChild) continue

                var currentDir = DocumentFile.fromTreeUri(context, treeUri) ?: continue
                if (matchesChild) {
                    val relSegments = normalizedParent.substring(treeFsPath.length + 1)
                        .split('/')
                        .filter { it.isNotBlank() }
                    var foundAll = true
                    for (segment in relSegments) {
                        val next = currentDir.findFile(segment)
                            ?: currentDir.listFiles().firstOrNull { it.isDirectory && it.name.equals(segment, ignoreCase = true) }
                        if (next == null || !next.isDirectory) {
                            foundAll = false
                            break
                        }
                        currentDir = next
                    }
                    if (!foundAll) continue
                }

                val existing = currentDir.findFile("$baseName.lrc")
                    ?: currentDir.findFile("$baseName.LRC")
                    ?: currentDir.listFiles().firstOrNull {
                        it.isFile && (it.name.equals("$baseName.lrc", ignoreCase = true))
                    }
                val targetDoc = existing
                    ?: currentDir.createFile("application/octet-stream", "$baseName.lrc")
                    ?: continue

                context.contentResolver.openOutputStream(targetDoc.uri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: continue
                Log.d("LyricsStorageManager", "Saved sidecar .lrc via SAF: ${targetDoc.uri}")
                return true
            }
            false
        } catch (e: Throwable) {
            Log.w("LyricsStorageManager", "SAF sidecar .lrc write failed: ${e.message}")
            false
        }
    }

    private fun writeSidecarViaMediaStore(parentPath: String, baseName: String, content: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            val extRoot = Environment.getExternalStorageDirectory().absolutePath.trimEnd('/')
            val normalizedParent = parentPath.trimEnd('/')
            if (!normalizedParent.startsWith("$extRoot/", ignoreCase = true)) return false
            val relativePath = normalizedParent.substring(extRoot.length + 1).trim('/') + "/"
            val resolver = context.contentResolver
            val collection = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

            // Try to find and overwrite an existing .lrc file first
            val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND (${MediaStore.MediaColumns.DISPLAY_NAME} = ? OR ${MediaStore.MediaColumns.DISPLAY_NAME} = ?)"
            val selectionArgs = arrayOf(relativePath, "$baseName.lrc", "$baseName.LRC")
            var existingUri: Uri? = null
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val id = cursor.getLong(0)
                    existingUri = ContentUris.withAppendedId(collection, id)
                }
            }

            if (existingUri != null) {
                val overwritten = runCatching {
                    resolver.openOutputStream(existingUri!!, "wt")?.use { out ->
                        out.write(content.toByteArray(Charsets.UTF_8))
                        out.flush()
                        true
                    } ?: false
                }.getOrDefault(false)
                if (overwritten) {
                    Log.d("LyricsStorageManager", "Updated sidecar .lrc via MediaStore: $existingUri")
                    return true
                }
            }

            // Insert new .lrc entry
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$baseName.lrc")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val insertedUri = resolver.insert(collection, values) ?: return false
            try {
                resolver.openOutputStream(insertedUri, "wt")?.use { out ->
                    out.write(content.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: run {
                    resolver.delete(insertedUri, null, null)
                    return false
                }
                val finalizeValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(insertedUri, finalizeValues, null, null)
                Log.d("LyricsStorageManager", "Created sidecar .lrc via MediaStore: $insertedUri")
                true
            } catch (e: Throwable) {
                runCatching { resolver.delete(insertedUri, null, null) }
                false
            }
        } catch (e: Throwable) {
            Log.w("LyricsStorageManager", "MediaStore sidecar .lrc write failed: ${e.message}")
            false
        }
    }

    fun saveLyrics(song: Song, content: String): Boolean {
        return try {
            if (!lyricsDir.exists()) lyricsDir.mkdirs()

            // Ensure title/artist tags are included if not present
            val processedContent = ensureMetadataHeaders(content, song.title, song.artist)

            // Save by ID
            val idFile = File(lyricsDir, "${song.id}.lrc")
            idFile.writeText(processedContent, Charsets.UTF_8)

            // Save by Artist_Title
            val artistTitleFile = File(lyricsDir, "${sanitizeForFileName("${song.artist}_${song.title}")}.lrc")
            artistTitleFile.writeText(processedContent, Charsets.UTF_8)

            // Also save/update sidecar .lrc in the track's folder
            saveSidecarLrc(song, processedContent, source = null)

            // Trigger auto-sync backup if active
            PlaylistBackupManager(context).triggerAutoSync()
            true
        } catch (e: Exception) {
            Log.e("LyricsStorageManager", "Error saving lyrics for ${song.title}", e)
            false
        }
    }

    fun deleteCustomLyrics(song: Song): Boolean {
        return try {
            var deleted = false
            val idFile = File(lyricsDir, "${song.id}.lrc")
            if (idFile.exists()) {
                deleted = idFile.delete() || deleted
            }
            val artistTitleFile = File(lyricsDir, "${sanitizeForFileName("${song.artist}_${song.title}")}.lrc")
            if (artistTitleFile.exists()) {
                deleted = artistTitleFile.delete() || deleted
            }

            // Trigger auto-sync backup if active
            PlaylistBackupManager(context).triggerAutoSync()
            deleted
        } catch (e: Exception) {
            Log.e("LyricsStorageManager", "Error deleting lyrics for ${song.title}", e)
            false
        }
    }

    fun hasCustomLyrics(song: Song): Boolean {
        val idFile = File(lyricsDir, "${song.id}.lrc")
        if (idFile.exists() && idFile.length() > 0) return true
        val artistTitleFile = File(lyricsDir, "${sanitizeForFileName("${song.artist}_${song.title}")}.lrc")
        return artistTitleFile.exists() && artistTitleFile.length() > 0
    }

    fun getAllCustomLyrics(): List<LyricBackupItem> {
        val results = mutableListOf<LyricBackupItem>()
        val seenKey = mutableSetOf<String>()

        val files = lyricsDir.listFiles { f -> f.isFile && f.name.endsWith(".lrc", ignoreCase = true) }
            ?: return emptyList()

        for (file in files) {
            try {
                val content = CharsetUtils.readText(file)
                if (content.isBlank()) continue

                val (title, artist) = extractTitleAndArtist(content, file.nameWithoutExtension)
                val key = "${artist.lowercase()}_${title.lowercase()}"
                if (key !in seenKey && title.isNotBlank()) {
                    seenKey.add(key)
                    results.add(LyricBackupItem(songTitle = title, songArtist = artist, lrcContent = content))
                }
            } catch (e: Exception) {
                Log.e("LyricsStorageManager", "Failed to parse lyric file for backup: ${file.name}", e)
            }
        }
        return results
    }

    fun restoreCustomLyrics(items: List<LyricBackupItem>, allSongs: List<Song> = emptyList()) {
        if (!lyricsDir.exists()) lyricsDir.mkdirs()

        val songsLookup = allSongs.associateBy {
            "${it.artist.trim().lowercase()}_${it.title.trim().lowercase()}"
        }

        for (item in items) {
            try {
                val content = ensureMetadataHeaders(item.lrcContent, item.songTitle, item.songArtist)

                // Save by Artist_Title
                val artistTitleFile = File(lyricsDir, "${sanitizeForFileName("${item.songArtist}_${item.songTitle}")}.lrc")
                artistTitleFile.writeText(content, Charsets.UTF_8)

                // If matched to a library song, also save by ID
                val key = "${item.songArtist.trim().lowercase()}_${item.songTitle.trim().lowercase()}"
                songsLookup[key]?.let { matchedSong ->
                    val idFile = File(lyricsDir, "${matchedSong.id}.lrc")
                    idFile.writeText(content, Charsets.UTF_8)
                }
            } catch (e: Exception) {
                Log.e("LyricsStorageManager", "Error restoring lyrics for ${item.songTitle}", e)
            }
        }
    }

    private fun ensureMetadataHeaders(content: String, title: String, artist: String): String {
        var result = content
        val hasTitle = Pattern.compile("^\\[ti:.*?\\]", Pattern.CASE_INSENSITIVE or Pattern.MULTILINE).matcher(result).find()
        val hasArtist = Pattern.compile("^\\[ar:.*?\\]", Pattern.CASE_INSENSITIVE or Pattern.MULTILINE).matcher(result).find()

        val prefixBuilder = java.lang.StringBuilder()
        if (!hasTitle && title.isNotBlank()) {
            prefixBuilder.append("[ti:").append(title).append("]\n")
        }
        if (!hasArtist && artist.isNotBlank()) {
            prefixBuilder.append("[ar:").append(artist).append("]\n")
        }

        return prefixBuilder.toString() + result
    }

    private fun extractTitleAndArtist(content: String, fallbackName: String): Pair<String, String> {
        var title = ""
        var artist = ""

        val tiMatcher = Pattern.compile("\\[ti:\\s*(.*?)\\]", Pattern.CASE_INSENSITIVE).matcher(content)
        if (tiMatcher.find()) {
            title = tiMatcher.group(1)?.trim() ?: ""
        }

        val arMatcher = Pattern.compile("\\[ar:\\s*(.*?)\\]", Pattern.CASE_INSENSITIVE).matcher(content)
        if (arMatcher.find()) {
            artist = arMatcher.group(1)?.trim() ?: ""
        }

        if (title.isBlank()) {
            val parts = fallbackName.split("_")
            if (parts.size >= 2) {
                artist = parts[0]
                title = parts.drop(1).joinToString("_")
            } else {
                title = fallbackName
            }
        }

        return Pair(title, artist)
    }

    companion object {
        @Volatile
        private var instance: LyricsStorageManager? = null

        fun getInstance(context: Context): LyricsStorageManager {
            return instance ?: synchronized(this) {
                instance ?: LyricsStorageManager(context.applicationContext).also { instance = it }
            }
        }

        fun formatLrcTimestamp(timeMs: Long): String {
            val safeMs = timeMs.coerceAtLeast(0L)
            val totalSeconds = safeMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            val centis = (safeMs % 1000) / 10
            return String.format(Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
        }

        private val TIME_TAG_REGEX = Regex("[\\[<]\\d{1,2}:\\d{2}[.:]\\d{1,3}[\\]>]")

        fun extractSourceAndBody(raw: String): Pair<String, String?> {
            val trimmed = raw.trimStart('\uFEFF').trim()
            if (trimmed.isBlank()) return "" to null
            val firstLineEnd = trimmed.indexOf('\n')
            if (firstLineEnd > 0) {
                val firstLine = trimmed.substring(0, firstLineEnd).trim()
                if (firstLine.startsWith("[source:", ignoreCase = true) && firstLine.endsWith("]")) {
                    val source = firstLine.substring(8, firstLine.length - 1).trim()
                    val body = trimmed.substring(firstLineEnd + 1).trim()
                    return body to source.ifBlank { null }
                } else if (firstLine.startsWith("//SOURCE:", ignoreCase = true)) {
                    val source = firstLine.substring(9).trim()
                    val body = trimmed.substring(firstLineEnd + 1).trim()
                    return body to source.ifBlank { null }
                }
            }
            return trimmed to null
        }

        fun stripTimestamps(rawLyrics: String): String {
            return rawLyrics.lines()
                .filterNot { line ->
                    val t = line.trimStart()
                    t.startsWith("[ti:", ignoreCase = true) ||
                        t.startsWith("[ar:", ignoreCase = true) ||
                        t.startsWith("[al:", ignoreCase = true) ||
                        t.startsWith("[by:", ignoreCase = true) ||
                        t.startsWith("[offset:", ignoreCase = true) ||
                        t.startsWith("[source:", ignoreCase = true)
                }
                .map { line -> TIME_TAG_REGEX.replace(line, "").trim() }
                .joinToString("\n")
                .trim()
        }
    }
}

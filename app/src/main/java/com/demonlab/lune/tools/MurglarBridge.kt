package com.demonlab.lune.tools

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import com.demonlab.lune.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

enum class SearchSource(
    val id: String,
    val murglarTarget: MurglarTargetService? = null
) {
    LOCAL("local", null),
    MURGLAR_ALL("murglar_all", MurglarTargetService.ALL),
    YANDEX("yandex", MurglarTargetService.YANDEX),
    VK("vk", MurglarTargetService.VK),
    DEEZER("deezer", MurglarTargetService.DEEZER),
    ZVUK("zvuk", MurglarTargetService.ZVUK),
    SOUNDCLOUD("soundcloud", MurglarTargetService.SOUNDCLOUD),
    YOUTUBE_MUSIC("youtube_music", MurglarTargetService.YOUTUBE_MUSIC),
    TIDAL("tidal", MurglarTargetService.TIDAL),
    QOBUZ("qobuz", MurglarTargetService.QOBUZ),
    MURGLAR_PASS("murglar_pass", null);

    val isMurglarDirectSearch: Boolean
        get() = murglarTarget != null

    companion object {
        fun fromId(id: String?): SearchSource =
            entries.firstOrNull { it.id == id } ?: LOCAL
    }
}

data class OnlineTrackResult(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val coverUrl: String?,
    val targetUrl: String,
    val source: SearchSource
)

data class MurglarScanResult(
    val songs: List<Song>,
    val missingPremium: Boolean
)

data class MurglarDownloadResult(
    val displayName: String,
    val folderLabel: String,
    val savedFilePath: String?,
    val savedUri: Uri?
)

object MurglarBridge {
    private const val TAG = "MurglarBridge"
    const val MURGLAR_PACKAGE = "com.badmanners.murglar2"
    const val MURGLAR_AUTHORITY = "com.badmanners.murglar.provider.nodes"
    const val MURGLAR_ACTION_VIEW = "com.badmanners.murglar.action.VIEW"

    private const val CONNECT_TIMEOUT_MS = 6000
    private const val READ_TIMEOUT_MS = 7000
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    private val MURGLAR_PROJECTION = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME,
        DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE,
        DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_SUMMARY,
        "title",
        "artist",
        "album",
        "duration",
        "track",
        "year",
        "genre",
        "bitrate",
        "lyrics",
        "lyrics_synced"
    )

    private val SKIP_NODE_KEYWORDS = listOf(
        "radio", "flow", "wave", "search", "recommendations", "recommended", "similar", "mix", "station"
    )

    fun isMurglarInstalled(context: Context): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    MURGLAR_PACKAGE,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(MURGLAR_PACKAGE, 0)
            }
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun isMurglarUri(uri: Uri?): Boolean = uri?.authority == MURGLAR_AUTHORITY

    fun isMurglarSong(song: Song?): Boolean = isMurglarUri(song?.uri)

    fun buildMurglarInitialUri(): Uri =
        Uri.parse("content://$MURGLAR_AUTHORITY/root")

    fun buildMurglarPickerIntent(allowMultiple: Boolean = false): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "audio/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, buildMurglarInitialUri())
            }
        }
    }

    fun buildMurglarTreePickerIntent(): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                putExtra(DocumentsContract.EXTRA_INITIAL_URI, buildMurglarInitialUri())
            }
        }
    }

    fun buildDownloadFolderPickerIntent(context: Context): Intent {
        return Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(
                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val existing = SettingsManager.getInstance(context).murglarDownloadFolderUri
                if (!existing.isNullOrBlank()) {
                    runCatching { Uri.parse(existing) }.getOrNull()?.let {
                        putExtra(DocumentsContract.EXTRA_INITIAL_URI, it)
                    }
                }
            }
        }
    }

    fun addMurglarTree(context: Context, treeUri: Uri): Boolean {
        if (treeUri.authority != MURGLAR_AUTHORITY) {
            return false
        }
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (e: Throwable) {
            Log.w(TAG, "takePersistableUriPermission warning: ${e.message}")
        }
        val settings = SettingsManager.getInstance(context)
        val updated = settings.murglarTreeUris.toMutableSet()
        updated.add(treeUri.toString())
        settings.murglarTreeUris = updated
        return true
    }

    fun removeMurglarTree(context: Context, treeUriStr: String) {
        try {
            context.contentResolver.releasePersistableUriPermission(
                Uri.parse(treeUriStr),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {}
        val settings = SettingsManager.getInstance(context)
        val updated = settings.murglarTreeUris.toMutableSet()
        updated.remove(treeUriStr)
        settings.murglarTreeUris = updated
    }

    fun setDownloadFolder(context: Context, treeUri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Throwable) {
            Log.w(TAG, "takePersistableUriPermission for download folder failed: ${e.message}")
        }
        SettingsManager.getInstance(context).murglarDownloadFolderUri = treeUri.toString()
    }

    fun formatDownloadFolderLabel(context: Context, uriStr: String?): String {
        if (uriStr.isNullOrBlank()) {
            return context.getString(R.string.murglar_download_folder_default)
        }
        return runCatching {
            val uri = Uri.parse(uriStr)
            val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
                ?: uri.lastPathSegment
                ?: uriStr
            val clean = docId.substringAfter(":", docId).trim('/')
            if (clean.isBlank()) "Internal Storage" else clean
        }.getOrDefault(uriStr)
    }

    fun formatMurglarTreeLabel(treeUriStr: String): String {
        return runCatching {
            val uri = Uri.parse(treeUriStr)
            val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
                ?: uri.lastPathSegment
                ?: treeUriStr
            val parts = treeDocId.split("/").filter { it.isNotBlank() }
            if (parts.isEmpty()) return "Murglar"
            val serviceName = prettifyServiceId(parts.first())
            if (parts.size == 1) serviceName else "$serviceName • ${parts.drop(1).joinToString(" / ")}"
        }.getOrDefault("Murglar")
    }

    private fun prettifyServiceId(raw: String): String {
        return when (raw.lowercase(Locale.ROOT)) {
            "yandex", "yandex_music", "ym" -> "Яндекс Музыка"
            "vk", "vkontakte" -> "VK"
            "deezer" -> "Deezer"
            "soundcloud", "sc" -> "SoundCloud"
            "zvuk", "sberzvuk" -> "Звук"
            "youtube", "youtube_music", "ytm" -> "YouTube Music"
            "tidal" -> "Tidal"
            "qobuz" -> "Qobuz"
            "webdav" -> "WebDAV"
            else -> raw.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.getDefault()) else it.toString() }
        }
    }

    fun openUrlInMurglar(context: Context, url: String, fallbackQuery: String? = null): Boolean {
        if (isMurglarInstalled(context)) {
            val viewIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setPackage(MURGLAR_PACKAGE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(viewIntent)
                return true
            } catch (e: Throwable) {
                Log.w(TAG, "ACTION_VIEW to Murglar failed: ${e.message}")
            }

            val customViewIntent = Intent(MURGLAR_ACTION_VIEW).apply {
                setPackage(MURGLAR_PACKAGE)
                putExtra("uri", url)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(customViewIntent)
                return true
            } catch (e: Throwable) {
                Log.w(TAG, "murglar.action.VIEW failed: ${e.message}")
            }
        }

        if (!fallbackQuery.isNullOrBlank()) {
            return copyQueryAndOpenMurglar(context, fallbackQuery)
        }

        return try {
            val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(browserIntent)
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun copyQueryAndOpenMurglar(context: Context, query: String): Boolean {
        if (query.isNotBlank()) {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("MPLoc Search", query.trim()))
            } catch (_: Throwable) {}
        }
        val launch = context.packageManager.getLaunchIntentForPackage(MURGLAR_PACKAGE)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(launch)
                if (query.isNotBlank()) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.murglar_copied_open_hint),
                        Toast.LENGTH_LONG
                    ).show()
                }
                return true
            } catch (_: Throwable) {}
        }
        Toast.makeText(
            context,
            context.getString(R.string.murglar_status_not_installed),
            Toast.LENGTH_SHORT
        ).show()
        return false
    }

    /**
     * Copies [query] to clipboard, enqueues an auto-search task for [MurglarAutoSearchService]
     * targeting [targetService] (if the Accessibility helper is enabled), and opens Murglar.
     */
    fun launchMurglarAutoSearch(
        context: Context,
        targetService: MurglarTargetService,
        query: String
    ): Boolean {
        val cleaned = query.trim()
        if (cleaned.isNotEmpty()) {
            try {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("MPLoc Search", cleaned))
            } catch (_: Throwable) {}
        }

        val a11yActive = MurglarAutoSearchCoordinator.isServiceEnabled(context)
        if (a11yActive && cleaned.isNotEmpty()) {
            MurglarAutoSearchCoordinator.enqueue(targetService, cleaned)
        } else {
            MurglarAutoSearchCoordinator.clear()
        }

        val launch = context.packageManager.getLaunchIntentForPackage(MURGLAR_PACKAGE)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(launch)
                if (!a11yActive && cleaned.isNotEmpty()) {
                    Toast.makeText(
                        context,
                        context.getString(R.string.murglar_copied_open_hint),
                        Toast.LENGTH_LONG
                    ).show()
                }
                return true
            } catch (_: Throwable) {
                MurglarAutoSearchCoordinator.clear()
            }
        } else {
            MurglarAutoSearchCoordinator.clear()
        }

        Toast.makeText(
            context,
            context.getString(R.string.murglar_status_not_installed),
            Toast.LENGTH_SHORT
        ).show()
        return false
    }

    /**
     * Fetches synced or plain lyrics for a single Murglar Pass document URI on demand
     * (per Murglar DOCUMENT_PROVIDER contract, lyrics are only populated on single-document queries).
     */
    suspend fun fetchDocumentLyrics(context: Context, docUri: Uri): String? = withContext(Dispatchers.IO) {
        if (!isMurglarUri(docUri)) return@withContext null
        try {
            context.contentResolver.query(
                docUri,
                arrayOf("lyrics_synced", "lyrics"),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val synced = c.getStringSafe("lyrics_synced")?.trim()?.takeIf { it.isNotBlank() }
                    val plain = c.getStringSafe("lyrics")?.trim()?.takeIf { it.isNotBlank() }
                    return@withContext synced ?: plain
                }
            }
        } catch (e: Throwable) {
            Log.d(TAG, "fetchDocumentLyrics skipped: ${e.message}")
        }
        null
    }

    /**
     * Scans all user-connected Murglar Pass SAF trees (via NodesProvider) and builds native MPLoc [Song] objects.
     */
    fun scanConnectedMurglarTrees(context: Context): MurglarScanResult {
        val settings = SettingsManager.getInstance(context)
        val treeUris = settings.murglarTreeUris
        if (treeUris.isEmpty()) return MurglarScanResult(emptyList(), false)

        val collected = mutableListOf<Song>()
        var missingPremium = false
        val visitedDirs = HashSet<String>()

        for (treeUriStr in treeUris) {
            val treeUri = runCatching { Uri.parse(treeUriStr) }.getOrNull() ?: continue
            if (treeUri.authority != MURGLAR_AUTHORITY) continue

            val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: continue
            val folderLabel = "Murglar • ${formatMurglarTreeLabel(treeUriStr)}"
            var treeTrackCount = 0
            val maxTracksPerTree = 2000

            fun walk(parentDocId: String, depth: Int) {
                if (depth > 3 || treeTrackCount >= maxTracksPerTree) return
                val visitKey = "$treeUriStr|$parentDocId"
                if (!visitedDirs.add(visitKey)) return

                val childrenUri = try {
                    DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
                } catch (_: Throwable) {
                    return
                }

                val subDirs = mutableListOf<String>()
                try {
                    val cursor = queryWithFallback(context, childrenUri)
                    cursor?.use { c ->
                        while (c.moveToNext() && treeTrackCount < maxTracksPerTree) {
                            val docId = c.getStringSafe(DocumentsContract.Document.COLUMN_DOCUMENT_ID) ?: continue
                            if (docId == "no_premium") {
                                missingPremium = true
                                continue
                            }
                            val mime = c.getStringSafe(DocumentsContract.Document.COLUMN_MIME_TYPE).orEmpty()
                            if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                                val lowerId = docId.lowercase(Locale.ROOT)
                                val isInfiniteNode = SKIP_NODE_KEYWORDS.any { kw -> lowerId.contains(kw) }
                                if (!isInfiniteNode && depth < 3) {
                                    subDirs.add(docId)
                                }
                            } else if (mime.startsWith("audio/") || mime.isBlank() || mime == "application/octet-stream") {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                val song = cursorRowToSong(
                                    cursor = c,
                                    docId = docId,
                                    docUri = docUri,
                                    folderName = folderLabel
                                )
                                if (song != null) {
                                    collected.add(song)
                                    treeTrackCount++
                                }
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "Lost SAF permission for $treeUriStr: ${e.message}")
                } catch (e: Throwable) {
                    Log.w(TAG, "Failed scanning Murglar node $parentDocId: ${e.message}")
                }

                for (subId in subDirs) {
                    if (treeTrackCount >= maxTracksPerTree) break
                    walk(subId, depth + 1)
                }
            }

            walk(rootDocId, 0)
        }

        return MurglarScanResult(collected, missingPremium)
    }

    /**
     * Resolves a single track URI returned by Android's SAF picker (`ACTION_OPEN_DOCUMENT`),
     * including results picked via Murglar Pass's system SAF search across VK, Yandex, Deezer, Tidal, Qobuz, etc.
     */
    suspend fun resolveSingleDocument(context: Context, docUri: Uri): Song? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.takePersistableUriPermission(
                docUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        } catch (_: Throwable) {}

        if (isMurglarUri(docUri)) {
            val docId = runCatching { DocumentsContract.getDocumentId(docUri) }.getOrNull() ?: docUri.toString()
            val serviceId = docId.substringBefore("/", "Murglar")
            val folderLabel = "Murglar • ${prettifyServiceId(serviceId)}"
            try {
                queryWithFallback(context, docUri)?.use { c ->
                    if (c.moveToFirst()) {
                        return@withContext cursorRowToSong(c, docId, docUri, folderLabel)
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "resolveSingleDocument query failed: ${e.message}")
            }
        }

        return@withContext SongResolver.resolveSongFromUri(context, docUri, skipCacheLookup = true)
    }

    /**
     * Downloads a Murglar Pass track (or any content:// audio track) directly into the user's chosen download folder
     * (or `Music/MPLoc` by default), triggers MediaStore indexing, and saves lyrics if available.
     */
    suspend fun downloadSongToFolder(
        context: Context,
        song: Song,
        onProgress: (Float) -> Unit = {}
    ): Result<MurglarDownloadResult> = withContext(Dispatchers.IO) {
        try {
            val settings = SettingsManager.getInstance(context)
            val downloadTreeUriStr = settings.murglarDownloadFolderUri
            val folderLabel = formatDownloadFolderLabel(context, downloadTreeUriStr)

            val ext = resolveExtension(context, song)
            val mimeType = mimeTypeForExtension(ext)
            val baseName = buildSafeBaseName(song)
            val totalSizeBytes = queryDocumentSize(context, song.uri)

            val inputStream = context.contentResolver.openInputStream(song.uri)
                ?: return@withContext Result.failure(IllegalStateException("Не удалось открыть аудиопоток"))

            var savedFilePath: String? = null
            var savedUri: Uri? = null
            var finalFileName = "$baseName.$ext"

            inputStream.use { input ->
                if (!downloadTreeUriStr.isNullOrBlank()) {
                    val treeUri = Uri.parse(downloadTreeUriStr)
                    val rootDir = DocumentFile.fromTreeUri(context, treeUri)
                        ?: return@withContext Result.failure(IllegalStateException("Нет доступа к выбранной папке"))

                    finalFileName = findUniqueDocumentName(rootDir, baseName, ext)
                    val targetDoc = rootDir.createFile(mimeType, finalFileName)
                        ?: return@withContext Result.failure(IllegalStateException("Не удалось создать файл в папке"))

                    savedUri = targetDoc.uri
                    val out = context.contentResolver.openOutputStream(targetDoc.uri)
                        ?: return@withContext Result.failure(IllegalStateException("Не удалось открыть файл для записи"))

                    out.use { output ->
                        copyWithProgress(input, output, totalSizeBytes, onProgress)
                    }

                    savedFilePath = deriveExternalStoragePath(targetDoc.uri)
                    if (!savedFilePath.isNullOrBlank()) {
                        try {
                            MediaScannerConnection.scanFile(context, arrayOf(savedFilePath), arrayOf(mimeType), null)
                        } catch (_: Throwable) {}
                    }
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, finalFileName)
                        put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                        put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/MPLoc")
                        put(MediaStore.Audio.Media.TITLE, song.title)
                        put(MediaStore.Audio.Media.ARTIST, song.artist)
                        put(MediaStore.Audio.Media.ALBUM, song.album)
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                    val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                    val itemUri = context.contentResolver.insert(collection, values)
                        ?: return@withContext Result.failure(IllegalStateException("Не удалось создать запись в Music/MPLoc"))

                    savedUri = itemUri
                    try {
                        val out = context.contentResolver.openOutputStream(itemUri)
                            ?: throw IllegalStateException("Не удалось записать файл")
                        out.use { output ->
                            copyWithProgress(input, output, totalSizeBytes, onProgress)
                        }
                        val doneValues = ContentValues().apply {
                            put(MediaStore.Audio.Media.IS_PENDING, 0)
                        }
                        context.contentResolver.update(itemUri, doneValues, null, null)
                    } catch (e: Throwable) {
                        runCatching { context.contentResolver.delete(itemUri, null, null) }
                        throw e
                    }
                    savedFilePath = File(
                        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "MPLoc"),
                        finalFileName
                    ).absolutePath
                } else {
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                        "MPLoc"
                    )
                    if (!dir.exists()) dir.mkdirs()
                    var outFile = File(dir, finalFileName)
                    var counter = 2
                    while (outFile.exists()) {
                        finalFileName = "$baseName ($counter).$ext"
                        outFile = File(dir, finalFileName)
                        counter++
                    }
                    outFile.outputStream().use { output ->
                        copyWithProgress(input, output, totalSizeBytes, onProgress)
                    }
                    savedFilePath = outFile.absolutePath
                    savedUri = Uri.fromFile(outFile)
                    try {
                        MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
                    } catch (_: Throwable) {}
                }
            }

            // Persist Murglar synced/plain lyrics as sidecar .lrc next to downloaded file if writable
            if (!song.lyrics.isNullOrBlank() && !savedFilePath.isNullOrBlank()) {
                try {
                    val audioFile = File(savedFilePath)
                    val lrcFile = File(audioFile.parentFile, "${audioFile.nameWithoutExtension}.lrc")
                    if (!lrcFile.exists() && audioFile.parentFile?.canWrite() == true) {
                        lrcFile.writeText(song.lyrics)
                    }
                } catch (_: Throwable) {}
            }

            onProgress(1f)
            Result.success(
                MurglarDownloadResult(
                    displayName = finalFileName,
                    folderLabel = folderLabel,
                    savedFilePath = savedFilePath,
                    savedUri = savedUri
                )
            )
        } catch (e: Throwable) {
            Log.e(TAG, "downloadSongToFolder failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Searches open music APIs (Yandex Music, Deezer, or Shazam->Murglar auto-search)
     * so tapping any result immediately opens that exact track (or pre-filled search) in Murglar.
     */
    suspend fun searchOnline(source: SearchSource, rawQuery: String): List<OnlineTrackResult> =
        withContext(Dispatchers.IO) {
            val query = rawQuery.trim()
            if (query.length < 2) return@withContext emptyList()
            when (source) {
                SearchSource.YANDEX -> searchYandexMusic(query)
                SearchSource.DEEZER -> searchDeezer(query)
                SearchSource.MURGLAR_ALL -> searchShazamForMurglar(query)
                else -> emptyList()
            }
        }

    /**
     * Finds the closest Shazam track ID for [query] and opens `https://www.shazam.com/track/<id>` in Murglar,
     * which causes Murglar itself to open its search screen pre-filled with that track and immediately load results!
     */
    suspend fun resolveShazamAutoSearchUrl(query: String): String? = withContext(Dispatchers.IO) {
        searchShazamForMurglar(query).firstOrNull()?.targetUrl
    }

    private fun searchYandexMusic(query: String): List<OnlineTrackResult> {
        val headers = mapOf(
            "User-Agent" to BROWSER_UA,
            "Accept" to "application/json",
            "Referer" to "https://music.yandex.ru/",
            "X-Retpath-Y" to "https://music.yandex.ru/"
        )
        val url = "https://music.yandex.ru/handlers/music-search.jsx?text=${encode(query)}&type=tracks&page=0"
        val body = httpGet(url, headers) ?: return emptyList()
        if (!body.trimStart().startsWith("{")) return emptyList()

        return try {
            val items = JSONObject(body)
                .optJSONObject("tracks")
                ?.optJSONArray("items")
                ?: return emptyList()
            val results = mutableListOf<OnlineTrackResult>()
            for (i in 0 until minOf(items.length(), 25)) {
                val obj = items.optJSONObject(i) ?: continue
                val id = obj.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val title = obj.optString("title", "").trim()
                if (title.isBlank()) continue
                val version = obj.optString("version", "").trim()
                val fullTitle = if (version.isNotBlank() && !title.contains(version, ignoreCase = true)) {
                    "$title ($version)"
                } else title
                val artistsArr = obj.optJSONArray("artists")
                val artist = buildString {
                    if (artistsArr != null) {
                        for (j in 0 until artistsArr.length()) {
                            val name = artistsArr.optJSONObject(j)?.optString("name", "").orEmpty().trim()
                            if (name.isNotBlank()) {
                                if (isNotEmpty()) append(", ")
                                append(name)
                            }
                        }
                    }
                }.ifBlank { "Unknown Artist" }
                val albumObj = obj.optJSONArray("albums")?.optJSONObject(0)
                val albumTitle = albumObj?.optString("title", "").orEmpty().trim()
                val albumId = albumObj?.opt("id")?.toString()?.takeIf { it.isNotBlank() }
                val coverRaw = obj.optString("coverUri", "").ifBlank { albumObj?.optString("coverUri", "").orEmpty() }
                val coverUrl = if (coverRaw.isNotBlank()) {
                    "https://${coverRaw.replace("%%", "200x200")}"
                } else null
                val durationMs = obj.optLong("durationMs", 0L)
                val targetUrl = if (!albumId.isNullOrBlank()) {
                    "https://music.yandex.ru/album/$albumId/track/$id"
                } else {
                    "https://music.yandex.ru/track/$id"
                }
                results.add(
                    OnlineTrackResult(
                        id = "ym_$id",
                        title = fullTitle,
                        artist = artist,
                        album = albumTitle,
                        durationMs = durationMs,
                        coverUrl = coverUrl,
                        targetUrl = targetUrl,
                        source = SearchSource.YANDEX
                    )
                )
            }
            results
        } catch (e: Throwable) {
            Log.w(TAG, "searchYandexMusic parse error: ${e.message}")
            emptyList()
        }
    }

    private fun searchDeezer(query: String): List<OnlineTrackResult> {
        val headers = mapOf(
            "User-Agent" to BROWSER_UA,
            "Accept" to "application/json"
        )
        val url = "https://api.deezer.com/search?q=${encode(query)}&limit=25"
        val body = httpGet(url, headers) ?: return emptyList()
        if (!body.trimStart().startsWith("{")) return emptyList()

        return try {
            val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
            val results = mutableListOf<OnlineTrackResult>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val id = obj.opt("id")?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val title = obj.optString("title", "").trim()
                if (title.isBlank()) continue
                val artist = obj.optJSONObject("artist")?.optString("name", "").orEmpty().trim()
                    .ifBlank { "Unknown Artist" }
                val albumObj = obj.optJSONObject("album")
                val albumTitle = albumObj?.optString("title", "").orEmpty().trim()
                val coverUrl = albumObj?.optString("cover_medium", "")?.takeIf { it.isNotBlank() }
                    ?: albumObj?.optString("cover", "")?.takeIf { it.isNotBlank() }
                val durationMs = obj.optLong("duration", 0L) * 1000L
                val link = obj.optString("link", "").takeIf { it.startsWith("http") }
                    ?: "https://www.deezer.com/track/$id"
                results.add(
                    OnlineTrackResult(
                        id = "dz_$id",
                        title = title,
                        artist = artist,
                        album = albumTitle,
                        durationMs = durationMs,
                        coverUrl = coverUrl,
                        targetUrl = link,
                        source = SearchSource.DEEZER
                    )
                )
            }
            results
        } catch (e: Throwable) {
            Log.w(TAG, "searchDeezer parse error: ${e.message}")
            emptyList()
        }
    }

    private fun searchShazamForMurglar(query: String): List<OnlineTrackResult> {
        val headers = mapOf(
            "User-Agent" to BROWSER_UA,
            "Accept" to "application/json"
        )
        val url = "https://www.shazam.com/services/search/v4/en-US/US/web/search?term=${encode(query)}&numResults=20&offset=0&types=songs"
        val body = httpGet(url, headers) ?: return emptyList()
        if (!body.trimStart().startsWith("{")) return emptyList()

        return try {
            val hits = JSONObject(body)
                .optJSONObject("tracks")
                ?.optJSONArray("hits")
                ?: return emptyList()
            val results = mutableListOf<OnlineTrackResult>()
            for (i in 0 until hits.length()) {
                val track = hits.optJSONObject(i)?.optJSONObject("track") ?: continue
                val key = track.optString("key", "").trim()
                if (key.isBlank() || !key.all { it.isDigit() }) continue
                val title = track.optString("title", "").trim()
                if (title.isBlank()) continue
                val artist = track.optString("subtitle", "").trim().ifBlank { "Unknown Artist" }
                val coverUrl = track.optJSONObject("images")?.optString("coverart", "")?.takeIf { it.isNotBlank() }
                results.add(
                    OnlineTrackResult(
                        id = "shz_$key",
                        title = title,
                        artist = artist,
                        album = "Murglar",
                        durationMs = 0L,
                        coverUrl = coverUrl,
                        targetUrl = "https://www.shazam.com/track/$key",
                        source = SearchSource.MURGLAR_ALL
                    )
                )
            }
            results
        } catch (e: Throwable) {
            Log.w(TAG, "searchShazamForMurglar parse error: ${e.message}")
            emptyList()
        }
    }

    private fun queryWithFallback(context: Context, uri: Uri): Cursor? {
        return try {
            context.contentResolver.query(uri, MURGLAR_PROJECTION, null, null, null)
        } catch (_: Throwable) {
            try {
                context.contentResolver.query(uri, null, null, null, null)
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun cursorRowToSong(
        cursor: Cursor,
        docId: String,
        docUri: Uri,
        folderName: String
    ): Song? {
        val displayName = cursor.getStringSafe(DocumentsContract.Document.COLUMN_DISPLAY_NAME).orEmpty().trim()
        val mime = cursor.getStringSafe(DocumentsContract.Document.COLUMN_MIME_TYPE).orEmpty()
        val summary = cursor.getStringSafe(DocumentsContract.Document.COLUMN_SUMMARY).orEmpty().trim()
        val lastModified = cursor.getLongSafe(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

        var title = cursor.getStringSafe("title")?.trim().orEmpty()
        var artist = cursor.getStringSafe("artist")?.trim().orEmpty()
        val album = cursor.getStringSafe("album")?.trim().orEmpty().ifBlank { folderName }
        val genre = cursor.getStringSafe("genre")?.trim()?.takeIf { it.isNotBlank() }
        val trackNumber = cursor.getIntSafe("track")

        if (title.isBlank()) {
            val withoutExt = displayName.substringBeforeLast('.', displayName).trim()
            if (withoutExt.contains(" - ") && artist.isBlank()) {
                artist = withoutExt.substringBefore(" - ").trim()
                title = withoutExt.substringAfter(" - ").trim()
            } else {
                title = withoutExt
            }
        }
        if (title.isBlank()) return null
        if (artist.isBlank()) {
            artist = summary.ifBlank { "Murglar" }
        }

        val rawDuration = cursor.getLongSafe("duration")
        val durationMs = when {
            rawDuration <= 0L -> 0L
            rawDuration < 36000L -> rawDuration * 1000L
            else -> rawDuration
        }

        val rawBitrate = cursor.getIntSafe("bitrate")
        val bitrateBps = when {
            rawBitrate <= 0 -> null
            rawBitrate < 10000 -> rawBitrate * 1000
            else -> rawBitrate
        }

        val extFromName = displayName.substringAfterLast('.', "").uppercase(Locale.ROOT)
        val format = when {
            extFromName in setOf("FLAC", "MP3", "M4A", "AAC", "OPUS", "OGG", "WAV", "ALAC", "WV") -> extFromName
            mime.contains("flac", ignoreCase = true) -> "FLAC"
            mime.contains("mpeg", ignoreCase = true) -> "MP3"
            mime.contains("mp4", ignoreCase = true) || mime.contains("aac", ignoreCase = true) -> "M4A"
            mime.contains("opus", ignoreCase = true) -> "OPUS"
            mime.contains("ogg", ignoreCase = true) -> "OGG"
            mime.contains("wav", ignoreCase = true) -> "WAV"
            else -> "AUDIO"
        }

        val syncedLyrics = cursor.getStringSafe("lyrics_synced")?.trim()?.takeIf { it.isNotBlank() }
        val plainLyrics = cursor.getStringSafe("lyrics")?.trim()?.takeIf { it.isNotBlank() }
        val lyrics = syncedLyrics ?: plainLyrics

        val isHiFi = format in setOf("FLAC", "WAV", "ALAC", "WV") || (bitrateBps ?: 0) > 320000
        val stableId = -((docId.hashCode().toLong() and 0x7FFFFFFFL) + 100_000L)
        val albumId = -((album.hashCode().toLong() and 0x7FFFFFFFL) + 100_000L)

        return Song(
            id = stableId,
            albumId = albumId,
            title = title,
            artist = artist,
            album = album,
            duration = durationMs,
            uri = docUri,
            path = "",
            dateAdded = if (lastModified > 0L) lastModified / 1000L else System.currentTimeMillis() / 1000L,
            albumArtUri = docUri,
            genre = genre,
            folderName = folderName,
            isHiFi = isHiFi,
            coverUrl = null,
            isFavorite = false,
            lyrics = lyrics,
            format = format,
            bitrate = bitrateBps,
            trackNumber = trackNumber,
            isHiRes = (bitrateBps ?: 0) >= 2_304_000
        )
    }

    private fun resolveExtension(context: Context, song: Song): String {
        val fmt = song.format.lowercase(Locale.ROOT)
        if (fmt in setOf("flac", "mp3", "m4a", "aac", "ogg", "opus", "wav", "alac", "wv")) {
            return fmt
        }
        val mime = runCatching { context.contentResolver.getType(song.uri) }.getOrNull().orEmpty()
        return when {
            mime.contains("flac", ignoreCase = true) -> "flac"
            mime.contains("mp4", ignoreCase = true) || mime.contains("m4a", ignoreCase = true) -> "m4a"
            mime.contains("aac", ignoreCase = true) -> "aac"
            mime.contains("opus", ignoreCase = true) -> "opus"
            mime.contains("ogg", ignoreCase = true) -> "ogg"
            mime.contains("wav", ignoreCase = true) -> "wav"
            else -> "mp3"
        }
    }

    private fun mimeTypeForExtension(ext: String): String = when (ext.lowercase(Locale.ROOT)) {
        "flac" -> "audio/flac"
        "m4a", "aac" -> "audio/mp4"
        "ogg" -> "audio/ogg"
        "opus" -> "audio/opus"
        "wav" -> "audio/wav"
        else -> "audio/mpeg"
    }

    private fun buildSafeBaseName(song: Song): String {
        val cleanArtist = song.artist.trim()
            .takeIf { it.isNotBlank() && !it.equals("Murglar", ignoreCase = true) && !it.equals("<unknown>", ignoreCase = true) }
        val raw = if (cleanArtist != null) "$cleanArtist - ${song.title.trim()}" else song.title.trim()
        return raw
            .replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(120)
            .ifBlank { "track_${System.currentTimeMillis()}" }
    }

    private fun findUniqueDocumentName(dir: DocumentFile, baseName: String, ext: String): String {
        var candidate = "$baseName.$ext"
        var index = 2
        while (dir.findFile(candidate) != null && index < 200) {
            candidate = "$baseName ($index).$ext"
            index++
        }
        return candidate
    }

    private fun queryDocumentSize(context: Context, uri: Uri): Long {
        return try {
            context.contentResolver.query(
                uri,
                arrayOf(DocumentsContract.Document.COLUMN_SIZE),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) c.getLongSafe(DocumentsContract.Document.COLUMN_SIZE) else -1L
            } ?: -1L
        } catch (_: Throwable) {
            -1L
        }
    }

    private fun copyWithProgress(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        totalBytes: Long,
        onProgress: (Float) -> Unit
    ) {
        val buffer = ByteArray(64 * 1024)
        var copied = 0L
        var lastEmitMs = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            copied += read
            if (totalBytes > 0L) {
                val now = System.currentTimeMillis()
                if (now - lastEmitMs >= 100L) {
                    lastEmitMs = now
                    onProgress((copied.toFloat() / totalBytes.toFloat()).coerceIn(0.02f, 0.98f))
                }
            }
        }
        output.flush()
    }

    fun deriveExternalStoragePath(uri: Uri): String? {
        if (uri.authority != "com.android.externalstorage.documents") return null
        val docId = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        val volume = docId.substringBefore(":", "")
        val rel = docId.substringAfter(":", "")
        if (volume.isBlank() || rel.isBlank()) return null
        return if (volume.equals("primary", ignoreCase = true)) {
            File(Environment.getExternalStorageDirectory(), rel).absolutePath
        } else {
            "/storage/$volume/$rel"
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private fun httpGet(urlStr: String, headers: Map<String, String>): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                instanceFollowRedirects = true
                headers.forEach { (k, v) -> setRequestProperty(k, v) }
            }
            if (conn.responseCode in 200..299) {
                BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { it.readText() }
            } else {
                null
            }
        } catch (e: Throwable) {
            Log.d(TAG, "HTTP error $urlStr: ${e.message}")
            null
        } finally {
            try { conn?.disconnect() } catch (_: Throwable) {}
        }
    }

    private fun Cursor.getStringSafe(column: String): String? {
        val idx = getColumnIndex(column)
        if (idx < 0 || isNull(idx)) return null
        return try {
            getString(idx)
        } catch (_: Throwable) {
            null
        }
    }

    private fun Cursor.getLongSafe(column: String): Long {
        val idx = getColumnIndex(column)
        if (idx < 0 || isNull(idx)) return 0L
        return try {
            getLong(idx)
        } catch (_: Throwable) {
            getStringSafe(column)?.toLongOrNull() ?: 0L
        }
    }

    private fun Cursor.getIntSafe(column: String): Int {
        val idx = getColumnIndex(column)
        if (idx < 0 || isNull(idx)) return 0
        return try {
            getInt(idx)
        } catch (_: Throwable) {
            getStringSafe(column)?.toIntOrNull() ?: 0
        }
    }
}

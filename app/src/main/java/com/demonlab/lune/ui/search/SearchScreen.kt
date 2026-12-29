package com.demonlab.lune.ui.search
import com.demonlab.lune.ui.icons.SolarIcons

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.demonlab.lune.R
import com.demonlab.lune.data.Playlist
import com.demonlab.lune.tools.MurglarAutoSearchCoordinator
import com.demonlab.lune.tools.MurglarBridge
import com.demonlab.lune.tools.MurglarTargetService
import com.demonlab.lune.tools.PlaybackManager
import com.demonlab.lune.tools.SearchSource
import com.demonlab.lune.tools.SettingsManager
import com.demonlab.lune.tools.Song
import com.demonlab.lune.tools.normalizeForSearch
import androidx.compose.foundation.lazy.rememberLazyListState
import com.demonlab.lune.ui.components.AppBlurBackdrop
import com.demonlab.lune.ui.components.ScrollToTopPill
import com.demonlab.lune.ui.components.rememberScrollToTopVisibility
import com.demonlab.lune.ui.components.SongItem
import com.demonlab.lune.ui.components.rememberBlurSheetColors
import com.demonlab.lune.ui.data.Album
import com.demonlab.lune.ui.playlist.PlaylistPreviewCovers
import com.demonlab.lune.ui.utils.bounceClick
import com.demonlab.lune.ui.utils.fastSmoothScrollToItem
import com.demonlab.lune.ui.utils.formatDuration
import com.demonlab.lune.ui.viewmodels.MusicViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

data class SearchResults(
    val songs: List<Song>,
    val favoriteSongs: List<Song>,
    val albumResults: Map<Album, List<Song>>,
    val playlistResults: Map<Playlist, List<Song>>,
    val tagResults: Map<String, List<Song>>,
    val realAlbumResults: Map<Album, List<Song>> = emptyMap()
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    viewModel: MusicViewModel,
    allFolders: List<String>,
    onDismiss: () -> Unit,
    onSongClick: (Song, List<Song>, String, Long) -> Unit,
    onPlayAll: (List<Song>, Boolean) -> Unit,
    onNavigateToAlbum: (Album) -> Unit,
    onNavigateToPlaylist: (Playlist) -> Unit,
    onNavigateToFolder: (String) -> Unit,
    onOptionsClick: (Song) -> Unit,
    currentlyPlayingId: Long?,
    activeCategory: String?,
    activePlaylistId: Long?,
    onFavoriteClick: ((Song) -> Unit)? = null
) {
    var query by remember { mutableStateOf("") }
    val focusRequester = remember { FocusRequester() }
    val context = LocalContext.current
    val pm = PlaybackManager.getInstance(context)
    val currentSong = pm.currentSong
    val settings = remember { SettingsManager.getInstance(context) }
    val blurColors = rememberBlurSheetColors(currentSong)
    val coroutineScope = rememberCoroutineScope()

    var selectedSource by remember {
        mutableStateOf(SearchSource.fromId(settings.murglarPreferredSearchSource))
    }
    var downloadFolderUri by remember { mutableStateOf(settings.murglarDownloadFolderUri) }
    val isMurglarInstalled = remember { MurglarBridge.isMurglarInstalled(context) }

    var isDownloading by remember { mutableStateOf(false) }
    var downloadingTrackName by remember { mutableStateOf("") }
    var downloadProgress by remember { mutableFloatStateOf(0f) }

    var isA11yEnabled by remember { mutableStateOf(MurglarAutoSearchCoordinator.isServiceEnabled(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                isA11yEnabled = MurglarAutoSearchCoordinator.isServiceEnabled(context)
                downloadFolderUri = settings.murglarDownloadFolderUri
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    fun startSingleSongDownload(song: Song) {
        if (isDownloading) return
        coroutineScope.launch {
            isDownloading = true
            downloadingTrackName = song.title
            downloadProgress = 0.05f
            val result = MurglarBridge.downloadSongToFolder(context, song) { prog ->
                downloadProgress = prog
            }
            isDownloading = false
            result.onSuccess { info ->
                viewModel.refreshLibrary()
                Toast.makeText(
                    context,
                    context.getString(R.string.murglar_download_done, info.folderLabel),
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    context,
                    context.getString(R.string.murglar_download_failed, err.message ?: "Error"),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val pickMurglarForDownloadLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val intent = result.data
            val pickedUris = buildList<Uri> {
                val clip = intent?.clipData
                if (clip != null && clip.itemCount > 0) {
                    for (i in 0 until clip.itemCount) {
                        clip.getItemAt(i)?.uri?.let { add(it) }
                    }
                } else {
                    intent?.data?.let { add(it) }
                }
            }
            if (pickedUris.isNotEmpty()) {
                coroutineScope.launch {
                    isDownloading = true
                    var successCount = 0
                    var lastFolderLabel = MurglarBridge.formatDownloadFolderLabel(context, downloadFolderUri)
                    var lastError: String? = null
                    for ((idx, uri) in pickedUris.withIndex()) {
                        downloadProgress = 0.05f
                        val resolved = MurglarBridge.resolveSingleDocument(context, uri)
                        if (resolved != null) {
                            downloadingTrackName = if (pickedUris.size > 1) {
                                "(${idx + 1}/${pickedUris.size}) ${resolved.title}"
                            } else {
                                resolved.title
                            }
                            val dl = MurglarBridge.downloadSongToFolder(context, resolved) { prog ->
                                downloadProgress = prog
                            }
                            dl.onSuccess { info ->
                                successCount++
                                lastFolderLabel = info.folderLabel
                            }.onFailure { err ->
                                lastError = err.message
                            }
                        } else {
                            lastError = "Не удалось получить трек"
                        }
                    }
                    isDownloading = false
                    if (successCount > 0) {
                        viewModel.refreshLibrary()
                        val msg = if (successCount > 1) {
                            "${context.getString(R.string.murglar_download_done, lastFolderLabel)} ($successCount)"
                        } else {
                            context.getString(R.string.murglar_download_done, lastFolderLabel)
                        }
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    } else if (lastError != null) {
                        Toast.makeText(
                            context,
                            context.getString(R.string.murglar_download_failed, lastError),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    val pickMurglarForPlayLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            coroutineScope.launch {
                val resolved = MurglarBridge.resolveSingleDocument(context, uri)
                if (resolved != null) {
                    onSongClick(resolved, listOf(resolved), "ALL", -300L)
                } else {
                    Toast.makeText(
                        context,
                        context.getString(R.string.murglar_no_premium_hint),
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    val pickDownloadFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val treeUri = result.data?.data ?: return@rememberLauncherForActivityResult
            MurglarBridge.setDownloadFolder(context, treeUri)
            downloadFolderUri = treeUri.toString()
            val label = MurglarBridge.formatDownloadFolderLabel(context, downloadFolderUri)
            Toast.makeText(
                context,
                context.getString(R.string.murglar_download_folder_set, label),
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    var showFilterDialog by remember { mutableStateOf(false) }
    var filterSongs by remember { mutableStateOf(true) }
    var filterPlaylists by remember { mutableStateOf(true) }
    var filterAlbums by remember { mutableStateOf(true) }
    var filterArtists by remember { mutableStateOf(true) }
    var filterFolders by remember { mutableStateOf(true) }
    var filterFavorites by remember { mutableStateOf(true) }
    val isSearchActive = activePlaylistId == -300L
    var searchShuffle by remember { mutableStateOf(settings.getPlaylistShuffle(-300L)) }

    if (settings.isSectionCustomizationEnabled) {
        val hiddenTabs = settings.hiddenSectionTabs
        if ("ALL" in hiddenTabs) filterSongs = false
        if ("FAVORITES" in hiddenTabs) filterFavorites = false
        if ("PLAYLISTS" in hiddenTabs) filterPlaylists = false
        if ("ALBUMS" in hiddenTabs) filterAlbums = false
        if ("ARTISTS" in hiddenTabs) filterArtists = false
        if ("FOLDERS" in hiddenTabs) filterFolders = false
    }

    LaunchedEffect(isSearchActive) {
        if (isSearchActive) searchShuffle = pm.isShuffle
    }

    val isPlaying = pm.isPlaying
    
    LaunchedEffect(Unit) {
        focusRequester.requestFocus()
    }

    val allSongs = remember(viewModel.filteredSongs, allFolders) {
        viewModel.filteredSongs.filter { song -> 
            allFolders.contains(song.folderName) || MurglarBridge.isMurglarSong(song)
        }
    }
    val allAlbums = remember(allSongs) {
        allSongs.groupBy { it.artist }
            .map { (artistName, songs) -> 
                Album(
                    id = artistName.hashCode().toLong(), 
                    name = artistName, 
                    artist = "", 
                    albumArtUri = songs.first().albumArtUri, 
                    coverUrl = songs.first().coverUrl, 
                    songs = songs.sortedWith(compareBy({ it.album }, { it.title }))
                )
            }.sortedBy { it.name }
    }
    val allRealAlbums = remember(allSongs) {
        allSongs.groupBy { it.album }
            .map { (albumName, songs) ->
                Album(
                    id = albumName.hashCode().toLong(),
                    name = albumName,
                    artist = songs.first().artist,
                    albumArtUri = songs.first().albumArtUri,
                    coverUrl = songs.first().coverUrl,
                    songs = songs.sortedBy { it.title }
                )
            }.sortedBy { it.name }
    }
    val allPlaylists = viewModel.playlists
    val playlistMappings = viewModel.playlistMappings

    val sTabAll = stringResource(R.string.tab_all)
    val sTabFavorites = stringResource(R.string.tab_favorites)
    val sTabAlbums = stringResource(R.string.tab_albums)
    val sTabAlbumsReal = stringResource(R.string.tab_albums_real)
    val sPlaylists = stringResource(R.string.playlists)
    val sFilterTitle = stringResource(R.string.search_filter)
    val sFilterAll = stringResource(R.string.search_filter_all)
    val sFilterPlaylist = stringResource(R.string.search_filter_playlist)
    val sFilterAlbum = stringResource(R.string.search_filter_album)
    val sFilterArtist = stringResource(R.string.search_filter_artist)
    val sFilterFolder = stringResource(R.string.search_filter_folder)
    val sFilterCancel = stringResource(R.string.search_filter_cancel)

    val searchResults = remember(query, allSongs, allAlbums, allRealAlbums, allPlaylists, allFolders, sTabFavorites, playlistMappings) {
        if (query.isBlank()) return@remember SearchResults(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap())
        
        val normalizedQuery = query.normalizeForSearch()
        val searchTerms = normalizedQuery.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (searchTerms.isEmpty()) return@remember SearchResults(emptyList(), emptyList(), emptyMap(), emptyMap(), emptyMap())
        
        val matchedSongs = allSongs.filter { song ->
            val fileName = song.path.substringAfterLast("/")
            val searchTarget = "${song.title} ${song.artist} ${song.album} ${song.format} $fileName".normalizeForSearch()
            searchTerms.all { term -> searchTarget.contains(term) }
        }
        val matchedSongIds = matchedSongs.map { it.id }.toHashSet()

        val albumResults = mutableMapOf<Album, List<Song>>()
        allAlbums.forEach { album ->
            val nameMatches = searchTerms.all { term -> album.name.normalizeForSearch().contains(term) }
            val matchingSongs = album.songs.filter { it.id in matchedSongIds }
            if (nameMatches || matchingSongs.isNotEmpty()) {
                albumResults[album] = matchingSongs
            }
        }

        val realAlbumResults = mutableMapOf<Album, List<Song>>()
        allRealAlbums.forEach { album ->
            val nameMatches = searchTerms.all { term -> album.name.normalizeForSearch().contains(term) }
            val matchingSongs = album.songs.filter { it.id in matchedSongIds }
            if (nameMatches || matchingSongs.isNotEmpty()) {
                realAlbumResults[album] = matchingSongs
            }
        }

        val playlistResults = mutableMapOf<Playlist, List<Song>>()
        allPlaylists.forEach { playlist ->
            val nameMatches = searchTerms.all { term -> playlist.name.normalizeForSearch().contains(term) }
            
            val playlistSongs = playlistMappings.filter { it.playlistId == playlist.id }
                .mapNotNull { mapping -> allSongs.find { it.id == mapping.songId } }
                
            val matchingSongs = playlistSongs.filter { it.id in matchedSongIds }
            
            if (nameMatches || matchingSongs.isNotEmpty()) {
                playlistResults[playlist] = matchingSongs
            }
        }

        val favoriteSongs = matchedSongs.filter { it.isFavorite }

        val tagResults = mutableMapOf<String, List<Song>>()
        
        if (favoriteSongs.isNotEmpty()) {
            tagResults[sTabFavorites] = favoriteSongs
        }

        allFolders.forEach { folder ->
            val normalizedFolder = folder.normalizeForSearch()
            if (normalizedFolder == sTabFavorites.normalizeForSearch() || normalizedFolder == "favorites" || normalizedFolder == "favoritos") {
                return@forEach
            }
            val nameMatches = searchTerms.all { term -> normalizedFolder.contains(term) }
            if (nameMatches) {
                val folderSongs = allSongs.filter { it.folderName == folder && it.id in matchedSongIds }
                tagResults[folder] = folderSongs
            }
        }

        matchedSongs.forEach { song ->
            val folder = song.folderName
            if (allFolders.contains(folder) && !tagResults.containsKey(folder)) {
                val folderSongs = allSongs.filter { it.folderName == folder && it.id in matchedSongIds }
                tagResults[folder] = folderSongs
            }
        }

        SearchResults(matchedSongs, favoriteSongs, albumResults, playlistResults, tagResults, realAlbumResults)
    }

    BackHandler(onBack = onDismiss)

    AppBlurBackdrop(
        hasBlurBackground = blurColors.hasBlur,
        isDarkTheme = blurColors.isDark,
        currentSong = currentSong,
        modifier = Modifier.fillMaxSize()
    ) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = { 
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp)
                                .focusRequester(focusRequester),
                            placeholder = { 
                                Text(
                                    stringResource(R.string.search_hint), 
                                    maxLines = 1, 
                                    overflow = TextOverflow.Ellipsis,
                                    color = blurColors.textSecondaryColor
                                ) 
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    val target = selectedSource.murglarTarget
                                    if (target != null && query.isNotBlank()) {
                                        MurglarBridge.launchMurglarAutoSearch(context, target, query)
                                    }
                                }
                            ),
                            colors = TextFieldDefaults.colors(
                                focusedTextColor = blurColors.textColor,
                                unfocusedTextColor = blurColors.textColor,
                                cursorColor = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent
                            )
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Surface(
                                shape = CircleShape,
                                color = if (blurColors.hasBlur) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        SolarIcons.ArrowBack, 
                                        contentDescription = "Back",
                                        tint = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    },
                    actions = {
                        IconButton(onClick = { showFilterDialog = true }) {
                            Surface(
                                shape = CircleShape,
                                color = if (blurColors.hasBlur) Color.White.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        SolarIcons.Sort,
                                        contentDescription = "Filter",
                                        tint = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    )
                )
            }
        ) { padding ->
            val listState = rememberLazyListState()
            val isScrollToTopVisible = rememberScrollToTopVisibility(listState, settings.isScrollToTopEnabled)
            val scope = rememberCoroutineScope()

            val sourceLabels = mapOf(
                SearchSource.LOCAL to stringResource(R.string.search_source_local),
                SearchSource.MURGLAR_ALL to stringResource(R.string.search_source_murglar_all),
                SearchSource.YANDEX to stringResource(R.string.search_source_yandex),
                SearchSource.VK to stringResource(R.string.search_source_vk),
                SearchSource.DEEZER to stringResource(R.string.search_source_deezer),
                SearchSource.ZVUK to stringResource(R.string.search_source_zvuk),
                SearchSource.SOUNDCLOUD to stringResource(R.string.search_source_soundcloud),
                SearchSource.YOUTUBE_MUSIC to stringResource(R.string.search_source_youtube),
                SearchSource.TIDAL to stringResource(R.string.search_source_tidal),
                SearchSource.QOBUZ to stringResource(R.string.search_source_qobuz),
                SearchSource.MURGLAR_PASS to stringResource(R.string.search_source_murglar_pass)
            )
            val isDarkSurface = blurColors.isDark || blurColors.hasBlur
            val chipSelectedBg = if (isDarkSurface) Color.White else MaterialTheme.colorScheme.primary
            val chipSelectedFg = if (isDarkSurface) Color.Black else MaterialTheme.colorScheme.onPrimary
            val chipUnselectedBg = if (isDarkSurface) Color(0xFF1A1A1D) else MaterialTheme.colorScheme.surfaceVariant
            val chipUnselectedFg = if (isDarkSurface) Color(0xFFC8C8CC) else MaterialTheme.colorScheme.onSurfaceVariant

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                val searchSourceIcon: (SearchSource) -> androidx.compose.ui.graphics.vector.ImageVector = { source ->
                    when (source) {
                        SearchSource.LOCAL -> SolarIcons.MusicNote
                        SearchSource.MURGLAR_ALL -> SolarIcons.Search
                        SearchSource.YANDEX -> SolarIcons.ServiceYandexMusic
                        SearchSource.VK -> SolarIcons.ServiceVk
                        SearchSource.DEEZER -> SolarIcons.ServiceDeezer
                        SearchSource.ZVUK -> SolarIcons.ServiceZvuk
                        SearchSource.SOUNDCLOUD -> SolarIcons.ServiceSoundCloud
                        SearchSource.YOUTUBE_MUSIC -> SolarIcons.ServiceYouTubeMusic
                        SearchSource.TIDAL -> SolarIcons.ServiceTidal
                        SearchSource.QOBUZ -> SolarIcons.ServiceQobuz
                        SearchSource.MURGLAR_PASS -> SolarIcons.CloudDownload
                    }
                }

                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(SearchSource.entries) { source ->
                        val isSelected = selectedSource == source
                        val icon = searchSourceIcon(source)
                        Surface(
                            onClick = {
                                selectedSource = source
                                settings.murglarPreferredSearchSource = source.id
                            },
                            shape = RoundedCornerShape(12.dp),
                            color = if (isSelected) chipSelectedBg else chipUnselectedBg,
                            border = if (!isSelected && isDarkSurface) {
                                BorderStroke(1.dp, Color.White.copy(alpha = 0.08f))
                            } else null,
                            modifier = Modifier.bounceClick()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = if (isSelected) chipSelectedFg else chipUnselectedFg,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = sourceLabels[source] ?: source.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) chipSelectedFg else chipUnselectedFg,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = isDownloading) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        shape = RoundedCornerShape(14.dp),
                        color = if (isDarkSurface) Color(0xFF1A1A1D) else MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, Color.White.copy(alpha = if (isDarkSurface) 0.1f else 0.04f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.murglar_downloading, downloadingTrackName),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    color = blurColors.textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${(downloadProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = blurColors.textSecondaryColor
                                )
                            }
                            LinearProgressIndicator(
                                progress = { downloadProgress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = if (isDarkSurface) Color.White else MaterialTheme.colorScheme.primary,
                                trackColor = if (isDarkSurface) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceVariant
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    when (selectedSource) {
                        SearchSource.LOCAL -> {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize()
                            ) {
                if (filterSongs && searchResults.songs.isNotEmpty()) {
                    item {
                        Text(
                            text = sTabAll,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .clickable { onNavigateToFolder("ALL") }
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .fillMaxWidth()
                        )
                    }
                    if (searchResults.songs.size > 1) {
                        item {
                            val btnHeight = 52.dp
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(0.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    val playBtnTint = if (blurColors.hasBlur) {
                                        if (blurColors.useCustomControlsColor) Color.White else Color.Black
                                    } else {
                                        MaterialTheme.colorScheme.onPrimary
                                    }
                                    Surface(
                                        onClick = { onPlayAll(searchResults.songs, searchShuffle) },
                                        shape = RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp, topEnd = 4.dp, bottomEnd = 4.dp),
                                        color = if (blurColors.hasBlur) blurColors.primaryTint else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(btnHeight)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    SolarIcons.PlayBold, 
                                                    contentDescription = null, 
                                                    modifier = Modifier.size(18.dp),
                                                    tint = playBtnTint
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    stringResource(R.string.search_play_all),
                                                    fontWeight = FontWeight.Bold,
                                                    color = playBtnTint
                                                )
                                            }
                                        }
                                    }
                                    val shuffleActiveTint = if (blurColors.hasBlur) {
                                        if (blurColors.useCustomControlsColor) Color.White else Color.Black
                                    } else {
                                        MaterialTheme.colorScheme.onPrimary
                                    }
                                    val shuffleInactiveTint = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.onSurface
                                    Surface(
                                        onClick = {
                                            if (isSearchActive) {
                                                pm.toggleShuffle()
                                                searchShuffle = pm.isShuffle
                                            } else {
                                                val newState = !searchShuffle
                                                searchShuffle = newState
                                                settings.setPlaylistShuffle(-300L, newState)
                                            }
                                        },
                                        shape = RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 26.dp, bottomEnd = 26.dp),
                                        color = if (searchShuffle) {
                                            if (blurColors.hasBlur) blurColors.primaryTint else MaterialTheme.colorScheme.primary
                                        } else {
                                            if (blurColors.hasBlur) Color.White.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceVariant
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(btnHeight)
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.Center
                                            ) {
                                                Icon(
                                                    SolarIcons.Shuffle, 
                                                    contentDescription = null, 
                                                    modifier = Modifier.size(18.dp),
                                                    tint = if (searchShuffle) shuffleActiveTint else shuffleInactiveTint
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    stringResource(R.string.search_shuffle),
                                                    fontWeight = FontWeight.Bold,
                                                    color = if (searchShuffle) shuffleActiveTint else shuffleInactiveTint
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(searchResults.songs) { index, song ->
                        val isFirst = index == 0
                        val isLast = index == searchResults.songs.lastIndex
                        val isCurrent = song.id == currentlyPlayingId && activeCategory == "ALL"
                        SongItem(
                            isFirst = isFirst,
                            isLast = isLast,
                            song = song,
                            currentlyPlaying = isCurrent,
                            isPlaying = isPlaying && isCurrent,
                            hasBlurBackground = blurColors.hasBlur,
                            useCustomControlsColor = blurColors.useCustomControlsColor,
                            controlsColorPalette = blurColors.controlsColorPalette,
                            onClick = { onSongClick(song, allSongs, "ALL", -300L) },
                            onOptionsClick = { onOptionsClick(song) },
                            onFavoriteClick = onFavoriteClick
                        )
                    }
                }

                if (filterFavorites) searchResults.tagResults[sTabFavorites]?.let { songs ->
                    if (songs.isNotEmpty()) {
                        item {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = sTabFavorites,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clickable { onNavigateToFolder("FAVORITES") }
                                    .padding(horizontal = 16.dp, vertical = 8.dp)
                                    .fillMaxWidth()
                            )
                        }
                        itemsIndexed(songs) { index, song ->
                            val isFirst = index == 0
                            val isLast = index == songs.lastIndex
                            val isCurrent = song.id == currentlyPlayingId && activeCategory == "FAVORITES"
                            SongItem(
                                isFirst = isFirst,
                                isLast = isLast,
                                song = song,
                                currentlyPlaying = isCurrent,
                                isPlaying = isPlaying && isCurrent,
                                hasBlurBackground = blurColors.hasBlur,
                                useCustomControlsColor = blurColors.useCustomControlsColor,
                                controlsColorPalette = blurColors.controlsColorPalette,
                                onClick = { onSongClick(song, searchResults.favoriteSongs, "FAVORITES", -200L) },
                                onOptionsClick = { onOptionsClick(song) },
                                onFavoriteClick = onFavoriteClick
                            )
                        }
                    } else {
                        item {
                            Spacer(modifier = Modifier.height(8.dp))
                            ListItem(
                                colors = ListItemDefaults.colors(
                                    containerColor = Color.Transparent,
                                    headlineColor = blurColors.textColor,
                                    leadingIconColor = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary
                                ),
                                leadingContent = { 
                                    Icon(
                                        SolarIcons.Heart, 
                                        contentDescription = null, 
                                        tint = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary
                                    ) 
                                },
                                modifier = Modifier.clickable { onNavigateToFolder("FAVORITES") }
                            ) {
                                Text(sTabFavorites, color = blurColors.textColor)
                            }
                        }
                    }
                }

                if (filterPlaylists && searchResults.playlistResults.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.playlists),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    val playlistList = searchResults.playlistResults.toList()
                    if (playlistList.isNotEmpty()) {
                        for ((playlist, matchingSongs) in playlistList) {
                            item {
                                ListItem(
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent,
                                        headlineColor = blurColors.textColor
                                    ),
                                    leadingContent = {
                                        PlaylistPreviewCovers(playlistId = playlist.id, viewModel = viewModel, size = 50.dp)
                                    },
                                    modifier = Modifier.clickable { onNavigateToPlaylist(playlist) }
                                ) {
                                    Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = blurColors.textColor)
                                }
                            }
                            itemsIndexed(matchingSongs) { index, song ->
                                val isFirst = index == 0
                                val isLast = index == matchingSongs.lastIndex
                                val isCurrent = song.id == currentlyPlayingId && activeCategory == "PLAYLISTS" && activePlaylistId == playlist.id
                                SongItem(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    song = song,
                                    currentlyPlaying = isCurrent,
                                    isPlaying = isPlaying && isCurrent,
                                    hasBlurBackground = blurColors.hasBlur,
                                    useCustomControlsColor = blurColors.useCustomControlsColor,
                                    controlsColorPalette = blurColors.controlsColorPalette,
                                    modifier = Modifier.padding(start = 32.dp),
                                    onClick = { 
                                        val fullPlaylistSongs = playlistMappings.filter { it.playlistId == playlist.id }
                                            .mapNotNull { mapping -> allSongs.find { s -> s.id == mapping.songId } }
                                        onSongClick(song, fullPlaylistSongs, "PLAYLISTS", playlist.id) 
                                        onNavigateToPlaylist(playlist)
                                    },
                                    onOptionsClick = { onOptionsClick(song) },
                                    onFavoriteClick = onFavoriteClick
                                )
                            }
                        }
                    }
                }

                if (filterAlbums && searchResults.realAlbumResults.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = sTabAlbumsReal,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    val realAlbumList = searchResults.realAlbumResults.toList()
                    if (realAlbumList.isNotEmpty()) {
                        for ((album, matchingSongs) in realAlbumList) {
                            item {
                                ListItem(
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent,
                                        headlineColor = blurColors.textColor,
                                        supportingColor = blurColors.textSecondaryColor
                                    ),
                                    supportingContent = { Text(album.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, color = blurColors.textSecondaryColor) },
                                    leadingContent = {
                                        AsyncImage(
                                            model = album.songs.firstOrNull()?.let { it.coverUrl ?: it.uri } ?: R.drawable.mploc_artwork_fallback,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(50.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    },
                                    modifier = Modifier.clickable { onNavigateToAlbum(album) }
                                ) {
                                    Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = blurColors.textColor)
                                }
                            }
                            itemsIndexed(matchingSongs) { index, song ->
                                val isFirst = index == 0
                                val isLast = index == matchingSongs.lastIndex
                                val isCurrent = song.id == currentlyPlayingId && activeCategory == "ALBUMS" && activePlaylistId == album.id
                                SongItem(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    song = song,
                                    currentlyPlaying = isCurrent,
                                    isPlaying = isPlaying && isCurrent,
                                    hasBlurBackground = blurColors.hasBlur,
                                    useCustomControlsColor = blurColors.useCustomControlsColor,
                                    controlsColorPalette = blurColors.controlsColorPalette,
                                    modifier = Modifier.padding(start = 32.dp),
                                    onClick = { 
                                        onSongClick(song, album.songs, "ALBUMS", album.id)
                                        onNavigateToAlbum(album)
                                    },
                                    onOptionsClick = { onOptionsClick(song) },
                                    onFavoriteClick = onFavoriteClick
                                )
                            }
                        }
                    }
                }

                if (filterArtists && searchResults.albumResults.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.tab_albums),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                        )
                    }
                    val albumList = searchResults.albumResults.toList()
                    if (albumList.isNotEmpty()) {
                        for ((album, matchingSongs) in albumList) {
                            item {
                                ListItem(
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent,
                                        headlineColor = blurColors.textColor,
                                        supportingColor = blurColors.textSecondaryColor
                                    ),
                                    supportingContent = { Text("${album.songs.size} canciones", color = blurColors.textSecondaryColor) },
                                    leadingContent = {
                                        AsyncImage(
                                            model = album.songs.firstOrNull()?.let { it.coverUrl ?: it.uri } ?: R.drawable.mploc_artwork_fallback,
                                            contentDescription = null,
                                            modifier = Modifier
                                                .size(50.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    },
                                    modifier = Modifier.clickable { onNavigateToAlbum(album) }
                                ) {
                                    Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis, color = blurColors.textColor)
                                }
                            }
                            itemsIndexed(matchingSongs) { index, song ->
                                val isFirst = index == 0
                                val isLast = index == matchingSongs.lastIndex
                                val isCurrent = song.id == currentlyPlayingId && activeCategory == "ALBUMS" && activePlaylistId == album.id
                                SongItem(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    song = song,
                                    currentlyPlaying = isCurrent,
                                    isPlaying = isPlaying && isCurrent,
                                    hasBlurBackground = blurColors.hasBlur,
                                    useCustomControlsColor = blurColors.useCustomControlsColor,
                                    controlsColorPalette = blurColors.controlsColorPalette,
                                    modifier = Modifier.padding(start = 32.dp),
                                    onClick = { 
                                        onSongClick(song, album.songs, "ALBUMS", album.id)
                                        onNavigateToAlbum(album)
                                    },
                                    onOptionsClick = { onOptionsClick(song) },
                                    onFavoriteClick = onFavoriteClick
                                )
                            }
                        }
                    }
                }

                if (filterFolders) {
                    searchResults.tagResults.filterKeys { it != sTabFavorites }.forEach { (tagName, songs) ->
                        if (songs.isNotEmpty()) {
                            item {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = tagName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clickable { onNavigateToFolder(tagName) }
                                        .padding(horizontal = 16.dp, vertical = 8.dp)
                                        .fillMaxWidth()
                                )
                            }
                            itemsIndexed(songs) { index, song ->
                                val isFirst = index == 0
                                val isLast = index == songs.lastIndex
                                val isCurrent = song.id == currentlyPlayingId && activeCategory == "FOLDERS"
                                SongItem(
                                    isFirst = isFirst,
                                    isLast = isLast,
                                    song = song,
                                    currentlyPlaying = isCurrent,
                                    isPlaying = isPlaying && isCurrent,
                                    hasBlurBackground = blurColors.hasBlur,
                                    useCustomControlsColor = blurColors.useCustomControlsColor,
                                    controlsColorPalette = blurColors.controlsColorPalette,
                                    onClick = {
                                        onSongClick(song, songs, "FOLDERS", tagName.hashCode().toLong())
                                        onNavigateToFolder(tagName)
                                    },
                                    onOptionsClick = { onOptionsClick(song) },
                                    onFavoriteClick = onFavoriteClick
                                )
                            }
                        } else {
                            item {
                                Spacer(modifier = Modifier.height(8.dp))
                                ListItem(
                                    colors = ListItemDefaults.colors(
                                        containerColor = Color.Transparent,
                                        headlineColor = blurColors.textColor,
                                        leadingIconColor = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary
                                    ),
                                    leadingContent = { 
                                        Icon(
                                            SolarIcons.Folder, 
                                            contentDescription = null, 
                                            tint = if (blurColors.hasBlur) Color.White else MaterialTheme.colorScheme.primary
                                        ) 
                                    },
                                    modifier = Modifier.clickable { onNavigateToFolder(tagName) }
                                ) {
                                    Text(tagName, color = blurColors.textColor)
                                }
                            }
                        }
                    }
                }
                
                if (query.isNotBlank() && (!filterSongs || searchResults.songs.isEmpty()) && (!filterPlaylists || searchResults.playlistResults.isEmpty()) && (!filterAlbums || searchResults.realAlbumResults.isEmpty()) && (!filterArtists || searchResults.albumResults.isEmpty()) && (!filterFolders || searchResults.tagResults.filterKeys { it != sTabFavorites }.all { (_, songs) -> songs.isEmpty() })) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(text = "No results found", color = blurColors.textSecondaryColor)
                            Surface(
                                onClick = {
                                    MurglarBridge.launchMurglarAutoSearch(
                                        context = context,
                                        targetService = MurglarTargetService.ALL,
                                        query = query
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = chipSelectedBg,
                                modifier = Modifier.bounceClick()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = SolarIcons.OpenInNew,
                                        contentDescription = null,
                                        tint = chipSelectedFg,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.murglar_pass_open_search),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = chipSelectedFg
                                    )
                                }
                            }
                        }
                    }
                }
                            }

                            ScrollToTopPill(
                                visible = isScrollToTopVisible.value,
                                onClick = {
                                    scope.launch {
                                        listState.fastSmoothScrollToItem(0)
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 20.dp),
                                hasBlurBackground = blurColors.hasBlur,
                                isDarkTheme = blurColors.isDark
                            )
                        }

                        SearchSource.MURGLAR_PASS -> {
                            val murglarLibrarySongs = remember(allSongs, query) {
                                val onlyMurglar = allSongs.filter { MurglarBridge.isMurglarSong(it) }
                                if (query.isBlank()) {
                                    onlyMurglar
                                } else {
                                    val terms = query.normalizeForSearch().split(Regex("\\s+")).filter { it.isNotBlank() }
                                    onlyMurglar.filter { song ->
                                        val hay = "${song.title} ${song.artist} ${song.album} ${song.folderName}".normalizeForSearch()
                                        terms.all { hay.contains(it) }
                                    }
                                }
                            }
                            val cardBg = if (isDarkSurface) Color(0xFF141416) else MaterialTheme.colorScheme.surfaceContainerHigh
                            val cardInnerBg = if (isDarkSurface) Color(0xFF1F1F23) else MaterialTheme.colorScheme.surfaceVariant
                            val folderLabel = remember(downloadFolderUri) {
                                MurglarBridge.formatDownloadFolderLabel(context, downloadFolderUri)
                            }

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(22.dp),
                                        color = cardBg,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isDarkSurface) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = cardInnerBg,
                                                    modifier = Modifier.size(40.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = SolarIcons.CloudDownload,
                                                            contentDescription = null,
                                                            tint = blurColors.textColor,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = stringResource(R.string.murglar_pass_card_title),
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = blurColors.textColor
                                                    )
                                                    Text(
                                                        text = stringResource(
                                                            if (isMurglarInstalled) R.string.murglar_status_installed
                                                            else R.string.murglar_status_not_installed
                                                        ),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = blurColors.textSecondaryColor
                                                    )
                                                }
                                            }

                                            Text(
                                                text = stringResource(R.string.murglar_pass_card_desc),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = blurColors.textSecondaryColor,
                                                lineHeight = 18.sp
                                            )

                                            // Download folder selector row
                                            Surface(
                                                onClick = {
                                                    try {
                                                        pickDownloadFolderLauncher.launch(
                                                            MurglarBridge.buildDownloadFolderPickerIntent(context)
                                                        )
                                                    } catch (e: Throwable) {
                                                        Toast.makeText(context, e.message ?: "Error", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                color = cardInnerBg,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .bounceClick()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = SolarIcons.FolderOpen,
                                                        contentDescription = null,
                                                        tint = blurColors.textColor,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = stringResource(R.string.murglar_download_folder_title),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = blurColors.textSecondaryColor
                                                        )
                                                        Text(
                                                            text = folderLabel,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = blurColors.textColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Text(
                                                        text = stringResource(R.string.murglar_change_folder),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = blurColors.textColor
                                                    )
                                                }
                                            }

                                            // Primary CTA: Search via Murglar Pass & download straight to chosen folder
                                            Surface(
                                                onClick = {
                                                    try {
                                                        pickMurglarForDownloadLauncher.launch(
                                                            MurglarBridge.buildMurglarPickerIntent(allowMultiple = true)
                                                        )
                                                    } catch (e: Throwable) {
                                                        Toast.makeText(
                                                            context,
                                                            context.getString(R.string.murglar_status_not_installed),
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                color = chipSelectedBg,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(48.dp)
                                                    .bounceClick()
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxSize(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    Icon(
                                                        imageVector = SolarIcons.Download,
                                                        contentDescription = null,
                                                        tint = chipSelectedFg,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        text = stringResource(R.string.murglar_pass_pick_download),
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = chipSelectedFg
                                                    )
                                                }
                                            }

                                            // Secondary row: Pick & Play + Open Murglar Search
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Surface(
                                                    onClick = {
                                                        try {
                                                            pickMurglarForPlayLauncher.launch(
                                                                MurglarBridge.buildMurglarPickerIntent(allowMultiple = false)
                                                            )
                                                        } catch (_: Throwable) {
                                                            Toast.makeText(
                                                                context,
                                                                context.getString(R.string.murglar_status_not_installed),
                                                                Toast.LENGTH_SHORT
                                                            ).show()
                                                        }
                                                    },
                                                    shape = RoundedCornerShape(14.dp),
                                                    color = cardInnerBg,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(44.dp)
                                                        .bounceClick()
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = SolarIcons.PlayBold,
                                                            contentDescription = null,
                                                            tint = blurColors.textColor,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(
                                                            text = stringResource(R.string.murglar_pass_pick_play),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = blurColors.textColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }

                                                Surface(
                                                    onClick = {
                                                        MurglarBridge.launchMurglarAutoSearch(
                                                            context = context,
                                                            targetService = MurglarTargetService.ALL,
                                                            query = query
                                                        )
                                                    },
                                                    shape = RoundedCornerShape(14.dp),
                                                    color = cardInnerBg,
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(44.dp)
                                                        .bounceClick()
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .padding(horizontal = 10.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = SolarIcons.OpenInNew,
                                                            contentDescription = null,
                                                            tint = blurColors.textColor,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                        Spacer(Modifier.width(6.dp))
                                                        Text(
                                                            text = stringResource(R.string.murglar_pass_open_search),
                                                            style = MaterialTheme.typography.labelMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = blurColors.textColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }

                                if (murglarLibrarySongs.isNotEmpty()) {
                                    item {
                                        Text(
                                            text = "${stringResource(R.string.search_source_murglar_pass)} (${murglarLibrarySongs.size})",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = blurColors.textSecondaryColor,
                                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
                                        )
                                    }
                                    itemsIndexed(murglarLibrarySongs, key = { _, s -> s.id }) { _, song ->
                                        Surface(
                                            onClick = { onSongClick(song, murglarLibrarySongs, "ALL", -300L) },
                                            shape = RoundedCornerShape(16.dp),
                                            color = cardBg,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                AsyncImage(
                                                    model = song.coverUrl ?: song.albumArtUri,
                                                    contentDescription = null,
                                                    modifier = Modifier
                                                        .size(46.dp)
                                                        .clip(RoundedCornerShape(10.dp)),
                                                    contentScale = ContentScale.Crop
                                                )
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = song.title,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = blurColors.textColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = buildString {
                                                            append(song.artist)
                                                            if (song.duration > 0L) {
                                                                append(" • ")
                                                                append(formatDuration(song.duration))
                                                            }
                                                        },
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = blurColors.textSecondaryColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { startSingleSongDownload(song) },
                                                    enabled = !isDownloading,
                                                    modifier = Modifier
                                                        .size(38.dp)
                                                        .bounceClick()
                                                ) {
                                                    Icon(
                                                        imageVector = SolarIcons.Download,
                                                        contentDescription = stringResource(R.string.murglar_download_track),
                                                        tint = blurColors.textColor,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        else -> {
                            val activeLabel = sourceLabels[selectedSource] ?: selectedSource.name
                            val targetService = selectedSource.murglarTarget ?: MurglarTargetService.ALL
                            val cardBg = if (isDarkSurface) Color(0xFF141416) else MaterialTheme.colorScheme.surfaceContainerHigh
                            val cardInnerBg = if (isDarkSurface) Color(0xFF1F1F23) else MaterialTheme.colorScheme.surfaceVariant
                            val folderLabel = remember(downloadFolderUri) {
                                MurglarBridge.formatDownloadFolderLabel(context, downloadFolderUri)
                            }
                            val hasQuery = query.trim().isNotEmpty()

                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                // 1. Primary 1-tap Search in Murglar card
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(22.dp),
                                        color = cardBg,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isDarkSurface) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(16.dp),
                                            verticalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Surface(
                                                    shape = CircleShape,
                                                    color = cardInnerBg,
                                                    modifier = Modifier.size(40.dp)
                                                ) {
                                                    Box(contentAlignment = Alignment.Center) {
                                                        Icon(
                                                            imageVector = searchSourceIcon(selectedSource),
                                                            contentDescription = null,
                                                            tint = blurColors.textColor,
                                                            modifier = Modifier.size(20.dp)
                                                        )
                                                    }
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = activeLabel,
                                                        style = MaterialTheme.typography.titleMedium,
                                                        fontWeight = FontWeight.Bold,
                                                        color = blurColors.textColor
                                                    )
                                                    Text(
                                                        text = if (hasQuery) {
                                                            "«${query.trim()}»"
                                                        } else {
                                                            stringResource(R.string.murglar_auto_search_enter_query)
                                                        },
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = blurColors.textSecondaryColor,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }

                                            // 1-tap button: opens Murglar, switches to chosen source, pastes query & searches!
                                            Surface(
                                                onClick = {
                                                    MurglarBridge.launchMurglarAutoSearch(
                                                        context = context,
                                                        targetService = targetService,
                                                        query = query
                                                    )
                                                },
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (hasQuery) chipSelectedBg else cardInnerBg,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(50.dp)
                                                    .bounceClick()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(horizontal = 16.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    Icon(
                                                        imageVector = searchSourceIcon(selectedSource),
                                                        contentDescription = null,
                                                        tint = if (hasQuery) chipSelectedFg else blurColors.textSecondaryColor,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        text = stringResource(R.string.murglar_auto_search_btn, activeLabel),
                                                        style = MaterialTheme.typography.labelLarge,
                                                        fontWeight = FontWeight.Bold,
                                                        color = if (hasQuery) chipSelectedFg else blurColors.textSecondaryColor,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // 2. Accessibility Auto-Search setup prompt (shown only when disabled)
                                if (!isA11yEnabled) {
                                    item {
                                        val statusAccent = Color(0xFFFBBF24)
                                        Surface(
                                            shape = RoundedCornerShape(20.dp),
                                            color = cardBg,
                                            border = BorderStroke(
                                                1.dp,
                                                if (isDarkSurface) Color.White.copy(alpha = 0.08f)
                                                else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(16.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = SolarIcons.Info,
                                                        contentDescription = null,
                                                        tint = statusAccent,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                    Text(
                                                        text = stringResource(R.string.murglar_a11y_status_off),
                                                        style = MaterialTheme.typography.titleSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = blurColors.textColor
                                                    )
                                                }

                                                Text(
                                                    text = stringResource(R.string.murglar_a11y_status_off_desc),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = blurColors.textSecondaryColor,
                                                    lineHeight = 18.sp
                                                )

                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Surface(
                                                        onClick = { MurglarAutoSearchCoordinator.openAccessibilitySettings(context) },
                                                        shape = RoundedCornerShape(12.dp),
                                                        color = chipSelectedBg,
                                                        modifier = Modifier
                                                            .weight(1.3f)
                                                            .height(42.dp)
                                                            .bounceClick()
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Text(
                                                                text = stringResource(R.string.murglar_a11y_enable_btn),
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = FontWeight.Bold,
                                                                color = chipSelectedFg,
                                                                maxLines = 1
                                                            )
                                                        }
                                                    }
                                                    Surface(
                                                        onClick = { MurglarAutoSearchCoordinator.openAppDetailsSettings(context) },
                                                        shape = RoundedCornerShape(12.dp),
                                                        color = cardInnerBg,
                                                        modifier = Modifier
                                                            .weight(0.9f)
                                                            .height(42.dp)
                                                            .bounceClick()
                                                    ) {
                                                        Box(contentAlignment = Alignment.Center) {
                                                            Text(
                                                                text = stringResource(R.string.murglar_a11y_app_info_btn),
                                                                style = MaterialTheme.typography.labelMedium,
                                                                fontWeight = FontWeight.SemiBold,
                                                                color = blurColors.textColor,
                                                                maxLines = 1
                                                            )
                                                        }
                                                    }
                                                }

                                                Text(
                                                    text = stringResource(R.string.murglar_a11y_restricted_tip),
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = blurColors.textSecondaryColor.copy(alpha = 0.85f),
                                                    lineHeight = 16.sp
                                                )
                                            }
                                        }
                                    }
                                }

                                // 3. Quick download folder bar & Murglar Pass direct download
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = cardBg,
                                        border = BorderStroke(
                                            1.dp,
                                            if (isDarkSurface) Color.White.copy(alpha = 0.08f) else MaterialTheme.colorScheme.outlineVariant
                                        ),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Surface(
                                                onClick = {
                                                    try {
                                                        pickDownloadFolderLauncher.launch(
                                                            MurglarBridge.buildDownloadFolderPickerIntent(context)
                                                        )
                                                    } catch (e: Throwable) {
                                                        Toast.makeText(context, e.message ?: "Error", Toast.LENGTH_SHORT).show()
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                color = cardInnerBg,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .bounceClick()
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = SolarIcons.FolderOpen,
                                                        contentDescription = null,
                                                        tint = blurColors.textColor,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = stringResource(R.string.murglar_download_folder_title),
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = blurColors.textSecondaryColor
                                                        )
                                                        Text(
                                                            text = folderLabel,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = blurColors.textColor,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                    }
                                                    Text(
                                                        text = stringResource(R.string.murglar_change_folder),
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
                                                        color = blurColors.textColor
                                                    )
                                                }
                                            }

                                            Surface(
                                                onClick = {
                                                    try {
                                                        pickMurglarForDownloadLauncher.launch(
                                                            MurglarBridge.buildMurglarPickerIntent(allowMultiple = true)
                                                        )
                                                    } catch (_: Throwable) {
                                                        Toast.makeText(
                                                            context,
                                                            context.getString(R.string.murglar_status_not_installed),
                                                            Toast.LENGTH_SHORT
                                                        ).show()
                                                    }
                                                },
                                                shape = RoundedCornerShape(12.dp),
                                                color = cardInnerBg,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(42.dp)
                                                    .bounceClick()
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxSize(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.Center
                                                ) {
                                                    Icon(
                                                        imageVector = SolarIcons.Download,
                                                        contentDescription = null,
                                                        tint = blurColors.textColor,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(8.dp))
                                                    Text(
                                                        text = stringResource(R.string.murglar_pass_pick_download),
                                                        style = MaterialTheme.typography.labelMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = blurColors.textColor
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
        }
    }

    if (showFilterDialog) {
        val sectionCustomizationEnabled = settings.isSectionCustomizationEnabled
        val hiddenTabs = settings.hiddenSectionTabs
        val isAllDisabled = sectionCustomizationEnabled && "ALL" in hiddenTabs
        val isPlaylistsDisabled = sectionCustomizationEnabled && "PLAYLISTS" in hiddenTabs
        val isAlbumsDisabled = sectionCustomizationEnabled && "ALBUMS" in hiddenTabs
        val isArtistsDisabled = sectionCustomizationEnabled && "ALBUMS" in hiddenTabs
        val isFoldersDisabled = sectionCustomizationEnabled && "FOLDERS" in hiddenTabs

        val checkboxColors = CheckboxDefaults.colors(
            checkedColor = blurColors.primaryTint,
            checkmarkColor = if (blurColors.hasBlur) {
                if (blurColors.useCustomControlsColor) Color.White else Color.Black
            } else {
                MaterialTheme.colorScheme.onPrimary
            }
        )
        Dialog(
            onDismissRequest = { showFilterDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            AppBlurBackdrop(
                hasBlurBackground = blurColors.hasBlur,
                isDarkTheme = blurColors.isDark,
                currentSong = currentSong,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp),
                shape = RoundedCornerShape(28.dp)
            ) {
                Surface(
                    color = if (blurColors.hasBlur) Color.Transparent else MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp)
                    ) {
                        Text(
                            text = sFilterTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = blurColors.textColor
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isAllDisabled) { filterSongs = !filterSongs }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = filterSongs,
                                    enabled = !isAllDisabled,
                                    onCheckedChange = { if (!isAllDisabled) filterSongs = it },
                                    colors = checkboxColors
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    sFilterAll,
                                    color = if (isAllDisabled) blurColors.textSecondaryColor.copy(alpha = 0.4f) else blurColors.textColor
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isPlaylistsDisabled) { filterPlaylists = !filterPlaylists }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = filterPlaylists,
                                    enabled = !isPlaylistsDisabled,
                                    onCheckedChange = { if (!isPlaylistsDisabled) filterPlaylists = it },
                                    colors = checkboxColors
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    sFilterPlaylist,
                                    color = if (isPlaylistsDisabled) blurColors.textSecondaryColor.copy(alpha = 0.4f) else blurColors.textColor
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isAlbumsDisabled) { filterAlbums = !filterAlbums }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = filterAlbums,
                                    enabled = !isAlbumsDisabled,
                                    onCheckedChange = { if (!isAlbumsDisabled) filterAlbums = it },
                                    colors = checkboxColors
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    sFilterAlbum,
                                    color = if (isAlbumsDisabled) blurColors.textSecondaryColor.copy(alpha = 0.4f) else blurColors.textColor
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isArtistsDisabled) { filterArtists = !filterArtists }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = filterArtists,
                                    enabled = !isArtistsDisabled,
                                    onCheckedChange = { if (!isArtistsDisabled) filterArtists = it },
                                    colors = checkboxColors
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    sFilterArtist,
                                    color = if (isArtistsDisabled) blurColors.textSecondaryColor.copy(alpha = 0.4f) else blurColors.textColor
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(enabled = !isFoldersDisabled) { filterFolders = !filterFolders }
                                    .padding(vertical = 4.dp)
                            ) {
                                Checkbox(
                                    checked = filterFolders,
                                    enabled = !isFoldersDisabled,
                                    onCheckedChange = { if (!isFoldersDisabled) filterFolders = it },
                                    colors = checkboxColors
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    sFilterFolder,
                                    color = if (isFoldersDisabled) blurColors.textSecondaryColor.copy(alpha = 0.4f) else blurColors.textColor
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { showFilterDialog = false },
                                modifier = Modifier.bounceClick()
                            ) {
                                Text(sFilterCancel, color = blurColors.textSecondaryColor)
                            }
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = {
                                    filterSongs = true
                                    filterPlaylists = true
                                    filterAlbums = true
                                    filterArtists = true
                                    filterFolders = true
                                },
                                modifier = Modifier.bounceClick()
                            ) {
                                Text(sFilterAll, color = blurColors.primaryTint, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

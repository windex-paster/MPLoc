package com.demonlab.lune.tools

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.font.FontFamily
import com.demonlab.lune.ui.theme.quicksand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class SettingsManager(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences = appContext.getSharedPreferences("lune_settings", Context.MODE_PRIVATE)

    private val _customTitleFlow = MutableStateFlow(prefs.getString("custom_title", "") ?: "")
    val customTitleFlow: StateFlow<String> = _customTitleFlow.asStateFlow()


    var isFirstRun: Boolean
        get() = prefs.getBoolean("is_first_run", true)
        set(value) = prefs.edit().putBoolean("is_first_run", value).apply()

    var lastKnownVersionCode: Int
        get() = prefs.getInt("last_known_version_code", 0)
        set(value) = prefs.edit().putInt("last_known_version_code", value).apply()

    var lastKnownVersionName: String
        get() = prefs.getString("last_known_version_name", "") ?: ""
        set(value) = prefs.edit().putString("last_known_version_name", value).apply()

    var optionsOrder: String
        get() = prefs.getString("options_order", "like,shuffle,repeat,crossfade,automix,timer,eq") ?: "like,shuffle,repeat,crossfade,automix,timer,eq"
        set(value) = prefs.edit().putString("options_order", value).apply()

    private val _hiddenFolders = mutableStateOf(prefs.getStringSet("hidden_folders", emptySet())?.toSet() ?: emptySet())
    var hiddenFolders: Set<String>
        get() = _hiddenFolders.value
        set(value) {
            val copy = value.toSet()
            _hiddenFolders.value = copy
            prefs.edit().putStringSet("hidden_folders", copy).apply()
        }

    var manuallyHiddenFolders: Set<String>
        get() = prefs.getStringSet("manually_hidden_folders", emptySet())?.toSet() ?: emptySet()
        set(value) {
            prefs.edit().putStringSet("manually_hidden_folders", value.toSet()).apply()
        }

    fun setFolderExcluded(folderName: String, excluded: Boolean, legacyFolderPath: String? = null) {
        val newHidden = hiddenFolders.toMutableSet()
        val newManual = manuallyHiddenFolders.toMutableSet()
        if (excluded) {
            newHidden.add(folderName)
            newManual.add(folderName)
        } else {
            newHidden.remove(folderName)
            newManual.remove(folderName)
            // Older builds also stored absolute paths. The library only reads names,
            // so the stale entry is dropped when the folder is included again.
            if (legacyFolderPath != null) {
                newHidden.remove(legacyFolderPath)
                newManual.remove(legacyFolderPath)
            }
        }
        manuallyHiddenFolders = newManual
        hiddenFolders = newHidden
    }

    fun applyPendingFolderScanExclusions(synced: List<Song>) {
        if (!isInitialFolderScanPending) return
        if (!showAllFoldersOnStart) {
            val uriStr = musicFolderUri
            if (!uriStr.isNullOrBlank()) {
                try {
                    val uri = android.net.Uri.parse(uriStr)
                    val pathSegment = uri.lastPathSegment?.substringAfterLast(":")
                    if (!pathSegment.isNullOrBlank()) {
                        val targetFolder = pathSegment.substringAfterLast("/")
                        val allowedFolderNames = synced.filter { song ->
                            song.path.contains("/$pathSegment/", ignoreCase = true) ||
                                song.path.contains("/$targetFolder/", ignoreCase = true)
                        }.map { it.folderName }.toSet()

                        val allFolderNames = synced.map { it.folderName }.toSet()
                        val foldersToHide = allFolderNames - allowedFolderNames
                        // Preserve only folders the user excluded by hand so switching to
                        // a folder that was previously auto-hidden makes it visible again.
                        val manualExclusions = manuallyHiddenFolders intersect allowedFolderNames
                        hiddenFolders = foldersToHide + manualExclusions
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
        isInitialFolderScanPending = false
    }

    private val _hiddenSongIds = mutableStateOf(prefs.getStringSet("hidden_song_ids", emptySet()) ?: emptySet())
    var hiddenSongIds: Set<String>
        get() = _hiddenSongIds.value
        set(value) {
            _hiddenSongIds.value = value
            prefs.edit().putStringSet("hidden_song_ids", value).apply()
        }

    private val _hiddenSongPaths = mutableStateOf(prefs.getStringSet("hidden_song_paths", emptySet()) ?: emptySet())
    var hiddenSongPaths: Set<String>
        get() = _hiddenSongPaths.value
        set(value) {
            _hiddenSongPaths.value = value
            prefs.edit().putStringSet("hidden_song_paths", value).apply()
        }

    fun hideSong(song: Song) {
        val ids = hiddenSongIds.toMutableSet()
        ids.add(song.id.toString())
        hiddenSongIds = ids

        if (song.path.isNotBlank()) {
            val paths = hiddenSongPaths.toMutableSet()
            paths.add(song.path)
            hiddenSongPaths = paths
        }
    }

    fun unhideSong(song: Song) {
        val ids = hiddenSongIds.toMutableSet()
        ids.remove(song.id.toString())
        hiddenSongIds = ids

        if (song.path.isNotBlank()) {
            val paths = hiddenSongPaths.toMutableSet()
            paths.remove(song.path)
            hiddenSongPaths = paths
        }
    }

    fun restoreAllHiddenSongs() {
        hiddenSongIds = emptySet()
        hiddenSongPaths = emptySet()
    }

    fun isSongHidden(song: Song): Boolean {
        if (hiddenSongIds.contains(song.id.toString())) return true
        if (song.path.isNotBlank() && hiddenSongPaths.contains(song.path)) return true
        return false
    }

    fun isSongHidden(songId: Long, songPath: String = ""): Boolean {
        if (hiddenSongIds.contains(songId.toString())) return true
        if (songPath.isNotBlank() && hiddenSongPaths.contains(songPath)) return true
        return false
    }

    private val _isFilterDurationEnabled = mutableStateOf(prefs.getBoolean("is_filter_duration_enabled", false))
    var isFilterDurationEnabled: Boolean
        get() = _isFilterDurationEnabled.value
        set(value) {
            _isFilterDurationEnabled.value = value
            prefs.edit().putBoolean("is_filter_duration_enabled", value).apply()
        }

    private val _filterMinDurationSeconds = mutableIntStateOf(prefs.getInt("filter_min_duration_seconds", 30))
    var filterMinDurationSeconds: Int
        get() = _filterMinDurationSeconds.intValue
        set(value) {
            _filterMinDurationSeconds.intValue = value
            prefs.edit().putInt("filter_min_duration_seconds", value).apply()
        }

    fun isSongFiltered(song: Song): Boolean {
        if (isSongHidden(song)) return true
        if (isFilterDurationEnabled && song.duration < filterMinDurationSeconds * 1000L) return true
        return false
    }

    fun isSongFiltered(songId: Long, songPath: String = "", duration: Long = 0L): Boolean {
        if (isSongHidden(songId, songPath)) return true
        if (isFilterDurationEnabled && duration > 0L && duration < filterMinDurationSeconds * 1000L) return true
        return false
    }

    // Deprecated: used for backward compatibility if needed, but we use hiddenFolders now
    var showWhatsappAudio: Boolean
        get() = !hiddenFolders.contains("WhatsApp Audio")
        set(value) {
            setFolderExcluded("WhatsApp Audio", excluded = !value)
        }

    var enableHiFi: Boolean
        get() = prefs.getBoolean("enable_hifi", true)
        set(value) = prefs.edit().putBoolean("enable_hifi", value).apply()

    var is32BitFloatEnabled: Boolean
        get() = prefs.getBoolean("is_32bit_float_enabled", true)
        set(value) = prefs.edit().putBoolean("is_32bit_float_enabled", value).apply()

    var isExclusiveModeEnabled: Boolean
        get() = prefs.getBoolean("is_exclusive_mode_enabled", false)
        set(value) = prefs.edit().putBoolean("is_exclusive_mode_enabled", value).apply()

    var stopOnTaskRemoved: Boolean
        get() = prefs.getBoolean("stop_on_task_removed", false)
        set(value) = prefs.edit().putBoolean("stop_on_task_removed", value).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean("keep_screen_on", false)
        set(value) = prefs.edit().putBoolean("keep_screen_on", value).apply()

    var showSectionHeaders: Boolean
        get() = prefs.getBoolean("show_section_headers", true)
        set(value) = prefs.edit().putBoolean("show_section_headers", value).apply()

    private val _themeMode = mutableStateOf(prefs.getInt("theme_mode", 0))
    var themeMode: Int
        get() = _themeMode.value
        set(value) {
            _themeMode.value = value
            prefs.edit().putInt("theme_mode", value).apply()
        }

    var forceDarkMode: Boolean
        get() = prefs.getBoolean("force_dark_mode", false)
        set(value) = prefs.edit().putBoolean("force_dark_mode", value).apply()

    var sortOption: String
        get() = prefs.getString("sort_option", "ALPHABETICAL") ?: "ALPHABETICAL"
        set(value) = prefs.edit().putString("sort_option", value).apply()

    var defaultAlbumSortOption: String
        get() = prefs.getString("default_album_sort_option", "TRACK_NUMBER") ?: "TRACK_NUMBER"
        set(value) = prefs.edit().putString("default_album_sort_option", value).apply()

    var defaultArtistSortOption: String
        get() = prefs.getString("default_artist_sort_option", "ALPHABETICAL") ?: "ALPHABETICAL"
        set(value) = prefs.edit().putString("default_artist_sort_option", value).apply()

    var defaultPlaylistSortOption: String
        get() = prefs.getString("default_playlist_sort_option", "CUSTOM") ?: "CUSTOM"
        set(value) = prefs.edit().putString("default_playlist_sort_option", value).apply()

    fun getDefaultSortOption(key: String): String {
        return when {
            key.startsWith("album_") -> defaultAlbumSortOption
            key.startsWith("artist_") -> defaultArtistSortOption
            key.startsWith("playlist_") -> defaultPlaylistSortOption
            else -> "ALPHABETICAL"
        }
    }

    fun getSortOption(key: String): String {
        val defaultOpt = when {
            key.startsWith("album_") -> defaultAlbumSortOption
            key.startsWith("artist_") -> defaultArtistSortOption
            key.startsWith("playlist_") -> defaultPlaylistSortOption
            else -> sortOption
        }
        return prefs.getString("sort_option_$key", defaultOpt) ?: defaultOpt
    }

    fun setSortOption(key: String, option: String) {
        prefs.edit().putString("sort_option_$key", option).apply()
    }

    var tracksViewStyle: Int
        get() = prefs.getInt("tracks_view_style", 0) // 0 = List, 1 = Grid
        set(value) = prefs.edit().putInt("tracks_view_style", value).apply()

    var albumViewStyle: Int
        get() = prefs.getInt("album_view_style", 0) // 0 = Grid, 1 = Carousel
        set(value) = prefs.edit().putInt("album_view_style", value).apply()

    var albumBrowseMode: Boolean
        get() = prefs.getBoolean("album_browse_mode", false) // false = Artists, true = Albums
        set(value) = prefs.edit().putBoolean("album_browse_mode", value).apply()

    var isSectionCustomizationEnabled: Boolean
        get() = prefs.getBoolean("section_customization_enabled", false)
        set(value) = prefs.edit().putBoolean("section_customization_enabled", value).apply()

    var isScrollToTopEnabled: Boolean
        get() = prefs.getBoolean("scroll_to_top_enabled", true)
        set(value) = prefs.edit().putBoolean("scroll_to_top_enabled", value).apply()

    var widgetUseSolidBackground: Boolean
        get() = prefs.getBoolean("widget_use_solid_background", false)
        set(value) = prefs.edit().putBoolean("widget_use_solid_background", value).apply()

    // 0 = Blur Art, 1 = Dynamic Gradient, 2 = Frosted Glass, 3 = Solid Color
    var widgetBackgroundMode: Int
        get() = prefs.getInt("widget_background_mode", if (widgetUseSolidBackground) 3 else 0)
        set(value) {
            prefs.edit()
                .putInt("widget_background_mode", value)
                .putBoolean("widget_use_solid_background", value == 3)
                .apply()
        }

    var widgetLightBackgroundColor: Int
        get() = prefs.getInt("widget_light_background_color", 0xFFF7F7FA.toInt())
        set(value) = prefs.edit().putInt("widget_light_background_color", value).apply()

    var widgetDarkBackgroundColor: Int
        get() = prefs.getInt("widget_dark_background_color", 0xFF141418.toInt())
        set(value) = prefs.edit().putInt("widget_dark_background_color", value).apply()

    var widgetBackgroundDarkness: Float
        get() = prefs.getFloat("widget_background_darkness", 0.45f)
        set(value) = prefs.edit().putFloat("widget_background_darkness", value).apply()

    var widgetBackgroundBlur: Int
        get() = prefs.getInt("widget_background_blur", 50)
        set(value) = prefs.edit().putInt("widget_background_blur", value).apply()

    var widgetBackgroundOpacity: Float
        get() = prefs.getFloat("widget_background_opacity", 0.92f)
        set(value) = prefs.edit().putFloat("widget_background_opacity", value).apply()

    var widgetCornerRadius: Int
        get() = prefs.getInt("widget_corner_radius", 26)
        set(value) = prefs.edit().putInt("widget_corner_radius", value).apply()

    var widgetShowBorder: Boolean
        get() = prefs.getBoolean("widget_show_border", true)
        set(value) = prefs.edit().putBoolean("widget_show_border", value).apply()

    var widgetCircularCover: Boolean
        get() = prefs.getBoolean("widget_circular_cover", false)
        set(value) = prefs.edit().putBoolean("widget_circular_cover", value).apply()

    var widgetVinylCover: Boolean
        get() = prefs.getBoolean("widget_vinyl_cover", false)
        set(value) = prefs.edit().putBoolean("widget_vinyl_cover", value).apply()

    // 0 = Rounded, 1 = Square, 2 = Circular, 3 = Vinyl
    var widgetCoverStyle: Int
        get() = prefs.getInt(
            "widget_cover_style",
            when {
                widgetCircularCover && widgetVinylCover -> 3
                widgetCircularCover -> 2
                else -> 0
            }
        )
        set(value) {
            prefs.edit()
                .putInt("widget_cover_style", value)
                .putBoolean("widget_circular_cover", value == 2 || value == 3)
                .putBoolean("widget_vinyl_cover", value == 3)
                .apply()
        }

    var widgetCoverCornerRadius: Int
        get() = prefs.getInt("widget_cover_corner_radius", 16)
        set(value) = prefs.edit().putInt("widget_cover_corner_radius", value).apply()

    // 0 = Dynamic from Art, 1 = Monochrome, 2 = Custom Color
    var widgetAccentMode: Int
        get() = prefs.getInt("widget_accent_mode", 0)
        set(value) = prefs.edit().putInt("widget_accent_mode", value).apply()

    var widgetCustomAccentColor: Int
        get() = prefs.getInt("widget_custom_accent_color", 0xFF93C5FD.toInt())
        set(value) = prefs.edit().putInt("widget_custom_accent_color", value).apply()

    var widgetShowProgress: Boolean
        get() = prefs.getBoolean("widget_show_progress", true)
        set(value) = prefs.edit().putBoolean("widget_show_progress", value).apply()

    var widgetShowFavorite: Boolean
        get() = prefs.getBoolean("widget_show_favorite", true)
        set(value) = prefs.edit().putBoolean("widget_show_favorite", value).apply()

    // 0 = Minimal (icon only), 1 = Filled Accent Circle, 2 = Glass Circle
    var widgetPlayButtonStyle: Int
        get() = prefs.getInt("widget_play_button_style", 1)
        set(value) = prefs.edit().putInt("widget_play_button_style", value).apply()

    // 0 = Compact, 1 = Standard, 2 = Large
    var widgetTextScale: Int
        get() = prefs.getInt("widget_text_scale", 1)
        set(value) = prefs.edit().putInt("widget_text_scale", value).apply()

    // 0 = Center, 1 = Start (Left)
    var widgetTextAlignment: Int
        get() = prefs.getInt("widget_text_alignment", 0)
        set(value) = prefs.edit().putInt("widget_text_alignment", value).apply()

    fun resetWidgetSettings() {
        prefs.edit()
            .putBoolean("widget_use_solid_background", false)
            .putInt("widget_background_mode", 0)
            .putInt("widget_light_background_color", 0xFFF7F7FA.toInt())
            .putInt("widget_dark_background_color", 0xFF141418.toInt())
            .putFloat("widget_background_darkness", 0.45f)
            .putInt("widget_background_blur", 50)
            .putFloat("widget_background_opacity", 0.92f)
            .putInt("widget_corner_radius", 26)
            .putBoolean("widget_show_border", true)
            .putBoolean("widget_circular_cover", false)
            .putBoolean("widget_vinyl_cover", false)
            .putInt("widget_cover_style", 0)
            .putInt("widget_cover_corner_radius", 16)
            .putInt("widget_accent_mode", 0)
            .putInt("widget_custom_accent_color", 0xFF93C5FD.toInt())
            .putBoolean("widget_show_progress", true)
            .putBoolean("widget_show_favorite", true)
            .putInt("widget_play_button_style", 1)
            .putInt("widget_text_scale", 1)
            .putInt("widget_text_alignment", 0)
            .apply()
    }

    var hiddenSectionTabs: Set<String>
        get() = prefs.getStringSet("hidden_section_tabs", emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet("hidden_section_tabs", value).apply()

    var defaultSectionTab: String
        get() = prefs.getString("default_section_tab", "") ?: ""
        set(value) = prefs.edit().putString("default_section_tab", value).apply()

    var sectionOrder: List<String>
        get() = prefs.getString("section_order", "")
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: emptyList()
        set(value) = prefs.edit()
            .putString("section_order", value.joinToString(","))
            .apply()

    var isSortAscending: Boolean
        get() = prefs.getBoolean("is_sort_ascending", true)
        set(value) = prefs.edit().putBoolean("is_sort_ascending", value).apply()

    fun getDefaultIsSortAscending(key: String): Boolean {
        return when {
            key.startsWith("album_") || key.startsWith("artist_") || key.startsWith("playlist_") -> true
            else -> isSortAscending
        }
    }

    fun getIsSortAscending(key: String): Boolean {
        return prefs.getBoolean("is_sort_ascending_$key", getDefaultIsSortAscending(key))
    }

    fun setIsSortAscending(key: String, ascending: Boolean) {
        prefs.edit().putBoolean("is_sort_ascending_$key", ascending).apply()
    }

    var isCaseSensitiveSort: Boolean
        get() = prefs.getBoolean("is_case_sensitive_sort", false)
        set(value) = prefs.edit().putBoolean("is_case_sensitive_sort", value).apply()

    fun getIsCaseSensitiveSort(key: String): Boolean {
        return prefs.getBoolean("is_case_sensitive_sort_$key", isCaseSensitiveSort)
    }

    fun setIsCaseSensitiveSort(key: String, caseSensitive: Boolean) {
        prefs.edit().putBoolean("is_case_sensitive_sort_$key", caseSensitive).apply()
    }

    var isShuffle: Boolean
        get() = prefs.getBoolean("is_shuffle", false)
        set(value) = prefs.edit().putBoolean("is_shuffle", value).apply()

    var isCrossfade: Boolean
        get() = prefs.getBoolean("is_crossfade", false)
        set(value) = prefs.edit().putBoolean("is_crossfade", value).apply()

    var isCrossfadeCustomDuration: Boolean
        get() = prefs.getBoolean("is_crossfade_custom_duration", false)
        set(value) = prefs.edit().putBoolean("is_crossfade_custom_duration", value).apply()

    var crossfadeDurationSeconds: Int
        get() = prefs.getInt("crossfade_duration_seconds", 12)
        set(value) = prefs.edit().putInt("crossfade_duration_seconds", value).apply()

    var isAutomix: Boolean
        get() = prefs.getBoolean("is_automix", false)
        set(value) = prefs.edit().putBoolean("is_automix", value).apply()

    var repeatMode: Int
        get() = prefs.getInt("repeat_mode", 0) // 0: Off, 1: One, 2: All
        set(value) = prefs.edit().putInt("repeat_mode", value).apply()

    var seamlessLooping: Boolean
        get() = prefs.getBoolean("seamless_looping", true)
        set(value) = prefs.edit().putBoolean("seamless_looping", value).apply()

    var isEqEnabled: Boolean
        get() = prefs.getBoolean("is_eq_enabled", false)
        set(value) = prefs.edit().putBoolean("is_eq_enabled", value).apply()

    var eqBandLevels: String
        get() = prefs.getString("eq_band_levels", "") ?: ""
        set(value) = prefs.edit().putString("eq_band_levels", value).apply()

    var activeEqPresetName: String
        get() = prefs.getString("active_eq_preset_name", "") ?: ""
        set(value) = prefs.edit().putString("active_eq_preset_name", value).apply()

    var lastEqPresetName: String
        get() = prefs.getString("last_eq_preset_name", "") ?: ""
        set(value) = prefs.edit().putString("last_eq_preset_name", value).apply()

    var lastEqBandLevels: String
        get() = prefs.getString("last_eq_band_levels", "") ?: ""
        set(value) = prefs.edit().putString("last_eq_band_levels", value).apply()

    var customEqPresetsJson: String
        get() = prefs.getString("custom_eq_presets", "[]") ?: "[]"
        set(value) = prefs.edit().putString("custom_eq_presets", value).apply()

    var isBassBoostEnabled: Boolean
        get() = prefs.getBoolean("is_bass_enabled", false)
        set(value) = prefs.edit().putBoolean("is_bass_enabled", value).apply()

    var bassBoostLevel: Int
        get() = prefs.getInt("bass_boost_level", 900)
        set(value) = prefs.edit().putInt("bass_boost_level", value).apply()

    var isSpatialAudioEnabled: Boolean
        get() = prefs.getBoolean("is_spatial_audio_enabled", false)
        set(value) {
            prefs.edit().putBoolean("is_spatial_audio_enabled", value).apply()
        }

    var language: String
        get() = prefs.getString("language", "system") ?: "system"
        set(value) = prefs.edit().putString("language", value).apply()

    var appIcon: String
        get() = prefs.getString("app_icon", "default") ?: "default"
        set(value) = prefs.edit().putString("app_icon", value).apply()

    var customTitle: String
        get() = prefs.getString("custom_title", "") ?: ""
        set(value) {
            prefs.edit().putString("custom_title", value).apply()
            _customTitleFlow.value = value
        }

    var lastPlayedSongId: Long
        get() = prefs.getLong("last_played_song_id", -1L)
        set(value) = prefs.edit().putLong("last_played_song_id", value).apply()

    var lastCategory: String
        get() = prefs.getString("last_category", "") ?: ""
        set(value) = prefs.edit().putString("last_category", value).apply()



    var activeCategory: String
        get() = prefs.getString("active_category", "") ?: ""
        set(value) = prefs.edit().putString("active_category", value).apply()

    var isFullPlayerVisualizerEnabled: Boolean
        get() = prefs.getBoolean("is_full_player_visualizer_enabled", false)
        set(value) = prefs.edit().putBoolean("is_full_player_visualizer_enabled", value).apply()

    var isMiniPlayerVisualizerEnabled: Boolean
        get() = prefs.getBoolean("is_mini_player_visualizer_enabled", false)
        set(value) = prefs.edit().putBoolean("is_mini_player_visualizer_enabled", value).apply()

    var isCinematicPlayerEnabled: Boolean
        get() = prefs.getBoolean("is_cinematic_player_enabled", false)
        set(value) = prefs.edit().putBoolean("is_cinematic_player_enabled", value).apply()

    private val _playerStyle = mutableIntStateOf(prefs.getInt("player_style", 0))
    var playerStyle: Int
        get() = _playerStyle.intValue
        set(value) {
            _playerStyle.intValue = value
            prefs.edit().putInt("player_style", value).apply()
        }

    var sleepTimerFadeSeconds: Int
        get() = prefs.getInt("sleep_timer_fade_seconds", 0)
        set(value) = prefs.edit().putInt("sleep_timer_fade_seconds", value).apply()

    var audioEffectMode: Int
        get() = prefs.getInt("audio_effect_mode", 0)
        set(value) = prefs.edit().putInt("audio_effect_mode", value).apply()
        
    var isHapticVibrationEnabled: Boolean
        get() = prefs.getBoolean("is_haptic_vibration_enabled", true)
        set(value) = prefs.edit().putBoolean("is_haptic_vibration_enabled", value).apply()

    var isSongInfoEnabled: Boolean
        get() = prefs.getBoolean("is_song_info_enabled", false)
        set(value) = prefs.edit().putBoolean("is_song_info_enabled", value).apply()

    private val _isBitrateOnList = mutableStateOf(prefs.getBoolean("is_bitrate_on_list", true))
    var isBitrateOnList: Boolean
        get() = _isBitrateOnList.value
        set(value) {
            _isBitrateOnList.value = value
            prefs.edit().putBoolean("is_bitrate_on_list", value).apply()
        }

    private val _isBitrateOnPlayer = mutableStateOf(prefs.getBoolean("is_bitrate_on_player", true))
    var isBitrateOnPlayer: Boolean
        get() = _isBitrateOnPlayer.value
        set(value) {
            _isBitrateOnPlayer.value = value
            prefs.edit().putBoolean("is_bitrate_on_player", value).apply()
        }

    private val _isOptionsBarVisible = mutableStateOf(prefs.getBoolean("is_options_bar_visible", false))
    var isOptionsBarVisible: Boolean
        get() = _isOptionsBarVisible.value
        set(value) {
            _isOptionsBarVisible.value = value
            prefs.edit().putBoolean("is_options_bar_visible", value).apply()
        }

    private val _isMiniPlayerMinimized = mutableStateOf(prefs.getBoolean("is_mini_player_minimized", false))
    var isMiniPlayerMinimized: Boolean
        get() = _isMiniPlayerMinimized.value
        set(value) {
            _isMiniPlayerMinimized.value = value
            prefs.edit().putBoolean("is_mini_player_minimized", value).apply()
        }

    private val _isLyricsOnCoverEnabled = mutableStateOf(prefs.getBoolean("is_lyrics_on_cover_enabled", false))
    var isLyricsOnCoverEnabled: Boolean
        get() = _isLyricsOnCoverEnabled.value
        set(value) {
            _isLyricsOnCoverEnabled.value = value
            prefs.edit().putBoolean("is_lyrics_on_cover_enabled", value).apply()
        }

    private val _showCoverLyrics = mutableStateOf(prefs.getBoolean("show_cover_lyrics", false))
    var showCoverLyrics: Boolean
        get() = _showCoverLyrics.value
        set(value) {
            _showCoverLyrics.value = value
            prefs.edit().putBoolean("show_cover_lyrics", value).apply()
        }

    private val _isBlurEnabled = mutableStateOf(prefs.getBoolean("is_blur_enabled", true))
    var isBlurEnabled: Boolean
        get() = _isBlurEnabled.value
        set(value) {
            _isBlurEnabled.value = value
            prefs.edit().putBoolean("is_blur_enabled", value).apply()
            if (value) {
                isBlurCinematicMode = true
                isBlurControlsEnabled = true
            }
        }

    /** Always active in both dark and light themes when blur is enabled */
    var isBlurDarkMode: Boolean
        get() = true
        set(_) {
            prefs.edit().putBoolean("is_blur_dark_mode", true).apply()
        }

    /** Always active in both dark and light themes when blur is enabled */
    var isBlurLightMode: Boolean
        get() = true
        set(_) {
            prefs.edit().putBoolean("is_blur_light_mode", true).apply()
        }

    private val _isBlurCinematicMode = mutableStateOf(prefs.getBoolean("is_blur_cinematic_mode", true))
    var isBlurCinematicMode: Boolean
        get() = _isBlurCinematicMode.value
        set(value) {
            _isBlurCinematicMode.value = value
            prefs.edit().putBoolean("is_blur_cinematic_mode", value).apply()
        }

    private val _isBlurControlsEnabled = mutableStateOf(prefs.getBoolean("is_blur_controls_enabled", true))
    var isBlurControlsEnabled: Boolean
        get() = _isBlurControlsEnabled.value
        set(value) {
            _isBlurControlsEnabled.value = value
            prefs.edit().putBoolean("is_blur_controls_enabled", value).apply()
        }

    private val _lyricsTextAlignment = mutableStateOf(prefs.getInt("lyrics_text_alignment", 0))
    var lyricsTextAlignment: Int
        get() = _lyricsTextAlignment.value
        set(value) {
            _lyricsTextAlignment.value = value
            prefs.edit().putInt("lyrics_text_alignment", value).apply()
        }

    var lyricsSpeedIndex: Int
        get() = prefs.getInt("lyrics_speed_index", 0)
        set(value) = prefs.edit().putInt("lyrics_speed_index", value).apply()

    private val _isGesturesEnabled = mutableStateOf(prefs.getBoolean("is_gestures_enabled", true))
    var isGesturesEnabled: Boolean
        get() = _isGesturesEnabled.value
        set(value) {
            _isGesturesEnabled.value = value
            prefs.edit().putBoolean("is_gestures_enabled", value).apply()
        }

    var swipeUpAction: Int
        get() = prefs.getInt("swipe_up_action", 0)
        set(value) = prefs.edit().putInt("swipe_up_action", value).apply()

    var dailyListeningTime: Long
        get() = prefs.getLong("daily_listening_time", 0L)
        set(value) = prefs.edit().putLong("daily_listening_time", value).apply()

    var lastStatsResetTimestamp: Long
        get() = prefs.getLong("last_stats_reset_timestamp", 0L)
        set(value) = prefs.edit().putLong("last_stats_reset_timestamp", value).apply()

    var musicFolderUri: String?
        get() = prefs.getString("music_folder_uri", null)
        set(value) = prefs.edit().putString("music_folder_uri", value).apply()
        
    var isInitialFolderScanPending: Boolean
        get() = prefs.getBoolean("is_initial_folder_scan_pending", false)
        set(value) = prefs.edit().putBoolean("is_initial_folder_scan_pending", value).apply()

    var showAllFoldersOnStart: Boolean
        get() = prefs.getBoolean("show_all_folders_on_start", false)
        set(value) = prefs.edit().putBoolean("show_all_folders_on_start", value).apply()

    var folderHierarchyMode: Boolean
        get() = prefs.getBoolean("folder_hierarchy_mode", false)
        set(value) = prefs.edit().putBoolean("folder_hierarchy_mode", value).apply()

    var useCustomColors: Boolean
        get() = prefs.getBoolean("use_custom_colors", false)
        set(value) = prefs.edit().putBoolean("use_custom_colors", value).apply()

    var customColorPalette: Int
        get() = prefs.getInt("custom_color_palette", 0)
        set(value) = prefs.edit().putInt("custom_color_palette", value).apply()

    var showBackupWarning: Boolean
        get() = prefs.getBoolean("show_backup_warning", true)
        set(value) = prefs.edit().putBoolean("show_backup_warning", value).apply()

    var isAutoSyncBackupEnabled: Boolean
        get() = prefs.getBoolean("auto_sync_backup_enabled", false)
        set(value) = prefs.edit().putBoolean("auto_sync_backup_enabled", value).apply()

    var autoSyncBackupUri: String?
        get() = prefs.getString("auto_sync_backup_uri", null)
        set(value) = prefs.edit().putString("auto_sync_backup_uri", value).apply()

    var useAmoledPitchBlack: Boolean
        get() = prefs.getBoolean("use_amoled_pitch_black", false)
        set(value) = prefs.edit().putBoolean("use_amoled_pitch_black", value).apply()

    var showAiSection: Boolean
        get() = prefs.getBoolean("show_ai_section", true)
        set(value) = prefs.edit().putBoolean("show_ai_section", value).apply()

    private val _coverShape = mutableStateOf(prefs.getInt("cover_shape", 0))
    var coverShape: Int
        get() = _coverShape.value
        set(value) {
            _coverShape.value = value
            prefs.edit().putInt("cover_shape", value).apply()
        }

    private val _coverScale = mutableStateOf(prefs.getFloat("cover_scale", 1.0f))
    var coverScale: Float
        get() = _coverScale.value
        set(value) {
            _coverScale.value = value
            prefs.edit().putFloat("cover_scale", value).apply()
        }

    private val _coverSpin = mutableStateOf(prefs.getBoolean("cover_spin", true))
    var coverSpin: Boolean
        get() = _coverSpin.value
        set(value) {
            _coverSpin.value = value
            prefs.edit().putBoolean("cover_spin", value).apply()
        }

    private val _coverVinylEffect = mutableStateOf(prefs.getBoolean("cover_vinyl_effect", false))
    var coverVinylEffect: Boolean
        get() = _coverVinylEffect.value
        set(value) {
            _coverVinylEffect.value = value
            prefs.edit().putBoolean("cover_vinyl_effect", value).apply()
        }

    private val _controlsIconStyle = mutableStateOf(prefs.getInt("controls_icon_style", 0))
    var controlsIconStyle: Int
        get() = _controlsIconStyle.value
        set(value) {
            _controlsIconStyle.value = value
            prefs.edit().putInt("controls_icon_style", value).apply()
        }

    private val _isControlsFilled = mutableStateOf(prefs.getBoolean("is_controls_filled", false))
    var isControlsFilled: Boolean
        get() = _isControlsFilled.value
        set(value) {
            _isControlsFilled.value = value
            prefs.edit().putBoolean("is_controls_filled", value).apply()
        }

    private val _useCustomControlsColor = mutableStateOf(prefs.getBoolean("use_custom_controls_color", false))
    var useCustomControlsColor: Boolean
        get() = _useCustomControlsColor.value
        set(value) {
            _useCustomControlsColor.value = value
            prefs.edit().putBoolean("use_custom_controls_color", value).apply()
        }

    private val _controlsColorPalette = mutableStateOf(prefs.getInt("controls_color_palette", 0))
    var controlsColorPalette: Int
        get() = _controlsColorPalette.value
        set(value) {
            _controlsColorPalette.value = value
            prefs.edit().putInt("controls_color_palette", value).apply()
        }

    private val _progressBarStyle = mutableStateOf(prefs.getInt("progress_bar_style", 0))
    var progressBarStyle: Int
        get() = _progressBarStyle.value
        set(value) {
            _progressBarStyle.value = value
            prefs.edit().putInt("progress_bar_style", value).apply()
        }

    private val _playerBackgroundMode = mutableIntStateOf(
        prefs.getInt(
            "player_background_mode",
            if (prefs.getBoolean("is_player_gradient_background_enabled", false)) 1 else 0
        )
    )
    /** 0 = Pure Black (#000000), 1 = Dynamic Gradient, 2 = Blur Art */
    var playerBackgroundMode: Int
        get() = _playerBackgroundMode.intValue
        set(value) {
            _playerBackgroundMode.intValue = value
            val isGrad = value == 1
            _isPlayerGradientBackgroundEnabled.value = isGrad
            prefs.edit()
                .putInt("player_background_mode", value)
                .putBoolean("is_player_gradient_background_enabled", isGrad)
                .apply()
        }

    private val _isPlayerGradientBackgroundEnabled = mutableStateOf(prefs.getBoolean("is_player_gradient_background_enabled", false))
    var isPlayerGradientBackgroundEnabled: Boolean
        get() = _isPlayerGradientBackgroundEnabled.value
        set(value) {
            _isPlayerGradientBackgroundEnabled.value = value
            val nextMode = if (value) 1 else if (_playerBackgroundMode.intValue == 1) 0 else _playerBackgroundMode.intValue
            _playerBackgroundMode.intValue = nextMode
            prefs.edit()
                .putBoolean("is_player_gradient_background_enabled", value)
                .putInt("player_background_mode", nextMode)
                .apply()
        }

    private val _playerCoverCornerRadius = mutableIntStateOf(prefs.getInt("player_cover_corner_radius", 20))
    var playerCoverCornerRadius: Int
        get() = _playerCoverCornerRadius.intValue
        set(value) {
            _playerCoverCornerRadius.intValue = value
            prefs.edit().putInt("player_cover_corner_radius", value).apply()
        }

    private val _playerCoverAmbientGlow = mutableStateOf(prefs.getBoolean("player_cover_ambient_glow", false))
    var playerCoverAmbientGlow: Boolean
        get() = _playerCoverAmbientGlow.value
        set(value) {
            _playerCoverAmbientGlow.value = value
            prefs.edit().putBoolean("player_cover_ambient_glow", value).apply()
        }

    private val _playerShowRemainingTime = mutableStateOf(prefs.getBoolean("player_show_remaining_time", false))
    var playerShowRemainingTime: Boolean
        get() = _playerShowRemainingTime.value
        set(value) {
            _playerShowRemainingTime.value = value
            prefs.edit().putBoolean("player_show_remaining_time", value).apply()
        }

    private val _playerShowQuickCards = mutableStateOf(prefs.getBoolean("player_show_quick_cards", true))
    var playerShowQuickCards: Boolean
        get() = _playerShowQuickCards.value
        set(value) {
            _playerShowQuickCards.value = value
            prefs.edit().putBoolean("player_show_quick_cards", value).apply()
        }

    private val _playerShowOutputBar = mutableStateOf(prefs.getBoolean("player_show_output_bar", true))
    var playerShowOutputBar: Boolean
        get() = _playerShowOutputBar.value
        set(value) {
            _playerShowOutputBar.value = value
            prefs.edit().putBoolean("player_show_output_bar", value).apply()
        }

    private val _playerDoubleTapCoverAction = mutableIntStateOf(prefs.getInt("player_double_tap_cover_action", 0))
    /** 0 = Play/Pause, 1 = Favorite, 2 = Off */
    var playerDoubleTapCoverAction: Int
        get() = _playerDoubleTapCoverAction.intValue
        set(value) {
            _playerDoubleTapCoverAction.intValue = value
            prefs.edit().putInt("player_double_tap_cover_action", value).apply()
        }

    private val _isOnlineLyricsEnabled = mutableStateOf(prefs.getBoolean("is_online_lyrics_enabled", true))
    var isOnlineLyricsEnabled: Boolean
        get() = _isOnlineLyricsEnabled.value
        set(value) {
            _isOnlineLyricsEnabled.value = value
            prefs.edit().putBoolean("is_online_lyrics_enabled", value).apply()
        }

    private val _lyricsFontSize = mutableIntStateOf(prefs.getInt("lyrics_font_size", 1))
    /** 0 = Compact, 1 = Standard, 2 = Large */
    var lyricsFontSize: Int
        get() = _lyricsFontSize.intValue
        set(value) {
            _lyricsFontSize.intValue = value
            prefs.edit().putInt("lyrics_font_size", value).apply()
        }

    private val _lyricsKeepScreenOn = mutableStateOf(prefs.getBoolean("lyrics_keep_screen_on", true))
    var lyricsKeepScreenOn: Boolean
        get() = _lyricsKeepScreenOn.value
        set(value) {
            _lyricsKeepScreenOn.value = value
            prefs.edit().putBoolean("lyrics_keep_screen_on", value).apply()
        }

    private val _coverSwipeStyle = mutableIntStateOf(prefs.getInt("cover_swipe_style", 0))
    /** 0 = Slide, 1 = 3D Coverflow, 2 = Card Stack, 3 = Depth Zoom */
    var coverSwipeStyle: Int
        get() = _coverSwipeStyle.intValue
        set(value) {
            _coverSwipeStyle.intValue = value
            prefs.edit().putInt("cover_swipe_style", value).apply()
        }

    private val _playerVisualizerStyle = mutableIntStateOf(prefs.getInt("player_visualizer_style", 0))
    /** 0 = Off, 1 = Cover Halo, 2 = Spectrum Bars, 3 = Ambient Wave */
    var playerVisualizerStyle: Int
        get() = _playerVisualizerStyle.intValue
        set(value) {
            _playerVisualizerStyle.intValue = value
            prefs.edit().putInt("player_visualizer_style", value).apply()
        }

    private val _lyricsBlurInactive = mutableStateOf(prefs.getBoolean("lyrics_blur_inactive", true))
    var lyricsBlurInactive: Boolean
        get() = _lyricsBlurInactive.value
        set(value) {
            _lyricsBlurInactive.value = value
            prefs.edit().putBoolean("lyrics_blur_inactive", value).apply()
        }

    private val _lyricsKaraokeFill = mutableStateOf(prefs.getBoolean("lyrics_karaoke_fill", true))
    var lyricsKaraokeFill: Boolean
        get() = _lyricsKaraokeFill.value
        set(value) {
            _lyricsKaraokeFill.value = value
            prefs.edit().putBoolean("lyrics_karaoke_fill", value).apply()
        }

    private val _preferredLyricsSource = mutableStateOf(
        prefs.getString("preferred_lyrics_source", OnlineLyricsFetcher.SOURCE_AUTO) ?: OnlineLyricsFetcher.SOURCE_AUTO
    )
    var preferredLyricsSource: String
        get() = _preferredLyricsSource.value
        set(value) {
            _preferredLyricsSource.value = value
            prefs.edit().putString("preferred_lyrics_source", value).apply()
        }

    private val _miniPlayerStyle = mutableIntStateOf(prefs.getInt("mini_player_style", 0))
    /** 0 = Classic Dock, 1 = Floating Glass Capsule */
    var miniPlayerStyle: Int
        get() = _miniPlayerStyle.intValue
        set(value) {
            _miniPlayerStyle.intValue = value
            prefs.edit().putInt("mini_player_style", value).apply()
        }

    private val _playerOpenAnimation = mutableIntStateOf(prefs.getInt("player_open_animation", 1))
    /** 0 = Slide, 1 = Depth, 2 = Morph, 3 = Zoom, 4 = 3D Lift */
    var playerOpenAnimation: Int
        get() = _playerOpenAnimation.intValue.coerceIn(0, 4)
        set(value) {
            val clamped = value.coerceIn(0, 4)
            _playerOpenAnimation.intValue = clamped
            prefs.edit().putInt("player_open_animation", clamped).apply()
        }

    private val _useDynamicCoverAccent = mutableStateOf(prefs.getBoolean("use_dynamic_cover_accent", false))
    var useDynamicCoverAccent: Boolean
        get() = _useDynamicCoverAccent.value
        set(value) {
            _useDynamicCoverAccent.value = value
            prefs.edit().putBoolean("use_dynamic_cover_accent", value).apply()
        }

    private val _playlistCoverStyle = mutableIntStateOf(prefs.getInt("playlist_cover_style", 0))
    /** 0 = Rotating Single Cover, 1 = 2x2 Mosaic */
    var playlistCoverStyle: Int
        get() = _playlistCoverStyle.intValue
        set(value) {
            _playlistCoverStyle.intValue = value
            prefs.edit().putInt("playlist_cover_style", value).apply()
        }

    private val _gridColumns = mutableIntStateOf(prefs.getInt("grid_columns", 2))
    /** 2 or 3 columns for Albums & Playlists grids */
    var gridColumns: Int
        get() = _gridColumns.intValue.coerceIn(2, 3)
        set(value) {
            val clamped = value.coerceIn(2, 3)
            _gridColumns.intValue = clamped
            prefs.edit().putInt("grid_columns", clamped).apply()
        }

    private val _listDensity = mutableIntStateOf(prefs.getInt("list_density", 1))
    /** 0 = Compact, 1 = Standard, 2 = Large */
    var listDensity: Int
        get() = _listDensity.intValue.coerceIn(0, 2)
        set(value) {
            val clamped = value.coerceIn(0, 2)
            _listDensity.intValue = clamped
            prefs.edit().putInt("list_density", clamped).apply()
        }

    private val _murglarTreeUris = mutableStateOf(
        prefs.getStringSet("murglar_tree_uris", emptySet())?.toSet() ?: emptySet()
    )
    var murglarTreeUris: Set<String>
        get() = _murglarTreeUris.value
        set(value) {
            val copy = value.toSet()
            _murglarTreeUris.value = copy
            prefs.edit().putStringSet("murglar_tree_uris", copy).apply()
        }

    private val _murglarDownloadFolderUri = mutableStateOf(
        prefs.getString("murglar_download_folder_uri", null)
    )
    var murglarDownloadFolderUri: String?
        get() = _murglarDownloadFolderUri.value
        set(value) {
            _murglarDownloadFolderUri.value = value
            if (value == null) {
                prefs.edit().remove("murglar_download_folder_uri").apply()
            } else {
                prefs.edit().putString("murglar_download_folder_uri", value).apply()
            }
        }

    private val _murglarPreferredSearchSource = mutableStateOf(
        prefs.getString("murglar_preferred_search_source", "local") ?: "local"
    )
    var murglarPreferredSearchSource: String
        get() = _murglarPreferredSearchSource.value
        set(value) {
            _murglarPreferredSearchSource.value = value
            prefs.edit().putString("murglar_preferred_search_source", value).apply()
        }

    private val _useQuickPlayer = mutableStateOf(prefs.getBoolean("use_quick_player", true))
    var useQuickPlayer: Boolean
        get() = _useQuickPlayer.value
        set(value) {
            _useQuickPlayer.value = value
            prefs.edit().putBoolean("use_quick_player", value).apply()
        }

    var playbackSpeed: Float
        get() = prefs.getFloat("playback_speed", 1.0f)
        set(value) = prefs.edit().putFloat("playback_speed", value).apply()

    var playbackPitch: Float
        get() = prefs.getFloat("playback_pitch", 1.0f)
        set(value) = prefs.edit().putFloat("playback_pitch", value).apply()

    var isTuning432: Boolean
        get() = prefs.getBoolean("tuning_432", false)
        set(value) = prefs.edit().putBoolean("tuning_432", value).apply()

    var reverbPreset: Int
        get() = prefs.getInt("reverb_preset", 0)
        set(value) = prefs.edit().putInt("reverb_preset", value).apply()

    var balance: Float
        get() = prefs.getFloat("balance", 0.5f)
        set(value) = prefs.edit().putFloat("balance", value).apply()

    var dynamicsPreset: Int
        get() = prefs.getInt("dynamics_preset", 0)
        set(value) = prefs.edit().putInt("dynamics_preset", value).apply()

    var isLoudnessEnabled: Boolean
        get() = prefs.getBoolean("is_loudness_enabled", false)
        set(value) = prefs.edit().putBoolean("is_loudness_enabled", value).apply()

    var loudnessGain: Int
        get() = prefs.getInt("loudness_gain", 0)
        set(value) = prefs.edit().putInt("loudness_gain", value).apply()

    fun getPlaylistShuffle(playlistId: Long): Boolean {
        return prefs.getBoolean("shuffle_playlist_$playlistId", false)
    }

    fun setPlaylistShuffle(playlistId: Long, value: Boolean) {
        prefs.edit().putBoolean("shuffle_playlist_$playlistId", value).apply()
    }

    private val _fontScale = mutableFloatStateOf(prefs.getFloat("font_scale", 1.0f))
    var fontScale: Float
        get() = _fontScale.floatValue
        set(value) {
            _fontScale.floatValue = value
            prefs.edit().putFloat("font_scale", value).apply()
        }

    private val _fontType = mutableStateOf(prefs.getString("font_type", "quicksand") ?: "quicksand")
    var fontType: String
        get() = _fontType.value
        set(value) {
            _fontType.value = value
            prefs.edit().putString("font_type", value).apply()
        }

    private val _customFontFileName = mutableStateOf(prefs.getString("custom_font_file_name", "") ?: "")
    var customFontFileName: String
        get() = _customFontFileName.value
        set(value) {
            _customFontFileName.value = value
            prefs.edit().putString("custom_font_file_name", value).apply()
        }

    private val fontCache = mutableMapOf<String, FontFamily>()

    fun getCustomFontsDir(): File {
        val dir = File(appContext.filesDir, "fonts")
        if (!dir.exists()) {
            dir.mkdirs()
        }
        return dir
    }

    fun getImportedFonts(): List<File> {
        val dir = getCustomFontsDir()
        return dir.listFiles { file ->
            file.isFile && (file.extension.equals("ttf", ignoreCase = true) || file.extension.equals("otf", ignoreCase = true) || file.extension.equals("ttc", ignoreCase = true))
        }?.sortedBy { it.name.lowercase() } ?: emptyList()
    }

    fun deleteImportedFont(fileName: String): Boolean {
        val file = File(getCustomFontsDir(), fileName)
        val deleted = if (file.exists()) file.delete() else false
        fontCache.keys.removeAll { it.startsWith(fileName) }
        if (fontType == "custom" && customFontFileName == fileName) {
            fontType = "quicksand"
            customFontFileName = ""
        }
        return deleted
    }

    fun getFontFamilyForFile(file: File): FontFamily {
        val key = "${file.name}_${file.lastModified()}"
        return fontCache.getOrPut(key) {
            try {
                val typeface = android.graphics.Typeface.createFromFile(file)
                if (typeface != null) {
                    FontFamily(typeface)
                } else {
                    quicksand
                }
            } catch (_: Exception) {
                quicksand
            }
        }
    }

    fun resolveFontFamily(): FontFamily {
        return when (fontType) {
            "montserrat" -> com.demonlab.lune.ui.theme.fontMontserrat
            "inter" -> com.demonlab.lune.ui.theme.fontInter
            "manrope" -> com.demonlab.lune.ui.theme.fontManrope
            "comfortaa" -> com.demonlab.lune.ui.theme.fontComfortaa
            "rubik" -> com.demonlab.lune.ui.theme.fontRubik
            "nunito" -> com.demonlab.lune.ui.theme.fontNunito
            "oswald" -> com.demonlab.lune.ui.theme.fontOswald
            "playfair" -> com.demonlab.lune.ui.theme.fontPlayfair
            "lora" -> com.demonlab.lune.ui.theme.fontLora
            "jetbrains_mono" -> com.demonlab.lune.ui.theme.fontJetBrainsMono
            "caveat" -> com.demonlab.lune.ui.theme.fontCaveat
            "pacifico" -> com.demonlab.lune.ui.theme.fontPacifico
            "russo_one" -> com.demonlab.lune.ui.theme.fontRussoOne
            "ubuntu" -> com.demonlab.lune.ui.theme.fontUbuntu
            "system" -> FontFamily.Default
            "sans_serif" -> FontFamily.SansSerif
            "serif" -> FontFamily.Serif
            "monospace" -> FontFamily.Monospace
            "cursive" -> FontFamily.Cursive
            "custom" -> {
                if (customFontFileName.isNotEmpty()) {
                    val fontFile = File(getCustomFontsDir(), customFontFileName)
                    if (fontFile.exists() && fontFile.canRead()) {
                        getFontFamilyForFile(fontFile)
                    } else {
                        quicksand
                    }
                } else {
                    quicksand
                }
            }
            else -> quicksand
        }
    }

    companion object {
        @Volatile
        private var INSTANCE: SettingsManager? = null

        fun getInstance(context: Context): SettingsManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SettingsManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}
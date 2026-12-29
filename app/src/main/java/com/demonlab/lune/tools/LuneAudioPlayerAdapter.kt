package com.demonlab.lune.tools

import android.content.ContentUris
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

@OptIn(UnstableApi::class)
class LuneAudioPlayerAdapter(
    private val service: MusicService
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val mainHandler = Handler(Looper.getMainLooper())
    var currentArtworkData: ByteArray? = null

    private val availableCommands = Player.Commands.Builder()
        .addAll(
            Player.COMMAND_PLAY_PAUSE,
            Player.COMMAND_PREPARE,
            Player.COMMAND_STOP,
            Player.COMMAND_SEEK_TO_DEFAULT_POSITION,
            Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
            Player.COMMAND_GET_CURRENT_MEDIA_ITEM,
            Player.COMMAND_GET_TIMELINE,
            Player.COMMAND_GET_METADATA,
            Player.COMMAND_SET_REPEAT_MODE,
            Player.COMMAND_SET_SHUFFLE_MODE
        )
        .build()

    private fun buildMediaMetadata(song: Song, includeArtworkBytes: Boolean): MediaMetadata {
        val artUri = if (song.coverUrl != null) {
            Uri.parse(song.coverUrl)
        } else if (song.albumArtUri != null) {
            song.albumArtUri
        } else if (song.albumId > 0) {
            ContentUris.withAppendedId(
                Uri.parse("content://media/external/audio/albumart"),
                song.albumId
            )
        } else {
            null
        }

        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(song.title)
            .setDisplayTitle(song.title)
            .setArtist(song.artist)
            .setAlbumArtist(song.artist)
            .setSubtitle(song.artist)
            .setAlbumTitle(song.album)
            .setDescription(song.album)
            .setArtworkUri(artUri)
            .setIsPlayable(true)

        if (includeArtworkBytes) {
            currentArtworkData?.takeIf { it.size <= 384 * 1024 }?.let {
                metadataBuilder.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            }
        }
        return metadataBuilder.build()
    }

    private fun buildItemData(uid: String, song: Song, durationMs: Long, includeArtworkBytes: Boolean): MediaItemData {
        val meta = buildMediaMetadata(song, includeArtworkBytes)
        val item = MediaItem.Builder()
            .setMediaId(song.id.toString())
            .setUri(song.uri)
            .setMediaMetadata(meta)
            .build()
        val durationUs = (durationMs * 1000L).coerceAtLeast(0L)
        return MediaItemData.Builder(uid)
            .setMediaItem(item)
            .setMediaMetadata(meta)
            .setDurationUs(durationUs)
            .setIsSeekable(durationUs > 0)
            .build()
    }

    override fun getState(): State {
        val pm = PlaybackManager.getInstance(service)
        val currentSong = pm.currentSong ?: pm.playbackStateSaver.restore()?.savedSong
        val isPlaying = service.isPlaying() || pm.isPlaying

        val playWhenReadyReason = if (service.wasPlayingBeforeLoss) {
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS
        } else {
            Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST
        }

        val stateBuilder = State.Builder()
            .setAvailableCommands(availableCommands)
            .setPlayWhenReady(isPlaying, playWhenReadyReason)
            .setPlaybackState(if (currentSong != null) Player.STATE_READY else Player.STATE_IDLE)
            .setRepeatMode(pm.repeatMode)
            .setShuffleModeEnabled(pm.isShuffle)

        if (currentSong != null) {
            val prevSong = try { pm.getPreviousSongForSwipe() } catch (_: Exception) { null }
            val nextSong = try { pm.getNextSongForSwipe() } catch (_: Exception) { null }

            val playlist = mutableListOf<MediaItemData>()
            if (prevSong != null) {
                playlist.add(buildItemData("prev_${prevSong.id}", prevSong, prevSong.duration.coerceAtLeast(0L), false))
            }
            val currentIdx = playlist.size
            val durationMs = if (currentSong.duration > 0) currentSong.duration else service.duration().toLong()
            val currentMeta = buildMediaMetadata(currentSong, includeArtworkBytes = true)
            playlist.add(buildItemData("curr_${currentSong.id}", currentSong, durationMs, includeArtworkBytes = true))
            if (nextSong != null) {
                playlist.add(buildItemData("next_${nextSong.id}", nextSong, nextSong.duration.coerceAtLeast(0L), false))
            }

            stateBuilder.setPlaylist(playlist)
            stateBuilder.setPlaylistMetadata(currentMeta)
            stateBuilder.setCurrentMediaItemIndex(currentIdx)
            stateBuilder.setContentPositionMs(PositionSupplier {
                service.currentPosition().toLong().coerceAtLeast(0L)
            })
        } else {
            currentArtworkData = null
            stateBuilder.setPlaylist(emptyList())
            stateBuilder.setContentPositionMs(0L)
        }

        return stateBuilder.build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) {
            service.resume()
        } else {
            service.pause()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val pm = PlaybackManager.getInstance(service)
        when (seekCommand) {
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> {
                pm.playNextFromService()
            }
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                pm.playPreviousFromService()
            }
            else -> {
                val hasPrev = try { pm.getPreviousSongForSwipe() != null } catch (_: Exception) { false }
                val currentIdx = if (hasPrev) 1 else 0
                if (mediaItemIndex > currentIdx && seekCommand == Player.COMMAND_SEEK_TO_MEDIA_ITEM) {
                    pm.playNextFromService()
                } else if (mediaItemIndex < currentIdx && mediaItemIndex >= 0 && seekCommand == Player.COMMAND_SEEK_TO_MEDIA_ITEM) {
                    pm.playPreviousFromService()
                } else if (positionMs != C.TIME_UNSET) {
                    service.seekTo(positionMs.toInt())
                }
            }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        val pm = PlaybackManager.getInstance(service)
        pm.repeatMode = repeatMode
        notifyStateChanged()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetShuffleModeEnabled(shuffleModeEnabled: Boolean): ListenableFuture<*> {
        val pm = PlaybackManager.getInstance(service)
        if (pm.isShuffle != shuffleModeEnabled) {
            pm.toggleShuffle()
            notifyStateChanged()
        }
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        service.pause()
        return Futures.immediateVoidFuture()
    }

    fun notifyStateChanged() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            invalidateState()
        } else {
            mainHandler.post { invalidateState() }
        }
    }
}

package com.lirasmart.app.media

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentUris
import android.content.Intent
import android.content.pm.ServiceInfo
import android.database.Cursor
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import java.io.IOException
import androidx.core.app.NotificationCompat
import androidx.media.MediaBrowserServiceCompat
import android.support.v4.media.MediaBrowserCompat
import android.support.v4.media.MediaDescriptionCompat
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import com.lirasmart.app.MainActivity
import com.lirasmart.app.R

private const val ROOT_ID = "root"
private const val ALL_SONGS_ID = "all_songs"
private const val ALBUMS_ID = "albums"
private const val ALBUM_ID_PREFIX = "album:"
private const val SONG_ID_PREFIX = "song:"
private const val NOTIFICATION_ID = 24
private const val NOTIFICATION_CHANNEL_ID = "lira_media_playback"

private data class LocalTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val duration: Long,
    val uri: Uri
) {
    val mediaId: String get() = "$SONG_ID_PREFIX$id"
}

class LocalMusicService : MediaBrowserServiceCompat() {
    private lateinit var mediaSession: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private var audioPlayer: MediaPlayer? = null
    private var currentTrack: LocalTrack? = null
    private var currentQueue: List<LocalTrack> = emptyList()
    private var currentQueueIndex = -1
    private var playbackPosition = 0L
    private var isPrepared = false
    private var playWhenPrepared = false
    private var pausedForTransientFocusLoss = false

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private val audioFocusRequest by lazy {
        AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(audioAttributes)
            .setOnAudioFocusChangeListener(::onAudioFocusChanged)
            .setWillPauseWhenDucked(true)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        createNotificationChannel()

        mediaSession = MediaSessionCompat(this, "LiraSmartMusic").apply {
            setFlags(
                MediaSessionCompat.FLAG_HANDLES_MEDIA_BUTTONS or
                    MediaSessionCompat.FLAG_HANDLES_TRANSPORT_CONTROLS
            )
            setCallback(sessionCallback)
            isActive = true
        }
        sessionToken = mediaSession.sessionToken
        publishPlaybackState(PlaybackStateCompat.STATE_NONE)
    }

    override fun onGetRoot(
        clientPackageName: String,
        clientUid: Int,
        rootHints: Bundle?
    ): BrowserRoot = BrowserRoot(ROOT_ID, null)

    override fun onLoadChildren(
        parentId: String,
        result: Result<List<MediaBrowserCompat.MediaItem>>
    ) {
        val items = when {
            parentId == ROOT_ID -> buildList {
                add(folder(ALL_SONGS_ID, "Todas as músicas"))
                add(folder(ALBUMS_ID, "Álbuns"))
            }
            parentId == ALL_SONGS_ID -> queryTracks().map(::trackItem)
            parentId == ALBUMS_ID -> queryAlbums().map { (albumId, albumName) ->
                folder("$ALBUM_ID_PREFIX$albumId", albumName)
            }
            parentId.startsWith(ALBUM_ID_PREFIX) -> {
                val albumId = parentId.removePrefix(ALBUM_ID_PREFIX).toLongOrNull()
                if (albumId == null) emptyList() else queryTracks(albumId).map(::trackItem)
            }
            else -> emptyList()
        }
        result.sendResult(items)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_REFRESH_LIBRARY -> notifyChildrenChanged(ROOT_ID)
            ACTION_PREVIOUS -> sessionCallback.onSkipToPrevious()
            ACTION_PLAY_PAUSE -> {
                if (mediaSession.controller.playbackState?.state == PlaybackStateCompat.STATE_PLAYING) {
                    sessionCallback.onPause()
                } else {
                    sessionCallback.onPlay()
                }
            }
            ACTION_NEXT -> sessionCallback.onSkipToNext()
        }
        return Service.START_NOT_STICKY
    }

    override fun onDestroy() {
        abandonAudioFocus()
        releasePlayer()
        mediaSession.isActive = false
        mediaSession.release()
        super.onDestroy()
    }

    private val sessionCallback = object : MediaSessionCompat.Callback() {
        override fun onPlay() {
            val track = currentTrack ?: queryTracks().firstOrNull()
            if (track == null) {
                publishError("Nenhuma música disponível. Verifique a permissão e os arquivos locais.")
                return
            }
            if (currentTrack?.id != track.id || audioPlayer == null) {
                playTrack(track)
            } else if (isPrepared) {
                startPreparedPlayer()
            } else {
                playWhenPrepared = true
            }
        }

        override fun onPause() {
            pausePlayback(abandonFocus = true)
        }

        override fun onStop() {
            playWhenPrepared = false
            releasePlayer()
            abandonAudioFocus()
            playbackPosition = 0L
            publishPlaybackState(PlaybackStateCompat.STATE_STOPPED)
            stopForeground(Service.STOP_FOREGROUND_REMOVE)
        }

        override fun onSkipToNext() {
            moveQueue(1)
        }

        override fun onSkipToPrevious() {
            if (isPrepared && (audioPlayer?.currentPosition ?: 0) > 3_000) {
                audioPlayer?.seekTo(0)
                playbackPosition = 0L
                publishPlaybackState(PlaybackStateCompat.STATE_PLAYING)
            } else {
                moveQueue(-1)
            }
        }

        override fun onPlayFromMediaId(mediaId: String?, extras: Bundle?) {
            val id = mediaId?.removePrefix(SONG_ID_PREFIX)?.toLongOrNull() ?: return
            val track = queryTracks().firstOrNull { it.id == id } ?: return
            currentQueue = queryTracks()
            currentQueueIndex = currentQueue.indexOfFirst { it.id == id }
            playTrack(track)
        }

        override fun onPlayFromSearch(query: String?, extras: Bundle?) {
            val search = query?.trim()?.takeIf(String::isNotEmpty) ?: return
            val track = queryTracks().firstOrNull {
                it.title.contains(search, ignoreCase = true) ||
                    it.artist.contains(search, ignoreCase = true) ||
                    it.album.contains(search, ignoreCase = true)
            } ?: return
            currentQueue = queryTracks()
            currentQueueIndex = currentQueue.indexOfFirst { it.id == track.id }
            playTrack(track)
        }

        override fun onSeekTo(pos: Long) {
            if (isPrepared) {
                audioPlayer?.seekTo(pos.coerceIn(0L, currentTrack?.duration ?: pos).toInt())
                playbackPosition = pos
                publishPlaybackState(PlaybackStateCompat.STATE_PLAYING)
            }
        }
    }

    private fun playTrack(track: LocalTrack) {
        releasePlayer()
        val queue = currentQueue.ifEmpty { queryTracks() }
        currentQueue = queue
        currentQueueIndex = queue.indexOfFirst { it.id == track.id }
        currentTrack = track
        playbackPosition = 0L
        playWhenPrepared = true

        mediaSession.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_ID, track.mediaId)
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, track.title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, track.artist)
                .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, track.album)
                .putLong(MediaMetadataCompat.METADATA_KEY_DURATION, track.duration)
                .putString(MediaMetadataCompat.METADATA_KEY_MEDIA_URI, track.uri.toString())
                .build()
        )
        mediaSession.setQueue(queue.mapIndexed { index, queuedTrack ->
            MediaSessionCompat.QueueItem(
                MediaDescriptionCompat.Builder()
                    .setMediaId(queuedTrack.mediaId)
                    .setTitle(queuedTrack.title)
                    .setSubtitle(queuedTrack.artist)
                    .build(),
                index.toLong()
            )
        })
        publishPlaybackState(PlaybackStateCompat.STATE_BUFFERING)

        try {
            audioPlayer = MediaPlayer().apply {
                setAudioAttributes(audioAttributes)
                setWakeMode(this@LocalMusicService, android.os.PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@LocalMusicService, track.uri)
                setOnPreparedListener {
                    isPrepared = true
                    if (playWhenPrepared) startPreparedPlayer() else publishPlaybackState(PlaybackStateCompat.STATE_PAUSED)
                }
                setOnCompletionListener {
                    if (currentQueueIndex < currentQueue.lastIndex) {
                        moveQueue(1)
                    } else {
                        playbackPosition = track.duration
                        publishPlaybackState(PlaybackStateCompat.STATE_STOPPED)
                        stopForeground(Service.STOP_FOREGROUND_REMOVE)
                    }
                }
                setOnErrorListener { _, what, extra ->
                    releasePlayer()
                    publishError("Não foi possível reproduzir esta faixa ($what/$extra).")
                    true
                }
                prepareAsync()
            }
            updateNotification()
        } catch (exception: IOException) {
            reportTrackError(exception)
        } catch (exception: IllegalArgumentException) {
            reportTrackError(exception)
        } catch (exception: SecurityException) {
            reportTrackError(exception)
        } catch (exception: IllegalStateException) {
            reportTrackError(exception)
        }
    }

    private fun reportTrackError(exception: Exception) {
        releasePlayer()
        publishError("Não foi possível abrir o arquivo de áudio: ${exception.localizedMessage ?: "erro desconhecido"}.")
    }

    private fun pausePlayback(abandonFocus: Boolean) {
        playWhenPrepared = false
        if (isPrepared) {
            playbackPosition = audioPlayer?.currentPosition?.toLong() ?: playbackPosition
            audioPlayer?.pause()
        }
        if (abandonFocus) abandonAudioFocus()
        publishPlaybackState(PlaybackStateCompat.STATE_PAUSED)
        updateNotification()
    }

    private fun startPreparedPlayer() {
        val focusResult = audioManager.requestAudioFocus(audioFocusRequest)
        if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            playWhenPrepared = false
            publishError("A reprodução está aguardando o foco de áudio do dispositivo.")
            return
        }
        try {
            audioPlayer?.start()
            playWhenPrepared = false
            pausedForTransientFocusLoss = false
            publishPlaybackState(PlaybackStateCompat.STATE_PLAYING)
            updateNotification()
        } catch (exception: IllegalStateException) {
            publishError("O reprodutor não pôde iniciar: ${exception.localizedMessage ?: "estado inválido"}.")
        }
    }

    private fun moveQueue(direction: Int) {
        if (currentQueue.isEmpty()) currentQueue = queryTracks()
        if (currentQueue.isEmpty()) {
            publishError("A biblioteca local não contém músicas reproduzíveis.")
            return
        }
        val nextIndex = (currentQueueIndex + direction).coerceIn(0, currentQueue.lastIndex)
        currentQueueIndex = nextIndex
        playTrack(currentQueue[nextIndex])
    }

    private fun releasePlayer() {
        audioPlayer?.release()
        audioPlayer = null
        isPrepared = false
    }

    private fun publishPlaybackState(state: Int) {
        val actions = PlaybackStateCompat.ACTION_PLAY or
            PlaybackStateCompat.ACTION_PAUSE or
            PlaybackStateCompat.ACTION_PLAY_PAUSE or
            PlaybackStateCompat.ACTION_STOP or
            PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS or
            PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
            PlaybackStateCompat.ACTION_SEEK_TO or
            PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID or
            PlaybackStateCompat.ACTION_PLAY_FROM_SEARCH
        val position = if (state == PlaybackStateCompat.STATE_PLAYING && isPrepared) {
            audioPlayer?.currentPosition?.toLong() ?: playbackPosition
        } else {
            playbackPosition
        }
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(actions)
                .setState(state, position, if (state == PlaybackStateCompat.STATE_PLAYING) 1f else 0f, SystemClock.elapsedRealtime())
                .build()
        )
    }

    private fun publishError(message: String) {
        mediaSession.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PLAY_FROM_MEDIA_ID)
                .setErrorMessage(PlaybackStateCompat.ERROR_CODE_APP_ERROR, message)
                .setState(PlaybackStateCompat.STATE_ERROR, playbackPosition, 0f, SystemClock.elapsedRealtime())
                .build()
        )
    }

    private fun onAudioFocusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (pausedForTransientFocusLoss) {
                    pausedForTransientFocusLoss = false
                    startPreparedPlayer()
                } else if (isPrepared) {
                    audioPlayer?.setVolume(1f, 1f)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                pausedForTransientFocusLoss = isPrepared && audioPlayer?.isPlaying == true
                if (pausedForTransientFocusLoss) pausePlayback(abandonFocus = false)
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                pausedForTransientFocusLoss = false
                pausePlayback(abandonFocus = true)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (isPrepared) audioPlayer?.setVolume(0.2f, 0.2f)
            }
        }
    }

    private fun abandonAudioFocus() {
        if (::audioManager.isInitialized) audioManager.abandonAudioFocusRequest(audioFocusRequest)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.media_notification_channel),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.media_notification_description)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun updateNotification() {
        val track = currentTrack ?: return
        val isPlaying = mediaSession.controller.playbackState?.state == PlaybackStateCompat.STATE_PLAYING
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(track.title)
            .setContentText(track.artist)
            .setContentIntent(contentIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(isPlaying)
            .addAction(
                android.R.drawable.ic_media_previous,
                "Anterior",
                serviceAction(ACTION_PREVIOUS, 1)
            )
            .addAction(
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (isPlaying) "Pausar" else "Reproduzir",
                serviceAction(ACTION_PLAY_PAUSE, 2)
            )
            .addAction(
                android.R.drawable.ic_media_next,
                "Próxima",
                serviceAction(ACTION_NEXT, 3)
            )
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun serviceAction(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, LocalMusicService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun folder(id: String, title: String) = MediaBrowserCompat.MediaItem(
        MediaDescriptionCompat.Builder()
            .setMediaId(id)
            .setTitle(title)
            .build(),
        MediaBrowserCompat.MediaItem.FLAG_BROWSABLE
    )

    private fun trackItem(track: LocalTrack) = MediaBrowserCompat.MediaItem(
        MediaDescriptionCompat.Builder()
            .setMediaId(track.mediaId)
            .setTitle(track.title)
            .setSubtitle(track.artist)
            .setDescription(track.album)
            .build(),
        MediaBrowserCompat.MediaItem.FLAG_PLAYABLE
    )

    private fun queryAlbums(): List<Pair<Long, String>> {
        if (!hasAudioPermission()) return emptyList()
        val projection = arrayOf(MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.ALBUM)
        val albums = linkedMapOf<Long, String>()
        contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            "${MediaStore.Audio.Media.IS_MUSIC} != 0",
            null,
            "${MediaStore.Audio.Media.ALBUM} COLLATE NOCASE ASC"
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                albums.putIfAbsent(id, cursor.getString(nameColumn).orEmpty().ifBlank { "Álbum sem título" })
            }
        }
        return albums.map { it.key to it.value }
    }

    private fun queryTracks(albumId: Long? = null): List<LocalTrack> {
        if (!hasAudioPermission()) return emptyList()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION
        )
        val selection = buildString {
            append("${MediaStore.Audio.Media.IS_MUSIC} != 0")
            append(" AND ${MediaStore.Audio.Media.TITLE} IS NOT NULL")
            if (albumId != null) append(" AND ${MediaStore.Audio.Media.ALBUM_ID} = ?")
        }
        val selectionArgs = albumId?.let { arrayOf(it.toString()) }
        val tracks = mutableListOf<LocalTrack>()
        contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC"
        )?.use { cursor ->
            while (cursor.moveToNext()) tracks += cursor.toTrack()
        }
        return tracks
    }

    private fun Cursor.toTrack(): LocalTrack {
        val id = getLong(getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
        return LocalTrack(
            id = id,
            title = getString(getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)).orEmpty(),
            artist = getString(getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)).orEmpty()
                .ifBlank { "Artista desconhecido" },
            album = getString(getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)).orEmpty()
                .ifBlank { "Álbum desconhecido" },
            albumId = getLong(getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)),
            duration = getLong(getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)),
            uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
        )
    }

    private fun hasAudioPermission(): Boolean {
        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(this, permission) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    companion object {
        const val ACTION_REFRESH_LIBRARY = "com.lirasmart.app.action.REFRESH_LIBRARY"
        private const val ACTION_PREVIOUS = "com.lirasmart.app.action.PREVIOUS"
        private const val ACTION_PLAY_PAUSE = "com.lirasmart.app.action.PLAY_PAUSE"
        private const val ACTION_NEXT = "com.lirasmart.app.action.NEXT"
    }
}

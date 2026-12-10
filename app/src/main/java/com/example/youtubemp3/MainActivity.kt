package com.example.youtubemp3

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.DocumentsContract
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.concurrent.thread
import kotlin.random.Random

enum class QueueStatus {
    PENDING,
    DOWNLOADING,
    PAUSED,
    DONE,
    SKIPPED,
    FAILED
}

data class QueueItem(
    val videoId: String,
    val title: String,
    val url: String,
    var status: QueueStatus = QueueStatus.PENDING,
    var progress: Int = 0,
    var note: String = ""
)

data class SongItem(
    val key: String,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val uri: Uri,
    val coverArt: Bitmap?
)

object MusicPlayerState {
    @Volatile
    var activePlaylist: List<SongItem> = emptyList()

    @Volatile
    var pendingSongToPlay: SongItem? = null

    @Volatile
    var currentSong: SongItem? = null

    @Volatile
    var isPlaying: Boolean = false

    @Volatile
    var isShuffleOn: Boolean = false

    @Volatile
    var repeatMode: Int = 0 // 0: Kapalı, 1: Tüm Liste, 2: Tek Şarkı

    @Volatile
    var totalDurationMs: Int = 0

    @Volatile
    var positionProvider: (() -> Int)? = null

    var onStateChanged: (() -> Unit)? = null
    var onError: ((String) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    fun getCurrentPositionMs(): Int {
        return try {
            positionProvider?.invoke() ?: 0
        } catch (_: Exception) {
            0
        }
    }

    fun notifyStateChanged() {
        mainHandler.post {
            onStateChanged?.invoke()
        }
    }

    fun notifyError(message: String) {
        mainHandler.post {
            onError?.invoke(message)
        }
    }
}

class MusicPlaybackService : Service() {

    companion object {
        const val ACTION_PLAY_SONG = "com.example.youtubemp3.MUSIC_PLAY_SONG"
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.example.youtubemp3.MUSIC_TOGGLE"
        const val ACTION_NEXT = "com.example.youtubemp3.MUSIC_NEXT"
        const val ACTION_PREV = "com.example.youtubemp3.MUSIC_PREV"
        const val ACTION_SEEK = "com.example.youtubemp3.MUSIC_SEEK"
        const val ACTION_STOP = "com.example.youtubemp3.MUSIC_STOP"
        const val EXTRA_SEEK_POS = "extra_seek_pos"
        const val EXTRA_OPEN_PLAYER = "extra_open_player"

        private const val CHANNEL_ID = "music_playback_channel"
        private const val NOTIF_ID = 2001
    }

    private var mediaPlayer: MediaPlayer? = null
    private lateinit var mediaSession: MediaSession
    private lateinit var audioManager: AudioManager
    private var audioFocusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false
    private var isForeground = false
    private var noisyReceiverRegistered = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                if (MusicPlayerState.isPlaying) {
                    pausePlayback(keepFocus = false)
                }
            }
        }
    }

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocusGain = false
                pausePlayback(keepFocus = false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (MusicPlayerState.isPlaying) {
                    resumeOnFocusGain = true
                    pausePlayback(keepFocus = true)
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                try {
                    mediaPlayer?.setVolume(0.25f, 0.25f)
                } catch (_: Exception) {
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                try {
                    mediaPlayer?.setVolume(1.0f, 1.0f)
                } catch (_: Exception) {
                }
                if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resumePlayback()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        createNotificationChannel()

        mediaSession = MediaSession(this, "YouTubeMp3MusicSession").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() {
                    resumePlayback()
                }

                override fun onPause() {
                    pausePlayback(keepFocus = false)
                }

                override fun onSkipToNext() {
                    playNextSong()
                }

                override fun onSkipToPrevious() {
                    playPreviousSong()
                }

                override fun onSeekTo(pos: Long) {
                    seekToPosition(pos.toInt())
                }

                override fun onStop() {
                    stopPlaybackAndService()
                }
            })
            isActive = true
        }

        try {
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        } catch (_: Exception) {
        }

        MusicPlayerState.positionProvider = {
            try {
                mediaPlayer?.currentPosition ?: 0
            } catch (_: Exception) {
                0
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY_SONG -> {
                if (!isForeground) startForegroundWithNotification()
                val song = MusicPlayerState.pendingSongToPlay
                if (song != null) {
                    playSongInternal(song)
                } else if (MusicPlayerState.activePlaylist.isNotEmpty()) {
                    playSongInternal(MusicPlayerState.activePlaylist[0])
                } else {
                    stopPlaybackAndService()
                }
            }

            ACTION_TOGGLE_PLAY_PAUSE -> {
                if (MusicPlayerState.isPlaying) {
                    pausePlayback(keepFocus = false)
                } else {
                    if (!isForeground) startForegroundWithNotification()
                    resumePlayback()
                }
            }

            ACTION_NEXT -> {
                if (!isForeground) startForegroundWithNotification()
                if (MusicPlayerState.activePlaylist.isEmpty()) {
                    stopPlaybackAndService()
                } else {
                    playNextSong()
                }
            }

            ACTION_PREV -> {
                if (!isForeground) startForegroundWithNotification()
                if (MusicPlayerState.activePlaylist.isEmpty()) {
                    stopPlaybackAndService()
                } else {
                    playPreviousSong()
                }
            }

            ACTION_SEEK -> {
                val pos = intent.getIntExtra(EXTRA_SEEK_POS, 0)
                seekToPosition(pos)
            }

            ACTION_STOP -> {
                stopPlaybackAndService()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Uygulama son kullanılanlardan kapatıldığında müzik duraklatılmışsa servisi temizle; çalıyorsa devam et
        if (!MusicPlayerState.isPlaying) {
            stopPlaybackAndService()
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun playSongInternal(song: SongItem) {
        requestAudioFocus()
        releaseMediaPlayer()

        try {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(applicationContext, song.uri)
                prepare()
                start()
                setOnCompletionListener { onSongCompleted() }
            }

            mediaPlayer = mp
            MusicPlayerState.currentSong = song
            MusicPlayerState.isPlaying = true
            MusicPlayerState.totalDurationMs = mp.duration

            updateMediaSessionMetadata(song, mp.duration.toLong())
            updateMediaSessionPlaybackState(isPlaying = true, positionMs = 0L)
            startForegroundWithNotification()
            MusicPlayerState.notifyStateChanged()
        } catch (e: Exception) {
            MusicPlayerState.isPlaying = false
            MusicPlayerState.notifyError("Şarkı açılamadı: ${e.message}")
            MusicPlayerState.notifyStateChanged()
            if (MusicPlayerState.currentSong == null) {
                stopPlaybackAndService()
            }
        }
    }

    private fun resumePlayback() {
        val mp = mediaPlayer
        val song = MusicPlayerState.currentSong
        if (mp == null || song == null) {
            val list = MusicPlayerState.activePlaylist
            if (list.isNotEmpty()) {
                playSongInternal(list[0])
            } else {
                stopPlaybackAndService()
            }
            return
        }

        requestAudioFocus()
        try {
            mp.start()
            MusicPlayerState.isPlaying = true
            updateMediaSessionPlaybackState(isPlaying = true, positionMs = mp.currentPosition.toLong())
            startForegroundWithNotification()
            MusicPlayerState.notifyStateChanged()
        } catch (e: Exception) {
            MusicPlayerState.notifyError("Oynatılamadı: ${e.message}")
        }
    }

    private fun pausePlayback(keepFocus: Boolean) {
        val mp = mediaPlayer
        if (!keepFocus) {
            abandonAudioFocus()
        }
        if (mp != null) {
            try {
                if (mp.isPlaying) {
                    mp.pause()
                }
            } catch (_: Exception) {
            }
        }
        MusicPlayerState.isPlaying = false
        val pos = try {
            mp?.currentPosition?.toLong() ?: 0L
        } catch (_: Exception) {
            0L
        }
        updateMediaSessionPlaybackState(isPlaying = false, positionMs = pos)

        // Kilit ekranı ve bildirimde kontrol kalır, kullanıcı isterse kaydırıp kapatabilir
        if (MusicPlayerState.currentSong != null) {
            val notif = buildMediaNotification()
            if (isForeground) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_DETACH)
                isForeground = false
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, notif)
        }
        MusicPlayerState.notifyStateChanged()
    }

    private fun seekToPosition(posMs: Int) {
        val mp = mediaPlayer ?: return
        try {
            val clamped = posMs.coerceIn(0, mp.duration.coerceAtLeast(0))
            mp.seekTo(clamped)
            updateMediaSessionPlaybackState(
                isPlaying = MusicPlayerState.isPlaying,
                positionMs = clamped.toLong()
            )
            MusicPlayerState.notifyStateChanged()
        } catch (_: Exception) {
        }
    }

    private fun playNextSong() {
        val list = MusicPlayerState.activePlaylist
        if (list.isEmpty()) return
        val currentIdx = list.indexOfFirst { it.key == MusicPlayerState.currentSong?.key }
        val nextIdx = if (MusicPlayerState.isShuffleOn && list.size > 1) {
            var r = Random.nextInt(list.size)
            while (r == currentIdx) r = Random.nextInt(list.size)
            r
        } else {
            if (currentIdx + 1 < list.size) currentIdx + 1 else 0
        }
        playSongInternal(list[nextIdx])
    }

    private fun playPreviousSong() {
        val list = MusicPlayerState.activePlaylist
        if (list.isEmpty()) return
        val mp = mediaPlayer
        val pos = try {
            mp?.currentPosition ?: 0
        } catch (_: Exception) {
            0
        }
        if (mp != null && pos > 3000) {
            seekToPosition(0)
            return
        }
        val currentIdx = list.indexOfFirst { it.key == MusicPlayerState.currentSong?.key }
        val prevIdx = if (currentIdx - 1 >= 0) currentIdx - 1 else list.size - 1
        playSongInternal(list[prevIdx])
    }

    private fun onSongCompleted() {
        val list = MusicPlayerState.activePlaylist
        if (list.isEmpty()) {
            pausePlayback(keepFocus = false)
            return
        }
        val currentSong = MusicPlayerState.currentSong
        val currentIdx = list.indexOfFirst { it.key == currentSong?.key }

        when {
            MusicPlayerState.repeatMode == 2 && currentSong != null -> playSongInternal(currentSong)
            MusicPlayerState.isShuffleOn -> playNextSong()
            currentIdx + 1 < list.size -> playSongInternal(list[currentIdx + 1])
            MusicPlayerState.repeatMode == 1 -> playSongInternal(list[0])
            else -> {
                try {
                    mediaPlayer?.seekTo(0)
                } catch (_: Exception) {
                }
                pausePlayback(keepFocus = false)
            }
        }
    }

    private fun stopPlaybackAndService() {
        abandonAudioFocus()
        releaseMediaPlayer()
        MusicPlayerState.isPlaying = false
        updateMediaSessionPlaybackState(isPlaying = false, positionMs = 0L)
        if (isForeground) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            isForeground = false
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_ID)
        MusicPlayerState.notifyStateChanged()
        stopSelf()
    }

    private fun updateMediaSessionMetadata(song: SongItem, durationMs: Long) {
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
        if (song.coverArt != null) {
            builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, song.coverArt)
        }
        mediaSession.setMetadata(builder.build())
    }

    private fun updateMediaSessionPlaybackState(isPlaying: Boolean, positionMs: Long) {
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP

        val state = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val speed = if (isPlaying) 1.0f else 0.0f

        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(state, positionMs, speed)
            .build()
        mediaSession.setPlaybackState(playbackState)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Müzik Çalar",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Kilit ekranında ve bildirim çubuğunda müzik oynatma kontrollerini gösterir"
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun servicePendingIntent(action: String, requestCode: Int, foreground: Boolean): PendingIntent {
        val intent = Intent(this, MusicPlaybackService::class.java).apply {
            this.action = action
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        return if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, requestCode, intent, flags)
        } else {
            PendingIntent.getService(this, requestCode, intent, flags)
        }
    }

    private fun buildMediaNotification(): Notification {
        val song = MusicPlayerState.currentSong
        val isPlaying = MusicPlayerState.isPlaying

        val openPlayerIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_PLAYER, true)
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            10,
            openPlayerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val prevAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_previous),
            "Önceki",
            servicePendingIntent(ACTION_PREV, 11, foreground = true)
        ).build()

        val playPauseAction = Notification.Action.Builder(
            Icon.createWithResource(
                this,
                if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
            ),
            if (isPlaying) "Duraklat" else "Oynat",
            servicePendingIntent(ACTION_TOGGLE_PLAY_PAUSE, 12, foreground = !isPlaying)
        ).build()

        val nextAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_next),
            "Sonraki",
            servicePendingIntent(ACTION_NEXT, 13, foreground = true)
        ).build()

        val closeAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
            "Kapat",
            servicePendingIntent(ACTION_STOP, 14, foreground = false)
        ).build()

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }

        builder.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle(song?.title ?: "Müzik Çalar")
            .setContentText(song?.artist ?: "Bilinmeyen Sanatçı")
            .setContentIntent(openPendingIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(closeAction)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        if (song?.coverArt != null) {
            builder.setLargeIcon(song.coverArt)
        }

        return builder.build()
    }

    private fun startForegroundWithNotification() {
        val notification = buildMediaNotification()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
        isForeground = true
    }

    private fun requestAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAcceptsDelayedFocusGain(false)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener)
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }
        } catch (_: Exception) {
        }
    }

    private fun abandonAudioFocus() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            } else {
                @Suppress("DEPRECATION")
                audioManager.abandonAudioFocus(audioFocusChangeListener)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseMediaPlayer() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }

    override fun onDestroy() {
        MusicPlayerState.positionProvider = null
        abandonAudioFocus()
        releaseMediaPlayer()
        if (noisyReceiverRegistered) {
            try {
                unregisterReceiver(becomingNoisyReceiver)
            } catch (_: Exception) {
            }
            noisyReceiverRegistered = false
        }
        try {
            mediaSession.isActive = false
            mediaSession.release()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}

object DuplicateTracker {
    private const val PREF_NAME = "download_history_prefs"
    private const val KEY_ID_MAP = "downloaded_id_map"
    private val nonAlphaNum = Regex("[^\\p{L}\\p{Nd}]")

    fun normalizeTitle(raw: String): String {
        return nonAlphaNum.replace(raw.lowercase(Locale.ROOT), "")
    }

    fun getDownloadDir(): File {
        return File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "BenimMuziklerim"
        )
    }

    fun getExistingMp3NormalizedNames(dir: File): Set<String> {
        if (!dir.exists() || !dir.isDirectory) return emptySet()
        val result = mutableSetOf<String>()
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name.lowercase(Locale.ROOT).endsWith(".mp3") && f.length() > 10_000L) {
                val base = f.name.substringBeforeLast('.')
                val norm = normalizeTitle(base)
                if (norm.length >= 3) {
                    result.add(norm)
                }
            }
        }
        return result
    }

    fun isAlreadyDownloaded(
        context: Context,
        dir: File,
        videoId: String,
        title: String,
        existingNormNames: Set<String>? = null
    ): Boolean {
        val idMap = loadIdMap(context)
        if (videoId.isNotBlank() && idMap.has(videoId)) {
            val savedFileName = idMap.optString(videoId, "")
            if (savedFileName.isNotBlank()) {
                val f = File(dir, savedFileName)
                if (f.exists() && f.length() > 10_000L) {
                    return true
                }
            }
        }

        val normTitle = normalizeTitle(title)
        if (normTitle.length >= 3) {
            val names = existingNormNames ?: getExistingMp3NormalizedNames(dir)
            if (names.contains(normTitle)) {
                return true
            }
        }
        return false
    }

    fun recordDownloaded(context: Context, videoId: String, fileName: String) {
        if (videoId.isBlank() || fileName.isBlank()) return
        try {
            val idMap = loadIdMap(context)
            idMap.put(videoId, fileName)
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ID_MAP, idMap.toString())
                .apply()
        } catch (_: Exception) {
        }
    }

    private fun loadIdMap(context: Context): JSONObject {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ID_MAP, null)
        return try {
            if (raw.isNullOrBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }
}

object DownloadState {
    private const val PREF_NAME = "download_queue_prefs"
    private const val KEY_QUEUE_JSON = "saved_queue_json"

    val queueLock = Any()
    private val queue = mutableListOf<QueueItem>()

    @Volatile
    var isEngineReady: Boolean = false

    @Volatile
    var isDownloading: Boolean = false

    @Volatile
    var isExtracting: Boolean = false

    @Volatile
    var isPaused: Boolean = false

    @Volatile
    var isCancelled: Boolean = false

    @Volatile
    var progress: Int = 0

    @Volatile
    var activeItemIndex: Int = -1

    @Volatile
    var queueRevision: Int = 0

    @Volatile
    var lastLog: String = "Hazır. İndirilenler Download/BenimMuziklerim klasörüne kaydedilir."

    var onUpdate: ((progress: Int, log: String, revision: Int, songFinished: Boolean) -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())

    fun ensureEngineInitialized(context: Context): Boolean {
        if (isEngineReady) return true
        synchronized(this) {
            if (isEngineReady) return true
            YoutubeDL.getInstance().init(context.applicationContext)
            try {
                FFmpeg.getInstance().init(context.applicationContext)
            } catch (_: Throwable) {
            }
            isEngineReady = true
            return true
        }
    }

    fun loadSavedQueue(context: Context) {
        synchronized(queueLock) {
            if (queue.isNotEmpty()) return
            val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .getString(KEY_QUEUE_JSON, null) ?: return
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val statusStr = obj.optString("status", QueueStatus.PENDING.name)
                    var parsedStatus = try {
                        QueueStatus.valueOf(statusStr)
                    } catch (_: Exception) {
                        QueueStatus.PENDING
                    }
                    if (parsedStatus == QueueStatus.DOWNLOADING && !isDownloading) {
                        parsedStatus = QueueStatus.PAUSED
                    }
                    queue.add(
                        QueueItem(
                            videoId = obj.optString("videoId", ""),
                            title = obj.optString("title", "Bilinmeyen Şarkı"),
                            url = obj.optString("url", ""),
                            status = parsedStatus,
                            progress = obj.optInt("progress", 0),
                            note = obj.optString("note", "")
                        )
                    )
                }
                if (queue.any { it.status == QueueStatus.PAUSED || it.status == QueueStatus.PENDING } && !isDownloading) {
                    isPaused = true
                }
                queueRevision++
            } catch (_: Exception) {
            }
        }
    }

    fun saveQueue(context: Context) {
        val jsonStr = synchronized(queueLock) {
            val arr = JSONArray()
            queue.forEach { item ->
                val obj = JSONObject().apply {
                    put("videoId", item.videoId)
                    put("title", item.title)
                    put("url", item.url)
                    put("status", item.status.name)
                    put("progress", item.progress)
                    put("note", item.note)
                }
                arr.put(obj)
            }
            arr.toString()
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_QUEUE_JSON, jsonStr)
            .apply()
    }

    fun getQueueSnapshot(): List<QueueItem> {
        return synchronized(queueLock) {
            queue.map { it.copy() }
        }
    }

    fun getQueueSize(): Int = synchronized(queueLock) { queue.size }

    fun hasPendingOrPaused(): Boolean {
        return synchronized(queueLock) {
            queue.any { it.status == QueueStatus.PENDING || it.status == QueueStatus.PAUSED }
        }
    }

    fun addItemsDeduplicated(
        context: Context,
        newItems: List<QueueItem>,
        dir: File
    ): Triple<Int, Int, Int> {
        val existingMp3s = DuplicateTracker.getExistingMp3NormalizedNames(dir)
        var addedToDownload = 0
        var markedExisting = 0
        var ignoredInQueue = 0

        synchronized(queueLock) {
            val existingIds = queue.mapNotNull { it.videoId.takeIf { id -> id.isNotBlank() } }.toMutableSet()
            val existingUrls = queue.map { it.url }.toMutableSet()
            val existingNormTitles = queue.map { DuplicateTracker.normalizeTitle(it.title) }.toMutableSet()

            for (raw in newItems) {
                val normTitle = DuplicateTracker.normalizeTitle(raw.title)
                val alreadyInQueue = (raw.videoId.isNotBlank() && existingIds.contains(raw.videoId)) ||
                    existingUrls.contains(raw.url) ||
                    (normTitle.length >= 4 && existingNormTitles.contains(normTitle))

                if (alreadyInQueue) {
                    ignoredInQueue++
                    continue
                }

                if (raw.videoId.isNotBlank()) existingIds.add(raw.videoId)
                existingUrls.add(raw.url)
                if (normTitle.length >= 4) existingNormTitles.add(normTitle)

                val alreadyOnDisk = DuplicateTracker.isAlreadyDownloaded(
                    context, dir, raw.videoId, raw.title, existingMp3s
                )
                if (alreadyOnDisk) {
                    raw.status = QueueStatus.SKIPPED
                    raw.progress = 100
                    raw.note = "Zaten mevcut"
                    markedExisting++
                } else {
                    raw.status = QueueStatus.PENDING
                    raw.progress = 0
                    raw.note = "Sırada"
                    addedToDownload++
                }
                queue.add(raw)
            }
            queueRevision++
        }
        saveQueue(context)
        return Triple(addedToDownload, markedExisting, ignoredInQueue)
    }

    fun findNextRunnableIndex(): Int {
        synchronized(queueLock) {
            val pausedIdx = queue.indexOfFirst { it.status == QueueStatus.PAUSED }
            if (pausedIdx >= 0) return pausedIdx
            return queue.indexOfFirst { it.status == QueueStatus.PENDING }
        }
    }

    fun updateItemStatus(
        context: Context,
        index: Int,
        status: QueueStatus,
        itemProgress: Int = 0,
        note: String = ""
    ) {
        synchronized(queueLock) {
            if (index in queue.indices) {
                queue[index].status = status
                queue[index].progress = itemProgress
                queue[index].note = note
                if (status == QueueStatus.DOWNLOADING) {
                    activeItemIndex = index
                } else if (activeItemIndex == index) {
                    activeItemIndex = -1
                }
                queueRevision++
            }
        }
        saveQueue(context)
    }

    fun updateActiveItemProgress(index: Int, pct: Int) {
        synchronized(queueLock) {
            if (index in queue.indices) {
                queue[index].progress = pct
            }
        }
    }

    fun markDownloadingAs(context: Context, targetStatus: QueueStatus, note: String) {
        synchronized(queueLock) {
            queue.forEach {
                if (it.status == QueueStatus.DOWNLOADING) {
                    it.status = targetStatus
                    it.note = note
                }
            }
            activeItemIndex = -1
            queueRevision++
        }
        saveQueue(context)
    }

    fun retryFailedItems(context: Context): Int {
        var count = 0
        synchronized(queueLock) {
            queue.forEach {
                if (it.status == QueueStatus.FAILED) {
                    it.status = QueueStatus.PENDING
                    it.progress = 0
                    it.note = "Tekrar sırada"
                    count++
                }
            }
            if (count > 0) queueRevision++
        }
        if (count > 0) saveQueue(context)
        return count
    }

    fun retrySingleItem(context: Context, index: Int): Boolean {
        var changed = false
        synchronized(queueLock) {
            if (index in queue.indices) {
                val item = queue[index]
                if (item.status == QueueStatus.FAILED || item.status == QueueStatus.PAUSED) {
                    item.status = QueueStatus.PENDING
                    item.progress = 0
                    item.note = "Tekrar sırada"
                    queueRevision++
                    changed = true
                }
            }
        }
        if (changed) saveQueue(context)
        return changed
    }

    fun clearQueue(context: Context) {
        synchronized(queueLock) {
            queue.clear()
            activeItemIndex = -1
            queueRevision++
        }
        isPaused = false
        progress = 0
        saveQueue(context)
        notifyUi(0, "Kuyruk temizlendi.", songFinished = false)
    }

    fun getStats(): IntArray {
        synchronized(queueLock) {
            var done = 0
            var remaining = 0
            var skipped = 0
            var failed = 0
            queue.forEach {
                when (it.status) {
                    QueueStatus.DONE -> done++
                    QueueStatus.PENDING, QueueStatus.DOWNLOADING, QueueStatus.PAUSED -> remaining++
                    QueueStatus.SKIPPED -> skipped++
                    QueueStatus.FAILED -> failed++
                }
            }
            return intArrayOf(queue.size, done, remaining, skipped, failed)
        }
    }

    fun notifyUi(newProgress: Int, message: String, songFinished: Boolean = false) {
        progress = newProgress
        lastLog = message
        val rev = queueRevision
        mainHandler.post {
            onUpdate?.invoke(newProgress, message, rev, songFinished)
        }
    }
}

class DownloadService : Service() {

    companion object {
        const val ACTION_ENQUEUE = "com.example.youtubemp3.ACTION_ENQUEUE"
        const val ACTION_RESUME = "com.example.youtubemp3.ACTION_RESUME"
        const val ACTION_PAUSE = "com.example.youtubemp3.ACTION_PAUSE"
        const val ACTION_CANCEL = "com.example.youtubemp3.ACTION_CANCEL"
        const val EXTRA_URL = "extra_url"
        const val PROCESS_ID_EXTRACT = "yt_mp3_extract_task"
        const val PROCESS_ID_DOWNLOAD = "yt_mp3_download_task"
        private const val CHANNEL_ID = "mp3_download_channel"
        private const val NOTIF_ID = 1001
        private const val NOTIF_STATUS_ID = 1002
    }

    private val workerExecutor = Executors.newSingleThreadExecutor()
    private var wakeLock: PowerManager.WakeLock? = null
    private var lastNotifUpdateMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
        DownloadState.loadSavedQueue(applicationContext)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE -> {
                DownloadState.isPaused = true
                DownloadState.isCancelled = false
                destroyActiveProcesses()
                DownloadState.markDownloadingAs(applicationContext, QueueStatus.PAUSED, "Duraklatıldı")
                val downloadDir = DuplicateTracker.getDownloadDir()
                cleanupLeftoverFiles(downloadDir, emptySet(), removePartFiles = false)

                val stats = DownloadState.getStats()
                val remaining = stats[2]
                DownloadState.isDownloading = false
                DownloadState.isExtracting = false
                DownloadState.notifyUi(
                    DownloadState.progress,
                    "İndirme duraklatıldı. Kalan: $remaining şarkı. Devam etmek için DEVAM ET'e basın."
                )
                releaseWakeLock()
                stopForegroundCompat()
                showStatusNotification(
                    "İndirme Duraklatıldı",
                    "Kalan: $remaining şarkı (İndirilen: ${stats[1]})",
                    includeResumeAction = remaining > 0
                )
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_CANCEL -> {
                DownloadState.isCancelled = true
                DownloadState.isPaused = true
                destroyActiveProcesses()
                DownloadState.markDownloadingAs(applicationContext, QueueStatus.PENDING, "İptal edildi - sırada")
                val downloadDir = DuplicateTracker.getDownloadDir()
                val cleaned = cleanupLeftoverFiles(downloadDir, emptySet(), removePartFiles = true)

                val stats = DownloadState.getStats()
                val cleanNote = if (cleaned > 0) " ($cleaned geçici/.webp temizlendi)" else ""
                DownloadState.isDownloading = false
                DownloadState.isExtracting = false
                DownloadState.notifyUi(
                    0,
                    "İndirme durduruldu. Kalan ${stats[2]} şarkı kuyrukta korundu$cleanNote."
                )
                releaseWakeLock()
                stopForegroundCompat()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_ENQUEUE -> {
                val url = intent.getStringExtra(EXTRA_URL)
                if (url.isNullOrBlank()) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                DownloadState.isPaused = false
                DownloadState.isCancelled = false
                cancelStatusNotification()
                startForegroundCompat(
                    buildProgressNotification("Liste çözülüyor...", 0, indeterminate = true)
                )
                enqueueUrlAndRun(url)
            }

            ACTION_RESUME -> {
                if (!DownloadState.hasPendingOrPaused()) {
                    DownloadState.notifyUi(0, "Kuyrukta bekleyen şarkı yok.")
                    stopSelf()
                    return START_NOT_STICKY
                }
                DownloadState.isPaused = false
                DownloadState.isCancelled = false
                cancelStatusNotification()
                startForegroundCompat(
                    buildProgressNotification("İndirme devam ettiriliyor...", DownloadState.progress, indeterminate = true)
                )
                scheduleQueueRun()
            }
        }
        return START_NOT_STICKY
    }

    private fun destroyActiveProcesses() {
        try {
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID_EXTRACT)
        } catch (_: Exception) {
        }
        try {
            YoutubeDL.getInstance().destroyProcessById(PROCESS_ID_DOWNLOAD)
        } catch (_: Exception) {
        }
    }

    private fun enqueueUrlAndRun(url: String) {
        if (DownloadState.isDownloading) {
            thread {
                extractAndAddToQueue(url)
                if (!DownloadState.isDownloading && !DownloadState.isPaused && !DownloadState.isCancelled && DownloadState.hasPendingOrPaused()) {
                    scheduleQueueRun()
                }
            }
            return
        }

        workerExecutor.execute {
            extractAndAddToQueue(url)
            if (!DownloadState.isPaused && !DownloadState.isCancelled) {
                runQueueLoop()
            } else {
                finishServiceCycle()
            }
        }
    }

    private fun scheduleQueueRun() {
        if (DownloadState.isDownloading) return
        workerExecutor.execute {
            runQueueLoop()
        }
    }

    private fun extractAndAddToQueue(url: String) {
        DownloadState.isExtracting = true
        acquireWakeLock()

        val downloadDir = DuplicateTracker.getDownloadDir()
        if (!downloadDir.exists()) downloadDir.mkdirs()

        DownloadState.notifyUi(0, "Liste çözülüyor, şarkılar kuyruğa ekleniyor...")
        updateNotificationImmediate("Liste çözülüyor...", 0, indeterminate = true)

        val extractedItems = mutableListOf<QueueItem>()
        try {
            DownloadState.ensureEngineInitialized(applicationContext)

            val extractRequest = YoutubeDLRequest(url).apply {
                addOption("--flat-playlist")
                addOption("--yes-playlist")
                addOption("--ignore-errors")
                addOption("--no-check-certificates")
                addOption("--force-ipv4")
                addOption("--no-warnings")
                addOption("--print", "%(id)s|||%(title)s")
            }

            val response = YoutubeDL.getInstance().execute(extractRequest, PROCESS_ID_EXTRACT)
            val output = response.out.orEmpty()
            output.lineSequence().forEach { rawLine ->
                val line = rawLine.trim()
                if (!line.contains("|||")) return@forEach
                val parts = line.split("|||", limit = 2)
                val vid = parts.getOrNull(0)?.trim().orEmpty()
                val title = parts.getOrNull(1)?.trim().orEmpty()
                if (vid.isBlank() || vid.equals("NA", ignoreCase = true)) return@forEach
                if (title.equals("[Deleted video]", ignoreCase = true) ||
                    title.equals("[Private video]", ignoreCase = true)
                ) {
                    return@forEach
                }
                val cleanTitle = if (title.isBlank() || title.equals("NA", ignoreCase = true)) {
                    "Video $vid"
                } else {
                    title
                }
                extractedItems.add(
                    QueueItem(
                        videoId = vid,
                        title = cleanTitle,
                        url = "https://www.youtube.com/watch?v=$vid"
                    )
                )
            }
        } catch (e: Exception) {
            if (!DownloadState.isPaused && !DownloadState.isCancelled) {
                DownloadState.notifyUi(0, "Liste okunurken hata: ${extractRealErrorMessage(e.message)}")
            }
        } finally {
            DownloadState.isExtracting = false
        }

        if (DownloadState.isPaused || DownloadState.isCancelled) return

        if (extractedItems.isEmpty()) {
            val fallbackId = extractVideoIdFromUrl(url)
            extractedItems.add(
                QueueItem(
                    videoId = fallbackId,
                    title = if (fallbackId.isNotBlank()) "YouTube Parçası ($fallbackId)" else url,
                    url = url
                )
            )
        }

        val (added, existing, ignoredDup) = DownloadState.addItemsDeduplicated(
            applicationContext,
            extractedItems,
            downloadDir
        )

        val summary = buildString {
            append("$added yeni şarkı kuyruğa eklendi")
            if (existing > 0) append(", $existing mevcut şarkı atlandı")
            if (ignoredDup > 0) append(", $ignoredDup tekrarlanan atlandı")
            append(".")
        }
        DownloadState.notifyUi(0, summary)
    }

    private fun runQueueLoop() {
        if (DownloadState.isDownloading) return
        DownloadState.isDownloading = true
        acquireWakeLock()

        val downloadDir = DuplicateTracker.getDownloadDir()
        if (!downloadDir.exists()) downloadDir.mkdirs()

        val preExistingImages = downloadDir.listFiles()
            ?.filter { it.isFile && isTempImageExt(it.name) }
            ?.map { it.name }
            ?.toSet()
            ?: emptySet()

        try {
            DownloadState.ensureEngineInitialized(applicationContext)

            while (!DownloadState.isPaused && !DownloadState.isCancelled) {
                val nextIndex = DownloadState.findNextRunnableIndex()
                if (nextIndex < 0) break

                val snapshot = DownloadState.getQueueSnapshot()
                if (nextIndex !in snapshot.indices) break
                val item = snapshot[nextIndex]
                val totalCount = snapshot.size

                if (DuplicateTracker.isAlreadyDownloaded(applicationContext, downloadDir, item.videoId, item.title)) {
                    DownloadState.updateItemStatus(
                        applicationContext,
                        nextIndex,
                        QueueStatus.SKIPPED,
                        100,
                        "Zaten mevcut"
                    )
                    DownloadState.notifyUi(0, "Atlandı (mevcut): ${item.title}")
                    continue
                }

                DownloadState.updateItemStatus(
                    applicationContext,
                    nextIndex,
                    QueueStatus.DOWNLOADING,
                    0,
                    "İndiriliyor..."
                )

                val beforeMp3Set = downloadDir.listFiles()
                    ?.filter { it.isFile && it.name.lowercase(Locale.ROOT).endsWith(".mp3") }
                    ?.map { it.name }
                    ?.toSet()
                    ?: emptySet()

                val headerText = "(${nextIndex + 1}/$totalCount) ${item.title}"
                DownloadState.notifyUi(0, "İndiriliyor: $headerText")
                updateNotificationImmediate(headerText, 0, indeterminate = false)

                try {
                    // Deno/JS runtime gerektirmeyen YouTube istemcileriyle sırayla dene
                    val clientProfiles = listOf(
                        "android_vr,android",
                        "ios,tv_embedded"
                    )
                    var lastException: Exception? = null
                    var executedOk = false

                    for (attemptIdx in clientProfiles.indices) {
                        if (DownloadState.isPaused || DownloadState.isCancelled) break
                        val clients = clientProfiles[attemptIdx]
                        if (attemptIdx > 0) {
                            DownloadState.notifyUi(0, "Alternatif istemciyle deneniyor: $headerText")
                        }
                        try {
                            val request = buildTrackDownloadRequest(item.url, downloadDir, clients)
                            YoutubeDL.getInstance().execute(request, PROCESS_ID_DOWNLOAD) { progress, _, _ ->
                                if (DownloadState.isPaused || DownloadState.isCancelled) return@execute
                                val pct = if (progress >= 0f) progress.toInt().coerceIn(0, 100) else DownloadState.progress
                                DownloadState.updateActiveItemProgress(nextIndex, pct)
                                val lineMsg = "İndiriliyor ($pct%): $headerText"
                                DownloadState.notifyUi(pct, lineMsg)
                                updateNotificationThrottled(headerText, pct)
                            }
                            executedOk = true
                            break
                        } catch (ex: Exception) {
                            if (DownloadState.isPaused || DownloadState.isCancelled) break
                            lastException = ex
                        }
                    }

                    if (DownloadState.isPaused || DownloadState.isCancelled) {
                        break
                    }

                    if (!executedOk && lastException != null) {
                        throw lastException
                    }

                    val newMp3 = downloadDir.listFiles()
                        ?.firstOrNull {
                            it.isFile &&
                                it.name.lowercase(Locale.ROOT).endsWith(".mp3") &&
                                !beforeMp3Set.contains(it.name) &&
                                it.length() > 10_000L
                        }

                    if (newMp3 != null) {
                        DuplicateTracker.recordDownloaded(applicationContext, item.videoId, newMp3.name)
                        DownloadState.updateItemStatus(
                            applicationContext,
                            nextIndex,
                            QueueStatus.DONE,
                            100,
                            "İndirildi"
                        )
                        DownloadState.notifyUi(100, "Tamamlandı: $headerText", songFinished = true)
                    } else if (DuplicateTracker.isAlreadyDownloaded(applicationContext, downloadDir, item.videoId, item.title)) {
                        DownloadState.updateItemStatus(
                            applicationContext,
                            nextIndex,
                            QueueStatus.SKIPPED,
                            100,
                            "Zaten mevcut"
                        )
                        DownloadState.notifyUi(100, "Atlandı (mevcut): $headerText")
                    } else {
                        DownloadState.updateItemStatus(
                            applicationContext,
                            nextIndex,
                            QueueStatus.FAILED,
                            0,
                            "Ses dosyası oluşturulamadı"
                        )
                        DownloadState.notifyUi(0, "İndirilemedi: $headerText")
                    }
                } catch (e: Exception) {
                    if (DownloadState.isPaused || DownloadState.isCancelled) {
                        break
                    }
                    val realErr = extractRealErrorMessage(e.message)
                    DownloadState.updateItemStatus(
                        applicationContext,
                        nextIndex,
                        QueueStatus.FAILED,
                        0,
                        realErr
                    )
                    DownloadState.notifyUi(0, "Hata ($headerText): $realErr")
                } finally {
                    cleanupLeftoverFiles(
                        downloadDir,
                        preExistingImages,
                        removePartFiles = !DownloadState.isPaused
                    )
                }

                if (!DownloadState.isPaused && !DownloadState.isCancelled && DownloadState.findNextRunnableIndex() >= 0) {
                    var waited = 0
                    while (waited < 1200 && !DownloadState.isPaused && !DownloadState.isCancelled) {
                        try {
                            Thread.sleep(150)
                        } catch (_: InterruptedException) {
                            break
                        }
                        waited += 150
                    }
                }
            }
        } catch (e: Exception) {
            if (!DownloadState.isPaused && !DownloadState.isCancelled) {
                DownloadState.notifyUi(0, "Servis hatası: ${e.message}")
            }
        } finally {
            val cleaned = cleanupLeftoverFiles(
                downloadDir,
                preExistingImages,
                removePartFiles = !DownloadState.isPaused
            )
            DownloadState.isDownloading = false
            releaseWakeLock()

            if (!DownloadState.isPaused && !DownloadState.isCancelled) {
                val stats = DownloadState.getStats()
                val cleanNote = if (cleaned > 0) " • $cleaned artık dosya temizlendi" else ""
                val doneMsg = "Kuyruk tamamlandı! İndirilen: ${stats[1]}, Mevcut: ${stats[3]}, Hata: ${stats[4]}$cleanNote"
                DownloadState.notifyUi(100, doneMsg, songFinished = true)
                showStatusNotification("İndirme Tamamlandı", doneMsg, includeResumeAction = false)
            }

            finishServiceCycle()
        }
    }

    private fun buildTrackDownloadRequest(
        itemUrl: String,
        downloadDir: File,
        playerClients: String
    ): YoutubeDLRequest {
        return YoutubeDLRequest(itemUrl).apply {
            addOption("-o", "${downloadDir.absolutePath}/%(title)s.%(ext)s")
            addOption("--no-playlist")
            addOption("--extractor-args", "youtube:player_client=$playerClients")
            addOption("-f", "bestaudio/best")
            addOption("-x")
            addOption("--audio-format", "mp3")
            addOption("--audio-quality", "0")
            addOption("--embed-thumbnail")
            addOption("--convert-thumbnails", "jpg")
            addOption("--add-metadata")
            addOption("--continue")
            addOption("--no-overwrites")
            addOption("--no-warnings")
            addOption("--no-check-certificates")
            addOption("--force-ipv4")
            addOption("--retries", "3")
            addOption("--fragment-retries", "3")
        }
    }

    private fun extractRealErrorMessage(raw: String?): String {
        if (raw.isNullOrBlank()) return "Bilinmeyen hata"
        val lines = raw.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .toList()
        if (lines.isEmpty()) return "Bilinmeyen hata"

        val errorLine = lines.lastOrNull { it.contains("ERROR:", ignoreCase = true) }
            ?: lines.firstOrNull { !it.startsWith("WARNING:", ignoreCase = true) }
            ?: lines.last()

        val cleaned = errorLine.replace(
            Regex("(?i)^ERROR:\\s*\\[[^\\]]+\\]\\s*[A-Za-z0-9_-]{6,15}:\\s*"),
            "ERROR: "
        )
        return cleaned.take(160)
    }

    private fun finishServiceCycle() {
        releaseWakeLock()
        stopForegroundCompat()
        stopSelf()
    }

    private fun extractVideoIdFromUrl(url: String): String {
        return try {
            val uri = Uri.parse(url)
            uri.getQueryParameter("v")
                ?: if (url.contains("youtu.be/")) url.substringAfter("youtu.be/").substringBefore("?").substringBefore("&") else ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun isTempImageExt(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
    }

    private fun cleanupLeftoverFiles(
        dir: File,
        preExistingImages: Set<String>,
        removePartFiles: Boolean
    ): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        var removed = 0
        dir.listFiles()?.forEach { file ->
            if (!file.isFile) return@forEach
            val lower = file.name.lowercase(Locale.ROOT)
            val isWebpOrTmp = lower.endsWith(".webp") ||
                lower.endsWith(".ytdl") ||
                lower.contains(".temp.") ||
                lower.endsWith(".tmp")
            val isPart = removePartFiles && lower.endsWith(".part")
            val isNewTempImage = isTempImageExt(file.name) && !preExistingImages.contains(file.name)
            if (isWebpOrTmp || isPart || isNewTempImage) {
                try {
                    if (file.delete()) removed++
                } catch (_: Exception) {
                }
            }
        }
        return removed
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "MP3 İndirme Servisi",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Arka planda ve ekran kapalıyken kuyruk indirme ilerlemesini gösterir"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildProgressNotification(
        statusText: String,
        progress: Int,
        indeterminate: Boolean
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pauseIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_PAUSE
        }
        val pausePendingIntent = PendingIntent.getService(
            this,
            1,
            pauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = Intent(this, DownloadService::class.java).apply {
            action = ACTION_CANCEL
        }
        val cancelPendingIntent = PendingIntent.getService(
            this,
            2,
            cancelIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stats = DownloadState.getStats()
        val title = if (stats[0] > 0) {
            "MP3 İndiriliyor (${stats[1]}/${stats[0]} • %$progress)"
        } else {
            "MP3 İndiriliyor (%$progress)"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, progress, indeterminate)
            .setContentIntent(openPendingIntent)
            .addAction(android.R.drawable.ic_media_pause, "Duraklat", pausePendingIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "İptal", cancelPendingIntent)
            .build()
    }

    private fun updateNotificationImmediate(statusText: String, progress: Int, indeterminate: Boolean) {
        lastNotifUpdateMs = System.currentTimeMillis()
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildProgressNotification(statusText, progress, indeterminate))
    }

    private fun updateNotificationThrottled(statusText: String, progress: Int) {
        val now = System.currentTimeMillis()
        if (now - lastNotifUpdateMs < 450L) return
        lastNotifUpdateMs = now
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildProgressNotification(statusText, progress, indeterminate = false))
    }

    private fun showStatusNotification(title: String, body: String, includeResumeAction: Boolean) {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPendingIntent = PendingIntent.getActivity(
            this,
            3,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openPendingIntent)

        if (includeResumeAction) {
            val resumeIntent = Intent(this, DownloadService::class.java).apply {
                action = ACTION_RESUME
            }
            val resumePendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    this,
                    4,
                    resumeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    this,
                    4,
                    resumeIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
            builder.addAction(android.R.drawable.ic_media_play, "Devam Et", resumePendingIntent)
        }

        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_STATUS_ID, builder.build())
    }

    private fun cancelStatusNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.cancel(NOTIF_STATUS_ID)
    }

    private fun startForegroundCompat(notification: Notification) {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIF_ID, notification, type)
    }

    private fun stopForegroundCompat() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
    }

    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == true) return
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "YouTubeMp3::DownloadWakeLock").apply {
                setReferenceCounted(false)
                acquire(4L * 60L * 60L * 1000L)
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseWakeLock() {
        try {
            wakeLock?.let {
                if (it.isHeld) it.release()
            }
        } catch (_: Exception) {
        }
        wakeLock = null
    }

    override fun onDestroy() {
        releaseWakeLock()
        workerExecutor.shutdownNow()
        super.onDestroy()
    }
}

class MainActivity : AppCompatActivity() {

    // İndirici Bileşenleri
    private lateinit var pageDownloader: LinearLayout
    private lateinit var etUrl: EditText
    private lateinit var btnDownload: Button
    private lateinit var btnPauseResume: Button
    private lateinit var btnCancel: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var btnUpdate: Button
    private lateinit var tvLog: TextView
    private lateinit var tvQueueStats: TextView
    private lateinit var btnRetryFailed: TextView
    private lateinit var btnClearQueue: TextView
    private lateinit var queueListContainer: LinearLayout
    private lateinit var tvEmptyQueue: TextView

    // Müzik Çalar Bileşenleri
    private lateinit var pagePlayer: LinearLayout
    private lateinit var tvFolderName: TextView
    private lateinit var btnRefreshFolder: TextView
    private lateinit var btnPickFolder: Button
    private lateinit var cardNowPlaying: LinearLayout
    private lateinit var ivAlbumArt: ImageView
    private lateinit var tvDefaultArtIcon: TextView
    private lateinit var tvNowTitle: TextView
    private lateinit var tvNowArtist: TextView
    private lateinit var tvTrackIndex: TextView
    private lateinit var btnNowFavorite: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var btnShuffle: TextView
    private lateinit var btnPrev: TextView
    private lateinit var btnPlayPause: TextView
    private lateinit var btnNext: TextView
    private lateinit var btnRepeat: TextView
    private lateinit var btnFilterAll: TextView
    private lateinit var btnFilterFavorites: TextView
    private lateinit var etSearchSong: EditText
    private lateinit var tvSongCount: TextView
    private lateinit var songListContainer: LinearLayout
    private lateinit var tvEmptySongs: TextView

    // Mini Çalar ve Sekmeler
    private lateinit var miniPlayerBar: LinearLayout
    private lateinit var tvMiniTitle: TextView
    private lateinit var tvMiniArtist: TextView
    private lateinit var btnMiniPlayPause: TextView
    private lateinit var tabDownloader: LinearLayout
    private lateinit var tvTabDownloaderIcon: TextView
    private lateinit var tvTabDownloaderText: TextView
    private lateinit var tabPlayer: LinearLayout
    private lateinit var tvTabPlayerIcon: TextView
    private lateinit var tvTabPlayerText: TextView

    // Durum Değişkenleri
    private var isPlayerTabActive = false
    private var showFavoritesOnly = false
    private var renderedQueueRevision = -1
    private var activeQueuePercentView: TextView? = null

    private val allSongs = mutableListOf<SongItem>()
    private val filteredSongs = mutableListOf<SongItem>()
    private val favoriteKeys = mutableSetOf<String>()
    private var isUserSeeking = false

    private val handler = Handler(Looper.getMainLooper())
    private val seekUpdateRunnable = object : Runnable {
        override fun run() {
            if (MusicPlayerState.isPlaying && !isUserSeeking) {
                val pos = MusicPlayerState.getCurrentPositionMs()
                val total = MusicPlayerState.totalDurationMs
                if (total > 0 && seekBar.max != total) {
                    seekBar.max = total
                    tvTotalTime.text = formatDuration(total.toLong())
                }
                seekBar.progress = pos
                tvCurrentTime.text = formatDuration(pos.toLong())
            }
            handler.postDelayed(this, 500)
        }
    }

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (results[audioPerm] == true) {
            loadSongsFromSelectedFolder()
        }
    }

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
            getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
                .edit()
                .putString("folder_uri", treeUri.toString())
                .apply()
            loadSongsFromSelectedFolder()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        loadFavoritesFromPrefs()
        DownloadState.loadSavedQueue(applicationContext)

        bindViews()
        applyPremiumStyling()
        setupDownloader()
        setupPlayerControls()
        requestNeededPermissions()
        loadSongsFromSelectedFolder()
        renderQueueUi(force = true)

        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(MusicPlaybackService.EXTRA_OPEN_PLAYER, false)) {
            switchTab(showPlayer = true)
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText ->
                etUrl.setText(sharedText.trim())
                switchTab(showPlayer = false)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        progressBar.progress = DownloadState.progress
        tvLog.text = DownloadState.lastLog
        updatePauseResumeButton()
        renderQueueUi(force = true)
        syncPlayerUiFromService()

        DownloadState.onUpdate = { pct, log, rev, songFinished ->
            progressBar.progress = pct
            tvLog.text = log
            updatePauseResumeButton()
            if (rev != renderedQueueRevision) {
                renderQueueUi(force = false)
            } else {
                activeQueuePercentView?.text = "%$pct"
            }
            if (songFinished) {
                loadSongsFromSelectedFolder()
            }
        }

        MusicPlayerState.onStateChanged = {
            syncPlayerUiFromService()
        }
        MusicPlayerState.onError = { msg ->
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        handler.removeCallbacks(seekUpdateRunnable)
        handler.post(seekUpdateRunnable)
    }

    override fun onPause() {
        DownloadState.onUpdate = null
        MusicPlayerState.onStateChanged = null
        MusicPlayerState.onError = null
        handler.removeCallbacks(seekUpdateRunnable)
        super.onPause()
    }

    private fun bindViews() {
        pageDownloader = findViewById(R.id.pageDownloader)
        etUrl = findViewById(R.id.etUrl)
        btnDownload = findViewById(R.id.btnDownload)
        btnPauseResume = findViewById(R.id.btnPauseResume)
        btnCancel = findViewById(R.id.btnCancel)
        progressBar = findViewById(R.id.progressBar)
        btnUpdate = findViewById(R.id.btnUpdate)
        tvLog = findViewById(R.id.tvLog)
        tvQueueStats = findViewById(R.id.tvQueueStats)
        btnRetryFailed = findViewById(R.id.btnRetryFailed)
        btnClearQueue = findViewById(R.id.btnClearQueue)
        queueListContainer = findViewById(R.id.queueListContainer)
        tvEmptyQueue = findViewById(R.id.tvEmptyQueue)

        pagePlayer = findViewById(R.id.pagePlayer)
        tvFolderName = findViewById(R.id.tvFolderName)
        btnRefreshFolder = findViewById(R.id.btnRefreshFolder)
        btnPickFolder = findViewById(R.id.btnPickFolder)
        cardNowPlaying = findViewById(R.id.cardNowPlaying)
        ivAlbumArt = findViewById(R.id.ivAlbumArt)
        tvDefaultArtIcon = findViewById(R.id.tvDefaultArtIcon)
        tvNowTitle = findViewById(R.id.tvNowTitle)
        tvNowArtist = findViewById(R.id.tvNowArtist)
        tvTrackIndex = findViewById(R.id.tvTrackIndex)
        btnNowFavorite = findViewById(R.id.btnNowFavorite)
        seekBar = findViewById(R.id.seekBar)
        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvTotalTime = findViewById(R.id.tvTotalTime)
        btnShuffle = findViewById(R.id.btnShuffle)
        btnPrev = findViewById(R.id.btnPrev)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNext = findViewById(R.id.btnNext)
        btnRepeat = findViewById(R.id.btnRepeat)
        btnFilterAll = findViewById(R.id.btnFilterAll)
        btnFilterFavorites = findViewById(R.id.btnFilterFavorites)
        etSearchSong = findViewById(R.id.etSearchSong)
        tvSongCount = findViewById(R.id.tvSongCount)
        songListContainer = findViewById(R.id.songListContainer)
        tvEmptySongs = findViewById(R.id.tvEmptySongs)

        miniPlayerBar = findViewById(R.id.miniPlayerBar)
        tvMiniTitle = findViewById(R.id.tvMiniTitle)
        tvMiniArtist = findViewById(R.id.tvMiniArtist)
        btnMiniPlayPause = findViewById(R.id.btnMiniPlayPause)

        tabDownloader = findViewById(R.id.tabDownloader)
        tvTabDownloaderIcon = findViewById(R.id.tvTabDownloaderIcon)
        tvTabDownloaderText = findViewById(R.id.tvTabDownloaderText)
        tabPlayer = findViewById(R.id.tabPlayer)
        tvTabPlayerIcon = findViewById(R.id.tvTabPlayerIcon)
        tvTabPlayerText = findViewById(R.id.tvTabPlayerText)
    }

    private fun applyPremiumStyling() {
        etUrl.background = createCardDrawable("#15171C", "#242832", 12f)
        tvLog.background = createCardDrawable("#13151A", "#20242E", 10f)
        btnRetryFailed.background = createCardDrawable("#262014", "#5C4718", 10f)
        btnClearQueue.background = createCardDrawable("#1A1D24", "#292E3A", 10f)

        cardNowPlaying.background = createCardDrawable("#161920", "#262B36", 20f)
        miniPlayerBar.background = createCardDrawable("#1A1E26", "#2B313E", 14f)
        etSearchSong.background = createCardDrawable("#15171C", "#242832", 12f)
        btnRefreshFolder.background = createCardDrawable("#1F222A", "#2B303C", 12f)

        val artBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#1D2E26"), Color.parseColor("#13171D"))
        ).apply {
            cornerRadius = dp(14f)
            setStroke(dp(1f).toInt(), Color.parseColor("#2A3B34"))
        }
        tvDefaultArtIcon.background = artBg
        ivAlbumArt.background = artBg
        ivAlbumArt.clipToOutline = true

        val playCircle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#1ED760"))
        }
        btnPlayPause.background = playCircle
        tvNowTitle.isSelected = true

        updateFilterPillStyling()
        updateShuffleAndRepeatIcons()
    }

    private fun setupDownloader() {
        thread {
            try {
                DownloadState.ensureEngineInitialized(applicationContext)
                if (!DownloadState.isDownloading && !DownloadState.isExtracting) {
                    val stats = DownloadState.getStats()
                    val msg = if (stats[2] > 0) {
                        "Motor hazır. Kuyrukta kalan ${stats[2]} şarkı var — DEVAM ET ile kaldığın yerden sürdürebilirsin."
                    } else {
                        "Motor hazır. Arka planda ve ekran kapalıyken kuyruk indirme desteklenir."
                    }
                    DownloadState.notifyUi(DownloadState.progress, msg)
                }
            } catch (e: Exception) {
                DownloadState.notifyUi(0, "Başlatma hatası: ${e.message}")
            }
        }

        btnDownload.setOnClickListener {
            if (!DownloadState.isEngineReady) {
                Toast.makeText(this, "Motor hazırlanıyor, lütfen birkaç saniye bekleyin...", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            var rawUrl = etUrl.text.toString().trim().trim('\'', '"', ' ')
            if (rawUrl.isEmpty()) {
                if (DownloadState.hasPendingOrPaused()) {
                    startResumeService()
                } else {
                    Toast.makeText(this, "Lütfen bir YouTube veya YT Music bağlantısı yapıştırın.", Toast.LENGTH_SHORT).show()
                }
                return@setOnClickListener
            }
            if (rawUrl.startsWith("playlist?")) {
                rawUrl = "https://music.youtube.com/$rawUrl"
            } else if (rawUrl.startsWith("watch?")) {
                rawUrl = "https://www.youtube.com/$rawUrl"
            }

            etUrl.setText("")
            val serviceIntent = Intent(this, DownloadService::class.java).apply {
                action = DownloadService.ACTION_ENQUEUE
                putExtra(DownloadService.EXTRA_URL, rawUrl)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        }

        btnPauseResume.setOnClickListener {
            if (DownloadState.isDownloading || DownloadState.isExtracting) {
                val pauseIntent = Intent(this, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_PAUSE
                }
                startService(pauseIntent)
            } else if (DownloadState.hasPendingOrPaused()) {
                startResumeService()
            } else {
                Toast.makeText(this, "Devam ettirilecek bekleyen şarkı yok.", Toast.LENGTH_SHORT).show()
            }
        }

        btnCancel.setOnClickListener {
            if (DownloadState.isDownloading || DownloadState.isExtracting) {
                val cancelIntent = Intent(this, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_CANCEL
                }
                startService(cancelIntent)
            } else {
                DownloadState.notifyUi(0, "Aktif indirme yok.")
            }
        }

        btnRetryFailed.setOnClickListener {
            val count = DownloadState.retryFailedItems(applicationContext)
            if (count > 0) {
                Toast.makeText(this, "$count hatalı şarkı tekrar sıraya alındı", Toast.LENGTH_SHORT).show()
                renderQueueUi(force = true)
                if (!DownloadState.isDownloading) {
                    startResumeService()
                }
            }
        }

        btnClearQueue.setOnClickListener {
            if (DownloadState.isDownloading || DownloadState.isExtracting) {
                Toast.makeText(this, "Önce indirmeyi duraklatın veya iptal edin.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            DownloadState.clearQueue(applicationContext)
            renderQueueUi(force = true)
        }

        btnUpdate.setOnClickListener {
            if (DownloadState.isDownloading || DownloadState.isExtracting) {
                Toast.makeText(this, "İndirme devam ederken motor güncellenemez.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            DownloadState.notifyUi(0, "yt-dlp Nightly (403 engeli aşımı) güncelleniyor, bekleyin...")
            thread {
                try {
                    DownloadState.ensureEngineInitialized(applicationContext)
                    val status = YoutubeDL.getInstance().updateYoutubeDL(
                        applicationContext,
                        YoutubeDL.UpdateChannel.NIGHTLY
                    )
                    val resultText = when (status) {
                        YoutubeDL.UpdateStatus.DONE -> "Güncelleme tamamlandı! (Nightly kanalına geçildi)"
                        YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Motor zaten en güncel Nightly sürümünde."
                        else -> "Güncelleme sonucu: $status"
                    }
                    DownloadState.notifyUi(0, resultText)
                } catch (e: Exception) {
                    DownloadState.notifyUi(0, "Nightly güncelleme hatası: ${e.message}")
                }
            }
        }
    }

    private fun startResumeService() {
        val resumeIntent = Intent(this, DownloadService::class.java).apply {
            action = DownloadService.ACTION_RESUME
        }
        ContextCompat.startForegroundService(this, resumeIntent)
    }

    private fun updatePauseResumeButton() {
        val active = DownloadState.isDownloading || DownloadState.isExtracting
        val hasLeft = DownloadState.hasPendingOrPaused()
        when {
            active -> {
                btnPauseResume.text = "DURAKLAT"
                btnPauseResume.setTextColor(Color.parseColor("#FBBF24"))
                btnPauseResume.backgroundTintList =
                    android.content.res.ColorStateList.valueOf(Color.parseColor("#2A2517"))
            }
            hasLeft -> {
                btnPauseResume.text = "DEVAM ET"
                btnPauseResume.setTextColor(Color.parseColor("#0B0C0E"))
                btnPauseResume.backgroundTintList =
                    android.content.res.ColorStateList.valueOf(Color.parseColor("#34D399"))
            }
            else -> {
                btnPauseResume.text = "DURAKLAT"
                btnPauseResume.setTextColor(Color.parseColor("#6B7280"))
                btnPauseResume.backgroundTintList =
                    android.content.res.ColorStateList.valueOf(Color.parseColor("#1D2028"))
            }
        }
    }

    private fun renderQueueUi(force: Boolean) {
        val rev = DownloadState.queueRevision
        if (!force && rev == renderedQueueRevision) return
        renderedQueueRevision = rev

        val items = DownloadState.getQueueSnapshot()
        val stats = DownloadState.getStats()
        val total = stats[0]
        val done = stats[1]
        val remaining = stats[2]
        val skipped = stats[3]
        val failed = stats[4]

        updatePauseResumeButton()

        if (total == 0) {
            tvQueueStats.text = "Kuyruk boş"
            btnRetryFailed.visibility = View.GONE
            btnClearQueue.visibility = View.GONE
            queueListContainer.removeAllViews()
            activeQueuePercentView = null
            tvEmptyQueue.visibility = View.VISIBLE
            queueListContainer.addView(tvEmptyQueue)
            return
        }

        tvQueueStats.text = "Toplam: $total  •  ✓ $done  •  ⏳ $remaining  •  ⏭ $skipped  •  ✕ $failed"
        btnRetryFailed.visibility = if (failed > 0) View.VISIBLE else View.GONE
        btnClearQueue.visibility = View.VISIBLE

        queueListContainer.removeAllViews()
        activeQueuePercentView = null
        tvEmptyQueue.visibility = View.GONE

        items.forEachIndexed { index, item ->
            val (bgHex, borderHex, badgeText, badgeColorHex, subColorHex) = when (item.status) {
                QueueStatus.DOWNLOADING -> Quintuple("#16251F", "#1ED760", "⬇", "#1ED760", "#86EFAC")
                QueueStatus.DONE -> Quintuple("#121916", "#1F3B2C", "✓", "#1ED760", "#6EE7B7")
                QueueStatus.SKIPPED -> Quintuple("#131820", "#253447", "⏭", "#60A5FA", "#93C5FD")
                QueueStatus.PAUSED -> Quintuple("#1E1A12", "#664D19", "⏸", "#FBBF24", "#FCD34D")
                QueueStatus.FAILED -> Quintuple("#201416", "#5E2328", "✕", "#F87171", "#FCA5A5")
                QueueStatus.PENDING -> Quintuple("#13151A", "#1E222B", "⏳", "#9CA3AF", "#6B7280")
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(10f).toInt(), dp(9f).toInt(), dp(10f).toInt(), dp(9f).toInt())
                background = createCardDrawable(bgHex, borderHex, 11f)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(6f).toInt()
                }
                setOnClickListener {
                    if (item.status == QueueStatus.FAILED) {
                        if (DownloadState.retrySingleItem(applicationContext, index)) {
                            Toast.makeText(this@MainActivity, "Tekrar sıraya alındı: ${item.title}", Toast.LENGTH_SHORT).show()
                            renderQueueUi(force = true)
                            if (!DownloadState.isDownloading) {
                                startResumeService()
                            }
                        }
                    } else if (item.note.isNotBlank()) {
                        Toast.makeText(this@MainActivity, "${item.title}: ${item.note}", Toast.LENGTH_SHORT).show()
                    }
                }
            }

            val tvBadge = TextView(this).apply {
                text = badgeText
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Color.parseColor(badgeColorHex))
                layoutParams = LinearLayout.LayoutParams(dp(26f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(6f).toInt()
                    marginEnd = dp(8f).toInt()
                }
            }

            val tvTitle = TextView(this).apply {
                text = "${index + 1}. ${item.title}"
                textSize = 13f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(null, if (item.status == QueueStatus.DOWNLOADING) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(
                    if (item.status == QueueStatus.DOWNLOADING) Color.parseColor("#1ED760") else Color.parseColor("#F5F6F8")
                )
            }

            val subLabel = when (item.status) {
                QueueStatus.DOWNLOADING -> "Şu an indiriliyor..."
                QueueStatus.DONE -> "İndirildi"
                QueueStatus.SKIPPED -> item.note.ifBlank { "Zaten mevcut (atlandı)" }
                QueueStatus.PAUSED -> "Duraklatıldı"
                QueueStatus.FAILED -> "Hata (tekrar denemek için dokun): ${item.note}"
                QueueStatus.PENDING -> "Sırada bekliyor"
            }

            val tvSub = TextView(this).apply {
                text = subLabel
                textSize = 11f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.parseColor(subColorHex))
            }

            val tvRight = TextView(this).apply {
                text = when (item.status) {
                    QueueStatus.DOWNLOADING -> "%${item.progress}"
                    QueueStatus.DONE -> "MP3"
                    QueueStatus.SKIPPED -> "Mevcut"
                    QueueStatus.PAUSED -> "Durdu"
                    QueueStatus.FAILED -> "Hata"
                    QueueStatus.PENDING -> "Sırada"
                }
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(badgeColorHex))
            }

            if (item.status == QueueStatus.DOWNLOADING) {
                activeQueuePercentView = tvRight
            }

            infoCol.addView(tvTitle)
            infoCol.addView(tvSub)
            row.addView(tvBadge)
            row.addView(infoCol)
            row.addView(tvRight)
            queueListContainer.addView(row)
        }
    }

    private data class Quintuple(
        val first: String,
        val second: String,
        val third: String,
        val fourth: String,
        val fifth: String
    )

    private fun setupPlayerControls() {
        tabDownloader.setOnClickListener { switchTab(showPlayer = false) }
        tabPlayer.setOnClickListener { switchTab(showPlayer = true) }

        miniPlayerBar.setOnClickListener { switchTab(showPlayer = true) }
        btnMiniPlayPause.setOnClickListener { togglePlayPause() }

        btnPickFolder.setOnClickListener {
            folderPickerLauncher.launch(null)
        }

        btnRefreshFolder.setOnClickListener {
            loadSongsFromSelectedFolder()
            Toast.makeText(this, "Klasör yenilendi", Toast.LENGTH_SHORT).show()
        }

        btnNowFavorite.setOnClickListener {
            val song = MusicPlayerState.currentSong
            if (song == null) {
                Toast.makeText(this, "Önce bir şarkı seçin.", Toast.LENGTH_SHORT).show()
            } else {
                toggleFavorite(song)
            }
        }

        btnFilterAll.setOnClickListener {
            if (showFavoritesOnly) {
                showFavoritesOnly = false
                updateFilterPillStyling()
                filterAndRenderSongs(etSearchSong.text?.toString().orEmpty())
            }
        }

        btnFilterFavorites.setOnClickListener {
            if (!showFavoritesOnly) {
                showFavoritesOnly = true
                updateFilterPillStyling()
                filterAndRenderSongs(etSearchSong.text?.toString().orEmpty())
            }
        }

        btnPlayPause.setOnClickListener { togglePlayPause() }
        btnNext.setOnClickListener { playNextSong() }
        btnPrev.setOnClickListener { playPreviousSong() }

        btnShuffle.setOnClickListener {
            MusicPlayerState.isShuffleOn = !MusicPlayerState.isShuffleOn
            updateShuffleAndRepeatIcons()
            Toast.makeText(
                this,
                if (MusicPlayerState.isShuffleOn) "Karışık çalma açık" else "Karışık çalma kapalı",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnRepeat.setOnClickListener {
            MusicPlayerState.repeatMode = (MusicPlayerState.repeatMode + 1) % 3
            updateShuffleAndRepeatIcons()
            val msg = when (MusicPlayerState.repeatMode) {
                1 -> "Tüm listeyi tekrarla"
                2 -> "Tek şarkıyı tekrarla"
                else -> "Tekrar kapalı"
            }
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    tvCurrentTime.text = formatDuration(progress.toLong())
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                isUserSeeking = true
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                isUserSeeking = false
                if (MusicPlayerState.currentSong != null) {
                    val intent = Intent(this@MainActivity, MusicPlaybackService::class.java).apply {
                        action = MusicPlaybackService.ACTION_SEEK
                        putExtra(MusicPlaybackService.EXTRA_SEEK_POS, sb?.progress ?: 0)
                    }
                    startService(intent)
                }
            }
        })

        etSearchSong.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                filterAndRenderSongs(s?.toString().orEmpty())
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun updateShuffleAndRepeatIcons() {
        btnShuffle.setTextColor(
            if (MusicPlayerState.isShuffleOn) Color.parseColor("#1ED760") else Color.parseColor("#9CA3AF")
        )
        when (MusicPlayerState.repeatMode) {
            1 -> {
                btnRepeat.text = "🔁"
                btnRepeat.setTextColor(Color.parseColor("#1ED760"))
            }
            2 -> {
                btnRepeat.text = "🔂"
                btnRepeat.setTextColor(Color.parseColor("#1ED760"))
            }
            else -> {
                btnRepeat.text = "🔁"
                btnRepeat.setTextColor(Color.parseColor("#9CA3AF"))
            }
        }
    }

    private fun syncPlayerUiFromService() {
        val song = MusicPlayerState.currentSong
        val isPlaying = MusicPlayerState.isPlaying

        updateShuffleAndRepeatIcons()
        updatePlayPauseButtons(isPlaying)
        updateMiniPlayerVisibility()

        if (song != null) {
            tvNowTitle.text = song.title
            tvNowArtist.text = song.artist
            tvMiniTitle.text = song.title
            tvMiniArtist.text = song.artist
            updateNowFavoriteIcon()

            val posIndex = filteredSongs.indexOfFirst { it.key == song.key }
            tvTrackIndex.text = if (posIndex >= 0) "${posIndex + 1} / ${filteredSongs.size}" else ""

            if (song.coverArt != null) {
                ivAlbumArt.setImageBitmap(song.coverArt)
                ivAlbumArt.visibility = View.VISIBLE
                tvDefaultArtIcon.visibility = View.GONE
            } else {
                ivAlbumArt.visibility = View.GONE
                tvDefaultArtIcon.visibility = View.VISIBLE
            }

            val total = MusicPlayerState.totalDurationMs
            val currentPos = MusicPlayerState.getCurrentPositionMs()
            if (total > 0) {
                seekBar.max = total
                tvTotalTime.text = formatDuration(total.toLong())
            }
            if (!isUserSeeking) {
                seekBar.progress = currentPos
                tvCurrentTime.text = formatDuration(currentPos.toLong())
            }
        } else {
            tvNowTitle.text = "Şarkı Seçilmedi"
            tvNowArtist.text = "Listeden bir parça seçin"
            tvTrackIndex.text = "0 / ${filteredSongs.size}"
            ivAlbumArt.visibility = View.GONE
            tvDefaultArtIcon.visibility = View.VISIBLE
            seekBar.progress = 0
            tvCurrentTime.text = "00:00"
            tvTotalTime.text = "00:00"
            updateNowFavoriteIcon()
        }

        if (allSongs.isNotEmpty()) {
            filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), updateServiceList = false)
        }
    }

    private fun loadFavoritesFromPrefs() {
        val saved = getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .getStringSet("favorite_keys", emptySet())
            ?: emptySet()
        favoriteKeys.clear()
        favoriteKeys.addAll(saved)
    }

    private fun saveFavoritesToPrefs() {
        getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .edit()
            .putStringSet("favorite_keys", favoriteKeys.toSet())
            .apply()
    }

    private fun isFavorite(song: SongItem): Boolean = favoriteKeys.contains(song.key)

    private fun toggleFavorite(song: SongItem) {
        val added = if (favoriteKeys.contains(song.key)) {
            favoriteKeys.remove(song.key)
            false
        } else {
            favoriteKeys.add(song.key)
            true
        }
        saveFavoritesToPrefs()
        updateNowFavoriteIcon()
        updateFilterTabCounts()
        filterAndRenderSongs(etSearchSong.text?.toString().orEmpty())
        Toast.makeText(
            this,
            if (added) "Favorilere eklendi" else "Favorilerden çıkarıldı",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun updateNowFavoriteIcon() {
        val song = MusicPlayerState.currentSong
        if (song != null && isFavorite(song)) {
            btnNowFavorite.text = "♥"
            btnNowFavorite.setTextColor(Color.parseColor("#1ED760"))
        } else {
            btnNowFavorite.text = "♡"
            btnNowFavorite.setTextColor(Color.parseColor("#9CA3AF"))
        }
    }

    private fun updateFilterPillStyling() {
        if (!showFavoritesOnly) {
            btnFilterAll.background = createCardDrawable("#1A2621", "#1ED760", 10f)
            btnFilterAll.setTextColor(Color.parseColor("#1ED760"))
            btnFilterAll.setTypeface(null, Typeface.BOLD)

            btnFilterFavorites.background = createCardDrawable("#15171C", "#242832", 10f)
            btnFilterFavorites.setTextColor(Color.parseColor("#9CA3AF"))
            btnFilterFavorites.setTypeface(null, Typeface.NORMAL)
        } else {
            btnFilterAll.background = createCardDrawable("#15171C", "#242832", 10f)
            btnFilterAll.setTextColor(Color.parseColor("#9CA3AF"))
            btnFilterAll.setTypeface(null, Typeface.NORMAL)

            btnFilterFavorites.background = createCardDrawable("#1A2621", "#1ED760", 10f)
            btnFilterFavorites.setTextColor(Color.parseColor("#1ED760"))
            btnFilterFavorites.setTypeface(null, Typeface.BOLD)
        }
    }

    private fun updateFilterTabCounts() {
        val favCount = allSongs.count { isFavorite(it) }
        btnFilterAll.text = "Tümü (${allSongs.size})"
        btnFilterFavorites.text = "♥ Favoriler ($favCount)"
    }

    private fun switchTab(showPlayer: Boolean) {
        isPlayerTabActive = showPlayer
        if (showPlayer) {
            pageDownloader.visibility = View.GONE
            pagePlayer.visibility = View.VISIBLE
            miniPlayerBar.visibility = View.GONE

            tvTabDownloaderIcon.setTextColor(Color.parseColor("#9CA3AF"))
            tvTabDownloaderText.setTextColor(Color.parseColor("#9CA3AF"))
            tvTabDownloaderText.setTypeface(null, Typeface.NORMAL)

            tvTabPlayerIcon.setTextColor(Color.parseColor("#1ED760"))
            tvTabPlayerText.setTextColor(Color.parseColor("#1ED760"))
            tvTabPlayerText.setTypeface(null, Typeface.BOLD)

            requestNeededPermissions()
            loadSongsFromSelectedFolder()
            syncPlayerUiFromService()
        } else {
            pagePlayer.visibility = View.GONE
            pageDownloader.visibility = View.VISIBLE

            tvTabPlayerIcon.setTextColor(Color.parseColor("#9CA3AF"))
            tvTabPlayerText.setTextColor(Color.parseColor("#9CA3AF"))
            tvTabPlayerText.setTypeface(null, Typeface.NORMAL)

            tvTabDownloaderIcon.setTextColor(Color.parseColor("#1ED760"))
            tvTabDownloaderText.setTextColor(Color.parseColor("#1ED760"))
            tvTabDownloaderText.setTypeface(null, Typeface.BOLD)

            updateMiniPlayerVisibility()
        }
    }

    private fun requestNeededPermissions() {
        val needed = mutableListOf<String>()
        val audioPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(this, audioPerm) != PackageManager.PERMISSION_GRANTED) {
            needed.add(audioPerm)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (needed.isNotEmpty()) {
            permissionsLauncher.launch(needed.toTypedArray())
        }
    }

    private fun loadSongsFromSelectedFolder() {
        val savedUriStr = getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .getString("folder_uri", null)

        thread {
            val loadedList = mutableListOf<SongItem>()
            var folderTitle = "BenimMuziklerim"

            if (!savedUriStr.isNullOrEmpty()) {
                val treeUri = Uri.parse(savedUriStr)
                try {
                    val docId = DocumentsContract.getTreeDocumentId(treeUri)
                    folderTitle = docId.substringAfterLast('/').substringAfterLast(':')
                    val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
                    contentResolver.query(
                        childrenUri,
                        arrayOf(
                            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                            DocumentsContract.Document.COLUMN_MIME_TYPE
                        ),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        while (cursor.moveToNext()) {
                            val childId = cursor.getString(idIdx)
                            val name = cursor.getString(nameIdx) ?: continue
                            if (isAudioFileName(name)) {
                                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                                loadedList.add(extractSongMetadata(fileUri, name))
                            }
                        }
                    }
                } catch (_: Exception) {
                    getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
                        .edit().remove("folder_uri").apply()
                }
            }

            if (loadedList.isEmpty() && savedUriStr.isNullOrEmpty()) {
                val defaultDir = DuplicateTracker.getDownloadDir()
                folderTitle = defaultDir.name
                if (defaultDir.exists() && defaultDir.isDirectory) {
                    defaultDir.listFiles()
                        ?.filter { it.isFile && isAudioFileName(it.name) }
                        ?.sortedByDescending { it.lastModified() }
                        ?.forEach { file ->
                            loadedList.add(extractSongMetadata(Uri.fromFile(file), file.name))
                        }
                }
            }

            runOnUiThread {
                tvFolderName.text = "📁 $folderTitle"
                allSongs.clear()
                allSongs.addAll(loadedList)
                updateFilterTabCounts()
                updateNowFavoriteIcon()
                filterAndRenderSongs(etSearchSong.text?.toString().orEmpty())
            }
        }
    }

    private fun isAudioFileName(name: String): Boolean {
        val lower = name.lowercase(Locale.ROOT)
        return lower.endsWith(".mp3") ||
            lower.endsWith(".m4a") ||
            lower.endsWith(".wav") ||
            lower.endsWith(".ogg") ||
            lower.endsWith(".flac") ||
            lower.endsWith(".aac")
    }

    private fun extractSongMetadata(uri: Uri, fileName: String): SongItem {
        val cleanName = fileName.substringBeforeLast('.')
        var title = cleanName
        var artist = "Bilinmeyen Sanatçı"
        var durationMs = 0L
        var cover: Bitmap? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?.let { title = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?.let { artist = it }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.let { durationMs = it }
            retriever.embeddedPicture?.let { bytes ->
                cover = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            }
        } catch (_: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        val stableKey = fileName.lowercase(Locale.ROOT)
        return SongItem(stableKey, title, artist, durationMs, uri, cover)
    }

    private fun filterAndRenderSongs(query: String, updateServiceList: Boolean = true) {
        val q = query.trim().lowercase(Locale.ROOT)
        val baseList = if (showFavoritesOnly) {
            allSongs.filter { isFavorite(it) }
        } else {
            allSongs
        }

        filteredSongs.clear()
        if (q.isEmpty()) {
            filteredSongs.addAll(baseList)
        } else {
            filteredSongs.addAll(
                baseList.filter {
                    it.title.lowercase(Locale.ROOT).contains(q) ||
                        it.artist.lowercase(Locale.ROOT).contains(q)
                }
            )
        }

        if (updateServiceList) {
            MusicPlayerState.activePlaylist = filteredSongs.toList()
        }

        tvSongCount.text = "${filteredSongs.size} Şarkı"
        songListContainer.removeAllViews()

        if (filteredSongs.isEmpty()) {
            tvEmptySongs.text = if (showFavoritesOnly) {
                "Henüz favori şarkınız yok.\nŞarkıların yanındaki ♡ simgesine dokunarak favorilere ekleyebilirsiniz."
            } else {
                "Bu klasörde henüz müzik bulunamadı.\nÜstten 'Klasör Seç' ile müzik klasörünüzü seçebilirsiniz."
            }
            tvEmptySongs.visibility = View.VISIBLE
            songListContainer.addView(tvEmptySongs)
            return
        }

        tvEmptySongs.visibility = View.GONE
        val currentKey = MusicPlayerState.currentSong?.key

        filteredSongs.forEachIndexed { index, song ->
            val isPlayingThis = currentKey == song.key
            val isFav = isFavorite(song)

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f).toInt(), dp(10f).toInt(), dp(8f).toInt(), dp(10f).toInt())
                background = if (isPlayingThis) {
                    createCardDrawable("#1A2621", "#1ED760", 12f)
                } else {
                    createCardDrawable("#13151A", "#1C2028", 12f)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(7f).toInt()
                }
                setOnClickListener { playSong(song) }
            }

            val tvIndex = TextView(this).apply {
                text = if (isPlayingThis) "▶" else "${index + 1}"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(
                    if (isPlayingThis) Color.parseColor("#1ED760") else Color.parseColor("#6B7280")
                )
                layoutParams = LinearLayout.LayoutParams(dp(26f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }

            val infoCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(8f).toInt()
                    marginEnd = dp(8f).toInt()
                }
            }

            val tvTitle = TextView(this).apply {
                text = song.title
                textSize = 14f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTypeface(null, if (isPlayingThis) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(
                    if (isPlayingThis) Color.parseColor("#1ED760") else Color.parseColor("#F5F6F8")
                )
            }

            val tvSub = TextView(this).apply {
                text = song.artist
                textSize = 12f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setTextColor(Color.parseColor("#9CA3AF"))
            }

            val tvDur = TextView(this).apply {
                text = if (song.durationMs > 0) formatDuration(song.durationMs) else "--:--"
                textSize = 11f
                setTextColor(Color.parseColor("#9CA3AF"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(4f).toInt()
                }
            }

            val tvFav = TextView(this).apply {
                text = if (isFav) "♥" else "♡"
                textSize = 19f
                gravity = Gravity.CENTER
                setTextColor(
                    if (isFav) Color.parseColor("#1ED760") else Color.parseColor("#6B7280")
                )
                layoutParams = LinearLayout.LayoutParams(dp(34f).toInt(), dp(34f).toInt())
                setOnClickListener {
                    toggleFavorite(song)
                }
            }

            infoCol.addView(tvTitle)
            infoCol.addView(tvSub)
            row.addView(tvIndex)
            row.addView(infoCol)
            row.addView(tvDur)
            row.addView(tvFav)
            songListContainer.addView(row)
        }
    }

    private fun playSong(song: SongItem) {
        MusicPlayerState.activePlaylist = filteredSongs.toList()
        MusicPlayerState.pendingSongToPlay = song
        val intent = Intent(this, MusicPlaybackService::class.java).apply {
            action = MusicPlaybackService.ACTION_PLAY_SONG
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun togglePlayPause() {
        if (MusicPlayerState.currentSong == null) {
            if (filteredSongs.isNotEmpty()) {
                playSong(filteredSongs[0])
            } else {
                Toast.makeText(this, "Çalınacak şarkı bulunamadı.", Toast.LENGTH_SHORT).show()
            }
            return
        }
        val intent = Intent(this, MusicPlaybackService::class.java).apply {
            action = MusicPlaybackService.ACTION_TOGGLE_PLAY_PAUSE
        }
        if (MusicPlayerState.isPlaying) {
            startService(intent)
        } else {
            ContextCompat.startForegroundService(this, intent)
        }
    }

    private fun playNextSong() {
        if (filteredSongs.isEmpty() && MusicPlayerState.activePlaylist.isEmpty()) return
        if (filteredSongs.isNotEmpty()) {
            MusicPlayerState.activePlaylist = filteredSongs.toList()
        }
        val intent = Intent(this, MusicPlaybackService::class.java).apply {
            action = MusicPlaybackService.ACTION_NEXT
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun playPreviousSong() {
        if (filteredSongs.isEmpty() && MusicPlayerState.activePlaylist.isEmpty()) return
        if (filteredSongs.isNotEmpty()) {
            MusicPlayerState.activePlaylist = filteredSongs.toList()
        }
        val intent = Intent(this, MusicPlaybackService::class.java).apply {
            action = MusicPlaybackService.ACTION_PREV
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun updatePlayPauseButtons(isPlaying: Boolean) {
        btnPlayPause.text = if (isPlaying) "⏸" else "▶"
        btnMiniPlayPause.text = if (isPlaying) "⏸" else "▶"
    }

    private fun updateMiniPlayerVisibility() {
        miniPlayerBar.visibility =
            if (!isPlayerTabActive && MusicPlayerState.currentSong != null) View.VISIBLE else View.GONE
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }

    private fun createCardDrawable(fillHex: String, strokeHex: String, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(Color.parseColor(fillHex))
            cornerRadius = dp(radiusDp)
            setStroke(dp(1f).toInt(), Color.parseColor(strokeHex))
        }
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onDestroy() {
        handler.removeCallbacks(seekUpdateRunnable)
        // Müzik arka planda çalmaya devam edebilmesi için MusicPlaybackService burada kapatılmaz
        super.onDestroy()
    }
}

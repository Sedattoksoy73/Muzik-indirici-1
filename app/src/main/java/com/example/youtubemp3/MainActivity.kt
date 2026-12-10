package com.example.youtubemp3

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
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
import androidx.core.content.ContextCompat
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    data class SongItem(
        val title: String,
        val artist: String,
        val durationMs: Long,
        val uri: Uri,
        val coverArt: Bitmap?
    )

    // İndirici Bileşenleri
    private lateinit var pageDownloader: LinearLayout
    private lateinit var etUrl: EditText
    private lateinit var btnDownload: Button
    private lateinit var btnCancel: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var btnUpdate: Button
    private lateinit var tvLog: TextView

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
    private lateinit var seekBar: SeekBar
    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var btnShuffle: TextView
    private lateinit var btnPrev: TextView
    private lateinit var btnPlayPause: TextView
    private lateinit var btnNext: TextView
    private lateinit var btnRepeat: TextView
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
    private val processId = "yt_mp3_download_task"
    private var isEngineReady = false
    private var isPlayerTabActive = false

    private var mediaPlayer: MediaPlayer? = null
    private val allSongs = mutableListOf<SongItem>()
    private val filteredSongs = mutableListOf<SongItem>()
    private var currentSong: SongItem? = null
    private var isShuffleOn = false
    private var repeatMode = 0 // 0: Kapalı, 1: Tüm Liste, 2: Tek Şarkı
    private var isUserSeeking = false

    private val handler = Handler(Looper.getMainLooper())
    private val seekUpdateRunnable = object : Runnable {
        override fun run() {
            val mp = mediaPlayer
            if (mp != null && mp.isPlaying && !isUserSeeking) {
                val pos = mp.currentPosition
                seekBar.progress = pos
                tvCurrentTime.text = formatDuration(pos.toLong())
            }
            handler.postDelayed(this, 500)
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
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

        bindViews()
        applyPremiumStyling()
        setupDownloader()
        setupPlayerControls()
        requestAudioPermissionIfNeeded()
        loadSongsFromSelectedFolder()

        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText ->
                etUrl.setText(sharedText.trim())
            }
        }
    }

    private fun bindViews() {
        pageDownloader = findViewById(R.id.pageDownloader)
        etUrl = findViewById(R.id.etUrl)
        btnDownload = findViewById(R.id.btnDownload)
        btnCancel = findViewById(R.id.btnCancel)
        progressBar = findViewById(R.id.progressBar)
        btnUpdate = findViewById(R.id.btnUpdate)
        tvLog = findViewById(R.id.tvLog)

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
        seekBar = findViewById(R.id.seekBar)
        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvTotalTime = findViewById(R.id.tvTotalTime)
        btnShuffle = findViewById(R.id.btnShuffle)
        btnPrev = findViewById(R.id.btnPrev)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNext = findViewById(R.id.btnNext)
        btnRepeat = findViewById(R.id.btnRepeat)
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
    }

    private fun setupDownloader() {
        thread {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                try {
                    FFmpeg.getInstance().init(applicationContext)
                } catch (_: Throwable) {
                }
                isEngineReady = true
                appendLog("Motor hazır. Bağlantı yapıştırıp indirebilirsiniz.")
            } catch (e: Exception) {
                appendLog("Başlatma hatası: ${e.message}")
            }
        }

        btnDownload.setOnClickListener {
            if (!isEngineReady) {
                Toast.makeText(this, "Motor hazırlanıyor, lütfen birkaç saniye bekleyin...", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            var rawUrl = etUrl.text.toString().trim().trim('\'', '"', ' ')
            if (rawUrl.isEmpty()) {
                Toast.makeText(this, "Lütfen bir YouTube bağlantısı yapıştırın.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (rawUrl.startsWith("playlist?")) {
                rawUrl = "https://music.youtube.com/$rawUrl"
            } else if (rawUrl.startsWith("watch?")) {
                rawUrl = "https://www.youtube.com/$rawUrl"
            }
            startDownload(rawUrl)
        }

        btnCancel.setOnClickListener {
            YoutubeDL.getInstance().destroyProcessById(processId)
            appendLog("İndirme iptal edildi.")
            progressBar.progress = 0
        }

        btnUpdate.setOnClickListener {
            appendLog("yt-dlp güncelleniyor, lütfen bekleyin...")
            thread {
                try {
                    val status = YoutubeDL.getInstance().updateYoutubeDL(applicationContext)
                    appendLog("Güncelleme sonucu: $status")
                } catch (e: Exception) {
                    appendLog("Güncelleme hatası: ${e.message}")
                }
            }
        }
    }

    private fun startDownload(url: String) {
        val downloadDir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "BenimMuziklerim"
        )
        if (!downloadDir.exists()) downloadDir.mkdirs()

        progressBar.progress = 0
        appendLog("Bağlantı çözümleniyor:\n$url")

        thread {
            try {
                val request = YoutubeDLRequest(url).apply {
                    addOption("-o", "${downloadDir.absolutePath}/%(title)s.%(ext)s")
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                    addOption("--embed-thumbnail")
                    addOption("--add-metadata")
                    addOption("--yes-playlist")
                    addOption("--ignore-errors")
                    addOption("--no-check-certificates")
                }

                YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
                    runOnUiThread {
                        if (progress >= 0f) {
                            progressBar.progress = progress.toInt()
                        }
                        if (!line.isNullOrBlank()) {
                            tvLog.text = line
                        }
                    }
                }

                runOnUiThread {
                    progressBar.progress = 100
                    tvLog.text = "Tamamlandı!\nKonum: Download/BenimMuziklerim"
                    loadSongsFromSelectedFolder()
                }
            } catch (e: Exception) {
                appendLog("Hata: ${e.message}")
            }
        }
    }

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

        btnPlayPause.setOnClickListener { togglePlayPause() }
        btnNext.setOnClickListener { playNextSong() }
        btnPrev.setOnClickListener { playPreviousSong() }

        btnShuffle.setOnClickListener {
            isShuffleOn = !isShuffleOn
            btnShuffle.setTextColor(
                if (isShuffleOn) Color.parseColor("#1ED760") else Color.parseColor("#9CA3AF")
            )
            Toast.makeText(
                this,
                if (isShuffleOn) "Karışık çalma açık" else "Karışık çalma kapalı",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnRepeat.setOnClickListener {
            repeatMode = (repeatMode + 1) % 3
            when (repeatMode) {
                0 -> {
                    btnRepeat.text = "🔁"
                    btnRepeat.setTextColor(Color.parseColor("#9CA3AF"))
                    Toast.makeText(this, "Tekrar kapalı", Toast.LENGTH_SHORT).show()
                }
                1 -> {
                    btnRepeat.text = "🔁"
                    btnRepeat.setTextColor(Color.parseColor("#1ED760"))
                    Toast.makeText(this, "Tüm listeyi tekrarla", Toast.LENGTH_SHORT).show()
                }
                2 -> {
                    btnRepeat.text = "🔂"
                    btnRepeat.setTextColor(Color.parseColor("#1ED760"))
                    Toast.makeText(this, "Tek şarkıyı tekrarla", Toast.LENGTH_SHORT).show()
                }
            }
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
                mediaPlayer?.seekTo(sb?.progress ?: 0)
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

            requestAudioPermissionIfNeeded()
            loadSongsFromSelectedFolder()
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

    private fun requestAudioPermissionIfNeeded() {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(this, perm) != PackageManager.PERMISSION_GRANTED) {
            permissionLauncher.launch(perm)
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
                val defaultDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "BenimMuziklerim"
                )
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

        return SongItem(title, artist, durationMs, uri, cover)
    }

    private fun filterAndRenderSongs(query: String) {
        val q = query.trim().lowercase(Locale.ROOT)
        filteredSongs.clear()
        if (q.isEmpty()) {
            filteredSongs.addAll(allSongs)
        } else {
            filteredSongs.addAll(
                allSongs.filter {
                    it.title.lowercase(Locale.ROOT).contains(q) ||
                        it.artist.lowercase(Locale.ROOT).contains(q)
                }
            )
        }

        tvSongCount.text = "${filteredSongs.size} Şarkı"
        songListContainer.removeAllViews()

        if (filteredSongs.isEmpty()) {
            tvEmptySongs.visibility = View.VISIBLE
            songListContainer.addView(tvEmptySongs)
            return
        }

        tvEmptySongs.visibility = View.GONE
        filteredSongs.forEachIndexed { index, song ->
            val isPlayingThis = currentSong?.uri == song.uri
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f).toInt(), dp(11f).toInt(), dp(12f).toInt(), dp(11f).toInt())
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
                layoutParams = LinearLayout.LayoutParams(dp(28f).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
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
                textSize = 12f
                setTextColor(Color.parseColor("#9CA3AF"))
            }

            infoCol.addView(tvTitle)
            infoCol.addView(tvSub)
            row.addView(tvIndex)
            row.addView(infoCol)
            row.addView(tvDur)
            songListContainer.addView(row)
        }
    }

    private fun playSong(song: SongItem) {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) {
        }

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
            currentSong = song

            tvNowTitle.text = song.title
            tvNowArtist.text = song.artist
            tvMiniTitle.text = song.title
            tvMiniArtist.text = song.artist

            val posIndex = filteredSongs.indexOfFirst { it.uri == song.uri }
            tvTrackIndex.text = if (posIndex >= 0) "${posIndex + 1} / ${filteredSongs.size}" else ""

            if (song.coverArt != null) {
                ivAlbumArt.setImageBitmap(song.coverArt)
                ivAlbumArt.visibility = View.VISIBLE
                tvDefaultArtIcon.visibility = View.GONE
            } else {
                ivAlbumArt.visibility = View.GONE
                tvDefaultArtIcon.visibility = View.VISIBLE
            }

            val total = mp.duration
            seekBar.max = total
            seekBar.progress = 0
            tvCurrentTime.text = "00:00"
            tvTotalTime.text = formatDuration(total.toLong())

            updatePlayPauseButtons(isPlaying = true)
            updateMiniPlayerVisibility()
            filterAndRenderSongs(etSearchSong.text?.toString().orEmpty())

            handler.removeCallbacks(seekUpdateRunnable)
            handler.post(seekUpdateRunnable)
        } catch (e: Exception) {
            Toast.makeText(this, "Şarkı açılamadı: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePlayPause() {
        val mp = mediaPlayer
        if (mp == null) {
            if (filteredSongs.isNotEmpty()) {
                playSong(filteredSongs[0])
            } else {
                Toast.makeText(this, "Çalınacak şarkı bulunamadı.", Toast.LENGTH_SHORT).show()
            }
            return
        }

        if (mp.isPlaying) {
            mp.pause()
            updatePlayPauseButtons(isPlaying = false)
        } else {
            mp.start()
            updatePlayPauseButtons(isPlaying = true)
            handler.post(seekUpdateRunnable)
        }
    }

    private fun playNextSong() {
        if (filteredSongs.isEmpty()) return
        val currentIdx = filteredSongs.indexOfFirst { it.uri == currentSong?.uri }
        val nextIdx = if (isShuffleOn && filteredSongs.size > 1) {
            var r = Random.nextInt(filteredSongs.size)
            while (r == currentIdx) r = Random.nextInt(filteredSongs.size)
            r
        } else {
            if (currentIdx + 1 < filteredSongs.size) currentIdx + 1 else 0
        }
        playSong(filteredSongs[nextIdx])
    }

    private fun playPreviousSong() {
        if (filteredSongs.isEmpty()) return
        val mp = mediaPlayer
        if (mp != null && mp.currentPosition > 3000) {
            mp.seekTo(0)
            return
        }
        val currentIdx = filteredSongs.indexOfFirst { it.uri == currentSong?.uri }
        val prevIdx = if (currentIdx - 1 >= 0) currentIdx - 1 else filteredSongs.size - 1
        playSong(filteredSongs[prevIdx])
    }

    private fun onSongCompleted() {
        if (filteredSongs.isEmpty()) return
        val currentIdx = filteredSongs.indexOfFirst { it.uri == currentSong?.uri }

        when {
            repeatMode == 2 && currentSong != null -> playSong(currentSong!!)
            isShuffleOn -> playNextSong()
            currentIdx + 1 < filteredSongs.size -> playSong(filteredSongs[currentIdx + 1])
            repeatMode == 1 -> playSong(filteredSongs[0])
            else -> {
                updatePlayPauseButtons(isPlaying = false)
                seekBar.progress = 0
                tvCurrentTime.text = "00:00"
            }
        }
    }

    private fun updatePlayPauseButtons(isPlaying: Boolean) {
        btnPlayPause.text = if (isPlaying) "⏸" else "▶"
        btnMiniPlayPause.text = if (isPlaying) "⏸" else "▶"
    }

    private fun updateMiniPlayerVisibility() {
        miniPlayerBar.visibility =
            if (!isPlayerTabActive && currentSong != null) View.VISIBLE else View.GONE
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

    private fun appendLog(message: String) {
        runOnUiThread {
            tvLog.text = message
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(seekUpdateRunnable)
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
        super.onDestroy()
    }
}

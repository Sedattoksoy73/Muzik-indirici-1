package com.example.youtubemp3

import android.content.Intent
import android.os.Bundle
import android.os.Environment
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : AppCompatActivity() {

    private lateinit var etUrl: EditText
    private lateinit var btnDownload: Button
    private lateinit var btnCancel: Button
    private lateinit var btnUpdate: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var tvStatus: TextView

    private var downloadJob: Job? = null
    private val processId = "yt_mp3_download_process"
    private var isEngineReady = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        etUrl = findViewById(R.id.etUrl)
        btnDownload = findViewById(R.id.btnDownload)
        btnCancel = findViewById(R.id.btnCancel)
        btnUpdate = findViewById(R.id.btnUpdate)
        progressBar = findViewById(R.id.progressBar)
        tvStatus = findViewById(R.id.tvStatus)

        initEngine()
        handleIncomingIntent(intent)

        btnDownload.setOnClickListener {
            val url = etUrl.text.toString().trim()
            if (!isEngineReady) {
                tvStatus.text = "İndirme motoru henüz hazırlanıyor, lütfen birkaç saniye bekleyin..."
                return@setOnClickListener
            }
            if (url.isNotEmpty()) {
                startDownload(url)
            } else {
                tvStatus.text = "Lütfen geçerli bir YouTube veya YouTube Music linki girin."
            }
        }

        btnCancel.setOnClickListener {
            cancelDownload()
        }

        btnUpdate.setOnClickListener {
            updateYoutubeDL()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
            val extractedUrl = extractUrl(sharedText)
            if (extractedUrl != null) {
                etUrl.setText(extractedUrl)
                tvStatus.text = "Paylaşılan link alındı:\n$extractedUrl\n\nİndirmek için 'MP3 İndir' butonuna basın."
            }
        }
    }

    private fun extractUrl(text: String): String? {
        val regex = Regex("(https?://\\S+)")
        return regex.find(text)?.value
    }

    private fun initEngine() {
        btnDownload.isEnabled = false
        tvStatus.text = "yt-dlp ve FFmpeg başlatılıyor..."

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                YoutubeDL.getInstance().init(applicationContext)
                FFmpeg.getInstance().init(applicationContext)
                isEngineReady = true
                withContext(Dispatchers.Main) {
                    btnDownload.isEnabled = true
                    if (etUrl.text.isNullOrEmpty()) {
                        tvStatus.text = "Hazır. Link yapıştırın veya YouTube Music'ten Paylaş ile gönderin."
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvStatus.text = "Motor başlatma hatası: ${e.message}"
                }
            }
        }
    }

    private fun startDownload(url: String) {
        btnDownload.isEnabled = false
        btnCancel.isEnabled = true
        btnUpdate.isEnabled = false
        progressBar.progress = 0
        tvStatus.text = "Bağlantı analiz ediliyor..."

        downloadJob = lifecycleScope.launch(Dispatchers.IO) {
            try {
                val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val outputDir = File(downloadDir, "BenimMuziklerim")
                if (!outputDir.exists()) outputDir.mkdirs()

                val request = YoutubeDLRequest(url).apply {
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "0")
                    addOption("--yes-playlist")
                    addOption("--ignore-errors")
                    addOption("--embed-thumbnail")
                    addOption("--add-metadata")
                    addOption("-o", "${outputDir.absolutePath}/%(playlist_title|Tekli)s/%(title)s.%(ext)s")
                }

                YoutubeDL.getInstance().execute(request, processId) { progress, _, line ->
                    runOnUiThread {
                        if (progress >= 0) {
                            progressBar.progress = progress.toInt()
                            tvStatus.text = "İndiriliyor: %${progress.toInt()}\n\n$line"
                        } else {
                            tvStatus.text = "İşleniyor...\n\n$line"
                        }
                    }
                }

                withContext(Dispatchers.Main) {
                    progressBar.progress = 100
                    tvStatus.text = "Tamamlandı!\nKonum: Download/BenimMuziklerim"
                    resetButtons()
                }
            } catch (e: CancellationException) {
                withContext(Dispatchers.Main) {
                    tvStatus.text = "İndirme iptal edildi."
                    progressBar.progress = 0
                    resetButtons()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvStatus.text = "Hata veya iptal: ${e.message}"
                    resetButtons()
                }
            }
        }
    }

    private fun cancelDownload() {
        YoutubeDL.getInstance().destroyProcessById(processId)
        downloadJob?.cancel()
        tvStatus.text = "İndirme iptal ediliyor..."
        btnCancel.isEnabled = false
    }

    private fun updateYoutubeDL() {
        btnUpdate.isEnabled = false
        btnDownload.isEnabled = false
        tvStatus.text = "yt-dlp güncelleniyor, lütfen bekleyin..."

        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val status = YoutubeDL.getInstance().updateYoutubeDL(applicationContext)
                withContext(Dispatchers.Main) {
                    tvStatus.text = "Güncelleme durumu: $status"
                    btnUpdate.isEnabled = true
                    btnDownload.isEnabled = isEngineReady
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    tvStatus.text = "Güncelleme hatası: ${e.message}"
                    btnUpdate.isEnabled = true
                    btnDownload.isEnabled = isEngineReady
                }
            }
        }
    }

    private fun resetButtons() {
        btnDownload.isEnabled = true
        btnCancel.isEnabled = false
        btnUpdate.isEnabled = true
    }
}

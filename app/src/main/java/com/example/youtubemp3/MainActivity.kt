package com.example.youtubemp3

import android.Manifest
import android.animation.AnimatorSet
import android.animation.ArgbEvaluator
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.app.AlertDialog
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.graphics.drawable.LayerDrawable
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
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.text.Collator
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

object AppColors {
    val BG_PRIMARY = Color.parseColor("#0B0D10")
    val BG_CARD = Color.parseColor("#14181D")
    val BG_ELEVATED = Color.parseColor("#1A2027")
    val BORDER_SUBTLE = Color.parseColor("#1F252C")
    val BORDER_ELEVATED = Color.parseColor("#2A323C")
    val ACCENT_GREEN = Color.parseColor("#1ED760")
    val ACCENT_GREEN_SOFT = Color.parseColor("#141ED760") // rgba(30,215,96,0.08)
    val ACCENT_GREEN_PILL = Color.parseColor("#221ED760") // rgba(30,215,96,0.13)
    val ACCENT_GREEN_BORDER = Color.parseColor("#401ED760")
    val TEXT_PRIMARY = Color.parseColor("#F2F4F7")
    val TEXT_SECONDARY = Color.parseColor("#8B94A0")
    val TEXT_DISABLED = Color.parseColor("#4A525C")
    val STATUS_ERROR = Color.parseColor("#F0616D")
    val STATUS_ERROR_BG = Color.parseColor("#1AF0616D")
    val STATUS_ERROR_BORDER = Color.parseColor("#3AF0616D")
    val STATUS_WARNING = Color.parseColor("#E8B04B")
    val STATUS_WARNING_BG = Color.parseColor("#1AE8B04B")
    val STATUS_WARNING_BORDER = Color.parseColor("#3AE8B04B")
}

object AppTypography {
    @Volatile
    var regular: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)

    @Volatile
    var medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)

    @Volatile
    var semiBold: Typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)

    @Volatile
    var bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)

    @Volatile
    private var loadedCustom = false

    @Volatile
    private var fetchStarted = false

    private val fontUrls = listOf(
        "https://raw.githubusercontent.com/google/fonts/main/ofl/plusjakartasans/PlusJakartaSans%5Bwght%5D.ttf",
        "https://cdn.jsdelivr.net/gh/google/fonts@main/ofl/plusjakartasans/PlusJakartaSans%5Bwght%5D.ttf",
        "https://raw.githubusercontent.com/google/fonts/main/ofl/manrope/Manrope%5Bwght%5D.ttf"
    )

    fun init(context: Context, onReady: () -> Unit) {
        if (loadedCustom) {
            onReady()
            return
        }
        val fontDir = File(context.filesDir, "fonts")
        val cachedFile = File(fontDir, "PlusJakartaSans.ttf")
        if (cachedFile.exists() && cachedFile.length() > 25_000L) {
            if (loadFromFile(cachedFile)) {
                onReady()
                return
            }
        }
        if (fetchStarted) return
        fetchStarted = true

        thread {
            try {
                if (!fontDir.exists()) fontDir.mkdirs()
                val tmpFile = File(fontDir, "PlusJakartaSans.ttf.tmp")
                var downloaded = false
                for (urlStr in fontUrls) {
                    var conn: HttpURLConnection? = null
                    try {
                        conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                            connectTimeout = 8000
                            readTimeout = 12000
                            instanceFollowRedirects = true
                            requestMethod = "GET"
                        }
                        if (conn.responseCode == 200) {
                            conn.inputStream.use { input ->
                                FileOutputStream(tmpFile).use { output ->
                                    input.copyTo(output)
                                }
                            }
                            if (tmpFile.length() > 25_000L) {
                                if (cachedFile.exists()) cachedFile.delete()
                                tmpFile.renameTo(cachedFile)
                                downloaded = true
                                break
                            }
                        }
                    } catch (_: Exception) {
                    } finally {
                        try {
                            conn?.disconnect()
                        } catch (_: Exception) {
                        }
                    }
                }
                if (downloaded && loadFromFile(cachedFile)) {
                    Handler(Looper.getMainLooper()).post { onReady() }
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun loadFromFile(file: File): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                regular = Typeface.Builder(file).setFontVariationSettings("'wght' 400").build()
                medium = Typeface.Builder(file).setFontVariationSettings("'wght' 500").build()
                semiBold = Typeface.Builder(file).setFontVariationSettings("'wght' 600").build()
                bold = Typeface.Builder(file).setFontVariationSettings("'wght' 700").build()
            } else {
                val base = Typeface.createFromFile(file)
                regular = base
                medium = base
                semiBold = Typeface.create(base, Typeface.BOLD)
                bold = Typeface.create(base, Typeface.BOLD)
            }
            loadedCustom = true
            true
        } catch (_: Exception) {
            false
        }
    }

    fun applyWeight(tv: TextView, weight: Int) {
        tv.typeface = when {
            weight >= 700 -> bold
            weight >= 600 -> semiBold
            weight >= 500 -> medium
            else -> regular
        }
    }

    fun applyTabular(vararg views: TextView) {
        views.forEach { it.fontFeatureSettings = "tnum" }
    }
}

enum class LucideIcon {
    PLAY,
    PAUSE,
    SKIP_BACK,
    SKIP_FORWARD,
    SHUFFLE,
    REPEAT,
    REPEAT_ONE,
    HEART_OUTLINE,
    HEART_FILLED,
    MUSIC,
    DOWNLOAD,
    MORE_HORIZONTAL,
    SEARCH,
    FOLDER,
    REFRESH,
    SORT,
    CLOCK,
    CHECK_CIRCLE,
    SKIP_ITEM,
    ALERT_CIRCLE,
    X,
    CHEVRON_DOWN,
    SLIDERS,
    TRASH,
    ROTATE_CCW,
    CLOUD_DOWNLOAD,
    ARROW_LEFT,
    LIST_PLUS
}

class LucideDrawable(
    private val icon: LucideIcon,
    private val color: Int,
    private val strokeDp: Float = 1.9f
) : Drawable() {

    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        this.color = this@LucideDrawable.color
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        this.color = this@LucideDrawable.color
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        val size = min(b.width(), b.height()).toFloat()
        if (size <= 0f) return
        val scale = size / 24f
        val dx = b.left + (b.width() - size) / 2f
        val dy = b.top + (b.height() - size) / 2f

        canvas.save()
        canvas.translate(dx, dy)
        canvas.scale(scale, scale)
        strokePaint.strokeWidth = strokeDp

        when (icon) {
            LucideIcon.PLAY -> {
                val p = Path().apply {
                    moveTo(7.5f, 4.8f)
                    lineTo(19.5f, 12f)
                    lineTo(7.5f, 19.2f)
                    close()
                }
                canvas.drawPath(p, fillPaint)
                strokePaint.strokeWidth = 1.4f
                canvas.drawPath(p, strokePaint)
            }

            LucideIcon.PAUSE -> {
                canvas.drawRoundRect(RectF(6f, 4.5f, 10.2f, 19.5f), 1.4f, 1.4f, fillPaint)
                canvas.drawRoundRect(RectF(13.8f, 4.5f, 18f, 19.5f), 1.4f, 1.4f, fillPaint)
            }

            LucideIcon.SKIP_BACK -> {
                canvas.drawLine(5f, 5f, 5f, 19f, strokePaint)
                val p = Path().apply {
                    moveTo(19f, 20f)
                    lineTo(9f, 12f)
                    lineTo(19f, 4f)
                    close()
                }
                canvas.drawPath(p, strokePaint)
            }

            LucideIcon.SKIP_FORWARD -> {
                val p = Path().apply {
                    moveTo(5f, 4f)
                    lineTo(15f, 12f)
                    lineTo(5f, 20f)
                    close()
                }
                canvas.drawPath(p, strokePaint)
                canvas.drawLine(19f, 5f, 19f, 19f, strokePaint)
            }

            LucideIcon.SHUFFLE -> {
                val p1 = Path().apply {
                    moveTo(16f, 3f); lineTo(21f, 3f); lineTo(21f, 8f)
                }
                val p2 = Path().apply {
                    moveTo(4f, 20f); lineTo(21f, 3f)
                }
                val p3 = Path().apply {
                    moveTo(21f, 16f); lineTo(21f, 21f); lineTo(16f, 21f)
                }
                val p4 = Path().apply {
                    moveTo(15f, 15f); lineTo(21f, 21f)
                }
                val p5 = Path().apply {
                    moveTo(4f, 4f); lineTo(9f, 9f)
                }
                canvas.drawPath(p1, strokePaint)
                canvas.drawPath(p2, strokePaint)
                canvas.drawPath(p3, strokePaint)
                canvas.drawPath(p4, strokePaint)
                canvas.drawPath(p5, strokePaint)
            }

            LucideIcon.REPEAT, LucideIcon.REPEAT_ONE -> {
                val topArrow = Path().apply {
                    moveTo(17f, 2f); lineTo(21f, 6f); lineTo(17f, 10f)
                }
                val topLoop = Path().apply {
                    moveTo(3f, 11f)
                    lineTo(3f, 10f)
                    quadTo(3f, 6f, 7f, 6f)
                    lineTo(21f, 6f)
                }
                val botArrow = Path().apply {
                    moveTo(7f, 22f); lineTo(3f, 18f); lineTo(7f, 14f)
                }
                val botLoop = Path().apply {
                    moveTo(21f, 13f)
                    lineTo(21f, 14f)
                    quadTo(21f, 18f, 17f, 18f)
                    lineTo(3f, 18f)
                }
                canvas.drawPath(topArrow, strokePaint)
                canvas.drawPath(topLoop, strokePaint)
                canvas.drawPath(botArrow, strokePaint)
                canvas.drawPath(botLoop, strokePaint)
                if (icon == LucideIcon.REPEAT_ONE) {
                    val onePath = Path().apply {
                        moveTo(11f, 10.6f)
                        lineTo(12.3f, 9.5f)
                        lineTo(12.3f, 14.5f)
                    }
                    strokePaint.strokeWidth = 1.7f
                    canvas.drawPath(onePath, strokePaint)
                }
            }

            LucideIcon.HEART_OUTLINE, LucideIcon.HEART_FILLED -> {
                val p = Path().apply {
                    moveTo(12f, 20.5f)
                    cubicTo(12f, 20.5f, 3.5f, 15.2f, 3.5f, 9.2f)
                    cubicTo(3.5f, 6.2f, 5.8f, 4f, 8.6f, 4f)
                    cubicTo(10.3f, 4f, 11.4f, 4.9f, 12f, 6f)
                    cubicTo(12.6f, 4.9f, 13.7f, 4f, 15.4f, 4f)
                    cubicTo(18.2f, 4f, 20.5f, 6.2f, 20.5f, 9.2f)
                    cubicTo(20.5f, 15.2f, 12f, 20.5f, 12f, 20.5f)
                    close()
                }
                if (icon == LucideIcon.HEART_FILLED) {
                    canvas.drawPath(p, fillPaint)
                }
                canvas.drawPath(p, strokePaint)
            }

            LucideIcon.MUSIC -> {
                val p = Path().apply {
                    moveTo(9f, 18f)
                    lineTo(9f, 5.5f)
                    lineTo(20f, 3.5f)
                    lineTo(20f, 16f)
                }
                canvas.drawPath(p, strokePaint)
                canvas.drawCircle(6.5f, 18f, 2.5f, strokePaint)
                canvas.drawCircle(17.5f, 16f, 2.5f, strokePaint)
            }

            LucideIcon.DOWNLOAD -> {
                canvas.drawLine(12f, 3f, 12f, 15f, strokePaint)
                val arrow = Path().apply {
                    moveTo(7f, 10.5f); lineTo(12f, 15.5f); lineTo(17f, 10.5f)
                }
                val tray = Path().apply {
                    moveTo(20f, 15.5f)
                    lineTo(20f, 18.5f)
                    quadTo(20f, 20.5f, 18f, 20.5f)
                    lineTo(6f, 20.5f)
                    quadTo(4f, 20.5f, 4f, 18.5f)
                    lineTo(4f, 15.5f)
                }
                canvas.drawPath(arrow, strokePaint)
                canvas.drawPath(tray, strokePaint)
            }

            LucideIcon.MORE_HORIZONTAL -> {
                canvas.drawCircle(5.5f, 12f, 1.55f, fillPaint)
                canvas.drawCircle(12f, 12f, 1.55f, fillPaint)
                canvas.drawCircle(18.5f, 12f, 1.55f, fillPaint)
            }

            LucideIcon.SEARCH -> {
                canvas.drawCircle(10.8f, 10.8f, 6.8f, strokePaint)
                canvas.drawLine(16f, 16f, 20.8f, 20.8f, strokePaint)
            }

            LucideIcon.FOLDER -> {
                val p = Path().apply {
                    moveTo(3.5f, 7f)
                    quadTo(3.5f, 5f, 5.5f, 5f)
                    lineTo(9.5f, 5f)
                    lineTo(11.5f, 7.5f)
                    lineTo(18.5f, 7.5f)
                    quadTo(20.5f, 7.5f, 20.5f, 9.5f)
                    lineTo(20.5f, 17.5f)
                    quadTo(20.5f, 19.5f, 18.5f, 19.5f)
                    lineTo(5.5f, 19.5f)
                    quadTo(3.5f, 19.5f, 3.5f, 17.5f)
                    close()
                }
                canvas.drawPath(p, strokePaint)
            }

            LucideIcon.REFRESH -> {
                val arc = RectF(4f, 4f, 20f, 20f)
                canvas.drawArc(arc, -45f, 290f, false, strokePaint)
                val head = Path().apply {
                    moveTo(16.5f, 4.5f)
                    lineTo(20.5f, 4.5f)
                    lineTo(20.5f, 8.5f)
                }
                canvas.drawPath(head, strokePaint)
            }

            LucideIcon.SORT -> {
                canvas.drawLine(7.5f, 4.5f, 7.5f, 19.5f, strokePaint)
                val up = Path().apply { moveTo(4.2f, 7.8f); lineTo(7.5f, 4.5f); lineTo(10.8f, 7.8f) }
                canvas.drawPath(up, strokePaint)
                canvas.drawLine(16.5f, 4.5f, 16.5f, 19.5f, strokePaint)
                val down = Path().apply { moveTo(13.2f, 16.2f); lineTo(16.5f, 19.5f); lineTo(19.8f, 16.2f) }
                canvas.drawPath(down, strokePaint)
            }

            LucideIcon.CLOCK -> {
                canvas.drawCircle(12f, 12f, 8.8f, strokePaint)
                val hands = Path().apply {
                    moveTo(12f, 7.2f); lineTo(12f, 12f); lineTo(15.4f, 13.8f)
                }
                canvas.drawPath(hands, strokePaint)
            }

            LucideIcon.CHECK_CIRCLE -> {
                canvas.drawCircle(12f, 12f, 8.8f, strokePaint)
                val check = Path().apply {
                    moveTo(8.3f, 12.2f); lineTo(10.8f, 14.8f); lineTo(15.8f, 9.6f)
                }
                canvas.drawPath(check, strokePaint)
            }

            LucideIcon.SKIP_ITEM -> {
                val c1 = Path().apply { moveTo(6f, 7.5f); lineTo(11f, 12f); lineTo(6f, 16.5f) }
                val c2 = Path().apply { moveTo(13f, 7.5f); lineTo(18f, 12f); lineTo(13f, 16.5f) }
                canvas.drawPath(c1, strokePaint)
                canvas.drawPath(c2, strokePaint)
            }

            LucideIcon.ALERT_CIRCLE -> {
                canvas.drawCircle(12f, 12f, 8.8f, strokePaint)
                canvas.drawLine(12f, 8f, 12f, 12.5f, strokePaint)
                canvas.drawCircle(12f, 16f, 1.05f, fillPaint)
            }

            LucideIcon.X -> {
                canvas.drawLine(6f, 6f, 18f, 18f, strokePaint)
                canvas.drawLine(18f, 6f, 6f, 18f, strokePaint)
            }

            LucideIcon.CHEVRON_DOWN -> {
                val p = Path().apply { moveTo(6f, 9f); lineTo(12f, 15f); lineTo(18f, 9f) }
                canvas.drawPath(p, strokePaint)
            }

            LucideIcon.SLIDERS -> {
                canvas.drawLine(4f, 7f, 10f, 7f, strokePaint)
                canvas.drawLine(14f, 7f, 20f, 7f, strokePaint)
                canvas.drawCircle(12f, 7f, 2f, strokePaint)

                canvas.drawLine(4f, 12f, 6f, 12f, strokePaint)
                canvas.drawLine(10f, 12f, 20f, 12f, strokePaint)
                canvas.drawCircle(8f, 12f, 2f, strokePaint)

                canvas.drawLine(4f, 17f, 14f, 17f, strokePaint)
                canvas.drawLine(18f, 17f, 20f, 17f, strokePaint)
                canvas.drawCircle(16f, 17f, 2f, strokePaint)
            }

            LucideIcon.TRASH -> {
                canvas.drawLine(4.5f, 6.5f, 19.5f, 6.5f, strokePaint)
                val body = Path().apply {
                    moveTo(6.5f, 6.5f)
                    lineTo(7.4f, 18.5f)
                    quadTo(7.5f, 20f, 9f, 20f)
                    lineTo(15f, 20f)
                    quadTo(16.5f, 20f, 16.6f, 18.5f)
                    lineTo(17.5f, 6.5f)
                }
                val lid = Path().apply {
                    moveTo(9.5f, 6.5f)
                    lineTo(9.5f, 4.8f)
                    quadTo(9.5f, 3.8f, 10.5f, 3.8f)
                    lineTo(13.5f, 3.8f)
                    quadTo(14.5f, 3.8f, 14.5f, 4.8f)
                    lineTo(14.5f, 6.5f)
                }
                canvas.drawPath(body, strokePaint)
                canvas.drawPath(lid, strokePaint)
            }

            LucideIcon.ROTATE_CCW -> {
                val arc = RectF(4.5f, 4.5f, 19.5f, 19.5f)
                canvas.drawArc(arc, -145f, 295f, false, strokePaint)
                val head = Path().apply {
                    moveTo(4.5f, 9f); lineTo(4.5f, 4.5f); lineTo(9f, 4.5f)
                }
                canvas.drawPath(head, strokePaint)
            }

            LucideIcon.CLOUD_DOWNLOAD -> {
                val cloud = Path().apply {
                    moveTo(7.5f, 17f)
                    lineTo(6.5f, 17f)
                    cubicTo(4f, 17f, 2.5f, 15.2f, 2.5f, 13f)
                    cubicTo(2.5f, 11f, 3.9f, 9.3f, 5.8f, 9f)
                    cubicTo(6.5f, 6.1f, 9.1f, 4.2f, 12.2f, 4.2f)
                    cubicTo(15.6f, 4.2f, 18.4f, 6.8f, 18.6f, 10.1f)
                    cubicTo(20.3f, 10.5f, 21.5f, 12f, 21.5f, 13.7f)
                    cubicTo(21.5f, 15.6f, 20f, 17f, 18f, 17f)
                    lineTo(16.5f, 17f)
                }
                canvas.drawPath(cloud, strokePaint)
                canvas.drawLine(12f, 11.5f, 12f, 20f, strokePaint)
                val arr = Path().apply { moveTo(9.2f, 17.2f); lineTo(12f, 20f); lineTo(14.8f, 17.2f) }
                canvas.drawPath(arr, strokePaint)
            }

            LucideIcon.ARROW_LEFT -> {
                canvas.drawLine(19f, 12f, 5f, 12f, strokePaint)
                val head = Path().apply {
                    moveTo(12f, 19f)
                    lineTo(5f, 12f)
                    lineTo(12f, 5f)
                }
                canvas.drawPath(head, strokePaint)
            }

            LucideIcon.LIST_PLUS -> {
                canvas.drawLine(3.5f, 6f, 16.5f, 6f, strokePaint)
                canvas.drawLine(3.5f, 12f, 12.5f, 12f, strokePaint)
                canvas.drawLine(3.5f, 18f, 10.5f, 18f, strokePaint)
                canvas.drawLine(17.5f, 12.5f, 17.5f, 19.5f, strokePaint)
                canvas.drawLine(14f, 16f, 21f, 16f, strokePaint)
            }
        }
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) {
        strokePaint.alpha = alpha
        fillPaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        strokePaint.colorFilter = colorFilter
        fillPaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

object CoverPalette {
    private val avatarPalette = intArrayOf(
        Color.parseColor("#1D3B32"),
        Color.parseColor("#1F2F46"),
        Color.parseColor("#352847"),
        Color.parseColor("#3E2B2A"),
        Color.parseColor("#2A3B2D"),
        Color.parseColor("#263544"),
        Color.parseColor("#3B3222"),
        Color.parseColor("#2E293D")
    )

    fun avatarColorFor(seed: String): Int {
        val idx = abs(seed.hashCode()) % avatarPalette.size
        return avatarPalette[idx]
    }

    fun extractAmbientTopColor(bitmap: Bitmap?): Int {
        if (bitmap == null || bitmap.isRecycled) return Color.parseColor("#131A17")
        return try {
            val scaled = Bitmap.createScaledBitmap(bitmap, 28, 28, true)
            val pixels = IntArray(28 * 28)
            scaled.getPixels(pixels, 0, 28, 0, 0, 28, 28)
            if (scaled !== bitmap) scaled.recycle()

            val bucketCount = 24
            val bucketWeight = FloatArray(bucketCount)
            val bucketR = FloatArray(bucketCount)
            val bucketG = FloatArray(bucketCount)
            val bucketB = FloatArray(bucketCount)
            val hsv = FloatArray(3)

            var fallbackWeight = 0f
            var fallbackR = 0f
            var fallbackG = 0f
            var fallbackB = 0f

            for (px in pixels) {
                if (Color.alpha(px) < 128) continue
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                Color.colorToHSV(px, hsv)
                val s = hsv[1]
                val v = hsv[2]
                if (v < 0.10f || v > 0.96f) continue

                fallbackR += r
                fallbackG += g
                fallbackB += b
                fallbackWeight += 1f

                if (s < 0.14f) continue
                val bucket = ((hsv[0] / 360f) * bucketCount).toInt().coerceIn(0, bucketCount - 1)
                val weight = (s * 1.4f) * (1f - abs(v - 0.52f))
                bucketWeight[bucket] += weight
                bucketR[bucket] += r * weight
                bucketG[bucket] += g * weight
                bucketB[bucket] += b * weight
            }

            var bestIdx = -1
            var bestW = 0f
            for (i in 0 until bucketCount) {
                if (bucketWeight[i] > bestW) {
                    bestW = bucketWeight[i]
                    bestIdx = i
                }
            }

            val rawColor = when {
                bestIdx >= 0 && bestW > 0.2f -> Color.rgb(
                    (bucketR[bestIdx] / bestW).toInt().coerceIn(0, 255),
                    (bucketG[bestIdx] / bestW).toInt().coerceIn(0, 255),
                    (bucketB[bestIdx] / bestW).toInt().coerceIn(0, 255)
                )
                fallbackWeight > 0f -> Color.rgb(
                    (fallbackR / fallbackWeight).toInt().coerceIn(0, 255),
                    (fallbackG / fallbackWeight).toInt().coerceIn(0, 255),
                    (fallbackB / fallbackWeight).toInt().coerceIn(0, 255)
                )
                else -> Color.parseColor("#16231D")
            }

            // Koyu premium gradyan için doygunluğu ve parlaklığı dengeli bir aralığa çek
            Color.colorToHSV(rawColor, hsv)
            hsv[1] = hsv[1].coerceIn(0.28f, 0.58f)
            hsv[2] = hsv[2].coerceIn(0.20f, 0.34f)
            Color.HSVToColor(hsv)
        } catch (_: Exception) {
            Color.parseColor("#131A17")
        }
    }
}

enum class QueueStatus {
    PENDING,
    DOWNLOADING,
    PAUSED,
    DONE,
    SKIPPED,
    FAILED
}

enum class QueueFilter {
    PENDING,
    DONE,
    FAILED,
    SKIPPED
}

enum class SongSortMode(val label: String) {
    TITLE_ASC("Ad"),
    ARTIST_ASC("Sanatçı"),
    DATE_DESC("Tarih")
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
    val dateAddedMs: Long,
    val uri: Uri,
    val coverThumb: Bitmap?
)

object MusicPlayerState {
    @Volatile
    var activePlaylist: List<SongItem> = emptyList()

    @Volatile
    var pendingSongToPlay: SongItem? = null

    @Volatile
    var currentSong: SongItem? = null

    @Volatile
    var currentHighResCover: Bitmap? = null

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
        if (!MusicPlayerState.isPlaying) {
            stopPlaybackAndService()
        }
        super.onTaskRemoved(rootIntent)
    }

    private fun decodeHighResCover(uri: Uri): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(applicationContext, uri)
            val bytes = retriever.embeddedPicture ?: return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 640 || bounds.outHeight / sample > 640) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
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
            MusicPlayerState.currentHighResCover = decodeHighResCover(song.uri) ?: song.coverThumb
            MusicPlayerState.isPlaying = true
            MusicPlayerState.totalDurationMs = mp.duration

            updateMediaSessionMetadata(song, MusicPlayerState.currentHighResCover, mp.duration.toLong())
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

    private fun updateMediaSessionMetadata(song: SongItem, art: Bitmap?, durationMs: Long) {
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, song.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, song.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, durationMs)
        if (art != null) {
            builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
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
        val art = MusicPlayerState.currentHighResCover ?: song?.coverThumb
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

        if (art != null) {
            builder.setLargeIcon(art)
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
    var activeItemProgress: Int = 0

    @Volatile
    var activeItemIndex: Int = -1

    @Volatile
    var queueRevision: Int = 0

    @Volatile
    var lastLog: String = "Hazır. İndirilenler Download/BenimMuziklerim klasörüne kaydedilir."

    var onUpdate: ((activePct: Int, log: String, revision: Int, songFinished: Boolean) -> Unit)? = null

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

    fun getQueueSnapshotWithIndices(): List<Pair<Int, QueueItem>> {
        return synchronized(queueLock) {
            queue.mapIndexed { idx, item -> idx to item.copy() }
        }
    }

    fun getQueueSnapshot(): List<QueueItem> {
        return synchronized(queueLock) {
            queue.map { it.copy() }
        }
    }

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
        activeItemProgress = 0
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

    fun getOverallProgressTriple(): Triple<Int, Int, Int> {
        // Returns (processedCount, totalCount, progressOutOf1000)
        val stats = getStats()
        val total = stats[0]
        if (total <= 0) return Triple(0, 0, 0)
        val processed = stats[1] + stats[3] + stats[4]
        val partial = if (isDownloading && activeItemIndex >= 0) {
            (activeItemProgress.coerceIn(0, 100) / 100f)
        } else {
            0f
        }
        val ratio = ((processed + partial) / total.toFloat()).coerceIn(0f, 1f)
        return Triple(processed, total, (ratio * 1000f).toInt())
    }

    fun notifyUi(newActiveProgress: Int, message: String, songFinished: Boolean = false) {
        activeItemProgress = newActiveProgress
        lastLog = message
        val rev = queueRevision
        mainHandler.post {
            onUpdate?.invoke(newActiveProgress, message, rev, songFinished)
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
                    DownloadState.activeItemProgress,
                    "İndirme duraklatıldı. Kalan $remaining şarkı kuyrukta bekliyor."
                )
                releaseWakeLock()
                stopForegroundCompat()
                showStatusNotification(
                    "İndirme duraklatıldı",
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
                DownloadState.markDownloadingAs(applicationContext, QueueStatus.PENDING, "Durduruldu")
                val downloadDir = DuplicateTracker.getDownloadDir()
                val cleaned = cleanupLeftoverFiles(downloadDir, emptySet(), removePartFiles = true)

                val stats = DownloadState.getStats()
                val cleanNote = if (cleaned > 0) " ($cleaned geçici dosya temizlendi)" else ""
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
                    buildProgressNotification("İndirme devam ettiriliyor...", 0, indeterminate = true)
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

    private fun normalizePlaylistOrVideoUrl(rawUrl: String): String {
        return try {
            val trimmed = rawUrl.trim()
            val uri = Uri.parse(trimmed)
            val listId = uri.getQueryParameter("list")?.trim().orEmpty()
            val videoId = uri.getQueryParameter("v")?.trim().orEmpty()
            when {
                listId.isNotBlank() && trimmed.contains("music.youtube.com", ignoreCase = true) ->
                    "https://music.youtube.com/playlist?list=$listId"
                listId.isNotBlank() ->
                    "https://www.youtube.com/playlist?list=$listId"
                videoId.isNotBlank() ->
                    "https://www.youtube.com/watch?v=$videoId"
                else -> trimmed
            }
        } catch (_: Exception) {
            rawUrl.trim()
        }
    }

    private fun parseExtractedEntries(output: String, targetList: MutableList<QueueItem>) {
        val seenIds = targetList.map { it.videoId }.filter { it.isNotBlank() }.toMutableSet()
        output.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (!line.contains("|||")) return@forEach
            val parts = line.split("|||", limit = 2)
            val vid = parts.getOrNull(0)?.trim().orEmpty()
            val title = parts.getOrNull(1)?.trim().orEmpty()
            if (vid.isBlank() || vid.equals("NA", ignoreCase = true)) return@forEach
            if (vid.startsWith("UC") || vid.startsWith("PL") || vid.length !in 8..16) return@forEach
            if (!seenIds.add(vid)) return@forEach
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
            targetList.add(
                QueueItem(
                    videoId = vid,
                    title = cleanTitle,
                    url = "https://www.youtube.com/watch?v=$vid"
                )
            )
        }
    }

    private fun extractAndAddToQueue(url: String) {
        DownloadState.isExtracting = true
        acquireWakeLock()

        val downloadDir = DuplicateTracker.getDownloadDir()
        if (!downloadDir.exists()) downloadDir.mkdirs()

        DownloadState.notifyUi(0, "Liste çözülüyor, şarkılar kuyruğa ekleniyor...")
        updateNotificationImmediate("Liste çözülüyor...", 0, indeterminate = true)

        val normalizedUrl = normalizePlaylistOrVideoUrl(url)
        val extractedItems = mutableListOf<QueueItem>()
        var lastExtractErr: String? = null

        try {
            DownloadState.ensureEngineInitialized(applicationContext)

            val extractConfigs = listOf(
                Pair(normalizedUrl, listOf("youtube:player_client=web,mweb")),
                Pair(normalizedUrl, listOf("youtube:player_client=tv_embedded")),
                Pair(url.trim(), emptyList())
            ).distinctBy { it.first to it.second }

            for ((candidateUrl, clientArgs) in extractConfigs) {
                if (extractedItems.isNotEmpty() || DownloadState.isPaused || DownloadState.isCancelled) break
                try {
                    val extractRequest = YoutubeDLRequest(candidateUrl).apply {
                        addOption("--flat-playlist")
                        addOption("--yes-playlist")
                        addOption("--ignore-errors")
                        addOption("--no-check-certificates")
                        addOption("--force-ipv4")
                        addOption("--no-warnings")
                        clientArgs.forEach { addOption("--extractor-args", it) }
                        addOption("--print", "%(id)s|||%(title)s")
                    }
                    val response = YoutubeDL.getInstance().execute(extractRequest, PROCESS_ID_EXTRACT)
                    parseExtractedEntries(response.out.orEmpty(), extractedItems)
                } catch (ex: Exception) {
                    lastExtractErr = extractRealErrorMessage(ex.message)
                }
            }
        } catch (e: Exception) {
            lastExtractErr = extractRealErrorMessage(e.message)
        } finally {
            DownloadState.isExtracting = false
        }

        if (DownloadState.isPaused || DownloadState.isCancelled) return

        if (extractedItems.isEmpty()) {
            val detail = lastExtractErr?.let { " ($it)" } ?: ""
            DownloadState.notifyUi(
                0,
                "Liste çözümlenemedi$detail. Bağlantının herkese açık olduğundan emin olun veya şarkı adını aratın."
            )
            return
        }

        val (added, existing, ignoredDup) = DownloadState.addItemsDeduplicated(
            applicationContext,
            extractedItems,
            downloadDir
        )

        val summary = buildString {
            append("$added yeni şarkı eklendi")
            if (existing > 0) append(", $existing mevcut atlandı")
            if (ignoredDup > 0) append(", $ignoredDup tekrar atlandı")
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
                    DownloadState.notifyUi(0, "Atlandı: ${item.title}")
                    continue
                }

                DownloadState.updateItemStatus(
                    applicationContext,
                    nextIndex,
                    QueueStatus.DOWNLOADING,
                    0,
                    "İndiriliyor"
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
                    val profiles = listOf(
                        Triple("android_vr", "youtube:player_client=android_vr,android_sdkless", "bestaudio*/best/b"),
                        Triple("tv_embedded", "youtube:player_client=tv_embedded", "bestaudio*/best/b"),
                        Triple("mweb/ios", "youtube:player_client=mweb,ios;formats=missing_pot", "bestaudio*/best/b"),
                        Triple("web_safari", "youtube:player_client=web_safari,web_embedded;formats=missing_pot", "bestaudio*/best/b"),
                        Triple("varsayılan", "youtube:formats=missing_pot", "bestaudio*/best/b")
                    )
                    var lastException: Exception? = null
                    var executedOk = false

                    for (attemptIdx in profiles.indices) {
                        if (DownloadState.isPaused || DownloadState.isCancelled) break
                        val (profileName, extractorArgs, formatSelector) = profiles[attemptIdx]
                        if (attemptIdx > 0) {
                            DownloadState.notifyUi(0, "Alternatif profil ($profileName) deneniyor: ${item.title}")
                        }
                        try {
                            val request = buildTrackDownloadRequest(
                                itemUrl = item.url,
                                downloadDir = downloadDir,
                                extractorArgs = extractorArgs,
                                formatSelector = formatSelector
                            )
                            YoutubeDL.getInstance().execute(request, PROCESS_ID_DOWNLOAD) { progress, _, _ ->
                                if (DownloadState.isPaused || DownloadState.isCancelled) return@execute
                                val pct = if (progress >= 0f) progress.toInt().coerceIn(0, 100) else DownloadState.activeItemProgress
                                DownloadState.updateActiveItemProgress(nextIndex, pct)
                                val lineMsg = "İndiriliyor (%$pct): ${item.title}"
                                DownloadState.notifyUi(pct, lineMsg)
                                updateNotificationThrottled(item.title, pct)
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
                        DownloadState.notifyUi(100, "Tamamlandı: ${item.title}", songFinished = true)
                    } else if (DuplicateTracker.isAlreadyDownloaded(applicationContext, downloadDir, item.videoId, item.title)) {
                        DownloadState.updateItemStatus(
                            applicationContext,
                            nextIndex,
                            QueueStatus.SKIPPED,
                            100,
                            "Zaten mevcut"
                        )
                        DownloadState.notifyUi(100, "Zaten mevcut: ${item.title}")
                    } else {
                        DownloadState.updateItemStatus(
                            applicationContext,
                            nextIndex,
                            QueueStatus.FAILED,
                            0,
                            "Ses dosyası oluşturulamadı"
                        )
                        DownloadState.notifyUi(0, "İndirilemedi: ${item.title}")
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
                    DownloadState.notifyUi(0, "${item.title}: $realErr")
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
                val cleanNote = if (cleaned > 0) " ($cleaned artık dosya temizlendi)" else ""
                val doneMsg = "Kuyruk tamamlandı. İndirilen: ${stats[1]}, Mevcut: ${stats[3]}, Hata: ${stats[4]}$cleanNote"
                DownloadState.notifyUi(0, doneMsg, songFinished = true)
                showStatusNotification("İndirme tamamlandı", doneMsg, includeResumeAction = false)
            }

            finishServiceCycle()
        }
    }

    private fun buildTrackDownloadRequest(
        itemUrl: String,
        downloadDir: File,
        extractorArgs: String?,
        formatSelector: String
    ): YoutubeDLRequest {
        return YoutubeDLRequest(itemUrl).apply {
            addOption("-o", "${downloadDir.absolutePath}/%(title)s.%(ext)s")
            addOption("--no-playlist")
            if (!extractorArgs.isNullOrBlank()) {
                addOption("--extractor-args", extractorArgs)
            }
            addOption("-f", formatSelector)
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
        songProgress: Int,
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

        val (processed, total, overall1000) = DownloadState.getOverallProgressTriple()
        val overallPct = overall1000 / 10
        val title = if (total > 0) {
            "MP3 indiriliyor ($processed / $total • %$overallPct)"
        } else {
            "MP3 indiriliyor (%$songProgress)"
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setProgress(100, if (total > 0) overallPct else songProgress, indeterminate)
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
            builder.addAction(android.R.drawable.ic_media_play, "Devam et", resumePendingIntent)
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

class SongAdapter(
    private val dp: (Float) -> Float,
    private val isFavProvider: (SongItem) -> Boolean,
    private val currentKeyProvider: () -> String?,
    private val formatDur: (Long) -> String,
    private val onSongClick: (SongItem) -> Unit,
    private val onFavoriteClick: (SongItem, View) -> Unit,
    private val onSongLongClick: ((SongItem, View) -> Unit)? = null
) : RecyclerView.Adapter<SongAdapter.SongVH>() {

    private var items: List<SongItem> = emptyList()

    fun submitList(newItems: List<SongItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun getItems(): List<SongItem> = items

    inner class SongVH(
        val root: LinearLayout,
        val leftBar: View,
        val ivArt: ImageView,
        val tvAvatar: TextView,
        val tvTitle: TextView,
        val tvArtist: TextView,
        val tvDuration: TextView,
        val ivHeart: ImageView
    ) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SongVH {
        val ctx = parent.context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6f).toInt()
            }
            setPadding(dp(8f).toInt(), dp(8f).toInt(), dp(6f).toInt(), dp(8f).toInt())
        }

        val leftBar = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(3f).toInt(), dp(32f).toInt()).apply {
                marginEnd = dp(8f).toInt()
            }
            background = GradientDrawable().apply {
                setColor(AppColors.ACCENT_GREEN)
                cornerRadius = dp(2f)
            }
        }

        val artFrame = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(44f).toInt(), dp(44f).toInt())
        }

        val ivArt = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            clipToOutline = true
        }

        val tvAvatar = TextView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            gravity = Gravity.CENTER
            textSize = 16f
            setTextColor(AppColors.TEXT_PRIMARY)
            AppTypography.applyWeight(this, 600)
        }
        artFrame.addView(ivArt)
        artFrame.addView(tvAvatar)

        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12f).toInt()
                marginEnd = dp(8f).toInt()
            }
        }

        val tvTitle = TextView(ctx).apply {
            textSize = 14f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(AppColors.TEXT_PRIMARY)
            AppTypography.applyWeight(this, 500)
        }

        val tvArtist = TextView(ctx).apply {
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(AppColors.TEXT_SECONDARY)
            AppTypography.applyWeight(this, 400)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(2f).toInt()
            }
        }

        infoCol.addView(tvTitle)
        infoCol.addView(tvArtist)

        val tvDuration = TextView(ctx).apply {
            textSize = 12f
            setTextColor(AppColors.TEXT_SECONDARY)
            AppTypography.applyWeight(this, 400)
            AppTypography.applyTabular(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(4f).toInt()
            }
        }

        val ivHeart = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36f).toInt(), dp(36f).toInt())
            val pad = dp(9f).toInt()
            setPadding(pad, pad, pad, pad)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }

        root.addView(leftBar)
        root.addView(artFrame)
        root.addView(infoCol)
        root.addView(tvDuration)
        root.addView(ivHeart)

        return SongVH(root, leftBar, ivArt, tvAvatar, tvTitle, tvArtist, tvDuration, ivHeart)
    }

    override fun onBindViewHolder(holder: SongVH, position: Int) {
        val song = items[position]
        val isPlaying = currentKeyProvider() == song.key
        val isFav = isFavProvider(song)

        holder.leftBar.visibility = if (isPlaying) View.VISIBLE else View.INVISIBLE
        holder.root.background = GradientDrawable().apply {
            cornerRadius = dp(12f)
            if (isPlaying) {
                setColor(AppColors.ACCENT_GREEN_SOFT)
                setStroke(dp(1f).toInt(), AppColors.ACCENT_GREEN_BORDER)
            } else {
                setColor(Color.TRANSPARENT)
            }
        }

        val roundedBg = GradientDrawable().apply {
            cornerRadius = dp(10f)
            setColor(CoverPalette.avatarColorFor(song.title))
        }
        if (song.coverThumb != null) {
            holder.ivArt.background = roundedBg
            holder.ivArt.setImageBitmap(song.coverThumb)
            holder.ivArt.visibility = View.VISIBLE
            holder.tvAvatar.visibility = View.GONE
        } else {
            holder.ivArt.visibility = View.GONE
            holder.tvAvatar.visibility = View.VISIBLE
            holder.tvAvatar.background = roundedBg
            val initial = song.title.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "M"
            holder.tvAvatar.text = initial
            AppTypography.applyWeight(holder.tvAvatar, 600)
        }

        holder.tvTitle.text = song.title
        holder.tvTitle.setTextColor(if (isPlaying) AppColors.ACCENT_GREEN else AppColors.TEXT_PRIMARY)
        AppTypography.applyWeight(holder.tvTitle, if (isPlaying) 600 else 500)

        holder.tvArtist.text = song.artist
        AppTypography.applyWeight(holder.tvArtist, 400)

        holder.tvDuration.text = if (song.durationMs > 0) formatDur(song.durationMs) else "--:--"
        AppTypography.applyWeight(holder.tvDuration, 400)

        holder.ivHeart.setImageDrawable(
            LucideDrawable(
                if (isFav) LucideIcon.HEART_FILLED else LucideIcon.HEART_OUTLINE,
                if (isFav) AppColors.ACCENT_GREEN else AppColors.TEXT_DISABLED,
                1.9f
            )
        )

        holder.root.setOnClickListener {
            onSongClick(song)
        }
        holder.root.setOnLongClickListener {
            onSongLongClick?.invoke(song, holder.root)
            true
        }
        holder.ivHeart.setOnClickListener {
            onFavoriteClick(song, holder.ivHeart)
        }
    }

    override fun getItemCount(): Int = items.size
}

class QueueAdapter(
    private val dp: (Float) -> Float,
    private val onRowClick: (Int, QueueItem) -> Unit
) : RecyclerView.Adapter<QueueAdapter.QueueVH>() {

    private var entries: List<Pair<Int, QueueItem>> = emptyList()

    fun submitList(newEntries: List<Pair<Int, QueueItem>>) {
        entries = newEntries
        notifyDataSetChanged()
    }

    fun updateActivePercent(realIndex: Int, pct: Int) {
        val pos = entries.indexOfFirst { it.first == realIndex }
        if (pos >= 0) {
            entries[pos].second.progress = pct
            notifyItemChanged(pos)
        }
    }

    inner class QueueVH(
        val root: LinearLayout,
        val ivIcon: ImageView,
        val tvTitle: TextView,
        val tvPill: TextView
    ) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QueueVH {
        val ctx = parent.context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(6f).toInt()
            }
            setPadding(dp(12f).toInt(), dp(10f).toInt(), dp(12f).toInt(), dp(10f).toInt())
        }

        val ivIcon = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(18f).toInt(), dp(18f).toInt()).apply {
                marginEnd = dp(10f).toInt()
            }
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }

        val tvTitle = TextView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10f).toInt()
            }
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(AppColors.TEXT_PRIMARY)
            AppTypography.applyWeight(this, 500)
        }

        val tvPill = TextView(ctx).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(8f).toInt(), dp(3f).toInt(), dp(8f).toInt(), dp(3f).toInt())
            AppTypography.applyWeight(this, 500)
            AppTypography.applyTabular(this)
        }

        root.addView(ivIcon)
        root.addView(tvTitle)
        root.addView(tvPill)
        return QueueVH(root, ivIcon, tvTitle, tvPill)
    }

    override fun onBindViewHolder(holder: QueueVH, position: Int) {
        val (realIndex, item) = entries[position]

        val isDownloading = item.status == QueueStatus.DOWNLOADING
        holder.root.background = GradientDrawable().apply {
            cornerRadius = dp(12f)
            if (isDownloading) {
                setColor(AppColors.ACCENT_GREEN_SOFT)
                setStroke(dp(1f).toInt(), AppColors.ACCENT_GREEN_BORDER)
            } else {
                setColor(AppColors.BG_CARD)
                setStroke(dp(1f).toInt(), AppColors.BORDER_SUBTLE)
            }
        }

        val iconType: LucideIcon
        val iconColor: Int
        val pillText: String
        val pillTextColor: Int
        val pillBgColor: Int

        when (item.status) {
            QueueStatus.DOWNLOADING -> {
                iconType = LucideIcon.DOWNLOAD
                iconColor = AppColors.ACCENT_GREEN
                pillText = "%${item.progress}"
                pillTextColor = AppColors.ACCENT_GREEN
                pillBgColor = AppColors.ACCENT_GREEN_PILL
            }
            QueueStatus.DONE -> {
                iconType = LucideIcon.CHECK_CIRCLE
                iconColor = AppColors.ACCENT_GREEN
                pillText = "İndirildi"
                pillTextColor = AppColors.ACCENT_GREEN
                pillBgColor = AppColors.ACCENT_GREEN_SOFT
            }
            QueueStatus.PAUSED -> {
                iconType = LucideIcon.PAUSE
                iconColor = AppColors.STATUS_WARNING
                pillText = "Duraklatıldı"
                pillTextColor = AppColors.STATUS_WARNING
                pillBgColor = AppColors.STATUS_WARNING_BG
            }
            QueueStatus.FAILED -> {
                iconType = LucideIcon.ALERT_CIRCLE
                iconColor = AppColors.STATUS_ERROR
                pillText = "Hata"
                pillTextColor = AppColors.STATUS_ERROR
                pillBgColor = AppColors.STATUS_ERROR_BG
            }
            QueueStatus.SKIPPED -> {
                iconType = LucideIcon.SKIP_ITEM
                iconColor = AppColors.TEXT_SECONDARY
                pillText = "Mevcut"
                pillTextColor = AppColors.TEXT_SECONDARY
                pillBgColor = AppColors.BG_ELEVATED
            }
            QueueStatus.PENDING -> {
                iconType = LucideIcon.CLOCK
                iconColor = AppColors.TEXT_SECONDARY
                pillText = "Sırada"
                pillTextColor = AppColors.TEXT_SECONDARY
                pillBgColor = AppColors.BG_ELEVATED
            }
        }

        holder.ivIcon.setImageDrawable(LucideDrawable(iconType, iconColor, 1.85f))
        holder.tvTitle.text = item.title
        holder.tvTitle.setTextColor(if (isDownloading) AppColors.ACCENT_GREEN else AppColors.TEXT_PRIMARY)
        AppTypography.applyWeight(holder.tvTitle, if (isDownloading) 600 else 500)

        holder.tvPill.text = pillText
        holder.tvPill.setTextColor(pillTextColor)
        holder.tvPill.background = GradientDrawable().apply {
            cornerRadius = dp(999f)
            setColor(pillBgColor)
        }
        AppTypography.applyWeight(holder.tvPill, 500)

        holder.root.setOnClickListener {
            onRowClick(realIndex, item)
        }
    }

    override fun getItemCount(): Int = entries.size
}

enum class SearchItemState {
    READY,
    QUEUED,
    EXISTS
}

data class SearchResultItem(
    val videoId: String,
    val title: String,
    val channel: String,
    val duration: String,
    val url: String,
    var state: SearchItemState = SearchItemState.READY
)

class SearchResultAdapter(
    private val dp: (Float) -> Float,
    private val onDownloadClick: (Int, SearchResultItem) -> Unit
) : RecyclerView.Adapter<SearchResultAdapter.SearchVH>() {

    private var items: List<SearchResultItem> = emptyList()
    private val thumbCache = ConcurrentHashMap<String, Bitmap>()
    private val loadingIds = ConcurrentHashMap.newKeySet<String>()
    private val thumbExecutor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    fun submitList(newItems: List<SearchResultItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    fun markQueued(position: Int) {
        if (position in items.indices) {
            items[position].state = SearchItemState.QUEUED
            notifyItemChanged(position)
        }
    }

    fun shutdown() {
        thumbExecutor.shutdownNow()
    }

    inner class SearchVH(
        val root: LinearLayout,
        val ivThumb: ImageView,
        val ivPlaceholder: ImageView,
        val tvTitle: TextView,
        val tvSubtitle: TextView,
        val btnAction: LinearLayout,
        val ivActionIcon: ImageView,
        val tvActionLabel: TextView
    ) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SearchVH {
        val ctx = parent.context
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8f).toInt()
            }
            setPadding(dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt(), dp(10f).toInt())
            background = GradientDrawable().apply {
                setColor(AppColors.BG_CARD)
                cornerRadius = dp(14f)
                setStroke(dp(1f).toInt(), AppColors.BORDER_SUBTLE)
            }
        }

        val thumbFrame = FrameLayout(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56f).toInt(), dp(56f).toInt())
            background = GradientDrawable().apply {
                setColor(AppColors.BG_ELEVATED)
                cornerRadius = dp(10f)
            }
        }

        val ivPlaceholder = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(dp(22f).toInt(), dp(22f).toInt(), Gravity.CENTER)
            setImageDrawable(LucideDrawable(LucideIcon.MUSIC, AppColors.TEXT_DISABLED, 1.8f))
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }

        val ivThumb = ImageView(ctx).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(AppColors.BG_ELEVATED)
                cornerRadius = dp(10f)
            }
            clipToOutline = true
        }
        thumbFrame.addView(ivPlaceholder)
        thumbFrame.addView(ivThumb)

        val infoCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12f).toInt()
                marginEnd = dp(8f).toInt()
            }
        }

        val tvTitle = TextView(ctx).apply {
            textSize = 14f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(AppColors.TEXT_PRIMARY)
            AppTypography.applyWeight(this, 500)
        }

        val tvSubtitle = TextView(ctx).apply {
            textSize = 12f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setTextColor(AppColors.TEXT_SECONDARY)
            AppTypography.applyWeight(this, 400)
            AppTypography.applyTabular(this)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(3f).toInt()
            }
        }
        infoCol.addView(tvTitle)
        infoCol.addView(tvSubtitle)

        val btnAction = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(10f).toInt(), dp(7f).toInt(), dp(10f).toInt(), dp(7f).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val ivActionIcon = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(14f).toInt(), dp(14f).toInt()).apply {
                marginEnd = dp(5f).toInt()
            }
            scaleType = ImageView.ScaleType.CENTER_INSIDE
        }

        val tvActionLabel = TextView(ctx).apply {
            textSize = 12f
            AppTypography.applyWeight(this, 600)
        }

        btnAction.addView(ivActionIcon)
        btnAction.addView(tvActionLabel)

        root.addView(thumbFrame)
        root.addView(infoCol)
        root.addView(btnAction)
        return SearchVH(root, ivThumb, ivPlaceholder, tvTitle, tvSubtitle, btnAction, ivActionIcon, tvActionLabel)
    }

    override fun onBindViewHolder(holder: SearchVH, position: Int) {
        val item = items[position]
        holder.tvTitle.text = item.title
        AppTypography.applyWeight(holder.tvTitle, 500)

        val meta = buildString {
            append(item.channel)
            if (item.duration.isNotBlank()) {
                append(" • ")
                append(item.duration)
            }
        }
        holder.tvSubtitle.text = meta
        AppTypography.applyWeight(holder.tvSubtitle, 400)

        holder.ivThumb.tag = item.videoId
        val cached = thumbCache[item.videoId]
        if (cached != null && !cached.isRecycled) {
            holder.ivThumb.setImageBitmap(cached)
            holder.ivThumb.visibility = View.VISIBLE
            holder.ivPlaceholder.visibility = View.GONE
        } else {
            holder.ivThumb.setImageDrawable(null)
            holder.ivThumb.visibility = View.INVISIBLE
            holder.ivPlaceholder.visibility = View.VISIBLE
            loadThumbnailAsync(item.videoId, holder.ivThumb, holder.ivPlaceholder)
        }

        when (item.state) {
            SearchItemState.READY -> {
                holder.btnAction.background = GradientDrawable().apply {
                    setColor(AppColors.ACCENT_GREEN_PILL)
                    cornerRadius = dp(999f)
                    setStroke(dp(1f).toInt(), AppColors.ACCENT_GREEN_BORDER)
                }
                holder.ivActionIcon.setImageDrawable(LucideDrawable(LucideIcon.DOWNLOAD, AppColors.ACCENT_GREEN, 2.0f))
                holder.tvActionLabel.text = "İndir"
                holder.tvActionLabel.setTextColor(AppColors.ACCENT_GREEN)
            }
            SearchItemState.QUEUED -> {
                holder.btnAction.background = GradientDrawable().apply {
                    setColor(AppColors.ACCENT_GREEN_SOFT)
                    cornerRadius = dp(999f)
                }
                holder.ivActionIcon.setImageDrawable(LucideDrawable(LucideIcon.CHECK_CIRCLE, AppColors.ACCENT_GREEN, 1.9f))
                holder.tvActionLabel.text = "Eklendi"
                holder.tvActionLabel.setTextColor(AppColors.ACCENT_GREEN)
            }
            SearchItemState.EXISTS -> {
                holder.btnAction.background = GradientDrawable().apply {
                    setColor(AppColors.BG_ELEVATED)
                    cornerRadius = dp(999f)
                }
                holder.ivActionIcon.setImageDrawable(LucideDrawable(LucideIcon.SKIP_ITEM, AppColors.TEXT_SECONDARY, 1.9f))
                holder.tvActionLabel.text = "Mevcut"
                holder.tvActionLabel.setTextColor(AppColors.TEXT_SECONDARY)
            }
        }
        AppTypography.applyWeight(holder.tvActionLabel, 600)

        val clickHandler = View.OnClickListener {
            onDownloadClick(holder.adapterPosition, item)
        }
        holder.btnAction.setOnClickListener(clickHandler)
        holder.root.setOnClickListener(clickHandler)
    }

    private fun loadThumbnailAsync(videoId: String, imageView: ImageView, placeholder: ImageView) {
        if (videoId.isBlank() || !loadingIds.add(videoId)) return
        thumbExecutor.execute {
            var bmp: Bitmap? = null
            var conn: HttpURLConnection? = null
            try {
                val url = URL("https://i.ytimg.com/vi/$videoId/mqdefault.jpg")
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "GET"
                }
                if (conn.responseCode == 200) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val opts = BitmapFactory.Options().apply {
                        inSampleSize = 2
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                    bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                }
            } catch (_: Exception) {
            } finally {
                loadingIds.remove(videoId)
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
            }
            if (bmp != null) {
                if (thumbCache.size > 48) {
                    thumbCache.clear()
                }
                thumbCache[videoId] = bmp
                val finalBmp = bmp
                mainHandler.post {
                    if (imageView.tag == videoId) {
                        imageView.setImageBitmap(finalBmp)
                        imageView.visibility = View.VISIBLE
                        placeholder.visibility = View.GONE
                    }
                }
            }
        }
    }

    override fun getItemCount(): Int = items.size
}

class MainActivity : AppCompatActivity() {

    // Kök ve Sayfalar
    private lateinit var rootContainer: FrameLayout
    private lateinit var pagePlayer: LinearLayout
    private lateinit var pageDownloader: LinearLayout
    private lateinit var fullPlayerOverlay: LinearLayout

    // Müzik Çalar (Ana Sayfa) Bileşenleri
    private lateinit var tvPlayerHeaderTitle: TextView
    private lateinit var tvFolderName: TextView
    private lateinit var btnPlayerMenu: ImageView
    private lateinit var searchBarBox: LinearLayout
    private lateinit var ivSearchIcon: ImageView
    private lateinit var etSearchSong: EditText
    private lateinit var tvSongCount: TextView
    private lateinit var btnClearSearch: ImageView
    private lateinit var btnFilterAll: LinearLayout
    private lateinit var tvFilterAll: TextView
    private lateinit var btnFilterFavorites: LinearLayout
    private lateinit var ivFilterFavIcon: ImageView
    private lateinit var tvFilterFavorites: TextView
    private lateinit var btnSortSongs: LinearLayout
    private lateinit var ivSortIcon: ImageView
    private lateinit var tvSortLabel: TextView
    private lateinit var rvSongs: RecyclerView
    private lateinit var emptySongsView: LinearLayout
    private lateinit var ivEmptySongsIcon: ImageView
    private lateinit var tvEmptySongs: TextView
    private lateinit var azScrollerContainer: LinearLayout
    private lateinit var tvAzBubble: TextView

    // İndirici (2. Sayfa) Bileşenleri
    private lateinit var tvDownloaderHeaderTitle: TextView
    private lateinit var btnDownloaderMenu: ImageView
    private lateinit var cardDownloadInput: LinearLayout
    private lateinit var urlInputBox: LinearLayout
    private lateinit var ivUrlInputIcon: ImageView
    private lateinit var etUrl: EditText
    private lateinit var btnClearUrl: ImageView

    // YouTube Arama Katmanı Bileşenleri
    private lateinit var searchResultsOverlay: LinearLayout
    private lateinit var btnCloseSearchOverlay: ImageView
    private lateinit var ytSearchInputBox: LinearLayout
    private lateinit var ivYtSearchIcon: ImageView
    private lateinit var etSearchYoutube: EditText
    private lateinit var btnClearYtSearch: ImageView
    private lateinit var btnRunYoutubeSearch: ImageView
    private lateinit var tvSearchStatus: TextView
    private lateinit var btnGoToQueue: TextView
    private lateinit var rvSearchResults: RecyclerView
    private lateinit var searchLoadingView: LinearLayout
    private lateinit var tvSearchLoading: TextView
    private lateinit var emptySearchResultsView: LinearLayout
    private lateinit var ivEmptySearchIcon: ImageView
    private lateinit var tvEmptySearchResults: TextView
    private lateinit var btnDownload: LinearLayout
    private lateinit var ivDownloadBtnIcon: ImageView
    private lateinit var tvDownloadBtnLabel: TextView
    private lateinit var activeDownloadControls: LinearLayout
    private lateinit var btnPauseResume: LinearLayout
    private lateinit var ivPauseResumeIcon: ImageView
    private lateinit var tvPauseResumeLabel: TextView
    private lateinit var btnCancel: LinearLayout
    private lateinit var ivCancelIcon: ImageView
    private lateinit var tvCancelLabel: TextView
    private lateinit var cardDownloadProgress: LinearLayout
    private lateinit var tvOverallLabel: TextView
    private lateinit var tvOverallFraction: TextView
    private lateinit var tvOverallPercent: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var tvLog: TextView
    private lateinit var chipPending: LinearLayout
    private lateinit var ivChipPending: ImageView
    private lateinit var tvChipPendingCount: TextView
    private lateinit var tvChipPendingLabel: TextView
    private lateinit var chipDone: LinearLayout
    private lateinit var ivChipDone: ImageView
    private lateinit var tvChipDoneCount: TextView
    private lateinit var tvChipDoneLabel: TextView
    private lateinit var chipFailed: LinearLayout
    private lateinit var ivChipFailed: ImageView
    private lateinit var tvChipFailedCount: TextView
    private lateinit var tvChipFailedLabel: TextView
    private lateinit var chipSkipped: LinearLayout
    private lateinit var ivChipSkipped: ImageView
    private lateinit var tvChipSkippedCount: TextView
    private lateinit var tvChipSkippedLabel: TextView
    private lateinit var tvQueueSectionTitle: TextView
    private lateinit var btnRetryFailed: LinearLayout
    private lateinit var ivRetryFailedIcon: ImageView
    private lateinit var tvRetryFailedLabel: TextView
    private lateinit var rvQueue: RecyclerView
    private lateinit var emptyQueueView: LinearLayout
    private lateinit var ivEmptyQueueIcon: ImageView
    private lateinit var tvEmptyQueue: TextView

    // Mini Oynatıcı ve Alt Bar
    private lateinit var miniPlayerBar: LinearLayout
    private lateinit var ivMiniArt: ImageView
    private lateinit var tvMiniAvatar: TextView
    private lateinit var tvMiniTitle: TextView
    private lateinit var tvMiniArtist: TextView
    private lateinit var btnMiniPlayPause: ImageView
    private lateinit var btnMiniNext: ImageView
    private lateinit var miniProgressBar: ProgressBar
    private lateinit var bottomNavBar: LinearLayout
    private lateinit var tabPlayer: FrameLayout
    private lateinit var tabPlayerPill: LinearLayout
    private lateinit var ivTabPlayerIcon: ImageView
    private lateinit var tvTabPlayerText: TextView
    private lateinit var tabDownloader: FrameLayout
    private lateinit var tabDownloaderPill: LinearLayout
    private lateinit var ivTabDownloaderIcon: ImageView
    private lateinit var tvTabDownloaderText: TextView

    // Tam Ekran Oynatıcı Bileşenleri
    private lateinit var btnCollapsePlayer: ImageView
    private lateinit var tvFullFolderSubtitle: TextView
    private lateinit var btnFullPlayerMenu: ImageView
    private lateinit var fullArtWrapper: FrameLayout
    private lateinit var ivAlbumArt: ImageView
    private lateinit var defaultArtContainer: FrameLayout
    private lateinit var ivDefaultArtIcon: ImageView
    private lateinit var tvNowTitle: TextView
    private lateinit var tvNowArtist: TextView
    private lateinit var btnNowFavorite: ImageView
    private var btnNowAddToPlaylist: ImageView? = null
    private lateinit var seekBar: SeekBar
    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTrackIndex: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var btnShuffle: ImageView
    private lateinit var btnPrev: ImageView
    private lateinit var playButtonGlowWrapper: FrameLayout
    private lateinit var btnPlayPause: ImageView
    private lateinit var btnNext: ImageView
    private lateinit var btnRepeat: ImageView

    // Adaptörler ve Durumlar
    private lateinit var songAdapter: SongAdapter
    private lateinit var songLayoutManager: LinearLayoutManager
    private lateinit var queueAdapter: QueueAdapter
    private lateinit var searchResultAdapter: SearchResultAdapter

    private var isPlayerTabActive = true // İlk açılışta Müzik Çalar ana sayfa!
    private var isFullPlayerOpen = false
    private var isSearchOverlayOpen = false
    private val searchRequestCounter = AtomicInteger(0)
    private val searchProcessId = "yt_mp3_search_task"
    private var showFavoritesOnly = false
    private var selectedPlaylistName: String? = null // null = tüm şarkılar
    private val playlistsMap = linkedMapOf<String, MutableSet<String>>()
    private var playlistBarScroll: HorizontalScrollView? = null
    private var playlistChipsRow: LinearLayout? = null
    private var sortMode = SongSortMode.TITLE_ASC
    private var activeQueueFilter: QueueFilter? = null
    private var renderedQueueRevision = -1
    private var currentAmbientColor = Color.parseColor("#131A17")
    private var lastAmbientSongKey: String? = null
    private var lastAzLetter: String? = null

    private val allSongs = mutableListOf<SongItem>()
    private val filteredSongs = mutableListOf<SongItem>()
    private val favoriteKeys = mutableSetOf<String>()
    private var isUserSeeking = false
    private val turkishLocale = Locale("tr", "TR")
    private val azLetters = listOf(
        "#", "A", "B", "C", "Ç", "D", "E", "F", "G", "H", "I", "İ",
        "J", "K", "L", "M", "N", "O", "Ö", "P", "R", "S", "Ş", "T", "U", "Ü", "V", "Y", "Z"
    )

    private val handler = Handler(Looper.getMainLooper())
    private val hideAzBubbleRunnable = Runnable {
        tvAzBubble.animate().alpha(0f).setDuration(160L).withEndAction {
            tvAzBubble.visibility = View.GONE
        }.start()
    }

    private val seekUpdateRunnable = object : Runnable {
        override fun run() {
            if (MusicPlayerState.isPlaying && !isUserSeeking) {
                val pos = MusicPlayerState.getCurrentPositionMs()
                val total = MusicPlayerState.totalDurationMs
                if (total > 0) {
                    if (seekBar.max != total) {
                        seekBar.max = total
                        tvTotalTime.text = formatDuration(total.toLong())
                    }
                    seekBar.progress = pos
                    tvCurrentTime.text = formatDuration(pos.toLong())
                    miniProgressBar.progress = ((pos.toFloat() / total.toFloat()) * 1000f).toInt().coerceIn(0, 1000)
                }
            }
            handler.postDelayed(this, 450)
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
        loadPlaylistsFromPrefs()
        loadSortModeFromPrefs()
        DownloadState.loadSavedQueue(applicationContext)

        bindViews()
        setupRecyclerViews()
        setupAzScroller()
        applyPremiumDesignSystem()
        setupDownloader()
        setupPlayerControls()
        setupBackNavigation()

        AppTypography.init(applicationContext) {
            applyTypographyAcrossScreen()
            songAdapter.notifyDataSetChanged()
            queueAdapter.notifyDataSetChanged()
            searchResultAdapter.notifyDataSetChanged()
        }

        requestNeededPermissions()
        loadSongsFromSelectedFolder()
        renderQueueUi(force = true)
        switchTab(showPlayer = true, animate = false)
        handleIncomingIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        if (intent.getBooleanExtra(MusicPlaybackService.EXTRA_OPEN_PLAYER, false)) {
            switchTab(showPlayer = true, animate = false)
            if (MusicPlayerState.currentSong != null) {
                openFullPlayer()
            }
            return
        }
        if (intent.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { sharedText ->
                etUrl.setText(sharedText.trim())
                if (isFullPlayerOpen) closeFullPlayer()
                switchTab(showPlayer = false, animate = true)
            }
        }
    }

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    isFullPlayerOpen -> closeFullPlayer()
                    isSearchOverlayOpen -> closeSearchOverlay()
                    !isPlayerTabActive -> switchTab(showPlayer = true, animate = true)
                    else -> {
                        isEnabled = false
                        onBackPressedDispatcher.onBackPressed()
                    }
                }
            }
        })
    }

    override fun onResume() {
        super.onResume()
        tvLog.text = DownloadState.lastLog
        updateDownloaderOverallUi()
        renderQueueUi(force = true)
        syncPlayerUiFromService()

        DownloadState.onUpdate = { activePct, log, rev, songFinished ->
            tvLog.text = log
            updateDownloaderOverallUi()
            if (rev != renderedQueueRevision) {
                renderQueueUi(force = false)
            } else if (DownloadState.activeItemIndex >= 0) {
                queueAdapter.updateActivePercent(DownloadState.activeItemIndex, activePct)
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
        rootContainer = findViewById(R.id.rootContainer)
        pagePlayer = findViewById(R.id.pagePlayer)
        pageDownloader = findViewById(R.id.pageDownloader)
        fullPlayerOverlay = findViewById(R.id.fullPlayerOverlay)

        tvPlayerHeaderTitle = findViewById(R.id.tvPlayerHeaderTitle)
        tvFolderName = findViewById(R.id.tvFolderName)
        btnPlayerMenu = findViewById(R.id.btnPlayerMenu)
        searchBarBox = findViewById(R.id.searchBarBox)
        ivSearchIcon = findViewById(R.id.ivSearchIcon)
        etSearchSong = findViewById(R.id.etSearchSong)
        tvSongCount = findViewById(R.id.tvSongCount)
        btnClearSearch = findViewById(R.id.btnClearSearch)
        btnFilterAll = findViewById(R.id.btnFilterAll)
        tvFilterAll = findViewById(R.id.tvFilterAll)
        btnFilterFavorites = findViewById(R.id.btnFilterFavorites)
        ivFilterFavIcon = findViewById(R.id.ivFilterFavIcon)
        tvFilterFavorites = findViewById(R.id.tvFilterFavorites)
        btnSortSongs = findViewById(R.id.btnSortSongs)
        ivSortIcon = findViewById(R.id.ivSortIcon)
        tvSortLabel = findViewById(R.id.tvSortLabel)
        rvSongs = findViewById(R.id.rvSongs)
        attachPlaylistBarToPlayerPage()
        emptySongsView = findViewById(R.id.emptySongsView)
        ivEmptySongsIcon = findViewById(R.id.ivEmptySongsIcon)
        tvEmptySongs = findViewById(R.id.tvEmptySongs)
        azScrollerContainer = findViewById(R.id.azScrollerContainer)
        tvAzBubble = findViewById(R.id.tvAzBubble)

        tvDownloaderHeaderTitle = findViewById(R.id.tvDownloaderHeaderTitle)
        btnDownloaderMenu = findViewById(R.id.btnDownloaderMenu)
        cardDownloadInput = findViewById(R.id.cardDownloadInput)
        urlInputBox = findViewById(R.id.urlInputBox)
        ivUrlInputIcon = findViewById(R.id.ivUrlInputIcon)
        etUrl = findViewById(R.id.etUrl)
        btnClearUrl = findViewById(R.id.btnClearUrl)

        searchResultsOverlay = findViewById(R.id.searchResultsOverlay)
        btnCloseSearchOverlay = findViewById(R.id.btnCloseSearchOverlay)
        ytSearchInputBox = findViewById(R.id.ytSearchInputBox)
        ivYtSearchIcon = findViewById(R.id.ivYtSearchIcon)
        etSearchYoutube = findViewById(R.id.etSearchYoutube)
        btnClearYtSearch = findViewById(R.id.btnClearYtSearch)
        btnRunYoutubeSearch = findViewById(R.id.btnRunYoutubeSearch)
        tvSearchStatus = findViewById(R.id.tvSearchStatus)
        btnGoToQueue = findViewById(R.id.btnGoToQueue)
        rvSearchResults = findViewById(R.id.rvSearchResults)
        searchLoadingView = findViewById(R.id.searchLoadingView)
        tvSearchLoading = findViewById(R.id.tvSearchLoading)
        emptySearchResultsView = findViewById(R.id.emptySearchResultsView)
        ivEmptySearchIcon = findViewById(R.id.ivEmptySearchIcon)
        tvEmptySearchResults = findViewById(R.id.tvEmptySearchResults)
        btnDownload = findViewById(R.id.btnDownload)
        ivDownloadBtnIcon = findViewById(R.id.ivDownloadBtnIcon)
        tvDownloadBtnLabel = findViewById(R.id.tvDownloadBtnLabel)
        activeDownloadControls = findViewById(R.id.activeDownloadControls)
        btnPauseResume = findViewById(R.id.btnPauseResume)
        ivPauseResumeIcon = findViewById(R.id.ivPauseResumeIcon)
        tvPauseResumeLabel = findViewById(R.id.tvPauseResumeLabel)
        btnCancel = findViewById(R.id.btnCancel)
        ivCancelIcon = findViewById(R.id.ivCancelIcon)
        tvCancelLabel = findViewById(R.id.tvCancelLabel)
        cardDownloadProgress = findViewById(R.id.cardDownloadProgress)
        tvOverallLabel = findViewById(R.id.tvOverallLabel)
        tvOverallFraction = findViewById(R.id.tvOverallFraction)
        tvOverallPercent = findViewById(R.id.tvOverallPercent)
        progressBar = findViewById(R.id.progressBar)
        tvLog = findViewById(R.id.tvLog)
        chipPending = findViewById(R.id.chipPending)
        ivChipPending = findViewById(R.id.ivChipPending)
        tvChipPendingCount = findViewById(R.id.tvChipPendingCount)
        tvChipPendingLabel = findViewById(R.id.tvChipPendingLabel)
        chipDone = findViewById(R.id.chipDone)
        ivChipDone = findViewById(R.id.ivChipDone)
        tvChipDoneCount = findViewById(R.id.tvChipDoneCount)
        tvChipDoneLabel = findViewById(R.id.tvChipDoneLabel)
        chipFailed = findViewById(R.id.chipFailed)
        ivChipFailed = findViewById(R.id.ivChipFailed)
        tvChipFailedCount = findViewById(R.id.tvChipFailedCount)
        tvChipFailedLabel = findViewById(R.id.tvChipFailedLabel)
        chipSkipped = findViewById(R.id.chipSkipped)
        ivChipSkipped = findViewById(R.id.ivChipSkipped)
        tvChipSkippedCount = findViewById(R.id.tvChipSkippedCount)
        tvChipSkippedLabel = findViewById(R.id.tvChipSkippedLabel)
        tvQueueSectionTitle = findViewById(R.id.tvQueueSectionTitle)
        btnRetryFailed = findViewById(R.id.btnRetryFailed)
        ivRetryFailedIcon = findViewById(R.id.ivRetryFailedIcon)
        tvRetryFailedLabel = findViewById(R.id.tvRetryFailedLabel)
        rvQueue = findViewById(R.id.rvQueue)
        emptyQueueView = findViewById(R.id.emptyQueueView)
        ivEmptyQueueIcon = findViewById(R.id.ivEmptyQueueIcon)
        tvEmptyQueue = findViewById(R.id.tvEmptyQueue)

        miniPlayerBar = findViewById(R.id.miniPlayerBar)
        ivMiniArt = findViewById(R.id.ivMiniArt)
        tvMiniAvatar = findViewById(R.id.tvMiniAvatar)
        tvMiniTitle = findViewById(R.id.tvMiniTitle)
        tvMiniArtist = findViewById(R.id.tvMiniArtist)
        btnMiniPlayPause = findViewById(R.id.btnMiniPlayPause)
        btnMiniNext = findViewById(R.id.btnMiniNext)
        miniProgressBar = findViewById(R.id.miniProgressBar)
        bottomNavBar = findViewById(R.id.bottomNavBar)
        tabPlayer = findViewById(R.id.tabPlayer)
        tabPlayerPill = findViewById(R.id.tabPlayerPill)
        ivTabPlayerIcon = findViewById(R.id.ivTabPlayerIcon)
        tvTabPlayerText = findViewById(R.id.tvTabPlayerText)
        tabDownloader = findViewById(R.id.tabDownloader)
        tabDownloaderPill = findViewById(R.id.tabDownloaderPill)
        ivTabDownloaderIcon = findViewById(R.id.ivTabDownloaderIcon)
        tvTabDownloaderText = findViewById(R.id.tvTabDownloaderText)

        btnCollapsePlayer = findViewById(R.id.btnCollapsePlayer)
        tvFullFolderSubtitle = findViewById(R.id.tvFullFolderSubtitle)
        btnFullPlayerMenu = findViewById(R.id.btnFullPlayerMenu)
        fullArtWrapper = findViewById(R.id.fullArtWrapper)
        ivAlbumArt = findViewById(R.id.ivAlbumArt)
        defaultArtContainer = findViewById(R.id.defaultArtContainer)
        ivDefaultArtIcon = findViewById(R.id.ivDefaultArtIcon)
        tvNowTitle = findViewById(R.id.tvNowTitle)
        tvNowArtist = findViewById(R.id.tvNowArtist)
        btnNowFavorite = findViewById(R.id.btnNowFavorite)
        attachNowPlayingPlaylistButton()
        seekBar = findViewById(R.id.seekBar)
        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvTrackIndex = findViewById(R.id.tvTrackIndex)
        tvTotalTime = findViewById(R.id.tvTotalTime)
        btnShuffle = findViewById(R.id.btnShuffle)
        btnPrev = findViewById(R.id.btnPrev)
        playButtonGlowWrapper = findViewById(R.id.playButtonGlowWrapper)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnNext = findViewById(R.id.btnNext)
        btnRepeat = findViewById(R.id.btnRepeat)
    }

    private fun setupRecyclerViews() {
        songLayoutManager = LinearLayoutManager(this)
        rvSongs.layoutManager = songLayoutManager
        songAdapter = SongAdapter(
            dp = { dp(it) },
            isFavProvider = { isFavorite(it) },
            currentKeyProvider = { MusicPlayerState.currentSong?.key },
            formatDur = { formatDuration(it) },
            onSongClick = { song ->
                hapticTick(rvSongs)
                playSong(song)
            },
            onFavoriteClick = { song, heartView ->
                hapticConfirm(heartView)
                val added = toggleFavorite(song)
                if (added) animateHeartPop(heartView)
            },
            onSongLongClick = { song, _ ->
                showAddSongToPlaylistSheet(song)
            }
        )
        rvSongs.adapter = songAdapter

        rvQueue.layoutManager = LinearLayoutManager(this)
        queueAdapter = QueueAdapter(
            dp = { dp(it) },
            onRowClick = { realIndex, item ->
                hapticTick(rvQueue)
                if (item.status == QueueStatus.FAILED) {
                    val errReason = item.note.ifBlank { "Bilinmeyen indirme hatası" }
                    showDarkBottomSheet(
                        item.title,
                        listOf(
                            SheetAction(
                                LucideIcon.ALERT_CIRCLE,
                                "Hata nedeni",
                                errReason
                            ) {},
                            SheetAction(
                                LucideIcon.ROTATE_CCW,
                                "Tekrar dene",
                                "Bu parçayı tekrar indirme sırasına ekle",
                                highlighted = true
                            ) {
                                if (DownloadState.retrySingleItem(applicationContext, realIndex)) {
                                    renderQueueUi(force = true)
                                    if (!DownloadState.isDownloading) startResumeService()
                                }
                            }
                        )
                    )
                } else if (item.note.isNotBlank()) {
                    Toast.makeText(this, "${item.title}: ${item.note}", Toast.LENGTH_SHORT).show()
                }
            }
        )
        rvQueue.adapter = queueAdapter

        rvSearchResults.layoutManager = LinearLayoutManager(this)
        searchResultAdapter = SearchResultAdapter(
            dp = { dp(it) },
            onDownloadClick = { position, item ->
                handleSearchResultClick(position, item)
            }
        )
        rvSearchResults.adapter = searchResultAdapter
    }

    private fun setupAzScroller() {
        azScrollerContainer.removeAllViews()
        azLetters.forEach { letter ->
            val tv = TextView(this).apply {
                text = letter
                textSize = 9.5f
                gravity = Gravity.CENTER
                setTextColor(AppColors.TEXT_DISABLED)
                AppTypography.applyWeight(this, 600)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            azScrollerContainer.addView(tv)
        }

        azScrollerContainer.setOnTouchListener { v, event ->
            val h = v.height
            if (h <= 0 || filteredSongs.isEmpty()) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val ratio = (event.y / h.toFloat()).coerceIn(0f, 0.999f)
                    val idx = (ratio * azLetters.size).toInt().coerceIn(0, azLetters.lastIndex)
                    val letter = azLetters[idx]
                    if (letter != lastAzLetter) {
                        lastAzLetter = letter
                        hapticTick(v)
                        jumpToAzLetter(letter)
                    }
                    showAzBubble(letter)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    lastAzLetter = null
                    handler.removeCallbacks(hideAzBubbleRunnable)
                    handler.postDelayed(hideAzBubbleRunnable, 350L)
                    true
                }
                else -> false
            }
        }
    }

    private fun showAzBubble(letter: String) {
        handler.removeCallbacks(hideAzBubbleRunnable)
        tvAzBubble.text = letter
        if (tvAzBubble.visibility != View.VISIBLE) {
            tvAzBubble.alpha = 0f
            tvAzBubble.visibility = View.VISIBLE
            tvAzBubble.animate().alpha(1f).setDuration(100L).start()
        } else {
            tvAzBubble.alpha = 1f
        }
    }

    private fun jumpToAzLetter(letter: String) {
        val targetPos = filteredSongs.indexOfFirst { song ->
            val source = if (sortMode == SongSortMode.ARTIST_ASC) song.artist else song.title
            val first = source.trim().firstOrNull()?.uppercase(turkishLocale) ?: "#"
            if (letter == "#") {
                first.firstOrNull()?.isLetter() != true
            } else {
                first == letter
            }
        }
        if (targetPos >= 0) {
            songLayoutManager.scrollToPositionWithOffset(targetPos, 0)
        }
    }

    private fun applyPremiumDesignSystem() {
        // Büyük Albüm Kapağını ekran genişliğinin ~%70'ine ayarla
        val screenWidth = resources.displayMetrics.widthPixels
        val coverSize = (screenWidth * 0.70f).toInt().coerceIn(dp(220f).toInt(), dp(320f).toInt())
        fullArtWrapper.layoutParams = (fullArtWrapper.layoutParams as FrameLayout.LayoutParams).apply {
            width = coverSize
            height = coverSize
        }

        // Kartlar (tutarlı 16dp köşe yarıçapı, #14181D zemin, 1dp #1F252C kenarlık)
        searchBarBox.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 16f)
        cardDownloadInput.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 16f)
        cardDownloadProgress.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 16f)
        urlInputBox.background = createCardDrawable(AppColors.BG_PRIMARY, AppColors.BORDER_SUBTLE, 12f)
        ytSearchInputBox.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 14f)
        btnCloseSearchOverlay.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 12f)
        btnRunYoutubeSearch.background = GradientDrawable().apply {
            setColor(AppColors.ACCENT_GREEN)
            cornerRadius = dp(12f)
        }
        btnGoToQueue.background = createCardDrawable(AppColors.ACCENT_GREEN_SOFT, AppColors.ACCENT_GREEN_BORDER, 999f)
        attachPressScale(btnRunYoutubeSearch, 0.94f)

        // Düşük kontrastlı çerçeveli ikincil butonlar
        btnPlayerMenu.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 12f)
        btnDownloaderMenu.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 12f)
        btnSortSongs.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 12f)
        btnCollapsePlayer.background = createCardDrawable(Color.parseColor("#3314181D"), Color.parseColor("#33F2F4F7"), 12f)
        btnFullPlayerMenu.background = createCardDrawable(Color.parseColor("#3314181D"), Color.parseColor("#33F2F4F7"), 12f)
        btnRetryFailed.background = createCardDrawable(AppColors.STATUS_WARNING_BG, AppColors.STATUS_WARNING_BORDER, 999f)

        // Birincil MP3 İndir butonu
        btnDownload.background = GradientDrawable().apply {
            setColor(AppColors.ACCENT_GREEN)
            cornerRadius = dp(12f)
        }
        attachPressScale(btnDownload, 0.97f)

        // Mini Oynatıcı (yarı saydam elevated kart)
        miniPlayerBar.background = GradientDrawable().apply {
            setColor(Color.parseColor("#EE14181D"))
            cornerRadius = dp(16f)
            setStroke(dp(1f).toInt(), AppColors.BORDER_ELEVATED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            miniPlayerBar.elevation = dp(8f)
        }

        // Mini oynatıcı kapak ve avatar yuvarlatma
        val miniArtBg = GradientDrawable().apply {
            cornerRadius = dp(10f)
            setColor(AppColors.BG_ELEVATED)
        }
        ivMiniArt.background = miniArtBg
        ivMiniArt.clipToOutline = true

        // Tam ekran büyük kapak yuvarlatma + gölge
        val fullArtBg = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(Color.parseColor("#1A2322"), Color.parseColor("#11151A"))
        ).apply {
            cornerRadius = dp(20f)
            setStroke(dp(1f).toInt(), AppColors.BORDER_SUBTLE)
        }
        ivAlbumArt.background = fullArtBg
        ivAlbumArt.clipToOutline = true
        defaultArtContainer.background = fullArtBg
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            fullArtWrapper.elevation = dp(16f)
        }

        // Oynat Butonu: Yeşil Glow (0 0 24dp rgba(30,215,96,.35)) + 0.95 basma ölçeği
        playButtonGlowWrapper.background = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = dp(48f)
            colors = intArrayOf(
                Color.parseColor("#591ED760"), // rgba(30,215,96,0.35)
                Color.parseColor("#1F1ED760"),
                Color.TRANSPARENT
            )
        }
        btnPlayPause.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(AppColors.ACCENT_GREEN)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            btnPlayPause.elevation = dp(10f)
            btnPlayPause.outlineSpotShadowColor = Color.parseColor("#591ED760")
        }
        attachPressScale(btnPlayPause, 0.95f)
        attachPressScale(btnMiniPlayPause, 0.93f)

        // A-Z harf balonu
        tvAzBubble.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(AppColors.ACCENT_GREEN)
        }

        // Özel yuvarlak progress barlar (genel ilerleme ve mini player)
        progressBar.progressDrawable = createLinearProgressDrawable(AppColors.BORDER_SUBTLE, AppColors.ACCENT_GREEN, 4f)
        miniProgressBar.progressDrawable = createLinearProgressDrawable(Color.parseColor("#1F252C"), AppColors.ACCENT_GREEN, 2f)

        // Özel SeekBar (sürüklerken büyüyen yuvarlak tutamaç)
        seekBar.progressDrawable = createLinearProgressDrawable(Color.parseColor("#2A323C"), AppColors.ACCENT_GREEN, 4f)
        seekBar.thumb = createSeekThumb(diameterDp = 14f, dragging = false)
        seekBar.thumbOffset = dp(7f).toInt()

        // Tüm sabit Lucide çizgi ikonlarını ata
        btnPlayerMenu.setImageDrawable(LucideDrawable(LucideIcon.MORE_HORIZONTAL, AppColors.TEXT_SECONDARY))
        btnDownloaderMenu.setImageDrawable(LucideDrawable(LucideIcon.SLIDERS, AppColors.TEXT_SECONDARY))
        ivSearchIcon.setImageDrawable(LucideDrawable(LucideIcon.SEARCH, AppColors.TEXT_SECONDARY))
        btnClearSearch.setImageDrawable(LucideDrawable(LucideIcon.X, AppColors.TEXT_SECONDARY))
        ivSortIcon.setImageDrawable(LucideDrawable(LucideIcon.SORT, AppColors.TEXT_SECONDARY))
        ivEmptySongsIcon.setImageDrawable(LucideDrawable(LucideIcon.MUSIC, AppColors.TEXT_DISABLED, 1.6f))
        ivEmptyQueueIcon.setImageDrawable(LucideDrawable(LucideIcon.DOWNLOAD, AppColors.TEXT_DISABLED, 1.6f))

        ivUrlInputIcon.setImageDrawable(LucideDrawable(LucideIcon.SEARCH, AppColors.TEXT_SECONDARY, 1.85f))
        btnClearUrl.setImageDrawable(LucideDrawable(LucideIcon.X, AppColors.TEXT_SECONDARY, 1.9f))
        btnCloseSearchOverlay.setImageDrawable(LucideDrawable(LucideIcon.ARROW_LEFT, AppColors.TEXT_PRIMARY, 2.0f))
        ivYtSearchIcon.setImageDrawable(LucideDrawable(LucideIcon.SEARCH, AppColors.TEXT_SECONDARY, 1.85f))
        btnClearYtSearch.setImageDrawable(LucideDrawable(LucideIcon.X, AppColors.TEXT_SECONDARY, 1.9f))
        btnRunYoutubeSearch.setImageDrawable(LucideDrawable(LucideIcon.SEARCH, AppColors.BG_PRIMARY, 2.1f))
        ivEmptySearchIcon.setImageDrawable(LucideDrawable(LucideIcon.SEARCH, AppColors.TEXT_DISABLED, 1.6f))
        ivDownloadBtnIcon.setImageDrawable(LucideDrawable(LucideIcon.DOWNLOAD, AppColors.BG_PRIMARY, 2.1f))
        ivCancelIcon.setImageDrawable(LucideDrawable(LucideIcon.X, AppColors.STATUS_ERROR, 1.9f))
        ivRetryFailedIcon.setImageDrawable(LucideDrawable(LucideIcon.ROTATE_CCW, AppColors.STATUS_WARNING, 1.9f))

        btnCancel.background = createCardDrawable(AppColors.STATUS_ERROR_BG, AppColors.STATUS_ERROR_BORDER, 12f)

        btnMiniNext.setImageDrawable(LucideDrawable(LucideIcon.SKIP_FORWARD, AppColors.TEXT_PRIMARY, 1.9f))
        btnCollapsePlayer.setImageDrawable(LucideDrawable(LucideIcon.CHEVRON_DOWN, AppColors.TEXT_PRIMARY, 2.0f))
        btnFullPlayerMenu.setImageDrawable(LucideDrawable(LucideIcon.MORE_HORIZONTAL, AppColors.TEXT_PRIMARY))
        ivDefaultArtIcon.setImageDrawable(LucideDrawable(LucideIcon.MUSIC, AppColors.TEXT_DISABLED, 1.5f))
        btnPrev.setImageDrawable(LucideDrawable(LucideIcon.SKIP_BACK, AppColors.TEXT_PRIMARY, 2.0f))
        btnNext.setImageDrawable(LucideDrawable(LucideIcon.SKIP_FORWARD, AppColors.TEXT_PRIMARY, 2.0f))

        tvNowTitle.isSelected = true
        tvSortLabel.text = sortMode.label

        applyTypographyAcrossScreen()
        updateFilterPillStyling()
        updateShuffleAndRepeatIcons()
        updateQueueChipsUi(DownloadState.getStats())
        updatePlayPauseButtons(MusicPlayerState.isPlaying)
    }

    private fun applyTypographyAcrossScreen() {
        // Başlıklar 600-700
        AppTypography.applyWeight(tvPlayerHeaderTitle, 700)
        AppTypography.applyWeight(tvDownloaderHeaderTitle, 700)
        AppTypography.applyWeight(tvNowTitle, 700)
        AppTypography.applyWeight(tvFullFolderSubtitle, 600)
        AppTypography.applyWeight(tvQueueSectionTitle, 600)
        AppTypography.applyWeight(tvDownloadBtnLabel, 600)
        AppTypography.applyWeight(tvOverallLabel, 600)
        AppTypography.applyWeight(tvOverallPercent, 700)
        AppTypography.applyWeight(tvAzBubble, 700)

        // Orta ağırlık (500)
        AppTypography.applyWeight(tvMiniTitle, 500)
        AppTypography.applyWeight(tvFilterAll, 500)
        AppTypography.applyWeight(tvFilterFavorites, 500)
        AppTypography.applyWeight(tvSortLabel, 500)
        AppTypography.applyWeight(tvPauseResumeLabel, 500)
        AppTypography.applyWeight(tvCancelLabel, 500)
        AppTypography.applyWeight(tvRetryFailedLabel, 500)
        AppTypography.applyWeight(tvChipPendingCount, 600)
        AppTypography.applyWeight(tvChipDoneCount, 600)
        AppTypography.applyWeight(tvChipFailedCount, 600)
        AppTypography.applyWeight(tvChipSkippedCount, 600)

        // Normal ağırlık (400) — indirme log kutusu artık monospace değil, normal font!
        AppTypography.applyWeight(tvFolderName, 400)
        AppTypography.applyWeight(tvNowArtist, 400)
        AppTypography.applyWeight(tvMiniArtist, 400)
        AppTypography.applyWeight(tvLog, 400)
        AppTypography.applyWeight(etSearchSong, 400)
        AppTypography.applyWeight(etUrl, 400)
        AppTypography.applyWeight(etSearchYoutube, 400)
        AppTypography.applyWeight(tvSearchStatus, 500)
        AppTypography.applyWeight(btnGoToQueue, 600)
        AppTypography.applyWeight(tvSearchLoading, 400)
        AppTypography.applyWeight(tvEmptySearchResults, 400)
        AppTypography.applyWeight(tvSongCount, 400)
        AppTypography.applyWeight(tvEmptySongs, 400)
        AppTypography.applyWeight(tvEmptyQueue, 400)
        AppTypography.applyWeight(tvCurrentTime, 400)
        AppTypography.applyWeight(tvTotalTime, 400)
        AppTypography.applyWeight(tvTrackIndex, 400)
        AppTypography.applyWeight(tvOverallFraction, 400)
        AppTypography.applyWeight(tvChipPendingLabel, 400)
        AppTypography.applyWeight(tvChipDoneLabel, 400)
        AppTypography.applyWeight(tvChipFailedLabel, 400)
        AppTypography.applyWeight(tvChipSkippedLabel, 400)

        // Tabular-nums tüm süreler ve sayaçlarda
        AppTypography.applyTabular(
            tvSongCount,
            tvCurrentTime,
            tvTotalTime,
            tvTrackIndex,
            tvOverallFraction,
            tvOverallPercent,
            tvChipPendingCount,
            tvChipDoneCount,
            tvChipFailedCount,
            tvChipSkippedCount
        )
    }

    private fun setupDownloader() {
        thread {
            try {
                DownloadState.ensureEngineInitialized(applicationContext)
                if (!DownloadState.isDownloading && !DownloadState.isExtracting) {
                    val stats = DownloadState.getStats()
                    val msg = if (stats[2] > 0) {
                        "Motor hazır. Kuyrukta bekleyen ${stats[2]} şarkı var."
                    } else {
                        "Hazır. Arka planda ve ekran kapalıyken kuyruk indirme desteklenir."
                    }
                    DownloadState.notifyUi(DownloadState.activeItemProgress, msg)
                }
            } catch (e: Exception) {
                DownloadState.notifyUi(0, "Başlatma hatası: ${e.message}")
            }
        }

        btnDownloaderMenu.setOnClickListener {
            hapticTick(it)
            showDownloaderSettingsSheet()
        }

        etUrl.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                val txt = s?.toString().orEmpty()
                btnClearUrl.visibility = if (txt.isNotEmpty()) View.VISIBLE else View.GONE
                updatePrimaryDownloadButtonMode(txt)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnClearUrl.setOnClickListener {
            hapticTick(it)
            etUrl.setText("")
        }

        etUrl.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                btnDownload.performClick()
                true
            } else {
                false
            }
        }

        btnDownload.setOnClickListener {
            hapticConfirm(it)
            if (!DownloadState.isEngineReady) {
                Toast.makeText(this, "Motor hazırlanıyor, lütfen birkaç saniye bekleyin...", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val rawInput = etUrl.text.toString().trim().trim('\'', '"', ' ')
            if (rawInput.isEmpty()) {
                if (DownloadState.hasPendingOrPaused()) {
                    startResumeService()
                } else {
                    Toast.makeText(this, "Şarkı adı yazın veya bir YouTube bağlantısı yapıştırın.", Toast.LENGTH_SHORT).show()
                }
                return@setOnClickListener
            }

            if (isLikelyUrl(rawInput)) {
                var cleanUrl = rawInput
                if (cleanUrl.startsWith("playlist?")) {
                    cleanUrl = "https://music.youtube.com/$cleanUrl"
                } else if (cleanUrl.startsWith("watch?")) {
                    cleanUrl = "https://www.youtube.com/$cleanUrl"
                } else if (!cleanUrl.startsWith("http://") && !cleanUrl.startsWith("https://")) {
                    cleanUrl = "https://$cleanUrl"
                }
                hideKeyboard(etUrl)
                etUrl.setText("")
                val serviceIntent = Intent(this, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_ENQUEUE
                    putExtra(DownloadService.EXTRA_URL, cleanUrl)
                }
                ContextCompat.startForegroundService(this, serviceIntent)
            } else {
                hideKeyboard(etUrl)
                openSearchOverlayAndQuery(rawInput)
            }
        }

        // Arama katmanı kontrolleri
        btnCloseSearchOverlay.setOnClickListener {
            hapticTick(it)
            closeSearchOverlay()
        }
        btnGoToQueue.setOnClickListener {
            hapticTick(it)
            closeSearchOverlay()
        }
        btnClearYtSearch.setOnClickListener {
            hapticTick(it)
            etSearchYoutube.setText("")
            etSearchYoutube.requestFocus()
        }
        etSearchYoutube.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                btnClearYtSearch.visibility = if (!s.isNullOrEmpty()) View.VISIBLE else View.GONE
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        etSearchYoutube.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                btnRunYoutubeSearch.performClick()
                true
            } else {
                false
            }
        }
        btnRunYoutubeSearch.setOnClickListener {
            hapticConfirm(it)
            val q = etSearchYoutube.text.toString().trim()
            if (q.isEmpty()) {
                Toast.makeText(this, "Aramak için bir şarkı veya sanatçı adı yazın.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            hideKeyboard(etSearchYoutube)
            performYoutubeSearch(q)
        }

        btnPauseResume.setOnClickListener {
            hapticTick(it)
            if (DownloadState.isDownloading || DownloadState.isExtracting) {
                val pauseIntent = Intent(this, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_PAUSE
                }
                startService(pauseIntent)
            } else if (DownloadState.hasPendingOrPaused()) {
                startResumeService()
            }
        }

        btnCancel.setOnClickListener {
            hapticTick(it)
            if (DownloadState.isDownloading || DownloadState.isExtracting) {
                val cancelIntent = Intent(this, DownloadService::class.java).apply {
                    action = DownloadService.ACTION_CANCEL
                }
                startService(cancelIntent)
            } else if (DownloadState.hasPendingOrPaused()) {
                DownloadState.clearQueue(applicationContext)
                renderQueueUi(force = true)
            }
        }

        btnRetryFailed.setOnClickListener {
            hapticConfirm(it)
            val count = DownloadState.retryFailedItems(applicationContext)
            if (count > 0) {
                Toast.makeText(this, "$count hatalı şarkı tekrar sıraya alındı", Toast.LENGTH_SHORT).show()
                activeQueueFilter = null
                renderQueueUi(force = true)
                if (!DownloadState.isDownloading) startResumeService()
            }
        }

        chipPending.setOnClickListener { toggleQueueFilter(QueueFilter.PENDING, it) }
        chipDone.setOnClickListener { toggleQueueFilter(QueueFilter.DONE, it) }
        chipFailed.setOnClickListener { toggleQueueFilter(QueueFilter.FAILED, it) }
        chipSkipped.setOnClickListener { toggleQueueFilter(QueueFilter.SKIPPED, it) }
    }

    private fun isLikelyUrl(input: String): Boolean {
        val s = input.trim().lowercase(Locale.ROOT)
        if (s.contains(" ")) return false
        return s.startsWith("http://") ||
            s.startsWith("https://") ||
            s.startsWith("www.") ||
            s.startsWith("youtu.be/") ||
            s.startsWith("youtube.com/") ||
            s.startsWith("music.youtube.com/") ||
            s.startsWith("m.youtube.com/") ||
            s.startsWith("playlist?") ||
            s.startsWith("watch?") ||
            s.contains("youtube.com/") ||
            s.contains("youtu.be/")
    }

    private fun updatePrimaryDownloadButtonMode(input: String) {
        val trimmed = input.trim()
        val searchMode = trimmed.isNotEmpty() && !isLikelyUrl(trimmed)
        if (searchMode) {
            tvDownloadBtnLabel.text = "YouTube'da Ara"
            ivDownloadBtnIcon.setImageDrawable(LucideDrawable(LucideIcon.SEARCH, AppColors.BG_PRIMARY, 2.1f))
        } else {
            tvDownloadBtnLabel.text = "MP3 İndir"
            ivDownloadBtnIcon.setImageDrawable(LucideDrawable(LucideIcon.DOWNLOAD, AppColors.BG_PRIMARY, 2.1f))
        }
    }

    private fun openSearchOverlayAndQuery(query: String) {
        etSearchYoutube.setText(query)
        etSearchYoutube.setSelection(query.length)
        btnClearYtSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
        btnGoToQueue.visibility = View.GONE

        if (!isSearchOverlayOpen) {
            isSearchOverlayOpen = true
            searchResultsOverlay.visibility = View.VISIBLE
            searchResultsOverlay.alpha = 0f
            searchResultsOverlay.translationY = dp(24f)
            searchResultsOverlay.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(200L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        }
        performYoutubeSearch(query)
    }

    private fun closeSearchOverlay() {
        if (!isSearchOverlayOpen) return
        isSearchOverlayOpen = false
        hideKeyboard(etSearchYoutube)
        try {
            YoutubeDL.getInstance().destroyProcessById(searchProcessId)
        } catch (_: Exception) {
        }
        searchResultsOverlay.animate()
            .alpha(0f)
            .translationY(dp(20f))
            .setDuration(170L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                searchResultsOverlay.visibility = View.GONE
                searchResultsOverlay.alpha = 1f
                searchResultsOverlay.translationY = 0f
            }
            .start()
        renderQueueUi(force = true)
    }

    private fun performYoutubeSearch(query: String) {
        val token = searchRequestCounter.incrementAndGet()
        tvSearchStatus.text = "\"$query\" aranıyor..."
        tvSearchLoading.text = "YouTube'da aranıyor..."
        searchLoadingView.visibility = View.VISIBLE
        emptySearchResultsView.visibility = View.GONE
        rvSearchResults.visibility = View.GONE
        searchResultAdapter.submitList(emptyList())

        thread {
            try {
                try {
                    YoutubeDL.getInstance().destroyProcessById(searchProcessId)
                } catch (_: Exception) {
                }

                DownloadState.ensureEngineInitialized(applicationContext)
                val cleanQuery = query.replace("\n", " ").trim()
                val request = YoutubeDLRequest("ytsearch10:$cleanQuery").apply {
                    addOption("--flat-playlist")
                    addOption("--ignore-errors")
                    addOption("--no-check-certificates")
                    addOption("--force-ipv4")
                    addOption("--no-warnings")
                    addOption("--print", "%(id)s|||%(title)s|||%(channel)s|||%(uploader)s|||%(duration_string)s")
                }

                val response = YoutubeDL.getInstance().execute(request, searchProcessId)
                if (token != searchRequestCounter.get()) return@thread

                val downloadDir = DuplicateTracker.getDownloadDir()
                val existingMp3s = DuplicateTracker.getExistingMp3NormalizedNames(downloadDir)
                val queuedIds = DownloadState.getQueueSnapshot()
                    .mapNotNull { it.videoId.takeIf { id -> id.isNotBlank() } }
                    .toSet()

                val results = mutableListOf<SearchResultItem>()
                val seenIds = mutableSetOf<String>()

                response.out.orEmpty().lineSequence().forEach { rawLine ->
                    val line = rawLine.trim()
                    if (!line.contains("|||")) return@forEach
                    val parts = line.split("|||")
                    val vid = parts.getOrNull(0)?.trim().orEmpty()
                    val title = parts.getOrNull(1)?.trim().orEmpty()
                    val channelRaw = parts.getOrNull(2)?.trim().orEmpty()
                    val uploaderRaw = parts.getOrNull(3)?.trim().orEmpty()
                    val durationRaw = parts.getOrNull(4)?.trim().orEmpty()

                    if (vid.isBlank() || vid.equals("NA", ignoreCase = true)) return@forEach
                    if (vid.startsWith("UC") || vid.startsWith("PL") || vid.length !in 8..16) return@forEach
                    if (!seenIds.add(vid)) return@forEach
                    if (title.isBlank() || title.equals("NA", ignoreCase = true)) return@forEach
                    if (title.equals("[Deleted video]", ignoreCase = true) ||
                        title.equals("[Private video]", ignoreCase = true)
                    ) {
                        return@forEach
                    }

                    val channel = when {
                        channelRaw.isNotBlank() && !channelRaw.equals("NA", ignoreCase = true) -> channelRaw
                        uploaderRaw.isNotBlank() && !uploaderRaw.equals("NA", ignoreCase = true) -> uploaderRaw
                        else -> "YouTube"
                    }
                    val duration = if (durationRaw.isNotBlank() && !durationRaw.equals("NA", ignoreCase = true)) {
                        durationRaw
                    } else {
                        ""
                    }

                    val itemState = when {
                        DuplicateTracker.isAlreadyDownloaded(applicationContext, downloadDir, vid, title, existingMp3s) ->
                            SearchItemState.EXISTS
                        queuedIds.contains(vid) ->
                            SearchItemState.QUEUED
                        else ->
                            SearchItemState.READY
                    }

                    results.add(
                        SearchResultItem(
                            videoId = vid,
                            title = title,
                            channel = channel,
                            duration = duration,
                            url = "https://www.youtube.com/watch?v=$vid",
                            state = itemState
                        )
                    )
                }

                runOnUiThread {
                    if (token != searchRequestCounter.get()) return@runOnUiThread
                    searchLoadingView.visibility = View.GONE
                    if (results.isEmpty()) {
                        tvSearchStatus.text = "Sonuç bulunamadı"
                        tvEmptySearchResults.text = "\"$cleanQuery\" için YouTube'da şarkı bulunamadı."
                        emptySearchResultsView.visibility = View.VISIBLE
                        rvSearchResults.visibility = View.GONE
                    } else {
                        tvSearchStatus.text = "${results.size} sonuç bulundu"
                        emptySearchResultsView.visibility = View.GONE
                        rvSearchResults.visibility = View.VISIBLE
                        searchResultAdapter.submitList(results)
                        rvSearchResults.alpha = 0f
                        rvSearchResults.translationY = dp(8f)
                        rvSearchResults.animate()
                            .alpha(1f)
                            .translationY(0f)
                            .setDuration(200L)
                            .setInterpolator(DecelerateInterpolator())
                            .start()
                    }
                }
            } catch (e: Exception) {
                if (token != searchRequestCounter.get()) return@thread
                val msg = e.message?.lineSequence()?.lastOrNull { it.isNotBlank() }?.take(120) ?: "Arama başarısız oldu"
                runOnUiThread {
                    if (token != searchRequestCounter.get()) return@runOnUiThread
                    searchLoadingView.visibility = View.GONE
                    tvSearchStatus.text = "Arama hatası"
                    tvEmptySearchResults.text = "Arama sırasında hata oluştu: $msg"
                    emptySearchResultsView.visibility = View.VISIBLE
                    rvSearchResults.visibility = View.GONE
                }
            }
        }
    }

    private fun handleSearchResultClick(position: Int, item: SearchResultItem) {
        when (item.state) {
            SearchItemState.EXISTS -> {
                hapticTick(rvSearchResults)
                Toast.makeText(this, "Bu şarkı zaten indirilenlerde mevcut.", Toast.LENGTH_SHORT).show()
                return
            }
            SearchItemState.QUEUED -> {
                hapticTick(rvSearchResults)
                Toast.makeText(this, "Bu şarkı zaten indirme kuyruğunda.", Toast.LENGTH_SHORT).show()
                return
            }
            SearchItemState.READY -> {
                hapticConfirm(rvSearchResults)
                val dir = DuplicateTracker.getDownloadDir()
                if (!dir.exists()) dir.mkdirs()

                val qItem = QueueItem(
                    videoId = item.videoId,
                    title = item.title,
                    url = item.url
                )
                val (added, existing, _) = DownloadState.addItemsDeduplicated(
                    applicationContext,
                    listOf(qItem),
                    dir
                )

                if (existing > 0 && added == 0) {
                    item.state = SearchItemState.EXISTS
                    searchResultAdapter.notifyItemChanged(position)
                    Toast.makeText(this, "Bu şarkı zaten mevcut.", Toast.LENGTH_SHORT).show()
                    return
                }

                searchResultAdapter.markQueued(position)
                btnGoToQueue.visibility = View.VISIBLE
                etUrl.setText("")
                DownloadState.notifyUi(
                    DownloadState.activeItemProgress,
                    "Kuyruğa eklendi: ${item.title}"
                )
                Toast.makeText(this, "İndirme kuyruğuna eklendi: ${item.title}", Toast.LENGTH_SHORT).show()

                if (!DownloadState.isDownloading && !DownloadState.isExtracting) {
                    startResumeService()
                }
            }
        }
    }

    private fun hideKeyboard(view: View) {
        try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.hideSoftInputFromWindow(view.windowToken, 0)
        } catch (_: Exception) {
        }
    }

    private fun toggleQueueFilter(filter: QueueFilter, view: View) {
        hapticTick(view)
        activeQueueFilter = if (activeQueueFilter == filter) null else filter
        renderQueueUi(force = true)
    }

    private fun triggerNightlyUpdate() {
        if (DownloadState.isDownloading || DownloadState.isExtracting) {
            Toast.makeText(this, "İndirme devam ederken motor güncellenemez.", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Nightly motor güncellemesi başlatıldı...", Toast.LENGTH_SHORT).show()
        DownloadState.notifyUi(0, "yt-dlp Nightly kanalı güncelleniyor, lütfen bekleyin...")
        thread {
            try {
                DownloadState.ensureEngineInitialized(applicationContext)
                val status = YoutubeDL.getInstance().updateYoutubeDL(
                    applicationContext,
                    YoutubeDL.UpdateChannel.NIGHTLY
                )
                val resultText = when (status) {
                    YoutubeDL.UpdateStatus.DONE -> "Güncelleme tamamlandı (Nightly)."
                    YoutubeDL.UpdateStatus.ALREADY_UP_TO_DATE -> "Motor zaten en güncel Nightly sürümünde."
                    else -> "Güncelleme sonucu: $status"
                }
                DownloadState.notifyUi(0, resultText)
                runOnUiThread {
                    Toast.makeText(this, resultText, Toast.LENGTH_SHORT).show()
                }
            } catch (e: Exception) {
                val err = "Güncelleme hatası: ${e.message}"
                DownloadState.notifyUi(0, err)
            }
        }
    }

    private fun startResumeService() {
        val resumeIntent = Intent(this, DownloadService::class.java).apply {
            action = DownloadService.ACTION_RESUME
        }
        ContextCompat.startForegroundService(this, resumeIntent)
    }

    private fun updateDownloaderOverallUi() {
        val (processed, total, progress1000) = DownloadState.getOverallProgressTriple()
        val pct = progress1000 / 10
        tvOverallFraction.text = "$processed / $total"
        tvOverallPercent.text = "%$pct"
        progressBar.progress = progress1000

        val isActive = DownloadState.isDownloading || DownloadState.isExtracting
        val hasLeft = DownloadState.hasPendingOrPaused()
        tvOverallLabel.text = when {
            DownloadState.isExtracting -> "Liste okunuyor"
            DownloadState.isDownloading -> "Genel ilerleme"
            hasLeft -> "Duraklatıldı"
            total > 0 && processed >= total -> "Tamamlandı"
            else -> "Genel ilerleme"
        }

        // Duraklat ve İptal sadece indirme başlayınca veya duraklatılmış bekleyen varsa belirsin
        val showSecondary = isActive || hasLeft
        if (showSecondary && activeDownloadControls.visibility != View.VISIBLE) {
            activeDownloadControls.alpha = 0f
            activeDownloadControls.visibility = View.VISIBLE
            activeDownloadControls.animate().alpha(1f).setDuration(180L).start()
        } else if (!showSecondary && activeDownloadControls.visibility == View.VISIBLE) {
            activeDownloadControls.visibility = View.GONE
        }

        if (isActive) {
            tvPauseResumeLabel.text = "Duraklat"
            tvPauseResumeLabel.setTextColor(AppColors.STATUS_WARNING)
            ivPauseResumeIcon.setImageDrawable(LucideDrawable(LucideIcon.PAUSE, AppColors.STATUS_WARNING, 1.9f))
            btnPauseResume.background = createCardDrawable(AppColors.STATUS_WARNING_BG, AppColors.STATUS_WARNING_BORDER, 12f)
        } else {
            tvPauseResumeLabel.text = "Devam et"
            tvPauseResumeLabel.setTextColor(AppColors.ACCENT_GREEN)
            ivPauseResumeIcon.setImageDrawable(LucideDrawable(LucideIcon.PLAY, AppColors.ACCENT_GREEN, 1.9f))
            btnPauseResume.background = createCardDrawable(AppColors.ACCENT_GREEN_SOFT, AppColors.ACCENT_GREEN_BORDER, 12f)
        }
    }

    private fun updateQueueChipsUi(stats: IntArray) {
        val done = stats[1]
        val pending = stats[2]
        val skipped = stats[3]
        val failed = stats[4]

        tvChipPendingCount.text = pending.toString()
        tvChipDoneCount.text = done.toString()
        tvChipFailedCount.text = failed.toString()
        tvChipSkippedCount.text = skipped.toString()

        styleChip(
            chipPending, ivChipPending, tvChipPendingCount, tvChipPendingLabel,
            icon = LucideIcon.CLOCK,
            selected = activeQueueFilter == QueueFilter.PENDING,
            accentColor = AppColors.ACCENT_GREEN,
            accentBg = AppColors.ACCENT_GREEN_SOFT,
            accentBorder = AppColors.ACCENT_GREEN_BORDER
        )
        styleChip(
            chipDone, ivChipDone, tvChipDoneCount, tvChipDoneLabel,
            icon = LucideIcon.CHECK_CIRCLE,
            selected = activeQueueFilter == QueueFilter.DONE,
            accentColor = AppColors.ACCENT_GREEN,
            accentBg = AppColors.ACCENT_GREEN_SOFT,
            accentBorder = AppColors.ACCENT_GREEN_BORDER
        )
        styleChip(
            chipFailed, ivChipFailed, tvChipFailedCount, tvChipFailedLabel,
            icon = LucideIcon.ALERT_CIRCLE,
            selected = activeQueueFilter == QueueFilter.FAILED,
            accentColor = AppColors.STATUS_ERROR,
            accentBg = AppColors.STATUS_ERROR_BG,
            accentBorder = AppColors.STATUS_ERROR_BORDER,
            passiveIconTint = if (failed > 0) AppColors.STATUS_ERROR else AppColors.TEXT_SECONDARY
        )
        styleChip(
            chipSkipped, ivChipSkipped, tvChipSkippedCount, tvChipSkippedLabel,
            icon = LucideIcon.SKIP_ITEM,
            selected = activeQueueFilter == QueueFilter.SKIPPED,
            accentColor = AppColors.TEXT_PRIMARY,
            accentBg = AppColors.BG_ELEVATED,
            accentBorder = AppColors.BORDER_ELEVATED
        )
    }

    private fun styleChip(
        box: LinearLayout,
        iconView: ImageView,
        countTv: TextView,
        labelTv: TextView,
        icon: LucideIcon,
        selected: Boolean,
        accentColor: Int,
        accentBg: Int,
        accentBorder: Int,
        passiveIconTint: Int = AppColors.TEXT_SECONDARY
    ) {
        if (selected) {
            box.background = createCardDrawable(accentBg, accentBorder, 12f)
            iconView.setImageDrawable(LucideDrawable(icon, accentColor, 1.9f))
            countTv.setTextColor(accentColor)
            labelTv.setTextColor(accentColor)
        } else {
            box.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 12f)
            iconView.setImageDrawable(LucideDrawable(icon, passiveIconTint, 1.8f))
            countTv.setTextColor(AppColors.TEXT_PRIMARY)
            labelTv.setTextColor(AppColors.TEXT_SECONDARY)
        }
    }

    private fun renderQueueUi(force: Boolean) {
        val rev = DownloadState.queueRevision
        if (!force && rev == renderedQueueRevision) return
        renderedQueueRevision = rev

        val allEntries = DownloadState.getQueueSnapshotWithIndices()
        val stats = DownloadState.getStats()
        val total = stats[0]
        val failed = stats[4]

        updateDownloaderOverallUi()
        updateQueueChipsUi(stats)

        // "Hataları dene" sadece hata varsa görünsün
        btnRetryFailed.visibility = if (failed > 0) View.VISIBLE else View.GONE

        val displayList = when (activeQueueFilter) {
            QueueFilter.PENDING -> allEntries.filter {
                it.second.status == QueueStatus.DOWNLOADING ||
                    it.second.status == QueueStatus.PAUSED ||
                    it.second.status == QueueStatus.PENDING
            }
            QueueFilter.DONE -> allEntries.filter { it.second.status == QueueStatus.DONE }
            QueueFilter.FAILED -> allEntries.filter { it.second.status == QueueStatus.FAILED }
            QueueFilter.SKIPPED -> allEntries.filter { it.second.status == QueueStatus.SKIPPED }
            null -> {
                // Varsayılan görünüm: "Zaten mevcut" gizlenir; aktif indirilen ve bekleyenler üstte görünür!
                allEntries
                    .filter { it.second.status != QueueStatus.SKIPPED }
                    .sortedBy { (_, item) ->
                        when (item.status) {
                            QueueStatus.DOWNLOADING -> 0
                            QueueStatus.PAUSED -> 1
                            QueueStatus.PENDING -> 2
                            QueueStatus.FAILED -> 3
                            QueueStatus.DONE -> 4
                            QueueStatus.SKIPPED -> 5
                        }
                    }
            }
        }

        tvQueueSectionTitle.text = when (activeQueueFilter) {
            QueueFilter.PENDING -> "Bekleyenler"
            QueueFilter.DONE -> "İndirilenler"
            QueueFilter.FAILED -> "Hatalı parçalar"
            QueueFilter.SKIPPED -> "Zaten mevcut olanlar"
            null -> "Aktif kuyruk"
        }

        queueAdapter.submitList(displayList)

        if (displayList.isEmpty()) {
            rvQueue.visibility = View.GONE
            emptyQueueView.visibility = View.VISIBLE
            tvEmptyQueue.text = when {
                total == 0 -> "İndirmek için yukarıya bir şarkı veya liste bağlantısı yapıştırın."
                activeQueueFilter == null && stats[3] > 0 ->
                    "Tüm parçalar klasörde zaten mevcut. Görmek için Mevcut filtresine dokunun."
                activeQueueFilter == QueueFilter.FAILED -> "Hatalı parça bulunmuyor."
                activeQueueFilter == QueueFilter.DONE -> "Henüz tamamlanan yeni parça yok."
                activeQueueFilter == QueueFilter.PENDING -> "Sırada bekleyen parça yok."
                else -> "Bu filtrede gösterilecek parça yok."
            }
        } else {
            emptyQueueView.visibility = View.GONE
            rvQueue.visibility = View.VISIBLE
        }
    }

    private fun setupPlayerControls() {
        tabPlayer.setOnClickListener {
            hapticTick(it)
            switchTab(showPlayer = true, animate = true)
        }
        tabDownloader.setOnClickListener {
            hapticTick(it)
            switchTab(showPlayer = false, animate = true)
        }

        btnPlayerMenu.setOnClickListener {
            hapticTick(it)
            showPlayerOverflowSheet()
        }
        btnFullPlayerMenu.setOnClickListener {
            hapticTick(it)
            showPlayerOverflowSheet()
        }

        btnSortSongs.setOnClickListener {
            hapticTick(it)
            showSortBottomSheet()
        }

        miniPlayerBar.setOnClickListener {
            hapticTick(it)
            openFullPlayer()
        }
        btnCollapsePlayer.setOnClickListener {
            hapticTick(it)
            closeFullPlayer()
        }

        btnMiniPlayPause.setOnClickListener {
            hapticTick(it)
            togglePlayPause()
        }
        btnMiniNext.setOnClickListener {
            hapticTick(it)
            playNextSong()
        }

        btnNowFavorite.setOnClickListener {
            val song = MusicPlayerState.currentSong
            if (song == null) {
                Toast.makeText(this, "Önce bir şarkı seçin.", Toast.LENGTH_SHORT).show()
            } else {
                hapticConfirm(it)
                val added = toggleFavorite(song)
                if (added) animateHeartPop(btnNowFavorite)
            }
        }

        btnFilterAll.setOnClickListener {
            hapticTick(it)
            if (showFavoritesOnly) {
                showFavoritesOnly = false
                updateFilterPillStyling()
                filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), animateList = true)
            }
        }

        btnFilterFavorites.setOnClickListener {
            hapticTick(it)
            if (!showFavoritesOnly) {
                showFavoritesOnly = true
                updateFilterPillStyling()
                filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), animateList = true)
            }
        }

        btnClearSearch.setOnClickListener {
            hapticTick(it)
            etSearchSong.setText("")
        }

        btnPlayPause.setOnClickListener {
            hapticTick(it)
            togglePlayPause()
        }
        btnNext.setOnClickListener {
            hapticTick(it)
            playNextSong()
        }
        btnPrev.setOnClickListener {
            hapticTick(it)
            playPreviousSong()
        }

        btnShuffle.setOnClickListener {
            hapticTick(it)
            MusicPlayerState.isShuffleOn = !MusicPlayerState.isShuffleOn
            updateShuffleAndRepeatIcons()
            Toast.makeText(
                this,
                if (MusicPlayerState.isShuffleOn) "Karışık çalma açık" else "Karışık çalma kapalı",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnRepeat.setOnClickListener {
            hapticTick(it)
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
                sb?.let {
                    hapticTick(it)
                    it.thumb = createSeekThumb(diameterDp = 22f, dragging = true)
                    it.thumbOffset = dp(11f).toInt()
                }
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                isUserSeeking = false
                sb?.let {
                    it.thumb = createSeekThumb(diameterDp = 14f, dragging = false)
                    it.thumbOffset = dp(7f).toInt()
                }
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
                val query = s?.toString().orEmpty()
                btnClearSearch.visibility = if (query.isNotEmpty()) View.VISIBLE else View.GONE
                filterAndRenderSongs(query)
            }
            override fun afterTextChanged(s: Editable?) {}
        })
    }

    private fun openFullPlayer() {
        if (isFullPlayerOpen) return
        isFullPlayerOpen = true
        syncPlayerUiFromService()
        fullPlayerOverlay.visibility = View.VISIBLE
        fullPlayerOverlay.translationY = dp(48f)
        fullPlayerOverlay.alpha = 0f
        fullPlayerOverlay.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun closeFullPlayer() {
        if (!isFullPlayerOpen) return
        isFullPlayerOpen = false
        fullPlayerOverlay.animate()
            .translationY(dp(40f))
            .alpha(0f)
            .setDuration(180L)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                fullPlayerOverlay.visibility = View.GONE
                fullPlayerOverlay.translationY = 0f
                fullPlayerOverlay.alpha = 1f
            }
            .start()
    }

    private fun showPlayerOverflowSheet() {
        val items = listOf(
            SheetAction(LucideIcon.FOLDER, "Yeni liste oluştur", "Örneğin Spor Şarkıları gibi özel liste aç", highlighted = true) {
                showCreatePlaylistDialog()
            },
            SheetAction(LucideIcon.MUSIC, "Listeleri yönet", "Mevcut listeleri görüntüle, adını değiştir veya sil") {
                showManagePlaylistsSheet()
            },
            SheetAction(LucideIcon.FOLDER, "Klasör seç", "Müzik taranacak klasörü değiştir") {
                folderPickerLauncher.launch(null)
            },
            SheetAction(LucideIcon.REFRESH, "Listeyi yenile", "Seçili klasörü yeniden tara") {
                loadSongsFromSelectedFolder()
                Toast.makeText(this, "Klasör yenilendi", Toast.LENGTH_SHORT).show()
            },
            SheetAction(LucideIcon.SORT, "Sıralama (${sortMode.label})", "Ad, sanatçı veya eklenme tarihine göre sırala") {
                showSortBottomSheet()
            },
            SheetAction(LucideIcon.CLOUD_DOWNLOAD, "Nightly motorunu güncelle", "YouTube indirme motorunu en son sürüme çek") {
                triggerNightlyUpdate()
            }
        )
        showDarkBottomSheet("Müzik Çalar", items)
    }

    private fun showDownloaderSettingsSheet() {
        val items = listOf(
            SheetAction(LucideIcon.CLOUD_DOWNLOAD, "Nightly motorunu güncelle", "YouTube 403 engellerini aşmak için motoru güncelle") {
                triggerNightlyUpdate()
            },
            SheetAction(LucideIcon.TRASH, "Kuyruğu temizle", "Kuyruktaki tüm öğeleri listeden kaldır") {
                if (DownloadState.isDownloading || DownloadState.isExtracting) {
                    Toast.makeText(this, "Önce indirmeyi duraklatın veya iptal edin.", Toast.LENGTH_SHORT).show()
                } else {
                    DownloadState.clearQueue(applicationContext)
                    activeQueueFilter = null
                    renderQueueUi(force = true)
                }
            }
        )
        showDarkBottomSheet("İndirici ayarları", items)
    }

    private fun showSortBottomSheet() {
        val items = listOf(
            SheetAction(
                if (sortMode == SongSortMode.TITLE_ASC) LucideIcon.CHECK_CIRCLE else LucideIcon.SORT,
                "Ad (A–Z)",
                "Şarkı adına göre alfabetik sırala",
                highlighted = sortMode == SongSortMode.TITLE_ASC
            ) { setSortMode(SongSortMode.TITLE_ASC) },
            SheetAction(
                if (sortMode == SongSortMode.ARTIST_ASC) LucideIcon.CHECK_CIRCLE else LucideIcon.SORT,
                "Sanatçı (A–Z)",
                "Sanatçı adına göre alfabetik sırala",
                highlighted = sortMode == SongSortMode.ARTIST_ASC
            ) { setSortMode(SongSortMode.ARTIST_ASC) },
            SheetAction(
                if (sortMode == SongSortMode.DATE_DESC) LucideIcon.CHECK_CIRCLE else LucideIcon.CLOCK,
                "Eklenme tarihi",
                "En son indirilen veya eklenen şarkılar üstte",
                highlighted = sortMode == SongSortMode.DATE_DESC
            ) { setSortMode(SongSortMode.DATE_DESC) }
        )
        showDarkBottomSheet("Sıralama", items)
    }

    private data class SheetAction(
        val icon: LucideIcon,
        val title: String,
        val subtitle: String,
        val highlighted: Boolean = false,
        val onClick: () -> Unit
    )

    private fun showDarkBottomSheet(headerTitle: String, actions: List<SheetAction>) {
        val dialog = BottomSheetDialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(AppColors.BG_CARD)
                cornerRadii = floatArrayOf(
                    dp(20f), dp(20f), dp(20f), dp(20f),
                    0f, 0f, 0f, 0f
                )
                setStroke(dp(1f).toInt(), AppColors.BORDER_SUBTLE)
            }
            setPadding(dp(16f).toInt(), dp(12f).toInt(), dp(16f).toInt(), dp(24f).toInt())
        }

        val handle = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(36f).toInt(), dp(4f).toInt()).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(16f).toInt()
            }
            background = GradientDrawable().apply {
                setColor(AppColors.BORDER_ELEVATED)
                cornerRadius = dp(999f)
            }
        }
        container.addView(handle)

        val tvHeader = TextView(this).apply {
            text = headerTitle
            textSize = 16f
            setTextColor(AppColors.TEXT_PRIMARY)
            AppTypography.applyWeight(this, 600)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12f).toInt()
                marginStart = dp(4f).toInt()
            }
        }
        container.addView(tvHeader)

        actions.forEach { act ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f).toInt(), dp(12f).toInt(), dp(12f).toInt(), dp(12f).toInt())
                background = if (act.highlighted) {
                    createCardDrawable(AppColors.ACCENT_GREEN_SOFT, AppColors.ACCENT_GREEN_BORDER, 12f)
                } else {
                    createCardDrawable(AppColors.BG_PRIMARY, AppColors.BORDER_SUBTLE, 12f)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(8f).toInt()
                }
                setOnClickListener {
                    hapticTick(this)
                    dialog.dismiss()
                    act.onClick()
                }
            }

            val iv = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(20f).toInt(), dp(20f).toInt()).apply {
                    marginEnd = dp(12f).toInt()
                }
                setImageDrawable(
                    LucideDrawable(
                        act.icon,
                        if (act.highlighted) AppColors.ACCENT_GREEN else AppColors.TEXT_SECONDARY,
                        1.9f
                    )
                )
            }

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val tvT = TextView(this).apply {
                text = act.title
                textSize = 14f
                setTextColor(if (act.highlighted) AppColors.ACCENT_GREEN else AppColors.TEXT_PRIMARY)
                AppTypography.applyWeight(this, 500)
            }

            val tvS = TextView(this).apply {
                text = act.subtitle
                textSize = 12f
                setTextColor(AppColors.TEXT_SECONDARY)
                AppTypography.applyWeight(this, 400)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(2f).toInt()
                }
            }

            col.addView(tvT)
            col.addView(tvS)
            row.addView(iv)
            row.addView(col)
            container.addView(row)
        }

        dialog.setContentView(container)
        dialog.window?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
            ?.setBackgroundColor(Color.TRANSPARENT)
        dialog.show()
    }

    private fun loadSortModeFromPrefs() {
        val saved = getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .getString("sort_mode", SongSortMode.TITLE_ASC.name)
        sortMode = try {
            SongSortMode.valueOf(saved ?: SongSortMode.TITLE_ASC.name)
        } catch (_: Exception) {
            SongSortMode.TITLE_ASC
        }
    }

    private fun setSortMode(mode: SongSortMode) {
        sortMode = mode
        tvSortLabel.text = mode.label
        getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("sort_mode", mode.name)
            .apply()
        filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), animateList = true)
    }

    private fun updateShuffleAndRepeatIcons() {
        btnShuffle.setImageDrawable(
            LucideDrawable(
                LucideIcon.SHUFFLE,
                if (MusicPlayerState.isShuffleOn) AppColors.ACCENT_GREEN else AppColors.TEXT_SECONDARY,
                1.9f
            )
        )
        val repeatIcon = if (MusicPlayerState.repeatMode == 2) LucideIcon.REPEAT_ONE else LucideIcon.REPEAT
        val repeatColor = if (MusicPlayerState.repeatMode == 0) AppColors.TEXT_SECONDARY else AppColors.ACCENT_GREEN
        btnRepeat.setImageDrawable(LucideDrawable(repeatIcon, repeatColor, 1.9f))
    }

    private fun updateFullPlayerAmbientGradient(song: SongItem?, cover: Bitmap?) {
        val key = song?.key
        if (key == lastAmbientSongKey && key != null) return
        lastAmbientSongKey = key

        val targetColor = if (cover != null) {
            CoverPalette.extractAmbientTopColor(cover)
        } else if (song != null) {
            CoverPalette.avatarColorFor(song.title)
        } else {
            Color.parseColor("#131A17")
        }

        val startColor = currentAmbientColor
        currentAmbientColor = targetColor

        ValueAnimator.ofObject(ArgbEvaluator(), startColor, targetColor).apply {
            duration = 320L
            addUpdateListener { anim ->
                val c = anim.animatedValue as Int
                fullPlayerOverlay.background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(c, AppColors.BG_PRIMARY, AppColors.BG_PRIMARY)
                )
            }
            start()
        }
    }

    private fun syncPlayerUiFromService() {
        val song = MusicPlayerState.currentSong
        val highResCover = MusicPlayerState.currentHighResCover ?: song?.coverThumb
        val isPlaying = MusicPlayerState.isPlaying

        updateShuffleAndRepeatIcons()
        updatePlayPauseButtons(isPlaying)
        updateMiniPlayerVisibility()
        updateFullPlayerAmbientGradient(song, highResCover)

        if (song != null) {
            tvNowTitle.text = song.title
            tvNowArtist.text = song.artist
            tvMiniTitle.text = song.title
            tvMiniArtist.text = song.artist
            updateNowFavoriteIcon()

            val posIndex = filteredSongs.indexOfFirst { it.key == song.key }
            tvTrackIndex.text = if (posIndex >= 0) "${posIndex + 1} / ${filteredSongs.size}" else ""

            if (highResCover != null) {
                ivAlbumArt.setImageBitmap(highResCover)
                ivAlbumArt.visibility = View.VISIBLE
                defaultArtContainer.visibility = View.GONE
            } else {
                ivAlbumArt.visibility = View.GONE
                defaultArtContainer.visibility = View.VISIBLE
            }

            if (song.coverThumb != null) {
                ivMiniArt.setImageBitmap(song.coverThumb)
                ivMiniArt.visibility = View.VISIBLE
                tvMiniAvatar.visibility = View.GONE
            } else {
                ivMiniArt.visibility = View.GONE
                tvMiniAvatar.visibility = View.VISIBLE
                tvMiniAvatar.background = GradientDrawable().apply {
                    cornerRadius = dp(10f)
                    setColor(CoverPalette.avatarColorFor(song.title))
                }
                tvMiniAvatar.text = song.title.trim().firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "M"
            }

            val total = MusicPlayerState.totalDurationMs
            val currentPos = MusicPlayerState.getCurrentPositionMs()
            if (total > 0) {
                seekBar.max = total
                tvTotalTime.text = formatDuration(total.toLong())
                miniProgressBar.progress = ((currentPos.toFloat() / total.toFloat()) * 1000f).toInt().coerceIn(0, 1000)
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
            defaultArtContainer.visibility = View.VISIBLE
            seekBar.progress = 0
            miniProgressBar.progress = 0
            tvCurrentTime.text = "00:00"
            tvTotalTime.text = "00:00"
            updateNowFavoriteIcon()
        }

        songAdapter.notifyDataSetChanged()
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

    private fun toggleFavorite(song: SongItem): Boolean {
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
        return added
    }

    private fun updateNowFavoriteIcon() {
        val song = MusicPlayerState.currentSong
        val fav = song != null && isFavorite(song)
        btnNowFavorite.setImageDrawable(
            LucideDrawable(
                if (fav) LucideIcon.HEART_FILLED else LucideIcon.HEART_OUTLINE,
                if (fav) AppColors.ACCENT_GREEN else AppColors.TEXT_SECONDARY,
                2.0f
            )
        )
        val inAnyPlaylist = song != null && playlistsMap.values.any { it.contains(song.key) }
        btnNowAddToPlaylist?.setImageDrawable(
            LucideDrawable(
                LucideIcon.LIST_PLUS,
                if (inAnyPlaylist) AppColors.ACCENT_GREEN else AppColors.TEXT_SECONDARY,
                2.0f
            )
        )
    }

    private fun updateFilterPillStyling() {
        if (!showFavoritesOnly) {
            btnFilterAll.background = createCardDrawable(AppColors.ACCENT_GREEN_PILL, AppColors.ACCENT_GREEN_BORDER, 999f)
            tvFilterAll.setTextColor(AppColors.ACCENT_GREEN)
            AppTypography.applyWeight(tvFilterAll, 600)

            btnFilterFavorites.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 999f)
            tvFilterFavorites.setTextColor(AppColors.TEXT_SECONDARY)
            AppTypography.applyWeight(tvFilterFavorites, 400)
            ivFilterFavIcon.setImageDrawable(LucideDrawable(LucideIcon.HEART_OUTLINE, AppColors.TEXT_SECONDARY, 1.9f))
        } else {
            btnFilterAll.background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 999f)
            tvFilterAll.setTextColor(AppColors.TEXT_SECONDARY)
            AppTypography.applyWeight(tvFilterAll, 400)

            btnFilterFavorites.background = createCardDrawable(AppColors.ACCENT_GREEN_PILL, AppColors.ACCENT_GREEN_BORDER, 999f)
            tvFilterFavorites.setTextColor(AppColors.ACCENT_GREEN)
            AppTypography.applyWeight(tvFilterFavorites, 600)
            ivFilterFavIcon.setImageDrawable(LucideDrawable(LucideIcon.HEART_FILLED, AppColors.ACCENT_GREEN, 1.9f))
        }
    }

    private fun updateFilterTabCounts() {
        val favCount = allSongs.count { isFavorite(it) }
        tvFilterAll.text = "Tümü"
        tvFilterFavorites.text = if (favCount > 0) "Favoriler ($favCount)" else "Favoriler"
    }

    private fun switchTab(showPlayer: Boolean, animate: Boolean) {
        val changed = isPlayerTabActive != showPlayer
        isPlayerTabActive = showPlayer

        val targetPage = if (showPlayer) pagePlayer else pageDownloader
        val otherPage = if (showPlayer) pageDownloader else pagePlayer

        otherPage.visibility = View.GONE
        targetPage.visibility = View.VISIBLE
        if (animate && changed) {
            targetPage.alpha = 0f
            targetPage.translationY = dp(8f)
            targetPage.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(190L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            targetPage.alpha = 1f
            targetPage.translationY = 0f
        }

        if (showPlayer) {
            tabPlayerPill.background = createCardDrawable(AppColors.ACCENT_GREEN_PILL, Color.TRANSPARENT, 999f)
            ivTabPlayerIcon.setImageDrawable(LucideDrawable(LucideIcon.MUSIC, AppColors.ACCENT_GREEN, 2.0f))
            tvTabPlayerText.setTextColor(AppColors.ACCENT_GREEN)
            AppTypography.applyWeight(tvTabPlayerText, 600)

            tabDownloaderPill.background = null
            ivTabDownloaderIcon.setImageDrawable(LucideDrawable(LucideIcon.DOWNLOAD, AppColors.TEXT_SECONDARY, 1.85f))
            tvTabDownloaderText.setTextColor(AppColors.TEXT_SECONDARY)
            AppTypography.applyWeight(tvTabDownloaderText, 400)

            requestNeededPermissions()
            if (allSongs.isEmpty()) loadSongsFromSelectedFolder()
            syncPlayerUiFromService()
        } else {
            tabDownloaderPill.background = createCardDrawable(AppColors.ACCENT_GREEN_PILL, Color.TRANSPARENT, 999f)
            ivTabDownloaderIcon.setImageDrawable(LucideDrawable(LucideIcon.DOWNLOAD, AppColors.ACCENT_GREEN, 2.0f))
            tvTabDownloaderText.setTextColor(AppColors.ACCENT_GREEN)
            AppTypography.applyWeight(tvTabDownloaderText, 600)

            tabPlayerPill.background = null
            ivTabPlayerIcon.setImageDrawable(LucideDrawable(LucideIcon.MUSIC, AppColors.TEXT_SECONDARY, 1.85f))
            tvTabPlayerText.setTextColor(AppColors.TEXT_SECONDARY)
            AppTypography.applyWeight(tvTabPlayerText, 400)

            renderQueueUi(force = true)
        }
        updateMiniPlayerVisibility()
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
                            DocumentsContract.Document.COLUMN_LAST_MODIFIED
                        ),
                        null,
                        null,
                        null
                    )?.use { cursor ->
                        val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                        val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        val modIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        while (cursor.moveToNext()) {
                            val childId = cursor.getString(idIdx)
                            val name = cursor.getString(nameIdx) ?: continue
                            val lastMod = if (modIdx >= 0) cursor.getLong(modIdx) else 0L
                            if (isAudioFileName(name)) {
                                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                                loadedList.add(extractSongMetadata(fileUri, name, lastMod))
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
                        ?.forEach { file ->
                            loadedList.add(extractSongMetadata(Uri.fromFile(file), file.name, file.lastModified()))
                        }
                }
            }

            runOnUiThread {
                tvFolderName.text = folderTitle
                tvFullFolderSubtitle.text = folderTitle
                allSongs.clear()
                allSongs.addAll(loadedList)
                updateFilterTabCounts()
                updateNowFavoriteIcon()
                filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), animateList = true)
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

    private fun extractSongMetadata(uri: Uri, fileName: String, dateAddedMs: Long): SongItem {
        val cleanName = fileName.substringBeforeLast('.')
        var title = cleanName
        var artist = "Bilinmeyen Sanatçı"
        var durationMs = 0L
        var thumb: Bitmap? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(this, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }
                ?.let { title = fixUtf8Mojibake(it) }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { it.isNotBlank() }
                ?.let { artist = fixUtf8Mojibake(it) }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.let { durationMs = it }
            retriever.embeddedPicture?.let { bytes ->
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 120 || bounds.outHeight / sample > 120) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                thumb = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }
        } catch (_: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        val stableKey = fileName.lowercase(Locale.ROOT)
        return SongItem(stableKey, title, artist, durationMs, dateAddedMs, uri, thumb)
    }

    private fun fixUtf8Mojibake(input: String): String {
        if (!input.any { it == 'Ã' || it == 'Ä' || it == 'Å' || it == 'â' }) {
            return input
        }
        val bytes = ByteArray(input.length)
        for (i in input.indices) {
            val code = input[i].code
            val mapped = when {
                code <= 0xFF -> code
                code == 0x20AC -> 0x80
                code == 0x201A -> 0x82
                code == 0x0192 -> 0x83
                code == 0x201E -> 0x84
                code == 0x2026 -> 0x85
                code == 0x2020 -> 0x86
                code == 0x2021 -> 0x87
                code == 0x02C6 -> 0x88
                code == 0x2030 -> 0x89
                code == 0x0160 -> 0x8A
                code == 0x2039 -> 0x8B
                code == 0x0152 -> 0x8C
                code == 0x017D -> 0x8E
                code == 0x2018 -> 0x91
                code == 0x2019 -> 0x92
                code == 0x201C -> 0x93
                code == 0x201D -> 0x94
                code == 0x2022 -> 0x95
                code == 0x2013 -> 0x96
                code == 0x2014 -> 0x97
                code == 0x02DC -> 0x98
                code == 0x2122 -> 0x99
                code == 0x0161 -> 0x9A
                code == 0x203A -> 0x9B
                code == 0x0153 -> 0x9C
                code == 0x017E -> 0x9E
                code == 0x0178 -> 0x9F
                else -> return input
            }
            bytes[i] = mapped.toByte()
        }
        return try {
            val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            val decoded = decoder.decode(ByteBuffer.wrap(bytes)).toString()
            if (decoded.length < input.length) decoded else input
        } catch (_: Exception) {
            input
        }
    }

    private fun filterAndRenderSongs(
        query: String,
        updateServiceList: Boolean = true,
        animateList: Boolean = false
    ) {
        val q = query.trim().lowercase(turkishLocale)
        val activePl = selectedPlaylistName
        val playlistFiltered = if (activePl != null) {
            val keys = playlistsMap[activePl].orEmpty()
            allSongs.filter { keys.contains(it.key) }
        } else {
            allSongs
        }
        val baseList = if (showFavoritesOnly) {
            playlistFiltered.filter { isFavorite(it) }
        } else {
            playlistFiltered
        }

        val searched = if (q.isEmpty()) {
            baseList
        } else {
            baseList.filter {
                it.title.lowercase(turkishLocale).contains(q) ||
                    it.artist.lowercase(turkishLocale).contains(q)
            }
        }

        val collator = Collator.getInstance(turkishLocale)
        val sorted = when (sortMode) {
            SongSortMode.TITLE_ASC -> searched.sortedWith { a, b -> collator.compare(a.title, b.title) }
            SongSortMode.ARTIST_ASC -> searched.sortedWith { a, b ->
                val cmp = collator.compare(a.artist, b.artist)
                if (cmp != 0) cmp else collator.compare(a.title, b.title)
            }
            SongSortMode.DATE_DESC -> searched.sortedByDescending { it.dateAddedMs }
        }

        filteredSongs.clear()
        filteredSongs.addAll(sorted)

        if (updateServiceList) {
            MusicPlayerState.activePlaylist = filteredSongs.toList()
        }

        renderPlaylistChips()
        tvSongCount.text = if (activePl != null) "$activePl • ${filteredSongs.size} Şarkı" else "${filteredSongs.size} Şarkı"
        songAdapter.submitList(filteredSongs.toList())

        // A-Z hızlı kaydırma sadece alfabetik sıralamalarda ve en az 10 şarkı varken görünür
        val showAz = filteredSongs.size >= 10 && sortMode != SongSortMode.DATE_DESC
        azScrollerContainer.visibility = if (showAz) View.VISIBLE else View.GONE
        val rightPad = if (showAz) dp(32f).toInt() else dp(16f).toInt()
        rvSongs.setPadding(dp(16f).toInt(), dp(4f).toInt(), rightPad, dp(160f).toInt())

        if (filteredSongs.isEmpty()) {
            rvSongs.visibility = View.GONE
            emptySongsView.visibility = View.VISIBLE
            ivEmptySongsIcon.setImageDrawable(
                LucideDrawable(
                    if (showFavoritesOnly) LucideIcon.HEART_OUTLINE else LucideIcon.MUSIC,
                    AppColors.TEXT_DISABLED,
                    1.6f
                )
            )
            tvEmptySongs.text = when {
                q.isNotEmpty() -> "Aramanızla eşleşen şarkı bulunamadı."
                showFavoritesOnly -> "Henüz favori şarkınız yok; kalp simgesine dokunarak ekleyebilirsiniz."
                activePl != null -> "\"$activePl\" listesinde henüz şarkı yok. Şarkılara uzun basarak bu listeye ekleyebilirsin."
                else -> "Bu klasörde henüz müzik bulunmuyor; üst menüden klasör seçebilirsiniz."
            }
        } else {
            emptySongsView.visibility = View.GONE
            rvSongs.visibility = View.VISIBLE
            if (animateList) {
                rvSongs.alpha = 0f
                rvSongs.translationY = dp(6f)
                rvSongs.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(200L)
                    .setInterpolator(DecelerateInterpolator())
                    .start()
            }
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
        val icon = if (isPlaying) LucideIcon.PAUSE else LucideIcon.PLAY
        btnPlayPause.setImageDrawable(LucideDrawable(icon, AppColors.BG_PRIMARY, 2.0f))
        btnMiniPlayPause.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(AppColors.ACCENT_GREEN)
        }
        btnMiniPlayPause.setImageDrawable(LucideDrawable(icon, AppColors.BG_PRIMARY, 2.0f))
    }

    private fun updateMiniPlayerVisibility() {
        val shouldShow = MusicPlayerState.currentSong != null
        if (shouldShow && miniPlayerBar.visibility != View.VISIBLE) {
            miniPlayerBar.alpha = 0f
            miniPlayerBar.translationY = dp(18f)
            miniPlayerBar.visibility = View.VISIBLE
            miniPlayerBar.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(220L)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else if (!shouldShow && miniPlayerBar.visibility == View.VISIBLE) {
            miniPlayerBar.visibility = View.GONE
        }
    }

    private fun animateHeartPop(view: View) {
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, 1.34f, 0.94f, 1f)
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, 1.34f, 0.94f, 1f)
        AnimatorSet().apply {
            playTogether(sx, sy)
            duration = 280L
            interpolator = OvershootInterpolator(1.6f)
            start()
        }
    }

    private fun attachPressScale(view: View, pressedScale: Float) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().scaleX(pressedScale).scaleY(pressedScale).setDuration(90L).start()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(140L).setInterpolator(OvershootInterpolator(1.5f)).start()
                }
            }
            false
        }
    }

    private fun hapticTick(view: View) {
        // Dokunsal geri bildirim devre dışı
    }

    private fun hapticConfirm(view: View) {
        // Dokunsal geri bildirim devre dışı
    }

    private fun createSeekThumb(diameterDp: Float, dragging: Boolean): Drawable {
        val sizePx = dp(diameterDp).toInt()
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(sizePx, sizePx)
            setColor(AppColors.TEXT_PRIMARY)
            if (dragging) {
                setStroke(dp(3f).toInt(), AppColors.ACCENT_GREEN_BORDER)
            }
        }
    }

    private fun createLinearProgressDrawable(trackColor: Int, fillColor: Int, radiusDp: Float): Drawable {
        val bg = GradientDrawable().apply {
            setColor(trackColor)
            cornerRadius = dp(radiusDp)
        }
        val fill = GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = dp(radiusDp)
        }
        val clip = ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL)
        return LayerDrawable(arrayOf(bg, clip)).apply {
            setId(0, android.R.id.background)
            setId(1, android.R.id.progress)
        }
    }

    private fun formatDuration(ms: Long): String {
        val totalSeconds = max(0L, ms) / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
    }

    private fun createCardDrawable(fillColor: Int, strokeColor: Int, radiusDp: Float): GradientDrawable {
        return GradientDrawable().apply {
            setColor(fillColor)
            cornerRadius = dp(radiusDp)
            if (strokeColor != Color.TRANSPARENT) {
                setStroke(dp(1f).toInt(), strokeColor)
            }
        }
    }

    private fun attachNowPlayingPlaylistButton() {
        val parent = btnNowFavorite.parent as? ViewGroup ?: return
        val idx = parent.indexOfChild(btnNowFavorite)
        if (idx < 0) return

        val btn = ImageView(this).apply {
            val sizePx = dp(40f).toInt()
            layoutParams = LinearLayout.LayoutParams(sizePx, sizePx).apply {
                gravity = Gravity.CENTER_VERTICAL
                marginEnd = dp(4f).toInt()
            }
            val pad = dp(8f).toInt()
            setPadding(pad, pad, pad, pad)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            contentDescription = "Listeye ekle"
            visibility = View.VISIBLE
            setImageDrawable(LucideDrawable(LucideIcon.LIST_PLUS, AppColors.TEXT_SECONDARY, 2.0f))
            setOnClickListener {
                val song = MusicPlayerState.currentSong
                if (song == null) {
                    Toast.makeText(this@MainActivity, "Önce bir şarkı seçin.", Toast.LENGTH_SHORT).show()
                } else {
                    hapticConfirm(it)
                    showAddSongToPlaylistSheet(song)
                }
            }
        }
        parent.addView(btn, idx)
        btnNowAddToPlaylist = btn
    }

    private fun attachPlaylistBarToPlayerPage() {
        val listContainer = rvSongs.parent as? View ?: return
        val idx = pagePlayer.indexOfChild(listContainer)
        if (idx < 0) return

        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(6f).toInt()
                bottomMargin = dp(8f).toInt()
            }
            setPadding(dp(16f).toInt(), 0, dp(16f).toInt(), 0)
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        scroll.addView(row)
        pagePlayer.addView(scroll, idx)
        playlistBarScroll = scroll
        playlistChipsRow = row
        renderPlaylistChips()
    }

    private fun renderPlaylistChips() {
        val row = playlistChipsRow ?: return
        row.removeAllViews()

        // "+ Liste" butonu
        val btnNew = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f).toInt(), dp(6f).toInt(), dp(12f).toInt(), dp(6f).toInt())
            background = createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 999f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(8f).toInt()
            }
            setOnClickListener { showCreatePlaylistDialog() }
        }
        val tvNew = TextView(this).apply {
            text = "+ Liste"
            textSize = 12f
            setTextColor(AppColors.TEXT_PRIMARY)
            AppTypography.applyWeight(this, 600)
        }
        btnNew.addView(tvNew)
        row.addView(btnNew)

        // Kullanıcı listeleri
        playlistsMap.keys.forEach { plName ->
            val isSelected = selectedPlaylistName == plName
            val count = playlistsMap[plName]?.size ?: 0
            val chip = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12f).toInt(), dp(6f).toInt(), dp(12f).toInt(), dp(6f).toInt())
                background = if (isSelected) {
                    createCardDrawable(AppColors.ACCENT_GREEN_PILL, AppColors.ACCENT_GREEN_BORDER, 999f)
                } else {
                    createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 999f)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = dp(8f).toInt()
                }
                setOnClickListener {
                    selectedPlaylistName = if (isSelected) null else plName
                    filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), animateList = true)
                }
                setOnLongClickListener {
                    showPlaylistOptionsDialog(plName)
                    true
                }
            }

            val ivIcon = ImageView(this).apply {
                layoutParams = LinearLayout.LayoutParams(dp(13f).toInt(), dp(13f).toInt()).apply {
                    marginEnd = dp(5f).toInt()
                }
                setImageDrawable(
                    LucideDrawable(
                        LucideIcon.MUSIC,
                        if (isSelected) AppColors.ACCENT_GREEN else AppColors.TEXT_SECONDARY,
                        1.9f
                    )
                )
            }

            val tvLabel = TextView(this).apply {
                text = "$plName ($count)"
                textSize = 12f
                setTextColor(if (isSelected) AppColors.ACCENT_GREEN else AppColors.TEXT_SECONDARY)
                AppTypography.applyWeight(this, if (isSelected) 600 else 500)
                AppTypography.applyTabular(this)
            }

            chip.addView(ivIcon)
            chip.addView(tvLabel)
            row.addView(chip)
        }
    }

    private fun loadPlaylistsFromPrefs() {
        playlistsMap.clear()
        val raw = getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .getString("user_playlists_json", null) ?: return
        try {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val name = keys.next().trim()
                if (name.isBlank()) continue
                val arr = obj.optJSONArray(name) ?: JSONArray()
                val set = linkedSetOf<String>()
                for (i in 0 until arr.length()) {
                    val k = arr.optString(i, "")
                    if (k.isNotBlank()) set.add(k)
                }
                playlistsMap[name] = set
            }
        } catch (_: Exception) {
        }
    }

    private fun savePlaylistsToPrefs() {
        val obj = JSONObject()
        playlistsMap.forEach { (name, set) ->
            val arr = JSONArray()
            set.forEach { arr.put(it) }
            obj.put(name, arr)
        }
        getSharedPreferences("player_prefs", Context.MODE_PRIVATE)
            .edit()
            .putString("user_playlists_json", obj.toString())
            .apply()
    }

    private fun showCreatePlaylistDialog(onCreated: ((String) -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = "Örn: Spor Şarkıları"
            setHintTextColor(AppColors.TEXT_DISABLED)
            setTextColor(AppColors.TEXT_PRIMARY)
            textSize = 14f
            setSingleLine(true)
            setPadding(dp(14f).toInt(), dp(12f).toInt(), dp(14f).toInt(), dp(12f).toInt())
            background = createCardDrawable(AppColors.BG_PRIMARY, AppColors.BORDER_ELEVATED, 12f)
        }

        val wrapper = FrameLayout(this).apply {
            setPadding(dp(20f).toInt(), dp(12f).toInt(), dp(20f).toInt(), dp(4f).toInt())
            addView(input)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle("Yeni Liste Oluştur")
            .setView(wrapper)
            .setPositiveButton("Oluştur") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Lütfen bir liste adı girin.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (!playlistsMap.containsKey(name)) {
                    playlistsMap[name] = linkedSetOf()
                    savePlaylistsToPrefs()
                }
                renderPlaylistChips()
                Toast.makeText(this, "\"$name\" listesi oluşturuldu.", Toast.LENGTH_SHORT).show()
                onCreated?.invoke(name)
            }
            .setNegativeButton("İptal", null)
            .create()

        dialog.window?.setBackgroundDrawable(createCardDrawable(AppColors.BG_CARD, AppColors.BORDER_SUBTLE, 16f))
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(AppColors.ACCENT_GREEN)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(AppColors.TEXT_SECONDARY)
    }

    private fun showAddSongToPlaylistSheet(song: SongItem) {
        val actions = mutableListOf<SheetAction>()

        actions.add(
            SheetAction(
                LucideIcon.FOLDER,
                "Yeni liste oluştur ve ekle",
                "Yeni bir liste açıp \"${song.title}\" parçasını içine ekle",
                highlighted = true
            ) {
                showCreatePlaylistDialog { newName ->
                    playlistsMap.getOrPut(newName) { linkedSetOf() }.add(song.key)
                    savePlaylistsToPrefs()
                    renderPlaylistChips()
                    updateNowFavoriteIcon()
                    Toast.makeText(this, "\"$newName\" listesine eklendi.", Toast.LENGTH_SHORT).show()
                }
            }
        )

        playlistsMap.keys.forEach { plName ->
            val inList = playlistsMap[plName]?.contains(song.key) == true
            actions.add(
                SheetAction(
                    if (inList) LucideIcon.CHECK_CIRCLE else LucideIcon.MUSIC,
                    plName,
                    if (inList) "Bu listede ekli • Çıkarmak için dokun" else "Bu listeye ekle",
                    highlighted = inList
                ) {
                    val set = playlistsMap.getOrPut(plName) { linkedSetOf() }
                    if (inList) {
                        set.remove(song.key)
                        Toast.makeText(this, "\"$plName\" listesinden çıkarıldı.", Toast.LENGTH_SHORT).show()
                    } else {
                        set.add(song.key)
                        Toast.makeText(this, "\"$plName\" listesine eklendi.", Toast.LENGTH_SHORT).show()
                    }
                    savePlaylistsToPrefs()
                    updateNowFavoriteIcon()
                    filterAndRenderSongs(etSearchSong.text?.toString().orEmpty())
                }
            )
        }

        showDarkBottomSheet(song.title, actions)
    }

    private fun showManagePlaylistsSheet() {
        if (playlistsMap.isEmpty()) {
            showCreatePlaylistDialog()
            return
        }
        val actions = mutableListOf<SheetAction>(
            SheetAction(LucideIcon.FOLDER, "Yeni liste oluştur", "Yeni liste adı gir", highlighted = true) {
                showCreatePlaylistDialog()
            }
        )
        playlistsMap.forEach { (plName, set) ->
            actions.add(
                SheetAction(
                    LucideIcon.MUSIC,
                    "$plName (${set.size} şarkı)",
                    "Listeyi açmak veya silmek için dokun",
                    highlighted = selectedPlaylistName == plName
                ) {
                    showPlaylistOptionsDialog(plName)
                }
            )
        }
        showDarkBottomSheet("Listelerim", actions)
    }

    private fun showPlaylistOptionsDialog(plName: String) {
        val count = playlistsMap[plName]?.size ?: 0
        showDarkBottomSheet(
            plName,
            listOf(
                SheetAction(
                    LucideIcon.PLAY,
                    "Listeyi görüntüle ($count şarkı)",
                    "Ana ekranda yalnızca bu listedeki şarkıları göster",
                    highlighted = true
                ) {
                    selectedPlaylistName = plName
                    filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), animateList = true)
                },
                SheetAction(
                    LucideIcon.TRASH,
                    "Listeyi sil",
                    "\" $plName \" listesini kaldır (şarkılar silinmez)"
                ) {
                    playlistsMap.remove(plName)
                    if (selectedPlaylistName == plName) {
                        selectedPlaylistName = null
                    }
                    savePlaylistsToPrefs()
                    filterAndRenderSongs(etSearchSong.text?.toString().orEmpty(), animateList = true)
                    Toast.makeText(this, "\"$plName\" listesi silindi.", Toast.LENGTH_SHORT).show()
                }
            )
        )
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density

    override fun onDestroy() {
        handler.removeCallbacks(seekUpdateRunnable)
        handler.removeCallbacks(hideAzBubbleRunnable)
        try {
            YoutubeDL.getInstance().destroyProcessById(searchProcessId)
        } catch (_: Exception) {
        }
        try {
            searchResultAdapter.shutdown()
        } catch (_: Exception) {
        }
        super.onDestroy()
    }
}

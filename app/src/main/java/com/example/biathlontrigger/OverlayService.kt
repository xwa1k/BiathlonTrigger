package com.example.biathlontrigger

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import androidx.core.app.NotificationCompat

class OverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private var toggleBtn: Button? = null
    private var isRunning = false

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val handler = Handler(Looper.getMainLooper())
    private val cfg = GameConfig()
    private var lastSkiTap = 0L
    private var lastShot = 0L
    private var nextSide = "L"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForeground(1, buildNotification())
        showOverlayButton()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val resultCode = intent?.getIntExtra("resultCode", -1) ?: -1
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("data", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("data")
        }

        if (resultCode != -1 && data != null && mediaProjection == null) {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mgr.getMediaProjection(resultCode, data)
            setupVirtualDisplay()
            startLoop()
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val channelId = "biathlon_trigger_ch"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(channelId, "BiathlonTrigger", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
        return NotificationCompat.Builder(this, channelId)
            .setContentTitle("BiathlonTrigger активен")
            .setContentText("Оверлей готов к работе")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()
    }

    private fun showOverlayButton() {
        val btn = Button(this).apply {
            text = "START"
            setBackgroundColor(Color.parseColor("#CC111111"))
            setTextColor(Color.parseColor("#FFFF6600"))
            setOnClickListener {
                isRunning = !isRunning
                text = if (isRunning) "STOP" else "START"
            }
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 120
        }
        windowManager.addView(btn, params)
        toggleBtn = btn
    }

    private fun setupVirtualDisplay() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val w = (metrics.widthPixels / 2).coerceAtLeast(320)
        val h = (metrics.heightPixels / 2).coerceAtLeast(180)
        imageReader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "BiathlonCapture", w, h, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, handler
        )
    }

    private fun startLoop() {
        val runnable = object : Runnable {
            override fun run() {
                if (isRunning) {
                    val svc = TriggerAccessibilityService.instance
                    val img = imageReader?.acquireLatestImage()
                    if (svc != null && img != null) {
                        val plane = img.planes[0]
                        val rowPadding = plane.rowStride - plane.pixelStride * img.width
                        val bmp = Bitmap.createBitmap(
                            img.width + rowPadding / plane.pixelStride,
                            img.height,
                            Bitmap.Config.ARGB_8888
                        )
                        bmp.copyPixelsFromBuffer(plane.buffer)
                        img.close()
                        val cropped = Bitmap.createBitmap(bmp, 0, 0, img.width, img.height)
                        processFrame(cropped, cfg, svc)
                        bmp.recycle()
                        cropped.recycle()
                    } else {
                        img?.close()
                    }
                }
                handler.postDelayed(this, 35L)
            }
        }
        handler.post(runnable)
    }

    private fun processFrame(bmp: Bitmap, cfg: GameConfig, svc: TriggerAccessibilityService) {
        val now = System.currentTimeMillis()
        val shot = ScreenAnalyzer.analyzeShooting(bmp, cfg)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealMetrics(metrics)
        val screenW = metrics.widthPixels.toFloat()
        val screenH = metrics.heightPixels.toFloat()

        if (shot.isShooting) {
            if (shot.allCleared) return
            if (now - lastShot >= cfg.shotCooldownMs) {
                val scaleX = screenW / bmp.width.toFloat()
                val scaleY = screenH / bmp.height.toFloat()
                val startX = screenW * cfg.aimStartXRatio
                val startY = screenH * cfg.aimStartYRatio
                val endX = (shot.aimX * scaleX).coerceIn(0f, screenW)
                val endY = (shot.aimY * scaleY).coerceIn(0f, screenH)
                svc.aimAndShoot(startX, startY, endX, endY, cfg.shotHoldMs)
                lastShot = now
            }
            return
        }

        if (now - lastSkiTap < cfg.skiCooldownMs) return
        val scoreL = ScreenAnalyzer.ringScore(bmp, cfg.leftX, cfg.leftY, cfg)
        val scoreR = ScreenAnalyzer.ringScore(bmp, cfg.rightX, cfg.rightY, cfg)

        if (nextSide == "L" && scoreL >= cfg.greenThreshold) {
            svc.tap(screenW * cfg.leftX, screenH * cfg.leftY)
            lastSkiTap = now
            nextSide = "P"
        } else if (nextSide == "P" && scoreR >= cfg.greenThreshold) {
            svc.tap(screenW * cfg.rightX, screenH * cfg.rightY)
            lastSkiTap = now
            nextSide = "L"
        }
    }

    override fun onDestroy() {
        isRunning = false
        virtualDisplay?.release()
        mediaProjection?.stop()
        imageReader?.close()
        toggleBtn?.let { windowManager.removeView(it) }
        super.onDestroy()
    }
}

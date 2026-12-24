package com.example.aim

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button

class CaptureService : Service() {
    private var projection: MediaProjection? = null
    private lateinit var detector: Detector
    @Volatile private var enabled = false
    private var last = 0L

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i == null) { stopSelf(); return START_NOT_STICKY }

        val ch = "cap"
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(ch, "cap", NotificationManager.IMPORTANCE_LOW))
        startForeground(
            1,
            Notification.Builder(this, ch)
                .setContentTitle("running")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        )

        val data: Intent? = if (Build.VERSION.SDK_INT >= 33)
            i.getParcelableExtra("data", Intent::class.java)
        else
            @Suppress("DEPRECATION") i.getParcelableExtra("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = mpm.getMediaProjection(i.getIntExtra("code", 0), data)

        val ht = HandlerThread("cap").also { it.start() }
        val handler = Handler(ht.looper)
        projection!!.registerCallback(object : MediaProjection.Callback() {}, handler)

        val w = Cfg.W / Cfg.S
        val h = Cfg.H / Cfg.S
        detector = Detector(w, h)
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        projection!!.createVirtualDisplay(
            "cap", w, h, resources.displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, handler
        )

        reader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            val now = System.currentTimeMillis()
            if (!enabled || now - last < 50) { img.close(); return@setOnImageAvailableListener }
            val t = detector.findTriangle(img.planes[0].buffer, img.planes[0].rowStride)
            img.close()
            if (t != null) {
                val hx = t[0]
                val hy = t[1] + headOffset(t[2])
                val dx = ((hx - Cfg.CX) * Cfg.SMOOTH * Cfg.SENS_X).coerceIn(-Cfg.MAX_STEP, Cfg.MAX_STEP)
                val dy = ((hy - Cfg.CY) * Cfg.SMOOTH * Cfg.SENS_Y).coerceIn(-Cfg.MAX_STEP, Cfg.MAX_STEP)
                AimService.inst?.nudge(Cfg.SWIPE_X, Cfg.SWIPE_Y, dx, dy)
                last = now
            }
        }, handler)

        Handler(Looper.getMainLooper()).post { addButtons() }
        return START_NOT_STICKY
    }

    private fun addButtons() {
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager

        fun lp(x: Int, y: Int) = WindowManager.LayoutParams(
            160, 100,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y }

        val toggle = Button(this).apply {
            text = "OFF"; alpha = 0.6f
            setOnClickListener { enabled = !enabled; text = if (enabled) "ON" else "OFF" }
        }
        wm.addView(toggle, lp(300, 400))

        // тест: свайп вправо на 100px, нужен для калибровки
        val test = Button(this).apply {
            text = "T"; alpha = 0.6f
            setOnClickListener { AimService.inst?.nudge(Cfg.SWIPE_X, Cfg.SWIPE_Y, 100f, 0f) }
        }
        wm.addView(test, lp(300, 520))
    }
}

package com.hoshina.days

import android.app.*
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.ImageView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

class FishOverlayService : Service() {
    companion object {
        private const val CHANNEL = "fish_overlay"
        private const val STOP = "com.hoshina.days.dafeiyu.STOP_OVERLAY"
        private val active = MutableStateFlow(false)
        internal val running = active.asStateFlow()
    }

    private var fish: ImageView? = null
    private lateinit var windows: WindowManager
    private lateinit var position: WindowManager.LayoutParams

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP || !Settings.canDrawOverlays(this)) {
            stopSelf()
        } else if (fish == null) {
            runCatching {
                val notification = notification()
                if (Build.VERSION.SDK_INT >= 34) {
                    startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
                } else {
                    startForeground(1, notification)
                }
                attachFish()
                active.value = true
            }.onFailure { stopSelf() }
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "桌宠", NotificationManager.IMPORTANCE_LOW)
        )
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, FishOverlayService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.fish_idle)
            .setContentTitle("桌宠运行中")
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, "停止", stop)
            .build()
    }

    private fun attachFish() {
        val display = getSystemService(android.hardware.display.DisplayManager::class.java)
            .getDisplay(Display.DEFAULT_DISPLAY)
        val windowContext = if (Build.VERSION.SDK_INT >= 30) {
            createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
        } else this
        windows = windowContext.getSystemService(WindowManager::class.java)
        val density = windowContext.resources.displayMetrics.density
        position = WindowManager.LayoutParams((96 * density).roundToInt(), (76 * density).roundToInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = Int.MAX_VALUE
            y = (160 * density).roundToInt()
        }
        clamp()
        val image = ImageView(windowContext).apply {
            setImageResource(petImages.last())
            contentDescription = petDescription
            var expression = 0
            setOnClickListener {
                setImageResource(petImages[expression])
                expression = (expression + 1) % petImages.size
            }
            setOnLongClickListener { stopSelf(); true }
        }
        val detector = GestureDetector(windowContext, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent) = image.performClick()
            override fun onLongPress(e: MotionEvent) { image.performLongClick() }
            override fun onScroll(first: MotionEvent?, current: MotionEvent, dx: Float, dy: Float): Boolean {
                position.x -= dx.roundToInt()
                position.y -= dy.roundToInt()
                moveFish()
                return true
            }
        })
        image.setOnTouchListener { _, event ->
            val raw = MotionEvent.obtain(event)
            try {
                raw.setLocation(event.rawX, event.rawY)
                detector.onTouchEvent(raw)
            } finally {
                raw.recycle()
            }
            true
        }
        fish = image
        windows.addView(image, position)
    }

    @Suppress("DEPRECATION")
    private fun clamp() {
        val size = if (Build.VERSION.SDK_INT >= 30) {
            val metrics = windows.currentWindowMetrics
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            android.graphics.Point(metrics.bounds.width() - insets.left - insets.right,
                metrics.bounds.height() - insets.top - insets.bottom)
        } else {
            android.graphics.Point().also { windows.defaultDisplay.getSize(it) }
        }
        position.x = position.x.coerceIn(0, (size.x - position.width).coerceAtLeast(0))
        position.y = position.y.coerceIn(0, (size.y - position.height).coerceAtLeast(0))
    }

    private fun moveFish() {
        val image = fish ?: return
        runCatching {
            clamp()
            windows.updateViewLayout(image, position)
        }.onFailure { stopSelf() }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        moveFish()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        stopSelf()
    }

    override fun onDestroy() {
        fish?.let { runCatching { windows.removeViewImmediate(it) } }
        fish = null
        active.value = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}

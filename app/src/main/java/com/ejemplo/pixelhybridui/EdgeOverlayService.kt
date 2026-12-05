package com.ejemplo.pixelhybridui

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class EdgeOverlayService : Service() {

    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private lateinit var wm: WindowManager
    private var tab: View? = null
    private var panel: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WindowManager::class.java)

        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("edge", "Barra lateral", NotificationManager.IMPORTANCE_MIN)
        )
        val notif = Notification.Builder(this, "edge")
            .setSmallIcon(android.R.drawable.ic_menu_more)
            .setContentTitle("Barra lateral activa")
            .setOngoing(true)
            .build()
        // Android 14+ exige una notificación de servicio en primer plano
        startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)

        if (Settings.canDrawOverlays(this)) addTab() else stopSelf()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_NOT_STICKY

    private fun dp(v: Float) = (v * resources.displayMetrics.density).toInt()

    private fun addTab() {
        var startX = 0f
        val v = View(this).apply {
            background = GradientDrawable().apply {
                val r = dp(10f).toFloat()
                cornerRadii = floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
                setColor(Color.argb(45, 255, 255, 255))
            }
            setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> startX = e.rawX
                    MotionEvent.ACTION_MOVE -> if (startX - e.rawX > dp(24f)) showPanel()
                    MotionEvent.ACTION_UP -> showPanel()
                }
                true
            }
        }
        val lp = WindowManager.LayoutParams(
            dp(14f), dp(120f),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.END or Gravity.CENTER_VERTICAL }
        wm.addView(v, lp)
        tab = v
    }

    private fun showPanel() {
        if (panel != null) return
        val split = prefs.getBoolean(KEY_SPLIT, false)
        val slots = (prefs.getString(KEY_SLOTS, DEFAULT_SLOTS) ?: DEFAULT_SLOTS)
            .split(",").filter { it.isNotBlank() }.take(4)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(14f), dp(14f), dp(14f))
            background = GradientDrawable().apply {
                cornerRadius = dp(26f).toFloat()
                setColor(Color.argb(120, 255, 255, 255))
                setStroke(dp(1f), Color.argb(90, 255, 255, 255))
            }
        }

        slots.forEach { pkg ->
            container.addView(TextView(this).apply {
                text = labelOf(pkg)
                textSize = 16f
                setTextColor(Color.BLACK)
                setPadding(dp(16f), dp(12f), dp(16f), dp(12f))
                setOnClickListener {
                    launch(pkg, split)
                    hidePanel()
                }
            })
        }
        container.addView(TextView(this).apply {
            text = "Cerrar"
            textSize = 14f
            setTextColor(Color.DKGRAY)
            setPadding(dp(16f), dp(10f), dp(16f), dp(4f))
            setOnClickListener { hidePanel() }
        })

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            x = dp(20f)
        }
        wm.addView(container, lp)
        panel = container
    }

    private fun hidePanel() {
        panel?.let { wm.removeViewImmediate(it) }
        panel = null
    }

    private fun launch(pkg: String, split: Boolean) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (split) i.addFlags(Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT)
        startActivity(i)
    }

    private fun labelOf(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    override fun onDestroy() {
        hidePanel()
        tab?.let { wm.removeViewImmediate(it) }
        tab = null
        super.onDestroy()
    }
}

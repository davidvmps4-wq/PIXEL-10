package com.ejemplo.pixelhybridui

import android.content.ComponentName
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.text.TextUtils
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

class DynamicPillService : NotificationListenerService() {

    private val prefs by lazy { getSharedPreferences(PREFS, MODE_PRIVATE) }
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var wm: WindowManager
    private lateinit var msm: MediaSessionManager
    private val component by lazy { ComponentName(this, DynamicPillService::class.java) }

    private var ctrl: MediaController? = null
    private var pill: LinearLayout? = null
    private var art: ImageView? = null
    private var title: TextView? = null

    private val cb = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = refresh()
        override fun onMetadataChanged(metadata: MediaMetadata?) = refresh()
        override fun onSessionDestroyed() = attach(null)
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attach(list?.firstOrNull())
    }

    override fun onListenerConnected() {
        wm = getSystemService(WindowManager::class.java)
        msm = getSystemService(MediaSessionManager::class.java)
        if (!prefs.getBoolean(KEY_PILL, false)) return
        msm.addOnActiveSessionsChangedListener(sessionsChanged, component)
        attach(msm.getActiveSessions(component).firstOrNull())
    }

    override fun onListenerDisconnected() {
        if (::msm.isInitialized) msm.removeOnActiveSessionsChangedListener(sessionsChanged)
        attach(null)
    }

    private fun attach(newCtrl: MediaController?) {
        ctrl?.unregisterCallback(cb)
        ctrl = newCtrl
        newCtrl?.registerCallback(cb, handler)
        refresh()
    }

    private fun refresh() {
        val c = ctrl
        val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        if (c != null && playing && prefs.getBoolean(KEY_PILL, false) &&
            Settings.canDrawOverlays(this)
        ) {
            if (pill == null) addPill()
            updatePill(c)
        } else {
            removePill()
        }
    }

    private fun addPill() {
        val density = resources.displayMetrics.density
        fun dp(v: Float) = (v * density).toInt()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6f), dp(4f), dp(10f), dp(4f))
            background = GradientDrawable().apply {
                cornerRadius = dp(22f).toFloat()
                setColor(Color.BLACK)
            }
        }

        val artView = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(28f), dp(28f))
            scaleType = ImageView.ScaleType.CENTER_CROP
        }
        val titleView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 12f
            maxWidth = dp(150f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(dp(8f), 0, dp(8f), 0)
        }
        val pauseBtn = ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32f), dp(32f))
            setImageResource(android.R.drawable.ic_media_pause)
            setColorFilter(Color.WHITE)
            background = null
            setOnClickListener { ctrl?.transportControls?.pause() }
        }
        val nextBtn = ImageButton(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(32f), dp(32f))
            setImageResource(android.R.drawable.ic_media_next)
            setColorFilter(Color.WHITE)
            background = null
            setOnClickListener { ctrl?.transportControls?.skipToNext() }
        }

        root.addView(artView)
        root.addView(titleView)
        root.addView(pauseBtn)
        root.addView(nextBtn)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(6f) // Ajusta este valor para centrar la píldora sobre la cámara
        }
        wm.addView(root, lp)

        pill = root
        art = artView
        title = titleView
    }

    private fun updatePill(c: MediaController) {
        val md = c.metadata
        title?.text = md?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: c.packageName
        val bitmap = md?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        bitmap?.let { art?.setImageBitmap(it) }
    }

    private fun removePill() {
        pill?.let { wm.removeViewImmediate(it) }
        pill = null
        art = null
        title = null
    }

    override fun onDestroy() {
        removePill()
        ctrl?.unregisterCallback(cb)
        ctrl = null
        super.onDestroy()
    }
}

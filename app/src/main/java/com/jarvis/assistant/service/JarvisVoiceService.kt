package com.jarvis.assistant.service

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import com.jarvis.assistant.CommandExecutor
import com.jarvis.assistant.R

class JarvisVoiceService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private lateinit var commandExecutor: CommandExecutor
    private val animators = mutableListOf<ObjectAnimator>()

    override fun onCreate() {
        super.onCreate()
        instance = this
        commandExecutor = CommandExecutor(this)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW_OVERLAY -> {
                val initialText = intent.getStringExtra(EXTRA_COMMAND_TEXT).orEmpty()
                showOverlay(initialText)
                if (initialText.isNotBlank()) {
                    processAndDisplayCommand(initialText)
                }
            }
            ACTION_HIDE_OVERLAY -> {
                hideOverlay()
            }
        }
        return START_STICKY
    }

    fun showOverlay(statusText: String = "") {
        if (overlayView != null) {
            if (statusText.isNotBlank()) {
                overlayView?.findViewById<TextView>(R.id.tvRecognizedCommand)?.text = statusText
            }
            return
        }

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM
        }

        val inflater = LayoutInflater.from(this)
        val view = inflater.inflate(R.layout.overlay_siri_bar, null)

        view.findViewById<TextView>(R.id.btnCloseOverlay)?.setOnClickListener {
            hideOverlay()
        }

        if (statusText.isNotBlank()) {
            view.findViewById<TextView>(R.id.tvRecognizedCommand)?.text = statusText
        }

        startWaveAnimations(view)
        wm.addView(view, params)
        overlayView = view
    }

    fun processAndDisplayCommand(commandText: String): String {
        showOverlay(commandText)
        val result = commandExecutor.executeCommand(commandText)
        overlayView?.findViewById<TextView>(R.id.tvOverlayStatus)?.text = result
        overlayView?.findViewById<TextView>(R.id.tvRecognizedCommand)?.text = commandText
        return result
    }

    fun hideOverlay() {
        stopWaveAnimations()
        overlayView?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayView = null
    }

    private fun startWaveAnimations(view: View) {
        stopWaveAnimations()
        val waveIds = listOf(R.id.wave1, R.id.wave2, R.id.wave3, R.id.wave4)
        waveIds.forEachIndexed { index, id ->
            val bar = view.findViewById<View>(id) ?: return@forEachIndexed
            val animator = ObjectAnimator.ofFloat(bar, View.SCALE_Y, 0.4f, 1.4f, 0.6f).apply {
                duration = (450L + index * 110L)
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.REVERSE
                start()
            }
            animators.add(animator)
        }
    }

    private fun stopWaveAnimations() {
        animators.forEach { it.cancel() }
        animators.clear()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "سرویس دستیار کامپیوتر",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("دستیار «کامپیوتر» فعال است")
            .setContentText("آماده اجرای دستورات شما")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
    }

    override fun onDestroy() {
        hideOverlay()
        if (instance == this) {
            instance = null
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val CHANNEL_ID = "jarvis_voice_channel"
        const val NOTIFICATION_ID = 1001
        const val ACTION_SHOW_OVERLAY = "com.jarvis.assistant.ACTION_SHOW_OVERLAY"
        const val ACTION_HIDE_OVERLAY = "com.jarvis.assistant.ACTION_HIDE_OVERLAY"
        const val EXTRA_COMMAND_TEXT = "com.jarvis.assistant.EXTRA_COMMAND_TEXT"

        @Volatile
        var instance: JarvisVoiceService? = null
            private set
    }
}

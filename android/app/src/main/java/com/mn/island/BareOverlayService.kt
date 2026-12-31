package com.mn.island

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager

class BareOverlayService : Service() {
    private var windowManager: WindowManager? = null
    private var overlay: BareCanvasView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        startAsForeground()
        if (Settings.canDrawOverlays(this)) {
            attachOverlay()
        } else {
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Settings.canDrawOverlays(this)) {
            if (overlay == null) attachOverlay()
        } else {
            stopSelf()
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "bare_island_overlay"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    channelId,
                    "Island overlay",
                    NotificationManager.IMPORTANCE_MIN
                )
            )
        }

        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }.setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("BareIsland")
            .setContentText("Overlay is active")
            .setOngoing(true)
            .build()

        startForeground(NOTIFICATION_ID, notification)
    }

    private fun attachOverlay() {
        if (overlay != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = BareCanvasView(this)
        overlay = view
        val (width, height) = Island.currentViewSize()
        val params = WindowManager.LayoutParams(
            width,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            y = Island.currentYOffset()
        }
        layoutParams = params
        windowManager?.addView(view, params)
        Island.attach(this, view)
    }

    internal fun refreshLayout() {
        val view = overlay ?: return
        val params = layoutParams ?: return
        val (width, height) = Island.currentViewSize()
        params.width = width
        params.height = height
        params.y = Island.currentYOffset()
        try {
            windowManager?.updateViewLayout(view, params)
            view.invalidate()
        } catch (_: IllegalArgumentException) {
            // The view was detached while an update was queued.
        }
    }

    private fun detachOverlay() {
        val view = overlay ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: IllegalArgumentException) {
            // Already removed by the window manager.
        }
        Island.detach(this)
        overlay = null
        layoutParams = null
        windowManager = null
    }

    override fun onDestroy() {
        detachOverlay()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val NOTIFICATION_ID = 4101
    }
}

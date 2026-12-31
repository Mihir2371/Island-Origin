package com.mn.island

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.graphics.Color
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val label = TextView(this).apply {
            text = "BareIsland\nGrant overlay permission to start the sample."
            textSize = 16f
            setPadding(32, 48, 32, 48)
        }
        setContentView(label)
        ensureOverlayPermission()
    }

    override fun onResume() {
        super.onResume()
        if (Settings.canDrawOverlays(this)) {
            startSampleOverlay()
        }
    }

    private fun ensureOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }
    }

    private fun startSampleOverlay() {
        Island.size(250, 42)
        Island.position(8)
        Island.start(this)
        Island.drawPill(
            widthPx = 250,
            heightPx = 42,
            radiusPx = 21f,
            color = Color.BLACK
        )
    }
}

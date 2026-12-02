package com.example.floatingtools

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(64), dp(24), dp(24))
        }

        layout.addView(TextView(this).apply {
            text = "Floating Tools"
            textSize = 26f
        })
        layout.addView(TextView(this).apply {
            text = "Panel alat melayang dan browser mini yang tampil di atas aplikasi lain."
            textSize = 14f
            setPadding(0, dp(8), 0, dp(24))
        })

        layout.addView(Button(this).apply {
            text = "1. Beri izin tampil di atas aplikasi lain"
            setOnClickListener { requestOverlayPermission() }
        })
        layout.addView(Button(this).apply {
            text = "2. Mulai Floating Tools"
            setOnClickListener { startTools() }
        })
        layout.addView(Button(this).apply {
            text = "Berhenti"
            setOnClickListener { stopService(Intent(this@MainActivity, FloatingService::class.java)) }
        })

        setContentView(layout)
    }

    private fun requestOverlayPermission() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun startTools() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izinkan \"Tampil di atas aplikasi lain\" dulu", Toast.LENGTH_LONG).show()
            requestOverlayPermission()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        startForegroundService(Intent(this, FloatingService::class.java))
        moveTaskToBack(true)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}

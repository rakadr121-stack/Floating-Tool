package com.example.floatingtools

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class FloatingService : Service() {

    private class Tile(val label: String, val action: () -> Unit)

    private lateinit var wm: WindowManager
    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var panel: LinearLayout? = null
    private val windows = mutableListOf<BrowserWindow>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        startAsForeground()
        showBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        hidePanel()
        windows.toList().forEach { it.close() }
        bubble?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        bubble = null
        super.onDestroy()
    }

    // ---------- Notifikasi foreground ----------

    private fun startAsForeground() {
        val channelId = "floating_tools"
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(channelId, "Floating Tools", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, FloatingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        val notif = Notification.Builder(this, channelId)
            .setContentTitle("Floating Tools aktif")
            .setContentText("Ketuk Berhenti untuk menutup")
            .setSmallIcon(android.R.drawable.ic_menu_more)
            .addAction(0, "Berhenti", stop)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notif)
        }
    }

    // ---------- Tombol melayang ----------

    private fun showBubble() {
        val b = TextView(this).apply {
            text = "☰"
            textSize = 20f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            alpha = 0.9f
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF1F6FEB.toInt())
            }
        }
        val p = overlayParams(dp(48), dp(48)).apply {
            x = dp(8)
            y = dp(200)
        }
        attachDrag(b, wm, b, p, onTap = { togglePanel() }, onDragStart = { hidePanel() })
        wm.addView(b, p)
        bubble = b
        bubbleParams = p
    }

    // ---------- Panel alat ----------

    private fun togglePanel() {
        if (panel == null) showPanel() else hidePanel()
    }

    private fun showPanel() {
        val bp = bubbleParams ?: return
        val tiles = listOf(
            Tile("Browser") { openBrowser("https://www.google.com") },
            Tile("Wikipedia") { openBrowser("https://id.m.wikipedia.org") },
            Tile("YouTube") { openBrowser("https://m.youtube.com") },
            Tile("Terjemah") { openBrowser("https://translate.google.com") },
            Tile("Tutup\nJendela") { windows.toList().forEach { it.close() } },
            Tile("Berhenti") { stopSelf() }
        )

        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(0xEE262626.toInt(), dp(16).toFloat())
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        tiles.chunked(3).forEach { row ->
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.forEach { t ->
                r.addView(TextView(this).apply {
                    text = t.label
                    textSize = 12f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    background = roundedBg(0xFF3C3C3C.toInt(), dp(12).toFloat())
                    layoutParams = LinearLayout.LayoutParams(0, dp(64), 1f).apply {
                        setMargins(dp(4), dp(4), dp(4), dp(4))
                    }
                    setOnClickListener {
                        hidePanel()
                        t.action()
                    }
                })
            }
            p.addView(r)
        }

        val width = dp(260)
        val screenW = resources.displayMetrics.widthPixels
        val lp = overlayParams(width, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            x = if (bp.x > screenW / 2) bp.x - width - dp(8) else bp.x + dp(56)
            y = bp.y
        }
        wm.addView(p, lp)
        panel = p
    }

    private fun hidePanel() {
        panel?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        panel = null
    }

    // ---------- Jendela browser ----------

    private fun openBrowser(url: String) {
        val w = BrowserWindow(this, wm, url, windows.size % 6) { windows.remove(it) }
        windows.add(w)
        w.show()
    }

    companion object {
        const val ACTION_STOP = "com.example.floatingtools.STOP"
    }
}

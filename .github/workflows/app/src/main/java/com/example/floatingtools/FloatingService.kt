package com.example.floatingtools

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

class FloatingService : Service() {

    private class Tile(val label: String, val action: () -> Unit)

    private lateinit var wm: WindowManager
    private lateinit var notif: Notification
    private lateinit var prefs: SharedPreferences
    private val ui = Handler(Looper.getMainLooper())

    private var handle: View? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var handleOnLeft = true
    private var panel: LinearLayout? = null
    private var selection: SelectionView? = null
    private val windows = mutableListOf<BrowserWindow>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = getSharedPreferences("floating_tools", MODE_PRIVATE)
        startAsForeground()
        showHandle()
    }

    @Suppress("DEPRECATION")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SCAN_RESULT -> {
                val code = intent?.getIntExtra("code", 0) ?: 0
                val data = intent?.getParcelableExtra<Intent>("data")
                if (data != null) {
                    startCapture(code, data)
                } else {
                    handle?.visibility = View.VISIBLE
                }
            }
            ACTION_SCAN_CANCEL -> {
                handle?.visibility = View.VISIBLE
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        hidePanel()
        selection?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        selection = null
        windows.toList().forEach { it.close() }
        handle?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        handle = null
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
        notif = Notification.Builder(this, channelId)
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

    /** Android 14+: tipe mediaProjection baru boleh dipakai setelah pengguna memberi izin tangkap layar. */
    private fun promoteToProjection() {
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                1, notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        }
    }

    // ---------- Sidebar (pegangan di tepi layar) ----------

    private fun showHandle() {
        val w = dp(20)
        val h = dp(84)
        val v = View(this).apply {
            background = roundedBg(0xFF1F6FEB.toInt(), dp(10).toFloat())
            alpha = prefs.getInt("side_alpha", 90) / 100f
        }
        val p = overlayParams(w, h).apply {
            x = 0
            y = dp(220)
        }

        var startX = 0f
        var startY = 0f
        var origX = 0
        var origY = 0
        var dragging = false
        v.setOnTouchListener { _, e ->
            val screenW = resources.displayMetrics.widthPixels
            val screenH = resources.displayMetrics.heightPixels
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = e.rawX; startY = e.rawY
                    origX = p.x; origY = p.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - startX).toInt()
                    val dy = (e.rawY - startY).toInt()
                    if (!dragging && (abs(dx) > 10 || abs(dy) > 10)) {
                        dragging = true
                        hidePanel()
                    }
                    if (dragging) {
                        p.x = (origX + dx).coerceIn(0, screenW - w)
                        p.y = (origY + dy).coerceIn(0, screenH - h)
                        wm.updateViewLayout(v, p)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        togglePanel()
                    } else {
                        handleOnLeft = p.x + w / 2 < screenW / 2
                        p.x = if (handleOnLeft) 0 else screenW - w
                        wm.updateViewLayout(v, p)
                    }
                    true
                }
                else -> false
            }
        }
        wm.addView(v, p)
        handle = v
        handleParams = p
    }

    // ---------- Panel menu ----------

    private fun togglePanel() {
        if (panel == null) showPanel() else hidePanel()
    }

    private fun showPanel() {
        val hp = handleParams ?: return
        val tiles = listOf(
            Tile("Browser") { openBrowser("https://www.google.com") },
            Tile("Scan") { startScan() },
            Tile("Terjemah") { openBrowser("https://translate.google.com") },
            Tile("Claude") { openAi("com.anthropic.claude", "https://claude.ai") },
            Tile("ChatGPT") { openAi("com.openai.chatgpt", "https://chatgpt.com") },
            Tile("Gemini") { openAi("com.google.android.apps.bard", "https://gemini.google.com") },
            Tile("Wikipedia") { openBrowser("https://id.m.wikipedia.org") },
            Tile("Tutup\nJendela") { windows.toList().forEach { it.close() } },
            Tile("Berhenti") { stopSelf() }
        )

        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedBg(0xEE262626.toInt(), dp(16).toFloat())
            setPadding(dp(6), dp(6), dp(6), dp(6))
            alpha = prefs.getInt("menu_alpha", 95) / 100f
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
                    layoutParams = LinearLayout.LayoutParams(0, dp(56), 1f).apply {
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
        p.addView(sliderRow("Opasitas menu", "menu_alpha", 95) { panel?.alpha = it })
        p.addView(sliderRow("Opasitas sidebar", "side_alpha", 90) { handle?.alpha = it })

        val panelW = dp(270)
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val lp = overlayParams(panelW, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            x = if (handleOnLeft) hp.x + dp(24) else (screenW - dp(20) - panelW - dp(4))
            y = hp.y.coerceAtMost(maxOf(0, screenH - dp(360)))
        }
        wm.addView(p, lp)
        panel = p
    }

    private fun sliderRow(
        label: String, key: String, default: Int, apply: (Float) -> Unit
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), 0)
        }
        val tv = TextView(this).apply {
            text = "$label ${prefs.getInt(key, default)}%"
            textSize = 11f
            setTextColor(0xFFCCCCCC.toInt())
        }
        val sb = SeekBar(this).apply {
            max = 80
            progress = prefs.getInt(key, default) - 20
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = progress + 20
                    tv.text = "$label $value%"
                    prefs.edit().putInt(key, value).apply()
                    apply(value / 100f)
                }

                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }
        row.addView(tv)
        row.addView(sb)
        return row
    }

    private fun hidePanel() {
        panel?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        panel = null
    }

    // ---------- Pintasan AI & browser ----------

    private fun openAi(pkg: String, webUrl: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i != null) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(i)
        } else {
            openBrowser(webUrl)
        }
    }

    private fun openBrowser(url: String) {
        val w = BrowserWindow(this, wm, url, windows.size % 6) { windows.remove(it) }
        windows.add(w)
        w.show()
    }

    // ---------- Scan area layar ----------

    private fun startScan() {
        startActivity(
            Intent(this, ScanActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    private fun startCapture(code: Int, data: Intent) {
        hidePanel()
        handle?.visibility = View.INVISIBLE
        promoteToProjection()
        ui.postDelayed({
            try {
                captureScreen(code, data)
            } catch (e: Exception) {
                fail("Tangkap layar gagal: ${e.message}")
            }
        }, 500)
    }

    @Suppress("DEPRECATION")
    private fun captureScreen(code: Int, data: Intent) {
        val mpm = getSystemService(MediaProjectionManager::class.java)
        val projection = mpm.getMediaProjection(code, data)
        val dm = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(dm)
        val w = dm.widthPixels
        val h = dm.heightPixels
        val reader = ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)
        projection.registerCallback(object : MediaProjection.Callback() {}, ui)
        val vd = projection.createVirtualDisplay(
            "scan", w, h, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface, null, null
        )
        var done = false

        fun release() {
            try { vd.release() } catch (e: Exception) { }
            try { projection.stop() } catch (e: Exception) { }
            try { reader.close() } catch (e: Exception) { }
        }

        reader.setOnImageAvailableListener({ r ->
            if (done) return@setOnImageAvailableListener
            val img = try { r.acquireLatestImage() } catch (e: Exception) { null }
                ?: return@setOnImageAvailableListener
            done = true
            val shot = try {
                val plane = img.planes[0]
                val rowPadding = plane.rowStride - plane.pixelStride * w
                val wide = Bitmap.createBitmap(
                    w + rowPadding / plane.pixelStride, h, Bitmap.Config.ARGB_8888
                )
                wide.copyPixelsFromBuffer(plane.buffer)
                Bitmap.createBitmap(wide, 0, 0, w, h)
            } finally {
                img.close()
            }
            ui.post {
                release()
                showSelection(shot)
            }
        }, ui)

        ui.postDelayed({
            if (!done) {
                done = true
                release()
                fail("Tangkap layar gagal, coba lagi")
            }
        }, 4000)
    }

    private fun showSelection(shot: Bitmap) {
        val v = SelectionView(this, shot) { bmp, target -> onSelectionDone(bmp, target) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(v, lp)
        selection = v
    }

    private fun onSelectionDone(bmp: Bitmap?, target: String) {
        val v = selection ?: return
        try { wm.removeView(v) } catch (e: Exception) { }
        selection = null
        handle?.visibility = View.VISIBLE
        if (bmp != null) shareImage(bmp, target)
    }

    private fun shareImage(bmp: Bitmap, target: String) {
        val file = File(cacheDir, "scan.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = Uri.parse("content://$packageName.scan/scan.png?t=${System.currentTimeMillis()}")
        val pkg = when (target) {
            "claude" -> "com.anthropic.claude"
            "chatgpt" -> "com.openai.chatgpt"
            "gemini" -> "com.google.android.apps.bard"
            else -> null
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("scan", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            if (pkg != null) setPackage(pkg)
        }
        try {
            if (pkg == null) {
                startActivity(
                    Intent.createChooser(send, "Kirim ke").addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                )
            } else {
                startActivity(send)
            }
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                this, "Aplikasinya belum terpasang atau tidak bisa menerima gambar", Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun fail(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        handle?.visibility = View.VISIBLE
    }

    companion object {
        const val ACTION_STOP = "com.example.floatingtools.STOP"
        const val ACTION_SCAN_RESULT = "com.example.floatingtools.SCAN_RESULT"
        const val ACTION_SCAN_CANCEL = "com.example.floatingtools.SCAN_CANCEL"
    }
}

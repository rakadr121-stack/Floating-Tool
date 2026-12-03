package com.example.floatingtools

import android.app.ActivityOptions
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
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
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File
import java.io.FileOutputStream
import kotlin.math.abs

/** ScrollView yang tingginya dibatasi, supaya menu panjang bisa digulir. */
private class MaxHeightScroll(ctx: Context, private val maxH: Int) : ScrollView(ctx) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(
            widthMeasureSpec,
            View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST)
        )
    }
}

class FloatingService : Service() {

    private enum class Screen(val title: String, val icon: String) {
        MAIN("Menu Utama", "🏠"),
        AI("AI", "🤖"),
        APPS("Aplikasi Saya", "▦"),
        INSTALLED("Aplikasi Terpasang", "📱"),
        SHORTCUTS("Pintasan", "⚡"),
        SETTINGS("Pengaturan", "⚙"),
        THEME("Tema", "🎨"),
        HELP("Bantuan", "❓"),
        ABOUT("Tentang", "ℹ")
    }

    private class Site(val name: String, val icon: String, val url: String)

    private val aiSites = listOf(
        Site("Claude", "✳", "https://claude.ai"),
        Site("ChatGPT", "◎", "https://chatgpt.com"),
        Site("Gemini", "✦", "https://gemini.google.com"),
        Site("Perplexity", "⌕", "https://www.perplexity.ai"),
        Site("DeepSeek", "◉", "https://chat.deepseek.com")
    )

    private val webSites = listOf(
        Site("YouTube", "▶", "https://m.youtube.com"),
        Site("WhatsApp", "💬", "https://web.whatsapp.com"),
        Site("Telegram", "✈", "https://web.telegram.org/a/"),
        Site("Instagram", "📷", "https://www.instagram.com"),
        Site("X", "✖", "https://x.com"),
        Site("Facebook", "f", "https://m.facebook.com"),
        Site("TikTok", "♪", "https://www.tiktok.com"),
        Site("Spotify", "♫", "https://open.spotify.com"),
        Site("Maps", "📍", "https://maps.google.com"),
        Site("Terjemah", "🌐", "https://translate.google.com"),
        Site("Wikipedia", "W", "https://id.m.wikipedia.org"),
        Site("Google", "G", "https://www.google.com")
    )

    private lateinit var wm: WindowManager
    private lateinit var notif: Notification
    private lateinit var prefs: SharedPreferences
    private val ui = Handler(Looper.getMainLooper())

    private var handle: View? = null
    private var handleParams: WindowManager.LayoutParams? = null
    private var handleOnLeft = true
    private var panel: LinearLayout? = null
    private var screen = Screen.MAIN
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
            NotificationChannel(channelId, "RK floating app", NotificationManager.IMPORTANCE_LOW)
        )
        val stop = PendingIntent.getService(
            this, 0,
            Intent(this, FloatingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        @Suppress("DEPRECATION")
        notif = Notification.Builder(this, channelId)
            .setContentTitle("RK floating app aktif")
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

    // ---------- Sidebar abu-abu (pegangan di tepi layar) ----------

    private fun showHandle() {
        val w = dp(20)
        val h = dp(84)
        val v = View(this).apply {
            background = roundedBg(0xFF8E8E93.toInt(), dp(10).toFloat())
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
        screen = Screen.MAIN
        val p = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = prefs.getInt("menu_alpha", 95) / 100f
        }
        panel = p
        renderPanel()

        val panelW = dp(280)
        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val lp = overlayParams(panelW, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            x = if (handleOnLeft) hp.x + dp(24) else (screenW - dp(20) - panelW - dp(4))
            y = (hp.y - dp(16)).coerceIn(dp(24), maxOf(dp(24), screenH - dp(480)))
        }
        wm.addView(p, lp)
    }

    private fun hidePanel() {
        panel?.let {
            try { wm.removeView(it) } catch (e: Exception) { }
        }
        panel = null
    }

    private fun goTo(s: Screen) {
        screen = s
        renderPanel()
    }

    private fun renderPanel() {
        val p = panel ?: return
        p.removeAllViews()
        p.background = panelBg()
        p.addView(header())
        p.addView(divider())
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(2), dp(4), dp(6))
        }
        fillBody(body)
        val maxH = minOf((resources.displayMetrics.heightPixels * 0.6f).toInt(), dp(420))
        val sv = MaxHeightScroll(this, maxH)
        sv.addView(body)
        p.addView(sv)
    }

    @Suppress("DEPRECATION")
    private fun fillBody(body: LinearLayout) {
        when (screen) {
            Screen.MAIN -> {
                body.addView(row("🤖", "AI", true) { goTo(Screen.AI) })
                body.addView(row("▦", "Aplikasi Saya", true) { goTo(Screen.APPS) })
                body.addView(row("⚡", "Pintasan", true) { goTo(Screen.SHORTCUTS) })
                body.addView(row("⚙", "Pengaturan", true) { goTo(Screen.SETTINGS) })
                body.addView(row("🎨", "Tema", true) { goTo(Screen.THEME) })
                body.addView(row("❓", "Bantuan", true) { goTo(Screen.HELP) })
                body.addView(row("ℹ", "Tentang", true) { goTo(Screen.ABOUT) })
                body.addView(divider())
                body.addView(row("⏻", "Keluar", false, 0xFFEF4444.toInt()) { stopSelf() })
            }
            Screen.AI -> {
                aiSites.forEach { s ->
                    body.addView(row(s.icon, s.name, false) { openSite(s) })
                }
                body.addView(note("Dibuka sebagai jendela web melayang. Kalau login Google ditolak, pakai login email."))
            }
            Screen.APPS -> {
                webSites.forEach { s ->
                    body.addView(row(s.icon, s.name, false) { openSite(s) })
                }
                body.addView(divider())
                body.addView(row("📱", "Aplikasi terpasang", true) { goTo(Screen.INSTALLED) })
            }
            Screen.INSTALLED -> {
                val pm = packageManager
                val list = pm.queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0
                )
                    .filter { it.activityInfo.packageName != packageName }
                    .sortedBy { it.loadLabel(pm).toString().lowercase() }
                body.addView(note("Dibuka seperti biasa. Baru tampil melayang kalau HP mendukung jendela freeform."))
                list.forEach { info ->
                    body.addView(
                        appRow(
                            info.loadIcon(pm),
                            info.loadLabel(pm).toString(),
                            info.activityInfo.packageName
                        )
                    )
                }
            }
            Screen.SHORTCUTS -> {
                body.addView(row("📷", "Scan layar", false) {
                    hidePanel()
                    startScan()
                })
                body.addView(row("🌐", "Browser", false) {
                    hidePanel()
                    openBrowser("https://www.google.com", "Browser")
                })
                body.addView(row("✖", "Tutup semua jendela", false) {
                    hidePanel()
                    windows.toList().forEach { it.close() }
                })
            }
            Screen.SETTINGS -> {
                body.addView(sliderRow("Opasitas menu", "menu_alpha", 95, 20) { panel?.alpha = it / 100f })
                body.addView(sliderRow("Opasitas sidebar", "side_alpha", 90, 20) { handle?.alpha = it / 100f })
                body.addView(sliderRow("Opasitas jendela", "win_alpha", 100, 30) { v ->
                    windows.forEach { it.setWindowAlpha(v / 100f) }
                })
                body.addView(sliderRow("Ukuran jendela baru", "win_size", 90, 50) { })
            }
            Screen.THEME -> {
                val cur = accent()
                PALETTE.toList().chunked(4).forEach { colors ->
                    val r = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_HORIZONTAL
                    }
                    colors.forEach { c ->
                        val dot = View(this).apply {
                            background = GradientDrawable().apply {
                                shape = GradientDrawable.OVAL
                                setColor(c)
                                if (c == cur) setStroke(dp(3), Color.WHITE)
                            }
                            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                                setMargins(dp(8), dp(8), dp(8), dp(8))
                            }
                            setOnClickListener {
                                prefs.edit().putInt("accent", c).apply()
                                renderPanel()
                            }
                        }
                        r.addView(dot)
                    }
                    body.addView(r)
                }
                body.addView(note("Warna dipakai di menu dan jendela baru."))
            }
            Screen.HELP -> {
                body.addView(
                    note(
                        "• Ketuk pegangan abu-abu di tepi layar untuk membuka menu.\n" +
                            "• Geser pegangan untuk memindahkannya.\n" +
                            "• Geser jendela lewat bilah judul, ubah ukuran lewat pojok kanan bawah.\n" +
                            "• Scan: tangkap layar, tarik kotak di area yang dipilih, lalu kirim ke AI."
                    )
                )
            }
            Screen.ABOUT -> {
                body.addView(note("RK floating app\nVersi 1.0\nPanel melayang, jendela web mini, dan scan layar."))
            }
        }
    }

    // ---------- Komponen tampilan ----------

    private fun txt(text: String, size: Float, color: Int = Color.WHITE): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
        }

    private fun note(text: String): TextView =
        txt(text, 12f, COLOR_MUTED).apply {
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setLineSpacing(0f, 1.2f)
        }

    private fun divider(): View =
        View(this).apply {
            setBackgroundColor(COLOR_DIVIDER)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
            ).apply { setMargins(dp(8), dp(4), dp(8), dp(4)) }
        }

    private fun header(): View {
        val acc = accent()
        val h = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(10), dp(6), dp(8))
        }
        if (screen != Screen.MAIN) {
            h.addView(txt("‹", 24f).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(36))
                setOnClickListener {
                    goTo(if (screen == Screen.INSTALLED) Screen.APPS else Screen.MAIN)
                }
            })
        }
        h.addView(txt(screen.icon, 15f, onAccent(acc)).apply {
            gravity = Gravity.CENTER
            background = roundedBg(acc, dp(16).toFloat())
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
        })
        h.addView(txt(screen.title, 16f).apply {
            setTypeface(typeface, Typeface.BOLD)
            setPadding(dp(10), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        h.addView(txt("✕", 18f).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
            setOnClickListener { hidePanel() }
        })
        return h
    }

    private fun row(
        icon: String, label: String, chevron: Boolean,
        color: Int = Color.WHITE, onClick: () -> Unit
    ): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(2))
            minimumHeight = dp(46)
            setOnClickListener { onClick() }
        }
        r.addView(txt(icon, 18f, color).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
        })
        r.addView(txt(label, 14f, color).apply {
            setPadding(dp(8), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (chevron) r.addView(txt("›", 20f, COLOR_MUTED))
        return r
    }

    private fun appRow(icon: Drawable, label: String, pkg: String): View {
        val r = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(2), dp(8), dp(2))
            minimumHeight = dp(46)
            setOnClickListener { launchApp(pkg) }
        }
        val iv = ImageView(this).apply {
            setImageDrawable(icon)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32))
        }
        r.addView(iv)
        r.addView(txt(label, 14f).apply {
            setPadding(dp(12), 0, 0, 0)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        return r
    }

    private fun sliderRow(
        label: String, key: String, def: Int, min: Int, onChange: (Int) -> Unit
    ): LinearLayout {
        val acc = accent()
        val cur = prefs.getInt(key, def)
        val r = LinearLayout(this).ap prefs.getInt(key, default) - 20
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

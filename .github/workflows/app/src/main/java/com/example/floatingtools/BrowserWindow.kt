package com.example.floatingtools

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Jendela web melayang: geser lewat bilah judul, ubah ukuran lewat strip bawah,
 * minimize (–), maximize (▢), dan tutup (✕).
 */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
class BrowserWindow(
    private val ctx: Context,
    private val wm: WindowManager,
    private val startUrl: String,
    private val title: String,
    index: Int,
    private val onClosed: (BrowserWindow) -> Unit
) {
    private val prefs = ctx.getSharedPreferences("floating_tools", Context.MODE_PRIVATE)
    private val screenW = ctx.resources.displayMetrics.widthPixels
    private val screenH = ctx.resources.displayMetrics.heightPixels
    private val scale = prefs.getInt("win_size", 90) / 100f
    private val params = overlayParams((screenW * scale).toInt(), (screenH * 0.55f * scale).toInt())
    private val imm = ctx.getSystemService(InputMethodManager::class.java)

    private var fullHeight = params.height
    private var minimized = false
    private var maximized = false
    private var saved = intArrayOf(0, 0, 0, 0)
    private var windowFocusable = false

    private val web = WebView(ctx)
    private val urlBar = EditText(ctx)
    private lateinit var minBtn: TextView
    private lateinit var maxBtn: TextView
    private lateinit var nav: LinearLayout
    private lateinit var grip: TextView

    private val root = object : LinearLayout(ctx) {
        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            // Tombol Back saat keyboard aktif: tutup keyboard, jangan keluar dari aplikasi di bawah.
            if (event.keyCode == KeyEvent.KEYCODE_BACK && windowFocusable) {
                if (event.action == KeyEvent.ACTION_UP) setWindowFocusable(false)
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }

    init {
        params.x = ctx.dp(16) + index * ctx.dp(24)
        params.y = ctx.dp(100) + index * ctx.dp(32)
        root.alpha = prefs.getInt("win_alpha", 100) / 100f
        buildUi()
    }

    private fun buildUi() {
        val acc = ctx.accent()
        val windowTitle = title
        root.orientation = LinearLayout.VERTICAL
        root.background = ctx.panelBg(14)
        root.clipToOutline = true

        fun iconBtn(label: String, size: Float = 16f, onClick: () -> Unit) = TextView(ctx).apply {
            text = label
            textSize = size
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ctx.dp(36), ctx.dp(40))
            setOnClickListener { onClick() }
        }

        // ---- Bilah judul (area geser yang lebar) ----
        val badge = TextView(ctx).apply {
            text = "◈"
            textSize = 15f
            setTextColor(onAccent(acc))
            gravity = Gravity.CENTER
            background = roundedBg(acc, ctx.dp(8).toFloat())
            layoutParams = LinearLayout.LayoutParams(ctx.dp(30), ctx.dp(30))
        }
        val titleText = TextView(ctx).apply {
            text = windowTitle
            textSize = 13f
            setTextColor(Color.WHITE)
            setTypeface(typeface, Typeface.BOLD)
            maxLines = 1
        }
        val subText = TextView(ctx).apply {
            text = "Always on Top"
            textSize = 10f
            setTextColor(COLOR_MUTED)
        }
        val titles = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = ctx.dp(8) }
            addView(titleText)
            addView(subText)
        }
        minBtn = iconBtn("–", 18f) { toggleMinimize() }
        maxBtn = iconBtn("▢") { toggleMaximize() }

        val titleBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(COLOR_BAR)
            setPadding(ctx.dp(8), 0, ctx.dp(4), 0)
            minimumHeight = ctx.dp(46)
        }
        titleBar.addView(badge)
        titleBar.addView(titles)
        titleBar.addView(minBtn)
        titleBar.addView(maxBtn)
        titleBar.addView(iconBtn("✕") { close() })
        attachDrag(titleBar, wm, root, params)

        // ---- Bilah navigasi: kembali, maju, muat ulang, alamat ----
        nav = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(COLOR_BG)
            setPadding(ctx.dp(4), ctx.dp(4), ctx.dp(4), ctx.dp(4))
        }

        urlBar.apply {
            hint = "Cari atau ketik alamat"
            textSize = 13f
            setTextColor(Color.WHITE)
            setHintTextColor(COLOR_MUTED)
            background = roundedBg(COLOR_FIELD, ctx.dp(16).toFloat())
            setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            layoutParams = LinearLayout.LayoutParams(0, ctx.dp(34), 1f).apply {
                marginStart = ctx.dp(2)
                marginEnd = ctx.dp(2)
            }
            setOnTouchListener { v, e ->
                if (e.action == MotionEvent.ACTION_DOWN && !windowFocusable) {
                    setWindowFocusable(true)
                    v.postDelayed({
                        v.requestFocus()
                        imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
                    }, 120)
                }
                false
            }
            setOnEditorActionListener { v, _, _ ->
                load(v.text.toString())
                setWindowFocusable(false)
                true
            }
        }
        nav.addView(iconBtn("←") { if (web.canGoBack()) web.goBack() })
        nav.addView(iconBtn("→") { if (web.canGoForward()) web.goForward() })
        nav.addView(iconBtn("⟳") { web.reload() })
        nav.addView(urlBar)

        // ---- WebView ----
        web.apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            // Hilangkan penanda "wv" supaya sebagian situs (login, dll.) mau memuat versi normal.
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    if (!urlBar.hasFocus() && url != null) urlBar.setText(url)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?, request: WebResourceRequest?
                ): Boolean {
                    val scheme = request?.url?.scheme ?: return false
                    return scheme != "http" && scheme != "https"
                }
            }
        }

        // ---- Pegangan ubah ukuran (strip bawah) ----
        grip = TextView(ctx).apply {
            text = "◢   "
            textSize = 16f
            setTextColor(COLOR_MUTED)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setBackgroundColor(COLOR_BAR)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ctx.dp(28)
            )
        }
        var sx = 0f
        var sy = 0f
        var ow = 0
        var oh = 0
        grip.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    sx = e.rawX; sy = e.rawY
                    ow = params.width; oh = params.height
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.width = (ow + (e.rawX - sx)).toInt().coerceIn(ctx.dp(200), screenW)
                    params.height = (oh + (e.rawY - sy)).toInt().coerceIn(ctx.dp(160), screenH)
                    fullHeight = params.height
                    wm.updateViewLayout(root, params)
                    true
                }
                else -> true
            }
        }

        root.addView(
            titleBar,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(nav)
        root.addView(web)
        root.addView(grip)
    }

    private fun normalize(input: String): String {
        val t = input.trim()
        return when {
            t.startsWith("http://") || t.startsWith("https://") -> t
            t.isEmpty() -> "https://www.google.com"
            t.contains(" ") || !t.contains(".") ->
                "https://www.google.com/search?q=" + Uri.encode(t)
            else -> "https://$t"
        }
    }

    private fun load(input: String) = web.loadUrl(normalize(input))

    private fun setWindowFocusable(focusable: Boolean) {
        if (windowFocusable == focusable) return
        windowFocusable = focusable
        params.flags = if (focusable) {
            params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        wm.updateViewLayout(root, params)
        if (!focusable) {
            imm.hideSoftInputFromWindow(urlBar.windowToken, 0)
            urlBar.clearFocus()
        }
    }

    private fun toggleMinimize() {
        minimized = !minimized
        val vis = if (minimized) View.GONE else View.VISIBLE
        nav.visibility = vis
        web.visibility = vis
        grip.visibility = vis
        params.height = if (minimized) WindowManager.LayoutParams.WRAP_CONTENT else fullHeight
        minBtn.text = if (minimized) "▣" else "–"
        wm.updateViewLayout(root, params)
    }

    private fun toggleMaximize() {
        if (minimized) toggleMinimize()
        if (!maximized) {
            saved = intArrayOf(params.x, params.y, params.width, params.height)
            params.x = 0
            params.y = 0
            params.width = screenW
            params.height = screenH
        } else {
            params.x = saved[0]
            params.y = saved[1]
            params.width = saved[2]
            params.height = saved[3]
        }
        fullHeight = params.height
        maximized = !maximized
        maxBtn.text = if (maximized) "❐" else "▢"
        wm.updateViewLayout(root, params)
    }

    fun setWindowAlpha(a: Float) {
        root.alpha = a
    }

    fun show() {
        wm.addView(root, params)
        load(startUrl)
    }

    fun close() {
        try {
            wm.removeView(root)
        } catch (e: Exception) {
            // sudah dilepas
        }
        web.stopLoading()
        web.destroy()
        onClosed(this)
    }
}

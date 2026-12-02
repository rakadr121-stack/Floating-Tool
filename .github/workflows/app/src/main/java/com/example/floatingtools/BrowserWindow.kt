package com.example.floatingtools

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.text.InputType
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Jendela browser mini yang melayang: bisa digeser, diubah ukurannya, di-minimize, dan ditutup. */
@SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
class BrowserWindow(
    private val ctx: Context,
    private val wm: WindowManager,
    private val startUrl: String,
    index: Int,
    private val onClosed: (BrowserWindow) -> Unit
) {
    private val screenW = ctx.resources.displayMetrics.widthPixels
    private val screenH = ctx.resources.displayMetrics.heightPixels
    private val params = overlayParams((screenW * 0.9f).toInt(), (screenH * 0.5f).toInt())
    private val imm = ctx.getSystemService(InputMethodManager::class.java)

    private var fullHeight = params.height
    private var minimized = false
    private var windowFocusable = false

    private val web = WebView(ctx)
    private val urlBar = EditText(ctx)
    private lateinit var minBtn: TextView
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
        buildUi()
    }

    private fun buildUi() {
        root.orientation = LinearLayout.VERTICAL
        root.background = roundedBg(0xFF1E1E1E.toInt(), ctx.dp(14).toFloat())
        root.clipToOutline = true

        // ---- Bilah atas: kembali, alamat, minimize, tutup ----
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF2B2B2B.toInt())
            setPadding(ctx.dp(4), 0, ctx.dp(4), 0)
        }

        fun barButton(label: String, onClick: () -> Unit) = TextView(ctx).apply {
            text = label
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(ctx.dp(38), ctx.dp(44))
            setOnClickListener { onClick() }
        }

        urlBar.apply {
            hint = "Cari atau ketik alamat"
            textSize = 13f
            setTextColor(Color.WHITE)
            setHintTextColor(0xFF999999.toInt())
            background = roundedBg(0xFF3A3A3A.toInt(), ctx.dp(16).toFloat())
            setPadding(ctx.dp(12), 0, ctx.dp(12), 0)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO
            layoutParams = LinearLayout.LayoutParams(0, ctx.dp(34), 1f).apply {
                marginStart = ctx.dp(4)
                marginEnd = ctx.dp(4)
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

        minBtn = barButton("–") { toggleMinimize() }
        bar.addView(barButton("←") { if (web.canGoBack()) web.goBack() })
        bar.addView(urlBar)
        bar.addView(minBtn)
        bar.addView(barButton("✕") { close() })
        attachDrag(bar, wm, root, params)

        // ---- WebView ----
        web.apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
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
            text = "◢  "
            textSize = 14f
            setTextColor(0xFFAAAAAA.toInt())
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF2B2B2B.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, ctx.dp(22)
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

        root.addView(bar, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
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
        web.visibility = vis
        grip.visibility = vis
        params.height = if (minimized) WindowManager.LayoutParams.WRAP_CONTENT else fullHeight
        minBtn.text = if (minimized) "▢" else "–"
        wm.updateViewLayout(root, params)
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

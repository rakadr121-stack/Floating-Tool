package com.example.floatingtools

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min

/**
 * Layar penuh berisi tangkapan layar yang dibekukan. Pengguna menarik kotak untuk memilih area,
 * lalu memilih tujuan: Claude, ChatGPT, Gemini, atau Bagikan.
 * onDone(bitmap, tujuan); bitmap null = dibatalkan.
 */
class SelectionView(
    ctx: Context,
    private val shot: Bitmap,
    private val onDone: (Bitmap?, String) -> Unit
) : FrameLayout(ctx) {

    private val dimPaint = Paint().apply { color = 0x99000000.toInt() }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = ctx.dp(2).toFloat()
    }
    private val dst = Rect()
    private var rect: RectF? = null
    private var startX = 0f
    private var startY = 0f
    private val hint = TextView(ctx)
    private val bar = LinearLayout(ctx)

    init {
        setWillNotDraw(false)

        hint.apply {
            text = "Tarik untuk memilih area"
            setTextColor(Color.WHITE)
            textSize = 14f
            background = roundedBg(0xAA000000.toInt(), ctx.dp(16).toFloat())
            setPadding(ctx.dp(16), ctx.dp(8), ctx.dp(16), ctx.dp(8))
        }
        addView(
            hint,
            LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { topMargin = ctx.dp(72) }
        )

        bar.apply {
            orientation = LinearLayout.HORIZONTAL
            background = roundedBg(0xEE262626.toInt(), ctx.dp(20).toFloat())
            setPadding(ctx.dp(8), ctx.dp(6), ctx.dp(8), ctx.dp(6))
            visibility = View.GONE
        }
        listOf("Claude" to "claude", "ChatGPT" to "chatgpt", "Gemini" to "gemini", "Bagikan" to "share")
            .forEach { (label, key) -> bar.addView(barButton(label) { confirm(key) }) }
        bar.addView(barButton("✕") { onDone(null, "") })
        addView(
            bar,
            LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            ).apply { bottomMargin = ctx.dp(48) }
        )
    }

    private fun barButton(label: String, onClick: () -> Unit) = TextView(context).apply {
        text = label
        textSize = 12f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        setPadding(context.dp(8), context.dp(8), context.dp(8), context.dp(8))
        setOnClickListener { onClick() }
    }

    private fun confirm(target: String) {
        val r = rect ?: return
        val sx = shot.width / width.toFloat()
        val sy = shot.height / height.toFloat()
        val l = (r.left * sx).toInt().coerceIn(0, shot.width - 1)
        val t = (r.top * sy).toInt().coerceIn(0, shot.height - 1)
        val rr = (r.right * sx).toInt().coerceIn(l + 1, shot.width)
        val b = (r.bottom * sy).toInt().coerceIn(t + 1, shot.height)
        onDone(Bitmap.createBitmap(shot, l, t, rr - l, b - t), target)
    }

    override fun onDraw(c: Canvas) {
        dst.set(0, 0, width, height)
        c.drawBitmap(shot, null, dst, null)
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        rect?.let { r ->
            c.save()
            c.clipRect(r)
            c.drawBitmap(shot, null, dst, null)
            c.restore()
            c.drawRect(r, borderPaint)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.action) {
            MotionEvent.ACTION_DOWN -> {
                startX = e.x
                startY = e.y
                rect = null
                bar.visibility = View.GONE
                hint.visibility = View.GONE
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                rect = RectF(min(startX, e.x), min(startY, e.y), max(startX, e.x), max(startY, e.y))
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                val r = rect
                if (r != null && r.width() > context.dp(24) && r.height() > context.dp(24)) {
                    bar.visibility = View.VISIBLE
                } else {
                    rect = null
                    hint.visibility = View.VISIBLE
                    invalidate()
                }
            }
        }
        return true
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_UP) onDone(null, "")
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}

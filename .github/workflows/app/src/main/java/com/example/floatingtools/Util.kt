package com.example.floatingtools

import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import kotlin.math.abs

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

fun roundedBg(color: Int, radiusPx: Float): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
    }

/** Parameter jendela overlay: tidak mengambil fokus, sentuhan di luar tetap lewat ke aplikasi di bawah. */
fun overlayParams(w: Int, h: Int): WindowManager.LayoutParams =
    WindowManager.LayoutParams(
        w, h,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

/** Membuat [handle] bisa digeser untuk memindahkan jendela [target]. Ketukan singkat memanggil [onTap]. */
fun attachDrag(
    handle: View,
    wm: WindowManager,
    target: View,
    p: WindowManager.LayoutParams,
    onTap: (() -> Unit)? = null,
    onDragStart: (() -> Unit)? = null
) {
    var startX = 0f
    var startY = 0f
    var origX = 0
    var origY = 0
    var dragging = false
    handle.setOnTouchListener { _, e ->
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
                    onDragStart?.invoke()
                }
                if (dragging) {
                    p.x = origX + dx
                    p.y = origY + dy
                    wm.updateViewLayout(target, p)
                }
                true
            }
            MotionEvent.ACTION_UP -> {
                if (!dragging) onTap?.invoke()
                true
            }
            else -> false
        }
    }
}

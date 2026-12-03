package com.example.floatingtools

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable

val COLOR_BG = 0xFF14141F.toInt()
val COLOR_BAR = 0xFF1B1B2B.toInt()
val COLOR_FIELD = 0xFF24243A.toInt()
val COLOR_DIVIDER = 0xFF2A2A3C.toInt()
val COLOR_MUTED = 0xFF9A9AB0.toInt()
val DEFAULT_ACCENT = 0xFF8B3DFF.toInt()

val PALETTE = intArrayOf(
    0xFF8B3DFF.toInt(), 0xFF3B82F6.toInt(), 0xFF22D3EE.toInt(), 0xFF4ADE80.toInt(),
    0xFFFACC15.toInt(), 0xFFFB923C.toInt(), 0xFFEF4444.toInt(), 0xFFEC4899.toInt(),
    0xFF14B8A6.toInt(), 0xFF6366F1.toInt(), 0xFFB0B0B0.toInt(), 0xFFFFFFFF.toInt()
)

/** Warna aksen pilihan pengguna (menu Tema). */
fun Context.accent(): Int =
    getSharedPreferences("floating_tools", Context.MODE_PRIVATE).getInt("accent", DEFAULT_ACCENT)

fun withAlpha(color: Int, alpha: Int): Int = (color and 0x00FFFFFF) or (alpha shl 24)

/** Warna teks/ikon yang terbaca di atas warna aksen. */
fun onAccent(color: Int): Int {
    val r = (color shr 16) and 0xFF
    val g = (color shr 8) and 0xFF
    val b = color and 0xFF
    val lum = 0.299 * r + 0.587 * g + 0.114 * b
    return if (lum > 170) Color.BLACK else Color.WHITE
}

/** Latar gelap bersudut bulat dengan garis tipis berwarna aksen. */
fun Context.panelBg(radiusDp: Int = 16): GradientDrawable =
    GradientDrawable().apply {
        setColor(COLOR_BG)
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), withAlpha(accent(), 0x99))
    }

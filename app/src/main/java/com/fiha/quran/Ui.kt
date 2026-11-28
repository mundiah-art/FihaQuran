package com.fiha.quran

import android.content.Context
import android.view.View
import android.widget.Button
import java.util.Locale
import kotlin.math.roundToInt

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

fun Button.setup(label: String, onClick: () -> Unit) {
    text = label
    isAllCaps = false
    visibility = View.VISIBLE
    setOnClickListener { onClick() }
}

fun formatMb(bytes: Long): String = String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)

package com.image.resizer.pixconverter.pixcompressor.app.extensions

import android.R
import android.content.Context
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.Toast
import androidx.fragment.app.Fragment
import com.google.android.material.snackbar.Snackbar

// ─── View Extensions ─────────────────────────────────────────────────────────

fun View.show() { visibility = View.VISIBLE }
fun View.hide() { visibility = View.GONE }
fun View.invisible() { visibility = View.INVISIBLE }
fun View.isVisible() = visibility == View.VISIBLE

fun View.animateIn(context: Context) {
    val anim = AnimationUtils.loadAnimation(context, R.anim.fade_in)
    this.startAnimation(anim)
    show()
}

fun View.animateOut(context: Context) {
    val anim = AnimationUtils.loadAnimation(context, R.anim.fade_out)
    this.startAnimation(anim)
    hide()
}

// ─── Context Extensions ───────────────────────────────────────────────────────

fun Context.toast(message: String, duration: Int = Toast.LENGTH_SHORT) {
    Toast.makeText(this, message, duration).show()
}

fun Context.toastLong(message: String) {
    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

// ─── Fragment Extensions ──────────────────────────────────────────────────────

fun Fragment.toast(message: String) = requireContext().toast(message)
fun Fragment.toastLong(message: String) = requireContext().toastLong(message)

fun Fragment.snackbar(
    message: String,
    duration: Int = Snackbar.LENGTH_SHORT,
    action: Pair<String, () -> Unit>? = null
) {
    val sb = Snackbar.make(requireView(), message, duration)
    action?.let { (label, callback) -> sb.setAction(label) { callback() } }
    sb.show()
}

// ─── Number Extensions ────────────────────────────────────────────────────────

/** Converts a Long bytes value to a human-readable string */
fun Long.toReadableSize(): String {
    if (this <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    val exp = (Math.log(toDouble()) / Math.log(1024.0)).toInt().coerceIn(0, units.size - 1)
    return "%.1f %s".format(this / Math.pow(1024.0, exp.toDouble()), units[exp])
}

/** Clamps an Int to a min/max range */
fun Int.clamp(min: Int, max: Int): Int = coerceIn(min, max)

// ─── String Extensions ────────────────────────────────────────────────────────

fun String.capitalizeFirst(): String = replaceFirstChar { it.uppercase() }

fun String.isImageUri(): Boolean {
    val lower = lowercase()
    return lower.endsWith(".jpg") || lower.endsWith(".jpeg") ||
            lower.endsWith(".png") || lower.endsWith(".webp") ||
            lower.endsWith(".bmp") || lower.endsWith(".heic")
}

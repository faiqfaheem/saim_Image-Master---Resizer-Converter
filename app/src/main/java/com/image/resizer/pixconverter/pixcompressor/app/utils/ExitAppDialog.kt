package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.OvershootInterpolator
import androidx.core.graphics.drawable.toDrawable
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.DialogExitAppBinding

/**
 * Flagship Studio Exit confirmation dialog with gradient hero banner,
 * floating squircle brand icon, live session telemetry, Rate/Share pills,
 * and smooth overshoot entrance animation.
 */
object ExitAppDialog {

    fun show(activity: Activity, onConfirmExit: () -> Unit): Dialog? {
        if (activity.isFinishing || activity.isDestroyed) return null
        val binding = DialogExitAppBinding.inflate(LayoutInflater.from(activity))

        val dialog = Dialog(activity).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(binding.root)
            setCancelable(true)
            setCanceledOnTouchOutside(true)
            window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            window?.setDimAmount(0.62f)
            window?.setLayout(
                (activity.resources.displayMetrics.widthPixels * 0.90f).toInt(),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        // Load studio telemetry off the main thread to avoid UI jank / ANR
        Thread({
            val statsText = runCatching {
                val recentCount = PaperUtils.getRecentFiles().size
                val savedBytes = PaperUtils.getTotalSavedSpace()
                when {
                    recentCount > 0 && savedBytes > 0L -> activity.getString(
                        R.string.exit_dialog_stats_both,
                        recentCount,
                        FileUtils.formatSize(savedBytes)
                    )
                    savedBytes > 0L -> activity.getString(
                        R.string.exit_dialog_stats_saved,
                        FileUtils.formatSize(savedBytes)
                    )
                    recentCount > 0 -> activity.getString(
                        R.string.exit_dialog_stats_files,
                        recentCount
                    )
                    else -> ""
                }
            }.getOrDefault("")
            if (statsText.isNotEmpty() && !activity.isFinishing && !activity.isDestroyed) {
                activity.runOnUiThread {
                    if (dialog.isShowing && !activity.isFinishing && !activity.isDestroyed) {
                        binding.tvExitStats.text = statsText
                        binding.layoutExitStats.visibility = View.VISIBLE
                    }
                }
            }
        }, "exit-dialog-stats").start()

        binding.btnCloseExit.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            dialog.dismiss()
        }

        binding.btnExitStay.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            dialog.dismiss()
        }

        binding.btnExitConfirm.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            dialog.dismiss()
            onConfirmExit()
        }

        binding.btnExitRate.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            dialog.dismiss()
            ShareUtils.openPlayStore(activity)
        }

        binding.btnExitShare.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            dialog.dismiss()
            ShareUtils.shareApp(activity)
        }

        // Crisp springy scale + fade entrance
        binding.cardExitContainer.apply {
            scaleX = 0.88f
            scaleY = 0.88f
            alpha = 0f
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(240L)
                .setInterpolator(OvershootInterpolator(1.1f))
                .start()
        }

        binding.cardExitLogo.apply {
            scaleX = 0.72f
            scaleY = 0.72f
            animate()
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(70L)
                .setDuration(280L)
                .setInterpolator(OvershootInterpolator(1.6f))
                .start()
        }

        dialog.show()
        return dialog
    }
}

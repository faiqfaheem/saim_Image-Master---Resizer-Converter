package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color
import android.net.Uri
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.ViewGroup
import android.view.Window
import androidx.appcompat.app.AppCompatActivity
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.databinding.DialogFullscreenViewerBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Built-in fullscreen zoomable viewer that renders ALL 13+ formats natively
 * (JPG, PNG, WEBP, AVIF, HEIC, GIF, ICO, SVG, PSD, TGA, BMP, TIFF) even when
 * the phone's default Gallery app cannot open specialized formats like PSD/TGA/SVG/ICO.
 */
object FullscreenImageDialog {

    fun show(context: Context, uri: Uri, titleOverride: String? = null) {
        val binding = DialogFullscreenViewerBinding.inflate(LayoutInflater.from(context))
        val dialog = Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(binding.root)
            window?.setBackgroundDrawable(Color.BLACK.toDrawable())
            window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        val hostActivity = findActivity(context)
        if (hostActivity != null && (hostActivity.isFinishing || hostActivity.isDestroyed)) return

        var resolvedName = titleOverride?.takeIf { it.isNotBlank() } ?: ""
        var resolvedSize = 0L
        var resolvedExt = resolvedName.substringAfterLast('.', "").uppercase()
        binding.tvViewerName.text = resolvedName
        binding.tvViewerMeta.text = resolvedExt
        binding.progressViewer.isVisible = true

        // Pinch-to-zoom + pan + double-tap zoom in / zoom out toggle
        var scale = 1f
        var transX = 0f
        var transY = 0f
        var lastX = 0f
        var lastY = 0f

        val scaleDetector = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                scale = (scale * detector.scaleFactor).coerceIn(1f, 5f)
                if (scale <= 1.02f) {
                    transX = 0f
                    transY = 0f
                }
                binding.ivFullscreenImage.scaleX = scale
                binding.ivFullscreenImage.scaleY = scale
                binding.ivFullscreenImage.translationX = transX
                binding.ivFullscreenImage.translationY = transY
                return true
            }
        })

        val gestureDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (scale > 1.05f) {
                    scale = 1f
                    transX = 0f
                    transY = 0f
                } else {
                    scale = 2.5f
                    val iv = binding.ivFullscreenImage
                    val cx = iv.width / 2f
                    val cy = iv.height / 2f
                    transX = ((cx - e.x) * (scale - 1f)).coerceIn(-cx * 1.4f, cx * 1.4f)
                    transY = ((cy - e.y) * (scale - 1f)).coerceIn(-cy * 1.4f, cy * 1.4f)
                }
                binding.ivFullscreenImage.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .translationX(transX)
                    .translationY(transY)
                    .setDuration(200L)
                    .start()
                return true
            }
        })

        binding.ivFullscreenImage.setOnTouchListener { _, ev ->
            gestureDetector.onTouchEvent(ev)
            scaleDetector.onTouchEvent(ev)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = ev.rawX
                    lastY = ev.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!scaleDetector.isInProgress && scale > 1.02f && ev.pointerCount == 1) {
                        transX += ev.rawX - lastX
                        transY += ev.rawY - lastY
                        binding.ivFullscreenImage.translationX = transX
                        binding.ivFullscreenImage.translationY = transY
                    }
                    lastX = ev.rawX
                    lastY = ev.rawY
                }
            }
            true
        }

        binding.btnViewerClose.setOnClickListener { dialog.dismiss() }
        binding.btnViewerShare.setOnClickListener {
            val shareName = resolvedName.ifBlank { "image" }
            val mime = ShareUtils.detectMimeType(context, uri, shareName)
            ShareUtils.shareImage(context, uri, mime)
        }

        InsetsHelper.applyNavigationBar(binding.bannerInsetsContainer)
        val banner = hostActivity?.let { act ->
            BannerAdController(
                activity = act,
                banner = binding.layoutBannerAd,
                remoteKey = PreferencesKeys.FullscreenViewerBanner,
                applyDefaultVerticalPadding = true
            ).also { it.load() }
        }

        dialog.setOnDismissListener {
            banner?.hide()
        }
        dialog.show()

        CoroutineScope(Dispatchers.IO).launch {
            val metaName = titleOverride?.takeIf { it.isNotBlank() } ?: FileUtils.getFileName(context, uri)
            val metaSize = FileUtils.getFileSize(context, uri)
            val metaExt = metaName.substringAfterLast('.', "").uppercase()
            val bmp = UniversalImageDecoder.decodeUri(context, uri, maxDimension = 2048)
            withContext(Dispatchers.Main) {
                if (!dialog.isShowing) {
                    bmp?.recycle()
                    return@withContext
                }
                resolvedName = metaName
                resolvedSize = metaSize
                resolvedExt = metaExt
                binding.tvViewerName.text = metaName
                binding.progressViewer.isVisible = false
                if (bmp != null) {
                    binding.ivFullscreenImage.setImageBitmap(bmp)
                    binding.tvViewerMeta.text = buildString {
                        append("${bmp.width} × ${bmp.height}")
                        if (metaSize > 0L) append(" · ${FileUtils.formatSize(metaSize)}")
                        if (metaExt.isNotBlank()) append(" · $metaExt")
                    }
                } else {
                    binding.tvViewerMeta.text =
                        if (metaSize > 0L) "${FileUtils.formatSize(metaSize)} · $metaExt" else metaExt
                }
            }
        }
    }

    private fun findActivity(context: Context): AppCompatActivity? {
        var ctx: Context? = context
        while (ctx is ContextWrapper) {
            if (ctx is AppCompatActivity) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? AppCompatActivity
    }
}

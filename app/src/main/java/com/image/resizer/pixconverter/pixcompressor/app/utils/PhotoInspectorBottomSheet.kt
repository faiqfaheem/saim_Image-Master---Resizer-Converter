package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.exifinterface.media.ExifInterface
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.SheetPhotoInspectorBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

class PhotoInspectorBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetPhotoInspectorBinding? = null
    private val binding get() = _binding!!

    companion object {
        private const val ARG_URI = "arg_image_uri"

        fun show(fragment: androidx.fragment.app.Fragment, uri: Uri) {
            if (!fragment.isAdded) return
            PhotoInspectorBottomSheet().apply {
                arguments = Bundle().apply { putParcelable(ARG_URI, uri) }
            }.show(fragment.childFragmentManager, "photo_inspector")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetPhotoInspectorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        @Suppress("DEPRECATION")
        val uri: Uri = arguments?.getParcelable(ARG_URI) ?: run {
            dismissAllowingStateLoss()
            return
        }

        binding.btnCloseInspector.setOnClickListener { dismissAllowingStateLoss() }

        viewLifecycleOwner.lifecycleScope.launch {
            val details = withContext(Dispatchers.IO) { readDetails(uri) }
            if (_binding == null) return@launch

            binding.tvInspectorFileName.text = details.fileName
            binding.tvSpecResolution.text = if (details.width > 0 && details.height > 0)
                "${details.width} × ${details.height}" else "—"
            binding.tvSpecSizeFormat.text = "${FileUtils.formatSize(details.size)} · ${details.format}"
            binding.tvSpecMp.text = if (details.width > 0 && details.height > 0) {
                val mp = (details.width.toLong() * details.height.toLong()) / 1_000_000.0
                val ratio = computeAspectLabel(details.width, details.height)
                String.format(Locale.US, "%.1f MP · %s", mp, ratio)
            } else "—"
            binding.tvSpecCamera.text = details.camera.ifBlank { getString(R.string.inspector_unknown) }

            if (details.exifExtra.isNotBlank()) {
                binding.tvSpecExifExtra.text = details.exifExtra
                binding.tvSpecExifExtra.visibility = View.VISIBLE
            } else {
                binding.tvSpecExifExtra.visibility = View.GONE
            }

            if (details.hasGps) {
                binding.ivGpsShield.setColorFilter(
                    ContextCompat.getColor(requireContext(), R.color.brand_amber_500)
                )
                binding.tvGpsTitle.text = getString(R.string.inspector_gps_found)
                binding.tvGpsSub.text = getString(R.string.inspector_gps_found_sub)
                binding.btnStripExif.visibility = View.VISIBLE
                binding.btnStripExif.setOnClickListener {
                    dismissAllowingStateLoss()
                    runCatching {
                        val nav = parentFragment?.findNavController() ?: findNavController()
                        if (nav.currentDestination?.id != R.id.compressorFragment) {
                            nav.navigate(
                                R.id.compressorFragment,
                                Bundle().apply { putParcelable("imageUri", uri) }
                            )
                        }
                    }
                }
            } else {
                binding.ivGpsShield.setColorFilter(
                    ContextCompat.getColor(requireContext(), R.color.brand_green_500)
                )
                binding.tvGpsTitle.text = getString(R.string.inspector_gps_safe)
                binding.tvGpsSub.text = getString(R.string.inspector_gps_safe_sub)
                binding.btnStripExif.visibility = View.GONE
            }
        }
    }

    private data class PhotoDetails(
        val fileName: String,
        val size: Long,
        val width: Int,
        val height: Int,
        val format: String,
        val camera: String,
        val exifExtra: String,
        val hasGps: Boolean
    )

    private fun readDetails(uri: Uri): PhotoDetails {
        val ctx = requireContext()
        val name = FileUtils.getFileName(ctx, uri)
        val size = FileUtils.getFileSize(ctx, uri)
        val (w, h) = FileUtils.getImageDimensions(ctx, uri)
        val ext = name.substringAfterLast('.', "JPG").uppercase(Locale.US)

        var camera = ""
        var hasGps = false
        val extras = mutableListOf<String>()

        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                val make = exif.getAttribute(ExifInterface.TAG_MAKE)?.trim().orEmpty()
                val model = exif.getAttribute(ExifInterface.TAG_MODEL)?.trim().orEmpty()
                camera = when {
                    model.isNotEmpty() && make.isNotEmpty() && !model.startsWith(make, true) -> "$make $model"
                    model.isNotEmpty() -> model
                    else -> make
                }

                val latLong = exif.latLong
                hasGps = latLong != null && (abs(latLong[0]) > 0.0001 || abs(latLong[1]) > 0.0001)

                exif.getAttribute(ExifInterface.TAG_F_NUMBER)?.let { extras.add("f/$it") }
                exif.getAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { extras.add("ISO $it") }
                exif.getAttributeDouble(ExifInterface.TAG_FOCAL_LENGTH, -1.0)
                    .takeIf { it > 0.0 }
                    ?.let { extras.add(String.format(Locale.US, "%.1fmm", it)) }
                exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)?.let {
                    extras.add(it.take(10).replace(':', '-'))
                }
            }
        }

        return PhotoDetails(
            fileName = name,
            size = size,
            width = w,
            height = h,
            format = ext,
            camera = camera,
            exifExtra = extras.joinToString(" · "),
            hasGps = hasGps
        )
    }

    private fun computeAspectLabel(w: Int, h: Int): String {
        val r = w.toFloat() / h.toFloat()
        return when {
            abs(r - 1f) < 0.04f -> "1:1"
            abs(r - 4f / 3f) < 0.05f -> "4:3"
            abs(r - 3f / 4f) < 0.05f -> "3:4"
            abs(r - 16f / 9f) < 0.06f -> "16:9"
            abs(r - 9f / 16f) < 0.06f -> "9:16"
            abs(r - 3f / 2f) < 0.05f -> "3:2"
            abs(r - 2f / 3f) < 0.05f -> "2:3"
            abs(r - 4f / 5f) < 0.05f -> "4:5"
            else -> String.format(Locale.US, "%.2f:1", r)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

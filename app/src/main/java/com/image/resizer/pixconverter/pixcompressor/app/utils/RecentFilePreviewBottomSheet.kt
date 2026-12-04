package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.app.AppCompatActivity
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import coil.load
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.databinding.SheetRecentPreviewBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile

class RecentFilePreviewBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetRecentPreviewBinding? = null
    private val binding get() = _binding!!
    private var banner: BannerAdController? = null

    companion object {
        private const val ARG_FILE = "arg_recent_file"

        fun show(fragment: Fragment, file: RecentFile) {
            if (!fragment.isAdded) return
            RecentFilePreviewBottomSheet().apply {
                arguments = Bundle().apply { putParcelable(ARG_FILE, file) }
            }.show(fragment.childFragmentManager, "recent_preview_sheet")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetRecentPreviewBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        @Suppress("DEPRECATION")
        val file: RecentFile = arguments?.getParcelable(ARG_FILE) ?: run {
            dismissAllowingStateLoss()
            return
        }

        val ctx = requireContext()
        val uri = file.uri.toUri()
        val mime = ShareUtils.detectMimeType(ctx, uri, file.name)
        val isPdf = ShareUtils.isPdfFile(ctx, uri, file.name)

        with(binding) {
            tvPreviewName.text = file.name
            tvPreviewOp.text = file.operationLabel

            tvPreviewMeta.text = buildString {
                if (file.originalSize > 0L && file.originalSize != file.processedSize) {
                    append("${FileUtils.formatSize(file.originalSize)} → ${FileUtils.formatSize(file.processedSize)}")
                } else {
                    append(FileUtils.formatSize(file.processedSize))
                }
                append("  ·  ")
                append(FileUtils.getRelativeTime(file.dateProcessed))
            }

            if (file.isSmaller && file.savedBytes > 0L) {
                tvPreviewSaved.text = getString(R.string.saved_percent, file.savedPercent)
                tvPreviewSaved.isVisible = true
            } else {
                tvPreviewSaved.isVisible = false
            }

            if (isPdf) {
                ivPreview.isVisible = false
                layoutPdfBadge.isVisible = true
                btnPreviewNextTool.isVisible = false
                btnPreviewInspect.isVisible = false
            } else {
                ivPreview.isVisible = true
                layoutPdfBadge.isVisible = false
                ivPreview.load(uri) {
                    crossfade(true)
                    error(R.drawable.ic_image_placeholder)
                }
            }

            cardPreviewImage.setOnClickListener {
                if (isPdf) ShareUtils.openWith(ctx, uri, mime)
                else FullscreenImageDialog.show(ctx, uri, file.name)
            }

            btnPreviewOpen.setOnClickListener {
                if (isPdf) ShareUtils.openWith(ctx, uri, mime)
                else FullscreenImageDialog.show(ctx, uri, file.name)
            }

            btnPreviewShare.setOnClickListener {
                ShareUtils.shareImage(ctx, uri, mime)
            }

            btnPreviewNextTool.setOnClickListener {
                val host = parentFragment ?: return@setOnClickListener
                dismissAllowingStateLoss()
                ToolChainBottomSheet.show(host, uri, R.id.recentFilesFragment)
            }

            btnPreviewInspect.setOnClickListener {
                val host = parentFragment ?: return@setOnClickListener
                dismissAllowingStateLoss()
                PhotoInspectorBottomSheet.show(host, uri)
            }
        }

        (activity as? AppCompatActivity)?.let { hostActivity ->
            banner = BannerAdController(
                activity = hostActivity,
                banner = binding.layoutBannerAd,
                remoteKey = PreferencesKeys.PreviewSheetBanner,
                applyDefaultVerticalPadding = false
            ).also { it.load() }
        }
    }

    override fun onDestroyView() {
        banner?.hide()
        banner = null
        super.onDestroyView()
        _binding = null
    }
}

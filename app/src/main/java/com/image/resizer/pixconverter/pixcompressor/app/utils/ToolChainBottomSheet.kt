package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.fragment.findNavController
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.SheetNextToolBinding

class ToolChainBottomSheet : BottomSheetDialogFragment() {

    private var _binding: SheetNextToolBinding? = null
    private val binding get() = _binding!!

    companion object {
        private const val ARG_URI = "arg_chain_uri"
        private const val ARG_CURRENT_DEST = "arg_current_dest"
        private const val ARG_TITLE = "arg_title"
        private const val ARG_SUBTITLE = "arg_subtitle"

        fun show(
            fragment: Fragment,
            uri: Uri,
            currentDestinationId: Int,
            title: String? = null,
            subtitle: String? = null
        ) {
            if (!fragment.isAdded) return
            ToolChainBottomSheet().apply {
                arguments = Bundle().apply {
                    putParcelable(ARG_URI, uri)
                    putInt(ARG_CURRENT_DEST, currentDestinationId)
                    if (!title.isNullOrBlank()) putString(ARG_TITLE, title)
                    if (!subtitle.isNullOrBlank()) putString(ARG_SUBTITLE, subtitle)
                }
            }.show(fragment.childFragmentManager, "tool_chain_sheet")
        }

        fun showForSharedPhoto(
            activity: FragmentActivity,
            uri: Uri,
            title: String,
            subtitle: String
        ) {
            if (activity.isFinishing || activity.isDestroyed) return
            val existing = activity.supportFragmentManager.findFragmentByTag("tool_chain_sheet")
            if (existing is BottomSheetDialogFragment) {
                existing.dismissAllowingStateLoss()
            }
            ToolChainBottomSheet().apply {
                arguments = Bundle().apply {
                    putParcelable(ARG_URI, uri)
                    putInt(ARG_CURRENT_DEST, -1)
                    putString(ARG_TITLE, title)
                    putString(ARG_SUBTITLE, subtitle)
                }
            }.show(activity.supportFragmentManager, "tool_chain_sheet")
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = SheetNextToolBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        @Suppress("DEPRECATION")
        val uri: Uri = arguments?.getParcelable(ARG_URI) ?: run {
            dismissAllowingStateLoss()
            return
        }
        val currentDest = arguments?.getInt(ARG_CURRENT_DEST, -1) ?: -1
        arguments?.getString(ARG_TITLE)?.let { binding.tvSheetTitle.text = it }
        arguments?.getString(ARG_SUBTITLE)?.let { binding.tvSheetSub.text = it }

        val destinations = listOf(
            binding.chainCompress to R.id.compressorFragment,
            binding.chainConvert to R.id.converterFragment,
            binding.chainResize to R.id.resizerFragment,
            binding.chainCrop to R.id.cropImageFragment,
            binding.chainRotate to R.id.rotateImageFragment,
            binding.chainAspect to R.id.aspectRatioFragment
        )

        destinations.forEach { (card, destId) ->
            if (destId == currentDest) {
                card.alpha = 0.45f
            }
            card.setOnClickListener {
                dismissAllowingStateLoss()
                runCatching {
                    val nav = parentFragment?.findNavController()
                        ?: (activity?.supportFragmentManager
                            ?.findFragmentById(R.id.nav_host_fragment) as? NavHostFragment)
                            ?.navController
                        ?: findNavController()
                    val options = NavOptions.Builder()
                        .setEnterAnim(R.anim.slide_in_right)
                        .setExitAnim(R.anim.slide_out_left)
                        .setPopEnterAnim(R.anim.slide_in_left)
                        .setPopExitAnim(R.anim.slide_out_right)
                        .build()
                    nav.navigate(destId, Bundle().apply { putParcelable("imageUri", uri) }, options)
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

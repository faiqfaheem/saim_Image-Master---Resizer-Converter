package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Toast
import androidx.annotation.IdRes
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentAboutBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AboutFragment : BaseFragment() {

    private var _binding: FragmentAboutBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAboutBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupStaticInfo()
        refreshStats()
        setupClickListeners()
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveHeaderStatusIcons()
        refreshStats()
    }

    override fun onPause() {
        super.onPause()
        activity?.let { InsetsHelper.applyAutoBarIcons(it) }
    }

    private fun setupInsets() {
        // Full-bleed curved hero extends cleanly behind status bar; push only top nav row down
        InsetsHelper.applyStatusBar(binding.headerTopBar)
    }

    private fun applyImmersiveHeaderStatusIcons() {
        val act = activity ?: return
        val isDarkTheme = InsetsHelper.isDarkTheme(act)
        val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
        // Always crisp white status bar icons over the deep sapphire curved header
        controller.isAppearanceLightStatusBars = false
        // Keep system bottom nav icons matched to the active Light/Dark theme
        controller.isAppearanceLightNavigationBars = !isDarkTheme
    }

    private fun setupToolbar() {
        binding.btnBack.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            if (isAdded) runCatching { findNavController().navigateUp() }
        }
    }

    private fun setupStaticInfo() {
        with(binding) {
            btnVersionPill.text = getString(R.string.about_version_short, BuildConfig.VERSION_NAME)
            tvBuildTag.text = getString(
                R.string.about_version_build,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE
            )
            val codecBadge = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getString(R.string.about_engine_avif_heic)
            } else {
                getString(R.string.about_engine_heic)
            }
            tvDeviceEngine.text = getString(
                R.string.about_device_engine_fmt,
                Build.VERSION.RELEASE ?: "9+",
                Build.VERSION.SDK_INT,
                codecBadge
            )
            tvFooter.text = getString(R.string.about_footer_fmt, BuildConfig.VERSION_NAME)
        }
    }

    private fun refreshStats() {
        if (_binding == null) return
        viewLifecycleOwner.lifecycleScope.launch {
            val stats = withContext(Dispatchers.IO) {
                val compressed = runCatching { PaperUtils.getTotalCompressed() }.getOrDefault(0)
                val converted = runCatching { PaperUtils.getTotalConverted() }.getOrDefault(0)
                val resized = runCatching { PaperUtils.getTotalResized() }.getOrDefault(0)
                val savedBytes = runCatching { PaperUtils.getTotalSavedSpace() }.getOrDefault(0L)
                arrayOf<Any>(compressed, converted, resized, savedBytes)
            }
            if (!isAdded || _binding == null) return@launch
            val compressed = stats[0] as Int
            val converted = stats[1] as Int
            val resized = stats[2] as Int
            val savedBytes = stats[3] as Long
            val totalOps = compressed + converted + resized

            with(binding) {
                tvTotalCompressed.text = compressed.toString()
                tvTotalConverted.text = converted.toString()
                tvTotalResized.text = resized.toString()
                tvTotalSaved.text = FileUtils.formatSize(savedBytes)

                tvStatsSummary.text = if (totalOps > 0) {
                    getString(R.string.about_stats_summary_fmt, totalOps)
                } else {
                    getString(R.string.about_stats_summary_empty)
                }

                updateDistributionBar(compressed, converted, resized)
            }
        }
    }

    private fun updateDistributionBar(compressed: Int, converted: Int, resized: Int) {
        with(binding) {
            val total = compressed + converted + resized
            if (total <= 0) {
                // Balanced subtle placeholder bar before first edit
                setSegmentWeight(barCompressed, 1f, 0.35f)
                setSegmentWeight(barConverted, 1f, 0.35f)
                setSegmentWeight(barResized, 1f, 0.35f)
            } else {
                setSegmentWeight(barCompressed, compressed.toFloat(), 1f)
                setSegmentWeight(barConverted, converted.toFloat(), 1f)
                setSegmentWeight(barResized, resized.toFloat(), 1f)
            }
        }
    }

    private fun setSegmentWeight(view: View, weight: Float, alpha: Float) {
        if (weight <= 0f) {
            view.visibility = View.GONE
            return
        }
        view.visibility = View.VISIBLE
        view.alpha = alpha
        val params = view.layoutParams as? LinearLayout.LayoutParams ?: return
        params.weight = weight
        view.layoutParams = params
    }

    private fun setupClickListeners() {
        with(binding) {
            btnVersionPill.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                copyAppDiagnostics()
            }
            rowBuildDiagnostics.setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                copyAppDiagnostics()
            }

            // Direct launch to any Studio Tool
            rowToolCompress.setOnClickListener { navigateToDestination(it, R.id.compressorFragment) }
            rowToolConvert.setOnClickListener { navigateToDestination(it, R.id.converterFragment) }
            rowToolResize.setOnClickListener { navigateToDestination(it, R.id.resizerFragment) }
            rowToolCrop.setOnClickListener { navigateToDestination(it, R.id.cropImageFragment) }
            rowToolRotate.setOnClickListener { navigateToDestination(it, R.id.rotateImageFragment) }
            rowToolAspect.setOnClickListener { navigateToDestination(it, R.id.aspectRatioFragment) }
            rowToolBatch.setOnClickListener { navigateToDestination(it, R.id.batchFragment) }
        }
    }

    private fun navigateToDestination(view: View, @IdRes destinationId: Int) {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        runCatching {
            val nav = findNavController()
            if (nav.currentDestination?.id != destinationId) {
                nav.navigate(destinationId)
            }
        }
    }

    private fun copyAppDiagnostics() {
        runCatching {
            val info = buildString {
                append("Image Master v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})")
                append(" · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                append(" · ${Build.MANUFACTURER} ${Build.MODEL}")
            }
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Image Master Info", info))
            Toast.makeText(requireContext(), R.string.about_version_copied, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        activity?.let { InsetsHelper.applyAutoBarIcons(it) }
        _binding = null
    }
}

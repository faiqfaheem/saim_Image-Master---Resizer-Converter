package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentRotateBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FullscreenImageDialog
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PhotoInspectorBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.RotatePreviewView
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.StraightenGridView
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolChainBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.RotateViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class RotateImageFragment : BaseFragment() {
    private var _binding: FragmentRotateBinding? = null
    private val binding get() = _binding!!
    private val viewModel: RotateViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    private var selectedUri: Uri? = null
    private var lastSavedUri: Uri? = null
    private var lastSaveSignature: String? = null
    private var lastSavedDimsLabel: String = ""
    private var lastSavedFormat: String = ""

    private var sourceWidth: Int = 0
    private var sourceHeight: Int = 0
    private var sourceExt: String = ""

    private var outputFormat: String = "JPG"
    private var cornerMode: RotatePreviewView.CornerMode = RotatePreviewView.CornerMode.AUTO_CROP
    private var stepRotation = 0f
    private var fineRotation = 0f
    private var flipH = false
    private var flipV = false
    private var isComparing = false
    private var pulseAnimator: AnimatorSet? = null

    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickAllFiles = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { onImageSelected(it) } }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRotateBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        startEmptyPulseAnimation()
        setupRotationControls()
        setupCornerModeSelector()
        setupFormatSelector()
        setupClickListeners()
        observeViewModel()

        // Default grid to OFF cleanly
        binding.straightenGrid.setGridMode(StraightenGridView.GridMode.OFF)

        @Suppress("DEPRECATION")
        arguments?.getParcelable<Uri>("imageUri")?.let { onImageSelected(it) }
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
        InsetsHelper.applyNavigationBar(binding.scrollEmpty)
        InsetsHelper.applyNavigationBar(binding.layoutControls)
    }

    private fun setupToolbar() {
        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
    }

    private fun startEmptyPulseAnimation() {
        val sx = ObjectAnimator.ofFloat(binding.flUploadIconBadge, View.SCALE_X, 1f, 1.06f, 1f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val sy = ObjectAnimator.ofFloat(binding.flUploadIconBadge, View.SCALE_Y, 1f, 1.06f, 1f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        pulseAnimator = AnimatorSet().apply {
            playTogether(sx, sy)
            start()
        }
    }

    private fun setupRotationControls() {
        with(binding) {
            updateAngleUi()

            btnRotateCcw.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                stepRotation -= 90f
                applyTransformToPreview(animate = true)
                updateAngleUi()
            }
            btnRotateCw.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                stepRotation += 90f
                applyTransformToPreview(animate = true)
                updateAngleUi()
            }
            btnFlipH.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                flipH = !flipH
                updateFlipHighlights()
                applyTransformToPreview(animate = true)
                updateAngleUi()
            }
            btnFlipV.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                flipV = !flipV
                updateFlipHighlights()
                applyTransformToPreview(animate = true)
                updateAngleUi()
            }
            btnReset.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                resetTransforms(animate = true)
            }

            // Quick Snap Angle Pills
            btnSnapM90.setOnClickListener { snapToAngle(-90f, 0f) }
            btnSnapM45.setOnClickListener { snapToAngle(0f, -45f) }
            btnSnap0.setOnClickListener { snapToAngle(0f, 0f) }
            btnSnapP45.setOnClickListener { snapToAngle(0f, 45f) }
            btnSnap180.setOnClickListener { snapToAngle(180f, 0f) }

            // Micro-nudge buttons (-1° / +1°)
            btnNudgeMinus.setOnClickListener {
                nudgeFineAngle(-1f)
            }
            btnNudgePlus.setOnClickListener {
                nudgeFineAngle(1f)
            }

            sliderRotation.addOnChangeListener { slider, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                if (value == 0f) slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                fineRotation = value
                applyTransformToPreview(animate = false)
                updateAngleUi()
            }
        }
    }

    private fun nudgeFineAngle(delta: Float) {
        with(binding) {
            root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val next = (fineRotation + delta).coerceIn(-45f, 45f)
            // Snap to nearest 0.5° step cleanly for Material Slider
            val snapped = (next * 2f).roundToInt() / 2f
            fineRotation = snapped
            sliderRotation.value = snapped
            applyTransformToPreview(animate = false)
            updateAngleUi()
        }
    }

    private fun snapToAngle(step: Float, fine: Float) {
        with(binding) {
            root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            stepRotation = step
            fineRotation = fine
            sliderRotation.value = fine.coerceIn(-45f, 45f)
            applyTransformToPreview(animate = true)
            updateAngleUi()
        }
    }

    private fun updateSnapPillHighlights() {
        with(binding) {
            val totalNorm = normalizeSigned180(stepRotation + fineRotation)
            val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val secondary = resolveThemeColor(R.attr.colorTextSecondary)

            val pills = listOf(
                btnSnapM90 to -90f,
                btnSnapM45 to -45f,
                btnSnap0 to 0f,
                btnSnapP45 to 45f,
                btnSnap180 to 180f
            )
            pills.forEach { (view, target) ->
                val isMatch = if (target == 180f) {
                    abs(abs(totalNorm) - 180f) < 0.05f
                } else {
                    abs(totalNorm - target) < 0.05f
                }
                view.setBackgroundResource(
                    if (isMatch) R.drawable.bg_preset_card_selected else R.drawable.bg_header_icon_btn
                )
                view.setTextColor(if (isMatch) primary else secondary)
            }
        }
    }

    private fun updateFlipHighlights() {
        with(binding) {
            val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
            val textSecondary = resolveThemeColor(R.attr.colorTextSecondary)

            btnFlipH.setBackgroundResource(
                if (flipH) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            ivFlipH.setColorFilter(if (flipH) primary else textPrimary)
            tvFlipH.setTextColor(if (flipH) primary else textSecondary)

            btnFlipV.setBackgroundResource(
                if (flipV) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            ivFlipV.setColorFilter(if (flipV) primary else textPrimary)
            tvFlipV.setTextColor(if (flipV) primary else textSecondary)
        }
    }

    private fun setupCornerModeSelector() {
        with(binding) {
            btnEdgeAutoCrop.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectCornerMode(RotatePreviewView.CornerMode.AUTO_CROP)
            }
            btnEdgeClear.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectCornerMode(RotatePreviewView.CornerMode.TRANSPARENT)
                if (outputFormat == "JPG") selectOutputFormat("PNG")
            }
            btnEdgeWhite.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectCornerMode(RotatePreviewView.CornerMode.WHITE)
            }
            btnEdgeBlack.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectCornerMode(RotatePreviewView.CornerMode.BLACK)
            }
            selectCornerMode(RotatePreviewView.CornerMode.AUTO_CROP)
        }
    }

    private fun selectCornerMode(mode: RotatePreviewView.CornerMode) {
        with(binding) {
            cornerMode = mode
            rotatePreview.setCornerMode(mode)
            val inactive = resolveThemeColor(R.attr.colorTextSecondary)
            listOf(
                btnEdgeAutoCrop to RotatePreviewView.CornerMode.AUTO_CROP,
                btnEdgeClear to RotatePreviewView.CornerMode.TRANSPARENT,
                btnEdgeWhite to RotatePreviewView.CornerMode.WHITE,
                btnEdgeBlack to RotatePreviewView.CornerMode.BLACK
            ).forEach { (view, m) ->
                val sel = m == mode
                if (sel) view.setBackgroundResource(R.drawable.bg_segment_active_pill) else view.background = null
                view.setTextColor(if (sel) Color.WHITE else inactive)
            }
            updateAngleUi()
        }
    }

    private fun setupFormatSelector() {
        with(binding) {
            btnFmtJpg.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (cornerMode == RotatePreviewView.CornerMode.TRANSPARENT && isNonQuarterTilt()) {
                    Snackbar.make(root, R.string.rotate_alpha_notice, Snackbar.LENGTH_SHORT).show()
                    selectOutputFormat("PNG")
                } else {
                    selectOutputFormat("JPG")
                }
            }
            btnFmtPng.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectOutputFormat("PNG")
            }
            btnFmtWebp.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectOutputFormat("WEBP")
            }
            btnFmtAvif.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectOutputFormat("AVIF")
            }

            val defaultFmt = PaperUtils.getSettings().defaultFormat.uppercase()
                .takeIf { it in listOf("JPG", "PNG", "WEBP", "AVIF") } ?: "JPG"
            selectOutputFormat(defaultFmt)
        }
    }

    private fun selectOutputFormat(fmt: String) {
        with(binding) {
            outputFormat = fmt
            val inactive = resolveThemeColor(R.attr.colorTextSecondary)
            listOf(
                btnFmtJpg to "JPG",
                btnFmtPng to "PNG",
                btnFmtWebp to "WEBP",
                btnFmtAvif to "AVIF"
            ).forEach { (view, f) ->
                val sel = f == fmt
                if (sel) view.setBackgroundResource(R.drawable.bg_segment_active_pill) else view.background = null
                view.setTextColor(if (sel) Color.WHITE else inactive)
            }
            updateAngleUi()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupClickListeners() {
        with(binding) {
            cardPickImage.setOnClickListener { pickImage() }
            btnPickEmpty.setOnClickListener { pickImage() }
            btnBrowseFilesEmpty.setOnClickListener { pickAllFormatFile() }
            tvChangeImage.setOnClickListener { showImageSourceChooser() }

            // Press & Hold to Compare Original
            btnCompareOriginal.setOnTouchListener { v, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        isComparing = true
                        rotatePreview.setCompareOriginal(true)
                        btnCompareOriginal.setBackgroundResource(R.drawable.bg_label_primary)
                        tvTransformStatus.text = getString(R.string.rotate_comparing_original)
                        true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        isComparing = false
                        rotatePreview.setCompareOriginal(false)
                        btnCompareOriginal.setBackgroundResource(R.drawable.bg_glass_pill_dark)
                        updateAngleUi()
                        true
                    }
                    else -> false
                }
            }

            // Cycle 3 Pro Alignment Grids (Off -> 3x3 Thirds -> 6x6 Level -> Crosshair)
            btnToggleGrid.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val mode = straightenGrid.cycleGridMode()
                btnToggleGrid.setBackgroundResource(
                    if (mode == StraightenGridView.GridMode.OFF) R.drawable.bg_glass_pill_dark
                    else R.drawable.bg_label_primary
                )
                val labelRes = when (mode) {
                    StraightenGridView.GridMode.THIRDS -> R.string.rotate_grid_thirds
                    StraightenGridView.GridMode.FINE_LEVEL -> R.string.rotate_grid_fine
                    StraightenGridView.GridMode.CROSSHAIR -> R.string.rotate_grid_crosshair
                    StraightenGridView.GridMode.OFF -> R.string.rotate_grid_off
                }
                Snackbar.make(root, labelRes, Snackbar.LENGTH_SHORT).show()
            }

            btnViewResult.setOnClickListener {
                lastSavedUri?.let { FullscreenImageDialog.show(requireContext(), it) }
            }

            btnShareResult.setOnClickListener {
                lastSavedUri?.let { ShareUtils.shareImage(requireContext(), it) }
            }

            btnNextTool.setOnClickListener {
                lastSavedUri?.let { uri ->
                    ToolChainBottomSheet.show(this@RotateImageFragment, uri, R.id.rotateImageFragment)
                }
            }

            btnSave.setOnClickListener {
                val uri = selectedUri ?: return@setOnClickListener
                if (!rotatePreview.hasBitmap()) return@setOnClickListener
                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)

                val totalAngle = stepRotation + fineRotation
                val normalized = ((totalAngle % 360f) + 360f) % 360f
                val effectiveFmt = if (
                    cornerMode == RotatePreviewView.CornerMode.TRANSPARENT &&
                    isNonQuarterTilt() &&
                    outputFormat == "JPG"
                ) "PNG" else outputFormat

                // Guard: no rotation, no flip, and same format as source
                val isUnchangedTransform = (normalized < 0.05f || abs(normalized - 360f) < 0.05f) && !flipH && !flipV
                val sameAsSourceFmt = sourceExt.equals(effectiveFmt, ignoreCase = true) ||
                    (sourceExt.equals("JPEG", ignoreCase = true) && effectiveFmt == "JPG")
                if (isUnchangedTransform && sameAsSourceFmt) {
                    Snackbar.make(root, R.string.rotate_no_change_hint, Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                // Guard: exact same transform + format already saved
                val sig = "${(normalized * 10f).roundToInt()}|$flipH|$flipV|${cornerMode.name}|$effectiveFmt"
                if (sig == lastSaveSignature && lastSavedUri != null) {
                    val alreadyMsg = getString(
                        R.string.rotate_already_saved,
                        lastSavedDimsLabel.ifEmpty { formatAngleText(totalAngle) },
                        lastSavedFormat.ifEmpty { effectiveFmt }
                    )
                    Snackbar.make(root, alreadyMsg, Snackbar.LENGTH_LONG)
                        .setAction(R.string.btn_view_result) {
                            lastSavedUri?.let { u -> FullscreenImageDialog.show(requireContext(), u) }
                        }
                        .show()
                    return@setOnClickListener
                }

                lastSaveSignature = sig
                val defaultQuality = PaperUtils.getSettings().compressionQuality.coerceIn(75, 100)
                viewModel.saveRotated(
                    sourceUri = uri,
                    angle = totalAngle,
                    flipH = flipH,
                    flipV = flipV,
                    cornerMode = cornerMode,
                    format = effectiveFmt,
                    quality = defaultQuality
                )
            }
        }
    }

    private fun showImageSourceChooser() {
        val options = arrayOf(
            getString(R.string.picker_source_gallery),
            getString(R.string.picker_source_files)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.picker_source_title)
            .setItems(options) { _, which ->
                if (which == 0) pickImage() else pickAllFormatFile()
            }
            .show()
    }

    private fun pickImage() {
        try {
            pickMedia.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: Exception) {
            pickLegacy.launch(AppConstants.MIME_IMAGE)
        }
    }

    private fun pickAllFormatFile() {
        try {
            pickAllFiles.launch(arrayOf("*/*"))
        } catch (_: Exception) {
            pickLegacy.launch("*/*")
        }
    }

    private fun onImageSelected(uri: Uri) {
        selectedUri = uri
        lastSavedUri = null
        lastSaveSignature = null
        sourceWidth = 0
        sourceHeight = 0
        sourceExt = FileUtils.getFileName(requireContext(), uri)
            .substringAfterLast('.', "")
            .uppercase()

        with(binding) {
            scrollEmpty.visibility = View.GONE
            tvChangeImage.visibility = View.VISIBLE
            framePreview.visibility = View.VISIBLE
            layoutControls.visibility = View.VISIBLE
            layoutResultBar.visibility = View.GONE
            rotatePreview.setBitmap(null)
        }

        resetTransforms(animate = false)
        viewModel.loadImage(uri)
    }

    private fun resetTransforms(animate: Boolean) {
        with(binding) {
            stepRotation = 0f
            fineRotation = 0f
            flipH = false
            flipV = false
            sliderRotation.value = 0f
            updateFlipHighlights()
            rotatePreview.setTransform(0f, flipH = false, flipV = false, animate = animate)
            updateAngleUi()
        }
    }

    private fun applyTransformToPreview(animate: Boolean) {
        val totalAngle = stepRotation + fineRotation
        binding.rotatePreview.setTransform(totalAngle, flipH, flipV, animate)
    }

    private fun isNonQuarterTilt(): Boolean {
        val mod90 = abs((stepRotation + fineRotation) % 90f)
        return mod90 > 0.05f && abs(mod90 - 90f) > 0.05f
    }

    private fun normalizeSigned180(angle: Float): Float {
        var a = ((angle % 360f) + 360f) % 360f
        if (a > 180f) a -= 360f
        return a
    }

    private fun formatAngleText(angle: Float): String {
        val signed = normalizeSigned180(angle)
        val roundedHalf = (signed * 2f).roundToInt() / 2f
        val isWhole = abs(roundedHalf - roundedHalf.roundToInt()) < 0.01f
        val numStr = if (isWhole) roundedHalf.roundToInt().toString() else "%.1f".format(roundedHalf)
        return if (roundedHalf > 0f) "+${numStr}°" else "${numStr}°"
    }

    private fun updateAngleUi() {
        val b = _binding ?: return
        val totalAngle = stepRotation + fineRotation
        val angleText = formatAngleText(totalAngle)
        b.tvCurrentAngle.text = angleText

        // Update grid level glow (emerald green when aligned to exact 90° multiple)
        b.straightenGrid.setLevelAligned(!isNonQuarterTilt())
        updateSnapPillHighlights()

        if (isComparing) return

        val mirrorTag = when {
            flipH && flipV -> "H+V"
            flipH -> "Flip H"
            flipV -> "Flip V"
            else -> ""
        }

        val dimsTag = if (sourceWidth > 0 && sourceHeight > 0) {
            val (ow, oh) = RotatePreviewView.computeOutputDimensions(
                sourceWidth.toFloat(),
                sourceHeight.toFloat(),
                totalAngle,
                cornerMode
            )
            "${ow.roundToInt()} × ${oh.roundToInt()} px"
        } else {
            ""
        }

        b.tvTransformStatus.text = buildString {
            append(angleText)
            if (mirrorTag.isNotEmpty()) append(" · ").append(mirrorTag)
            if (dimsTag.isNotEmpty()) append(" · ").append(dimsTag)
            append(" · ").append(outputFormat)
        }
    }

    private fun setSaveButtonState(enabled: Boolean, label: String) {
        with(binding) {
            btnSave.isEnabled = enabled
            btnSave.alpha = if (enabled) 1f else 0.65f
            tvBtnSave.text = label
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        binding.tvFileName.text = info.name
                        binding.tvFileInfo.text = buildString {
                            append(info.resolution)
                            append(" · ")
                            append(FileUtils.formatSize(info.size))
                        }
                    }
                }
                launch {
                    viewModel.decodeState.collect { state ->
                        when (state) {
                            is RotateViewModel.DecodeState.Idle -> {
                                binding.progressStageLoading.visibility = View.GONE
                            }
                            is RotateViewModel.DecodeState.Loading -> {
                                binding.progressStageLoading.visibility = View.VISIBLE
                                setSaveButtonState(false, getString(R.string.crop_loading_stage))
                            }
                            is RotateViewModel.DecodeState.Ready -> {
                                binding.progressStageLoading.visibility = View.GONE
                                sourceWidth = state.sourceWidth
                                sourceHeight = state.sourceHeight
                                binding.rotatePreview.setBitmap(state.bitmap)
                                applyTransformToPreview(animate = false)
                                updateAngleUi()
                                setSaveButtonState(true, getString(R.string.btn_save_rotated))
                            }
                            is RotateViewModel.DecodeState.Error -> {
                                binding.progressStageLoading.visibility = View.GONE
                                setSaveButtonState(false, getString(R.string.btn_save_rotated))
                                Snackbar.make(binding.root, R.string.crop_decode_error, Snackbar.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                launch {
                    viewModel.uiState.collect { state ->
                        when (state) {
                            is RotateViewModel.UiState.Idle -> {
                                binding.layoutProgress.visibility = View.GONE
                                if (binding.rotatePreview.hasBitmap()) {
                                    setSaveButtonState(true, getString(R.string.btn_save_rotated))
                                }
                            }
                            is RotateViewModel.UiState.Loading -> {
                                binding.layoutProgress.visibility = View.VISIBLE
                                binding.progressBar.isIndeterminate = true
                                binding.tvProgress.text = getString(R.string.saving)
                                setSaveButtonState(false, getString(R.string.saving))
                            }
                            is RotateViewModel.UiState.Progress -> {
                                binding.layoutProgress.visibility = View.VISIBLE
                                binding.progressBar.isIndeterminate = false
                                binding.progressBar.progress = state.percent
                                binding.tvProgress.text = getString(R.string.quality_percent, state.percent)
                                setSaveButtonState(false, getString(R.string.saving))
                            }
                            is RotateViewModel.UiState.Success -> {
                                binding.layoutProgress.visibility = View.GONE
                                setSaveButtonState(true, getString(R.string.btn_save_rotated))
                                showSuccess(state.result)
                            }
                            is RotateViewModel.UiState.Error -> {
                                lastSaveSignature = null
                                binding.layoutProgress.visibility = View.GONE
                                setSaveButtonState(true, getString(R.string.btn_save_rotated))
                                Snackbar.make(binding.root, state.message, Snackbar.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun showSuccess(result: RotateViewModel.RotateResult) {
        lastSavedUri = result.uri
        lastSavedDimsLabel = result.dimensionsLabel
        lastSavedFormat = result.format
        binding.layoutResultBar.visibility = View.VISIBLE

        val angleLabel = formatAngleText(stepRotation + fineRotation)
        val msg = getString(
            R.string.rotate_success_exact,
            angleLabel,
            result.dimensionsLabel.ifEmpty { "HD" },
            result.format,
            FileUtils.formatSize(result.sizeBytes)
        )

        Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG)
            .setAction(R.string.btn_view_result) {
                FullscreenImageDialog.show(requireContext(), result.uri)
            }
            .show()
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val typedValue = TypedValue()
        requireContext().theme.resolveAttribute(attrRes, typedValue, true)
        return typedValue.data
    }

    override fun onDestroyView() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        super.onDestroyView()
        _binding = null
    }
}

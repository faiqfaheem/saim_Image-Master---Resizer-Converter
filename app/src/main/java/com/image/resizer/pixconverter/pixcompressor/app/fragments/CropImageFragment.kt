package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatTextView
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
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentCropBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.CropResult
import com.image.resizer.pixconverter.pixcompressor.app.utils.CropOverlayView
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FullscreenImageDialog
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PhotoInspectorBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolChainBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.CropViewModel
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class CropImageFragment : BaseFragment() {
    private var _binding: FragmentCropBinding? = null
    private val binding get() = _binding!!
    private val viewModel: CropViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    private var selectedUri: Uri? = null
    private var lastCroppedUri: Uri? = null
    private var lastCropSignature: String? = null
    private var lastCroppedDimsLabel: String = ""
    private var lastCroppedFormat: String = ""

    private var outputFormat: String = "JPG"
    private var activeRatioLabel: String = "Free"
    private var liveCropW: Int = 0
    private var liveCropH: Int = 0

    // Separate 90° quarter turns from ±45° fine straighten so they compose cleanly
    private var quarterRotation = 0f
    private var fineAngle = 0f
    private var flipH = false
    private var flipV = false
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
        _binding = FragmentCropBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        startEmptyPulseAnimation()
        setupCropViewCallbacks()
        setupAspectTiles()
        setupFormatSelector()
        setupRotationControls()
        setupClickListeners()
        observeViewModel()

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
        binding.btnHeaderChange.setOnClickListener { showImageSourceChooser() }
    }

    private fun setupCropViewCallbacks() {
        binding.customCropView.onCropDimensionsChanged = { w, h ->
            liveCropW = w
            liveCropH = h
            updateModeBadge()
        }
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

    private fun ratioTiles(): List<Triple<View, AppCompatTextView, String>> = with(binding) {
        listOf(
            Triple(tileFree, tvTileFree, "Free"),
            Triple(tileCircle, tvTileCircle, "Circle"),
            Triple(tileRounded, tvTileRounded, "Round"),
            Triple(tileOriginal, tvTileOriginal, "Original"),
            Triple(tileSquare, tvTileSquare, "1:1"),
            Triple(tile45, tvTile45, "4:5"),
            Triple(tile169, tvTile169, "16:9"),
            Triple(tile916, tvTile916, "9:16"),
            Triple(tile43, tvTile43, "4:3"),
            Triple(tile32, tvTile32, "3:2"),
            Triple(tile23, tvTile23, "2:3")
        )
    }

    private fun highlightRatioTile(selectedKey: String) {
        activeRatioLabel = selectedKey
        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
        ratioTiles().forEach { (tile, title, key) ->
            val sel = key == selectedKey
            tile.setBackgroundResource(
                if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            title.setTextColor(if (sel) primary else textPrimary)
        }
        updateModeBadge()
    }

    private fun setupAspectTiles() {
        with(binding) {
            fun ifLoaded(block: () -> Unit) {
                if (selectedUri != null && customCropView.hasBitmap()) block()
            }

            tileFree.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("Free")
                ifLoaded { customCropView.clearAspectRatio() }
            }
            tileCircle.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("Circle")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.CIRCLE)
                    if (outputFormat == "JPG") selectOutputFormat("PNG")
                }
            }
            tileRounded.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("Round")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.ROUNDED)
                    if (outputFormat == "JPG") selectOutputFormat("PNG")
                }
            }
            tileOriginal.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("Original")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    val info = viewModel.imageInfo.value
                    if (info != null && info.width > 0 && info.height > 0) {
                        customCropView.setAspectRatio(info.width.toFloat(), info.height.toFloat())
                    } else {
                        customCropView.clearAspectRatio()
                    }
                }
            }
            tileSquare.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("1:1")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    customCropView.setAspectRatio(1f, 1f)
                }
            }
            tile45.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("4:5")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    customCropView.setAspectRatio(4f, 5f)
                }
            }
            tile169.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("16:9")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    customCropView.setAspectRatio(16f, 9f)
                }
            }
            tile916.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("9:16")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    customCropView.setAspectRatio(9f, 16f)
                }
            }
            tile43.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("4:3")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    customCropView.setAspectRatio(4f, 3f)
                }
            }
            tile32.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("3:2")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    customCropView.setAspectRatio(3f, 2f)
                }
            }
            tile23.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                highlightRatioTile("2:3")
                ifLoaded {
                    customCropView.setCropShape(CropOverlayView.CropShape.RECT)
                    customCropView.setAspectRatio(2f, 3f)
                }
            }
        }
    }

    private fun setupFormatSelector() {
        with(binding) {
            btnFmtJpg.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (customCropView.needsAlphaTransparency()) {
                    Snackbar.make(root, R.string.crop_alpha_notice, Snackbar.LENGTH_SHORT).show()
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

            // Respect user's preferred default export format from Settings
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
            updateModeBadge()
        }
    }

    private fun updateModeBadge() {
        val b = _binding ?: return
        val dimsPart = if (liveCropW > 0 && liveCropH > 0) " · ${liveCropW} × ${liveCropH} px" else ""
        b.tvCropModeBadge.text = "$activeRatioLabel$dimsPart · $outputFormat"
    }

    private fun setupRotationControls() {
        with(binding) {
            updateAngleBadge()
            btnRotateCcw.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                quarterRotation = normalizeQuarter(quarterRotation - 90f)
                customCropView.setRotation(quarterRotation, fineAngle)
                updateAngleBadge()
            }
            btnRotateCw.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                quarterRotation = normalizeQuarter(quarterRotation + 90f)
                customCropView.setRotation(quarterRotation, fineAngle)
                updateAngleBadge()
            }
            btnFlipH.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                flipH = !flipH
                updateFlipHighlights()
                customCropView.flipHorizontally()
            }
            btnFlipV.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                flipV = !flipV
                updateFlipHighlights()
                customCropView.flipVertically()
            }
            btnResetRotation.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (selectedUri != null && customCropView.hasBitmap()) {
                    resetTransforms()
                    customCropView.resetAllTransforms()
                }
            }
            sliderRotation.addOnChangeListener { slider, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                if (value == 0f) slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                fineAngle = value
                customCropView.setRotation(quarterRotation, fineAngle)
                updateAngleBadge()
            }
        }
    }

    private fun normalizeQuarter(deg: Float): Float {
        val mod = ((deg.roundToInt() % 360) + 360) % 360
        return mod.toFloat()
    }

    private fun updateFlipHighlights() {
        with(binding) {
            btnFlipH.setBackgroundResource(
                if (flipH) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            btnFlipV.setBackgroundResource(
                if (flipV) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
        }
    }

    private fun setupClickListeners() {
        with(binding) {
            cardPickImage.setOnClickListener { pickImage() }
            btnPickEmpty.setOnClickListener { pickImage() }
            btnBrowseFilesEmpty.setOnClickListener { pickAllFormatFile() }

            btnCycleGrid.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val mode = customCropView.cycleGridMode()
                btnCycleGrid.alpha = if (mode == CropOverlayView.GridMode.NONE) 0.55f else 1f
                val labelRes = when (mode) {
                    CropOverlayView.GridMode.THIRDS -> R.string.crop_grid_thirds
                    CropOverlayView.GridMode.GOLDEN -> R.string.crop_grid_golden
                    CropOverlayView.GridMode.DIAGONALS -> R.string.crop_grid_diagonals
                    CropOverlayView.GridMode.NONE -> R.string.crop_grid_off
                }
                Snackbar.make(root, labelRes, Snackbar.LENGTH_SHORT).show()
            }

            btnViewResult.setOnClickListener {
                lastCroppedUri?.let { FullscreenImageDialog.show(requireContext(), it) }
            }

            btnShareResult.setOnClickListener {
                lastCroppedUri?.let { ShareUtils.shareImage(requireContext(), it) }
            }

            btnNextTool.setOnClickListener {
                lastCroppedUri?.let { uri ->
                    ToolChainBottomSheet.show(this@CropImageFragment, uri, R.id.cropImageFragment)
                }
            }

            btnCrop.setOnClickListener {
                val uri = selectedUri ?: return@setOnClickListener
                if (!customCropView.hasBitmap()) return@setOnClickListener
                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)

                val fmt = if (customCropView.needsAlphaTransparency() && outputFormat == "JPG") {
                    "PNG"
                } else {
                    outputFormat
                }

                val sig = customCropView.getCropSignature(fmt)
                if (sig == lastCropSignature && lastCroppedUri != null) {
                    val alreadyMsg = getString(
                        R.string.crop_already_cropped,
                        lastCroppedDimsLabel.ifEmpty { "${liveCropW} × ${liveCropH}" },
                        lastCroppedFormat.ifEmpty { fmt }
                    )
                    Snackbar.make(root, alreadyMsg, Snackbar.LENGTH_LONG)
                        .setAction(R.string.btn_view_result) {
                            lastCroppedUri?.let { u -> FullscreenImageDialog.show(requireContext(), u) }
                        }
                        .show()
                    return@setOnClickListener
                }

                val bitmap = customCropView.getCroppedBitmap()
                if (bitmap == null) {
                    Snackbar.make(root, R.string.crop_error, Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                lastCropSignature = sig
                val defaultQuality = PaperUtils.getSettings().compressionQuality.coerceIn(75, 100)
                viewModel.saveCroppedBitmap(bitmap, uri, fmt, defaultQuality)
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
        lastCroppedUri = null
        lastCropSignature = null
        liveCropW = 0
        liveCropH = 0

        with(binding) {
            scrollEmpty.visibility = View.GONE
            btnHeaderChange.visibility = View.VISIBLE
            frameCropStage.visibility = View.VISIBLE
            layoutControls.visibility = View.VISIBLE
            layoutResultBar.visibility = View.GONE
            btnCrop.visibility = View.VISIBLE
            resetTransforms()
        }

        // Decode asynchronously on IO thread via UniversalImageDecoder (all 13+ formats!)
        viewModel.loadImage(uri)
    }

    private fun resetTransforms() {
        with(binding) {
            quarterRotation = 0f
            fineAngle = 0f
            flipH = false
            flipV = false
            sliderRotation.value = 0f
            updateFlipHighlights()
            updateAngleBadge()
            highlightRatioTile("Free")
        }
    }

    private fun updateAngleBadge() {
        val q = quarterRotation.roundToInt()
        val f = fineAngle.roundToInt()
        binding.tvRotationAngle.text = when {
            q == 0 && f == 0 -> getString(R.string.angle_format, 0)
            q == 0 -> if (f > 0) "+${f}°" else "${f}°"
            f == 0 -> "${q}°"
            else -> if (f > 0) "${q}°+${f}°" else "${q}°${f}°"
        }
    }

    private fun setCropButtonState(enabled: Boolean, label: String) {
        with(binding) {
            btnCrop.isEnabled = enabled
            btnCrop.alpha = if (enabled) 1f else 0.65f
            tvBtnCrop.text = label
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.decodeState.collect { handleDecodeState(it) } }
                launch { viewModel.uiState.collect { handleUiState(it) } }
            }
        }
    }

    private fun handleDecodeState(state: CropViewModel.DecodeState) {
        with(binding) {
            when (state) {
                is CropViewModel.DecodeState.Idle -> {
                    progressStageLoading.visibility = View.GONE
                }
                is CropViewModel.DecodeState.Loading -> {
                    progressStageLoading.visibility = View.VISIBLE
                    setCropButtonState(false, getString(R.string.crop_loading_stage))
                }
                is CropViewModel.DecodeState.Ready -> {
                    progressStageLoading.visibility = View.GONE
                    setCropButtonState(true, getString(R.string.btn_crop))
                    customCropView.setBitmap(state.bitmap)
                }
                is CropViewModel.DecodeState.Error -> {
                    progressStageLoading.visibility = View.GONE
                    setCropButtonState(false, getString(R.string.btn_crop))
                    Snackbar.make(root, R.string.crop_decode_error, Snackbar.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun handleUiState(state: CropViewModel.UiState) {
        with(binding) {
            when (state) {
                is CropViewModel.UiState.Idle -> {
                    cardProgress.visibility = View.GONE
                    if (customCropView.hasBitmap()) {
                        setCropButtonState(true, getString(R.string.btn_crop))
                    }
                }
                is CropViewModel.UiState.Loading -> {
                    cardProgress.visibility = View.VISIBLE
                    progressBar.isIndeterminate = true
                    tvProgress.text = getString(R.string.cropping)
                    setCropButtonState(false, getString(R.string.cropping))
                }
                is CropViewModel.UiState.Progress -> {
                    cardProgress.visibility = View.VISIBLE
                    progressBar.isIndeterminate = false
                    progressBar.progress = state.percent
                    tvProgress.text = getString(R.string.quality_percent, state.percent)
                    setCropButtonState(false, getString(R.string.cropping))
                }
                is CropViewModel.UiState.Success -> {
                    cardProgress.visibility = View.GONE
                    setCropButtonState(true, getString(R.string.btn_crop))
                    showSuccess(state.result)
                }
                is CropViewModel.UiState.Error -> {
                    lastCropSignature = null
                    cardProgress.visibility = View.GONE
                    setCropButtonState(true, getString(R.string.btn_crop))
                    Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showSuccess(result: CropResult) {
        lastCroppedUri = result.croppedUri
        lastCroppedDimsLabel = result.dimensionsLabel
        lastCroppedFormat = result.format.ifEmpty { outputFormat }
        binding.layoutResultBar.visibility = View.VISIBLE

        val dims = result.dimensionsLabel.ifEmpty { "${liveCropW} × ${liveCropH}" }
        val fmt = lastCroppedFormat
        val sizeText = FileUtils.formatSize(result.croppedSize)
        val msg = getString(R.string.crop_success_exact, dims, fmt, sizeText)

        Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG)
            .setAction(R.string.btn_view_result) {
                FullscreenImageDialog.show(requireContext(), result.croppedUri)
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
        binding.customCropView.onCropDimensionsChanged = null
        super.onDestroyView()
        _binding = null
    }
}

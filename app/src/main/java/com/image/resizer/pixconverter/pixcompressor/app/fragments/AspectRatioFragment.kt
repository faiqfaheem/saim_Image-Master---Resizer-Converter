package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.view.isVisible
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
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentAspectRatioBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.AspectPreviewView
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FullscreenImageDialog
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PhotoInspectorBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolChainBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.AspectRatioViewModel
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class AspectRatioFragment : BaseFragment() {

    private var _binding: FragmentAspectRatioBinding? = null
    private val binding get() = _binding!!

    private val viewModel: AspectRatioViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    private var selectedUri: Uri? = null
    private var lastSavedUri: Uri? = null
    private var lastSaveSignature: String? = null
    private var lastSavedDimsLabel: String = ""
    private var lastSavedFormat: String = ""

    private var originalWidth = 0
    private var originalHeight = 0
    private var targetRatioW = 1f
    private var targetRatioH = 1f
    private var activeRatioLabel = "Original"
    private var isUpdatingInputs = false
    private var cropToFill = false
    private var fillStyle = AspectPreviewView.FillStyle.AUTO
    private var fillColor = Color.BLACK
    private var cropFocus = AspectPreviewView.CropFocus.CENTER
    private var marginPercent = 0
    private var cornerPercent = 0
    private var outputFormat = "JPG"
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
        _binding = FragmentAspectRatioBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        startEmptyPulseAnimation()
        setupFitFillToggle()
        setupRatioTiles()
        setupCustomAccordion()
        setupCustomInputs()
        setupFillSwatches()
        setupFrameSliders()
        setupCropFocusControls()
        setupFormatSelector()
        setupClickListeners()
        observeViewModel()

        @Suppress("DEPRECATION")
        arguments?.getParcelable<Uri>("imageUri")?.let { onImageSelected(it) }
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
        InsetsHelper.applyNavigationBar(binding.layoutBottomButton)
        InsetsHelper.applyNavigationBar(binding.nestedScrollView)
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

    private fun setupFitFillToggle() {
        with(binding) {
            tabFitMode.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                setCropToFill(false)
            }
            tabFillMode.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                setCropToFill(true)
            }
            setCropToFill(false)
        }
    }

    private fun setCropToFill(fill: Boolean) {
        with(binding) {
            cropToFill = fill
            aspectPreviewView.setCropToFill(fill)
            val inactive = resolveThemeColor(R.attr.colorTextSecondary)

            if (!fill) {
                tabFitMode.setBackgroundResource(R.drawable.bg_segment_active_pill)
                tabFitMode.setTextColor(Color.WHITE)
                tabFillMode.background = null
                tabFillMode.setTextColor(inactive)
                layoutFillSection.visibility = View.VISIBLE
                layoutCropFocusSection.visibility = View.GONE
            } else {
                tabFillMode.setBackgroundResource(R.drawable.bg_segment_active_pill)
                tabFillMode.setTextColor(Color.WHITE)
                tabFitMode.background = null
                tabFitMode.setTextColor(inactive)
                layoutFillSection.visibility = View.GONE
                layoutCropFocusSection.visibility = View.VISIBLE
            }
            updateOutputTelemetry(animateArrow = true)
        }
    }

    private fun ratioTiles(): List<Triple<View, AppCompatTextView, String>> = with(binding) {
        listOf(
            Triple(tileOrig, tvTileOrig, "Original"),
            Triple(tileSquare, tvTileSquare, "1:1"),
            Triple(tile45, tvTile45, "4:5"),
            Triple(tile169, tvTile169, "16:9"),
            Triple(tile916, tvTile916, "9:16"),
            Triple(tile43, tvTile43, "4:3"),
            Triple(tile32, tvTile32, "3:2"),
            Triple(tile21, tvTile21, "2:1"),
            Triple(tile34, tvTile34, "3:4"),
            Triple(tile54, tvTile54, "5:4"),
            Triple(tile219, tvTile219, "21:9"),
            Triple(tile31, tvTile31, "3:1")
        )
    }

    private fun highlightRatioTile(key: String?) {
        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
        ratioTiles().forEach { (tile, title, k) ->
            val sel = k == key
            tile.setBackgroundResource(
                if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            title.setTextColor(if (sel) primary else textPrimary)
        }
    }

    private fun setupRatioTiles() {
        with(binding) {
            tileOrig.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (originalWidth > 0 && originalHeight > 0) {
                    activeRatioLabel = "Original"
                    highlightRatioTile("Original")
                    applyRatio(originalWidth.toFloat(), originalHeight.toFloat(), animateArrow = true)
                }
            }
            tileSquare.setOnClickListener { selectPresetRatio("1:1", 1f, 1f) }
            tile45.setOnClickListener { selectPresetRatio("4:5", 4f, 5f) }
            tile169.setOnClickListener { selectPresetRatio("16:9", 16f, 9f) }
            tile916.setOnClickListener { selectPresetRatio("9:16", 9f, 16f) }
            tile43.setOnClickListener { selectPresetRatio("4:3", 4f, 3f) }
            tile32.setOnClickListener { selectPresetRatio("3:2", 3f, 2f) }
            tile21.setOnClickListener { selectPresetRatio("2:1", 2f, 1f) }
            tile34.setOnClickListener { selectPresetRatio("3:4", 3f, 4f) }
            tile54.setOnClickListener { selectPresetRatio("5:4", 5f, 4f) }
            tile219.setOnClickListener { selectPresetRatio("21:9", 21f, 9f) }
            tile31.setOnClickListener { selectPresetRatio("3:1", 3f, 1f) }

            btnSwapOrientation.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (targetRatioW <= 0f || targetRatioH <= 0f) return@setOnClickListener
                if (abs(targetRatioW - targetRatioH) < 0.001f) return@setOnClickListener
                val newW = targetRatioH
                val newH = targetRatioW
                val newLabel = "${formatRatioValue(newW)}:${formatRatioValue(newH)}"
                activeRatioLabel = newLabel
                val matchingKey = ratioTiles().firstOrNull { (_, _, k) -> k == newLabel }?.third
                highlightRatioTile(matchingKey)
                applyRatio(newW, newH, animateArrow = true)
            }
        }
    }

    private fun selectPresetRatio(label: String, w: Float, h: Float) {
        binding.root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        activeRatioLabel = label
        highlightRatioTile(label)
        applyRatio(w, h, animateArrow = true)
    }

    private fun setupCustomAccordion() {
        with(binding) {
            rowCustomHeader.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val expand = !layoutCustomBody.isVisible
                TransitionManager.beginDelayedTransition(
                    contentContainer,
                    AutoTransition().apply { duration = 200L }
                )
                layoutCustomBody.isVisible = expand
                ivCustomChevron.animate()
                    .rotation(if (expand) 180f else 0f)
                    .setDuration(200L)
                    .start()
            }
        }
    }

    private fun setupCustomInputs() {
        with(binding) {
            etRatioW.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (isUpdatingInputs) return
                    val w = s?.toString()?.toFloatOrNull() ?: return
                    if (w > 0f) {
                        targetRatioW = w
                        activeRatioLabel = "${formatRatioValue(targetRatioW)}:${formatRatioValue(targetRatioH)}"
                        highlightRatioTile(null)
                        aspectPreviewView.setTargetRatio(targetRatioW, targetRatioH)
                        updateOutputTelemetry(animateArrow = false)
                    }
                }
            })

            etRatioH.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    if (isUpdatingInputs) return
                    val h = s?.toString()?.toFloatOrNull() ?: return
                    if (h > 0f) {
                        targetRatioH = h
                        activeRatioLabel = "${formatRatioValue(targetRatioW)}:${formatRatioValue(targetRatioH)}"
                        highlightRatioTile(null)
                        aspectPreviewView.setTargetRatio(targetRatioW, targetRatioH)
                        updateOutputTelemetry(animateArrow = false)
                    }
                }
            })

            btnApplyRatio.setOnClickListener {
                val w = etRatioW.text?.toString()?.toFloatOrNull()
                val h = etRatioH.text?.toString()?.toFloatOrNull()
                if (w != null && h != null && w > 0f && h > 0f) {
                    activeRatioLabel = "${formatRatioValue(w)}:${formatRatioValue(h)}"
                    highlightRatioTile(null)
                    applyRatio(w, h, animateArrow = true)
                } else {
                    Snackbar.make(root, R.string.invalid_ratio, Snackbar.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun setupFillSwatches() {
        with(binding) {
            swatchAuto.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setFillStyle(AspectPreviewView.FillStyle.AUTO) }
            swatchBlur.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setFillStyle(AspectPreviewView.FillStyle.BLUR) }
            swatchTransparent.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                setFillStyle(AspectPreviewView.FillStyle.TRANSPARENT)
                if (outputFormat == "JPG") selectOutputFormat("PNG")
            }
            swatchBlack.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setFillStyle(AspectPreviewView.FillStyle.BLACK) }
            swatchWhite.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setFillStyle(AspectPreviewView.FillStyle.WHITE) }
            swatchNavy.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setFillStyle(AspectPreviewView.FillStyle.NAVY) }
            swatchCream.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setFillStyle(AspectPreviewView.FillStyle.CREAM) }
            swatchRose.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setFillStyle(AspectPreviewView.FillStyle.ROSE) }
            setFillStyle(AspectPreviewView.FillStyle.AUTO)
        }
    }

    private fun setFillStyle(style: AspectPreviewView.FillStyle) {
        with(binding) {
            fillStyle = style
            fillColor = when (style) {
                AspectPreviewView.FillStyle.BLACK -> Color.BLACK
                AspectPreviewView.FillStyle.WHITE -> Color.WHITE
                AspectPreviewView.FillStyle.NAVY -> Color.parseColor("#0F172A")
                AspectPreviewView.FillStyle.CREAM -> Color.parseColor("#F8F4EC")
                AspectPreviewView.FillStyle.ROSE -> Color.parseColor("#FCE7F3")
                else -> Color.BLACK
            }
            aspectPreviewView.setFillStyle(style, fillColor)

            val sel = R.drawable.bg_preset_card_selected
            val unsel = R.drawable.bg_preset_card_unselected
            swatchAuto.setBackgroundResource(if (style == AspectPreviewView.FillStyle.AUTO) sel else unsel)
            swatchBlur.setBackgroundResource(if (style == AspectPreviewView.FillStyle.BLUR) sel else unsel)
            swatchTransparent.setBackgroundResource(if (style == AspectPreviewView.FillStyle.TRANSPARENT) sel else unsel)
            swatchBlack.setBackgroundResource(if (style == AspectPreviewView.FillStyle.BLACK) sel else unsel)
            swatchWhite.setBackgroundResource(if (style == AspectPreviewView.FillStyle.WHITE) sel else unsel)
            swatchNavy.setBackgroundResource(if (style == AspectPreviewView.FillStyle.NAVY) sel else unsel)
            swatchCream.setBackgroundResource(if (style == AspectPreviewView.FillStyle.CREAM) sel else unsel)
            swatchRose.setBackgroundResource(if (style == AspectPreviewView.FillStyle.ROSE) sel else unsel)
            updateOutputTelemetry(animateArrow = false)
        }
    }

    private fun setupFrameSliders() {
        with(binding) {
            sliderMargin.addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                marginPercent = value.roundToInt()
                tvMarginValue.text = "${marginPercent}%"
                aspectPreviewView.setMarginPercent(marginPercent)
            }
            sliderCorners.addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                cornerPercent = value.roundToInt()
                tvCornersValue.text = "${cornerPercent}%"
                aspectPreviewView.setCornerPercent(cornerPercent)
            }
        }
    }

    private fun setupCropFocusControls() {
        with(binding) {
            btnFocusStart.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setCropFocus(AspectPreviewView.CropFocus.START) }
            btnFocusCenter.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setCropFocus(AspectPreviewView.CropFocus.CENTER) }
            btnFocusEnd.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setCropFocus(AspectPreviewView.CropFocus.END) }
            setCropFocus(AspectPreviewView.CropFocus.CENTER)
        }
    }

    private fun setCropFocus(focus: AspectPreviewView.CropFocus) {
        with(binding) {
            cropFocus = focus
            aspectPreviewView.setCropFocus(focus)
            val inactive = resolveThemeColor(R.attr.colorTextSecondary)
            listOf(
                btnFocusStart to AspectPreviewView.CropFocus.START,
                btnFocusCenter to AspectPreviewView.CropFocus.CENTER,
                btnFocusEnd to AspectPreviewView.CropFocus.END
            ).forEach { (view, f) ->
                val sel = f == focus
                if (sel) view.setBackgroundResource(R.drawable.bg_segment_active_pill) else view.background = null
                view.setTextColor(if (sel) Color.WHITE else inactive)
            }
            updateOutputTelemetry(animateArrow = false)
        }
    }

    private fun setupFormatSelector() {
        with(binding) {
            btnFmtJpg.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (!cropToFill && fillStyle == AspectPreviewView.FillStyle.TRANSPARENT) {
                    Snackbar.make(root, R.string.aspect_alpha_notice, Snackbar.LENGTH_SHORT).show()
                    selectOutputFormat("PNG")
                } else {
                    selectOutputFormat("JPG")
                }
            }
            btnFmtPng.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOutputFormat("PNG") }
            btnFmtWebp.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOutputFormat("WEBP") }
            btnFmtAvif.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOutputFormat("AVIF") }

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
            updateOutputTelemetry(animateArrow = false)
        }
    }

    private fun setupClickListeners() {
        with(binding) {
            cardPickImage.setOnClickListener { pickImage() }
            btnPickEmpty.setOnClickListener { pickImage() }
            btnBrowseFilesEmpty.setOnClickListener { pickAllFormatFile() }
            tvChangeImage.setOnClickListener { showImageSourceChooser() }

            btnViewResult.setOnClickListener {
                lastSavedUri?.let { FullscreenImageDialog.show(requireContext(), it) }
            }
            btnShareResult.setOnClickListener {
                lastSavedUri?.let { ShareUtils.shareImage(requireContext(), it) }
            }
            btnNextTool.setOnClickListener {
                lastSavedUri?.let { uri ->
                    ToolChainBottomSheet.show(this@AspectRatioFragment, uri, R.id.aspectRatioFragment)
                }
            }

            btnSave.setOnClickListener {
                val uri = selectedUri ?: return@setOnClickListener
                if (!aspectPreviewView.hasBitmap()) return@setOnClickListener
                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)

                if (targetRatioW <= 0f || targetRatioH <= 0f) {
                    Snackbar.make(root, R.string.invalid_ratio, Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }

                val effectiveFmt = if (!cropToFill && fillStyle == AspectPreviewView.FillStyle.TRANSPARENT && outputFormat == "JPG") {
                    "PNG"
                } else {
                    outputFormat
                }

                val sig = "${(targetRatioW * 100).roundToInt()}:${(targetRatioH * 100).roundToInt()}|" +
                    "$cropToFill|${fillStyle.name}|${cropFocus.name}|$marginPercent|$cornerPercent|$effectiveFmt"
                if (sig == lastSaveSignature && lastSavedUri != null) {
                    val alreadyMsg = getString(
                        R.string.aspect_already_saved,
                        lastSavedDimsLabel.ifEmpty { activeRatioLabel },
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
                viewModel.applyAspectRatio(
                    sourceUri = uri,
                    ratioW = targetRatioW,
                    ratioH = targetRatioH,
                    fillStyle = fillStyle,
                    fillColor = fillColor,
                    cropToFill = cropToFill,
                    cropFocus = cropFocus,
                    marginPercent = marginPercent,
                    cornerPercent = cornerPercent,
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
        originalWidth = 0
        originalHeight = 0
        marginPercent = 0
        cornerPercent = 0

        TransitionManager.beginDelayedTransition(
            binding.contentContainer,
            AutoTransition().apply { duration = 200L }
        )
        with(binding) {
            layoutEmpty.visibility = View.GONE
            tvChangeImage.visibility = View.VISIBLE
            framePreview.visibility = View.VISIBLE
            cardRatioBanner.visibility = View.VISIBLE
            layoutControls.visibility = View.VISIBLE
            cardCustomRatio.visibility = View.VISIBLE
            cardResultActions.visibility = View.GONE
            layoutBottomButton.visibility = View.VISIBLE
            tvOutputBadge.visibility = View.GONE

            sliderMargin.value = 0f
            tvMarginValue.text = "0%"
            sliderCorners.value = 0f
            tvCornersValue.text = "0%"
            aspectPreviewView.setMarginPercent(0)
            aspectPreviewView.setCornerPercent(0)
            aspectPreviewView.setSourceBitmaps(null, null, Color.parseColor("#1E293B"))

            activeRatioLabel = "Original"
            highlightRatioTile("Original")
        }

        viewModel.loadImage(uri)
    }

    private fun applyRatio(w: Float, h: Float, animateArrow: Boolean) {
        targetRatioW = w
        targetRatioH = h
        isUpdatingInputs = true
        binding.etRatioW.setText(formatRatioValue(w))
        binding.etRatioH.setText(formatRatioValue(h))
        isUpdatingInputs = false
        binding.aspectPreviewView.setTargetRatio(w, h)
        updateOutputTelemetry(animateArrow)
    }

    private fun formatRatioValue(v: Float): String =
        if (v == v.toLong().toFloat()) v.toLong().toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')

    private fun updateOutputTelemetry(animateArrow: Boolean) {
        with(binding) {
            if (originalWidth <= 0 || originalHeight <= 0 || targetRatioW <= 0f || targetRatioH <= 0f) return
            val (outW, outH) = AspectPreviewView.computeOutputDimensions(
                originalWidth, originalHeight, targetRatioW, targetRatioH, cropToFill
            )
            if (outW <= 0 || outH <= 0) return

            tvOutputBadge.text = "$outW × $outH · $outputFormat"
            tvOutputBadge.visibility = View.VISIBLE
            tvBannerOrigPx.text = "$originalWidth × $originalHeight"
            tvBannerNewPx.text = "$outW × $outH"
            tvCustomRatioSummary.text = activeRatioLabel

            val modeText = if (cropToFill) {
                "Fill · ${cropFocus.label}"
            } else {
                "Fit · ${fillStyle.label}"
            }
            tvBannerModeTag.text = "$activeRatioLabel · $modeText · $outputFormat"
            tvDockSummary.text = "$activeRatioLabel · ${if (cropToFill) "Fill" else "Fit"} · $outputFormat"

            if (animateArrow) {
                flArrowBadge.animate().scaleX(1.14f).scaleY(1.14f).setDuration(110L)
                    .withEndAction {
                        flArrowBadge.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                    }.start()
            }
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
                        binding.tvOriginalDimensions.text = buildString {
                            append(info.resolution)
                            append(" · ")
                            append(FileUtils.formatSize(info.size))
                        }
                    }
                }
                launch {
                    viewModel.decodeState.collect { state ->
                        when (state) {
                            is AspectRatioViewModel.DecodeState.Idle -> {
                                binding.progressStageLoading.visibility = View.GONE
                            }
                            is AspectRatioViewModel.DecodeState.Loading -> {
                                binding.progressStageLoading.visibility = View.VISIBLE
                                setSaveButtonState(false, getString(R.string.crop_loading_stage))
                            }
                            is AspectRatioViewModel.DecodeState.Ready -> {
                                binding.progressStageLoading.visibility = View.GONE
                                originalWidth = state.sourceWidth
                                originalHeight = state.sourceHeight
                                binding.viewAutoSwatchCircle.backgroundTintList =
                                    ColorStateList.valueOf(state.ambientColor)
                                binding.aspectPreviewView.setSourceBitmaps(
                                    state.previewBitmap,
                                    state.blurredBitmap,
                                    state.ambientColor
                                )
                                applyRatio(
                                    originalWidth.toFloat(),
                                    originalHeight.toFloat(),
                                    animateArrow = false
                                )
                                setSaveButtonState(true, getString(R.string.btn_save_aspect))
                            }
                            is AspectRatioViewModel.DecodeState.Error -> {
                                binding.progressStageLoading.visibility = View.GONE
                                setSaveButtonState(false, getString(R.string.btn_save_aspect))
                                Snackbar.make(binding.root, R.string.crop_decode_error, Snackbar.LENGTH_LONG).show()
                            }
                        }
                    }
                }
                launch {
                    viewModel.uiState.collect { state ->
                        when (state) {
                            is AspectRatioViewModel.UiState.Idle -> {
                                binding.layoutProgress.visibility = View.GONE
                                if (binding.aspectPreviewView.hasBitmap()) {
                                    setSaveButtonState(true, getString(R.string.btn_save_aspect))
                                }
                            }
                            is AspectRatioViewModel.UiState.Loading -> {
                                binding.layoutProgress.visibility = View.VISIBLE
                                binding.progressBar.isIndeterminate = true
                                binding.tvProgress.text = getString(R.string.saving)
                                setSaveButtonState(false, getString(R.string.saving))
                            }
                            is AspectRatioViewModel.UiState.Progress -> {
                                binding.layoutProgress.visibility = View.VISIBLE
                                binding.progressBar.isIndeterminate = false
                                binding.progressBar.progress = state.percent
                                binding.tvProgress.text = getString(R.string.quality_percent, state.percent)
                                setSaveButtonState(false, getString(R.string.saving))
                            }
                            is AspectRatioViewModel.UiState.Success -> {
                                binding.layoutProgress.visibility = View.GONE
                                setSaveButtonState(true, getString(R.string.btn_save_aspect))
                                showSuccess(state.result)
                            }
                            is AspectRatioViewModel.UiState.Error -> {
                                lastSaveSignature = null
                                binding.layoutProgress.visibility = View.GONE
                                setSaveButtonState(true, getString(R.string.btn_save_aspect))
                                Snackbar.make(binding.root, state.message, Snackbar.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
        }
    }

    private fun showSuccess(result: AspectRatioViewModel.AspectResult) {
        lastSavedUri = result.uri
        lastSavedDimsLabel = result.dimensionsLabel
        lastSavedFormat = result.format

        val dims = result.dimensionsLabel.ifEmpty { activeRatioLabel }
        val sizeText = FileUtils.formatSize(result.sizeBytes)
        val detail = "$activeRatioLabel · $dims (${result.format}) · $sizeText"

        binding.cardResultActions.visibility = View.VISIBLE
        binding.tvResultDetail.text = detail
        binding.nestedScrollView.smoothScrollTo(0, 0)

        val msg = getString(R.string.aspect_success_exact, activeRatioLabel, dims, result.format, sizeText)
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

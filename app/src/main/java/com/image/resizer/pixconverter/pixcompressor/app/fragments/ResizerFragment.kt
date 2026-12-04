package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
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
import coil.load
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentResizerBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.ResizeResult
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FullscreenImageDialog
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageResizer
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PhotoInspectorBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolChainBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.ResizerViewModel
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

class ResizerFragment : BaseFragment() {

    private var _binding: FragmentResizerBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ResizerViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    private var selectedUri: Uri? = null
    private var lastResizedUri: Uri? = null
    private var lastResizedFormat: String = AppConstants.FORMAT_JPG
    private var lastResizedDimsLabel: String = ""
    private var lastResizedSignature: String? = null

    private var originalWidth: Int = 0
    private var originalHeight: Int = 0
    private var originalSizeBytes: Long = 0L

    private var activeMode = MODE_PERCENT
    private var activePresetGroup = ImageResizer.PresetGroup.RESOLUTION
    private var allPresets: List<ImageResizer.ResolutionPreset> = emptyList()
    private var selectedPreset: ImageResizer.ResolutionPreset? = null

    // Physical unit & DPI state
    private var activeUnit = UNIT_PX
    private var activeDpi = 300
    private var isUpdatingCustomInputs = false
    private var pulseAnimator: AnimatorSet? = null

    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickMediaLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            runCatching {
                requireContext().contentResolver.takePersistableUriPermission(
                    it, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            onImageSelected(it)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentResizerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        startEmptyPulseAnimation()
        setupSegmentedTabs()
        setupPercentageSlider()
        setupPresetCategoryTabs()
        setupUnitAndDpiPickers()
        setupCustomInputs()
        setupOutputAccordion()
        setupOutputFormatAndFitControls()
        setupQualityAndMaxKbControls()
        setupClickListeners()
        observeViewModel()

        @Suppress("DEPRECATION")
        arguments?.getParcelable<Uri>("imageUri")?.let { onImageSelected(it) }
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
        InsetsHelper.applyNavigationBar(binding.bottomActionBar)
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

    private fun setupSegmentedTabs() = with(binding) {
        tabPercent.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectMode(MODE_PERCENT, animate = true)
        }
        tabPresets.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectMode(MODE_PRESET, animate = true)
        }
        tabCustom.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectMode(MODE_CUSTOM, animate = true)
        }
        segmentTrack.post { updateSegmentIndicator(activeMode, animate = false) }
    }

    private fun selectMode(mode: Int, animate: Boolean) = with(binding) {
        activeMode = mode
        if (animate) {
            TransitionManager.beginDelayedTransition(
                methodCardContent,
                AutoTransition().apply { duration = 180L }
            )
        }
        panelPercentage.visibility = if (mode == MODE_PERCENT) View.VISIBLE else View.GONE
        panelPreset.visibility = if (mode == MODE_PRESET) View.VISIBLE else View.GONE
        panelCustom.visibility = if (mode == MODE_CUSTOM) View.VISIBLE else View.GONE

        updateSegmentIndicator(mode, animate)
        updateDimensionTelemetry(animateArrow = animate)
    }

    private fun updateSegmentIndicator(mode: Int, animate: Boolean) {
        with(binding) {
            val innerWidth = segmentTrack.width - segmentTrack.paddingStart - segmentTrack.paddingEnd
            if (innerWidth <= 0) return

            val tabWidth = innerWidth / 3
            val params = viewSegmentIndicator.layoutParams
            if (params.width != tabWidth) {
                params.width = tabWidth
                viewSegmentIndicator.layoutParams = params
            }

            val targetX = (tabWidth * mode).toFloat()
            if (animate) {
                viewSegmentIndicator.animate()
                    .translationX(targetX)
                    .setDuration(220L)
                    .setInterpolator(DecelerateInterpolator(1.6f))
                    .start()
            } else {
                viewSegmentIndicator.translationX = targetX
            }

            val activeColor = Color.WHITE
            val inactiveColor = resolveThemeColor(R.attr.colorTextSecondary)
            listOf(tabPercent, tabPresets, tabCustom).forEachIndexed { i, tv ->
                tv.setTextColor(if (i == mode) activeColor else inactiveColor)
            }
        }
    }

    private fun setupPercentageSlider() = with(binding) {
        tvPercentValue.text = getString(R.string.quality_percent, sliderPercent.value.toInt())
        sliderPercent.addOnChangeListener { _, value, _ ->
            val percent = value.toInt()
            tvPercentValue.text = getString(R.string.quality_percent, percent)
            highlightScaleTile(percent)
            updateDimensionTelemetry(animateArrow = false)
        }

        val scaleTiles = listOf(
            tileScale25 to 25,
            tileScale50 to 50,
            tileScale75 to 75,
            tileScale150 to 150
        )
        scaleTiles.forEach { (tile, pct) ->
            tile.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                sliderPercent.value = pct.toFloat()
            }
        }
        highlightScaleTile(sliderPercent.value.toInt())
    }

    private fun highlightScaleTile(percent: Int) = with(binding) {
        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
        listOf(
            tileScale25 to 25,
            tileScale50 to 50,
            tileScale75 to 75,
            tileScale150 to 150
        ).forEach { (tile, pct) ->
            val sel = pct == percent
            tile.setBackgroundResource(
                if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            tile.setTextColor(if (sel) primary else textPrimary)
        }
    }

    // ─── Categorized Presets (Resolution / Social / ID & Print) ───────────────

    private fun setupPresetCategoryTabs() = with(binding) {
        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
        val tabs = listOf(
            catPresetRes to ImageResizer.PresetGroup.RESOLUTION,
            catPresetSocial to ImageResizer.PresetGroup.SOCIAL,
            catPresetDoc to ImageResizer.PresetGroup.DOCUMENT
        )

        fun selectGroup(group: ImageResizer.PresetGroup) {
            activePresetGroup = group
            tabs.forEach { (tv, g) ->
                val sel = g == group
                tv.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                tv.setTextColor(if (sel) primary else textPrimary)
            }
            renderActivePresetGroup()
        }

        tabs.forEach { (tv, g) ->
            tv.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectGroup(g)
            }
        }
        selectGroup(ImageResizer.PresetGroup.RESOLUTION)
    }

    private fun renderActivePresetGroup() {
        val filtered = allPresets.filter { it.group == activePresetGroup }
        buildPresetChips(filtered)
    }

    // ─── Physical Print Units (px / cm / mm / in) & DPI ───────────────────────

    private fun setupUnitAndDpiPickers() = with(binding) {
        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)

        val unitTiles = listOf(
            unitPx to UNIT_PX,
            unitCm to UNIT_CM,
            unitMm to UNIT_MM,
            unitIn to UNIT_IN
        )
        val dpiTiles = listOf(dpi72 to 72, dpi150 to 150, dpi300 to 300)

        fun applyUnit(newUnit: Int) {
            val (curWpx, curHpx) = resolveCustomPixelDimensions()
            activeUnit = newUnit
            unitTiles.forEach { (tv, u) ->
                val sel = u == newUnit
                tv.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                tv.setTextColor(if (sel) primary else textPrimary)
            }
            val unitStr = unitSuffix(newUnit)
            tilCustomWidth.hint = getString(R.string.resizer_width_unit, unitStr)
            tilCustomHeight.hint = getString(R.string.resizer_height_unit, unitStr)
            rowDpiPicker.visibility = if (newUnit == UNIT_PX) View.GONE else View.VISIBLE
            tvUnitPixelPreview.visibility = if (newUnit == UNIT_PX) View.GONE else View.VISIBLE

            if (curWpx > 0 && curHpx > 0) {
                isUpdatingCustomInputs = true
                etCustomWidth.setText(formatFromPixels(curWpx, newUnit))
                etCustomHeight.setText(formatFromPixels(curHpx, newUnit))
                isUpdatingCustomInputs = false
            }
            updateDimensionTelemetry(animateArrow = false)
        }

        unitTiles.forEach { (tv, u) ->
            tv.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                applyUnit(u)
            }
        }

        dpiTiles.forEach { (tv, dpi) ->
            tv.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                activeDpi = dpi
                dpiTiles.forEach { (other, d) ->
                    val sel = d == dpi
                    other.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                    other.setTextColor(if (sel) primary else textPrimary)
                }
                updateDimensionTelemetry(animateArrow = false)
            }
        }
    }

    private fun unitSuffix(unit: Int): String = when (unit) {
        UNIT_CM -> "cm"
        UNIT_MM -> "mm"
        UNIT_IN -> "in"
        else -> "px"
    }

    private fun toPixels(value: Float, unit: Int): Int {
        val px = when (unit) {
            UNIT_CM -> (value / 2.54f) * activeDpi
            UNIT_MM -> (value / 25.4f) * activeDpi
            UNIT_IN -> value * activeDpi
            else -> value
        }
        return px.roundToInt().coerceIn(1, AppConstants.MAX_IMAGE_DIMENSION)
    }

    private fun formatFromPixels(px: Int, unit: Int): String = when (unit) {
        UNIT_CM -> String.format(Locale.US, "%.2f", (px.toFloat() / activeDpi) * 2.54f)
        UNIT_MM -> String.format(Locale.US, "%.1f", (px.toFloat() / activeDpi) * 25.4f)
        UNIT_IN -> String.format(Locale.US, "%.2f", px.toFloat() / activeDpi)
        else -> px.toString()
    }

    private fun resolveCustomPixelDimensions(): Pair<Int, Int> {
        val rawW = binding.etCustomWidth.text?.toString()?.toFloatOrNull()
        val rawH = binding.etCustomHeight.text?.toString()?.toFloatOrNull()
        val wPx = if (rawW != null && rawW > 0f) toPixels(rawW, activeUnit) else originalWidth
        val hPx = if (rawH != null && rawH > 0f) toPixels(rawH, activeUnit) else originalHeight
        return wPx.coerceAtLeast(1) to hPx.coerceAtLeast(1)
    }

    // ─── Output Options (Format + Fit Mode + Quality + Max KB) ────────────────

    private fun setupOutputAccordion() = with(binding) {
        updateOutputSummary()
        rowOutputHeader.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val expand = !layoutOutputBody.isVisible
            TransitionManager.beginDelayedTransition(
                contentContainer,
                AutoTransition().apply { duration = 200L }
            )
            layoutOutputBody.isVisible = expand
            ivOutputChevron.animate()
                .rotation(if (expand) 180f else 0f)
                .setDuration(200L)
                .start()
        }
    }

    private fun setupOutputFormatAndFitControls() = with(binding) {
        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)

        val fmtTiles = listOf(
            tileOutJpg to AppConstants.FORMAT_JPG,
            tileOutPng to AppConstants.FORMAT_PNG,
            tileOutWebp to AppConstants.FORMAT_WEBP,
            tileOutAvif to AppConstants.FORMAT_AVIF
        )

        fun selectFormat(fmt: String) {
            viewModel.setOutputFormat(fmt)
            fmtTiles.forEach { (tv, f) ->
                val sel = f == fmt
                tv.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                tv.setTextColor(if (sel) primary else textPrimary)
            }
            layoutLossyOptions.visibility = if (fmt == AppConstants.FORMAT_PNG) View.GONE else View.VISIBLE
            updateOutputSummary()
            updateDimensionTelemetry(animateArrow = false)
        }

        fmtTiles.forEach { (tv, fmt) ->
            tv.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectFormat(fmt)
            }
        }
        selectFormat(viewModel.outputFormat.value.takeIf { it in setOf("JPG", "PNG", "WEBP", "AVIF") } ?: "JPG")

        val fitTiles = listOf(
            tileFitCrop to ImageResizer.FitMode.CROP_FILL,
            tileFitPadWhite to ImageResizer.FitMode.PAD_WHITE,
            tileFitPadBlack to ImageResizer.FitMode.PAD_BLACK,
            tileFitStretch to ImageResizer.FitMode.STRETCH
        )

        fun selectFit(mode: ImageResizer.FitMode) {
            viewModel.setFitMode(mode)
            fitTiles.forEach { (tv, m) ->
                val sel = m == mode
                tv.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                tv.setTextColor(if (sel) primary else textPrimary)
            }
            updateOutputSummary()
        }

        fitTiles.forEach { (tv, mode) ->
            tv.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectFit(mode)
            }
        }
        selectFit(ImageResizer.FitMode.CROP_FILL)
    }

    private fun setupQualityAndMaxKbControls() = with(binding) {
        val initialQ = viewModel.quality.value.coerceIn(30, 100)
        val snapped = ((initialQ / 5) * 5).coerceIn(30, 100)
        tvResizeQualityValue.text = getString(R.string.quality_percent, snapped)
        sliderResizeQuality.value = snapped.toFloat()

        sliderResizeQuality.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val q = value.toInt()
                viewModel.setQuality(q)
                tvResizeQualityValue.text = getString(R.string.quality_percent, q)
                updateOutputSummary()
                updateDimensionTelemetry(animateArrow = false)
            }
        }

        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
        val kbChips = listOf(kbRes50 to 50, kbRes100 to 100, kbRes200 to 200, kbRes500 to 500)

        switchMaxKb.setOnCheckedChangeListener { _, checked ->
            layoutMaxKbInput.visibility = if (checked) View.VISIBLE else View.GONE
            if (checked) {
                val kb = etResizeMaxKb.text?.toString()?.toIntOrNull() ?: 200
                viewModel.setMaxFileSizeKb(kb)
            } else {
                viewModel.setMaxFileSizeKb(null)
            }
            updateOutputSummary()
            updateDimensionTelemetry(animateArrow = false)
        }

        kbChips.forEach { (tv, kb) ->
            tv.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                etResizeMaxKb.setText(kb.toString())
                viewModel.setMaxFileSizeKb(kb)
                kbChips.forEach { (other, v) ->
                    val sel = v == kb
                    other.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                    other.setTextColor(if (sel) primary else textPrimary)
                }
                updateOutputSummary()
                updateDimensionTelemetry(animateArrow = false)
            }
        }

        etResizeMaxKb.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (!switchMaxKb.isChecked) return
                val kb = s?.toString()?.toIntOrNull()
                if (kb != null && kb >= 10) {
                    viewModel.setMaxFileSizeKb(kb)
                    updateOutputSummary()
                    updateDimensionTelemetry(animateArrow = false)
                }
            }
        })
        updateOutputSummary()
    }

    private fun updateOutputSummary() = with(binding) {
        val fmt = viewModel.outputFormat.value
        val fitLabel = if (switchAspect.isChecked) {
            "Aspect Lock"
        } else {
            when (viewModel.fitMode.value) {
                ImageResizer.FitMode.CROP_FILL -> "Crop Fill"
                ImageResizer.FitMode.PAD_WHITE -> "Pad White"
                ImageResizer.FitMode.PAD_BLACK -> "Pad Black"
                ImageResizer.FitMode.STRETCH -> "Stretch"
            }
        }
        val extra = when {
            fmt == AppConstants.FORMAT_PNG -> "Lossless"
            switchMaxKb.isChecked && viewModel.maxFileSizeKb.value != null -> "≤${viewModel.maxFileSizeKb.value} KB"
            else -> "${sliderResizeQuality.value.toInt()}%"
        }
        tvOutputSummary.text = "$fmt · $fitLabel · $extra"
        layoutFitMode.visibility = if (switchAspect.isChecked) View.GONE else View.VISIBLE
    }

    private fun setupCustomInputs() = with(binding) {
        etCustomWidth.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingCustomInputs) return
                val wVal = s?.toString()?.toFloatOrNull() ?: return
                if (switchAspect.isChecked && originalWidth > 0 && originalHeight > 0 && wVal > 0f) {
                    isUpdatingCustomInputs = true
                    val hVal = wVal * (originalHeight.toFloat() / originalWidth.toFloat())
                    etCustomHeight.setText(
                        if (activeUnit == UNIT_PX) hVal.roundToInt().coerceAtLeast(1).toString()
                        else String.format(Locale.US, "%.2f", hVal)
                    )
                    isUpdatingCustomInputs = false
                }
                clearQuickTileSelection()
                updateDimensionTelemetry(animateArrow = false)
            }
        })
        etCustomHeight.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingCustomInputs) return
                val hVal = s?.toString()?.toFloatOrNull() ?: return
                if (switchAspect.isChecked && originalWidth > 0 && originalHeight > 0 && hVal > 0f) {
                    isUpdatingCustomInputs = true
                    val wVal = hVal * (originalWidth.toFloat() / originalHeight.toFloat())
                    etCustomWidth.setText(
                        if (activeUnit == UNIT_PX) wVal.roundToInt().coerceAtLeast(1).toString()
                        else String.format(Locale.US, "%.2f", wVal)
                    )
                    isUpdatingCustomInputs = false
                }
                clearQuickTileSelection()
                updateDimensionTelemetry(animateArrow = false)
            }
        })
        btnSwapDimensions.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val w = etCustomWidth.text?.toString() ?: ""
            val h = etCustomHeight.text?.toString() ?: ""
            isUpdatingCustomInputs = true
            etCustomWidth.setText(h)
            etCustomHeight.setText(w)
            isUpdatingCustomInputs = false
            updateDimensionTelemetry(animateArrow = true)
        }

        val quickTiles = listOf(
            Triple(tileQuickIg, 1080, 1080),
            Triple(tileQuickStory, 1080, 1920),
            Triple(tileQuickYt, 1280, 720),
            Triple(tileQuickPassport, 600, 600)
        )
        quickTiles.forEach { (tile, w, h) ->
            tile.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                quickTiles.forEach { (other, _, _) ->
                    other.setBackgroundResource(
                        if (other === tile) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
                    )
                }
                isUpdatingCustomInputs = true
                etCustomWidth.setText(formatFromPixels(w, activeUnit))
                etCustomHeight.setText(formatFromPixels(h, activeUnit))
                isUpdatingCustomInputs = false
                if (switchAspect.isChecked) {
                    switchAspect.isChecked = false
                    viewModel.setMaintainAspect(false)
                    updateOutputSummary()
                }
                updateDimensionTelemetry(animateArrow = true)
            }
        }
    }

    private fun clearQuickTileSelection() = with(binding) {
        listOf(tileQuickIg, tileQuickStory, tileQuickYt, tileQuickPassport).forEach {
            it.setBackgroundResource(R.drawable.bg_preset_card_unselected)
        }
    }

    private fun currentTargetPixels(): Pair<Int, Int> = when (activeMode) {
        MODE_PERCENT -> {
            val p = binding.sliderPercent.value.toInt()
            (originalWidth * p / 100f).roundToInt().coerceAtLeast(1) to
                (originalHeight * p / 100f).roundToInt().coerceAtLeast(1)
        }
        MODE_PRESET -> {
            val preset = selectedPreset
            if (preset != null) preset.width to preset.height else originalWidth to originalHeight
        }
        else -> resolveCustomPixelDimensions()
    }

    private fun estimateOutputBytes(newW: Int, newH: Int): Long {
        val fmt = viewModel.outputFormat.value
        val maxKb = viewModel.maxFileSizeKb.value
        val pixels = newW.toLong() * newH.toLong()
        val origPixels = (originalWidth.toLong() * originalHeight.toLong()).coerceAtLeast(1L)
        val qFactor = (viewModel.quality.value / 100.0).coerceIn(0.15, 1.0)

        var est: Long = when (fmt) {
            AppConstants.FORMAT_PNG -> (pixels * 1.45).toLong().coerceAtLeast(4096L)
            AppConstants.FORMAT_AVIF -> (pixels * 0.14 * qFactor).toLong().coerceAtLeast(2048L)
            AppConstants.FORMAT_WEBP -> (pixels * 0.22 * qFactor).toLong().coerceAtLeast(2048L)
            else -> {
                if (originalSizeBytes > 0L) {
                    val ratio = pixels.toDouble() / origPixels.toDouble()
                    (originalSizeBytes * ratio * (0.45 + 0.65 * qFactor)).toLong().coerceAtLeast(3072L)
                } else {
                    (pixels * 0.30 * qFactor).toLong().coerceAtLeast(3072L)
                }
            }
        }
        if (maxKb != null && fmt != AppConstants.FORMAT_PNG) {
            est = minOf(est, maxKb.toLong() * 1024L)
        }
        return est
    }

    private fun updateDimensionTelemetry(animateArrow: Boolean) {
        with(binding) {
            if (originalWidth <= 0 || originalHeight <= 0) return

            val (newW, newH) = currentTargetPixels()
            val fmt = viewModel.outputFormat.value

            val origPixels = originalWidth.toLong() * originalHeight.toLong()
            val newPixels = newW.toLong() * newH.toLong()
            val origMp = origPixels / 1_000_000.0
            val newMp = newPixels / 1_000_000.0
            val estBytes = estimateOutputBytes(newW, newH)

            tvBannerOrigPx.text = "$originalWidth × $originalHeight"
            tvBannerOrigMp.text = String.format(Locale.US, "%.1f MP", origMp)
            tvBannerNewPx.text = "$newW × $newH"
            tvBannerNewMp.text = String.format(Locale.US, "%.1f MP · ~%s", newMp, FileUtils.formatSize(estBytes))
            tvDockSummary.text = "$newW × $newH px · $fmt"

            if (activeMode == MODE_CUSTOM && activeUnit != UNIT_PX) {
                val wTxt = etCustomWidth.text?.toString().orEmpty()
                val hTxt = etCustomHeight.text?.toString().orEmpty()
                tvUnitPixelPreview.text = "$wTxt × $hTxt ${unitSuffix(activeUnit)} @ $activeDpi DPI = $newW × $newH px"
            }

            val pctOfOrig = ((newPixels.toDouble() / origPixels.coerceAtLeast(1L)) * 100.0).toInt()
            tvLiveScalePill.text = when (activeMode) {
                MODE_PERCENT -> "${sliderPercent.value.toInt()}% · $newW × $newH · $fmt"
                MODE_PRESET -> selectedPreset?.let { "${it.label} · $newW × $newH" } ?: "$newW × $newH"
                else -> "Custom · $newW × $newH · $fmt"
            }

            tvBannerScaleTag.text = when {
                newPixels < origPixels -> {
                    val less = (100 - pctOfOrig).coerceIn(1, 99)
                    "$less% fewer pixels · Est. ~${FileUtils.formatSize(estBytes)} ($fmt)"
                }
                newPixels > origPixels -> {
                    val more = (pctOfOrig - 100).coerceAtLeast(1)
                    "Upscaled +$more% pixels · Est. ~${FileUtils.formatSize(estBytes)} ($fmt)"
                }
                else -> "Original dimensions · Est. ~${FileUtils.formatSize(estBytes)} ($fmt)"
            }

            imagePreview.setResizeSpec(
                targetWidth = newW,
                targetHeight = newH,
                maintainAspect = viewModel.maintainAspect.value,
                fitMode = viewModel.fitMode.value
            )

            if (animateArrow) {
                flArrowBadge.animate().scaleX(1.14f).scaleY(1.14f).setDuration(110L)
                    .withEndAction {
                        flArrowBadge.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                    }.start()
            }
        }
    }

    private fun buildPresetChips(presets: List<ImageResizer.ResolutionPreset>) = with(binding) {
        layoutPresetChips.removeAllViews()
        val density = resources.displayMetrics.density
        val marginEnd = (7 * density).toInt()
        val padH = (12 * density).toInt()
        val padV = (9 * density).toInt()
        val primaryColor = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
        val textSecondary = resolveThemeColor(R.attr.colorTextSecondary)

        val tiles = mutableListOf<Pair<LinearLayout, AppCompatTextView>>()

        presets.forEach { preset ->
            val selected = selectedPreset?.label == preset.label
            val tile = LinearLayout(requireContext()).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(padH, padV, padH, padV)
                setBackgroundResource(
                    if (selected) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
                )
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { this.marginEnd = marginEnd }
            }

            val titleTv = AppCompatTextView(requireContext()).apply {
                text = preset.label
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(if (selected) primaryColor else textPrimary)
            }
            val subTv = AppCompatTextView(requireContext()).apply {
                text = "${preset.width}×${preset.height}"
                textSize = 10f
                setTextColor(textSecondary)
            }
            tile.addView(titleTv)
            tile.addView(subTv)
            tiles.add(tile to titleTv)

            tile.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                tiles.forEach { (otherTile, otherTitle) ->
                    val isMe = otherTile === tile
                    otherTile.setBackgroundResource(
                        if (isMe) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
                    )
                    otherTitle.setTextColor(if (isMe) primaryColor else textPrimary)
                }
                selectedPreset = preset
                viewModel.setTargetDimensions(preset.width, preset.height)
                // Social/Document exact presets use Crop-to-Fill automatically (zero distortion!)
                if (!preset.locksAspect && switchAspect.isChecked) {
                    switchAspect.isChecked = false
                    viewModel.setMaintainAspect(false)
                    updateOutputSummary()
                } else if (preset.locksAspect && !switchAspect.isChecked) {
                    switchAspect.isChecked = true
                    viewModel.setMaintainAspect(true)
                    updateOutputSummary()
                }
                tvSelectedPreset.visibility = View.VISIBLE
                tvSelectedPreset.text = getString(
                    R.string.selected_preset, preset.label, preset.width, preset.height
                )
                updateDimensionTelemetry(animateArrow = true)
            }

            layoutPresetChips.addView(tile)
        }
    }

    private fun currentResizeSignature(w: Int, h: Int): String {
        val uriStr = selectedUri?.toString().orEmpty()
        val fmt = viewModel.outputFormat.value
        val aspect = viewModel.maintainAspect.value
        val fit = viewModel.fitMode.value.name
        val q = viewModel.quality.value
        val maxKb = viewModel.maxFileSizeKb.value ?: 0
        val biasX = (binding.imagePreview.cropBiasX * 100).roundToInt()
        val biasY = (binding.imagePreview.cropBiasY * 100).roundToInt()
        return "$uriStr|$activeMode|$w|$h|$fmt|$aspect|$fit|$q|$maxKb|$biasX|$biasY"
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImage() }
        btnPickEmpty.setOnClickListener { pickImage() }
        btnBrowseAllFiles.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            pickAnyImageFile()
        }
        tvChangeImage.setOnClickListener { showSourceChooser() }

        imagePreview.onSingleTap = {
            selectedUri?.let { FullscreenImageDialog.show(requireContext(), it) }
        }
        imagePreview.onBiasChanged = { bx, by ->
            viewModel.setCropBias(bx, by)
        }
        imagePreview.onPanAvailabilityChanged = { canPan ->
            tvDragAdjustHint.isVisible = canPan
        }
        btnViewResult.setOnClickListener {
            lastResizedUri?.let { FullscreenImageDialog.show(requireContext(), it) }
        }
        btnShareResult.setOnClickListener {
            lastResizedUri?.let { uri ->
                val mime = AppConstants.formatToMimeType(lastResizedFormat)
                ShareUtils.shareImage(requireContext(), uri, mime)
            }
        }
        btnNextTool.setOnClickListener {
            lastResizedUri?.let { uri ->
                ToolChainBottomSheet.show(this@ResizerFragment, uri, R.id.resizerFragment)
            }
        }

        switchAspect.setOnCheckedChangeListener { _, checked ->
            viewModel.setMaintainAspect(checked)
            updateOutputSummary()
        }

        btnResize.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
            it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)

            val (wPx, hPx) = currentTargetPixels()
            if (activeMode == MODE_PRESET && selectedPreset == null) {
                Snackbar.make(root, R.string.select_preset_first, Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (activeMode == MODE_CUSTOM) {
                val rawW = etCustomWidth.text?.toString()?.toFloatOrNull()
                val rawH = etCustomHeight.text?.toString()?.toFloatOrNull()
                if (rawW == null || rawH == null || rawW <= 0f || rawH <= 0f) {
                    Snackbar.make(root, R.string.invalid_dimensions, Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
            }

            val sig = currentResizeSignature(wPx, hPx)
            if (lastResizedSignature != null && lastResizedSignature == sig && lastResizedUri != null) {
                Snackbar.make(
                    root,
                    getString(R.string.resizer_already_resized, lastResizedDimsLabel, lastResizedFormat),
                    Snackbar.LENGTH_LONG
                ).setAction(R.string.btn_view_result) {
                    lastResizedUri?.let { FullscreenImageDialog.show(requireContext(), it) }
                }.show()
                return@setOnClickListener
            }

            when (activeMode) {
                MODE_PERCENT -> viewModel.resizeByPercent(uri, sliderPercent.value.toInt())
                MODE_PRESET, MODE_CUSTOM -> {
                    viewModel.setTargetDimensions(wPx, hPx)
                    viewModel.resize(uri)
                }
            }
        }

        btnCancel.setOnClickListener { viewModel.cancel() }
    }

    private fun pickImage() {
        try {
            pickMedia.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: Exception) {
            pickMediaLegacy.launch(AppConstants.MIME_IMAGE)
        }
    }

    private fun pickAnyImageFile() {
        runCatching {
            pickDocument.launch(arrayOf("image/*", "application/octet-stream", "*/*"))
        }.onFailure {
            pickMediaLegacy.launch("*/*")
        }
    }

    private fun showSourceChooser() {
        val items = arrayOf(
            getString(R.string.picker_source_gallery),
            getString(R.string.picker_source_files)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.picker_source_title)
            .setItems(items) { _, which ->
                if (which == 0) pickImage() else pickAnyImageFile()
            }
            .show()
    }

    private fun onImageSelected(uri: Uri) {
        selectedUri = uri
        lastResizedUri = null
        lastResizedSignature = null
        selectedPreset = null

        TransitionManager.beginDelayedTransition(
            binding.contentContainer,
            AutoTransition().apply { duration = 200L }
        )

        with(binding) {
            layoutEmpty.visibility = View.GONE
            tvChangeImage.visibility = View.VISIBLE
            cardPreview.visibility = View.VISIBLE
            cardDimensionBanner.visibility = View.VISIBLE
            cardMethod.visibility = View.VISIBLE
            cardOutputOptions.visibility = View.VISIBLE
            cardResultActions.visibility = View.GONE
            bottomActionBar.visibility = View.VISIBLE
            cardProgress.visibility = View.GONE
            tvSelectedPreset.visibility = View.GONE
            imagePreview.setImageBitmap(null)
            viewModel.setCropBias(0.5f, 0.5f)
            segmentTrack.post { updateSegmentIndicator(activeMode, animate = false) }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val previewBmp = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                com.image.resizer.pixconverter.pixcompressor.app.utils.UniversalImageDecoder.decodeUri(
                    requireContext(), uri, maxDimension = 1280
                )
            }
            if (isAdded && _binding != null && selectedUri == uri) {
                binding.imagePreview.setImageBitmap(previewBmp)
                updateDimensionTelemetry(animateArrow = false)
            }
        }

        viewModel.loadImage(uri)
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        originalWidth = info.width
                        originalHeight = info.height
                        originalSizeBytes = info.size
                        binding.tvFileName.text = info.name
                        binding.tvOriginalSize.text = FileUtils.formatSize(info.size)
                        binding.tvOriginalDimensions.text = info.resolution
                        isUpdatingCustomInputs = true
                        binding.etCustomWidth.setText(formatFromPixels(info.width, activeUnit))
                        binding.etCustomHeight.setText(formatFromPixels(info.height, activeUnit))
                        isUpdatingCustomInputs = false
                        updateDimensionTelemetry(animateArrow = false)
                    }
                }
                launch {
                    viewModel.presets.collect { presets ->
                        allPresets = presets
                        if (presets.isNotEmpty()) renderActivePresetGroup()
                    }
                }
                launch { viewModel.uiState.collect { handleUiState(it) } }
            }
        }
    }

    private fun setResizeButtonState(enabled: Boolean, label: String) = with(binding) {
        btnResize.isEnabled = enabled
        btnResize.alpha = if (enabled) 1f else 0.65f
        tvBtnResize.text = label
    }

    private fun handleUiState(state: ResizerViewModel.UiState) = with(binding) {
        when (state) {
            is ResizerViewModel.UiState.Idle -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                setResizeButtonState(true, getString(R.string.btn_resize))
            }
            is ResizerViewModel.UiState.Loading -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = true
                tvProgress.text = getString(R.string.resizing)
                setResizeButtonState(false, getString(R.string.resizing))
            }
            is ResizerViewModel.UiState.Progress -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = false
                progressBar.progress = state.percent
                tvProgress.text = getString(R.string.quality_percent, state.percent)
                btnCancel.visibility = View.VISIBLE
                setResizeButtonState(false, getString(R.string.resizing))
            }
            is ResizerViewModel.UiState.Success -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                setResizeButtonState(true, getString(R.string.btn_resize))
                showSuccessSnackbar(state.result)
            }
            is ResizerViewModel.UiState.Error -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                setResizeButtonState(true, getString(R.string.btn_resize))
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun showSuccessSnackbar(result: ResizeResult) {
        lastResizedUri = result.resizedUri
        lastResizedFormat = viewModel.outputFormat.value
        lastResizedDimsLabel = result.newDimensionsLabel
        val (wPx, hPx) = currentTargetPixels()
        lastResizedSignature = currentResizeSignature(wPx, hPx)

        binding.tvResultTitle.text = getString(
            R.string.resizer_result_title_fmt,
            result.newDimensionsLabel,
            lastResizedFormat
        )
        binding.tvResultDetail.text = buildString {
            append(FileUtils.formatSize(result.originalSize))
            append(" → ")
            append(FileUtils.formatSize(result.resizedSize))
            append(" · ")
            append(lastResizedFormat)
        }
        binding.cardResultActions.visibility = View.VISIBLE
        binding.nestedScrollView.smoothScrollTo(0, 0)

        val origDims = "${result.originalWidth} × ${result.originalHeight}"
        Snackbar.make(
            binding.root,
            getString(R.string.resizer_success_exact, origDims, result.newDimensionsLabel, lastResizedFormat),
            Snackbar.LENGTH_LONG
        ).setAction(R.string.btn_view_result) {
            FullscreenImageDialog.show(requireContext(), result.resizedUri)
        }.show()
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

    companion object {
        private const val MODE_PERCENT = 0
        private const val MODE_PRESET = 1
        private const val MODE_CUSTOM = 2

        private const val UNIT_PX = 0
        private const val UNIT_CM = 1
        private const val UNIT_MM = 2
        private const val UNIT_IN = 3
    }
}

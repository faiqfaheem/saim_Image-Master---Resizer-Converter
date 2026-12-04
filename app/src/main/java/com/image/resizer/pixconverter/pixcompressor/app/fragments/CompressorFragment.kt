package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.transition.AutoTransition
import android.transition.TransitionManager
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import coil.load
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.DialogFullscreenCompareBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentCompressorBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.CompressionResult
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PhotoInspectorBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolChainBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.CompressorViewModel
import kotlinx.coroutines.launch

class CompressorFragment : Fragment() {
    private var _binding: FragmentCompressorBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CompressorViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }
    private var selectedUri: Uri? = null
    private var lastCompressedUri: Uri? = null
    private var lastResult: CompressionResult? = null
    private var activeMethod = METHOD_PERCENTAGE
    private var lastHapticMilestone = -1
    private var currentBarFraction = 1f
    private var barAnimator: ValueAnimator? = null
    private var pulseAnimator: AnimatorSet? = null
    private var fullscreenDialog: Dialog? = null

    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickMediaLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCompressorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        startUploadPulseAnimation()
        setupSegmentedTabs()
        setupQualitySlider()
        setupTargetQuickChips()
        setupPresetCards()
        setupOptionsAccordion()
        setupClickListeners()
        setupCompareDragListener()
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
        binding.btnHeaderChange.setOnClickListener { pickImage() }
    }

    private fun startUploadPulseAnimation() {
        val scaleX = ObjectAnimator.ofFloat(binding.flUploadIconBadge, View.SCALE_X, 1f, 1.06f, 1f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        val scaleY = ObjectAnimator.ofFloat(binding.flUploadIconBadge, View.SCALE_Y, 1f, 1.06f, 1f).apply {
            duration = 2200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
        }
        pulseAnimator = AnimatorSet().apply {
            playTogether(scaleX, scaleY)
            start()
        }
    }

    private fun setupSegmentedTabs() = with(binding) {
        tabPercentage.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectMethod(METHOD_PERCENTAGE, animate = true)
        }
        tabTargetSize.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectMethod(METHOD_TARGET_SIZE, animate = true)
        }
        tabPreset.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectMethod(METHOD_PRESET, animate = true)
        }
        segmentTrack.post {
            updateSegmentIndicator(activeMethod, animate = false)
        }
    }

    private fun selectMethod(method: Int, animate: Boolean) = with(binding) {
        activeMethod = method
        if (animate) {
            TransitionManager.beginDelayedTransition(
                methodCardContent,
                AutoTransition().apply { duration = 180L }
            )
        }
        panelPercentage.visibility = if (method == METHOD_PERCENTAGE) View.VISIBLE else View.GONE
        panelTargetSize.visibility = if (method == METHOD_TARGET_SIZE) View.VISIBLE else View.GONE
        panelPreset.visibility = if (method == METHOD_PRESET) View.VISIBLE else View.GONE

        updateSegmentIndicator(method, animate)
    }

    private fun updateSegmentIndicator(method: Int, animate: Boolean) {
        with(binding) {
            val innerWidth = segmentTrack.width - segmentTrack.paddingStart - segmentTrack.paddingEnd
            if (innerWidth <= 0) return

            val tabWidth = innerWidth / 3
            val params = viewSegmentIndicator.layoutParams
            if (params.width != tabWidth) {
                params.width = tabWidth
                viewSegmentIndicator.layoutParams = params
            }

            val targetX = (tabWidth * method).toFloat()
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

            val tabs = listOf(
                Pair(ivTabPercent, tvTabPercent),
                Pair(ivTabTarget, tvTabTarget),
                Pair(ivTabPreset, tvTabPreset)
            )
            tabs.forEachIndexed { index, (icon, label) ->
                val color = if (index == method) activeColor else inactiveColor
                label.setTextColor(color)
                ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(color))
            }
        }
    }

    private fun setupQualitySlider() = with(binding) {
        val initial = viewModel.quality.value
        tvQualityValue.text = getString(R.string.quality_percent, initial)
        tvQualityTag.text = qualityLabelFor(initial)
        sliderQuality.value = initial.toFloat()

        sliderQuality.addOnChangeListener { slider, value, fromUser ->
            if (fromUser) {
                val q = value.toInt()
                if (q in HAPTIC_MILESTONES && q != lastHapticMilestone) {
                    lastHapticMilestone = q
                    slider.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                } else if (q !in HAPTIC_MILESTONES) {
                    lastHapticMilestone = -1
                }
                viewModel.setQuality(q)
                tvQualityValue.text = getString(R.string.quality_percent, q)
                tvQualityTag.text = qualityLabelFor(q)
                resetPredictedAppearance()
                updatePredictedSize(q)
            }
        }
    }

    private fun qualityLabelFor(quality: Int): String = when {
        quality >= 85 -> getString(R.string.quality_tag_high)
        quality >= 60 -> getString(R.string.quality_tag_balanced)
        quality >= 35 -> getString(R.string.quality_tag_compact)
        else -> getString(R.string.quality_tag_ultra_small)
    }

    private fun setupTargetQuickChips() = with(binding) {
        chip100Kb.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            etTargetKb.setText("100")
        }
        chip250Kb.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            etTargetKb.setText("250")
        }
        chip500Kb.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            etTargetKb.setText("500")
        }
        chip1Mb.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            etTargetKb.setText("1024")
        }
    }

    private fun setupPresetCards() = with(binding) {
        fun selectPreset(presetIndex: Int, quality: Int) {
            cardPresetSmall.setBackgroundResource(
                if (presetIndex == 0) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            cardPresetMedium.setBackgroundResource(
                if (presetIndex == 1) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            cardPresetLarge.setBackgroundResource(
                if (presetIndex == 2) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            viewModel.setQuality(quality)
            resetPredictedAppearance()
            updatePredictedSize(quality)
        }

        cardPresetSmall.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectPreset(0, AppConstants.QUALITY_LOW)
        }
        cardPresetMedium.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectPreset(1, AppConstants.QUALITY_MEDIUM)
        }
        cardPresetLarge.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectPreset(2, AppConstants.QUALITY_HIGH)
        }
    }

    private fun setupOptionsAccordion() = with(binding) {
        updateOptionsSummary()
        rowOptionsHeader.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val expand = !layoutOptionsBody.isVisible
            TransitionManager.beginDelayedTransition(
                contentContainer,
                AutoTransition().apply { duration = 200L }
            )
            layoutOptionsBody.isVisible = expand
            ivOptionsChevron.animate()
                .rotation(if (expand) 180f else 0f)
                .setDuration(200L)
                .start()
        }
    }

    private fun updateOptionsSummary() = with(binding) {
        val exifText = getString(
            if (switchKeepMetadata.isChecked) R.string.compressor_opt_exif_on else R.string.compressor_opt_exif_off
        )
        val fmtText = getString(
            if (switchKeepFormat.isChecked) R.string.compressor_opt_format_orig else R.string.compressor_opt_format_webp
        )
        tvOptionsSummary.text = "$exifText · $fmtText"
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCompareDragListener() = with(binding) {
        containerCompare.setOnTouchListener { v, event ->
            if (imageCompressed.visibility != View.VISIBLE) return@setOnTouchListener false

            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    val width = containerCompare.width
                    if (width > 0) {
                        val touchX = event.x.coerceIn(0f, width.toFloat())
                        val progress = ((touchX / width) * 100).toInt()
                        updateComparePosition(progress)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent?.requestDisallowInterceptTouchEvent(false)
                    false
                }
                else -> false
            }
        }
    }

    private fun updateComparePosition(progress: Int) {
        with(binding) {
            val width = containerCompare.width.takeIf { it > 0 } ?: return
            val divX = (width * progress / 100f).toInt()
            viewDivider.translationX = divX.toFloat() - (width / 2f)
            flDragHandle.translationX = divX.toFloat() - (width / 2f)
            imageCompressed.clipBounds = Rect(divX, 0, width, containerCompare.height)
        }
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImage() }
        btnPickGallery.setOnClickListener { pickImage() }
        btnCompressNew.setOnClickListener { pickImage() }
        btnFullscreenCompare.setOnClickListener { showFullscreenCompareDialog() }

        btnShareResult.setOnClickListener {
            lastCompressedUri?.let { uri ->
                ShareUtils.shareImage(requireContext(), uri)
            }
        }
        btnNextTool.setOnClickListener {
            lastCompressedUri?.let { uri ->
                ToolChainBottomSheet.show(this@CompressorFragment, uri, R.id.compressorFragment)
            }
        }

        switchKeepMetadata.setOnCheckedChangeListener { buttonView, checked ->
            if (buttonView.isPressed) {
                viewModel.setKeepMetadata(checked)
            }
            updateOptionsSummary()
        }

        switchKeepFormat.setOnCheckedChangeListener { buttonView, checked ->
            if (buttonView.isPressed) {
                viewModel.setKeepOriginalFormat(checked)
            }
            updateOptionsSummary()
        }

        btnCompress.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
            it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            when (activeMethod) {
                METHOD_PERCENTAGE -> viewModel.compressByQuality(uri)
                METHOD_TARGET_SIZE -> {
                    val kb = etTargetKb.text?.toString()?.toIntOrNull()
                    if (kb == null || kb <= 0) {
                        Snackbar.make(root, R.string.error_invalid_kb, Snackbar.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    viewModel.compressByTargetKb(uri, kb)
                }
                METHOD_PRESET -> viewModel.compressByQuality(uri)
            }
        }
        btnCancel.setOnClickListener { viewModel.cancel() }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showFullscreenCompareDialog() {
        val original = selectedUri ?: return
        val compressed = lastCompressedUri

        fullscreenDialog?.dismiss()
        val dialog = Dialog(requireContext(), android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val dlgBinding = DialogFullscreenCompareBinding.inflate(layoutInflater)
        dialog.setContentView(dlgBinding.root)

        dlgBinding.fsImageOriginal.load(original) { crossfade(true) }
        val origSize = viewModel.imageInfo.value?.size ?: lastResult?.originalSize ?: 0L
        dlgBinding.fsBadgeOriginal.text = if (origSize > 0) {
            getString(R.string.compressor_overlay_original, FileUtils.formatSize(origSize))
        } else {
            getString(R.string.label_original)
        }

        if (compressed != null) {
            dlgBinding.fsImageCompressed.load(compressed) { crossfade(true) }
            dlgBinding.fsImageCompressed.visibility = View.VISIBLE
            dlgBinding.fsDivider.visibility = View.VISIBLE
            dlgBinding.fsDragHandle.visibility = View.VISIBLE
            dlgBinding.fsBadgeCompressed.visibility = View.VISIBLE
            dlgBinding.fsBottomHint.visibility = View.VISIBLE

            val compSize = lastResult?.compressedSize ?: 0L
            dlgBinding.fsBadgeCompressed.text = if (compSize > 0) {
                getString(R.string.compressor_overlay_compressed, FileUtils.formatSize(compSize))
            } else {
                getString(R.string.label_compressed)
            }

            fun updateFsSplit(progress: Int) {
                val w = dlgBinding.fsCompareContainer.width.takeIf { it > 0 } ?: return
                val divX = (w * progress / 100f).toInt()
                dlgBinding.fsDivider.translationX = divX.toFloat() - (w / 2f)
                dlgBinding.fsDragHandle.translationX = divX.toFloat() - (w / 2f)
                dlgBinding.fsImageCompressed.clipBounds = Rect(divX, 0, w, dlgBinding.fsCompareContainer.height)
            }

            dlgBinding.fsCompareContainer.post { updateFsSplit(50) }
            dlgBinding.fsCompareContainer.setOnTouchListener { _, event ->
                when (event.action) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                        val w = dlgBinding.fsCompareContainer.width
                        if (w > 0) {
                            val progress = ((event.x.coerceIn(0f, w.toFloat()) / w) * 100).toInt()
                            updateFsSplit(progress)
                        }
                        true
                    }
                    else -> false
                }
            }
        }

        dlgBinding.fsBtnClose.setOnClickListener { dialog.dismiss() }
        dialog.show()
        fullscreenDialog = dialog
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

    private fun onImageSelected(uri: Uri) {
        selectedUri = uri
        lastCompressedUri = null
        lastResult = null
        viewModel.loadImage(uri)

        TransitionManager.beginDelayedTransition(
            binding.contentContainer,
            AutoTransition().apply { duration = 220L }
        )

        with(binding) {
            layoutPickImage.visibility = View.GONE
            btnHeaderChange.visibility = View.VISIBLE
            cardPreview.visibility = View.VISIBLE
            cardSizeBanner.visibility = View.VISIBLE
            cardMethod.visibility = View.VISIBLE
            cardOptions.visibility = View.VISIBLE
            bottomActionBar.visibility = View.VISIBLE
            cardResultActions.visibility = View.GONE

            imageOriginal.load(uri) { crossfade(true) }

            imageCompressed.visibility = View.GONE
            tvCompressedLabel.visibility = View.GONE
            viewDivider.visibility = View.GONE
            flDragHandle.visibility = View.GONE
            tvSlideHint.visibility = View.GONE
            cardProgress.visibility = View.GONE

            resetPredictedAppearance()
            segmentTrack.post { updateSegmentIndicator(activeMethod, animate = false) }
        }
    }

    private fun resetPredictedAppearance() = with(binding) {
        tvPredictedLabel.setText(R.string.predicted_size_label)
        tvDockOutputLabel.setText(R.string.compressor_est_output_label)
        tvPredictedSize.setTextColor(resolveThemeColor(com.google.android.material.R.attr.colorPrimary))
        viewSizeBarFill.setBackgroundResource(R.drawable.bg_savings_bar_fill)
    }

    private fun animateSavingsBar(targetFraction: Float) {
        val clamped = targetFraction.coerceIn(0.06f, 1f)
        binding.sizeBarTrack.post {
            val totalWidth = binding.sizeBarTrack.width
            if (totalWidth <= 0) return@post

            barAnimator?.cancel()
            barAnimator = ValueAnimator.ofFloat(currentBarFraction, clamped).apply {
                duration = 260L
                interpolator = DecelerateInterpolator()
                addUpdateListener { anim ->
                    val frac = anim.animatedValue as Float
                    currentBarFraction = frac
                    val params = binding.viewSizeBarFill.layoutParams
                    params.width = (totalWidth * frac).toInt().coerceAtLeast(12)
                    binding.viewSizeBarFill.layoutParams = params
                }
                start()
            }
        }
    }

    private fun updatePredictedSize(quality: Int) {
        val info = viewModel.imageInfo.value ?: return
        val predicted = (info.size * quality / 100L).coerceAtLeast(1L)
        val saved = (info.size - predicted).coerceAtLeast(0L)
        val reduction = ((1f - predicted.toFloat() / info.size) * 100).toInt().coerceIn(0, 99)
        val formattedPredicted = FileUtils.formatSize(predicted)

        with(binding) {
            tvPredictedSize.text = formattedPredicted
            tvReductionBadge.text = "-$reduction%"
            tvReductionBadge.visibility = View.VISIBLE
            tvSavingsDetail.text = getString(R.string.compressor_saves_approx, FileUtils.formatSize(saved))
            tvDockSummary.text = "$formattedPredicted · -$reduction%"
        }
        animateSavingsBar(predicted.toFloat() / info.size.coerceAtLeast(1L))
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        val formattedOrig = FileUtils.formatSize(info.size)
                        val ext = info.name.substringAfterLast('.', "").uppercase()
                        with(binding) {
                            tvFileName.text = info.name
                            tvResolution.text = info.resolution
                            tvOriginalSize.text = formattedOrig
                            tvOriginalLabel.text = getString(R.string.compressor_overlay_original, formattedOrig)
                            if (ext.isNotBlank() && ext.length <= 5) {
                                tvFormatBadge.text = ext
                                tvFormatBadge.visibility = View.VISIBLE
                            } else {
                                tvFormatBadge.visibility = View.GONE
                            }
                        }
                        updatePredictedSize(viewModel.quality.value)
                    }
                }
                launch {
                    viewModel.uiState.collect { handleUiState(it) }
                }
            }
        }
    }

    private fun handleUiState(state: CompressorViewModel.UiState) = with(binding) {
        when (state) {
            is CompressorViewModel.UiState.Idle -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnCompress.isEnabled = true
                btnCompress.alpha = 1f
                tvBtnCompress.text = getString(R.string.btn_compress)
            }

            is CompressorViewModel.UiState.Loading -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = true
                tvProgress.text = getString(R.string.compressing)
                btnCompress.isEnabled = false
                btnCompress.alpha = 0.65f
                tvBtnCompress.text = getString(R.string.compressing)
            }

            is CompressorViewModel.UiState.Progress -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = false
                progressBar.progress = state.percent
                tvProgress.text = getString(R.string.quality_percent, state.percent)
                btnCancel.visibility = View.VISIBLE
                btnCompress.isEnabled = false
                btnCompress.alpha = 0.65f
                tvBtnCompress.text = getString(R.string.compressing)
            }

            is CompressorViewModel.UiState.Success -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnCompress.isEnabled = true
                btnCompress.alpha = 1f
                tvBtnCompress.text = getString(R.string.compress_again)
                showResult(state.result)
                showCompareView(state.result)
            }

            is CompressorViewModel.UiState.Error -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnCompress.isEnabled = true
                btnCompress.alpha = 1f
                tvBtnCompress.text = getString(R.string.btn_compress)
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun showCompareView(result: CompressionResult) = with(binding) {
        imageCompressed.load(result.compressedUri) { crossfade(true) }
        imageCompressed.visibility = View.VISIBLE
        tvCompressedLabel.text = getString(
            R.string.compressor_overlay_compressed,
            FileUtils.formatSize(result.compressedSize)
        )
        tvCompressedLabel.visibility = View.VISIBLE
        viewDivider.visibility = View.VISIBLE
        flDragHandle.visibility = View.VISIBLE
        tvSlideHint.visibility = View.VISIBLE

        containerCompare.post { updateComparePosition(50) }
    }

    private fun showResult(result: CompressionResult) = with(binding) {
        lastCompressedUri = result.compressedUri
        lastResult = result

        TransitionManager.beginDelayedTransition(
            contentContainer,
            AutoTransition().apply { duration = 220L }
        )

        val formattedOrig = FileUtils.formatSize(result.originalSize)
        val formattedComp = FileUtils.formatSize(result.compressedSize)
        val savedBytes = (result.originalSize - result.compressedSize).coerceAtLeast(0L)
        val formattedSaved = FileUtils.formatSize(savedBytes)

        tvOriginalSize.text = formattedOrig
        tvOriginalLabel.text = getString(R.string.compressor_overlay_original, formattedOrig)
        tvPredictedLabel.setText(R.string.compressed_size_label)
        tvDockOutputLabel.setText(R.string.compressor_final_output_label)
        tvPredictedSize.text = formattedComp
        tvPredictedSize.setTextColor(ContextCompat.getColor(requireContext(), R.color.status_green))
        tvReductionBadge.text = "-${result.reductionPercent}%"
        tvReductionBadge.visibility = View.VISIBLE
        tvSavingsDetail.text = getString(R.string.compressor_saved_amount, formattedSaved)
        tvDockSummary.text = "$formattedComp · -${result.reductionPercent}%"
        viewSizeBarFill.setBackgroundResource(R.drawable.bg_savings_bar_fill_success)
        animateSavingsBar(result.compressedSize.toFloat() / result.originalSize.coerceAtLeast(1L))

        tvSavedAmount.text = getString(R.string.compressor_saved_amount, formattedSaved)
        cardResultActions.visibility = View.VISIBLE

        nestedScrollView.smoothScrollTo(0, 0)

        Snackbar.make(root, R.string.compression_success, Snackbar.LENGTH_SHORT)
            .setAction(R.string.btn_share) {
                ShareUtils.shareImage(requireContext(), result.compressedUri)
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
        barAnimator?.cancel()
        barAnimator = null
        fullscreenDialog?.dismiss()
        fullscreenDialog = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val METHOD_PERCENTAGE = 0
        private const val METHOD_TARGET_SIZE = 1
        private const val METHOD_PRESET = 2
        private val HAPTIC_MILESTONES = setOf(25, 50, 75, 90)
    }
}

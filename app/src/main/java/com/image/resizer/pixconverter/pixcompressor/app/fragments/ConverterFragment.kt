package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Dialog
import android.graphics.Color
import android.net.Uri
import android.os.Build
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
import android.view.Window
import android.view.animation.AccelerateDecelerateInterpolator
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.adapters.QueueAdapter
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.DialogProgressBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentConverterBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.HeicWriter
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PhotoInspectorBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolChainBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.ConverterViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ConverterFragment : Fragment() {
    private var _binding: FragmentConverterBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConverterViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }
    private var sourceFormat: String = "IMG"
    private var selectedFormat: String = "JPG"
    private var isMergePdf: Boolean = true
    private var originalWidth: Int = 0
    private var originalHeight: Int = 0
    private var isUpdatingResolution = false
    private var lastHapticMilestone = -1
    private var activeHeroUri: Uri? = null
    private var lastConvertedUri: Uri? = null
    private var lastConvertedFormat: String = "JPG"
    private var lastConvertedSourceFormat: String = "IMG"
    private var lastConvertedSignature: String? = null
    private var pulseAnimator: AnimatorSet? = null
    private var progressDialog: Dialog? = null
    private var dialogBinding: DialogProgressBinding? = null
    private val queueFiles = mutableListOf<QueueFile>()
    private lateinit var queueAdapter: QueueAdapter

    private val pickMultipleMedia = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris -> if (uris.isNotEmpty()) addToQueue(uris) }

    private val pickMediaLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { addToQueue(listOf(it)) } }

    private val pickPdfDocument = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { promptPdfExtractFormat(it) } }

    private val pickAllImageDocuments = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                runCatching {
                    requireContext().contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                }
            }
            addToQueue(uris)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentConverterBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        startEmptyPulseAnimation()
        setupQueue()
        setupFormatTiles()
        setupQualitySlider()
        setupResolutionAccordion()
        setupResolutionInputs()
        setupPdfModeToggle()
        setupClickListeners()
        observeViewModel()

        @Suppress("DEPRECATION")
        arguments?.getParcelable<Uri>("imageUri")?.let { addToQueue(listOf(it)) }
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
        InsetsHelper.applyNavigationBar(binding.bottomActionBar)
        InsetsHelper.applyNavigationBar(binding.nestedScrollView)
    }

    private fun setupToolbar() {
        binding.btnBack.setOnClickListener { findNavController().navigateUp() }
        binding.btnHeaderAdd.setOnClickListener { showAddSourceChooser() }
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

    private fun setupQueue() {
        queueAdapter = QueueAdapter(
            items = queueFiles,
            onRemove = { file ->
                val index = queueFiles.indexOf(file)
                if (index >= 0) {
                    queueFiles.removeAt(index)
                    queueAdapter.notifyItemRemoved(index)
                }
                updateQueueHeader()
                if (queueFiles.isEmpty()) {
                    resetToEmptyState()
                } else if (activeHeroUri == file.uri) {
                    val first = queueFiles.first()
                    showHeroPreview(first.uri, first.name, first.size)
                    viewModel.loadImage(first.uri)
                }
            },
            onItemClick = { file ->
                binding.root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                showHeroPreview(file.uri, file.name, file.size)
                viewModel.loadImage(file.uri)
            }
        )
        binding.rvQueue.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = queueAdapter
            isNestedScrollingEnabled = false
        }
    }

    private fun addToQueue(uris: List<Uri>) {
        val newFiles = uris.map { uri ->
            QueueFile(
                uri = uri,
                name = FileUtils.getFileName(requireContext(), uri),
                size = FileUtils.getFileSize(requireContext(), uri),
                status = QueueFile.Status.READY
            )
        }
        if (queueFiles.isEmpty()) {
            val first = newFiles.first()
            showHeroPreview(first.uri, first.name, first.size)
            viewModel.loadImage(first.uri)
        }
        val insertStart = queueFiles.size
        queueFiles.addAll(newFiles)
        queueAdapter.notifyItemRangeInserted(insertStart, newFiles.size)
        updateQueueHeader()
        showWorkspace()
    }

    private fun updateQueueHeader() = with(binding) {
        val count = queueFiles.size
        val totalBytes = queueFiles.sumOf { it.size }
        val countLabel = resources.getQuantityString(R.plurals.file_count, count, count)
        tvFileCount.text = if (totalBytes > 0L) {
            getString(R.string.batch_queue_summary, count, FileUtils.formatSize(totalBytes))
        } else {
            countLabel
        }
        tvDockSummary.text = "$countLabel → $selectedFormat"
    }

    private fun showWorkspace() = with(binding) {
        TransitionManager.beginDelayedTransition(contentContainer, AutoTransition().apply { duration = 200L })
        btnHeaderAdd.visibility = View.VISIBLE
        cardConversionBanner.visibility = View.VISIBLE
        cardSettings.visibility = View.VISIBLE
        cardResolutionOptions.visibility = View.VISIBLE
        cardQueue.visibility = View.VISIBLE
        bottomActionBar.visibility = View.VISIBLE
        updateConversionBanner(animate = false)
    }

    private fun resetToEmptyState() = with(binding) {
        TransitionManager.beginDelayedTransition(contentContainer, AutoTransition().apply { duration = 200L })
        activeHeroUri = null
        lastConvertedUri = null
        lastConvertedSignature = null
        queueAdapter.activeUri = null
        btnHeaderAdd.visibility = View.GONE
        layoutEmpty.visibility = View.VISIBLE
        layoutHeroPreview.visibility = View.GONE
        cardConversionBanner.visibility = View.GONE
        cardQueue.visibility = View.GONE
        cardSettings.visibility = View.GONE
        cardResolutionOptions.visibility = View.GONE
        cardResultActions.visibility = View.GONE
        bottomActionBar.visibility = View.GONE
    }

    private fun showHeroPreview(uri: Uri, name: String, size: Long) = with(binding) {
        activeHeroUri = uri
        queueAdapter.activeUri = uri
        layoutEmpty.visibility = View.GONE
        layoutHeroPreview.visibility = View.VISIBLE
        imageHeroPreview.load(uri) { crossfade(true) }
        tvHeroFileName.text = name
        tvHeroInfo.text = FileUtils.formatSize(size)
        val ext = name.substringAfterLast('.', "").uppercase()
        if (ext.isNotBlank() && ext.length <= 5) {
            sourceFormat = ext
            updateConversionBanner(animate = false)
        }
    }

    private fun setupFormatTiles() = with(binding) {
        val isHeicApiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        val heicSupported = isHeicApiSupported && HeicWriter.isSupported()
        tileHeic.visibility = if (isHeicApiSupported) View.VISIBLE else View.GONE
        tileHeic.isEnabled = heicSupported
        tileHeic.alpha = if (heicSupported) 1f else 0.4f

        val tiles: List<Triple<View, AppCompatTextView, String>> = listOf(
            Triple(tileJpg, tvTileJpg, AppConstants.FORMAT_JPG),
            Triple(tilePng, tvTilePng, AppConstants.FORMAT_PNG),
            Triple(tileWebp, tvTileWebp, AppConstants.FORMAT_WEBP),
            Triple(tileAvif, tvTileAvif, AppConstants.FORMAT_AVIF),
            Triple(tileHeic, tvTileHeic, AppConstants.FORMAT_HEIC),
            Triple(tileGif, tvTileGif, AppConstants.FORMAT_GIF),
            Triple(tileIco, tvTileIco, AppConstants.FORMAT_ICO),
            Triple(tileSvg, tvTileSvg, AppConstants.FORMAT_SVG),
            Triple(tilePsd, tvTilePsd, AppConstants.FORMAT_PSD),
            Triple(tileTga, tvTileTga, AppConstants.FORMAT_TGA),
            Triple(tileBmp, tvTileBmp, AppConstants.FORMAT_BMP),
            Triple(tileTiff, tvTileTiff, AppConstants.FORMAT_TIFF),
            Triple(tilePdf, tvTilePdf, AppConstants.FORMAT_PDF)
        )

        tiles.forEach { (tile, _, format) ->
            tile.setOnClickListener {
                if (!it.isEnabled) {
                    Snackbar.make(root, R.string.heic_not_supported, Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                selectFormat(format, animate = true)
            }
        }
        selectFormat(selectedFormat, animate = false)
    }

    private fun selectFormat(format: String, animate: Boolean) = with(binding) {
        selectedFormat = format
        viewModel.setTargetFormat(format)

        val primaryColor = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)

        val tiles = listOf(
            Triple(tileJpg, tvTileJpg, AppConstants.FORMAT_JPG),
            Triple(tilePng, tvTilePng, AppConstants.FORMAT_PNG),
            Triple(tileWebp, tvTileWebp, AppConstants.FORMAT_WEBP),
            Triple(tileAvif, tvTileAvif, AppConstants.FORMAT_AVIF),
            Triple(tileHeic, tvTileHeic, AppConstants.FORMAT_HEIC),
            Triple(tileGif, tvTileGif, AppConstants.FORMAT_GIF),
            Triple(tileIco, tvTileIco, AppConstants.FORMAT_ICO),
            Triple(tileSvg, tvTileSvg, AppConstants.FORMAT_SVG),
            Triple(tilePsd, tvTilePsd, AppConstants.FORMAT_PSD),
            Triple(tileTga, tvTileTga, AppConstants.FORMAT_TGA),
            Triple(tileBmp, tvTileBmp, AppConstants.FORMAT_BMP),
            Triple(tileTiff, tvTileTiff, AppConstants.FORMAT_TIFF),
            Triple(tilePdf, tvTilePdf, AppConstants.FORMAT_PDF)
        )

        tiles.forEach { (tile, label, fmt) ->
            val selected = fmt == format
            tile.setBackgroundResource(
                if (selected) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
            )
            label.setTextColor(if (selected) primaryColor else textPrimary)
        }

        if (animate) {
            TransitionManager.beginDelayedTransition(settingsContent, AutoTransition().apply { duration = 180L })
        }
        applyFormatVisibility(format)
        updateConversionBanner(animate)
        updateQueueHeader()
    }

    private fun updateConversionBanner(animate: Boolean) = with(binding) {
        val src = sourceFormat.ifBlank { "IMG" }
        tvConversionFlowBadge.text = "$src  →  $selectedFormat"
        tvBannerSourceFmt.text = src
        tvBannerTargetFmt.text = selectedFormat
        tvBannerFormatTag.text = getString(
            when (selectedFormat) {
                "PNG" -> R.string.converter_tag_png
                "WEBP" -> R.string.converter_tag_webp
                "AVIF" -> R.string.converter_tag_avif
                "PDF" -> R.string.converter_tag_pdf
                "HEIC" -> R.string.converter_tag_heic
                "GIF" -> R.string.converter_tag_gif
                "ICO" -> R.string.converter_tag_ico
                "SVG" -> R.string.converter_tag_svg
                "PSD" -> R.string.converter_tag_psd
                "TGA" -> R.string.converter_tag_tga
                "BMP" -> R.string.converter_tag_bmp
                "TIFF" -> R.string.converter_tag_tiff
                else -> R.string.converter_tag_jpg
            }
        )
        if (animate) {
            flArrowBadge.animate().scaleX(1.14f).scaleY(1.14f).setDuration(110L)
                .withEndAction {
                    flArrowBadge.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                }.start()
        }
    }

    private fun applyFormatVisibility(format: String) = with(binding) {
        val showQuality = format in setOf("JPG", "JPEG", "WEBP", "AVIF", "HEIC", "SVG")
        val showLossless = format in setOf("PNG", "BMP", "TIFF", "GIF", "ICO", "PSD", "TGA")
        val showPdfOptions = format == "PDF"

        rowQuality.visibility = if (showQuality) View.VISIBLE else View.GONE
        rowPngNote.visibility = if (showLossless) View.VISIBLE else View.GONE
        rowPdfOptions.visibility = if (showPdfOptions) View.VISIBLE else View.GONE
        cardResolutionOptions.visibility = if (queueFiles.isNotEmpty() && !showPdfOptions) View.VISIBLE else View.GONE

        if (showPdfOptions) updatePdfModeHint()
    }

    private fun setupPdfModeToggle() = with(binding) {
        btnPdfMerge.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectPdfMode(merge = true)
        }
        btnPdfSeparate.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            selectPdfMode(merge = false)
        }
        selectPdfMode(merge = true)
    }

    private fun selectPdfMode(merge: Boolean) = with(binding) {
        isMergePdf = merge
        val selBg = R.drawable.bg_preset_card_selected
        val unselBg = R.drawable.bg_preset_card_unselected
        val selCol = requireContext().getColor(R.color.brand_primary_500)
        val unselCol = requireContext().getColor(R.color.on_surface_variant)

        btnPdfMerge.setBackgroundResource(if (merge) selBg else unselBg)
        btnPdfSeparate.setBackgroundResource(if (!merge) selBg else unselBg)
        iconPdfMerge.setColorFilter(if (merge) selCol else unselCol)
        labelPdfMerge.setTextColor(if (merge) selCol else unselCol)
        labelPdfMerge.typeface = if (merge) android.graphics.Typeface.DEFAULT_BOLD
        else android.graphics.Typeface.DEFAULT
        iconPdfSeparate.setColorFilter(if (!merge) selCol else unselCol)
        labelPdfSeparate.setTextColor(if (!merge) selCol else unselCol)
        labelPdfSeparate.typeface = if (!merge) android.graphics.Typeface.DEFAULT_BOLD
        else android.graphics.Typeface.DEFAULT
        updatePdfModeHint()
    }

    private fun updatePdfModeHint() = with(binding) {
        tvPdfModeHint.text = if (isMergePdf)
            getString(R.string.pdf_merge_selected_hint)
        else
            getString(R.string.pdf_separate_selected_hint)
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
            }
        }
    }

    private fun qualityLabelFor(quality: Int): String = when {
        quality >= 85 -> getString(R.string.quality_tag_high)
        quality >= 60 -> getString(R.string.quality_tag_balanced)
        quality >= 35 -> getString(R.string.quality_tag_compact)
        else -> getString(R.string.quality_tag_ultra_small)
    }

    private fun setupResolutionAccordion() = with(binding) {
        rowResolutionHeader.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val expand = !layoutResolutionBody.isVisible
            TransitionManager.beginDelayedTransition(
                contentContainer,
                AutoTransition().apply { duration = 200L }
            )
            layoutResolutionBody.isVisible = expand
            ivResolutionChevron.animate()
                .rotation(if (expand) 180f else 0f)
                .setDuration(200L)
                .start()
        }
    }

    private fun updateResolutionSummaryBadge() = with(binding) {
        val w = etWidth.text?.toString()?.toIntOrNull()
        val h = etHeight.text?.toString()?.toIntOrNull()
        val changed = (w != null && w > 0 && w != originalWidth) || (h != null && h > 0 && h != originalHeight)
        tvResolutionSummary.text = if (changed && w != null && h != null) {
            "$w × $h"
        } else {
            getString(R.string.converter_resize_original_badge)
        }
    }

    private fun setupResolutionInputs() = with(binding) {
        etWidth.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingResolution) return
                val w = s?.toString()?.toIntOrNull()
                if (w != null && cbMaintainAspect.isChecked && originalWidth > 0 && originalHeight > 0) {
                    isUpdatingResolution = true
                    etHeight.setText((w * originalHeight / originalWidth.toFloat()).toInt().coerceAtLeast(1).toString())
                    isUpdatingResolution = false
                }
                updateResolutionSummaryBadge()
            }
        })
        etHeight.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingResolution) return
                val h = s?.toString()?.toIntOrNull()
                if (h != null && cbMaintainAspect.isChecked && originalWidth > 0 && originalHeight > 0) {
                    isUpdatingResolution = true
                    etWidth.setText((h * originalWidth / originalHeight.toFloat()).toInt().coerceAtLeast(1).toString())
                    isUpdatingResolution = false
                }
                updateResolutionSummaryBadge()
            }
        })
        btnSwapResolution.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            val w = etWidth.text?.toString().orEmpty()
            val h = etHeight.text?.toString().orEmpty()
            isUpdatingResolution = true
            etWidth.setText(h)
            etHeight.setText(w)
            isUpdatingResolution = false
            updateResolutionSummaryBadge()
        }
        tvResetResolution.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            if (originalWidth > 0 && originalHeight > 0) {
                isUpdatingResolution = true
                etWidth.setText(originalWidth.toString())
                etHeight.setText(originalHeight.toString())
                isUpdatingResolution = false
                updateResolutionSummaryBadge()
            }
        }
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImages() }
        btnPickEmpty.setOnClickListener { pickImages() }
        btnBrowseAllFiles.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            pickAnyImageFiles()
        }
        val openPdfPicker = View.OnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            pickPdfDocument.launch(arrayOf(AppConstants.MIME_PDF))
        }
        cardPdfToImages.setOnClickListener(openPdfPicker)
        btnPickPdf.setOnClickListener(openPdfPicker)
        tvAddMore.setOnClickListener { showAddSourceChooser() }
        tvClearQueue.setOnClickListener {
            val size = queueFiles.size
            if (size > 0) {
                queueFiles.clear()
                queueAdapter.notifyItemRangeRemoved(0, size)
                resetToEmptyState()
            }
        }
        imageHeroPreview.setOnClickListener {
            activeHeroUri?.let { uri ->
                com.image.resizer.pixconverter.pixcompressor.app.utils.FullscreenImageDialog.show(
                    requireContext(), uri
                )
            }
        }
        btnViewResult.setOnClickListener {
            lastConvertedUri?.let { uri ->
                if (lastConvertedFormat.equals(AppConstants.FORMAT_PDF, true)) {
                    ShareUtils.openWith(requireContext(), uri, AppConstants.MIME_PDF)
                } else {
                    com.image.resizer.pixconverter.pixcompressor.app.utils.FullscreenImageDialog.show(
                        requireContext(), uri
                    )
                }
            }
        }
        btnShareResult.setOnClickListener {
            lastConvertedUri?.let { uri ->
                val mime = AppConstants.formatToMimeType(lastConvertedFormat)
                ShareUtils.shareImage(requireContext(), uri, mime)
            }
        }
        btnNextTool.setOnClickListener {
            lastConvertedUri?.let { uri ->
                ToolChainBottomSheet.show(this@ConverterFragment, uri, R.id.converterFragment)
            }
        }
        btnConvert.setOnClickListener {
            if (queueFiles.isEmpty()) return@setOnClickListener
            it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)

            val inputW = etWidth.text?.toString()?.toIntOrNull()
            val inputH = etHeight.text?.toString()?.toIntOrNull()
            val customChanged = (inputW != null && inputW > 0 && inputW != originalWidth) ||
                (inputH != null && inputH > 0 && inputH != originalHeight)

            // 1. Check if this exact conversion was already completed
            val sig = currentConversionSignature()
            if (lastConvertedSignature != null && lastConvertedSignature == sig && lastConvertedUri != null) {
                val alreadyMsg = getString(
                    R.string.converter_already_converted,
                    lastConvertedSourceFormat,
                    selectedFormat
                )
                Snackbar.make(binding.root, alreadyMsg, Snackbar.LENGTH_LONG)
                    .setAction(R.string.btn_view_result) {
                        binding.btnViewResult.performClick()
                    }
                    .show()
                return@setOnClickListener
            }

            // 2. Check if all queued files are ALREADY in the chosen target format (and no resize requested)
            val normTarget = normalizeFormat(selectedFormat)
            val allSameFormat = !customChanged && queueFiles.all { qf ->
                val ext = qf.name.substringAfterLast('.', "").ifBlank { sourceFormat }
                normalizeFormat(ext) == normTarget
            }
            if (allSameFormat) {
                Snackbar.make(
                    binding.root,
                    getString(R.string.converter_already_same_format, selectedFormat),
                    Snackbar.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }

            cardResultActions.visibility = View.GONE
            lastConvertedUri = null
            queueFiles.forEachIndexed { i, f ->
                f.status = QueueFile.Status.READY
                queueAdapter.notifyItemChanged(i)
            }
            if (selectedFormat == "PDF" && queueFiles.size > 1 && isMergePdf) {
                viewModel.convertBatchToPdf(queueFiles.map { it.uri })
            } else {
                viewModel.convertBatch(
                    uris = queueFiles.map { it.uri },
                    targetWidth = if (customChanged) inputW else null,
                    targetHeight = if (customChanged) inputH else null
                )
            }
        }
    }

    private fun pickImages() {
        try {
            pickMultipleMedia.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: Exception) {
            pickMediaLegacy.launch(AppConstants.MIME_IMAGE)
        }
    }

    private fun pickAnyImageFiles() {
        runCatching {
            pickAllImageDocuments.launch(
                arrayOf(
                    "image/*",
                    "application/octet-stream",
                    "*/*"
                )
            )
        }.onFailure {
            pickMediaLegacy.launch("*/*")
        }
    }

    private fun showAddSourceChooser() {
        val items = arrayOf(
            getString(R.string.picker_source_gallery),
            getString(R.string.picker_source_files)
        )
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.picker_source_title)
            .setItems(items) { _, which ->
                if (which == 0) pickImages() else pickAnyImageFiles()
            }
            .show()
    }

    private fun promptPdfExtractFormat(pdfUri: Uri) {
        val options = arrayOf("JPG (Compact HD)", "PNG (Lossless)", "WEBP (Modern Small)")
        val formats = arrayOf(AppConstants.FORMAT_JPG, AppConstants.FORMAT_PNG, AppConstants.FORMAT_WEBP)
        com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.converter_pdf_extract_format_title)
            .setItems(options) { _, which ->
                val fmt = formats[which]
                showProgressDialog(message = getString(R.string.converter_pdf_extracting), progress = 0)
                viewModel.convertPdfToImages(pdfUri, fmt)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun setConvertButtonState(enabled: Boolean, label: String) = with(binding) {
        btnConvert.isEnabled = enabled
        btnConvert.alpha = if (enabled) 1f else 0.65f
        tvBtnConvert.text = label
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        sourceFormat = info.format.uppercase().ifBlank { "IMG" }
                        val parts = info.resolution.split("×", "x", " × ")
                            .mapNotNull { it.trim().toIntOrNull() }
                        if (parts.size >= 2) {
                            originalWidth = parts[0]
                            originalHeight = parts[1]
                            isUpdatingResolution = true
                            binding.etWidth.setText(originalWidth.toString())
                            binding.etHeight.setText(originalHeight.toString())
                            isUpdatingResolution = false
                            updateResolutionSummaryBadge()
                        }
                        binding.tvHeroInfo.text = buildString {
                            append(info.resolution); append(" · ")
                            append(FileUtils.formatSize(info.size)); append(" · ")
                            append(sourceFormat)
                        }
                        updateConversionBanner(animate = false)
                    }
                }
                launch {
                    viewModel.uiState.collect { state ->
                        when (state) {
                            is ConverterViewModel.UiState.Idle -> {
                                dismissProgressDialog()
                                setConvertButtonState(true, getString(R.string.btn_convert))
                            }
                            is ConverterViewModel.UiState.Loading -> {
                                showProgressDialog(message = getString(R.string.converting), progress = -1)
                                setConvertButtonState(false, getString(R.string.converting))
                            }
                            is ConverterViewModel.UiState.Progress -> {
                                val done = queueFiles.count { it.status == QueueFile.Status.DONE }
                                val label = if (queueFiles.size > 1) "$done / ${queueFiles.size}" else ""
                                showProgressDialog(
                                    message = getString(R.string.converting),
                                    progress = state.percent,
                                    label = label
                                )
                                setConvertButtonState(false, getString(R.string.converting))
                            }
                            is ConverterViewModel.UiState.PdfSuccess -> {
                                dismissProgressDialog()
                                setConvertButtonState(true, getString(R.string.btn_convert))
                                val count = state.uris.size
                                val sb = Snackbar.make(
                                    binding.root,
                                    getString(R.string.converter_pdf_extracted_success, count),
                                    Snackbar.LENGTH_LONG
                                )
                                if (count > 0) {
                                    sb.setAction(R.string.converter_share_all_pages) {
                                        if (count == 1) {
                                            ShareUtils.shareImage(requireContext(), state.uris.first())
                                        } else {
                                            ShareUtils.shareImages(requireContext(), ArrayList(state.uris))
                                        }
                                    }
                                }
                                sb.show()
                                viewModel.resetState()
                            }
                            is ConverterViewModel.UiState.Error -> {
                                dismissProgressDialog()
                                setConvertButtonState(true, getString(R.string.btn_convert))
                                Snackbar.make(binding.root, state.message, Snackbar.LENGTH_LONG).show()
                                viewModel.resetState()
                            }
                            else -> {}
                        }
                    }
                }
                launch {
                    viewModel.batchEvents.collect { event ->
                        when (event) {
                            is ConverterViewModel.BatchEvent.FileSuccess -> {
                                lastConvertedUri = event.result.convertedUri
                                lastConvertedFormat = normalizeFormat(event.result.convertedFormat)
                                lastConvertedSourceFormat = normalizeFormat(
                                    event.result.originalFormat.ifBlank { sourceFormat }
                                )
                                queueFiles.getOrNull(event.index)?.let { f ->
                                    f.status = QueueFile.Status.DONE
                                    queueAdapter.notifyItemChanged(event.index)
                                }
                                val done = queueFiles.count { it.status == QueueFile.Status.DONE }
                                val total = queueFiles.size
                                showProgressDialog(
                                    message = getString(R.string.converting),
                                    progress = (done * 100 / total.coerceAtLeast(1)),
                                    label = "$done / $total"
                                )
                            }
                            is ConverterViewModel.BatchEvent.FileError -> {
                                queueFiles.getOrNull(event.index)?.let { f ->
                                    f.status = QueueFile.Status.ERROR
                                    queueAdapter.notifyItemChanged(event.index)
                                }
                            }
                            is ConverterViewModel.BatchEvent.BatchComplete -> {
                                dismissProgressDialog()
                                setConvertButtonState(true, getString(R.string.btn_convert))
                                val srcFmt = lastConvertedSourceFormat.ifBlank { normalizeFormat(sourceFormat) }
                                if (event.doneCount > 0 && lastConvertedUri != null) {
                                    if (event.errorCount == 0) {
                                        lastConvertedSignature = currentConversionSignature()
                                    }
                                    val sizeText = FileUtils.formatSize(
                                        FileUtils.getFileSize(requireContext(), lastConvertedUri!!)
                                    )
                                    binding.tvResultTitle.text = if (event.doneCount == 1) {
                                        getString(R.string.converter_result_title_format, srcFmt, selectedFormat)
                                    } else {
                                        getString(R.string.converter_success_multi, event.doneCount, selectedFormat)
                                    }
                                    binding.tvResultDetail.text = if (event.doneCount == 1) {
                                        "Saved as $selectedFormat · $sizeText"
                                    } else {
                                        "${event.doneCount} files saved as $selectedFormat"
                                    }
                                    val chainable = lastConvertedFormat in setOf(
                                        "JPG", "JPEG", "PNG", "WEBP", "AVIF", "HEIC", "GIF", "BMP", "TIFF"
                                    )
                                    binding.btnNextTool.visibility =
                                        if (chainable) View.VISIBLE else View.GONE
                                    binding.cardResultActions.visibility = View.VISIBLE
                                    binding.nestedScrollView.smoothScrollTo(0, 0)
                                }
                                val msg = when {
                                    event.errorCount == 0 && event.doneCount == 1 ->
                                        getString(R.string.converter_success_single, srcFmt, selectedFormat)
                                    event.errorCount == 0 ->
                                        getString(R.string.converter_success_multi, event.doneCount, selectedFormat)
                                    event.doneCount == 0 -> getString(R.string.conversion_all_failed)
                                    else -> getString(
                                        R.string.conversion_partial,
                                        event.doneCount,
                                        event.errorCount
                                    )
                                }
                                Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).show()
                            }
                            is ConverterViewModel.BatchEvent.PdfMergeComplete -> {
                                dismissProgressDialog()
                                setConvertButtonState(true, getString(R.string.btn_convert))
                                lastConvertedUri = event.pdfUri
                                lastConvertedFormat = AppConstants.FORMAT_PDF
                                lastConvertedSourceFormat = normalizeFormat(sourceFormat)
                                lastConvertedSignature = currentConversionSignature()
                                binding.tvResultTitle.text =
                                    getString(R.string.converter_result_title_format, lastConvertedSourceFormat, "PDF")
                                binding.tvResultDetail.text =
                                    getString(R.string.pdf_merge_success, queueFiles.size)
                                binding.btnNextTool.visibility = View.GONE
                                binding.cardResultActions.visibility = View.VISIBLE
                                binding.nestedScrollView.smoothScrollTo(0, 0)
                                queueFiles.forEachIndexed { i, f ->
                                    f.status = QueueFile.Status.DONE
                                    queueAdapter.notifyItemChanged(i)
                                }
                                Snackbar.make(
                                    binding.root,
                                    getString(R.string.pdf_merge_success, queueFiles.size),
                                    Snackbar.LENGTH_LONG
                                ).setAction(R.string.btn_share) {
                                    ShareUtils.shareImage(
                                        requireContext(),
                                        event.pdfUri,
                                        AppConstants.MIME_PDF
                                    )
                                }.show()
                            }
                            is ConverterViewModel.BatchEvent.BatchCancelled -> {
                                dismissProgressDialog()
                                setConvertButtonState(true, getString(R.string.btn_convert))
                                queueFiles.forEachIndexed { i, f ->
                                    if (f.status == QueueFile.Status.CURRENT) {
                                        f.status = QueueFile.Status.READY
                                        queueAdapter.notifyItemChanged(i)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun showProgressDialog(message: String? = null, progress: Int = -1, label: String? = null) {
        if (!isAdded) return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
            val db = dialogBinding ?: DialogProgressBinding.inflate(layoutInflater).also { inf ->
                dialogBinding = inf
                inf.btnDialogCancel.visibility = View.VISIBLE
                inf.btnDialogCancel.setOnClickListener { viewModel.cancel() }
                progressDialog = Dialog(requireContext()).apply {
                    requestWindowFeature(Window.FEATURE_NO_TITLE)
                    setContentView(inf.root)
                    setCancelable(false)
                    window?.apply {
                        setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
                        setLayout(
                            (resources.displayMetrics.widthPixels * 0.85).toInt(),
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                }
            }
            if (!message.isNullOrBlank()) db.tvProgressMessage.text = message
            if (!label.isNullOrBlank()) {
                db.tvProgressLabel.text = label
                db.tvProgressLabel.visibility = View.VISIBLE
            } else {
                db.tvProgressLabel.visibility = View.GONE
            }
            if (progress in 0..100) {
                db.tvProgressPercent.text = getString(R.string.quality_percent, progress)
                db.tvProgressPercent.visibility = View.VISIBLE
            } else {
                db.tvProgressPercent.visibility = View.GONE
            }
            if (progress < 0) {
                if (!db.dialogProgressBar.isIndeterminate) db.dialogProgressBar.isIndeterminate = true
            } else {
                if (db.dialogProgressBar.isIndeterminate) db.dialogProgressBar.isIndeterminate = false
                db.dialogProgressBar.setProgressCompat(progress.coerceIn(0, 100), true)
            }
            if (progressDialog?.isShowing != true) progressDialog?.show()
        }
    }

    private fun dismissProgressDialog() {
        if (!isAdded) return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
            progressDialog?.dismiss()
            progressDialog = null
            dialogBinding = null
        }
    }

    private fun normalizeFormat(raw: String): String {
        val up = raw.trim().uppercase()
        return when (up) {
            "JPEG" -> "JPG"
            "TIF" -> "TIFF"
            "HEIF" -> "HEIC"
            "" -> "IMG"
            else -> up
        }
    }

    private fun currentConversionSignature(): String {
        val urisKey = queueFiles.joinToString(",") { it.uri.toString() }
        val w = binding.etWidth.text?.toString().orEmpty()
        val h = binding.etHeight.text?.toString().orEmpty()
        val pdfMode = if (selectedFormat == "PDF") isMergePdf.toString() else ""
        return "$urisKey|$selectedFormat|${viewModel.quality.value}|$w|$h|$pdfMode"
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val typedValue = TypedValue()
        requireContext().theme.resolveAttribute(attrRes, typedValue, true)
        return typedValue.data
    }

    override fun onDestroyView() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        progressDialog?.dismiss()
        progressDialog = null
        dialogBinding = null
        binding.rvQueue.adapter = null
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private val HAPTIC_MILESTONES = setOf(25, 50, 75, 90)
    }
}

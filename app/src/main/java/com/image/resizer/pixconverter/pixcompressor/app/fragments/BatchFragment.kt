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
import androidx.core.graphics.drawable.toDrawable
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.adapters.BatchImageAdapter
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.DialogProgressBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentBatchBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.FullscreenImageDialog
import com.image.resizer.pixconverter.pixcompressor.app.utils.HeicWriter
import com.image.resizer.pixconverter.pixcompressor.app.utils.PhotoInspectorBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.BatchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BatchFragment : BaseFragment() {
    private var _binding: FragmentBatchBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BatchViewModel by viewModels()
    private val queueFiles = mutableListOf<QueueFile>()
    private var lastOutputUris: List<Uri> = emptyList()
    private var lastOutputIsMergedPdf: Boolean = false
    private var lastRunSignature: String? = null
    private lateinit var adapter: BatchImageAdapter
    private var pulseAnimator: AnimatorSet? = null
    private var progressDialog: Dialog? = null
    private var dialogBinding: DialogProgressBinding? = null

    private val pickMultiple = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris -> if (uris.isNotEmpty()) addToQueue(uris) }

    private val pickLegacy = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris -> if (uris.isNotEmpty()) addToQueue(uris) }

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
        _binding = FragmentBatchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyWindowInsets()
        setupToolbar()
        startEmptyPulseAnimation()
        setupQueue()
        setupOperationTabs()
        setupCompressSettings()
        setupConvertSettings()
        setupResizeSettings()
        setupRotateSettings()
        setupAspectSettings()
        setupSharedExportOptions()
        setupClickListeners()
        observeViewModel()

        val incomingUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arguments?.getParcelableArrayList("imageUris", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            arguments?.getParcelableArrayList("imageUris")
        }
        incomingUris?.let { addToQueue(it) }
    }

    private fun applyWindowInsets() {
        binding.appBarLayout.applyStatusBarInsets()
        binding.layoutBottom.applyNavBarInsets()
        binding.nestedScrollView.applyNavBarInsets()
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
        adapter = BatchImageAdapter(
            items = queueFiles,
            onRemove = { file ->
                val idx = queueFiles.indexOf(file)
                if (idx >= 0) {
                    queueFiles.removeAt(idx)
                    adapter.notifyItemRemoved(idx)
                }
                lastRunSignature = null
                updateBatchTelemetry(animateArrow = false)
                if (queueFiles.isEmpty()) showEmptyState()
            },
            onInspect = { file ->
                if (file.status == QueueFile.Status.DONE && file.outputUri != null) {
                    FullscreenImageDialog.show(requireContext(), file.outputUri!!)
                } else {
                    PhotoInspectorBottomSheet.show(this@BatchFragment, file.uri)
                }
            }
        )
        binding.recyclerImages.apply {
            layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
            adapter = this@BatchFragment.adapter
        }
    }

    private fun addToQueue(uris: List<Uri>) {
        val existingSet = queueFiles.mapTo(HashSet()) { it.uri }
        val uniqueUris = uris.filter { existingSet.add(it) }
        val skipped = uris.size - uniqueUris.size

        if (uniqueUris.isNotEmpty()) {
            val newItems = uniqueUris.map { uri ->
                QueueFile(
                    uri = uri,
                    name = FileUtils.getFileName(requireContext(), uri),
                    size = FileUtils.getFileSize(requireContext(), uri),
                    status = QueueFile.Status.READY
                )
            }
            val start = queueFiles.size
            queueFiles.addAll(newItems)
            adapter.notifyItemRangeInserted(start, newItems.size)
            lastRunSignature = null
            showContentState()
            updateBatchTelemetry(animateArrow = false)
        }
        if (skipped > 0) {
            Snackbar.make(
                binding.root,
                getString(R.string.batch_duplicate_skipped, skipped),
                Snackbar.LENGTH_SHORT
            ).show()
        }
    }

    private fun showEmptyState() {
        with(binding) {
            TransitionManager.beginDelayedTransition(contentContainer, AutoTransition().apply { duration = 200L })
            btnHeaderAdd.visibility = View.GONE
            layoutEmpty.visibility = View.VISIBLE
            cardBatchBanner.visibility = View.GONE
            cardBatchComplete.visibility = View.GONE
            cardQueue.visibility = View.GONE
            cardOperation.visibility = View.GONE
            cardSettings.visibility = View.GONE
            layoutBottom.visibility = View.GONE
        }
    }

    private fun showContentState() {
        with(binding) {
            TransitionManager.beginDelayedTransition(contentContainer, AutoTransition().apply { duration = 200L })
            btnHeaderAdd.visibility = View.VISIBLE
            layoutEmpty.visibility = View.GONE
            cardBatchBanner.visibility = View.VISIBLE
            cardQueue.visibility = View.VISIBLE
            cardOperation.visibility = View.VISIBLE
            cardSettings.visibility = View.VISIBLE
            layoutBottom.visibility = View.VISIBLE
        }
    }

    private fun setupOperationTabs() {
        with(binding) {
            tabCompress.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOperation(BatchViewModel.OP_COMPRESS) }
            tabConvert.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOperation(BatchViewModel.OP_CONVERT) }
            tabResize.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOperation(BatchViewModel.OP_RESIZE) }
            tabRotate.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOperation(BatchViewModel.OP_ROTATE) }
            tabAspect.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectOperation(BatchViewModel.OP_ASPECT) }
            selectOperation(BatchViewModel.OP_COMPRESS)
        }
    }

    private fun selectOperation(op: Int) {
        with(binding) {
            viewModel.setOperation(op)

            val selBg = R.drawable.bg_preset_card_selected
            val unselBg = R.drawable.bg_preset_card_unselected
            val selCol = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val unselCol = resolveThemeColor(R.attr.colorTextSecondary)

            listOf(
                Triple(tabCompress, iconCompress, labelCompress),
                Triple(tabConvert, iconConvert, labelConvert),
                Triple(tabResize, iconResize, labelResize),
                Triple(tabRotate, iconRotate, labelRotate),
                Triple(tabAspect, iconAspect, labelAspect)
            ).forEachIndexed { index, (tab, icon, label) ->
                val sel = index == op
                tab.setBackgroundResource(if (sel) selBg else unselBg)
                icon.setColorFilter(if (sel) selCol else unselCol)
                label.setTextColor(if (sel) selCol else unselCol)
                label.typeface = if (sel) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            }

            TransitionManager.beginDelayedTransition(settingsContent, AutoTransition().apply { duration = 180L })
            panelCompress.visibility = if (op == BatchViewModel.OP_COMPRESS) View.VISIBLE else View.GONE
            panelConvert.visibility = if (op == BatchViewModel.OP_CONVERT) View.VISIBLE else View.GONE
            panelResize.visibility = if (op == BatchViewModel.OP_RESIZE) View.VISIBLE else View.GONE
            panelRotate.visibility = if (op == BatchViewModel.OP_ROTATE) View.VISIBLE else View.GONE
            panelAspect.visibility = if (op == BatchViewModel.OP_ASPECT) View.VISIBLE else View.GONE

            val showSharedExport = op in setOf(BatchViewModel.OP_RESIZE, BatchViewModel.OP_ROTATE, BatchViewModel.OP_ASPECT)
            layoutSharedExportOptions.visibility = if (showSharedExport) View.VISIBLE else View.GONE

            tvBtnStart.text = getString(
                when (op) {
                    BatchViewModel.OP_COMPRESS -> R.string.btn_compress_all
                    BatchViewModel.OP_CONVERT -> R.string.btn_convert_all
                    BatchViewModel.OP_RESIZE -> R.string.btn_resize_all
                    BatchViewModel.OP_ROTATE -> R.string.btn_rotate_all
                    BatchViewModel.OP_ASPECT -> R.string.btn_aspect_all
                    else -> R.string.btn_start
                }
            )
            updateBatchTelemetry(animateArrow = true)
        }
    }

    private fun setupCompressSettings() {
        with(binding) {
            fun setCompressSubMode(useTargetKb: Boolean) {
                viewModel.setUseTargetKb(useTargetKb)
                val inactive = resolveThemeColor(R.attr.colorTextSecondary)
                if (!useTargetKb) {
                    tabCompressQuality.setBackgroundResource(R.drawable.bg_segment_active_pill)
                    tabCompressQuality.setTextColor(Color.WHITE)
                    tabCompressTargetKb.background = null
                    tabCompressTargetKb.setTextColor(inactive)
                    subCompressQuality.visibility = View.VISIBLE
                    subCompressTargetKb.visibility = View.GONE
                } else {
                    tabCompressTargetKb.setBackgroundResource(R.drawable.bg_segment_active_pill)
                    tabCompressTargetKb.setTextColor(Color.WHITE)
                    tabCompressQuality.background = null
                    tabCompressQuality.setTextColor(inactive)
                    subCompressQuality.visibility = View.GONE
                    subCompressTargetKb.visibility = View.VISIBLE
                }
                updateBatchTelemetry(animateArrow = false)
            }

            tabCompressQuality.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setCompressSubMode(false) }
            tabCompressTargetKb.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setCompressSubMode(true) }
            setCompressSubMode(false)

            tvQualityValue.text = getString(R.string.quality_percent, sliderQuality.value.toInt())
            sliderQuality.addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                val q = value.toInt()
                viewModel.setCompressQuality(q)
                tvQualityValue.text = getString(R.string.quality_percent, q)
                updateBatchTelemetry(animateArrow = false)
            }

            val kbTiles = listOf(kbChip100 to 100, kbChip300 to 300, kbChip500 to 500, kbChip1Mb to 1024)
            val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
            kbTiles.forEach { (tile, kb) ->
                tile.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    etBatchTargetKb.setText(kb.toString())
                    viewModel.setTargetKb(kb)
                    kbTiles.forEach { (other, _) ->
                        val sel = other === tile
                        other.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                        other.setTextColor(if (sel) primary else textPrimary)
                    }
                    updateBatchTelemetry(animateArrow = false)
                }
            }
            etBatchTargetKb.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val kb = s?.toString()?.toIntOrNull()
                    if (kb != null && kb >= 10) {
                        viewModel.setTargetKb(kb)
                        updateBatchTelemetry(animateArrow = false)
                    }
                }
            })

            switchKeepMetadata.setOnCheckedChangeListener { _, checked -> viewModel.setKeepMetadata(checked) }
            switchKeepFormat.setOnCheckedChangeListener { _, checked -> viewModel.setKeepOriginalFormat(checked) }
        }
    }

    private fun setupConvertSettings() {
        with(binding) {
            val heicSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && HeicWriter.isSupported()
            tileFmtHeic.visibility = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) View.VISIBLE else View.GONE
            tileFmtHeic.isEnabled = heicSupported
            tileFmtHeic.alpha = if (heicSupported) 1f else 0.4f

            val formatTiles = listOf(
                tileFmtJpg to "JPG",
                tileFmtPng to "PNG",
                tileFmtWebp to "WEBP",
                tileFmtAvif to "AVIF",
                tileFmtHeic to "HEIC",
                tileFmtGif to "GIF",
                tileFmtIco to "ICO",
                tileFmtSvg to "SVG",
                tileFmtPsd to "PSD",
                tileFmtTga to "TGA",
                tileFmtBmp to "BMP",
                tileFmtTiff to "TIFF",
                tileFmtPdf to "PDF"
            )
            val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)

            fun selectFormat(fmt: String) {
                viewModel.setTargetFormat(fmt)
                formatTiles.forEach { (tile, f) ->
                    val sel = f == fmt
                    tile.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                    tile.setTextColor(if (sel) primary else textPrimary)
                }
                val showQuality = fmt in setOf("JPG", "WEBP", "AVIF", "HEIC", "SVG")
                val showLossless = fmt in setOf("PNG", "BMP", "TIFF", "GIF", "ICO", "PSD", "TGA")
                rowConvertQuality.visibility = if (showQuality) View.VISIBLE else View.GONE
                rowConvertLosslessNote.visibility = if (showLossless) View.VISIBLE else View.GONE
                updatePdfMergeVisibility()
                updateBatchTelemetry(animateArrow = false)
            }

            formatTiles.forEach { (tile, fmt) ->
                tile.setOnClickListener {
                    if (!it.isEnabled) {
                        Snackbar.make(root, R.string.heic_not_supported, Snackbar.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    selectFormat(fmt)
                }
            }
            selectFormat(viewModel.targetFormat.value)

            viewModel.setMergePdf(switchMergePdf.isChecked)
            switchMergePdf.setOnCheckedChangeListener { _, checked ->
                viewModel.setMergePdf(checked)
                updateBatchTelemetry(animateArrow = false)
            }

            tvConvertQualityValue.text = getString(R.string.quality_percent, sliderConvertQuality.value.toInt())
            sliderConvertQuality.addOnChangeListener { _, value, fromUser ->
                if (!fromUser) return@addOnChangeListener
                val q = value.toInt()
                viewModel.setConvertQuality(q)
                tvConvertQualityValue.text = getString(R.string.quality_percent, q)
            }
        }
    }

    private fun setupResizeSettings() {
        with(binding) {
            val inactive = resolveThemeColor(R.attr.colorTextSecondary)
            val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)

            fun setResizeSubMode(mode: Int) {
                viewModel.setResizeSubMode(mode)
                listOf(
                    tabResizePercent to BatchViewModel.RESIZE_MODE_PERCENT,
                    tabResizeMaxEdge to BatchViewModel.RESIZE_MODE_MAX_EDGE,
                    tabResizeExact to BatchViewModel.RESIZE_MODE_EXACT
                ).forEach { (tab, m) ->
                    val sel = m == mode
                    if (sel) tab.setBackgroundResource(R.drawable.bg_segment_active_pill) else tab.background = null
                    tab.setTextColor(if (sel) Color.WHITE else inactive)
                }
                subResizePercent.visibility = if (mode == BatchViewModel.RESIZE_MODE_PERCENT) View.VISIBLE else View.GONE
                subResizeMaxEdge.visibility = if (mode == BatchViewModel.RESIZE_MODE_MAX_EDGE) View.VISIBLE else View.GONE
                subResizeExact.visibility = if (mode == BatchViewModel.RESIZE_MODE_EXACT) View.VISIBLE else View.GONE
                updateBatchTelemetry(animateArrow = false)
            }

            tabResizePercent.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setResizeSubMode(BatchViewModel.RESIZE_MODE_PERCENT) }
            tabResizeMaxEdge.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setResizeSubMode(BatchViewModel.RESIZE_MODE_MAX_EDGE) }
            tabResizeExact.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); setResizeSubMode(BatchViewModel.RESIZE_MODE_EXACT) }
            setResizeSubMode(BatchViewModel.RESIZE_MODE_PERCENT)

            val pctTiles = listOf(tilePct25 to 25, tilePct50 to 50, tilePct75 to 75, tilePct150 to 150)
            fun highlightPct(p: Int) {
                pctTiles.forEach { (tile, v) ->
                    val sel = v == p
                    tile.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                    tile.setTextColor(if (sel) primary else textPrimary)
                }
            }

            tvResizeValue.text = getString(R.string.quality_percent, sliderResize.value.toInt())
            sliderResize.addOnChangeListener { _, value, _ ->
                val p = value.toInt()
                viewModel.setResizePercent(p)
                tvResizeValue.text = getString(R.string.quality_percent, p)
                highlightPct(p)
                updateBatchTelemetry(animateArrow = false)
            }
            pctTiles.forEach { (tile, p) ->
                tile.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    sliderResize.value = p.toFloat()
                }
            }

            val edgeTiles = listOf(edgeTile720 to 720, edgeTile1080 to 1080, edgeTile1920 to 1920, edgeTile2560 to 2560)
            edgeTiles.forEach { (tile, px) ->
                tile.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    viewModel.setResizeMaxEdge(px)
                    edgeTiles.forEach { (other, _) ->
                        val sel = other === tile
                        other.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                        other.setTextColor(if (sel) primary else textPrimary)
                    }
                    updateBatchTelemetry(animateArrow = false)
                }
            }

            val exactWatcher = object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val w = etBatchExactW.text?.toString()?.toIntOrNull()
                    val h = etBatchExactH.text?.toString()?.toIntOrNull()
                    if (w != null && h != null && w >= 16 && h >= 16) {
                        viewModel.setResizeExactDims(w, h)
                        updateBatchTelemetry(animateArrow = false)
                    }
                }
            }
            etBatchExactW.addTextChangedListener(exactWatcher)
            etBatchExactH.addTextChangedListener(exactWatcher)

            val fitBtns = listOf(
                btnExactFitCrop to BatchViewModel.FIT_CROP_FILL,
                btnExactFitWhite to BatchViewModel.FIT_PAD_WHITE,
                btnExactFitBlack to BatchViewModel.FIT_PAD_BLACK
            )
            fitBtns.forEach { (btn, mode) ->
                btn.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    viewModel.setResizeExactFitMode(mode)
                    fitBtns.forEach { (b, m) ->
                        val sel = m == mode
                        if (sel) b.setBackgroundResource(R.drawable.bg_segment_active_pill) else b.background = null
                        b.setTextColor(if (sel) Color.WHITE else inactive)
                    }
                }
            }
        }
    }

    private fun setupRotateSettings() {
        with(binding) {
            val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)

            data class RotTile(val container: View, val icon: androidx.appcompat.widget.AppCompatImageView, val label: androidx.appcompat.widget.AppCompatTextView, val action: Int)
            val rotTiles = listOf(
                RotTile(tileBatchRotCw, ivBatchRotCw, tvBatchRotCw, BatchViewModel.ROTATE_CW_90),
                RotTile(tileBatchRotCcw, ivBatchRotCcw, tvBatchRotCcw, BatchViewModel.ROTATE_CCW_90),
                RotTile(tileBatchRot180, ivBatchRot180, tvBatchRot180, BatchViewModel.ROTATE_180),
                RotTile(tileBatchFlipH, ivBatchFlipH, tvBatchFlipH, BatchViewModel.FLIP_H),
                RotTile(tileBatchFlipV, ivBatchFlipV, tvBatchFlipV, BatchViewModel.FLIP_V)
            )

            rotTiles.forEach { tile ->
                tile.container.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    viewModel.setRotateAction(tile.action)
                    rotTiles.forEach { other ->
                        val sel = other.action == tile.action
                        other.container.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                        other.icon.setColorFilter(if (sel) primary else textPrimary)
                        other.label.setTextColor(if (sel) primary else textPrimary)
                    }
                    updateBatchTelemetry(animateArrow = false)
                }
            }
        }
    }

    private fun setupAspectSettings() {
        with(binding) {
            val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
            val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
            val inactive = resolveThemeColor(R.attr.colorTextSecondary)

            data class AspPreset(val tile: androidx.appcompat.widget.AppCompatTextView, val label: String, val w: Float, val h: Float)
            val aspTiles = listOf(
                AspPreset(tileBatchAsp11, "1:1", 1f, 1f),
                AspPreset(tileBatchAsp45, "4:5", 4f, 5f),
                AspPreset(tileBatchAsp169, "16:9", 16f, 9f),
                AspPreset(tileBatchAsp916, "9:16", 9f, 16f),
                AspPreset(tileBatchAsp43, "4:3", 4f, 3f),
                AspPreset(tileBatchAsp32, "3:2", 3f, 2f)
            )
            aspTiles.forEach { preset ->
                preset.tile.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    viewModel.setAspectPreset(preset.label, preset.w, preset.h)
                    aspTiles.forEach { other ->
                        val sel = other.label == preset.label
                        other.tile.setBackgroundResource(if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected)
                        other.tile.setTextColor(if (sel) primary else textPrimary)
                    }
                    updateBatchTelemetry(animateArrow = false)
                }
            }

            val fillBtns = listOf(
                btnBatchAspAuto to BatchViewModel.ASPECT_FILL_AUTO,
                btnBatchAspBlur to BatchViewModel.ASPECT_FILL_BLUR,
                btnBatchAspWhite to BatchViewModel.ASPECT_FILL_WHITE,
                btnBatchAspBlack to BatchViewModel.ASPECT_FILL_BLACK,
                btnBatchAspCrop to BatchViewModel.ASPECT_FILL_CROP
            )
            fillBtns.forEach { (btn, style) ->
                btn.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    viewModel.setAspectFillStyle(style)
                    fillBtns.forEach { (b, s) ->
                        val sel = s == style
                        if (sel) b.setBackgroundResource(R.drawable.bg_segment_active_pill) else b.background = null
                        b.setTextColor(if (sel) Color.WHITE else inactive)
                    }
                    updateBatchTelemetry(animateArrow = false)
                }
            }
        }
    }

    private fun setupSharedExportOptions() {
        with(binding) {
            val inactive = resolveThemeColor(R.attr.colorTextSecondary)
            val fmtBtns = listOf(
                btnBatchExportJpg to "JPG",
                btnBatchExportPng to "PNG",
                btnBatchExportWebp to "WEBP",
                btnBatchExportAvif to "AVIF"
            )
            fun selectExportFmt(fmt: String) {
                viewModel.setExportFormat(fmt)
                fmtBtns.forEach { (v, f) ->
                    val sel = f == fmt
                    if (sel) v.setBackgroundResource(R.drawable.bg_segment_active_pill) else v.background = null
                    v.setTextColor(if (sel) Color.WHITE else inactive)
                }
                updateBatchTelemetry(animateArrow = false)
            }
            fmtBtns.forEach { (v, f) ->
                v.setOnClickListener { it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); selectExportFmt(f) }
            }
            selectExportFmt(viewModel.exportFormat.value)

            etBatchPrefix.addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    viewModel.setCustomPrefix(s?.toString() ?: "")
                }
            })
        }
    }

    private fun updatePdfMergeVisibility() {
        val show = viewModel.targetFormat.value == "PDF" && queueFiles.size > 1
        binding.rowBatchMergePdf.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun updateBatchTelemetry(animateArrow: Boolean) {
        with(binding) {
            val count = queueFiles.size
            val totalBytes = queueFiles.sumOf { it.size }
            val countLabel = resources.getQuantityString(R.plurals.file_count, count, count)
            val queueSummary = if (totalBytes > 0L) {
                getString(R.string.batch_queue_summary, count, FileUtils.formatSize(totalBytes))
            } else {
                countLabel
            }
            tvImageCount.text = countLabel
            tvBannerQueueStat.text = queueSummary

            val fmt = viewModel.exportFormat.value
            val actionText = when (viewModel.operation.value) {
                BatchViewModel.OP_COMPRESS -> if (viewModel.useTargetKb.value) {
                    "Target ≤ ${viewModel.targetKb.value} KB"
                } else {
                    "Compress · ${viewModel.compressQuality.value}%"
                }
                BatchViewModel.OP_CONVERT -> {
                    val tf = viewModel.targetFormat.value
                    if (tf == "PDF" && viewModel.mergePdf.value && count > 1) "Merge → 1 PDF" else "Convert → $tf"
                }
                BatchViewModel.OP_RESIZE -> when (viewModel.resizeSubMode.value) {
                    BatchViewModel.RESIZE_MODE_MAX_EDGE -> "Max ${viewModel.resizeMaxEdge.value}px · $fmt"
                    BatchViewModel.RESIZE_MODE_EXACT -> "${viewModel.resizeExactW.value}×${viewModel.resizeExactH.value} · $fmt"
                    else -> "Scale ${viewModel.resizePercent.value}% · $fmt"
                }
                BatchViewModel.OP_ROTATE -> {
                    val rot = when (viewModel.rotateAction.value) {
                        BatchViewModel.ROTATE_CW_90 -> "Rotate +90°"
                        BatchViewModel.ROTATE_CCW_90 -> "Rotate -90°"
                        BatchViewModel.ROTATE_180 -> "Rotate 180°"
                        BatchViewModel.FLIP_H -> "Mirror H"
                        else -> "Mirror V"
                    }
                    "$rot · $fmt"
                }
                BatchViewModel.OP_ASPECT -> {
                    val styleLabel = when (viewModel.aspectFillStyle.value) {
                        BatchViewModel.ASPECT_FILL_BLUR -> "Blur"
                        BatchViewModel.ASPECT_FILL_WHITE -> "White"
                        BatchViewModel.ASPECT_FILL_BLACK -> "Black"
                        BatchViewModel.ASPECT_FILL_CROP -> "Crop"
                        else -> "Auto"
                    }
                    "${viewModel.aspectLabel.value} · $styleLabel · $fmt"
                }
                else -> "Process"
            }

            tvBannerActionStat.text = actionText
            tvDockSummary.text = "$countLabel · $actionText"
            updatePdfMergeVisibility()

            if (animateArrow) {
                flArrowBadge.animate().scaleX(1.14f).scaleY(1.14f).setDuration(110L)
                    .withEndAction {
                        flArrowBadge.animate().scaleX(1f).scaleY(1f).setDuration(140L).start()
                    }.start()
            }
        }
    }

    private fun buildRunSignature(): String {
        val urisSig = queueFiles.joinToString(",") { it.uri.toString() }
        return "$urisSig|op=${viewModel.operation.value}|q=${viewModel.compressQuality.value}|" +
            "ukb=${viewModel.useTargetKb.value}|kb=${viewModel.targetKb.value}|" +
            "km=${viewModel.keepMetadata.value}|kf=${viewModel.keepOriginalFormat.value}|" +
            "tf=${viewModel.targetFormat.value}|cq=${viewModel.convertQuality.value}|mp=${viewModel.mergePdf.value}|" +
            "rm=${viewModel.resizeSubMode.value}|rp=${viewModel.resizePercent.value}|" +
            "re=${viewModel.resizeMaxEdge.value}|rw=${viewModel.resizeExactW.value}x${viewModel.resizeExactH.value}|" +
            "rf=${viewModel.resizeExactFitMode.value}|rot=${viewModel.rotateAction.value}|" +
            "asp=${viewModel.aspectLabel.value}|af=${viewModel.aspectFillStyle.value}|" +
            "ef=${viewModel.exportFormat.value}|px=${viewModel.customPrefix.value}"
    }

    private fun showAddSourceChooser() {
        val items = arrayOf(
            getString(R.string.picker_source_gallery),
            getString(R.string.picker_source_files)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.picker_source_title)
            .setItems(items) { _, which ->
                if (which == 0) pickImages()
                else runCatching { pickAllImageDocuments.launch(arrayOf("image/*", "application/octet-stream", "*/*")) }
            }
            .show()
    }

    private fun setupClickListeners() {
        with(binding) {
            cardPickImages.setOnClickListener { pickImages() }
            btnPickEmpty.setOnClickListener { pickImages() }
            btnBatchBrowseFiles.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                runCatching { pickAllImageDocuments.launch(arrayOf("image/*", "application/octet-stream", "*/*")) }
            }
            tvAddMore.setOnClickListener { showAddSourceChooser() }

            tvClearQueue.setOnClickListener {
                val count = queueFiles.size
                if (count > 0) {
                    queueFiles.clear()
                    adapter.notifyItemRangeRemoved(0, count)
                    lastOutputUris = emptyList()
                    lastRunSignature = null
                    showEmptyState()
                }
            }

            btnShareAll.setOnClickListener { shareAllOutputs() }

            btnExportZip.setOnClickListener {
                if (lastOutputUris.size < 2) return@setOnClickListener
                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                btnExportZip.isEnabled = false
                Snackbar.make(root, R.string.batch_zip_creating, Snackbar.LENGTH_SHORT).show()
                viewLifecycleOwner.lifecycleScope.launch {
                    val res = viewModel.exportOutputsAsZip(lastOutputUris)
                    btnExportZip.isEnabled = true
                    res.onSuccess { zipUri ->
                        Snackbar.make(root, R.string.batch_zip_saved, Snackbar.LENGTH_LONG)
                            .setAction(R.string.btn_share) {
                                ShareUtils.shareImage(requireContext(), zipUri, "application/zip")
                            }.show()
                    }.onFailure {
                        Snackbar.make(root, R.string.batch_zip_failed, Snackbar.LENGTH_LONG).show()
                    }
                }
            }

            btnRetryFailed.setOnClickListener {
                val failedPairs = queueFiles.mapIndexedNotNull { idx, f ->
                    if (f.status == QueueFile.Status.ERROR) idx to f.uri else null
                }
                if (failedPairs.isEmpty()) return@setOnClickListener
                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                failedPairs.forEach { (idx, _) ->
                    queueFiles[idx].status = QueueFile.Status.READY
                    adapter.notifyItemChanged(idx)
                }
                viewModel.startBatchIndexed(failedPairs)
            }

            btnViewRecent.setOnClickListener {
                runCatching { findNavController().navigate(R.id.recentFilesFragment) }
            }

            btnStart.setOnClickListener {
                if (queueFiles.isEmpty()) return@setOnClickListener
                if (viewModel.operation.value == BatchViewModel.OP_COMPRESS && viewModel.useTargetKb.value) {
                    val kb = etBatchTargetKb.text?.toString()?.toIntOrNull()
                    if (kb == null || kb < 10) {
                        Snackbar.make(root, R.string.error_invalid_kb, Snackbar.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    viewModel.setTargetKb(kb)
                }
                if (viewModel.operation.value == BatchViewModel.OP_RESIZE &&
                    viewModel.resizeSubMode.value == BatchViewModel.RESIZE_MODE_EXACT
                ) {
                    val w = etBatchExactW.text?.toString()?.toIntOrNull()
                    val h = etBatchExactH.text?.toString()?.toIntOrNull()
                    if (w == null || h == null || w !in 16..4096 || h !in 16..4096) {
                        Snackbar.make(root, R.string.batch_invalid_exact_dims, Snackbar.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    viewModel.setResizeExactDims(w, h)
                }

                val sig = buildRunSignature()
                if (sig == lastRunSignature && lastOutputUris.isNotEmpty() && queueFiles.none { it.status == QueueFile.Status.ERROR }) {
                    Snackbar.make(root, R.string.batch_already_processed, Snackbar.LENGTH_LONG)
                        .setAction(R.string.batch_share_all) { shareAllOutputs() }
                        .show()
                    return@setOnClickListener
                }

                it.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                lastRunSignature = sig
                cardBatchComplete.visibility = View.GONE
                lastOutputUris = emptyList()
                queueFiles.forEachIndexed { i, f ->
                    f.status = QueueFile.Status.READY
                    f.outputUri = null
                    f.processedSize = 0L
                    adapter.notifyItemChanged(i)
                }
                viewModel.startBatch(queueFiles.map { it.uri })
            }
        }
    }

    private fun shareAllOutputs() {
        if (lastOutputUris.isEmpty()) return
        val isConvert = viewModel.operation.value == BatchViewModel.OP_CONVERT
        val fmt = if (isConvert) viewModel.targetFormat.value else viewModel.exportFormat.value
        val mime = when {
            lastOutputIsMergedPdf -> AppConstants.MIME_PDF
            isConvert -> AppConstants.formatToMimeType(fmt)
            else -> "image/*"
        }
        if (lastOutputUris.size == 1) {
            ShareUtils.shareImage(requireContext(), lastOutputUris.first(), mime)
        } else {
            val multiMime = if (mime.startsWith("image/") && fmt !in setOf("PSD", "TGA", "ICO", "SVG")) "image/*" else "*/*"
            ShareUtils.shareImages(requireContext(), ArrayList(lastOutputUris), multiMime)
        }
    }

    private fun pickImages() {
        try {
            pickMultiple.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        } catch (_: Exception) {
            pickLegacy.launch(AppConstants.MIME_IMAGE)
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { handleUiState(it) } }
                launch {
                    viewModel.fileEvents.collect { event ->
                        when (event) {
                            is BatchViewModel.FileEvent.Started -> {
                                queueFiles.getOrNull(event.index)?.let { f ->
                                    f.status = QueueFile.Status.CURRENT
                                    adapter.notifyItemChanged(event.index)
                                }
                            }
                            is BatchViewModel.FileEvent.Success -> {
                                queueFiles.getOrNull(event.index)?.let { f ->
                                    f.status = QueueFile.Status.DONE
                                    f.outputUri = event.outputUri
                                    f.processedSize = event.processedBytes
                                    adapter.notifyItemChanged(event.index)
                                }
                                val done = queueFiles.count { it.status == QueueFile.Status.DONE }
                                val total = queueFiles.size
                                updateProgressDialog(
                                    label = "$done / $total",
                                    progress = done * 100 / total.coerceAtLeast(1)
                                )
                            }
                            is BatchViewModel.FileEvent.Failed -> {
                                queueFiles.getOrNull(event.index)?.let { f ->
                                    f.status = QueueFile.Status.ERROR
                                    adapter.notifyItemChanged(event.index)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun setStartEnabled(enabled: Boolean) {
        with(binding) {
            btnStart.isEnabled = enabled
            btnStart.alpha = if (enabled) 1f else 0.65f
        }
    }

    private fun handleUiState(state: BatchViewModel.UiState) {
        with(binding) {
            when (state) {
                is BatchViewModel.UiState.Idle -> {
                    dismissProgressDialog()
                    setStartEnabled(true)
                }
                is BatchViewModel.UiState.Loading -> {
                    showProgressDialog(message = getString(R.string.batch_processing), progress = -1)
                    setStartEnabled(false)
                }
                is BatchViewModel.UiState.Progress -> {
                    showProgressDialog(
                        message = getString(R.string.batch_processing),
                        progress = state.current * 100 / state.total.coerceAtLeast(1),
                        label = "${state.current} / ${state.total}"
                    )
                    setStartEnabled(false)
                }
                is BatchViewModel.UiState.Done -> {
                    dismissProgressDialog()
                    setStartEnabled(true)

                    // Collect all completed outputs across queue (preserves outputs after Retry Failed!)
                    val allDoneUris = if (state.isMergedPdf) {
                        state.outputUris
                    } else {
                        queueFiles.mapNotNull { if (it.status == QueueFile.Status.DONE) it.outputUri else null }
                            .ifEmpty { state.outputUris }
                    }
                    lastOutputUris = allDoneUris
                    lastOutputIsMergedPdf = state.isMergedPdf

                    val totalDone = if (state.isMergedPdf) state.doneCount else queueFiles.count { it.status == QueueFile.Status.DONE }
                    val totalFailed = queueFiles.count { it.status == QueueFile.Status.ERROR }

                    val msg = when {
                        state.isMergedPdf -> getString(R.string.pdf_merge_success, state.doneCount)
                        totalFailed == 0 -> getString(R.string.batch_success, totalDone)
                        totalDone == 0 -> getString(R.string.batch_all_failed)
                        else -> getString(R.string.batch_partial, totalDone, totalFailed)
                    }

                    if (totalDone > 0 || totalFailed > 0) {
                        val detail = if (state.totalOriginalBytes > 0L && state.totalProcessedBytes > 0L) {
                            val orig = FileUtils.formatSize(state.totalOriginalBytes)
                            val proc = FileUtils.formatSize(state.totalProcessedBytes)
                            val saved = state.totalOriginalBytes - state.totalProcessedBytes
                            if (saved > 0L) {
                                val pct = ((saved * 100L) / state.totalOriginalBytes).toInt().coerceIn(1, 99)
                                "$orig → $proc · Saved $pct%"
                            } else {
                                "$msg · $proc"
                            }
                        } else {
                            msg
                        }
                        tvBatchCompleteSummary.text = detail
                        btnShareAll.visibility = if (allDoneUris.isNotEmpty()) View.VISIBLE else View.GONE
                        btnExportZip.visibility = if (allDoneUris.size > 1 && !state.isMergedPdf) View.VISIBLE else View.GONE
                        if (totalFailed > 0) {
                            btnRetryFailed.text = getString(R.string.batch_retry_failed, totalFailed)
                            btnRetryFailed.visibility = View.VISIBLE
                        } else {
                            btnRetryFailed.visibility = View.GONE
                        }
                        cardBatchComplete.visibility = View.VISIBLE
                        nestedScrollView.smoothScrollTo(0, 0)
                    }
                    Snackbar.make(root, msg, Snackbar.LENGTH_LONG).show()
                }
                is BatchViewModel.UiState.Error -> {
                    lastRunSignature = null
                    dismissProgressDialog()
                    setStartEnabled(true)
                    Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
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
                inf.btnDialogCancel.setOnClickListener {
                    viewModel.cancel()
                    lastRunSignature = null
                    queueFiles.forEachIndexed { i, f ->
                        if (f.status == QueueFile.Status.CURRENT) {
                            f.status = QueueFile.Status.READY
                            adapter.notifyItemChanged(i)
                        }
                    }
                    Snackbar.make(binding.root, R.string.batch_cancelled, Snackbar.LENGTH_SHORT).show()
                }
                progressDialog = Dialog(requireContext()).apply {
                    requestWindowFeature(Window.FEATURE_NO_TITLE)
                    setContentView(inf.root)
                    setCancelable(false)
                    window?.setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
                    window?.setLayout(
                        (resources.displayMetrics.widthPixels * 0.85).toInt(),
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
            }
            if (!message.isNullOrBlank()) db.tvProgressMessage.text = message
            val total = queueFiles.size
            if (total > 0) {
                db.tvProgressSubtitle.text = resources.getQuantityString(R.plurals.file_count, total, total)
                db.tvProgressSubtitle.visibility = View.VISIBLE
            } else {
                db.tvProgressSubtitle.visibility = View.GONE
            }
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

    private fun updateProgressDialog(label: String, progress: Int) {
        if (!isAdded) return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
            val db = dialogBinding ?: return@launch
            db.tvProgressLabel.text = label
            db.tvProgressLabel.visibility = View.VISIBLE
            db.tvProgressPercent.text = getString(R.string.quality_percent, progress)
            db.tvProgressPercent.visibility = View.VISIBLE
            if (db.dialogProgressBar.isIndeterminate) db.dialogProgressBar.isIndeterminate = false
            db.dialogProgressBar.setProgressCompat(progress.coerceIn(0, 100), true)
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
        super.onDestroyView()
        _binding = null
    }
}

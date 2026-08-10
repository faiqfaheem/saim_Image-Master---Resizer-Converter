package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import coil.load
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.adapters.QueueAdapter
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.DialogProgressBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentConverterBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.HeicWriter
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.ConverterViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import androidx.core.graphics.drawable.toDrawable
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper

class ConverterFragment : Fragment() {
    private var _binding: FragmentConverterBinding? = null
    private val binding get() = _binding!!
    private val viewModel: ConverterViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }
    private var sourceFormat: String = ""
    private var selectedFormat: String = "JPG"
    private var isMergePdf: Boolean = true
    private var originalWidth: Int = 0
    private var originalHeight: Int = 0
    private var isUpdatingResolution = false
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

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentConverterBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupQueue()
        setupFormatChips()
        setupQualitySlider()
        setupResolutionInputs()
        setupPdfModeToggle()
        setupClickListeners()
        observeViewModel()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupQueue() {
        queueAdapter = QueueAdapter(queueFiles) { file ->
            val index = queueFiles.indexOf(file)
            queueFiles.remove(file)
            queueAdapter.notifyItemRemoved(index)
            updateQueueHeader()
            if (queueFiles.isEmpty()) resetToEmptyState()
        }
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
        showQueueAndSettings()
    }

    private fun updateQueueHeader() = with(binding) {
        val count = queueFiles.size
        tvFileCount.text = resources.getQuantityString(R.plurals.file_count, count, count)
    }

    private fun showQueueAndSettings() = with(binding) {
        cardQueue.visibility = View.VISIBLE
        cardSettings.visibility = View.VISIBLE
        btnConvert.visibility = View.VISIBLE
    }

    private fun resetToEmptyState() = with(binding) {
        layoutEmpty.visibility = View.VISIBLE
        layoutHeroPreview.visibility = View.GONE
        cardQueue.visibility = View.GONE
        cardSettings.visibility = View.GONE
        btnConvert.visibility = View.GONE
    }

    private fun showHeroPreview(uri: Uri, name: String, size: Long) = with(binding) {
        layoutEmpty.visibility = View.GONE
        layoutHeroPreview.visibility = View.VISIBLE
        imageHeroPreview.load(uri) { crossfade(true) }
        tvHeroFileName.text = name
        tvHeroInfo.text = FileUtils.formatSize(size)
    }

    private fun setupFormatChips() = with(binding) {
        val chips: List<Pair<Chip, String>> = listOf(
            chipJpg to AppConstants.FORMAT_JPG,
            chipPng to AppConstants.FORMAT_PNG,
            chipWebp to AppConstants.FORMAT_WEBP,
            chipBmp to AppConstants.FORMAT_BMP,
            chipTiff to AppConstants.FORMAT_TIFF,
            chipHeic to AppConstants.FORMAT_HEIC,
            chipPdf to AppConstants.FORMAT_PDF
        )

        val isHeicApiSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
        chipHeic.visibility = if (isHeicApiSupported) View.VISIBLE else View.GONE
        if (isHeicApiSupported) {
            val heicSupported = HeicWriter.isSupported()
            chipHeic.isEnabled = heicSupported
            chipHeic.alpha = if (heicSupported) 1f else 0.4f
            if (!heicSupported) chipHeic.tooltipText = getString(R.string.heic_not_supported)
        }

        val visibleChips = chips.filter { (chip, _) -> chip.visibility == View.VISIBLE }
        visibleChips.forEach { (chip, format) ->
            chip.isChecked = (format == selectedFormat)
            chip.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    visibleChips.forEach { (other, _) ->
                        if (other != chip && other.isChecked) other.isChecked = false
                    }
                    selectedFormat = format
                    viewModel.setTargetFormat(format)
                    applyFormatVisibility(format)
                }
            }
        }
        applyFormatVisibility(selectedFormat)
    }

    private fun applyFormatVisibility(format: String) = with(binding) {
        val showQuality =
            format == "JPG" || format == "JPEG" || format == "WEBP" || format == "HEIC"
        val showLossless = format == "PNG" || format == "BMP" || format == "TIFF"
        val showPdfOptions = format == "PDF"

        rowQuality.visibility = if (showQuality) View.VISIBLE else View.GONE
        rowPngNote.visibility = if (showLossless) View.VISIBLE else View.GONE
        rowPdfOptions.visibility = if (showPdfOptions) View.VISIBLE else View.GONE

        if (showPdfOptions) updatePdfModeHint()
    }

    private fun setupPdfModeToggle() = with(binding) {
        btnPdfMerge.setOnClickListener { selectPdfMode(merge = true) }
        btnPdfSeparate.setOnClickListener { selectPdfMode(merge = false) }
        selectPdfMode(merge = true)
    }

    private fun selectPdfMode(merge: Boolean) = with(binding) {
        isMergePdf = merge
        val selBg = R.drawable.bg_tab_selected
        val unselBg = R.drawable.bg_tab_unselected
        val selCol = requireContext().getColor(R.color.primary_blue)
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
        tvQualityValue.text = getString(R.string.quality_percent, viewModel.quality.value)
        sliderQuality.value = viewModel.quality.value.toFloat()
        sliderQuality.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val q = value.toInt()
                viewModel.setQuality(q)
                tvQualityValue.text = getString(R.string.quality_percent, q)
            }
        }
    }

    private fun setupResolutionInputs() = with(binding) {
        etWidth.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingResolution || !cbMaintainAspect.isChecked) return
                val w = s?.toString()?.toIntOrNull() ?: return
                if (originalWidth > 0 && originalHeight > 0) {
                    isUpdatingResolution = true
                    etHeight.setText(
                        (w * originalHeight / originalWidth.toFloat()).toInt().toString()
                    )
                    isUpdatingResolution = false
                }
            }
        })
        etHeight.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingResolution || !cbMaintainAspect.isChecked) return
                val h = s?.toString()?.toIntOrNull() ?: return
                if (originalWidth > 0 && originalHeight > 0) {
                    isUpdatingResolution = true
                    etWidth.setText(
                        (h * originalWidth / originalHeight.toFloat()).toInt().toString()
                    )
                    isUpdatingResolution = false
                }
            }
        })
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImages() }
        tvAddMore.setOnClickListener { pickImages() }
        btnConvert.setOnClickListener {
            if (queueFiles.isEmpty()) return@setOnClickListener
            queueFiles.forEachIndexed { i, f ->
                f.status = QueueFile.Status.READY
                queueAdapter.notifyItemChanged(i)
            }
            if (selectedFormat == "PDF" && queueFiles.size > 1 && isMergePdf) {
                viewModel.convertBatchToPdf(queueFiles.map { it.uri })
            } else {
                viewModel.convertBatch(queueFiles.map { it.uri })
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

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        sourceFormat = info.format.uppercase()
                        val parts = info.resolution.split("×", "x", " × ")
                            .mapNotNull { it.trim().toIntOrNull() }
                        if (parts.size >= 2) {
                            originalWidth = parts[0]; originalHeight = parts[1]
                            isUpdatingResolution = true
                            binding.etWidth.setText(originalWidth.toString())
                            binding.etHeight.setText(originalHeight.toString())
                            isUpdatingResolution = false
                        }
                        binding.tvHeroInfo.text = buildString {
                            append(info.resolution); append(" · ")
                            append(FileUtils.formatSize(info.size)); append(" · ")
                            append(sourceFormat)
                        }
                    }
                }
                launch {
                    viewModel.uiState.collect { state ->
                        when (state) {
                            is ConverterViewModel.UiState.Idle -> {
                                dismissProgressDialog()
                                binding.btnConvert.isEnabled = true
                                binding.btnConvert.text = getString(R.string.btn_convert_save)
                            }

                            is ConverterViewModel.UiState.Loading -> {
                                showProgressDialog(
                                    message = getString(R.string.converting),
                                    progress = -1
                                )
                                binding.btnConvert.isEnabled = false
                                binding.btnConvert.text = getString(R.string.converting)
                            }

                            is ConverterViewModel.UiState.Progress -> {
                                val done = queueFiles.count { it.status == QueueFile.Status.DONE }
                                val label = if (queueFiles.size > 1)
                                    "$done / ${queueFiles.size}"
                                else ""
                                showProgressDialog(
                                    message = getString(R.string.converting),
                                    progress = state.percent,
                                    label = label
                                )
                                binding.btnConvert.isEnabled = false
                                binding.btnConvert.text = getString(R.string.converting)
                            }

                            else -> {}
                        }
                    }
                }
                launch {
                    viewModel.batchEvents.collect { event ->
                        when (event) {
                            is ConverterViewModel.BatchEvent.FileSuccess -> {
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
                                binding.btnConvert.isEnabled = true
                                binding.btnConvert.text = getString(R.string.btn_convert_save)
                                val msg = when {
                                    event.errorCount == 0 -> getString(R.string.conversion_success)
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
                                binding.btnConvert.isEnabled = true
                                binding.btnConvert.text = getString(R.string.btn_convert_save)
                                queueFiles.forEachIndexed { i, f ->
                                    f.status = QueueFile.Status.DONE
                                    queueAdapter.notifyItemChanged(i)
                                }
                                Snackbar.make(
                                    binding.root,
                                    getString(R.string.pdf_merge_success, queueFiles.size),
                                    Snackbar.LENGTH_LONG
                                ).setAction(R.string.btn_share) {
                                    ShareUtils.shareImage(requireContext(), event.pdfUri)
                                }.show()
                            }

                            is ConverterViewModel.BatchEvent.BatchCancelled -> {
                                dismissProgressDialog()
                                binding.btnConvert.isEnabled = true
                                binding.btnConvert.text = getString(R.string.btn_convert_save)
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

    private fun showProgressDialog(
        message: String? = null,
        progress: Int = -1,
        label: String? = null
    ) {
        if (!isAdded) return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {
            val db = dialogBinding ?: DialogProgressBinding.inflate(layoutInflater).also { inf ->
                dialogBinding = inf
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
            if (!message.isNullOrBlank()) {
                db.tvProgressMessage.text = message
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
            when {
                progress < 0 -> {
                    if (!db.dialogProgressBar.isIndeterminate) {
                        db.dialogProgressBar.isIndeterminate = true
                    }
                }

                else -> {
                    if (db.dialogProgressBar.isIndeterminate) {
                        db.dialogProgressBar.isIndeterminate = false
                    }
                    db.dialogProgressBar.setProgressCompat(progress.coerceIn(0, 100), true)
                }
            }
            if (progressDialog?.isShowing != true) {
                progressDialog?.show()
            }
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

    override fun onDestroyView() {
        progressDialog?.dismiss()
        progressDialog = null
        dialogBinding = null
        binding.rvQueue.adapter = null
        super.onDestroyView()
        _binding = null
    }
}
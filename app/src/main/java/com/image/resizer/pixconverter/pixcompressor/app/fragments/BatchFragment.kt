package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.adapters.BatchImageAdapter
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.DialogProgressBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentBatchBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.QueueFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.HeicWriter
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.BatchViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BatchFragment : BaseFragment() {
    private var _binding: FragmentBatchBinding? = null
    private val binding get() = _binding!!
    private val viewModel: BatchViewModel by viewModels()
    private val queueFiles = mutableListOf<QueueFile>()
    private lateinit var adapter: BatchImageAdapter
    private var progressDialog: Dialog? = null
    private var dialogBinding: DialogProgressBinding? = null

    private val pickMultiple = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris -> if (uris.isNotEmpty()) addToQueue(uris) }

    private val pickLegacy = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris -> if (uris.isNotEmpty()) addToQueue(uris) }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentBatchBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyWindowInsets()
        setupToolbar()
        setupQueue()
        setupOperationTabs()
        setupSettings()
        setupClickListeners()
        observeViewModel()
        arguments?.getParcelableArrayList<Uri>("imageUris")?.let { addToQueue(it) }
    }

    private fun applyWindowInsets() {
        binding.appBarLayout.applyStatusBarInsets()
        binding.layoutBottom.applyNavBarInsets()
    }
    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupQueue() {
        adapter = BatchImageAdapter(queueFiles) { file ->
            val idx = queueFiles.indexOf(file)
            queueFiles.remove(file)
            adapter.notifyItemRemoved(idx)
            updateQueueHeader()
            if (queueFiles.isEmpty()) showEmptyState()
        }
        binding.recyclerImages.apply {
            layoutManager = LinearLayoutManager(
                requireContext(), LinearLayoutManager.HORIZONTAL, false
            )
            adapter = this@BatchFragment.adapter
        }
    }

    private fun addToQueue(uris: List<Uri>) {
        val new = uris.map { uri ->
            QueueFile(
                uri    = uri,
                name   = FileUtils.getFileName(requireContext(), uri),
                size   = FileUtils.getFileSize(requireContext(), uri),
                status = QueueFile.Status.READY
            )
        }
        val start = queueFiles.size
        queueFiles.addAll(new)
        adapter.notifyItemRangeInserted(start, new.size)
        updateQueueHeader()
        showContentState()
    }

    private fun updateQueueHeader() {
        val count = queueFiles.size
        binding.tvImageCount.text = resources.getQuantityString(
            R.plurals.file_count, count, count
        )
    }

    private fun showEmptyState() = with(binding) {
        cardPickImages.visibility = View.VISIBLE
        cardQueue.visibility      = View.GONE
        cardOperation.visibility  = View.GONE
        cardSettings.visibility   = View.GONE
        btnStart.visibility       = View.GONE
    }

    private fun showContentState() = with(binding) {
        cardPickImages.visibility = View.GONE
        cardQueue.visibility      = View.VISIBLE
        cardOperation.visibility  = View.VISIBLE
        cardSettings.visibility   = View.VISIBLE
        btnStart.visibility       = View.VISIBLE
    }

    private fun setupOperationTabs() = with(binding) {
        tabCompress.setOnClickListener { selectOperation(BatchViewModel.OP_COMPRESS) }
        tabConvert.setOnClickListener  { selectOperation(BatchViewModel.OP_CONVERT) }
        tabResize.setOnClickListener   { selectOperation(BatchViewModel.OP_RESIZE) }
        selectOperation(BatchViewModel.OP_COMPRESS)
    }

    private fun selectOperation(op: Int) = with(binding) {
        viewModel.setOperation(op)

        val selBg    = R.drawable.bg_tab_selected
        val unselBg  = R.drawable.bg_tab_unselected
        val selCol   = requireContext().getColor(R.color.primary_blue)
        val unselCol = requireContext().getColor(R.color.on_surface_variant)

        listOf(
            Triple(tabCompress, iconCompress, labelCompress),
            Triple(tabConvert,  iconConvert,  labelConvert),
            Triple(tabResize,   iconResize,   labelResize)
        ).forEachIndexed { index, (tab, icon, label) ->
            val sel = index == op
            tab.setBackgroundResource(if (sel) selBg else unselBg)
            icon.setColorFilter(if (sel) selCol else unselCol)
            label.setTextColor(if (sel) selCol else unselCol)
            label.typeface = if (sel) android.graphics.Typeface.DEFAULT_BOLD
            else android.graphics.Typeface.DEFAULT
        }

        panelCompress.visibility = if (op == BatchViewModel.OP_COMPRESS) View.VISIBLE else View.GONE
        panelConvert.visibility  = if (op == BatchViewModel.OP_CONVERT)  View.VISIBLE else View.GONE
        panelResize.visibility   = if (op == BatchViewModel.OP_RESIZE)   View.VISIBLE else View.GONE

        btnStart.text = getString(when (op) {
            BatchViewModel.OP_COMPRESS -> R.string.btn_compress_all
            BatchViewModel.OP_CONVERT  -> R.string.btn_convert_all
            BatchViewModel.OP_RESIZE   -> R.string.btn_resize_all
            else                       -> R.string.btn_start
        })
    }
    private fun setupSettings() = with(binding) {

        // Compress — quality slider
        tvQualityValue.text = getString(R.string.quality_percent, sliderQuality.value.toInt())
        sliderQuality.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val q = value.toInt()
            viewModel.setQuality(q)
            tvQualityValue.text = getString(R.string.quality_percent, q)
        }

        // Compress — keep metadata switch
        switchKeepMetadata.setOnCheckedChangeListener { _, checked ->
            viewModel.setKeepMetadata(checked)
        }

        // Convert — 7 format chips
        val chips = mutableListOf(
            chipJpg  to "JPG",
            chipPng  to "PNG",
            chipWebp to "WEBP",
            chipBmp  to "BMP",
            chipTiff to "TIFF",
            chipPdf  to "PDF"
        )
        // HEIC: show only on API 28+ with hardware encoder
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && HeicWriter.isSupported()) {
            chipHeic.visibility = View.VISIBLE
            chips.add(4, chipHeic to "HEIC")  // insert between TIFF and PDF
        } else {
            chipHeic.visibility = View.GONE
        }

        chips.forEach { (chip, format) ->
            chip.isChecked = format == viewModel.targetFormat.value
            chip.setOnCheckedChangeListener { _, checked ->
                if (checked) {
                    chips.forEach { (c, _) -> if (c != chip) c.isChecked = false }
                    viewModel.setTargetFormat(format)
                }
            }
        }

        // Convert — quality slider
        tvConvertQualityValue.text = getString(R.string.quality_percent, sliderConvertQuality.value.toInt())
        sliderConvertQuality.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val q = value.toInt()
            viewModel.setQuality(q)
            tvConvertQualityValue.text = getString(R.string.quality_percent, q)
        }

        // Resize — percent slider
        tvResizeValue.text = getString(R.string.quality_percent, sliderResize.value.toInt())
        sliderResize.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            val p = value.toInt()
            viewModel.setResizePercent(p)
            tvResizeValue.text = getString(R.string.quality_percent, p)
        }

        // Resize — preset chips
        val resizePresets = listOf(
            chipResize25  to 25,
            chipResize50  to 50,
            chipResize75  to 75,
            chipResize150 to 150,
            chipResize200 to 200
        )
        resizePresets.forEach { (chip, percent) ->
            chip.setOnCheckedChangeListener { _, checked ->
                if (checked) {
                    resizePresets.forEach { (c, _) -> if (c != chip) c.isChecked = false }
                    sliderResize.value = percent.toFloat().coerceIn(10f, 200f)
                    viewModel.setResizePercent(percent)
                    tvResizeValue.text = getString(R.string.quality_percent, percent)
                }
            }
        }
    }
    private fun setupClickListeners() = with(binding) {
        cardPickImages.setOnClickListener { pickImages() }
        tvAddMore.setOnClickListener { pickImages() }

        btnStart.setOnClickListener {
            if (queueFiles.isEmpty()) return@setOnClickListener
            queueFiles.forEachIndexed { i, f ->
                f.status = QueueFile.Status.READY
                adapter.notifyItemChanged(i)
            }
            viewModel.startBatch(queueFiles.map { it.uri })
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

                launch {
                    viewModel.uiState.collect { state -> handleUiState(state) }
                }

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
                                    adapter.notifyItemChanged(event.index)
                                }
                                // Update dialog label
                                val done  = queueFiles.count { it.status == QueueFile.Status.DONE }
                                val total = queueFiles.size
                                updateProgressDialog(
                                    label    = "$done / $total",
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

    private fun handleUiState(state: BatchViewModel.UiState) = with(binding) {
        when (state) {
            is BatchViewModel.UiState.Idle -> {
                dismissProgressDialog()
                btnStart.isEnabled = true
            }
            is BatchViewModel.UiState.Loading -> {
                showProgressDialog(
                    message  = getString(R.string.batch_processing),
                    progress = -1
                )
                btnStart.isEnabled = false
            }
            is BatchViewModel.UiState.Progress -> {
                showProgressDialog(
                    message  = getString(R.string.batch_processing),
                    progress = state.current * 100 / state.total.coerceAtLeast(1),
                    label    = "${state.current} / ${state.total}"
                )
                btnStart.isEnabled = false
            }
            is BatchViewModel.UiState.Done -> {
                dismissProgressDialog()
                btnStart.isEnabled = true
                val msg = when {
                    state.errorCount == 0 -> getString(R.string.batch_success, state.doneCount)
                    state.doneCount == 0  -> getString(R.string.batch_all_failed)
                    else -> getString(R.string.batch_partial, state.doneCount, state.errorCount)
                }
                Snackbar.make(root, msg, Snackbar.LENGTH_LONG).show()
            }
            is BatchViewModel.UiState.Error -> {
                dismissProgressDialog()
                btnStart.isEnabled = true
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }
    private fun showProgressDialog(message: String? = null, progress: Int = -1,
        label: String? = null) {
        if (!isAdded) return
        viewLifecycleOwner.lifecycleScope.launch(Dispatchers.Main) {

            val db = dialogBinding ?: DialogProgressBinding.inflate(layoutInflater)
                .also { inf ->
                    dialogBinding = inf
                    progressDialog = Dialog(requireContext()).apply {
                        requestWindowFeature(Window.FEATURE_NO_TITLE)
                        setContentView(inf.root)
                        setCancelable(false)   // no cancel — dialog cannot be dismissed
                        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                        window?.setLayout(
                            (resources.displayMetrics.widthPixels * 0.85).toInt(),
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                    }
                }

            if (!message.isNullOrBlank()) db.tvProgressMessage.text = message

            // Subtitle: total file count
            val total = queueFiles.size
            if (total > 0) {
                db.tvProgressSubtitle.text = resources.getQuantityString(
                    R.plurals.file_count, total, total
                )
                db.tvProgressSubtitle.visibility = View.VISIBLE
            } else {
                db.tvProgressSubtitle.visibility = View.GONE
            }

            // Counter label e.g. "2 / 4"
            if (!label.isNullOrBlank()) {
                db.tvProgressLabel.text = label
                db.tvProgressLabel.visibility = View.VISIBLE
            } else {
                db.tvProgressLabel.visibility = View.GONE
            }

            // Percentage
            if (progress in 0..100) {
                db.tvProgressPercent.text = getString(R.string.quality_percent, progress)
                db.tvProgressPercent.visibility = View.VISIBLE
            } else {
                db.tvProgressPercent.visibility = View.GONE
            }

            // Progress bar
            if (progress < 0) {
                if (!db.dialogProgressBar.isIndeterminate)
                    db.dialogProgressBar.isIndeterminate = true
            } else {
                if (db.dialogProgressBar.isIndeterminate)
                    db.dialogProgressBar.isIndeterminate = false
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
    override fun onDestroyView() {
        progressDialog?.dismiss()
        progressDialog = null
        dialogBinding = null
        binding.recyclerImages.adapter = null
        super.onDestroyView()
        _binding = null
    }
}
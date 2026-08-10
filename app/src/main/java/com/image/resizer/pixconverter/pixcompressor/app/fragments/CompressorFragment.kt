package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.annotation.SuppressLint
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentCompressorBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.CompressionResult
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.CompressorViewModel
import kotlinx.coroutines.launch

class CompressorFragment : Fragment() {
    private var _binding: FragmentCompressorBinding? = null
    private val binding get() = _binding!!

    private val viewModel: CompressorViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }
    private var selectedUri: Uri? = null
    private var activeMethod = METHOD_PERCENTAGE
    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickMediaLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCompressorBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupMethodTabs()
        setupQualitySlider()
        setupPresetChips()
        setupClickListeners()
        setupCompareDragListener()
        observeViewModel()

        @Suppress("DEPRECATION")
        arguments?.getParcelable<Uri>("imageUri")?.let { onImageSelected(it) }
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupMethodTabs() = with(binding) {
        toggleGroupMethod.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener

            val method = when (checkedId) {
                R.id.btnMethodTargetSize -> METHOD_TARGET_SIZE
                R.id.btnMethodPreset -> METHOD_PRESET
                else -> METHOD_PERCENTAGE
            }
            selectMethod(method)
        }
        toggleGroupMethod.check(R.id.btnMethodPercentage)
    }

    private fun selectMethod(method: Int) = with(binding) {
        activeMethod = method

        panelPercentage.visibility = if (method == METHOD_PERCENTAGE) View.VISIBLE else View.GONE
        panelTargetSize.visibility = if (method == METHOD_TARGET_SIZE) View.VISIBLE else View.GONE
        panelPreset.visibility = if (method == METHOD_PRESET) View.VISIBLE else View.GONE
    }

    private fun setupQualitySlider() = with(binding) {
        val initial = viewModel.quality.value
        tvQualityValue.text = getString(R.string.quality_percent, initial)
        sliderQuality.value = initial.toFloat()

        sliderQuality.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val q = value.toInt()
                viewModel.setQuality(q)
                tvQualityValue.text = getString(R.string.quality_percent, q)
                updatePredictedSize(q)
            }
        }
    }

    private fun setupPresetChips() = with(binding) {
        chipSmall.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                viewModel.setQuality(AppConstants.QUALITY_LOW)
                updatePredictedSize(AppConstants.QUALITY_LOW)
            }
        }
        chipMedium.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                viewModel.setQuality(AppConstants.QUALITY_MEDIUM)
                updatePredictedSize(AppConstants.QUALITY_MEDIUM)
            }
        }
        chipLarge.setOnCheckedChangeListener { _, checked ->
            if (checked) {
                viewModel.setQuality(AppConstants.QUALITY_HIGH)
                updatePredictedSize(AppConstants.QUALITY_HIGH)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupCompareDragListener() = with(binding) {
        containerCompare.setOnTouchListener { _, event ->
            if (imageCompressed.visibility != View.VISIBLE) return@setOnTouchListener false

            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    val width = containerCompare.width
                    if (width > 0) {
                        val touchX = event.x.coerceIn(0f, width.toFloat())
                        val progress = ((touchX / width) * 100).toInt()
                        updateComparePosition(progress)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun updateComparePosition(progress: Int) = with(binding) {
        val width = containerCompare.width.takeIf { it > 0 } ?: return
        val divX = (width * progress / 100f).toInt()
        viewDivider.translationX = divX.toFloat() - (width / 2f)
        flDragHandle.translationX = divX.toFloat() - (width / 2f)
        imageCompressed.clipBounds = Rect(divX, 0, width, containerCompare.height)
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImage() }
        tvChangeImage.setOnClickListener { pickImage() }

        switchKeepMetadata.setOnCheckedChangeListener { buttonView, checked ->
            if (buttonView.isPressed) {
                viewModel.setKeepMetadata(checked)
            }
        }

        switchKeepFormat.setOnCheckedChangeListener { buttonView, checked ->
            if (buttonView.isPressed) {
                viewModel.setKeepOriginalFormat(checked)
            }
        }

        btnCompress.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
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
        viewModel.loadImage(uri)

        with(binding) {
            cardPickImage.visibility = View.GONE
            cardSizeBanner.visibility = View.VISIBLE
            cardPreview.visibility = View.VISIBLE
            cardMethod.visibility = View.VISIBLE
            cardOptions.visibility = View.VISIBLE
            btnCompress.visibility = View.VISIBLE

            imageOriginal.load(uri) { crossfade(true) }

            imageCompressed.visibility = View.GONE
            tvCompressedLabel.visibility = View.GONE
            viewDivider.visibility = View.GONE
            flDragHandle.visibility = View.GONE
            tvSlideHint.visibility = View.GONE

            cardProgress.visibility = View.GONE
        }
    }

    private fun updatePredictedSize(quality: Int) {
        val info = viewModel.imageInfo.value ?: return
        val predicted = (info.size * quality / 100L).coerceAtLeast(1L)
        val reduction = ((1f - predicted.toFloat() / info.size) * 100).toInt().coerceIn(0, 99)
        binding.tvPredictedSize.text = FileUtils.formatSize(predicted)
        binding.tvReductionBadge.text = "-$reduction%"
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        with(binding) {
                            tvFileName.text = info.name
                            tvFileSize.text = FileUtils.formatSize(info.size)
                            tvResolution.text = info.resolution
                            tvOriginalSize.text = FileUtils.formatSize(info.size)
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
                btnCompress.text = getString(R.string.btn_compress)
            }

            is CompressorViewModel.UiState.Loading -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = true
                tvProgress.text = getString(R.string.compressing)
                btnCompress.isEnabled = false
                btnCompress.text = getString(R.string.compressing)
            }

            is CompressorViewModel.UiState.Progress -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = false
                progressBar.progress = state.percent
                tvProgress.text = getString(R.string.quality_percent, state.percent)
                btnCancel.visibility = View.VISIBLE
                btnCompress.isEnabled = false
                btnCompress.text = getString(R.string.compressing)
            }

            is CompressorViewModel.UiState.Success -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnCompress.isEnabled = true
                btnCompress.text = getString(R.string.btn_compress)
                showResult(state.result)
                showCompareView(state.result.compressedUri)
            }

            is CompressorViewModel.UiState.Error -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnCompress.isEnabled = true
                btnCompress.text = getString(R.string.btn_compress)
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun showCompareView(compressedUri: Uri) = with(binding) {
        imageCompressed.load(compressedUri) { crossfade(true) }
        imageCompressed.visibility = View.VISIBLE
        tvCompressedLabel.visibility = View.VISIBLE
        viewDivider.visibility = View.VISIBLE
        flDragHandle.visibility = View.VISIBLE
        tvSlideHint.visibility = View.VISIBLE

        containerCompare.post { updateComparePosition(50) }
    }

    private fun showResult(result: CompressionResult) = with(binding) {
        tvOriginalSize.text = FileUtils.formatSize(result.originalSize)
        tvPredictedSize.text = FileUtils.formatSize(result.compressedSize)
        tvReductionBadge.text = "-${result.reductionPercent}%"

        nestedScrollView.smoothScrollTo(0, 0)

        Snackbar.make(root, R.string.compression_success, Snackbar.LENGTH_SHORT)
            .setAction(R.string.btn_share) {
                ShareUtils.shareImage(requireContext(), result.compressedUri)
            }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.toggleGroupMethod.clearOnButtonCheckedListeners()
        _binding = null
    }

    companion object {
        private const val METHOD_PERCENTAGE = 0
        private const val METHOD_TARGET_SIZE = 1
        private const val METHOD_PRESET = 2
    }
}
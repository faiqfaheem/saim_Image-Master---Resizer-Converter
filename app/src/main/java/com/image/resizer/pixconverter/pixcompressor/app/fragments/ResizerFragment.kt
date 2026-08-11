package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import coil.load
import com.google.android.material.chip.Chip
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentResizerBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.ResizeResult
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ImageResizer
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.ResizerViewModel
import kotlinx.coroutines.launch

class ResizerFragment : BaseFragment() {

    private var _binding: FragmentResizerBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ResizerViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    private var selectedUri: Uri? = null
    private var originalWidth: Int = 0
    private var originalHeight: Int = 0
    private var isModePercentage = true
    private var selectedPreset: ImageResizer.ResolutionPreset? = null

    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickMediaLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentResizerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupModeToggle()
        setupPercentageSlider()
        setupClickListeners()
        observeViewModel()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupModeToggle() = with(binding) {
        btnModePercentage.setOnClickListener { selectMode(percentage = true) }
        btnModePreset.setOnClickListener { selectMode(percentage = false) }
        selectMode(percentage = true)
    }

    private fun selectMode(percentage: Boolean) = with(binding) {
        isModePercentage = percentage

        val primaryColor = ContextCompat.getColor(requireContext(), R.color.primary_blue)
        val transparentColor = ContextCompat.getColor(requireContext(), android.R.color.transparent)
        val textColorPrimary = ContextCompat.getColor(requireContext(), android.R.color.white)
        val textColorSecondary = primaryColor

        if (percentage) {
            btnModePercentage.backgroundTintList = ColorStateList.valueOf(primaryColor)
            btnModePercentage.setTextColor(textColorPrimary)
            btnModePercentage.strokeWidth = 0

            btnModePreset.backgroundTintList = ColorStateList.valueOf(transparentColor)
            btnModePreset.setTextColor(textColorSecondary)
            btnModePreset.strokeWidth = (1 * resources.displayMetrics.density).toInt()
            btnModePreset.strokeColor = ColorStateList.valueOf(primaryColor)
        } else {
            btnModePreset.backgroundTintList = ColorStateList.valueOf(primaryColor)
            btnModePreset.setTextColor(textColorPrimary)
            btnModePreset.strokeWidth = 0

            btnModePercentage.backgroundTintList = ColorStateList.valueOf(transparentColor)
            btnModePercentage.setTextColor(textColorSecondary)
            btnModePercentage.strokeWidth = (1 * resources.displayMetrics.density).toInt()
            btnModePercentage.strokeColor = ColorStateList.valueOf(primaryColor)
        }

        panelPercentage.visibility = if (percentage) View.VISIBLE else View.GONE
        panelPreset.visibility = if (!percentage) View.VISIBLE else View.GONE

        if (percentage) {
            updatePercentPreview(sliderPercent.value.toInt())
        } else {
            tvSelectedPreset.visibility = if (selectedPreset != null) View.VISIBLE else View.GONE
        }
    }

    private fun setupPercentageSlider() = with(binding) {
        tvPercentValue.text = getString(R.string.quality_percent, sliderPercent.value.toInt())
        sliderPercent.addOnChangeListener { _, value, _ ->
            val percent = value.toInt()
            tvPercentValue.text = getString(R.string.quality_percent, percent)
            updatePercentPreview(percent)
        }
    }

    private fun updatePercentPreview(percent: Int) = with(binding) {
        if (originalWidth <= 0 || originalHeight <= 0) return
        val newW = (originalWidth * percent / 100f).toInt().coerceAtLeast(1)
        val newH = (originalHeight * percent / 100f).toInt().coerceAtLeast(1)
        tvPercentDimensionPreview.visibility = View.VISIBLE
        tvPercentDimensionPreview.text =
            getString(R.string.output_dimensions_preview, newW, newH)
    }

    private fun buildPresetChips(presets: List<ImageResizer.ResolutionPreset>) = with(binding) {
        layoutPresetChips.removeAllViews()
        val chipMargin = (6 * resources.displayMetrics.density).toInt()

        presets.forEach { preset ->
            val chip = Chip(requireContext()).apply {
                text = preset.label
                isCheckable = true
                isChecked = selectedPreset?.label == preset.label

                setOnCheckedChangeListener { _, checked ->
                    if (!checked) return@setOnCheckedChangeListener

                    (0 until layoutPresetChips.childCount).forEach { i ->
                        val sibling = layoutPresetChips.getChildAt(i) as? Chip
                        if (sibling != this) sibling?.isChecked = false
                    }

                    selectedPreset = preset
                    viewModel.setTargetDimensions(preset.width, preset.height)

                    tvSelectedPreset.visibility = View.VISIBLE
                    tvSelectedPreset.text = getString(
                        R.string.selected_preset, preset.label, preset.width, preset.height
                    )
                }
            }
            val params = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = chipMargin }

            chip.layoutParams = params
            layoutPresetChips.addView(chip)
        }
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImage() }
        tvChangeImage.setOnClickListener { pickImage() }

        switchAspect.setOnCheckedChangeListener { _, checked ->
            viewModel.setMaintainAspect(checked)
        }

        btnResize.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
            if (isModePercentage) {
                viewModel.resizeByPercent(uri, sliderPercent.value.toInt())
            } else {
                val preset = selectedPreset
                if (preset == null) {
                    Snackbar.make(root, R.string.select_preset_first, Snackbar.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                viewModel.setTargetDimensions(preset.width, preset.height)
                viewModel.resize(uri)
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
        selectedPreset = null

        with(binding) {
            cardPickImage.visibility = View.GONE
            cardPreview.visibility = View.VISIBLE
            cardMethod.visibility = View.VISIBLE
            btnResize.visibility = View.VISIBLE
            cardProgress.visibility = View.GONE
            tvSelectedPreset.visibility = View.GONE
            tvPercentDimensionPreview.visibility = View.GONE
            imagePreview.load(uri) { crossfade(true) }
        }

        for (i in 0 until binding.layoutPresetChips.childCount) {
            (binding.layoutPresetChips.getChildAt(i) as? Chip)?.isChecked = false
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
                        binding.tvFileName.text = info.name
                        binding.tvOriginalSize.text = FileUtils.formatSize(info.size)
                        binding.tvOriginalDimensions.text = info.resolution
                        if (isModePercentage) {
                            updatePercentPreview(binding.sliderPercent.value.toInt())
                        }
                    }
                }

                launch {
                    viewModel.presets.collect { presets ->
                        if (presets.isNotEmpty()) buildPresetChips(presets)
                    }
                }

                launch { viewModel.uiState.collect { handleUiState(it) } }
            }
        }
    }

    private fun handleUiState(state: ResizerViewModel.UiState) = with(binding) {
        when (state) {
            is ResizerViewModel.UiState.Idle -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnResize.isEnabled = true
                btnResize.text = getString(R.string.btn_resize)
            }
            is ResizerViewModel.UiState.Loading -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = true
                tvProgress.text = getString(R.string.resizing)
                btnResize.isEnabled = false
                btnResize.text = getString(R.string.resizing)
            }
            is ResizerViewModel.UiState.Progress -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = false
                progressBar.progress = state.percent
                tvProgress.text = getString(R.string.quality_percent, state.percent)
                btnCancel.visibility = View.VISIBLE
                btnResize.isEnabled = false
                btnResize.text = getString(R.string.resizing)
            }
            is ResizerViewModel.UiState.Success -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnResize.isEnabled = true
                btnResize.text = getString(R.string.btn_resize)
                showSuccessSnackbar(state.result)
            }
            is ResizerViewModel.UiState.Error -> {
                cardProgress.visibility = View.GONE
                btnCancel.visibility = View.GONE
                btnResize.isEnabled = true
                btnResize.text = getString(R.string.btn_resize)
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun showSuccessSnackbar(result: ResizeResult) {
        Snackbar.make(
            binding.root,
            getString(
                R.string.resize_success_detail,
                result.newDimensionsLabel, FileUtils.formatSize(result.resizedSize)
            ),
            Snackbar.LENGTH_LONG
        ).setAction(R.string.btn_share) {
            ShareUtils.shareImage(requireContext(), result.resizedUri)
        }.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
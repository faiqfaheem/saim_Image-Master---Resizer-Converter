package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentCropBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.CropResult
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.CropViewModel
import kotlinx.coroutines.launch

class CropImageFragment : BaseFragment() {
    private var _binding: FragmentCropBinding? = null
    private val binding get() = _binding!!
    private val viewModel: CropViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }
    private var selectedUri: Uri? = null
    private var currentRotation = 0f
    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCropBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupAspectChips()
        setupRotationControls()
        setupClickListeners()
        observeViewModel()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupAspectChips() = with(binding) {

        fun ifImageLoaded(block: () -> Unit) {
            if (selectedUri != null) block()
        }

        chipFree.setOnCheckedChangeListener { _, checked ->
            if (checked) ifImageLoaded { customCropView.clearAspectRatio() }
        }
        chipOriginal.setOnCheckedChangeListener { _, checked ->
            if (checked) ifImageLoaded {
                val info = viewModel.imageInfo.value
                if (info != null && info.width > 0 && info.height > 0) customCropView.setAspectRatio(
                    info.width.toFloat(),
                    info.height.toFloat()
                )
                else customCropView.clearAspectRatio()
            }
        }
        chipSquare.setOnCheckedChangeListener { _, checked ->
            if (checked) ifImageLoaded { customCropView.setAspectRatio(1f, 1f) }
        }
        chip169.setOnCheckedChangeListener { _, checked ->
            if (checked) ifImageLoaded { customCropView.setAspectRatio(16f, 9f) }
        }
        chip43.setOnCheckedChangeListener { _, checked ->
            if (checked) ifImageLoaded { customCropView.setAspectRatio(4f, 3f) }
        }
        chip32.setOnCheckedChangeListener { _, checked ->
            if (checked) ifImageLoaded { customCropView.setAspectRatio(3f, 2f) }
        }
        chip916.setOnCheckedChangeListener { _, checked ->
            if (checked) ifImageLoaded { customCropView.setAspectRatio(9f, 16f) }
        }
    }

    private fun setupRotationControls() = with(binding) {
        updateAngleBadge(0f)
        btnRotateCcw.setOnClickListener {
            currentRotation -= 90f
            customCropView.rotateBy(-90f)
            updateAngleBadge(currentRotation)
        }

        btnRotateCw.setOnClickListener {
            currentRotation += 90f
            customCropView.rotateBy(90f)
            updateAngleBadge(currentRotation)
        }

        btnFlipH.setOnClickListener { customCropView.flipHorizontally() }
        btnFlipV.setOnClickListener { customCropView.flipVertically() }

        btnResetRotation.setOnClickListener {
            resetTransforms()
        }

        sliderRotation.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            currentRotation = value
            customCropView.setImageRotation(value)
            updateAngleBadge(value)
        }
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImage() }

        btnCrop.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
            val bitmap = customCropView.getCroppedBitmap()
            if (bitmap == null) {
                Snackbar.make(root, R.string.crop_error, Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            viewModel.saveCroppedBitmap(bitmap, uri)
        }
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

    private fun onImageSelected(uri: Uri) {
        selectedUri = uri
        viewModel.loadImage(uri)

        with(binding) {
            cardPickImage.visibility = View.GONE
            customCropView.visibility = View.VISIBLE
            layoutControls.visibility = View.VISIBLE
            btnCrop.visibility = View.VISIBLE

            resetTransforms()
            customCropView.setImageUri(requireContext(), uri)
        }
    }

    private fun resetTransforms() = with(binding) {
        currentRotation = 0f
        sliderRotation.value = 0f
        updateAngleBadge(0f)

        customCropView.setImageRotation(0f)

        chipFree.isChecked = true
        customCropView.clearAspectRatio()
    }

    private fun updateAngleBadge(angle: Float) {
        binding.tvRotationAngle.text = getString(R.string.angle_format, angle.toInt())
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {

                launch { viewModel.uiState.collect { handleUiState(it) } }

                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        binding.chipOriginal.text = buildString {
                            append(getString(R.string.aspect_original))
                            if (info.width > 0 && info.height > 0) append(" (${info.width}:${info.height})")
                        }
                    }
                }
            }
        }
    }

    private fun handleUiState(state: CropViewModel.UiState) = with(binding) {
        when (state) {

            is CropViewModel.UiState.Idle -> {
                cardProgress.visibility = View.GONE
                btnCrop.isEnabled = true
                btnCrop.text = getString(R.string.btn_crop)
            }

            is CropViewModel.UiState.Loading -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = true
                tvProgress.text = getString(R.string.cropping)
                btnCrop.isEnabled = false
                btnCrop.text = getString(R.string.cropping)
            }

            is CropViewModel.UiState.Progress -> {
                cardProgress.visibility = View.VISIBLE
                progressBar.isIndeterminate = false
                progressBar.progress = state.percent
                tvProgress.text = getString(R.string.quality_percent, state.percent)
                btnCrop.isEnabled = false
                btnCrop.text = getString(R.string.cropping)
            }

            is CropViewModel.UiState.Success -> {
                cardProgress.visibility = View.GONE
                btnCrop.isEnabled = true
                btnCrop.text = getString(R.string.btn_crop)
                showSuccess(state.result)
            }

            is CropViewModel.UiState.Error -> {
                cardProgress.visibility = View.GONE
                btnCrop.isEnabled = true
                btnCrop.text = getString(R.string.btn_crop)
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun showSuccess(result: CropResult) {
        val msg = buildString {
            append(
                getString(
                    R.string.crop_success_detail, FileUtils.formatSize(result.croppedSize)
                )
            )
            if (result.dimensionsLabel.isNotEmpty()) append(" · ${result.dimensionsLabel}")
        }
        Snackbar.make(binding.root, msg, Snackbar.LENGTH_LONG).setAction(R.string.btn_share) {
            ShareUtils.shareImage(requireContext(), result.croppedUri)
        }.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
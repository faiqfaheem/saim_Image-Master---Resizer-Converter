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
import coil.load
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentRotateBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.RotateViewModel
import kotlinx.coroutines.launch

class RotateImageFragment : BaseFragment() {
    private var _binding: FragmentRotateBinding? = null
    private val binding get() = _binding!!
    private val viewModel: RotateViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }
    private var selectedUri: Uri? = null
    private var stepRotation = 0f
    private var fineRotation = 0f
    private var flipH = false
    private var flipV = false

    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentRotateBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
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

    private fun setupRotationControls() = with(binding) {
        updateAngleBadge()

        btnRotateCcw.setOnClickListener {
            stepRotation -= 90f
            applyTransformToPreview()
            updateAngleBadge()
        }
        btnRotateCw.setOnClickListener {
            stepRotation += 90f
            applyTransformToPreview()
            updateAngleBadge()
        }
        btnFlipH.setOnClickListener {
            flipH = !flipH
            applyTransformToPreview()
        }
        btnFlipV.setOnClickListener {
            flipV = !flipV
            applyTransformToPreview()
        }
        btnReset.setOnClickListener {
            resetTransforms()
        }
        sliderRotation.addOnChangeListener { _, value, fromUser ->
            if (!fromUser) return@addOnChangeListener
            fineRotation = value
            applyTransformToPreview()
            updateAngleBadge()
        }
    }

    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImage() }
        tvChangeImage.setOnClickListener { pickImage() }

        btnSave.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
            val totalAngle = stepRotation + fineRotation
            viewModel.saveRotated(uri, totalAngle, flipH, flipV)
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
        resetTransforms()

        with(binding) {
            cardPickImage.visibility = View.GONE
            framePreview.visibility = View.VISIBLE
            layoutControls.visibility = View.VISIBLE
            imagePreview.load(uri) { crossfade(true) }
        }
    }

    private fun resetTransforms() = with(binding) {
        stepRotation = 0f
        fineRotation = 0f
        flipH = false
        flipV = false
        sliderRotation.value = 0f
        updateAngleBadge()
        imagePreview.rotation = 0f
        imagePreview.scaleX = 1f
        imagePreview.scaleY = 1f
    }

    private fun applyTransformToPreview() = with(binding) {
        val totalAngle = stepRotation + fineRotation
        imagePreview.rotation = totalAngle
        imagePreview.scaleX = if (flipH) -1f else 1f
        imagePreview.scaleY = if (flipV) -1f else 1f
    }

    private fun updateAngleBadge() {
        val total = ((stepRotation + fineRotation) % 360f).toInt()
        binding.tvCurrentAngle.text = getString(R.string.angle_format, total)
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {

                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        binding.tvFileName.text = info.name
                        binding.tvFileInfo.text = buildString {
                            append(info.resolution)
                            append(" · ")
                            append(FileUtils.formatSize(info.size))
                        }
                    }
                }

                launch {
                    viewModel.uiState.collect { state ->
                        when (state) {
                            is RotateViewModel.UiState.Idle -> {
                                binding.layoutProgress.visibility = View.GONE
                                binding.btnSave.isEnabled = true
                                binding.btnSave.text = getString(R.string.btn_save_rotated)
                            }
                            is RotateViewModel.UiState.Loading -> {
                                binding.layoutProgress.visibility = View.VISIBLE
                                binding.progressBar.isIndeterminate = true
                                binding.tvProgress.text = getString(R.string.saving)
                                binding.btnSave.isEnabled = false
                                binding.btnSave.text = getString(R.string.saving)
                            }
                            is RotateViewModel.UiState.Success -> {
                                binding.layoutProgress.visibility = View.GONE
                                binding.btnSave.isEnabled = true
                                binding.btnSave.text = getString(R.string.btn_save_rotated)

                                binding.imagePreview.load(state.resultUri) { crossfade(true) }
                                resetTransforms()

                                Snackbar.make(binding.root, R.string.rotate_success,
                                    Snackbar.LENGTH_LONG).setAction(R.string.btn_share) {
                                    ShareUtils.shareImage(requireContext(), state.resultUri)
                                }.show()
                            }
                            is RotateViewModel.UiState.Error -> {
                                binding.layoutProgress.visibility = View.GONE
                                binding.btnSave.isEnabled = true
                                binding.btnSave.text = getString(R.string.btn_save_rotated)
                                Snackbar.make(binding.root, state.message, Snackbar.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
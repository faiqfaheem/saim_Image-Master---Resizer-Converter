package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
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
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentAspectRatioBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.AspectRatioViewModel
import kotlinx.coroutines.launch

class AspectRatioFragment : BaseFragment() {

    // ─── Binding ─────────────────────────────────────────────────────────────
    private var _binding: FragmentAspectRatioBinding? = null
    private val binding get() = _binding!!

    // ─── ViewModel ───────────────────────────────────────────────────────────
    private val viewModel: AspectRatioViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    // ─── State ───────────────────────────────────────────────────────────────
    private var selectedUri: Uri? = null
    private var originalWidth = 0
    private var originalHeight = 0
    private var targetRatioW = 1f
    private var targetRatioH = 1f
    private var isUpdatingInputs = false

    private enum class FillMode { BLACK, WHITE, BLUR }
    private var fillMode = FillMode.BLACK
    private var fillColor = Color.BLACK

    // ─── Media Pickers ───────────────────────────────────────────────────────
    private val pickMedia = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri -> uri?.let { onImageSelected(it) } }

    private val pickLegacy = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { onImageSelected(it) } }

    // ─── Lifecycle ───────────────────────────────────────────────────────────
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAspectRatioBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupChips()
        setupCustomInputs()
        setupFillSwatches()
        setupClickListeners()
        observeViewModel()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    // ─── Chips ───────────────────────────────────────────────────────────────
    private fun setupChips() = with(binding) {
        chipOriginal.setOnCheckedChangeListener { _, c ->
            if (c && originalWidth > 0 && originalHeight > 0) {
                applyRatio(originalWidth.toFloat(), originalHeight.toFloat())
            }
        }
        chipSquare.setOnCheckedChangeListener { _, c -> if (c) applyRatio(1f, 1f) }
        chip169.setOnCheckedChangeListener { _, c -> if (c) applyRatio(16f, 9f) }
        chip43.setOnCheckedChangeListener { _, c -> if (c) applyRatio(4f, 3f) }
        chip32.setOnCheckedChangeListener { _, c -> if (c) applyRatio(3f, 2f) }
        chip916.setOnCheckedChangeListener { _, c -> if (c) applyRatio(9f, 16f) }
        chip21.setOnCheckedChangeListener { _, c -> if (c) applyRatio(2f, 1f) }
    }

    // ─── Custom inputs ───────────────────────────────────────────────────────
    private fun setupCustomInputs() = with(binding) {
        etRatioW.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingInputs) return
                val w = s?.toString()?.toFloatOrNull() ?: return
                if (w > 0f) {
                    targetRatioW = w
                    updateOutputBadge()
                    uncheckAllChips()
                }
            }
        })

        etRatioH.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
            override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (isUpdatingInputs) return
                val h = s?.toString()?.toFloatOrNull() ?: return
                if (h > 0f) {
                    targetRatioH = h
                    updateOutputBadge()
                    uncheckAllChips()
                }
            }
        })

        btnApplyRatio.setOnClickListener {
            val w = etRatioW.text?.toString()?.toFloatOrNull()
            val h = etRatioH.text?.toString()?.toFloatOrNull()
            if (w != null && h != null && w > 0f && h > 0f) {
                applyRatio(w, h)
            } else {
                Snackbar.make(root, R.string.invalid_ratio, Snackbar.LENGTH_SHORT).show()
            }
        }
    }

    // ─── Fill swatches ───────────────────────────────────────────────────────
    private fun setupFillSwatches() = with(binding) {
        swatchBlack.setOnClickListener { setFillMode(FillMode.BLACK) }
        swatchWhite.setOnClickListener { setFillMode(FillMode.WHITE) }
        swatchBlur.setOnClickListener { setFillMode(FillMode.BLUR) }
        setFillMode(FillMode.BLACK)
    }

    private fun setFillMode(mode: FillMode) = with(binding) {
        fillMode = mode
        fillColor = when (mode) {
            FillMode.BLACK -> Color.BLACK
            FillMode.WHITE -> Color.WHITE
            FillMode.BLUR -> Color.BLACK
        }
        val sel = R.drawable.bg_swatch_selected
        val unsel = R.drawable.bg_tab_unselected
        swatchBlack.setBackgroundResource(if (mode == FillMode.BLACK) sel else unsel)
        swatchWhite.setBackgroundResource(if (mode == FillMode.WHITE) sel else unsel)
        swatchBlur.setBackgroundResource(if (mode == FillMode.BLUR) sel else unsel)
    }

    // ─── Click Listeners ─────────────────────────────────────────────────────
    private fun setupClickListeners() = with(binding) {
        cardPickImage.setOnClickListener { pickImage() }
        tvChangeImage.setOnClickListener { pickImage() }

        btnSave.setOnClickListener {
            val uri = selectedUri ?: return@setOnClickListener
            if (targetRatioW <= 0f || targetRatioH <= 0f) {
                Snackbar.make(root, R.string.invalid_ratio, Snackbar.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            viewModel.applyAspectRatio(
                sourceUri = uri,
                ratioW = targetRatioW,
                ratioH = targetRatioH,
                fillColor = fillColor,
                useBlur = fillMode == FillMode.BLUR
            )
        }
    }

    // ─── Image Selection ─────────────────────────────────────────────────────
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
            framePreview.visibility = View.VISIBLE
            layoutControls.visibility = View.VISIBLE
            layoutBottomButton.visibility = View.VISIBLE
            imagePreview.load(uri) { crossfade(true) }
            tvOutputBadge.visibility = View.GONE
            chipOriginal.isChecked = true
        }
    }

    // ─── Ratio helpers ───────────────────────────────────────────────────────
    private fun applyRatio(w: Float, h: Float) {
        targetRatioW = w
        targetRatioH = h
        isUpdatingInputs = true
        binding.etRatioW.setText(formatRatioValue(w))
        binding.etRatioH.setText(formatRatioValue(h))
        isUpdatingInputs = false
        updateOutputBadge()
    }

    private fun formatRatioValue(v: Float): String =
        if (v == v.toLong().toFloat()) v.toLong().toString() else v.toString()

    private fun updateOutputBadge() {
        if (originalWidth <= 0 || originalHeight <= 0 || targetRatioW <= 0f || targetRatioH <= 0f) return
        val targetRatio = targetRatioW / targetRatioH
        val origRatio = originalWidth.toFloat() / originalHeight
        val (outW, outH) = if (origRatio > targetRatio) {
            originalWidth to (originalWidth / targetRatio).toInt()
        } else {
            (originalHeight * targetRatio).toInt() to originalHeight
        }

        binding.tvOutputBadge.text = "$outW × $outH"
        binding.tvOutputBadge.visibility = View.VISIBLE
    }

    private fun uncheckAllChips() = with(binding) {
        chipGroupRatio.clearCheck()
    }

    // ─── ViewModel Observation ───────────────────────────────────────────────
    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {

                launch {
                    viewModel.imageInfo.collect { info ->
                        info ?: return@collect
                        originalWidth = info.width
                        originalHeight = info.height
                        binding.tvFileName.text = info.name
                        binding.tvOriginalDimensions.text = buildString {
                            append(info.resolution)
                            append(" · ")
                            append(FileUtils.formatSize(info.size))
                        }
                        targetRatioW = info.width.toFloat()
                        targetRatioH = info.height.toFloat()
                        updateOutputBadge()
                    }
                }

                launch {
                    viewModel.uiState.collect { state ->
                        when (state) {
                            is AspectRatioViewModel.UiState.Idle -> {
                                binding.layoutProgress.visibility = View.GONE
                                binding.btnSave.isEnabled = true
                                binding.btnSave.text = getString(R.string.btn_save_aspect)
                            }
                            is AspectRatioViewModel.UiState.Loading -> {
                                binding.layoutProgress.visibility = View.VISIBLE
                                binding.progressBar.isIndeterminate = true
                                binding.tvProgress.text = getString(R.string.saving)
                                binding.btnSave.isEnabled = false
                                binding.btnSave.text = getString(R.string.saving)
                            }
                            is AspectRatioViewModel.UiState.Success -> {
                                binding.layoutProgress.visibility = View.GONE
                                binding.btnSave.isEnabled = true
                                binding.btnSave.text = getString(R.string.btn_save_aspect)
                                binding.imagePreview.load(state.resultUri) { crossfade(true) }
                                Snackbar.make(binding.root, R.string.aspect_success, Snackbar.LENGTH_LONG)
                                    .setAction(R.string.btn_share) {
                                        ShareUtils.shareImage(requireContext(), state.resultUri)
                                    }.show()
                            }
                            is AspectRatioViewModel.UiState.Error -> {
                                binding.layoutProgress.visibility = View.GONE
                                binding.btnSave.isEnabled = true
                                binding.btnSave.text = getString(R.string.btn_save_aspect)
                                Snackbar.make(binding.root, state.message, Snackbar.LENGTH_LONG).show()
                            }
                        }
                    }
                }
            }
        }
    }

    // ─── Destroy ─────────────────────────────────────────────────────────────
    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
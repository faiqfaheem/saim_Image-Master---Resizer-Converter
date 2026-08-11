package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentSettingsBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SettingsViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    private var currentThemeMode: String? = null

    // Register Document Tree Picker for Folder Selection
    private val selectFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let { folderUri ->
            // Persist access permissions across reboots
            val takeFlags: Int = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION

            requireContext().contentResolver.takePersistableUriPermission(
                folderUri,
                takeFlags
            )

            // Convert Uri to readable path display name & save to ViewModel
            val displayPath = FileUtils.getFolderPathFromUri(requireContext(), folderUri)
            viewModel.saveSaveLocation(folderUri.toString(), displayPath)

            Snackbar.make(
                binding.root,
                getString(R.string.settings_saved),
                Snackbar.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSettingsBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupAppVersion()
        setupClickListeners()
        observeViewModel()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupAppVersion() {
        binding.tvAppVersion.text = getString(
            R.string.version_format, BuildConfig.VERSION_NAME
        )
    }

    private fun setupClickListeners() = with(binding) {
        toggleGroupTheme.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener

            val selectedTheme = when (checkedId) {
                R.id.btnThemeLight -> AppConstants.THEME_LIGHT
                R.id.btnThemeDark -> AppConstants.THEME_DARK
                else -> AppConstants.THEME_SYSTEM
            }

            if (currentThemeMode != selectedTheme) {
                currentThemeMode = selectedTheme
                viewModel.saveTheme(selectedTheme)
                applyTheme(selectedTheme)
            }
        }

        sliderQuality.addOnChangeListener { _, value, fromUser ->
            if (fromUser) {
                val quality = value.toInt()
                tvQualityValue.text = getString(R.string.quality_percent, quality)
                viewModel.saveQuality(quality)
            }
        }

        switchExif.setOnCheckedChangeListener { buttonView, checked ->
            if (buttonView.isPressed) {
                viewModel.saveKeepExif(checked)
            }
        }

        switchNotifications.setOnCheckedChangeListener { buttonView, checked ->
            if (buttonView.isPressed) {
                viewModel.saveNotificationsEnabled(checked)
            }
        }

        // Functional Save Location Picker
        btnSaveLocation.setOnClickListener {
            selectFolderLauncher.launch(null)
        }

        btnClearCache.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.clear_cache)
                .setMessage(R.string.clear_cache_confirm)
                .setPositiveButton(R.string.clear) { _, _ ->
                    viewModel.clearCache(requireContext())
                    Snackbar.make(root, R.string.cache_cleared, Snackbar.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        btnResetData.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.setting_reset)
                .setMessage(R.string.reset_confirm)
                .setPositiveButton(R.string.reset) { _, _ ->
                    viewModel.resetAllData()
                    Snackbar.make(root, R.string.reset_success, Snackbar.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }

        rowPrivacyPolicy.setOnClickListener {
            findNavController().navigate(R.id.action_settings_to_privacy_policy)
        }

        rowAbout.setOnClickListener {
            findNavController().navigate(R.id.action_settings_to_about)
        }
    }

    private fun applyTheme(theme: String) {
        val mode = when (theme) {
            AppConstants.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            AppConstants.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.settings.collect { settings ->
                        settings ?: return@collect

                        currentThemeMode = settings.theme
                        val targetButtonId = when (settings.theme) {
                            AppConstants.THEME_LIGHT -> R.id.btnThemeLight
                            AppConstants.THEME_DARK -> R.id.btnThemeDark
                            else -> R.id.btnThemeSystem
                        }
                        if (binding.toggleGroupTheme.checkedButtonId != targetButtonId) {
                            binding.toggleGroupTheme.check(targetButtonId)
                        }

                        val floatQuality = settings.compressionQuality.toFloat()
                        if (binding.sliderQuality.value != floatQuality) {
                            binding.sliderQuality.value = floatQuality
                        }
                        binding.tvQualityValue.text = getString(
                            R.string.quality_percent, settings.compressionQuality
                        )

                        if (binding.switchExif.isChecked != settings.keepExifMetadata) {
                            binding.switchExif.isChecked = settings.keepExifMetadata
                        }
                        if (binding.switchNotifications.isChecked != settings.notificationsEnabled) {
                            binding.switchNotifications.isChecked = settings.notificationsEnabled
                        }

                        binding.tvSaveLocation.text = settings.saveLocation
                            .ifEmpty { getString(R.string.default_location) }
                    }
                }
                launch {
                    viewModel.cacheSize.collect { size ->
                        binding.tvCacheSize.text = size
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.toggleGroupTheme.clearOnButtonCheckedListeners()
        _binding = null
    }
}
package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.activities.MainActivity
import com.image.resizer.pixconverter.pixcompressor.app.ads.ConsentManager
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentSettingsBinding
import com.image.resizer.pixconverter.pixcompressor.app.managers.ThemeManager
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.SettingsViewModel
import kotlinx.coroutines.launch

class SettingsFragment : BaseFragment() {

    private var _binding: FragmentSettingsBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SettingsViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }

    private var currentThemeMode: String = AppConstants.THEME_SYSTEM
    private var currentDefaultFormat: String = AppConstants.FORMAT_JPG
    private var currentFilenamePrefix: String = AppConstants.DEFAULT_FILENAME_PREFIX
    private var currentSaveLocation: String = ""
    private var isBindingState: Boolean = false

    private val selectFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        uri?.let { folderUri ->
            val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                requireContext().contentResolver.takePersistableUriPermission(folderUri, takeFlags)
            }
            val displayPath = FileUtils.getFolderPathFromUri(requireContext(), folderUri)
            viewModel.saveSaveLocation(folderUri.toString(), displayPath)
            Snackbar.make(binding.root, getString(R.string.settings_saved), Snackbar.LENGTH_SHORT).show()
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
        currentThemeMode = PaperUtils.getTheme()
        setupInsets()
        highlightTheme(currentThemeMode)
        setupClickListeners()
        observeViewModel()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupClickListeners() {
        with(binding) {
            btnMenu.setOnClickListener {
                (activity as? MainActivity)?.toggleDrawer()
            }

            // Segmented Theme Picker
            btnThemeSystem.setOnClickListener { selectTheme(AppConstants.THEME_SYSTEM) }
            btnThemeLight.setOnClickListener { selectTheme(AppConstants.THEME_LIGHT) }
            btnThemeDark.setOnClickListener { selectTheme(AppConstants.THEME_DARK) }

            // Quality Slider + Quick Chips
            sliderQuality.addOnChangeListener { _, value, fromUser ->
                val q = value.toInt()
                tvQualityValue.text = getString(R.string.quality_percent, q)
                highlightQualityChip(q)
                if (fromUser && !isBindingState) {
                    viewModel.saveQuality(q)
                }
            }
            listOf(
                chipQuality60 to 60,
                chipQuality80 to 80,
                chipQuality90 to 90,
                chipQuality100 to 100
            ).forEach { (chip, q) ->
                chip.setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    sliderQuality.value = q.toFloat()
                    viewModel.saveQuality(q)
                }
            }

            // Segmented Default Format Picker (JPG · PNG · WEBP · AVIF)
            btnFormatJpg.setOnClickListener { selectDefaultFormat("JPG") }
            btnFormatPng.setOnClickListener { selectDefaultFormat("PNG") }
            btnFormatWebp.setOnClickListener { selectDefaultFormat("WEBP") }
            btnFormatAvif.setOnClickListener { selectDefaultFormat("AVIF") }

            // Filename Prefix (whole row + button)
            val editPrefixAction = View.OnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                showFilenamePrefixDialog()
            }
            rowFilenamePrefix.setOnClickListener(editPrefixAction)
            btnEditPrefix.setOnClickListener(editPrefixAction)

            // EXIF Switch (reliable state-guarded listener + whole row toggle)
            rowKeepExif.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                switchExif.toggle()
            }
            switchExif.setOnCheckedChangeListener { _, checked ->
                if (!isBindingState) {
                    viewModel.saveKeepExif(checked)
                }
            }

            // Notifications Switch (reliable state-guarded listener + whole row toggle)
            rowNotifications.setOnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                switchNotifications.toggle()
            }
            switchNotifications.setOnCheckedChangeListener { _, checked ->
                if (!isBindingState) {
                    viewModel.saveNotificationsEnabled(checked)
                }
            }

            // Save Location (Change or Reset to Default)
            val saveLocAction = View.OnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (currentSaveLocation.isNotEmpty()) {
                    val options = arrayOf(
                        getString(R.string.change),
                        getString(R.string.setting_reset_default_folder)
                    )
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle(R.string.setting_save_location)
                        .setItems(options) { _, which ->
                            if (which == 0) {
                                selectFolderLauncher.launch(null)
                            } else {
                                viewModel.resetSaveLocation()
                                Snackbar.make(root, R.string.settings_saved, Snackbar.LENGTH_SHORT).show()
                            }
                        }
                        .show()
                } else {
                    selectFolderLauncher.launch(null)
                }
            }
            rowSaveLocation.setOnClickListener(saveLocAction)
            btnSaveLocation.setOnClickListener(saveLocAction)

            // Clear Recent History
            val clearRecentAction = View.OnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                if (viewModel.recentCount.value == 0) {
                    Snackbar.make(root, R.string.setting_recent_empty, Snackbar.LENGTH_SHORT).show()
                    return@OnClickListener
                }
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.setting_clear_recent)
                    .setMessage(R.string.setting_clear_recent_confirm)
                    .setPositiveButton(R.string.clear) { _, _ ->
                        viewModel.clearRecentHistory()
                        Snackbar.make(root, R.string.setting_recent_cleared, Snackbar.LENGTH_SHORT).show()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            rowClearRecent.setOnClickListener(clearRecentAction)
            btnClearRecent.setOnClickListener(clearRecentAction)

            // Clear Cache
            val clearCacheAction = View.OnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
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
            rowClearCache.setOnClickListener(clearCacheAction)
            btnClearCache.setOnClickListener(clearCacheAction)

            // Reset All Settings & Stats (preserves onboarding/privacy, resets live theme AFTER disk write)
            val resetAction = View.OnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.setting_reset)
                    .setMessage(R.string.reset_confirm)
                    .setPositiveButton(R.string.reset) { _, _ ->
                        viewModel.resetAllData {
                            if (!isAdded || _binding == null) return@resetAllData
                            currentThemeMode = AppConstants.THEME_SYSTEM
                            highlightTheme(AppConstants.THEME_SYSTEM)
                            ThemeManager.applyTheme(AppConstants.THEME_SYSTEM)
                            Snackbar.make(binding.root, R.string.reset_success, Snackbar.LENGTH_SHORT).show()
                        }
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            rowResetData.setOnClickListener(resetAction)
            btnResetData.setOnClickListener(resetAction)

            // Google UMP Privacy Options (required when EEA/UK privacy options are applicable)
            val privacyRequired = ConsentManager.isPrivacyOptionsRequired(requireContext())
            rowAdPrivacy.visibility = if (privacyRequired) View.VISIBLE else View.GONE
            dividerAdPrivacy.visibility = if (privacyRequired) View.VISIBLE else View.GONE
            val adPrivacyAction = View.OnClickListener {
                it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                ConsentManager.showPrivacyOptionsForm(requireActivity())
            }
            rowAdPrivacy.setOnClickListener(adPrivacyAction)
            btnAdPrivacy.setOnClickListener(adPrivacyAction)
        }
    }

    private fun selectTheme(theme: String) {
        binding.root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        highlightTheme(theme)
        currentThemeMode = theme
        // Write synchronously BEFORE ThemeManager.applyTheme() triggers Activity.recreate()
        viewModel.saveThemeSync(theme)
        ThemeManager.applyTheme(theme)
    }

    private fun highlightTheme(theme: String) {
        val inactive = resolveThemeColor(R.attr.colorTextSecondary)
        with(binding) {
            listOf(
                btnThemeSystem to AppConstants.THEME_SYSTEM,
                btnThemeLight to AppConstants.THEME_LIGHT,
                btnThemeDark to AppConstants.THEME_DARK
            ).forEach { (view, t) ->
                val sel = t == theme
                if (sel) view.setBackgroundResource(R.drawable.bg_segment_active_pill) else view.background = null
                view.setTextColor(if (sel) Color.WHITE else inactive)
            }
        }
    }

    private fun selectDefaultFormat(fmt: String) {
        binding.root.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        highlightDefaultFormat(fmt)
        if (currentDefaultFormat != fmt) {
            currentDefaultFormat = fmt
            viewModel.saveDefaultFormat(fmt)
            updatePrefixPreview()
        }
    }

    private fun highlightDefaultFormat(fmt: String) {
        val inactive = resolveThemeColor(R.attr.colorTextSecondary)
        with(binding) {
            listOf(
                btnFormatJpg to "JPG",
                btnFormatPng to "PNG",
                btnFormatWebp to "WEBP",
                btnFormatAvif to "AVIF"
            ).forEach { (view, f) ->
                val sel = f.equals(fmt, ignoreCase = true)
                if (sel) view.setBackgroundResource(R.drawable.bg_segment_active_pill) else view.background = null
                view.setTextColor(if (sel) Color.WHITE else inactive)
            }
        }
    }

    private fun highlightQualityChip(quality: Int) {
        val primary = resolveThemeColor(com.google.android.material.R.attr.colorPrimary)
        val textPrimary = resolveThemeColor(R.attr.colorTextPrimary)
        with(binding) {
            listOf(
                chipQuality60 to 60,
                chipQuality80 to 80,
                chipQuality90 to 90,
                chipQuality100 to 100
            ).forEach { (chip, q) ->
                val sel = q == quality
                chip.setBackgroundResource(
                    if (sel) R.drawable.bg_preset_card_selected else R.drawable.bg_preset_card_unselected
                )
                chip.setTextColor(if (sel) primary else textPrimary)
            }
        }
    }

    private fun updatePrefixPreview() {
        val ext = when (currentDefaultFormat.uppercase()) {
            "PNG" -> "png"
            "WEBP" -> "webp"
            "AVIF" -> "avif"
            else -> "jpg"
        }
        binding.tvFilenamePrefixValue.text = "${currentFilenamePrefix}_photo.$ext"
    }

    private fun showFilenamePrefixDialog() {
        val ctx = requireContext()
        val container = FrameLayout(ctx).apply {
            val padH = (20 * resources.displayMetrics.density).toInt()
            val padTop = (12 * resources.displayMetrics.density).toInt()
            setPadding(padH, padTop, padH, 0)
        }
        val til = TextInputLayout(ctx, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = getString(R.string.setting_filename_prefix_hint)
            helperText = getString(R.string.setting_filename_prefix_helper)
        }
        val input = TextInputEditText(til.context).apply {
            setText(currentFilenamePrefix)
            setSelection(text?.length ?: 0)
            isSingleLine = true
            filters = arrayOf(InputFilter.LengthFilter(20))
        }
        til.addView(input)
        container.addView(til)

        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.setting_filename_prefix)
            .setView(container)
            .setPositiveButton(R.string.save) { _, _ ->
                viewModel.saveFilenamePrefix(input.text?.toString().orEmpty())
                Snackbar.make(binding.root, R.string.settings_saved, Snackbar.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.settings.collect { settings ->
                        settings ?: return@collect
                        isBindingState = true

                        currentThemeMode = settings.theme
                        highlightTheme(settings.theme)

                        val q = settings.compressionQuality.coerceIn(10, 100)
                        if (binding.sliderQuality.value != q.toFloat()) {
                            binding.sliderQuality.value = q.toFloat()
                        }
                        binding.tvQualityValue.text = getString(R.string.quality_percent, q)
                        highlightQualityChip(q)

                        currentDefaultFormat = settings.defaultFormat.uppercase()
                        highlightDefaultFormat(currentDefaultFormat)

                        currentFilenamePrefix = settings.filenamePrefix
                        updatePrefixPreview()

                        if (binding.switchExif.isChecked != settings.keepExifMetadata) {
                            binding.switchExif.isChecked = settings.keepExifMetadata
                        }
                        if (binding.switchNotifications.isChecked != settings.notificationsEnabled) {
                            binding.switchNotifications.isChecked = settings.notificationsEnabled
                        }

                        currentSaveLocation = settings.saveLocation
                        binding.tvSaveLocation.text = settings.saveLocation
                            .ifEmpty { getString(R.string.default_location) }

                        isBindingState = false
                    }
                }
                launch {
                    viewModel.cacheSize.collect { size ->
                        binding.tvCacheSize.text = size
                    }
                }
                launch {
                    viewModel.recentCount.collect { count ->
                        binding.tvRecentHistoryCount.text = if (count == 0) {
                            getString(R.string.setting_recent_empty)
                        } else {
                            getString(R.string.setting_recent_items, count)
                        }
                    }
                }
                launch {
                    viewModel.savedSpaceLabel.collect { saved ->
                        binding.tvSettingsSavedTotal.text = getString(R.string.settings_saved_banner, saved)
                    }
                }
                launch {
                    viewModel.processedCount.collect { count ->
                        binding.tvSettingsProcessedCount.text = getString(R.string.settings_processed_banner, count)
                    }
                }
            }
        }
    }

    private fun resolveThemeColor(attrRes: Int): Int {
        val typedValue = TypedValue()
        requireContext().theme.resolveAttribute(attrRes, typedValue, true)
        return typedValue.data
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}

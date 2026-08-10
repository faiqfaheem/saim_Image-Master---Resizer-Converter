package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.navigation.fragment.findNavController
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentAboutBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import androidx.core.net.toUri
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper

class AboutFragment : BaseFragment() {

    private var _binding: FragmentAboutBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentAboutBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupContent()
        setupClickListeners()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
    }

    private fun setupContent() {
        binding.tvVersion.text = getString(R.string.version_format, BuildConfig.VERSION_NAME)

        runCatching {
            binding.tvTotalCompressed.text = PaperUtils.getTotalCompressed().toString()
            binding.tvTotalConverted.text  = PaperUtils.getTotalConverted().toString()
            binding.tvTotalSaved.text      = FileUtils.formatSize(PaperUtils.getTotalSavedSpace())
        }.onFailure {
            binding.tvTotalCompressed.text = "0"
            binding.tvTotalConverted.text  = "0"
            binding.tvTotalSaved.text      = "0 B"
        }
    }

    private fun setupClickListeners() = with(binding) {
        rowRateUs.setOnClickListener   { openPlayStore() }
        rowShareApp.setOnClickListener { ShareUtils.shareApp(requireContext()) }
        rowPrivacy.setOnClickListener  {
            runCatching {
                findNavController().navigate(R.id.privacyPolicyFragment)
            }.onFailure {
                openUrl(AppConstants.PRIVACY_POLICY_URL)
            }
        }
    }

    private fun openPlayStore() {
        val pkg = requireContext().packageName
        try {
            startActivity(Intent(Intent.ACTION_VIEW, "market://details?id=$pkg".toUri()))
        } catch (_: Exception) {
            openUrl("https://play.google.com/store/apps/details?id=$pkg")
        }
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
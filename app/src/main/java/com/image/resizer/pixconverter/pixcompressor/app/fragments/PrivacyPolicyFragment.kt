package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.navigation.fragment.findNavController
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentPrivacyPolicyBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils

class PrivacyPolicyFragment : BaseFragment() {

    private var _binding: FragmentPrivacyPolicyBinding? = null
    private val binding get() = _binding!!

    private val showButtons by lazy {
        arguments?.getBoolean("showButtons", false) ?: false
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentPrivacyPolicyBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupButtons()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() {
        if (showButtons) {
            binding.toolbar.navigationIcon = null
        } else {
            binding.toolbar.setNavigationOnClickListener {
                if (isAdded) runCatching { findNavController().navigateUp() }
            }
        }
    }

    private fun setupButtons() {
        with(binding) {
            if (!showButtons) {
                btnAccept.visibility = View.GONE
                btnDecline.visibility = View.GONE
                return
            }

            btnAccept.visibility = View.VISIBLE
            btnDecline.visibility = View.VISIBLE

            btnAccept.setOnClickListener {
                runCatching { PaperUtils.setPrivacyAccepted(true) }
                if (isAdded) {
                    runCatching {
                        findNavController().navigate(
                            com.image.resizer.pixconverter.pixcompressor.app.R.id.action_privacy_to_home
                        )
                    }
                }
            }

            btnDecline.setOnClickListener {
                requireActivity().finish()
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
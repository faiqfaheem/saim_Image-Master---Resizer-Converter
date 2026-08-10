package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AlertDialog
import androidx.core.net.toUri
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.adapters.RecentFilesAdapter
import com.image.resizer.pixconverter.pixcompressor.app.adapters.ToolsAdapter
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentHomeBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.models.ToolItem
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.HomeViewModel
import kotlinx.coroutines.launch

class HomeFragment : BaseFragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!
    private val viewModel: HomeViewModel by viewModels {
        SavedStateViewModelFactory(requireActivity().application, this)
    }
    private lateinit var toolsAdapter: ToolsAdapter
    private lateinit var recentAdapter: RecentFilesAdapter
    private var privacyDialog: AlertDialog? = null

    private val toolItems: List<ToolItem> by lazy {
        listOf(
            ToolItem(
                iconRes = R.drawable.ic_compress,
                titleRes = R.string.tool_compressor_title,
                subTitleRes = R.string.tool_compressor_sub,
                navActionId = R.id.action_home_to_compressor
            ),
            ToolItem(
                iconRes = R.drawable.ic_convert,
                titleRes = R.string.tool_converter_title,
                subTitleRes = R.string.tool_converter_sub,
                navActionId = R.id.action_home_to_converter
            ),
            ToolItem(
                iconRes = R.drawable.ic_resize,
                titleRes = R.string.tool_resizer_title,
                subTitleRes = R.string.tool_resizer_sub,
                navActionId = R.id.action_home_to_resizer
            ),
            ToolItem(
                iconRes = R.drawable.ic_crop,
                titleRes = R.string.tool_crop_title,
                subTitleRes = R.string.tool_crop_sub,
                navActionId = R.id.action_home_to_crop
            ),
            ToolItem(
                iconRes = R.drawable.ic_rotate,
                titleRes = R.string.tool_rotate_title,
                subTitleRes = R.string.tool_rotate_sub,
                navActionId = R.id.action_home_to_rotate
            ),
            ToolItem(
                iconRes = R.drawable.ic_aspect_ratio,
                titleRes = R.string.tool_aspect_title,
                subTitleRes = R.string.tool_aspect_sub,
                navActionId = R.id.action_home_to_aspect_ratio
            )
        )
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyWindowInsets()
        setupToolsRecyclerView()
        setupRecentFilesRecyclerView()
        setupClickListeners()
        setupSearchListener()
        observeViewModel()

        if (viewModel.shouldShowPrivacyDialog()) {
            showPrivacyDialog()
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun applyWindowInsets() {
        binding.toolbar.applyStatusBarInsets()
    }
    private fun setupToolsRecyclerView() {
        toolsAdapter = ToolsAdapter { tool ->
            findNavController().navigate(tool.navActionId)
        }
        binding.rvTools.apply {
            layoutManager = GridLayoutManager(requireContext(), 2)
            adapter = toolsAdapter
            isNestedScrollingEnabled = false
            setHasFixedSize(true)
        }
        toolsAdapter.submitList(toolItems)
    }

    private fun setupRecentFilesRecyclerView() {
        recentAdapter = RecentFilesAdapter(
            onShare = { file ->
                ShareUtils.shareImage(
                    requireContext(),
                    file.uri.toUri()
                )
            },
            onDelete = { file ->
                viewModel.deleteRecentFile(file)
            },
            onClick = { file -> openImage(file) }
        )
        binding.rvRecentFiles.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = recentAdapter
            isNestedScrollingEnabled = false
            setHasFixedSize(false)
        }
    }

    private fun openImage(file: RecentFile) {
        val uri = file.uri.toUri()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }

    private fun setupClickListeners() = with(binding) {
        ivSearch.setOnClickListener {
            openSearch()
        }

        ivCloseSearch.setOnClickListener {
            closeSearch()
        }

        cardBatch.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_batch)
        }

        tvViewAll.setOnClickListener {
            findNavController().navigate(R.id.action_home_to_recent_files)
        }
    }

    private fun setupSearchListener() {
        binding.etSearch.doOnTextChanged { text, _, _, _ ->
            filterTools(text?.toString())
        }
    }

    private fun openSearch() = with(binding) {
        layoutHeaderTitle.visibility = View.GONE
        layoutSearch.visibility = View.VISIBLE
        etSearch.requestFocus()

        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeSearch() = with(binding) {
        etSearch.text?.clear()
        filterTools(null)
        layoutSearch.visibility = View.GONE
        layoutHeaderTitle.visibility = View.VISIBLE

        val imm = requireContext().getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.hideSoftInputFromWindow(etSearch.windowToken, 0)
    }

    private fun filterTools(query: String?) {
        if (query.isNullOrBlank()) {
            toolsAdapter.submitList(toolItems)
            return
        }

        val filteredList = toolItems.filter { item ->
            val title = getString(item.titleRes)
            val subtitle = getString(item.subTitleRes)
            title.contains(query, ignoreCase = true) || subtitle.contains(query, ignoreCase = true)
        }

        toolsAdapter.submitList(filteredList)
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.recentFiles.collect { files ->
                        if (files.isEmpty()) {
                            binding.layoutEmptyRecent.visibility = View.VISIBLE
                            binding.rvRecentFiles.visibility = View.GONE
                            binding.tvViewAll.visibility = View.GONE
                        } else {
                            binding.layoutEmptyRecent.visibility = View.GONE
                            binding.rvRecentFiles.visibility = View.VISIBLE
                            binding.tvViewAll.visibility = View.VISIBLE
                            recentAdapter.submitList(files.take(3))
                        }
                    }
                }
            }
        }
    }
    private fun showPrivacyDialog() {
        privacyDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.privacy_policy_title)
            .setMessage(R.string.privacy_policy_summary)
            .setCancelable(false)
            .setPositiveButton(R.string.accept) { _, _ ->
                viewModel.onPrivacyAccepted()
            }
            .setNegativeButton(R.string.view_policy) { _, _ ->
                viewModel.onPrivacyAccepted()
                findNavController().navigate(R.id.action_home_to_privacy_policy)
            }
            .show()
    }

    override fun onDestroyView() {
        privacyDialog?.dismiss()
        privacyDialog = null
        binding.rvTools.adapter = null
        binding.rvRecentFiles.adapter = null
        super.onDestroyView()
        _binding = null
    }
}
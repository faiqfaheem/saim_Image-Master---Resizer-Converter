package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.adapters.RecentFilesAdapter
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentRecentFilesBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.RecentFilesViewModel
import kotlinx.coroutines.launch
import androidx.core.net.toUri
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper

class RecentFilesFragment : Fragment() {
    private var _binding: FragmentRecentFilesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: RecentFilesViewModel by viewModels()
    private lateinit var adapter: RecentFilesAdapter

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRecentFilesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupInsets()
        setupToolbar()
        setupRecyclerView()
        setupSearch()
        setupSortMenu()
        observeViewModel()
        viewModel.loadFiles()
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadFiles()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
    }

    private fun setupToolbar() = with(binding) {
        toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.menu_clear_all -> {
                    confirmClearAll()
                    true
                }
                else -> false
            }
        }
    }

    private fun setupRecyclerView() {
        adapter = RecentFilesAdapter(
            onShare = { file ->
                ShareUtils.shareImage(requireContext(), file.uri.toUri())
            },
            onDelete = { file ->
                viewModel.deleteFile(file)
                Snackbar.make(binding.root, R.string.file_deleted, Snackbar.LENGTH_SHORT).show()
            },
            onClick = { file -> openImage(file) }
        )
        binding.rvRecentFiles.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@RecentFilesFragment.adapter
            setHasFixedSize(false)
        }
    }

    private fun setupSearch() {
        binding.etSearch.doOnTextChanged { text, _, _, _ ->
            viewModel.search(text?.toString() ?: "")
        }
    }

    private fun setupSortMenu() = with(binding) {
        chipSortDate.setOnClickListener {
            viewModel.sortByDate(ascending = false)
        }
        chipSortSize.setOnClickListener {
            viewModel.sortBySize(ascending = false)
        }
    }
    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { state ->
                    handleState(state)
                }
            }
        }
    }

    private fun handleState(state: RecentFilesViewModel.UiState) = with(binding) {
        when (state) {
            is RecentFilesViewModel.UiState.Idle,
            is RecentFilesViewModel.UiState.Loading -> {
                progressBar.isVisible = true
                rvRecentFiles.isVisible = false
                layoutEmpty.isVisible = false
            }
            is RecentFilesViewModel.UiState.Loaded -> {
                progressBar.isVisible = false
                rvRecentFiles.isVisible = true
                layoutEmpty.isVisible = false
                adapter.submitList(state.files)
                tvFileCount.text = resources.getQuantityString(
                    R.plurals.file_count, state.files.size, state.files.size
                )
            }
            is RecentFilesViewModel.UiState.Empty -> {
                progressBar.isVisible = false
                rvRecentFiles.isVisible = false
                layoutEmpty.isVisible = true
                tvFileCount.text = getString(R.string.no_recent_files)
            }
            is RecentFilesViewModel.UiState.Error -> {
                progressBar.isVisible = false
                rvRecentFiles.isVisible = false
                layoutEmpty.isVisible = true
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }
    fun openImage(file: RecentFile) {
        val uri = file.uri.toUri()
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
    }
    private fun confirmClearAll() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clear_all)
            .setMessage(R.string.clear_all_confirm)
            .setPositiveButton(R.string.clear) { _, _ -> viewModel.clearAll() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onDestroyView() {
        binding.rvRecentFiles.adapter = null
        super.onDestroyView()
        _binding = null
    }
}
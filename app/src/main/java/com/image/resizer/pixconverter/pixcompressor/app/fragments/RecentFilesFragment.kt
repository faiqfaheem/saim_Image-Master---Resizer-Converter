package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.net.Uri
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.core.widget.doOnTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.activities.MainActivity
import com.image.resizer.pixconverter.pixcompressor.app.adapters.RecentFilesAdapter
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentRecentFilesBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.RecentFile
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.RecentFilePreviewBottomSheet
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.RecentFilesViewModel
import kotlinx.coroutines.launch

class RecentFilesFragment : Fragment() {
    private var _binding: FragmentRecentFilesBinding? = null
    private val binding get() = _binding!!
    private val viewModel: RecentFilesViewModel by viewModels()
    private lateinit var adapter: RecentFilesAdapter

    private var isGridMode = false
    private var isSavedMode = false
    private val selectedIds = linkedSetOf<Long>()
    private var visibleFiles: List<RecentFile> = emptyList()
    private var loadedNativeAd: NativeAd? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentRecentFilesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        isSavedMode = arguments?.getBoolean("savedMode", false) == true
        viewModel.isSavedFilesMode = isSavedMode
        setupInsets()
        setupToolbar()
        setupSelectionBar()
        setupRecyclerView()
        setupSearch()
        setupFiltersAndSort()
        observeViewModel()
        viewModel.loadFiles()
        loadListNativeAd()
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadFiles()
    }

    private fun setupInsets() {
        InsetsHelper.applyStatusBar(binding.appBarLayout)
        InsetsHelper.applyNavigationBar(binding.rvRecentFiles)
    }

    private fun setupToolbar() = with(binding) {
        val customTitle = arguments?.getString("toolbarTitle")?.takeIf { it.isNotBlank() }
        tvToolbarTitle.text = customTitle
            ?: getString(if (isSavedMode) R.string.home_saved_files_title else R.string.title_recent_files)
        tvFileCount.text = getString(
            if (isSavedMode) R.string.saved_files_subtitle else R.string.recent_subtitle
        )

        btnMenu.setOnClickListener {
            (activity as? MainActivity)?.toggleDrawer()
        }
        btnToggleLayout.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            isGridMode = !isGridMode
            applyLayoutMode()
        }
        btnClearAll.setOnClickListener {
            confirmClearAll()
        }
        btnEmptyOpenTool.setOnClickListener {
            runCatching { findNavController().navigate(R.id.compressorFragment) }
        }
    }

    private fun setupSelectionBar() = with(binding) {
        btnCloseSelection.setOnClickListener { clearSelection() }

        btnSelectAll.setOnClickListener {
            if (selectedIds.size == visibleFiles.size) {
                clearSelection()
            } else {
                selectedIds.clear()
                visibleFiles.forEach { selectedIds.add(it.id) }
                refreshSelectionUi()
            }
        }

        btnShareSelected.setOnClickListener {
            val targets = visibleFiles.filter { it.id in selectedIds }
            if (targets.isEmpty()) return@setOnClickListener
            val ctx = requireContext()
            if (targets.size == 1) {
                val f = targets.first()
                val uri = f.uri.toUri()
                ShareUtils.shareImage(ctx, uri, ShareUtils.detectMimeType(ctx, uri, f.name))
            } else {
                val uris = ArrayList<Uri>(targets.map { it.uri.toUri() })
                val hasPdf = targets.any { ShareUtils.isPdfFile(ctx, it.uri.toUri(), it.name) }
                ShareUtils.shareImages(ctx, uris, if (hasPdf) "*/*" else "image/*")
            }
            clearSelection()
        }

        btnDeleteSelected.setOnClickListener {
            val count = selectedIds.size
            if (count == 0) return@setOnClickListener
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.recent_delete_selected_title, count))
                .setMessage(R.string.recent_delete_selected_msg)
                .setPositiveButton(R.string.delete) { _, _ ->
                    val idsCopy = selectedIds.toSet()
                    clearSelection()
                    viewModel.deleteFilesByIds(idsCopy)
                    Snackbar.make(binding.root, R.string.file_deleted, Snackbar.LENGTH_SHORT).show()
                }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun setupRecyclerView() {
        adapter = RecentFilesAdapter(
            onShare = { file ->
                val uri = file.uri.toUri()
                val mime = ShareUtils.detectMimeType(requireContext(), uri, file.name)
                ShareUtils.shareImage(requireContext(), uri, mime)
            },
            onDelete = { file ->
                viewModel.deleteFile(file)
                Snackbar.make(binding.root, R.string.file_deleted, Snackbar.LENGTH_SHORT).show()
            },
            onClick = { file ->
                if (selectedIds.isNotEmpty()) {
                    toggleSelect(file)
                } else {
                    RecentFilePreviewBottomSheet.show(this, file)
                }
            },
            onLongClick = { file ->
                binding.rvRecentFiles.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                toggleSelect(file)
            }
        )
        binding.rvRecentFiles.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = this@RecentFilesFragment.adapter
            setHasFixedSize(false)
        }
    }

    private fun applyLayoutMode() = with(binding) {
        adapter.isGridMode = isGridMode
        rvRecentFiles.layoutManager = if (isGridMode) {
            GridLayoutManager(requireContext(), 2).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int =
                        if (adapter.isAdPosition(position)) 2 else 1
                }
            }
        } else {
            LinearLayoutManager(requireContext())
        }
        val padH = resources.getDimensionPixelSize(
            if (isGridMode) com.intuit.sdp.R.dimen._10sdp else com.intuit.sdp.R.dimen._14sdp
        )
        rvRecentFiles.setPadding(padH, rvRecentFiles.paddingTop, padH, rvRecentFiles.paddingBottom)
        btnToggleLayout.setImageResource(
            if (isGridMode) R.drawable.ic_nav_recent else R.drawable.ic_grid
        )
    }

    private fun toggleSelect(file: RecentFile) {
        if (file.id in selectedIds) selectedIds.remove(file.id) else selectedIds.add(file.id)
        refreshSelectionUi()
    }

    private fun clearSelection() {
        selectedIds.clear()
        refreshSelectionUi()
    }

    private fun refreshSelectionUi() = with(binding) {
        adapter.setSelection(selectedIds.toSet())
        val active = selectedIds.isNotEmpty()
        cardSelectionBar.isVisible = active
        if (active) {
            tvSelectionCount.text = getString(R.string.recent_selected_count, selectedIds.size)
            btnSelectAll.text = if (selectedIds.size == visibleFiles.size) {
                getString(R.string.recent_deselect_all)
            } else {
                getString(R.string.recent_select_all)
            }
        }
    }

    private fun setupSearch() {
        binding.etSearch.doOnTextChanged { text, _, _, _ ->
            viewModel.search(text?.toString() ?: "")
        }
    }

    private fun setupFiltersAndSort() = with(binding) {
        if (isSavedMode) {
            chipFilterCompress.isVisible = false
            chipFilterConvert.isVisible = false
            chipFilterResize.isVisible = false
            chipFilterCrop.isVisible = false
            chipFilterRotate.isVisible = false
            chipFilterAspect.isVisible = false
        }
        chipFilterAll.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.filterByType(null)
        }
        chipFilterCompress.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.filterByType(RecentFile.OperationType.COMPRESS)
        }
        chipFilterConvert.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.filterByType(RecentFile.OperationType.CONVERT)
        }
        chipFilterResize.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.filterByType(RecentFile.OperationType.RESIZE)
        }
        chipFilterCrop.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.filterByType(RecentFile.OperationType.CROP)
        }
        chipFilterRotate.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.filterByType(RecentFile.OperationType.ROTATE)
        }
        chipFilterAspect.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.filterByType(RecentFile.OperationType.ASPECT)
        }
        chipSortDate.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.sortByDate(ascending = false)
        }
        chipSortSize.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            viewModel.sortBySize(ascending = false)
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect { handleState(it) }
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
                btnClearAll.isVisible = false
                btnToggleLayout.isVisible = false
                cardSummaryStrip.isVisible = false
            }

            is RecentFilesViewModel.UiState.Loaded -> {
                visibleFiles = state.files
                selectedIds.retainAll(state.files.map { it.id }.toSet())
                progressBar.isVisible = false
                rvRecentFiles.isVisible = true
                layoutEmpty.isVisible = false
                btnClearAll.isVisible = !isSavedMode
                btnToggleLayout.isVisible = true
                cardSummaryStrip.isVisible = true

                adapter.submitFiles(state.files)
                tvFileCount.text = resources.getQuantityString(
                    R.plurals.file_count, state.files.size, state.files.size
                )
                tvSummarySaved.text = if (isSavedMode) {
                    getString(
                        R.string.saved_files_summary,
                        FileUtils.formatSize(state.totalSavedBytes),
                        state.totalCount
                    )
                } else if (state.totalSavedBytes > 0L) {
                    getString(
                        R.string.recent_saved_summary,
                        FileUtils.formatSize(state.totalSavedBytes),
                        state.totalCount
                    )
                } else {
                    getString(R.string.recent_files_summary_only, state.totalCount)
                }
                refreshSelectionUi()
            }

            is RecentFilesViewModel.UiState.Empty -> {
                visibleFiles = emptyList()
                clearSelection()
                progressBar.isVisible = false
                rvRecentFiles.isVisible = false
                layoutEmpty.isVisible = true
                btnClearAll.isVisible = false
                btnToggleLayout.isVisible = false
                cardSummaryStrip.isVisible = false
                tvFileCount.text = getString(
                    if (isSavedMode) R.string.saved_files_subtitle else R.string.recent_subtitle
                )

                if (state.hasAnyFilesInHistory) {
                    tvEmptyTitle.text = getString(R.string.recent_no_filter_matches)
                    tvEmptySub.text = getString(R.string.recent_no_filter_sub)
                    btnEmptyOpenTool.isVisible = false
                } else {
                    tvEmptyTitle.text = getString(
                        if (isSavedMode) R.string.saved_files_empty_title else R.string.no_recent_files
                    )
                    tvEmptySub.text = getString(
                        if (isSavedMode) R.string.saved_files_empty_sub else R.string.home_empty_recent_sub
                    )
                    btnEmptyOpenTool.isVisible = true
                }
            }

            is RecentFilesViewModel.UiState.Error -> {
                progressBar.isVisible = false
                rvRecentFiles.isVisible = false
                layoutEmpty.isVisible = true
                btnClearAll.isVisible = false
                btnToggleLayout.isVisible = false
                cardSummaryStrip.isVisible = false
                Snackbar.make(root, state.message, Snackbar.LENGTH_LONG).show()
            }
        }
    }

    private fun confirmClearAll() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.clear_all)
            .setMessage(R.string.clear_all_confirm)
            .setPositiveButton(R.string.clear) { _, _ -> viewModel.clearAll() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun loadListNativeAd() {
        AdHelper.loadNativeAd(
            remoteKey = PreferencesKeys.NativeList,
            onLoaded = { nativeAd ->
                if (!isAdded || _binding == null) {
                    nativeAd.destroy()
                    return@loadNativeAd
                }
                loadedNativeAd?.destroy()
                loadedNativeAd = nativeAd
                adapter.setNativeAd(nativeAd)
            }
        )
    }

    override fun onDestroyView() {
        adapter.setNativeAd(null)
        loadedNativeAd?.destroy()
        loadedNativeAd = null
        binding.rvRecentFiles.adapter = null
        super.onDestroyView()
        _binding = null
    }
}

package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.net.toUri
import androidx.core.view.isVisible
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.SavedStateViewModelFactory
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.activities.MainActivity
import com.image.resizer.pixconverter.pixcompressor.app.adapters.RecentFilesAdapter
import com.image.resizer.pixconverter.pixcompressor.app.adapters.ToolsAdapter
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentHomeBinding
import com.image.resizer.pixconverter.pixcompressor.app.models.ToolItem
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolAds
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
    private var loadedNativeAd: NativeAd? = null

    private val toolItems: List<ToolItem> by lazy {
        listOf(
            ToolItem(
                iconRes = R.drawable.ic_compress,
                titleRes = R.string.tool_compressor_title,
                subTitleRes = R.string.tool_compressor_sub,
                navActionId = R.id.action_home_to_compressor,
                accentColorRes = R.color.tool_compress_accent,
                iconBgColorRes = R.color.tool_compress_bg
            ),
            ToolItem(
                iconRes = R.drawable.ic_convert,
                titleRes = R.string.tool_converter_title,
                subTitleRes = R.string.tool_converter_sub,
                navActionId = R.id.action_home_to_converter,
                accentColorRes = R.color.tool_convert_accent,
                iconBgColorRes = R.color.tool_convert_bg
            ),
            ToolItem(
                iconRes = R.drawable.ic_resize,
                titleRes = R.string.tool_resizer_title,
                subTitleRes = R.string.tool_resizer_sub,
                navActionId = R.id.action_home_to_resizer,
                accentColorRes = R.color.tool_resize_accent,
                iconBgColorRes = R.color.tool_resize_bg
            ),
            ToolItem(
                iconRes = R.drawable.ic_crop,
                titleRes = R.string.tool_crop_title,
                subTitleRes = R.string.tool_crop_sub,
                navActionId = R.id.action_home_to_crop,
                accentColorRes = R.color.tool_crop_accent,
                iconBgColorRes = R.color.tool_crop_bg
            ),
            ToolItem(
                iconRes = R.drawable.ic_rotate,
                titleRes = R.string.tool_rotate_title,
                subTitleRes = R.string.tool_rotate_sub,
                navActionId = R.id.action_home_to_rotate,
                accentColorRes = R.color.tool_rotate_accent,
                iconBgColorRes = R.color.tool_rotate_bg
            ),
            ToolItem(
                iconRes = R.drawable.ic_aspect_ratio,
                titleRes = R.string.tool_aspect_title,
                subTitleRes = R.string.tool_aspect_sub,
                navActionId = R.id.action_home_to_aspect_ratio,
                accentColorRes = R.color.tool_aspect_accent,
                iconBgColorRes = R.color.tool_aspect_bg
            )
        )
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyWindowInsets()
        setupToolsRecyclerView()
        setupRecentFilesRecyclerView()
        setupClickListeners()
        observeViewModel()
        loadHomeNativeAd()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }

    private fun applyWindowInsets() {
        binding.toolbar.applyStatusBarInsets()
        binding.nestedScrollView.applyNavBarInsets()
    }

    private fun setupToolsRecyclerView() {
        toolsAdapter = ToolsAdapter { tool ->
            val remoteKey = when (tool.navActionId) {
                R.id.action_home_to_compressor -> PreferencesKeys.InterstitialToolCompress
                R.id.action_home_to_converter -> PreferencesKeys.InterstitialToolConvert
                R.id.action_home_to_resizer -> PreferencesKeys.InterstitialToolResize
                R.id.action_home_to_crop -> PreferencesKeys.InterstitialToolCrop
                R.id.action_home_to_rotate -> PreferencesKeys.InterstitialToolRotate
                R.id.action_home_to_aspect_ratio -> PreferencesKeys.InterstitialToolAspect
                else -> PreferencesKeys.InterstitialMain
            }
            ToolAds.showThen(requireActivity(), remoteKey) {
                if (isAdded) {
                    runCatching { findNavController().navigate(tool.navActionId) }
                }
            }
        }
        binding.rvTools.apply {
            layoutManager = GridLayoutManager(requireContext(), 2)
            adapter = toolsAdapter
            isNestedScrollingEnabled = false
            setHasFixedSize(true)
        }
        toolsAdapter.submitList(toolItems)
        binding.tvToolsCount.text = getString(R.string.home_tools_count, toolItems.size)
    }

    private fun setupRecentFilesRecyclerView() {
        recentAdapter = RecentFilesAdapter(
            onShare = { file ->
                val uri = file.uri.toUri()
                val mime = ShareUtils.detectMimeType(requireContext(), uri, file.name)
                ShareUtils.shareImage(requireContext(), uri, mime)
            },
            onDelete = { file ->
                viewModel.deleteRecentFile(file)
            },
            onClick = { file ->
                com.image.resizer.pixconverter.pixcompressor.app.utils.RecentFilePreviewBottomSheet.show(
                    this,
                    file
                )
            }
        )
        binding.rvRecentFiles.apply {
            layoutManager = LinearLayoutManager(requireContext())
            adapter = recentAdapter
            isNestedScrollingEnabled = false
            setHasFixedSize(false)
        }
    }

    private fun setupClickListeners() = with(binding) {
        btnMenu.setOnClickListener {
            (activity as? MainActivity)?.toggleDrawer()
        }

        cardSavedFiles.setOnClickListener {
            ToolAds.showThen(requireActivity(), PreferencesKeys.InterstitialSavedFiles) {
                if (isAdded) {
                    val args = Bundle().apply {
                        putBoolean("savedMode", true)
                        putString("toolbarTitle", getString(R.string.home_saved_files_title))
                    }
                    runCatching { findNavController().navigate(R.id.action_home_to_recent_files, args) }
                }
            }
        }

        cardBatch.setOnClickListener {
            ToolAds.showThen(requireActivity(), PreferencesKeys.InterstitialBatch) {
                if (isAdded) runCatching { findNavController().navigate(R.id.action_home_to_batch) }
            }
        }

        tvViewAll.setOnClickListener {
            ToolAds.showThen(requireActivity(), PreferencesKeys.InterstitialRecentFiles) {
                if (isAdded) runCatching { findNavController().navigate(R.id.action_home_to_recent_files) }
            }
        }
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
                            recentAdapter.submitFiles(files.take(3))
                        }
                    }
                }
                launch {
                    viewModel.savedFilesCount.collect { count ->
                        if (count <= 0) {
                            binding.tvSavedFilesBadge.visibility = View.GONE
                            binding.tvSavedFilesSub.text = getString(R.string.home_saved_files_empty)
                        } else {
                            binding.tvSavedFilesBadge.visibility = View.VISIBLE
                            binding.tvSavedFilesBadge.text = count.toString()
                            binding.tvSavedFilesSub.text = getString(R.string.home_saved_files_count, count)
                        }
                    }
                }
                launch {
                    viewModel.homeStats.collect { stats ->
                        binding.tvHeroBadge.text = if (stats.totalProcessed > 0) {
                            getString(
                                R.string.home_stats_badge,
                                stats.totalProcessed,
                                FileUtils.formatSize(stats.totalSavedBytes)
                            )
                        } else {
                            getString(R.string.home_offline_badge)
                        }
                    }
                }
            }
        }
    }

    private fun loadHomeNativeAd() {
        AdHelper.loadNativeAd(
            remoteKey = PreferencesKeys.NativeHome,
            onLoaded = { nativeAd ->
                if (!isAdded || _binding == null) {
                    nativeAd.destroy()
                    return@loadNativeAd
                }
                loadedNativeAd?.destroy()
                loadedNativeAd = nativeAd
                AdHelper.populateNativeAdView(nativeAd, binding.nativeAdView.nativeAdView)
                binding.adNativeContainer.isVisible = true
            },
            onFailed = {
                if (_binding != null) {
                    binding.adNativeContainer.isVisible = false
                }
            }
        )
    }

    override fun onDestroyView() {
        loadedNativeAd?.destroy()
        loadedNativeAd = null
        binding.rvTools.adapter = null
        binding.rvRecentFiles.adapter = null
        super.onDestroyView()
        _binding = null
    }
}

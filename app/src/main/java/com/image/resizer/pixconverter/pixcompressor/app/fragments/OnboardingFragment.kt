package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.ValueAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import androidx.viewpager2.widget.ViewPager2
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.activities.PermissionsActivity
import com.image.resizer.pixconverter.pixcompressor.app.adapters.OnboardingPagerAdapter
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentOnboardingBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.BannerAdController
import com.image.resizer.pixconverter.pixcompressor.app.utils.PermissionUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolAds
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.OnboardingViewModel
import kotlinx.coroutines.launch

class OnboardingFragment : BaseFragment() {

    private var _binding: FragmentOnboardingBinding? = null
    private val binding get() = _binding!!
    private val viewModel: OnboardingViewModel by viewModels()
    private var banner: BannerAdController? = null

    private val themeColors = listOf(
        R.color.brand_primary_500,
        R.color.brand_green_500, R.color.brand_primary_600, R.color.brand_primary_500
    )
    private val dots = mutableListOf<View>()

    private fun Int.dp(): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, this.toFloat(),
            resources.displayMetrics
        ).toInt()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentOnboardingBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        applyWindowInsets()
        setupViewPager()
        setupDots(viewModel.totalPages)
        setupButtons()
        observeViewModel()
        updateUiForPage(0)
        ToolAds.preload(PreferencesKeys.OnBoardingInterstitial)
        (activity as? AppCompatActivity)?.let { hostActivity ->
            banner = BannerAdController(
                activity = hostActivity,
                banner = binding.layoutBannerAd,
                remoteKey = PreferencesKeys.OnBoardingBanner,
                applyDefaultVerticalPadding = true
            ).also { it.load() }
        }
    }
    private fun applyWindowInsets() {
        binding.root.applyStatusBarInsets()
    }
    private fun setupViewPager() {
        binding.viewPager.adapter = OnboardingPagerAdapter(this)

        binding.viewPager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageSelected(position: Int) {
                updateDots(position)
                updateUiForPage(position)
            }
        })
    }

    private fun setupDots(count: Int) {
        dots.clear()
        binding.dotIndicatorLayout.removeAllViews()

        repeat(count) { index ->
            val dot = View(requireContext()).apply {
                background = ContextCompat.getDrawable(
                    requireContext(), R.drawable.dot_inactive
                )
            }

            val size8 = 8.dp()
            val margin = 4.dp()
            val params = LinearLayout.LayoutParams(size8, size8).apply {
                marginStart = margin
                marginEnd = margin
            }
            dot.layoutParams = params
            binding.dotIndicatorLayout.addView(dot)
            dots.add(dot)
        }
        updateDots(0)
    }

    private var currentDotIndex = 0

    private fun updateDots(selectedIndex: Int) {
        val size8 = 8.dp()
        val size24 = 24.dp()

        dots.forEachIndexed { index, dot ->
            if (index == selectedIndex) {
                animateDotWidth(dot, dot.width.takeIf { it > 0 } ?: size8, size24)
                dot.background = ContextCompat.getDrawable(
                    requireContext(), R.drawable.dot_active
                )
            } else {
                animateDotWidth(dot, dot.width.takeIf { it > 0 } ?: size24, size8)
                dot.background = ContextCompat.getDrawable(
                    requireContext(), R.drawable.dot_inactive
                )
            }
        }
        currentDotIndex = selectedIndex
    }

    private fun animateDotWidth(view: View, from: Int, to: Int) {
        if (from == to) return
        ValueAnimator.ofInt(from, to).apply {
            duration = 200
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { animator ->
                val lp = view.layoutParams
                lp.width = animator.animatedValue as Int
                view.layoutParams = lp
            }
            start()
        }
    }

    private fun setupButtons() {
        binding.btnSkip.setOnClickListener {
            ToolAds.showThen(
                activity = requireActivity(),
                remoteKey = PreferencesKeys.OnBoardingInterstitial,
                immediate = true
            ) {
                viewModel.skipOnboarding()
            }
        }

        binding.btnAction.setOnClickListener {
            val current = binding.viewPager.currentItem
            if (current < viewModel.totalPages - 1) {
                binding.viewPager.setCurrentItem(current + 1, true)
            } else {
                ToolAds.showThen(
                    activity = requireActivity(),
                    remoteKey = PreferencesKeys.OnBoardingInterstitial,
                    immediate = true
                ) {
                    viewModel.completeOnboarding()
                }
            }
        }
    }

    private fun updateUiForPage(position: Int) {
        val isLastPage = position == viewModel.totalPages - 1

        binding.apply {
            if (isLastPage) {
                btnAction.text = getString(R.string.btn_get_started)
                btnAction.icon = null
                btnSkip.visibility = View.GONE
            } else {
                btnAction.text = getString(R.string.btn_next)
                btnAction.setIconResource(R.drawable.ic_arrow_forward)
                btnSkip.visibility = View.VISIBLE
            }

            val colorRes = themeColors.getOrElse(position) { R.color.brand_primary_500 }
            val accentColor = ContextCompat.getColor(requireContext(), colorRes)
            btnAction.backgroundTintList = ColorStateList.valueOf(accentColor)

            dots.getOrNull(position)?.backgroundTintList =
                ColorStateList.valueOf(accentColor)
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.onboardingCompleted.collect { completed ->
                    if (completed) {
                        if (!PermissionUtils.hasAllRequiredPermissions(requireContext())) {
                            startActivity(
                                Intent(requireContext(), PermissionsActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                }
                            )
                            requireActivity().finish()
                        } else {
                            findNavController().navigate(R.id.action_onboarding_to_home)
                        }
                    }
                }
            }
        }
    }

    override fun onDestroyView() {
        banner?.hide()
        banner = null
        super.onDestroyView()
        _binding = null
    }
}
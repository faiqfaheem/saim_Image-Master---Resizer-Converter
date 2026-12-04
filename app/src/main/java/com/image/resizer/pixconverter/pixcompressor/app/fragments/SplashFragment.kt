package com.image.resizer.pixconverter.pixcompressor.app.fragments

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.fragment.findNavController
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.databinding.FragmentSplashBinding
import com.image.resizer.pixconverter.pixcompressor.app.viewmodel.SplashViewModel
import kotlinx.coroutines.launch

class SplashFragment : Fragment() {

    private var _binding: FragmentSplashBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SplashViewModel by viewModels()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?): View {
        _binding = FragmentSplashBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        // If launched directly via external "Share to Image Master", skip Splash delay straight to Home
        val mainActivity = activity as? com.image.resizer.pixconverter.pixcompressor.app.activities.MainActivity
        if (mainActivity?.hasPendingSharedIntent() == true) {
            if (isAdded) runCatching { findNavController().navigate(R.id.action_splash_to_home) }
            return
        }
        setupUI()
        startEntranceAnimation()
        observeNavigation()
    }

    private fun setupUI() {
        binding.tvVersion.text = getString(R.string.version_format, BuildConfig.VERSION_NAME)
    }

    private fun startEntranceAnimation() {
        val iconScaleX = ObjectAnimator.ofFloat(binding.ivAppLogo, View.SCALE_X, 0f, 1f).apply {
            duration = 550
            interpolator = OvershootInterpolator(1.4f)
        }
        val iconScaleY = ObjectAnimator.ofFloat(binding.ivAppLogo, View.SCALE_Y, 0f, 1f).apply {
            duration = 550
            interpolator = OvershootInterpolator(1.4f)
        }
        val iconAlpha = ObjectAnimator.ofFloat(binding.ivAppLogo, View.ALPHA, 0f, 1f).apply {
            duration = 350
        }

        val centerAlpha = ObjectAnimator.ofFloat(binding.layoutCenter, View.ALPHA, 0f, 1f).apply {
            duration = 500
            interpolator = DecelerateInterpolator()
        }
        val centerTranslate = ObjectAnimator.ofFloat(
            binding.layoutCenter, View.TRANSLATION_Y, 60f, 0f).apply {
            duration = 550
            interpolator = DecelerateInterpolator(2f)
        }

        val bottomAlpha = ObjectAnimator.ofFloat(binding.layoutBottom, View.ALPHA, 0f, 1f).apply {
            duration = 400
            startDelay = 400
            interpolator = DecelerateInterpolator()
        }

        AnimatorSet().apply {
            playTogether(iconScaleX, iconScaleY, iconAlpha, centerAlpha, centerTranslate, bottomAlpha)
            start()
        }
    }

    private fun observeNavigation() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.destination.collect { destination ->
                    when (destination) {
                        is SplashViewModel.NavigationDestination.Onboarding ->
                            navigateWithFade(R.id.action_splash_to_onboarding)

                        is SplashViewModel.NavigationDestination.Home ->
                            navigateWithFade(R.id.action_splash_to_home)

                        else -> { /* Idle — waiting */ }
                    }
                }
            }
        }
    }

    private fun navigateWithFade(actionId: Int) {
        AnimatorSet().apply {
            playTogether(
                ObjectAnimator.ofFloat(binding.layoutCenter, View.ALPHA, 1f, 0f).apply {
                    duration = 200
                },
                ObjectAnimator.ofFloat(binding.layoutBottom, View.ALPHA, 1f, 0f).apply {
                    duration = 200
                }
            )
            start()
        }
        binding.root.postDelayed({
            if (isAdded && _binding != null) runCatching { findNavController().navigate(actionId) }
        }, 220)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
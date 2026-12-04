package com.image.resizer.pixconverter.pixcompressor.app.activities

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.appcompat.app.AppCompatActivity
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdMobIds
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ActivitySplashBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.PermissionUtils
import java.util.concurrent.atomic.AtomicBoolean

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySplashBinding

    private val handler = Handler(Looper.getMainLooper())
    private val isNavigated = AtomicBoolean(false)
    private var startedAt = 0L

    private val splashTimeout = Runnable {
        if (!AdHelper.isShowingAd) {
            Log.w(TAG, "Splash timeout reached. Proceeding forward.")
            proceedToNextScreen()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        InsetsHelper.enableEdgeToEdge(this)
        InsetsHelper.setLightBackgroundIcons(this, lightBackground = false)

        binding = ActivitySplashBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsHelper.applySystemBars(binding.rootSplash)

        binding.tvVersion.text = getString(R.string.version_format, BuildConfig.VERSION_NAME)

        startedAt = SystemClock.elapsedRealtime()
        AdHelper.isAppOpenDisabled = true

        startEntranceAnimation()
        handler.postDelayed(splashTimeout, MAX_SPLASH_WAIT_MS)

        // Initialize AdHelper now that Privacy Policy has been accepted
        AdHelper.init(application)
        AdHelper.awaitInit {
            if (!canContinue()) return@awaitInit
            AdHelper.gatherConsent(this) {
                if (!canContinue()) return@gatherConsent
                if (!AdHelper.isMobileAdsInitialized()) {
                    Log.w(TAG, "Ads not available (consent or init). Proceeding.")
                    proceedAfterMinDuration()
                    return@gatherConsent
                }
                loadAndShowSplashInterstitial()
            }
        }
    }

    private fun canContinue(): Boolean = !isFinishing && !isDestroyed && !isNavigated.get()

    private fun loadAndShowSplashInterstitial() {
        val unitId = AdMobIds.interstitial()
        if (!AdHelper.isInterstitialEnabled(PreferencesKeys.SplashInterstitial) || unitId.isEmpty()) {
            proceedAfterMinDuration()
            return
        }

        val remaining = MAX_SPLASH_WAIT_MS - (SystemClock.elapsedRealtime() - startedAt)
        AdHelper.loadAndShowSplashInterstitial(
            activity = this,
            adUnitId = unitId,
            remoteKey = PreferencesKeys.SplashInterstitial,
            onShown = { handler.removeCallbacks(splashTimeout) },
            onDismissedOrFailed = { proceedAfterMinDuration() },
            timeoutMs = remaining.coerceAtLeast(1_500L),
        )
    }

    private fun proceedAfterMinDuration() {
        if (!canContinue()) return
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        val waitMs = (MIN_SPLASH_DISPLAY_MS - elapsed).coerceAtLeast(0L)
        if (waitMs == 0L) {
            proceedToNextScreen()
        } else {
            handler.postDelayed({ proceedToNextScreen() }, waitMs)
        }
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
            binding.layoutCenter, View.TRANSLATION_Y, 60f, 0f
        ).apply {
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

    private fun proceedToNextScreen() {
        if (!isNavigated.compareAndSet(false, true)) return
        handler.removeCallbacksAndMessages(null)
        AdHelper.onSplashFinished()
        if (isFinishing || isDestroyed) return

        val onboardingDone = PaperUtils.isOnboardingCompleted()
        val hasPerm = PermissionUtils.hasAllRequiredPermissions(this)
        val targetClass = when {
            onboardingDone && !hasPerm -> PermissionsActivity::class.java
            else -> MainActivity::class.java
        }

        val intent = Intent(this, targetClass).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "SplashActivity"
        private const val MIN_SPLASH_DISPLAY_MS = 1_400L
        private const val MAX_SPLASH_WAIT_MS = 8_000L
    }
}

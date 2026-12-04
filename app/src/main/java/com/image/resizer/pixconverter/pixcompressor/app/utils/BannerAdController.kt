package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdMobIds
import com.image.resizer.pixconverter.pixcompressor.app.databinding.LayoutBannerAdBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds

class BannerAdController(
    private val activity: AppCompatActivity,
    private val banner: LayoutBannerAdBinding,
    private val remoteKey: String,
    private val adUnitId: () -> String = { AdMobIds.banner() },
    private val applyDefaultVerticalPadding: Boolean = true,
    private val onVisibilityChanged: (() -> Unit)? = null,
) : DefaultLifecycleObserver {

    private var adView: AdView? = null
    private var retryJob: Job? = null
    private var attempt = 0
    private var lastRequestedSize: AdSize? = null

    var isWanted = false
        private set

    var suppressed = false
        set(value) {
            if (field != value) {
                field = value
                updateVisibility()
            }
        }

    private val isAlive get() = !activity.isFinishing && !activity.isDestroyed

    init {
        activity.lifecycle.addObserver(this)
        banner.bannerAdRoot.visibility = View.GONE
    }

    fun load() {
        attempt = 0
        retryJob?.cancel()
        request(showPlaceholder = true)
    }

    fun onConfigurationChanged() {
        if (!isAlive || !isWanted) return
        val newSize = AdHelper.getAdaptiveAdSize(activity)
        applyContainerMetrics(newSize)
        if (lastRequestedSize != newSize) {
            attempt = 0
            retryJob?.cancel()
            request(showPlaceholder = adView == null)
        }
    }

    private fun applyContainerMetrics(adSize: AdSize) {
        val density = activity.resources.displayMetrics.density
        val minBannerPx = (50 * density).toInt()
        val targetHeightPx = adSize.getHeightInPixels(activity).coerceAtLeast(minBannerPx)

        if (applyDefaultVerticalPadding) {
            val verticalPadPx = AdHelper.getBannerVerticalPaddingPx(activity)
            banner.bannerAdRoot.updatePadding(top = verticalPadPx, bottom = verticalPadPx)
        }
        banner.tvAdPlaceholder.updateLayoutParams { height = targetHeightPx }
        banner.bannerContainer.minimumHeight = if (adSize.isInlineAdaptiveBanner) {
            minBannerPx
        } else {
            targetHeightPx
        }
    }

    private fun request(showPlaceholder: Boolean) {
        if (!isAlive) return
        if (!PaperUtils.isPrivacyAccepted()) {
            hide()
            return
        }

        if (!AdHelper.isBannerEnabled(remoteKey, activity)) {
            hide()
            return
        }

        AdHelper.awaitInit {
            if (!isAlive) return@awaitInit

            val unitId = adUnitId()
            if (!PaperUtils.isPrivacyAccepted() ||
                !AdHelper.isBannerEnabled(remoteKey, activity) ||
                unitId.isEmpty()
            ) {
                hide()
                return@awaitInit
            }

            val adSize = AdHelper.getAdaptiveAdSize(activity)
            lastRequestedSize = adSize
            applyContainerMetrics(adSize)

            if (showPlaceholder) {
                isWanted = true
                banner.tvAdPlaceholder.isVisible = true
                banner.bannerContainer.isVisible = false
                updateVisibility()
            }

            AdHelper.awaitSdkReady {
                if (!isAlive) return@awaitSdkReady
                if (!AdHelper.isBannerEnabled(remoteKey, activity) || !AdHelper.isMobileAdsInitialized()) {
                    hide()
                    return@awaitSdkReady
                }
                AdHelper.loadBanner(
                    activity = activity,
                    adUnitId = unitId,
                    adSize = adSize,
                    remoteKey = remoteKey,
                    onLoaded = { view ->
                        if (isAlive && AdHelper.isBannerEnabled(remoteKey, activity)) {
                            attach(view)
                        } else {
                            view.destroy()
                            hide()
                        }
                    },
                    onFailed = {
                        if (!isAlive) return@loadBanner
                        if (!AdHelper.isBannerEnabled(remoteKey, activity) || !AdHelper.isMobileAdsInitialized()) {
                            hide()
                        } else if (!scheduleRetry()) {
                            hide()
                        }
                    }
                )
            }
        }
    }

    private fun attach(view: AdView) {
        retryJob?.cancel()
        attempt = 0
        adView?.destroy()
        adView = view

        (view.parent as? ViewGroup)?.removeView(view)
        banner.bannerContainer.removeAllViews()
        view.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply { gravity = Gravity.CENTER }
        banner.bannerContainer.addView(view)

        isWanted = true
        banner.tvAdPlaceholder.isVisible = false
        banner.bannerContainer.isVisible = true
        updateVisibility()
    }

    private fun scheduleRetry(): Boolean {
        if (!AdHelper.isBannerEnabled(remoteKey, activity)) return false
        val wait = RETRY_DELAYS_MS.getOrNull(attempt++) ?: return false
        retryJob?.cancel()
        retryJob = activity.lifecycleScope.launch {
            delay(wait.milliseconds)
            if (isAlive && AdHelper.isBannerEnabled(remoteKey, activity)) {
                request(showPlaceholder = false)
            } else if (isAlive) {
                hide()
            }
        }
        return true
    }

    fun hide() {
        retryJob?.cancel()
        isWanted = false
        banner.tvAdPlaceholder.isVisible = false
        banner.bannerContainer.removeAllViews()
        adView?.destroy()
        adView = null
        banner.bannerContainer.isVisible = false
        updateVisibility()
    }

    fun isEffectivelyVisible(): Boolean = isWanted && !suppressed

    private fun updateVisibility() {
        val show = isEffectivelyVisible()
        val targetVis = if (show) View.VISIBLE else View.GONE
        if (banner.bannerAdRoot.visibility != targetVis) {
            banner.bannerAdRoot.visibility = targetVis
            onVisibilityChanged?.invoke()
        }
    }

    override fun onDestroy(owner: LifecycleOwner) {
        retryJob?.cancel()
        banner.bannerContainer.removeAllViews()
        adView?.destroy()
        adView = null
        owner.lifecycle.removeObserver(this)
    }

    private companion object {
        val RETRY_DELAYS_MS = longArrayOf(10_000L, 30_000L)
    }
}

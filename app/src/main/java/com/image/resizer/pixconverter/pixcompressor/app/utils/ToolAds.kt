package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.app.Activity
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdMobIds

object ToolAds {

    private const val MIN_INTERVAL_MS = 25_000L
    private const val EVERY_NTH = 2

    private var eligibleSinceLastAd = 0

    fun preload(
        remoteKey: String,
        adUnitId: String = AdMobIds.interstitial(),
    ) {
        AdHelper.awaitSdkReady {
            AdHelper.loadInterstitial(remoteKey = remoteKey, adUnitId = adUnitId)
        }
    }

    fun showThen(
        activity: Activity,
        remoteKey: String,
        adUnitId: String = AdMobIds.interstitial(),
        immediate: Boolean = false,
        then: () -> Unit,
    ) {
        val proceed = { if (!activity.isFinishing && !activity.isDestroyed) then() }

        if (!AdHelper.isInterstitialEnabled(remoteKey)) {
            proceed()
            return
        }

        if (!immediate) {
            eligibleSinceLastAd++
            val due = eligibleSinceLastAd >= EVERY_NTH &&
                AdHelper.millisSinceLastFullScreenAd() >= MIN_INTERVAL_MS
            if (!due) {
                preload(remoteKey, adUnitId)
                proceed()
                return
            }
        }

        val before = AdHelper.millisSinceLastFullScreenAd()
        AdHelper.showInterstitial(activity = activity, remoteKey = remoteKey, adUnitId = adUnitId) {
            if (AdHelper.millisSinceLastFullScreenAd() < before) eligibleSinceLastAd = 0
            proceed()
        }
    }
}

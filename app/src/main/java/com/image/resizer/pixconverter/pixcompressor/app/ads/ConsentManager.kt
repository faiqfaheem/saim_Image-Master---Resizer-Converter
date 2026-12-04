package com.image.resizer.pixconverter.pixcompressor.app.ads

import android.app.Activity
import android.content.Context
import android.util.Log
import com.google.android.ump.ConsentInformation
import com.google.android.ump.ConsentRequestParameters
import com.google.android.ump.FormError
import com.google.android.ump.UserMessagingPlatform
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig

object ConsentManager {

    private const val TAG = "ConsentManager"

    @Volatile
    private var debugConsentFallback = false

    private fun info(context: Context): ConsentInformation =
        UserMessagingPlatform.getConsentInformation(context.applicationContext)

    fun canRequestAds(context: Context): Boolean {
        val umpAllowed = runCatching { info(context).canRequestAds() }.getOrDefault(false)
        return umpAllowed || (BuildConfig.DEBUG && debugConsentFallback)
    }

    fun isPrivacyOptionsRequired(context: Context): Boolean = runCatching {
        info(context).privacyOptionsRequirementStatus ==
            ConsentInformation.PrivacyOptionsRequirementStatus.REQUIRED
    }.getOrDefault(false)

    fun gather(activity: Activity, onFormShown: () -> Unit = {}, onDone: (FormError?) -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) {
            onDone(null)
            return
        }

        val params = ConsentRequestParameters.Builder().build()
        val consentInfo = runCatching { info(activity) }.getOrElse {
            Log.w(TAG, "UMP unavailable: ${it.message}")
            if (BuildConfig.DEBUG) debugConsentFallback = true
            onDone(null)
            return
        }

        consentInfo.requestConsentInfoUpdate(
            activity,
            params,
            {
                if (activity.isFinishing || activity.isDestroyed) {
                    onDone(null)
                    return@requestConsentInfoUpdate
                }

                if (consentInfo.consentStatus == ConsentInformation.ConsentStatus.REQUIRED &&
                    consentInfo.isConsentFormAvailable
                ) {
                    onFormShown()
                }
                UserMessagingPlatform.loadAndShowConsentFormIfRequired(activity) { formError ->
                    formError?.let { Log.w(TAG, "Consent form: ${it.errorCode} ${it.message}") }
                    if (BuildConfig.DEBUG && !consentInfo.canRequestAds()) {
                        debugConsentFallback = true
                    }
                    onDone(formError)
                }
            },
            { requestError ->
                Log.w(TAG, "Consent info update failed: ${requestError.errorCode} ${requestError.message}")
                // In debug builds with Google's sample App ID, UMP may report no config; allow test ads.
                if (BuildConfig.DEBUG) debugConsentFallback = true
                onDone(requestError)
            }
        )
    }

    fun showPrivacyOptionsForm(activity: Activity, onDone: (FormError?) -> Unit = {}) {
        if (activity.isFinishing || activity.isDestroyed) {
            onDone(null)
            return
        }
        runCatching {
            UserMessagingPlatform.showPrivacyOptionsForm(activity) { onDone(it) }
        }.onFailure {
            Log.w(TAG, "showPrivacyOptionsForm failed: ${it.message}")
            onDone(null)
        }
    }
}

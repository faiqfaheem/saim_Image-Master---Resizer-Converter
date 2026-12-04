package com.image.resizer.pixconverter.pixcompressor.app.ads

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig

object AdMobIds {

    // Google Official Test IDs (used automatically in DEBUG builds)
    const val TEST_APP_ID = "ca-app-pub-3940256099942544~3347511713"
    const val TEST_BANNER = "ca-app-pub-3940256099942544/9214589741"
    const val TEST_INTERSTITIAL = "ca-app-pub-3940256099942544/1033173712"
    const val TEST_NATIVE = "ca-app-pub-3940256099942544/2247696110"
    const val TEST_OPEN_APP = "ca-app-pub-3940256099942544/9257395921"

    private const val META_APP_ID = "com.google.android.gms.ads.APPLICATION_ID"

    @Volatile
    private var prefs: SharedPreferences? = null

    @Volatile
    private var manifestAppId: String? = null

    fun init(context: Context) {
        if (prefs == null) {
            synchronized(this) {
                if (prefs == null) {
                    val appContext = context.applicationContext
                    prefs = appContext.getSharedPreferences(
                        PreferencesKeys.PREFS_NAME,
                        Context.MODE_PRIVATE
                    )
                    manifestAppId = runCatching {
                        @Suppress("DEPRECATION")
                        appContext.packageManager
                            .getApplicationInfo(appContext.packageName, PackageManager.GET_META_DATA)
                            .metaData
                            ?.getString(META_APP_ID)
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                    }.getOrNull()
                }
            }
        }
    }

    private fun getAdId(key: String, testFallback: String): String {
        if (BuildConfig.DEBUG) return testFallback
        val remoteId = prefs?.getString(key, "")?.trim().orEmpty()
        return if (remoteId.isNotEmpty()) remoteId else testFallback
    }

    fun appId(): String {
        if (BuildConfig.DEBUG) return TEST_APP_ID
        val remoteId = prefs?.getString(PreferencesKeys.KEY_APP_ID, "")?.trim().orEmpty()
        if (remoteId.isNotEmpty()) return remoteId
        return manifestAppId ?: TEST_APP_ID
    }

    fun banner(): String = getAdId(PreferencesKeys.KEY_BANNER_ID, TEST_BANNER)
    fun interstitial(): String = getAdId(PreferencesKeys.KEY_INTERSTITIAL_ID, TEST_INTERSTITIAL)
    fun native(): String = getAdId(PreferencesKeys.KEY_NATIVE_ID, TEST_NATIVE)
    fun openApp(): String = getAdId(PreferencesKeys.KEY_OPEN_APP_ID, TEST_OPEN_APP)
}

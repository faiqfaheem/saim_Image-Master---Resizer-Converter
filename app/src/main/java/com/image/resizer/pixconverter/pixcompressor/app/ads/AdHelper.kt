package com.image.resizer.pixconverter.pixcompressor.app.ads

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import com.google.android.libraries.ads.mobile.sdk.MobileAds
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAd
import com.google.android.libraries.ads.mobile.sdk.appopen.AppOpenAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.AdSize
import com.google.android.libraries.ads.mobile.sdk.banner.AdView
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAd
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.banner.BannerAdRequest
import com.google.android.libraries.ads.mobile.sdk.common.AdChoicesPlacement
import com.google.android.libraries.ads.mobile.sdk.common.AdLoadCallback
import com.google.android.libraries.ads.mobile.sdk.common.AdRequest
import com.google.android.libraries.ads.mobile.sdk.common.FullScreenContentError
import com.google.android.libraries.ads.mobile.sdk.common.LoadAdError
import com.google.android.libraries.ads.mobile.sdk.common.VideoOptions
import com.google.android.libraries.ads.mobile.sdk.initialization.InitializationConfig
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAd
import com.google.android.libraries.ads.mobile.sdk.interstitial.InterstitialAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.MediaView
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAd
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdEventCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoader
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdLoaderCallback
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdRequest
import com.google.android.libraries.ads.mobile.sdk.nativead.NativeAdView
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.remoteconfig.FirebaseRemoteConfig
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

object AdHelper : Application.ActivityLifecycleCallbacks {

    private const val TAG = "AdHelper"

    private const val APP_OPEN_VALIDITY_MS = 4 * 60 * 60 * 1000L - 5 * 60 * 1000L
    private const val INTERSTITIAL_VALIDITY_MS = 55 * 60 * 1000L
    private const val NATIVE_VALIDITY_MS = 50 * 60 * 1000L
    private const val SPLASH_TIMEOUT_MS = 7_500L
    private val RETRY_DELAYS_MS = longArrayOf(15_000L, 45_000L)
    private const val KEY_FULLSCREEN_GAP_SEC = "fullscreen_ad_gap_seconds"
    private const val DEFAULT_FULLSCREEN_GAP_SEC = 18L

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile private var prefs: SharedPreferences? = null
    @Volatile private var application: Application? = null
    private var currentActivityRef: WeakReference<Activity>? = null

    @Volatile private var interstitialAd: InterstitialAd? = null
    @Volatile private var interstitialLoadTime = 0L
    @Volatile private var appOpenAd: AppOpenAd? = null
    @Volatile private var appOpenLoadTime = 0L
    @Volatile private var cachedNativeAd: NativeAd? = null
    @Volatile private var cachedNativeLoadTime = 0L

    @Volatile private var isSplashInterstitialLoading = false
    @Volatile private var isInterstitialLoading = false
    @Volatile private var isAppOpenLoading = false
    @Volatile private var isNativePreloading = false

    @Volatile private var mobileAdsInitialized = false
    @Volatile private var sdkInitStarted = false
    @Volatile private var helperInitialized = false
    @Volatile private var initializationInProgress = false
    private val sdkReadyCallbacks = mutableListOf<() -> Unit>()
    private val initCallbacks = mutableListOf<() -> Unit>()

    @Volatile private var lastFullScreenEndedAt = 0L
    @Volatile private var suppressNextAppOpen = false

    private val interstitialRetry = Retry()
    private val appOpenRetry = Retry()

    @Volatile
    var isShowingAd = false
        internal set

    @Volatile
    var isAppOpenDisabled = true

    private val remoteStringKeys: Set<String> = hashSetOf(
        PreferencesKeys.KEY_APP_ID,
        PreferencesKeys.KEY_BANNER_ID,
        PreferencesKeys.KEY_INTERSTITIAL_ID,
        PreferencesKeys.KEY_NATIVE_ID,
        PreferencesKeys.KEY_OPEN_APP_ID
    )

    private val remoteBooleanKeys: Set<String> = PreferencesKeys.ALL_PLACEMENT_KEYS

    // ─────────────────────────── INITIALIZATION ───────────────────────────

    fun init(application: Application, onComplete: () -> Unit = {}) {
        if (!PaperUtils.isPrivacyAccepted()) {
            postOnMain(onComplete)
            return
        }

        synchronized(this) {
            if (helperInitialized) {
                postOnMain(onComplete)
                return
            }
            initCallbacks += onComplete
            if (initializationInProgress) return
            initializationInProgress = true
        }

        this.application = application
        application.registerActivityLifecycleCallbacks(this)

        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            prefs = application.getSharedPreferences(PreferencesKeys.PREFS_NAME, Context.MODE_PRIVATE)
            AdMobIds.init(application)

            val firebaseAvailable = runCatching {
                FirebaseApp.getApps(application).isNotEmpty() || FirebaseApp.initializeApp(application) != null
            }.getOrDefault(false)

            if (!firebaseAvailable) {
                Log.i(TAG, "Firebase not configured yet (no google-services.json); using default ad config.")
                proceedAfterRemoteConfig(application)
                return@Thread
            }

            runCatching {
                val remoteConfig: FirebaseRemoteConfig = Firebase.remoteConfig
                remoteConfig.setConfigSettingsAsync(
                    remoteConfigSettings {
                        minimumFetchIntervalInSeconds = if (BuildConfig.DEBUG) 0 else 3600
                        fetchTimeoutInSeconds = 4
                    }
                )

                val defaults = HashMap<String, Any>(remoteStringKeys.size + remoteBooleanKeys.size + 1).apply {
                    remoteStringKeys.forEach { put(it, "") }
                    remoteBooleanKeys.forEach { put(it, true) }
                    put(KEY_FULLSCREEN_GAP_SEC, DEFAULT_FULLSCREEN_GAP_SEC)
                }
                remoteConfig.setDefaultsAsync(defaults)

                remoteConfig.fetchAndActivate().addOnCompleteListener { task ->
                    if (!task.isSuccessful) {
                        Log.w(TAG, "Remote Config fetch failed: ${task.exception?.message}")
                    }
                    runCatching { syncPrefsFromRemoteConfig(remoteConfig) }
                    proceedAfterRemoteConfig(application)
                }
            }.onFailure {
                Log.w(TAG, "Firebase Remote Config setup failed, using defaults: ${it.message}")
                proceedAfterRemoteConfig(application)
            }
        }, "adhelper-init").start()
    }

    private fun proceedAfterRemoteConfig(application: Application) {
        if (PaperUtils.isPrivacyAccepted() && ConsentManager.canRequestAds(application)) {
            startSdk { markInitialized() }
        } else {
            markInitialized()
        }
    }

    fun awaitInit(onReady: () -> Unit) {
        synchronized(this) {
            if (!helperInitialized) {
                initCallbacks += onReady
                return
            }
        }
        postOnMain(onReady)
    }

    fun awaitSdkReady(onReady: () -> Unit) {
        val app = application
        if (app == null || !PaperUtils.isPrivacyAccepted()) {
            postOnMain(onReady)
            return
        }
        awaitInit {
            if (!adsEnabled()) {
                onReady()
                return@awaitInit
            }
            if (mobileAdsInitialized) {
                onReady()
            } else if (ConsentManager.canRequestAds(app)) {
                startSdk(onReady)
            } else {
                onReady()
            }
        }
    }

    fun gatherConsent(activity: Activity, onFormShown: () -> Unit = {}, onDone: () -> Unit) {
        if (!PaperUtils.isPrivacyAccepted()) {
            postOnMain(onDone)
            return
        }
        if (ConsentManager.canRequestAds(activity)) startSdk {}

        ConsentManager.gather(activity, onFormShown) {
            if (ConsentManager.canRequestAds(activity)) {
                startSdk { postOnMain(onDone) }
            } else {
                postOnMain(onDone)
            }
        }
    }

    private fun startSdk(onReady: () -> Unit) {
        val app = application ?: return postOnMain(onReady)
        if (!PaperUtils.isPrivacyAccepted()) {
            postOnMain(onReady)
            return
        }

        synchronized(this) {
            if (mobileAdsInitialized) {
                postOnMain(onReady)
                return
            }
            sdkReadyCallbacks += onReady
            if (sdkInitStarted) return
            sdkInitStarted = true
        }

        if (!adsEnabled()) {
            Log.w(TAG, "Ads globally disabled.")
            finishSdkInit(success = false)
            return
        }

        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            try {
                val config = InitializationConfig.Builder(AdMobIds.appId()).build()
                MobileAds.initialize(app, config) { status ->
                    if (BuildConfig.DEBUG) {
                        status.adapterStatusMap.forEach { (adapterClass, adapterStatus) ->
                            Log.d(
                                TAG,
                                "Adapter $adapterClass: ${adapterStatus.initializationState} " +
                                    "(${adapterStatus.latency}ms) - ${adapterStatus.description}"
                            )
                        }
                    }
                    finishSdkInit(success = true)
                }
            } catch (e: Throwable) {
                Log.e(TAG, "Mobile Ads initialization failed", e)
                finishSdkInit(success = false)
            }
        }, "ads-init").start()
    }

    private fun finishSdkInit(success: Boolean) {
        val callbacks = synchronized(this) {
            mobileAdsInitialized = success
            if (!success) sdkInitStarted = false
            sdkReadyCallbacks.toList().also { sdkReadyCallbacks.clear() }
        }
        if (success) {
            postOnMain {
                loadAppOpenAd()
                loadInterstitial(PreferencesKeys.InterstitialMain)
                preloadNativeAd(PreferencesKeys.NativeHome)
            }
        }
        callbacks.forEach { postOnMain(it) }
    }

    private fun markInitialized() {
        val callbacks = synchronized(this) {
            helperInitialized = true
            initializationInProgress = false
            initCallbacks.toList().also { initCallbacks.clear() }
        }
        callbacks.forEach { postOnMain(it) }
    }

    fun postOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }

    private fun syncPrefsFromRemoteConfig(rc: FirebaseRemoteConfig) {
        prefs?.edit {
            remoteBooleanKeys.forEach { key -> putBoolean(key, rc.getBoolean(key)) }
            remoteStringKeys.forEach { key ->
                val fetched = rc.getString(key).trim()
                if (fetched.isNotEmpty()) putString(key, fetched)
            }
            putLong(KEY_FULLSCREEN_GAP_SEC, rc.getLong(KEY_FULLSCREEN_GAP_SEC).coerceAtLeast(0))
        }
    }

    // ─────────────────────────── STATE & POLICY GUARDS ───────────────────────────

    private fun resolvePrefs(context: Context? = null): SharedPreferences? {
        prefs?.let { return it }
        val ctx = context?.applicationContext ?: application ?: return null
        return ctx.getSharedPreferences(PreferencesKeys.PREFS_NAME, Context.MODE_PRIVATE).also {
            prefs = it
        }
    }

    fun isMobileAdsInitialized(): Boolean = mobileAdsInitialized

    fun adsEnabled(context: Context? = null): Boolean =
        resolvePrefs(context)?.getBoolean(PreferencesKeys.all_Ads, true) ?: true

    private fun placementEnabled(key: String, context: Context? = null): Boolean =
        adsEnabled(context) && (resolvePrefs(context)?.getBoolean(key, true) ?: true)

    fun isBannerEnabled(key: String, context: Context? = null): Boolean = placementEnabled(key, context)
    fun isInterstitialEnabled(key: String, context: Context? = null): Boolean = placementEnabled(key, context)
    fun isNativeEnabled(key: String, context: Context? = null): Boolean = placementEnabled(key, context)
    fun isAppOpenEnabled(context: Context? = null): Boolean = placementEnabled(PreferencesKeys.AppOpenAdv, context)

    fun onSplashFinished() {
        isAppOpenDisabled = false
    }

    private fun isNetworkAvailable(context: Context): Boolean = runCatching {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }.getOrDefault(true)

    private fun canRequest(): Boolean {
        val app = application ?: return false
        return PaperUtils.isPrivacyAccepted() &&
            mobileAdsInitialized &&
            ConsentManager.canRequestAds(app) &&
            isNetworkAvailable(app)
    }

    private fun isAlive(activity: Activity) = !activity.isFinishing && !activity.isDestroyed

    private fun isVisible(activity: Activity, minState: Lifecycle.State): Boolean =
        isAlive(activity) &&
            ((activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(minState) ?: true)

    private fun fullScreenGapElapsed(): Boolean {
        val gapMs = (prefs?.getLong(KEY_FULLSCREEN_GAP_SEC, DEFAULT_FULLSCREEN_GAP_SEC)
            ?: DEFAULT_FULLSCREEN_GAP_SEC) * 1000
        return SystemClock.elapsedRealtime() - lastFullScreenEndedAt >= gapMs
    }

    fun millisSinceLastFullScreenAd(): Long {
        val last = lastFullScreenEndedAt
        return if (last == 0L) Long.MAX_VALUE else SystemClock.elapsedRealtime() - last
    }

    private fun onFullScreenEnded() {
        isShowingAd = false
        lastFullScreenEndedAt = SystemClock.elapsedRealtime()
    }

    private fun markAdClicked() {
        suppressNextAppOpen = true
    }

    // ─────────────────────────── ACTIVITY TRACKING ───────────────────────────

    override fun onActivityStarted(activity: Activity) {
        if (!isShowingAd) currentActivityRef = WeakReference(activity)
    }

    override fun onActivityResumed(activity: Activity) {
        if (!isShowingAd) currentActivityRef = WeakReference(activity)
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (currentActivityRef?.get() === activity) currentActivityRef = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivityStopped(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    // ─────────────────────────── BANNER ADS ───────────────────────────

    fun loadBanner(
        activity: Activity,
        adUnitId: String = AdMobIds.banner(),
        adSize: AdSize = getAdaptiveAdSize(activity),
        remoteKey: String,
        onLoaded: (AdView) -> Unit,
        onFailed: (() -> Unit)? = null
    ) {
        if (!canRequest() || !isBannerEnabled(remoteKey) || adUnitId.isEmpty() || !isAlive(activity)) {
            postOnMain { onFailed?.invoke() }
            return
        }

        val adView = AdView(activity)
        val request = BannerAdRequest.Builder(adUnitId, adSize).build()
        adView.loadAd(request, object : AdLoadCallback<BannerAd> {
            override fun onAdLoaded(ad: BannerAd) {
                ad.adEventCallback = object : BannerAdEventCallback {
                    override fun onAdClicked() = markAdClicked()
                }
                postOnMain {
                    if (isAlive(activity)) onLoaded(adView) else adView.destroy()
                }
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                Log.w(TAG, "Banner load failed ($remoteKey): ${adError.message} (code: ${adError.code})")
                postOnMain {
                    adView.destroy()
                    onFailed?.invoke()
                }
            }
        })
    }

    private fun getUsableWindowSizeDp(activity: Activity): Pair<Int, Int> {
        val metrics = activity.resources.displayMetrics
        val density = metrics.density.coerceAtLeast(1f)
        val (widthPx, heightPx) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val windowMetrics = activity.windowManager.currentWindowMetrics
            val bounds = windowMetrics.bounds
            val insets = windowMetrics.windowInsets.getInsetsIgnoringVisibility(
                android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout()
            )
            val usableW = (bounds.width() - insets.left - insets.right)
                .takeIf { it > 0 } ?: metrics.widthPixels
            val usableH = (bounds.height() - insets.top - insets.bottom)
                .takeIf { it > 0 } ?: metrics.heightPixels
            usableW to usableH
        } else {
            val w = metrics.widthPixels
            val h = metrics.heightPixels
            val statusId = activity.resources.getIdentifier("status_bar_height", "dimen", "android")
            val navId = activity.resources.getIdentifier("navigation_bar_height", "dimen", "android")
            val statusPx = if (statusId > 0) activity.resources.getDimensionPixelSize(statusId) else 0
            val navPx = if (navId > 0) activity.resources.getDimensionPixelSize(navId) else 0
            w to (h - statusPx - navPx).coerceAtLeast(h / 2)
        }
        val widthDp = (widthPx / density).toInt().coerceAtLeast(320)
        val usableHeightDp = (heightPx / density).toInt().coerceAtLeast(240)
        return widthDp to usableHeightDp
    }

    fun getAdaptiveAdSize(activity: Activity): AdSize {
        val (widthDp, usableHeightDp) = getUsableWindowSizeDp(activity)
        val isLandscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

        val maxBannerHeightDp = when {
            isLandscape || usableHeightDp < 580 -> 50
            usableHeightDp < 680 -> (usableHeightDp * 0.082f).toInt().coerceIn(50, 56)
            usableHeightDp < 800 -> (usableHeightDp * 0.082f).toInt().coerceIn(54, 62)
            usableHeightDp < 940 -> (usableHeightDp * 0.082f).toInt().coerceIn(60, 72)
            else -> (usableHeightDp * 0.085f).toInt().coerceIn(72, 90)
        }

        @Suppress("DEPRECATION")
        val anchored = AdSize.getCurrentOrientationAnchoredAdaptiveBannerAdSize(activity, widthDp)
        return if (anchored.height in 50..maxBannerHeightDp) {
            anchored
        } else {
            AdSize.getInlineAdaptiveBannerAdSize(widthDp, maxBannerHeightDp)
        }
    }

    fun getBannerVerticalPaddingPx(activity: Activity): Int {
        val (_, usableHeightDp) = getUsableWindowSizeDp(activity)
        val isLandscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val padDp = when {
            isLandscape || usableHeightDp < 600 -> 4
            usableHeightDp < 740 -> 5
            usableHeightDp < 900 -> 6
            else -> 8
        }
        return (padDp * activity.resources.displayMetrics.density).toInt()
    }

    // ─────────────────────────── SPLASH INTERSTITIAL ───────────────────────────

    fun loadAndShowSplashInterstitial(
        activity: Activity,
        adUnitId: String,
        remoteKey: String,
        onShown: () -> Unit,
        onDismissedOrFailed: () -> Unit,
        timeoutMs: Long = SPLASH_TIMEOUT_MS
    ) {
        val finish = once {
            isAppOpenDisabled = false
            if (isAlive(activity)) onDismissedOrFailed()
        }

        if (!canRequest() || !isInterstitialEnabled(remoteKey) || adUnitId.isEmpty() ||
            !isAlive(activity) || isShowingAd || isSplashInterstitialLoading
        ) {
            postOnMain(finish)
            return
        }

        isSplashInterstitialLoading = true
        val timedOut = AtomicBoolean(false)
        val timeout = Runnable {
            timedOut.set(true)
            finish()
        }
        if (timeoutMs > 0) mainHandler.postDelayed(timeout, timeoutMs)

        InterstitialAd.load(AdRequest.Builder(adUnitId).build(), object : AdLoadCallback<InterstitialAd> {
            override fun onAdLoaded(ad: InterstitialAd) {
                isSplashInterstitialLoading = false
                postOnMain {
                    mainHandler.removeCallbacks(timeout)
                    if (timedOut.get() || !isVisible(activity, Lifecycle.State.RESUMED) || isShowingAd) {
                        cacheInterstitial(ad)
                        finish()
                        return@postOnMain
                    }

                    ad.adEventCallback = object : InterstitialAdEventCallback {
                        override fun onAdShowedFullScreenContent() {
                            isShowingAd = true
                            isAppOpenDisabled = true
                            postOnMain(onShown)
                        }

                        override fun onAdClicked() = markAdClicked()

                        override fun onAdDismissedFullScreenContent() {
                            onFullScreenEnded()
                            postOnMain {
                                loadInterstitial(PreferencesKeys.InterstitialMain)
                                finish()
                            }
                        }

                        override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                            Log.e(TAG, "Splash interstitial show failed: ${fullScreenContentError.message}")
                            onFullScreenEnded()
                            postOnMain(finish)
                        }
                    }
                    showSafely(activity, onError = finish) { ad.show(activity) }
                }
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                isSplashInterstitialLoading = false
                Log.w(TAG, "Splash interstitial load failed: ${adError.message} (code: ${adError.code})")
                postOnMain {
                    mainHandler.removeCallbacks(timeout)
                    finish()
                }
            }
        })
    }

    // ─────────────────────────── INTERSTITIAL ADS ───────────────────────────

    fun loadInterstitial(remoteKey: String, adUnitId: String = AdMobIds.interstitial()) {
        if (!canRequest() || !isInterstitialEnabled(remoteKey) || adUnitId.isEmpty()) return
        synchronized(this) {
            if (hasFreshInterstitial() || isInterstitialLoading) return
            interstitialAd = null
            isInterstitialLoading = true
        }

        InterstitialAd.load(AdRequest.Builder(adUnitId).build(), object : AdLoadCallback<InterstitialAd> {
            override fun onAdLoaded(ad: InterstitialAd) {
                isInterstitialLoading = false
                cacheInterstitial(ad)
                postOnMain { interstitialRetry.reset() }
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                isInterstitialLoading = false
                Log.w(TAG, "Interstitial load failed ($remoteKey): ${adError.message} (code: ${adError.code})")
                postOnMain { interstitialRetry.schedule { loadInterstitial(remoteKey, adUnitId) } }
            }
        })
    }

    fun showInterstitial(
        activity: Activity,
        remoteKey: String,
        adUnitId: String = AdMobIds.interstitial(),
        onDone: () -> Unit
    ) {
        val done = once(onDone)

        if (!canRequest() || !isInterstitialEnabled(remoteKey) || adUnitId.isEmpty()) {
            done()
            return
        }
        if (isShowingAd || !isVisible(activity, Lifecycle.State.RESUMED) || !fullScreenGapElapsed()) {
            done()
            loadInterstitial(remoteKey, adUnitId)
            return
        }

        val ad = takeFreshInterstitial()
        if (ad == null) {
            done()
            loadInterstitial(remoteKey, adUnitId)
            return
        }

        ad.adEventCallback = object : InterstitialAdEventCallback {
            override fun onAdShowedFullScreenContent() {
                isShowingAd = true
            }

            override fun onAdClicked() = markAdClicked()

            override fun onAdDismissedFullScreenContent() {
                onFullScreenEnded()
                postOnMain {
                    loadInterstitial(remoteKey, adUnitId)
                    done()
                }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                Log.e(TAG, "Interstitial show failed: ${fullScreenContentError.message}")
                onFullScreenEnded()
                postOnMain {
                    loadInterstitial(remoteKey, adUnitId)
                    done()
                }
            }
        }
        showSafely(activity, onError = {
            loadInterstitial(remoteKey, adUnitId)
            done()
        }) { ad.show(activity) }
    }

    private fun cacheInterstitial(ad: InterstitialAd) = synchronized(this) {
        if (!hasFreshInterstitial()) {
            interstitialAd = ad
            interstitialLoadTime = SystemClock.elapsedRealtime()
        }
    }

    private fun hasFreshInterstitial(): Boolean =
        interstitialAd != null && SystemClock.elapsedRealtime() - interstitialLoadTime < INTERSTITIAL_VALIDITY_MS

    private fun takeFreshInterstitial(): InterstitialAd? = synchronized(this) {
        val ad = interstitialAd?.takeIf { hasFreshInterstitial() }
        interstitialAd = null
        ad
    }

    // ─────────────────────────── APP OPEN ADS ───────────────────────────

    fun loadAppOpenAd(adUnitId: String = AdMobIds.openApp()) {
        if (!canRequest() || !isAppOpenEnabled() || adUnitId.isEmpty()) return
        synchronized(this) {
            if (isAppOpenAdReady() || isAppOpenLoading) return
            appOpenAd = null
            isAppOpenLoading = true
        }

        AppOpenAd.load(AdRequest.Builder(adUnitId).build(), object : AdLoadCallback<AppOpenAd> {
            override fun onAdLoaded(ad: AppOpenAd) {
                synchronized(this@AdHelper) {
                    appOpenAd = ad
                    appOpenLoadTime = SystemClock.elapsedRealtime()
                    isAppOpenLoading = false
                }
                postOnMain { appOpenRetry.reset() }
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                isAppOpenLoading = false
                Log.w(TAG, "App open load failed: ${adError.message} (code: ${adError.code})")
                postOnMain { appOpenRetry.schedule { loadAppOpenAd(adUnitId) } }
            }
        })
    }

    private fun isAppOpenAdReady(): Boolean =
        appOpenAd != null && SystemClock.elapsedRealtime() - appOpenLoadTime < APP_OPEN_VALIDITY_MS

    fun showAppOpenAd(
        activity: Activity,
        adUnitId: String = AdMobIds.openApp(),
        onDone: () -> Unit
    ) {
        val done = once(onDone)

        if (suppressNextAppOpen) {
            suppressNextAppOpen = false
            done()
            loadAppOpenAd(adUnitId)
            return
        }

        if (!canRequest() || !isAppOpenEnabled() || isAppOpenDisabled || isShowingAd ||
            !isVisible(activity, Lifecycle.State.CREATED) || !fullScreenGapElapsed()
        ) {
            done()
            loadAppOpenAd(adUnitId)
            return
        }

        val ad = synchronized(this) {
            appOpenAd?.takeIf { isAppOpenAdReady() }.also { appOpenAd = null }
        }
        if (ad == null) {
            done()
            loadAppOpenAd(adUnitId)
            return
        }

        ad.adEventCallback = object : AppOpenAdEventCallback {
            override fun onAdShowedFullScreenContent() {
                isShowingAd = true
            }

            override fun onAdClicked() = markAdClicked()

            override fun onAdDismissedFullScreenContent() {
                onFullScreenEnded()
                postOnMain {
                    loadAppOpenAd(adUnitId)
                    done()
                }
            }

            override fun onAdFailedToShowFullScreenContent(fullScreenContentError: FullScreenContentError) {
                Log.e(TAG, "App open show failed: ${fullScreenContentError.message}")
                onFullScreenEnded()
                postOnMain {
                    loadAppOpenAd(adUnitId)
                    done()
                }
            }
        }
        showSafely(activity, onError = {
            loadAppOpenAd(adUnitId)
            done()
        }) { ad.show(activity) }
    }

    // ─────────────────────────── NATIVE ADS ───────────────────────────

    private fun buildNativeAdRequest(adUnitId: String): NativeAdRequest =
        NativeAdRequest.Builder(adUnitId, listOf(NativeAd.NativeAdType.NATIVE))
            .setAdChoicesPlacement(AdChoicesPlacement.TOP_RIGHT)
            .setMediaAspectRatio(NativeAd.NativeMediaAspectRatio.LANDSCAPE)
            .setVideoOptions(VideoOptions.Builder().setStartMuted(true).build())
            .build()

    private fun hasFreshNative(): Boolean =
        cachedNativeAd != null && SystemClock.elapsedRealtime() - cachedNativeLoadTime < NATIVE_VALIDITY_MS

    private fun takeFreshNative(): NativeAd? = synchronized(this) {
        val ad = cachedNativeAd?.takeIf { hasFreshNative() }
        cachedNativeAd = null
        ad
    }

    fun preloadNativeAd(
        remoteKey: String = PreferencesKeys.NativeHome,
        adUnitId: String = AdMobIds.native()
    ) {
        if (!canRequest() || !isNativeEnabled(remoteKey) || adUnitId.isEmpty()) return
        val staleAd = synchronized(this) {
            if (hasFreshNative() || isNativePreloading) return
            val old = cachedNativeAd
            cachedNativeAd = null
            isNativePreloading = true
            old
        }
        if (staleAd != null) {
            postOnMain { runCatching { staleAd.destroy() } }
        }

        NativeAdLoader.load(buildNativeAdRequest(adUnitId), object : NativeAdLoaderCallback {
            override fun onNativeAdLoaded(nativeAd: NativeAd) {
                nativeAd.adEventCallback = object : NativeAdEventCallback {
                    override fun onAdClicked() = markAdClicked()
                }
                synchronized(this@AdHelper) {
                    isNativePreloading = false
                    if (!hasFreshNative()) {
                        cachedNativeAd = nativeAd
                        cachedNativeLoadTime = SystemClock.elapsedRealtime()
                    } else {
                        postOnMain { nativeAd.destroy() }
                    }
                }
            }

            override fun onAdFailedToLoad(adError: LoadAdError) {
                isNativePreloading = false
                Log.w(TAG, "Native preload failed ($remoteKey): ${adError.message} (code: ${adError.code})")
            }
        })
    }

    fun loadNativeAd(
        remoteKey: String,
        adUnitId: String = AdMobIds.native(),
        onLoaded: (NativeAd) -> Unit,
        onFailed: (() -> Unit)? = null
    ) {
        awaitSdkReady {
            if (!canRequest() || !isNativeEnabled(remoteKey) || adUnitId.isEmpty()) {
                postOnMain { onFailed?.invoke() }
                return@awaitSdkReady
            }

            if (adUnitId == AdMobIds.native()) {
                val cached = takeFreshNative()
                if (cached != null) {
                    postOnMain { onLoaded(cached) }
                    preloadNativeAd(remoteKey, adUnitId)
                    return@awaitSdkReady
                }
            }

            NativeAdLoader.load(buildNativeAdRequest(adUnitId), object : NativeAdLoaderCallback {
                override fun onNativeAdLoaded(nativeAd: NativeAd) {
                    nativeAd.adEventCallback = object : NativeAdEventCallback {
                        override fun onAdClicked() = markAdClicked()
                    }
                    postOnMain { onLoaded(nativeAd) }
                }

                override fun onAdFailedToLoad(adError: LoadAdError) {
                    Log.w(TAG, "Native ad failed ($remoteKey): ${adError.message} (code: ${adError.code})")
                    postOnMain { onFailed?.invoke() }
                }
            })
        }
    }

    fun populateNativeAdView(nativeAd: NativeAd, adView: NativeAdView) {
        if (adView.getTag(R.id.nativeAdView) === nativeAd) return
        adView.setTag(R.id.nativeAdView, nativeAd)

        adView.headlineView = adView.findViewById<TextView>(R.id.ad_headline)?.apply {
            text = nativeAd.headline
        }
        adView.bodyView = adView.findViewById<TextView>(R.id.ad_body)?.apply {
            text = nativeAd.body
            visibility = if (!nativeAd.body.isNullOrBlank()) View.VISIBLE else View.GONE
        }
        adView.callToActionView = adView.findViewById<Button>(R.id.ad_call_to_action)?.apply {
            text = nativeAd.callToAction
            visibility = if (!nativeAd.callToAction.isNullOrBlank()) View.VISIBLE else View.GONE
        }
        adView.iconView = adView.findViewById<ImageView>(R.id.ad_app_icon)?.apply {
            setImageDrawable(nativeAd.icon?.drawable)
            visibility = if (nativeAd.icon != null) View.VISIBLE else View.GONE
        }

        val mediaView = adView.findViewById<MediaView>(R.id.ad_media)?.apply {
            visibility = View.VISIBLE
        }
        adView.registerNativeAd(nativeAd, mediaView)
    }

    // ─────────────────────────── HELPERS ───────────────────────────

    private fun showSafely(activity: Activity, onError: () -> Unit, show: () -> Unit) {
        postOnMain {
            if (!isAlive(activity)) {
                onError()
                return@postOnMain
            }
            isShowingAd = true
            try {
                show()
            } catch (e: Throwable) {
                Log.e(TAG, "show() threw", e)
                onFullScreenEnded()
                onError()
            }
        }
    }

    private fun once(block: () -> Unit): () -> Unit {
        val called = AtomicBoolean(false)
        return { if (called.compareAndSet(false, true)) block() }
    }

    private class Retry {
        private var attempt = 0
        private var pending: Runnable? = null

        fun schedule(action: () -> Unit) {
            val delay = RETRY_DELAYS_MS.getOrNull(attempt) ?: return
            attempt++
            pending?.let(mainHandler::removeCallbacks)
            pending = Runnable {
                pending = null
                action()
            }.also { mainHandler.postDelayed(it, delay) }
        }

        fun reset() {
            attempt = 0
            pending?.let(mainHandler::removeCallbacks)
            pending = null
        }
    }
}

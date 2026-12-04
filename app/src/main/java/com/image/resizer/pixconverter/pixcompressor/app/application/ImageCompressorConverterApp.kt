package com.image.resizer.pixconverter.pixcompressor.app.application

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.Log
import androidx.core.content.getSystemService
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import androidx.work.WorkManager
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.decode.SvgDecoder
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.analytics.analytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.activities.PrivacyPolicyActivity
import com.image.resizer.pixconverter.pixcompressor.app.activities.SplashActivity
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.managers.LanguageManager
import com.image.resizer.pixconverter.pixcompressor.app.managers.ThemeManager
import com.image.resizer.pixconverter.pixcompressor.app.notifications.DailyNotificationHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.UniversalCoilDecoder
import io.paperdb.Paper
import java.lang.ref.WeakReference

class ImageCompressorConverterApp :
    Application(),
    Configuration.Provider,
    ImageLoaderFactory,
    Application.ActivityLifecycleCallbacks,
    DefaultLifecycleObserver {

    companion object {
        private const val TAG = "ImageMasterApp"
        lateinit var instance: ImageCompressorConverterApp
            private set
    }

    @Volatile
    private var firebaseAnalytics: FirebaseAnalytics? = null
    private var currentActivityRef: WeakReference<Activity>? = null

    override fun onCreate() {
        super<Application>.onCreate()
        instance = this
        Paper.init(this)
        ThemeManager.applyTheme(PaperUtils.getTheme())
        LanguageManager.applyLanguage(this, PaperUtils.getLanguage())

        // Register App Open Ad foreground lifecycle observer
        AdHelper.isAppOpenDisabled = true
        registerActivityLifecycleCallbacks(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)

        createNotificationChannels()
        DailyNotificationHelper.createNotificationChannel(this)
        runCatching { WorkManager.initialize(this, workManagerConfiguration) }

        val privacyAccepted = PaperUtils.isPrivacyAccepted()
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            DailyNotificationHelper.scheduleDailyReminder(this)
            initFirebaseSafely()
            if (privacyAccepted) {
                AdHelper.init(application = this) {
                    Log.d(TAG, "AdHelper ready")
                }
            }
        }, "app-bg-init").start()
    }

    private fun initFirebaseSafely() {
        runCatching {
            val hasFirebase = FirebaseApp.getApps(this).isNotEmpty() || FirebaseApp.initializeApp(this) != null
            if (!hasFirebase) {
                Log.i(TAG, "FirebaseApp not initialized (add app/google-services.json to enable Firebase services)")
                return
            }
            firebaseAnalytics = runCatching { Firebase.analytics }
                .onFailure { Log.w(TAG, "Firebase Analytics init error", it) }
                .getOrNull()

            runCatching {
                FirebaseCrashlytics.getInstance().isCrashlyticsCollectionEnabled = !BuildConfig.DEBUG
            }.onFailure { Log.w(TAG, "Firebase Crashlytics init error", it) }
        }.onFailure {
            Log.w(TAG, "Firebase init skipped: ${it.message}")
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        val activity = currentActivityRef?.get() ?: return
        if (!PaperUtils.isPrivacyAccepted()) return
        if (!isEligibleForAppOpen(activity)) {
            Log.d(TAG, "App open skipped on ${activity.javaClass.simpleName}")
            return
        }
        AdHelper.showAppOpenAd(activity) {}
    }

    private fun isEligibleForAppOpen(activity: Activity): Boolean {
        if (activity is SplashActivity || activity is PrivacyPolicyActivity) return false
        if (activity.isFinishing || activity.isDestroyed) return false
        val name = activity.javaClass.name
        return !name.startsWith("com.google.android.libraries.ads") &&
            !name.startsWith("com.google.android.gms.ads")
    }

    override fun onActivityStarted(activity: Activity) {
        currentActivityRef = WeakReference(activity)
    }

    override fun onActivityResumed(activity: Activity) {
        currentActivityRef = WeakReference(activity)
        if (activity is SplashActivity || activity is PrivacyPolicyActivity) {
            AdHelper.isAppOpenDisabled = true
        }
    }

    override fun onActivityStopped(activity: Activity) {
        if (currentActivityRef?.get() === activity) currentActivityRef = null
    }

    override fun onActivityDestroyed(activity: Activity) {
        if (currentActivityRef?.get() === activity) currentActivityRef = null
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(SvgDecoder.Factory())
                add(UniversalCoilDecoder.Factory())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    add(ImageDecoderDecoder.Factory())
                } else {
                    add(GifDecoder.Factory())
                }
            }
            .crossfade(true)
            .build()
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setMinimumLoggingLevel(Log.INFO)
            .setMaxSchedulerLimit(50)
            .build()

    private fun createNotificationChannels() {
        val notificationManager = getSystemService<NotificationManager>() ?: return

        val batchChannel = NotificationChannel(
            AppConstants.CHANNEL_BATCH_PROCESSING,
            "Batch Processing",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows progress for batch image operations"
            setShowBadge(false)
        }

        val completionChannel = NotificationChannel(
            AppConstants.CHANNEL_COMPLETION,
            "Processing Complete",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Notifies when image processing is complete"
        }

        notificationManager.createNotificationChannels(
            listOf(batchChannel, completionChannel)
        )
    }
}

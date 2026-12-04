package com.image.resizer.pixconverter.pixcompressor.app.ads

object PreferencesKeys {
    const val PREFS_NAME = "remote_config_ads_prefs"

    // Single Ad Unit ID Key per Format (1 Banner, 1 Interstitial, 1 Native, 1 App Open)
    const val KEY_APP_ID = "app_id"
    const val KEY_BANNER_ID = "admob_banner_id"
    const val KEY_INTERSTITIAL_ID = "admob_interstitial_id"
    const val KEY_NATIVE_ID = "admob_native_id"
    const val KEY_OPEN_APP_ID = "admob_open_app_id"

    // Global & App Open
    const val all_Ads = "all_Ads"
    const val AppOpenAdv = "AppOpenAdv"

    // Banner Placements (Main, Permissions, Preview Sheet, Fullscreen Viewer)
    const val MainBanner = "MainBanner"
    const val PermissionBanner = "PermissionBanner"
    const val OnBoardingBanner = "OnBoardingBanner"
    const val PreviewSheetBanner = "PreviewSheetBanner"
    const val FullscreenViewerBanner = "FullscreenViewerBanner"

    // Native Ads
    const val NativeHome = "NativeHome"
    const val NativeList = "NativeList"

    // Interstitial Ads — Splash & Onboarding
    const val SplashInterstitial = "SplashInterstitial"
    const val OnBoardingInterstitial = "OnBoardingInterstitial"
    const val PermissionInterstitial = "PermissionInterstitial"
    const val InterstitialMain = "InterstitialMain"

    // Interstitial Ads — Main Buttons (Home, Tools, Batch, Recent, Drawer)
    const val InterstitialQuickCompress = "InterstitialQuickCompress"
    const val InterstitialToolCompress = "InterstitialToolCompress"
    const val InterstitialToolConvert = "InterstitialToolConvert"
    const val InterstitialToolResize = "InterstitialToolResize"
    const val InterstitialToolCrop = "InterstitialToolCrop"
    const val InterstitialToolRotate = "InterstitialToolRotate"
    const val InterstitialToolAspect = "InterstitialToolAspect"
    const val InterstitialBatch = "InterstitialBatch"
    const val InterstitialRecentFiles = "InterstitialRecentFiles"
    const val InterstitialSavedFiles = "InterstitialSavedFiles"
    const val InterstitialDrawerSettings = "InterstitialDrawerSettings"
    const val InterstitialDrawerAbout = "InterstitialDrawerAbout"

    /** All boolean placement flags synced from Firebase Remote Config (default = true). */
    val ALL_PLACEMENT_KEYS: Set<String> = hashSetOf(
        all_Ads,
        AppOpenAdv,
        MainBanner,
        PermissionBanner,
        OnBoardingBanner,
        PreviewSheetBanner,
        FullscreenViewerBanner,
        NativeHome,
        NativeList,
        SplashInterstitial,
        OnBoardingInterstitial,
        PermissionInterstitial,
        InterstitialMain,
        InterstitialQuickCompress,
        InterstitialToolCompress,
        InterstitialToolConvert,
        InterstitialToolResize,
        InterstitialToolCrop,
        InterstitialToolRotate,
        InterstitialToolAspect,
        InterstitialBatch,
        InterstitialRecentFiles,
        InterstitialSavedFiles,
        InterstitialDrawerSettings,
        InterstitialDrawerAbout
    )
}

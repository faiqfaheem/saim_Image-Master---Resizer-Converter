package com.image.resizer.pixconverter.pixcompressor.app.activities

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import com.image.resizer.pixconverter.pixcompressor.app.BuildConfig
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ActivityMainBinding
import com.image.resizer.pixconverter.pixcompressor.app.managers.LanguageManager
import com.image.resizer.pixconverter.pixcompressor.app.managers.ThemeManager
import com.image.resizer.pixconverter.pixcompressor.app.utils.BannerAdController
import com.image.resizer.pixconverter.pixcompressor.app.utils.ExitAppDialog
import com.image.resizer.pixconverter.pixcompressor.app.utils.FileUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.InAppUpdateHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ShareUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolAds
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolChainBottomSheet
import kotlin.math.abs

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController
    private lateinit var banner: BannerAdController
    private lateinit var inAppUpdateHelper: InAppUpdateHelper

    private var drawerProgress = 0f
    private var isDrawerOpen = false
    private var isUpdatingThemeSwitch = false
    private var drawerAnimator: ValueAnimator? = null
    private var exitDialog: Dialog? = null

    // Interactive 3D Drawer swipe state
    private var touchSlop = 24f
    private var edgeSlopPx = 28f
    private var dragDownX = 0f
    private var dragDownY = 0f
    private var dragStartProgress = 0f
    private var isDraggingDrawer = false
    private var canStartEdgeDrag = false
    private var velocityTracker: VelocityTracker? = null

    // Deferred external share intent (survives Splash screen cleanly)
    private var pendingSingleShareUri: Uri? = null
    private var pendingMultiShareUris: ArrayList<Uri>? = null

    private val topLevelDrawerDestinations = setOf(
        R.id.homeFragment,
        R.id.recentFilesFragment,
        R.id.settingsFragment
    )

    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            when {
                isDrawerOpen -> closeDrawer()
                ::navController.isInitialized && navController.currentDestination?.id == R.id.homeFragment -> {
                    showExitDialog()
                }
                else -> {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                }
            }
        }
    }

    private fun updateBackCallbackState() {
        val onHome = ::navController.isInitialized &&
            navController.currentDestination?.id == R.id.homeFragment
        backCallback.isEnabled = isDrawerOpen || onHome
    }

    private fun showExitDialog() {
        if (exitDialog?.isShowing == true) return
        exitDialog = ExitAppDialog.show(this) {
            finishAffinity()
        }
    }

    override fun attachBaseContext(newBase: Context) {
        val language = PaperUtils.getLanguage()
        super.attachBaseContext(LanguageManager.wrapContext(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme()
        super.onCreate(savedInstanceState)
        // Strict Privacy Policy gate: if launched externally before accepting, redirect to PrivacyPolicyActivity
        if (!PaperUtils.isPrivacyAccepted()) {
            startActivity(Intent(this, PrivacyPolicyActivity::class.java))
            finish()
            return
        }
        InsetsHelper.enableEdgeToEdge(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        edgeSlopPx = 28f * resources.displayMetrics.density

        InsetsHelper.applySystemBars(binding.drawerContent)
        setupContentBottomInset()
        onBackPressedDispatcher.addCallback(this, backCallback)

        AdHelper.onSplashFinished()
        banner = BannerAdController(
            activity = this,
            banner = binding.layoutBannerAd,
            remoteKey = PreferencesKeys.MainBanner,
            applyDefaultVerticalPadding = true
        ).also { it.load() }

        ToolAds.preload(PreferencesKeys.InterstitialMain)
        AdHelper.awaitSdkReady { AdHelper.loadAppOpenAd() }

        inAppUpdateHelper = InAppUpdateHelper(this) { binding.contentInnerContainer }
        inAppUpdateHelper.checkForUpdate()

        setup3dCamera()
        setupNavigation(savedInstanceState)
        setupDrawerMenu()
        captureSharedIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureSharedIntent(intent)
        if (!::navController.isInitialized) return
        if (navController.currentDestination?.id != R.id.splashFragment) {
            consumePendingSharedIntent()
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (::banner.isInitialized) banner.onConfigurationChanged()
        refreshStatusBarIcons()
    }

    private fun applyTheme() {
        val mode = when (PaperUtils.getTheme()) {
            AppConstants.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            AppConstants.THEME_DARK  -> AppCompatDelegate.MODE_NIGHT_YES
            else                     -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun setupContentBottomInset() {
        // NOTE: MaterialCardView ignores View.setPadding() (no-op in CardView),
        // so apply the solid bottom nav bar inset on the inner FrameLayout instead!
        ViewCompat.setOnApplyWindowInsetsListener(binding.contentInnerContainer) { v, insets ->
            val isSplash = ::navController.isInitialized &&
                navController.currentDestination?.id == R.id.splashFragment
            val navBars = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bottomPad = if (isSplash) 0 else maxOf(navBars.bottom, ime.bottom)
            v.setPadding(navBars.left, 0, navBars.right, bottomPad)
            if (::banner.isInitialized) {
                val destId = if (::navController.isInitialized) navController.currentDestination?.id else null
                val hideForScreen = destId == R.id.onboardingFragment ||
                    destId == R.id.privacyPolicyFragment ||
                    destId == R.id.splashFragment
                banner.suppressed = hideForScreen || ime.bottom > 0
            }
            if (isSplash) {
                insets
            } else {
                WindowInsetsCompat.Builder(insets)
                    .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.NONE)
                    .setInsets(WindowInsetsCompat.Type.ime(), Insets.NONE)
                    .build()
            }
        }
        ViewCompat.requestApplyInsets(binding.contentInnerContainer)
    }

    private fun setup3dCamera() {
        val distance = 18000f * resources.displayMetrics.density
        binding.contentCard.cameraDistance = distance
        binding.contentShadowCard.cameraDistance = distance
    }

    private fun setupNavigation(savedInstanceState: Bundle?) {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController

        if (savedInstanceState == null) {
            val graph = navController.navInflater.inflate(R.navigation.nav_graph)
            graph.setStartDestination(
                if (PaperUtils.isOnboardingCompleted()) R.id.homeFragment else R.id.onboardingFragment
            )
            navController.setGraph(graph, null)
        }

        navController.addOnDestinationChangedListener { _, destination, _ ->
            updateActiveDrawerItem(destination.id)
            if (isDrawerOpen) closeDrawer()
            updateBackCallbackState()
            ViewCompat.requestApplyInsets(binding.contentInnerContainer)

            if (::banner.isInitialized) {
                val hideForScreen = destination.id == R.id.onboardingFragment ||
                    destination.id == R.id.privacyPolicyFragment ||
                    destination.id == R.id.splashFragment
                banner.suppressed = hideForScreen
            }

            if (destination.id == R.id.splashFragment) {
                InsetsHelper.setLightBackgroundIcons(this, lightBackground = false)
            } else {
                InsetsHelper.applyAutoBarIcons(this)
                if (destination.id == R.id.homeFragment && hasPendingSharedIntent()) {
                    binding.drawerRoot.post { consumePendingSharedIntent() }
                }
            }
        }
    }

    private fun setupDrawerMenu() = with(binding) {
        drawerScrimOverlay.setOnClickListener { closeDrawer() }

        navDrawerHome.setOnClickListener { navigateFromDrawer(R.id.homeFragment, popToHome = true) }
        navDrawerBatch.setOnClickListener {
            navigateFromDrawer(R.id.batchFragment, adRemoteKey = PreferencesKeys.InterstitialBatch)
        }
        navDrawerRecent.setOnClickListener {
            navigateFromDrawer(R.id.recentFilesFragment, adRemoteKey = PreferencesKeys.InterstitialRecentFiles)
        }
        navDrawerSettings.setOnClickListener {
            navigateFromDrawer(R.id.settingsFragment, adRemoteKey = PreferencesKeys.InterstitialDrawerSettings)
        }
        navDrawerAbout.setOnClickListener {
            navigateFromDrawer(R.id.aboutFragment, adRemoteKey = PreferencesKeys.InterstitialDrawerAbout)
        }
        navDrawerPrivacy.setOnClickListener { navigateFromDrawer(R.id.privacyPolicyFragment) }
        navDrawerShare.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            closeDrawer()
            binding.contentCard.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    runCatching { ShareUtils.shareApp(this@MainActivity) }
                }
            }, 140L)
        }
        navDrawerRate.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            closeDrawer()
            binding.contentCard.postDelayed({
                if (!isFinishing && !isDestroyed) {
                    runCatching { ShareUtils.openPlayStore(this@MainActivity) }
                }
            }, 140L)
        }

        tvDrawerVersion.text = "${getString(R.string.home_brand_title)} · v${BuildConfig.VERSION_NAME}"

        syncDrawerDarkModeToggle()
        navDrawerDarkMode.setOnClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            switchDrawerDarkMode.toggle()
        }
        switchDrawerDarkMode.setOnCheckedChangeListener { _, isChecked ->
            if (isUpdatingThemeSwitch) return@setOnCheckedChangeListener
            val targetTheme = if (isChecked) AppConstants.THEME_DARK else AppConstants.THEME_LIGHT
            PaperUtils.saveTheme(targetTheme)
            ThemeManager.applyTheme(targetTheme)
        }
    }

    override fun onResume() {
        super.onResume()
        syncDrawerDarkModeToggle()
        refreshStatusBarIcons()
        if (::inAppUpdateHelper.isInitialized) {
            inAppUpdateHelper.onResume()
        }
    }

    private fun refreshStatusBarIcons() {
        val destId = if (::navController.isInitialized) navController.currentDestination?.id else null
        when {
            isDrawerOpen || destId == R.id.splashFragment || destId == R.id.aboutFragment -> {
                InsetsHelper.setLightBackgroundIcons(this, lightBackground = false)
            }
            else -> InsetsHelper.applyAutoBarIcons(this)
        }
    }

    private fun isNightModeActive(): Boolean {
        val uiMode = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return uiMode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun syncDrawerDarkModeToggle() {
        val dark = isNightModeActive()
        isUpdatingThemeSwitch = true
        binding.switchDrawerDarkMode.isChecked = dark
        binding.ivDrawerDarkMode.setImageResource(
            if (dark) R.drawable.ic_dark_mode else R.drawable.ic_light_mode
        )
        isUpdatingThemeSwitch = false
    }

    private fun navigateFromDrawer(
        destinationId: Int,
        popToHome: Boolean = false,
        adRemoteKey: String? = null
    ) {
        binding.drawerRoot.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        val currentId = navController.currentDestination?.id
        closeDrawer()

        if (currentId == destinationId) return

        binding.contentCard.postDelayed({
            if (isFinishing || isDestroyed) return@postDelayed
            val go = {
                runCatching {
                    if (popToHome) {
                        navController.popBackStack(R.id.homeFragment, false)
                    } else {
                        val options = NavOptions.Builder()
                            .setLaunchSingleTop(true)
                            .setPopUpTo(R.id.homeFragment, false)
                            .setEnterAnim(R.anim.slide_in_right)
                            .setExitAnim(R.anim.slide_out_left)
                            .setPopEnterAnim(R.anim.slide_in_left)
                            .setPopExitAnim(R.anim.slide_out_right)
                            .build()
                        navController.navigate(destinationId, null, options)
                    }
                }
            }
            if (adRemoteKey != null) {
                ToolAds.showThen(this@MainActivity, adRemoteKey) { go() }
            } else {
                go()
            }
        }, 120L)
    }

    private fun updateActiveDrawerItem(destinationId: Int) = with(binding) {
        val map = mapOf(
            R.id.homeFragment to navDrawerHome,
            R.id.batchFragment to navDrawerBatch,
            R.id.recentFilesFragment to navDrawerRecent,
            R.id.settingsFragment to navDrawerSettings,
            R.id.aboutFragment to navDrawerAbout,
            R.id.privacyPolicyFragment to navDrawerPrivacy
        )
        map.forEach { (id, view) ->
            view.setBackgroundResource(
                if (id == destinationId) R.drawable.bg_drawer_item_active
                else R.drawable.bg_drawer_item_ripple
            )
        }
    }

    private fun refreshDrawerStats() {
        syncDrawerDarkModeToggle()
        lifecycleScope.launch {
            val stats = withContext(Dispatchers.IO) {
                runCatching {
                    PaperUtils.getTotalSavedSpace() to PaperUtils.getRecentFiles().size
                }.getOrDefault(0L to 0)
            }
            if (isFinishing || isDestroyed) return@launch
            val (saved, recentCount) = stats
            binding.tvDrawerStats.text = if (saved > 0L) {
                getString(R.string.drawer_saved_badge, FileUtils.formatSize(saved))
            } else {
                getString(R.string.drawer_offline_studio)
            }
            binding.tvDrawerRecentCount.isVisible = recentCount > 0
            if (recentCount > 0) {
                binding.tvDrawerRecentCount.text = recentCount.toString()
            }
        }
    }

    // ─── Interactive 3D Drawer Touch Handling ─────────────────────────────────

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        val currentDest = if (::navController.isInitialized) navController.currentDestination?.id else null
        val swipeOpenAllowed = !isDrawerOpen && currentDest in topLevelDrawerDestinations
        val swipeCloseAllowed = isDrawerOpen

        if (!swipeOpenAllowed && !swipeCloseAllowed) {
            return super.dispatchTouchEvent(ev)
        }

        val width = binding.drawerRoot.width.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()
        val maxSlideX = width * 0.72f

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragDownX = ev.rawX
                dragDownY = ev.rawY
                dragStartProgress = drawerProgress
                isDraggingDrawer = false
                canStartEdgeDrag = (swipeOpenAllowed && ev.rawX <= edgeSlopPx) ||
                    (swipeCloseAllowed && ev.rawX >= maxSlideX * 0.45f)
                if (canStartEdgeDrag) {
                    velocityTracker?.recycle()
                    velocityTracker = VelocityTracker.obtain().apply { addMovement(ev) }
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (canStartEdgeDrag) {
                    velocityTracker?.addMovement(ev)
                    val dx = ev.rawX - dragDownX
                    val dy = ev.rawY - dragDownY

                    if (!isDraggingDrawer) {
                        val validDir = (swipeOpenAllowed && dx > touchSlop) ||
                            (swipeCloseAllowed && dx < -touchSlop)
                        if (validDir && abs(dx) > abs(dy) * 1.35f) {
                            isDraggingDrawer = true
                            drawerAnimator?.cancel()
                            if (swipeOpenAllowed) {
                                refreshDrawerStats()
                                InsetsHelper.setLightBackgroundIcons(this, lightBackground = false)
                            }
                            // Cancel child pressed/scroll state cleanly
                            val cancelEvent = MotionEvent.obtain(ev).apply {
                                action = MotionEvent.ACTION_CANCEL
                            }
                            super.dispatchTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                        } else if (abs(dy) > touchSlop) {
                            canStartEdgeDrag = false
                        }
                    }

                    if (isDraggingDrawer) {
                        val newProgress = (dragStartProgress + dx / maxSlideX).coerceIn(0f, 1f)
                        applyDrawerTransform(newProgress)
                        return true
                    }
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (isDraggingDrawer) {
                    velocityTracker?.addMovement(ev)
                    velocityTracker?.computeCurrentVelocity(1000)
                    val vx = velocityTracker?.xVelocity ?: 0f
                    velocityTracker?.recycle()
                    velocityTracker = null

                    val shouldOpen = when {
                        vx > 650f -> true
                        vx < -650f -> false
                        else -> drawerProgress >= 0.42f
                    }
                    isDraggingDrawer = false
                    canStartEdgeDrag = false
                    if (shouldOpen) {
                        isDrawerOpen = true
                        updateBackCallbackState()
                        InsetsHelper.setLightBackgroundIcons(this, lightBackground = false)
                        animateDrawer(1f)
                    } else {
                        isDrawerOpen = false
                        updateBackCallbackState()
                        InsetsHelper.applyAutoBarIcons(this)
                        animateDrawer(0f)
                    }
                    return true
                } else {
                    canStartEdgeDrag = false
                    velocityTracker?.recycle()
                    velocityTracker = null
                }
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    fun openDrawer() {
        if (isDrawerOpen) return
        isDrawerOpen = true
        updateBackCallbackState()
        refreshDrawerStats()
        InsetsHelper.setLightBackgroundIcons(this, lightBackground = false)
        animateDrawer(toProgress = 1f)
    }

    fun closeDrawer() {
        if (!isDrawerOpen && drawerProgress == 0f) return
        isDrawerOpen = false
        updateBackCallbackState()
        InsetsHelper.applyAutoBarIcons(this)
        animateDrawer(toProgress = 0f)
    }

    fun toggleDrawer() {
        if (isDrawerOpen) closeDrawer() else openDrawer()
    }

    private fun animateDrawer(toProgress: Float) {
        drawerAnimator?.cancel()
        val start = drawerProgress
        drawerAnimator = ValueAnimator.ofFloat(start, toProgress).apply {
            duration = 280L
            interpolator = PathInterpolator(0.22f, 1f, 0.36f, 1f)
            addUpdateListener { anim ->
                applyDrawerTransform(anim.animatedValue as Float)
            }
            start()
        }
    }

    private fun applyDrawerTransform(progress: Float) {
        drawerProgress = progress
        val width = binding.drawerRoot.width.takeIf { it > 0 }?.toFloat()
            ?: resources.displayMetrics.widthPixels.toFloat()
        val density = resources.displayMetrics.density
        val drawerW = binding.drawerContent.width.takeIf { it > 0 }?.toFloat() ?: (width * 0.68f)

        val maxSlideX = minOf(width * 0.70f, drawerW + 18f * density)
        val scale = 1f - (0.16f * progress)
        val rotationY = -10f * progress
        val cornerRadius = 24f * density * progress
        val elevation = 24f * density * progress

        with(binding.contentCard) {
            pivotX = 0f
            pivotY = height / 2f
            translationX = maxSlideX * progress
            scaleX = scale
            scaleY = scale
            this.rotationY = rotationY
            radius = cornerRadius
            cardElevation = elevation
        }

        with(binding.contentShadowCard) {
            visibility = if (progress > 0.01f) View.VISIBLE else View.INVISIBLE
            pivotX = 0f
            pivotY = height / 2f
            translationX = (maxSlideX * 0.90f) * progress
            scaleX = 1f - (0.21f * progress)
            scaleY = 1f - (0.21f * progress)
            this.rotationY = -12f * progress
            alpha = 0.48f * progress
        }

        with(binding.drawerContent) {
            translationX = -32f * density * (1f - progress)
            alpha = 0.55f + (0.45f * progress)
        }

        binding.drawerScrimOverlay.isVisible = progress > 0.05f
    }

    // ─── Smart External Share-To-App Handling ─────────────────────────────────

    fun hasPendingSharedIntent(): Boolean =
        pendingSingleShareUri != null || !pendingMultiShareUris.isNullOrEmpty()

    private fun captureSharedIntent(intent: Intent?) {
        intent ?: return
        if (intent.action != Intent.ACTION_SEND &&
            intent.action != Intent.ACTION_SEND_MULTIPLE
        ) return
        val mimeType = intent.type ?: return
        if (!mimeType.startsWith("image/")) return

        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                uri ?: return
                grantUriPermissionSafe(uri)
                pendingSingleShareUri = uri
                pendingMultiShareUris = null
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                if (uris.isNullOrEmpty()) return
                uris.forEach { grantUriPermissionSafe(it) }
                pendingMultiShareUris = uris
                pendingSingleShareUri = null
            }
        }
    }

    private fun consumePendingSharedIntent() {
        val singleUri = pendingSingleShareUri
        val multiUris = pendingMultiShareUris
        pendingSingleShareUri = null
        pendingMultiShareUris = null

        when {
            singleUri != null -> {
                ToolChainBottomSheet.showForSharedPhoto(
                    activity = this,
                    uri = singleUri,
                    title = getString(R.string.shared_photo_sheet_title),
                    subtitle = getString(R.string.shared_photo_sheet_sub)
                )
            }
            !multiUris.isNullOrEmpty() -> {
                if (::navController.isInitialized) {
                    runCatching {
                        navController.popBackStack(R.id.homeFragment, false)
                        navController.navigate(
                            R.id.batchFragment,
                            Bundle().apply { putParcelableArrayList("imageUris", multiUris) },
                            navOptionsSlideIn()
                        )
                    }
                }
            }
        }
    }

    private fun grantUriPermissionSafe(uri: Uri) {
        try {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: SecurityException) {}
    }

    private fun navOptionsSlideIn() = NavOptions.Builder()
        .setEnterAnim(R.anim.slide_in_right)
        .setExitAnim(R.anim.slide_out_left)
        .setPopEnterAnim(R.anim.slide_in_left)
        .setPopExitAnim(R.anim.slide_out_right)
        .build()

    override fun onSupportNavigateUp(): Boolean =
        (::navController.isInitialized && navController.navigateUp()) || super.onSupportNavigateUp()

    override fun onDestroy() {
        if (::inAppUpdateHelper.isInitialized) {
            inAppUpdateHelper.destroy()
        }
        exitDialog?.dismiss()
        exitDialog = null
        drawerAnimator?.cancel()
        drawerAnimator = null
        velocityTracker?.recycle()
        velocityTracker = null
        super.onDestroy()
    }
}

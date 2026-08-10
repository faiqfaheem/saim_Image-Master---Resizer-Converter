package com.image.resizer.pixconverter.pixcompressor.app.activities

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.navigation.NavController
import androidx.navigation.NavOptions
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.constants.AppConstants
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ActivityMainBinding
import com.image.resizer.pixconverter.pixcompressor.app.managers.LanguageManager
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var navController: NavController

    override fun attachBaseContext(newBase: Context) {
        val language = PaperUtils.getLanguage()
        super.attachBaseContext(LanguageManager.wrapContext(newBase, language))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        applyTheme()
        super.onCreate(savedInstanceState)
        InsetsHelper.enableEdgeToEdge(this)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsHelper.applyNavigationBar(binding.bottomNavigation)

        setupNavigation()
        handleSharedIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleSharedIntent(intent)
    }

    private fun applyTheme() {
        val mode = when (PaperUtils.getTheme()) {
            AppConstants.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            AppConstants.THEME_DARK  -> AppCompatDelegate.MODE_NIGHT_YES
            else                     -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun setupNavigation() {
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        navController = navHostFragment.navController

        binding.bottomNavigation.setupWithNavController(navController)

        navController.addOnDestinationChangedListener { _, destination, _ ->
            binding.bottomNavigation.visibility =
                if (destination.id in bottomNavDestinations) android.view.View.VISIBLE
                else android.view.View.GONE
        }
    }

    private val bottomNavDestinations = setOf(
        R.id.homeFragment,
        R.id.recentFilesFragment,
        R.id.settingsFragment
    )

    private fun handleSharedIntent(intent: Intent?) {
        intent ?: return
        if (intent.action != Intent.ACTION_SEND &&
            intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val mimeType = intent.type ?: return
        if (!mimeType.startsWith("image/")) return

        navController.popBackStack(R.id.homeFragment, false)

        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                uri ?: return
                grantUriPermissionSafe(uri)
                navController.navigate(R.id.compressorFragment,
                    Bundle().apply { putParcelable("imageUri", uri) }, navOptionsSlideIn())
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                uris ?: return
                uris.forEach { grantUriPermissionSafe(it) }
                navController.navigate(R.id.batchFragment,
                    Bundle().apply { putParcelableArrayList("imageUris", uris) }, navOptionsSlideIn())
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
        navController.navigateUp() || super.onSupportNavigateUp()
}
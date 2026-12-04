package com.image.resizer.pixconverter.pixcompressor.app.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.google.android.material.snackbar.Snackbar
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.ads.PreferencesKeys
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ActivityPermissionsBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.BannerAdController
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PermissionUtils
import com.image.resizer.pixconverter.pixcompressor.app.utils.ToolAds

class PermissionsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPermissionsBinding
    private lateinit var banner: BannerAdController
    private var isPermanentlyDenied = false
    private var isNavigating = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (PermissionUtils.hasAllRequiredPermissions(this)) {
            openMainActivityWithAd()
        } else {
            val showRationale = PermissionUtils.getRequiredPermissions().any { permission ->
                ActivityCompat.shouldShowRequestPermissionRationale(this, permission)
            }
            isPermanentlyDenied = !showRationale
            if (isPermanentlyDenied) {
                binding.tvPermSubtitle.text = getString(R.string.perm_denied_msg)
                binding.btnGrantPermission.text = getString(R.string.perm_open_settings)
                Snackbar.make(binding.root, R.string.perm_denied_title, Snackbar.LENGTH_SHORT).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (PermissionUtils.hasAllRequiredPermissions(this)) {
            openMainActivity()
            return
        }

        InsetsHelper.enableEdgeToEdge(this)
        binding = ActivityPermissionsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsHelper.applySystemBars(binding.rootPermissions)

        banner = BannerAdController(
            activity = this,
            banner = binding.layoutBannerAd,
            remoteKey = PreferencesKeys.PermissionBanner,
        ).also { it.load() }

        ToolAds.preload(PreferencesKeys.PermissionInterstitial)

        binding.btnGrantPermission.setOnClickListener {
            if (isPermanentlyDenied) {
                openAppSettings()
            } else {
                runCatching { permissionLauncher.launch(PermissionUtils.getRequiredPermissions()) }
            }
        }

        binding.btnSkipPermission.setOnClickListener {
            openMainActivityWithAd()
        }
    }

    override fun onResume() {
        super.onResume()
        InsetsHelper.applyAutoBarIcons(this)
        if (!isNavigating && PermissionUtils.hasAllRequiredPermissions(this)) {
            openMainActivityWithAd()
        }
    }

    private fun openAppSettings() {
        runCatching {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
            startActivity(intent)
        }
    }

    private fun openMainActivityWithAd() {
        if (isNavigating) return
        isNavigating = true
        ToolAds.showThen(
            activity = this,
            remoteKey = PreferencesKeys.PermissionInterstitial,
            immediate = true
        ) {
            openMainActivity()
        }
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }
}

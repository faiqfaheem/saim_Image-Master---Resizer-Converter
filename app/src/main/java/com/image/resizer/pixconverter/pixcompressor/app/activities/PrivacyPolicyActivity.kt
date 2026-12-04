package com.image.resizer.pixconverter.pixcompressor.app.activities

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import androidx.appcompat.app.AppCompatActivity
import com.image.resizer.pixconverter.pixcompressor.app.ads.AdHelper
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ActivityPrivacyPolicyBinding
import com.image.resizer.pixconverter.pixcompressor.app.databinding.ItemPrivacySectionBinding
import com.image.resizer.pixconverter.pixcompressor.app.utils.InsetsHelper
import com.image.resizer.pixconverter.pixcompressor.app.utils.PaperUtils

/**
 * First-launch Privacy Policy consent Activity.
 * Strictly displays ZERO ads and makes ZERO ad SDK requests until the user accepts.
 * If already accepted, proceeds immediately to SplashActivity without prompting again.
 */
class PrivacyPolicyActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPrivacyPolicyBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // If user already accepted Privacy Policy, proceed immediately to SplashActivity
        if (PaperUtils.isPrivacyAccepted()) {
            openSplash(animate = false)
            return
        }

        // Strict policy guard: no App Open, no Banner, no Interstitial before consent acceptance
        AdHelper.isAppOpenDisabled = true

        InsetsHelper.enableEdgeToEdge(this)
        binding = ActivityPrivacyPolicyBinding.inflate(layoutInflater)
        setContentView(binding.root)
        InsetsHelper.applySystemBars(binding.rootPrivacy)

        populateSections()
        setupButtons()
    }

    override fun onResume() {
        super.onResume()
        InsetsHelper.applyAutoBarIcons(this)
        if (::binding.isInitialized) {
            binding.btnAcceptContinue.isEnabled = true
            binding.btnDecline.isEnabled = true
        }
    }

    private fun setupButtons() {
        binding.btnAcceptContinue.setOnClickListener {
            binding.btnAcceptContinue.isEnabled = false
            binding.btnDecline.isEnabled = false
            PaperUtils.setPrivacyAccepted(true)
            openSplash(animate = true)
        }

        binding.btnDecline.setOnClickListener {
            finish()
        }
    }

    private fun openSplash(animate: Boolean) {
        val intent = Intent(this, SplashActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        startActivity(intent)
        if (animate) {
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
        finish()
    }

    private fun populateSections() {
        val sections = listOf(
            "1. On-Device Image Processing" to
                "All image compression, format conversion, resizing, cropping, rotation, aspect-ratio framing, and batch operations run 100% locally on your device. Your photos are never uploaded to any server.",
            "2. Photo & Storage Access" to
                "The app accesses only the photos and folders you explicitly choose in order to process and save your edited images cleanly on your device.",
            "3. Ads, Analytics & Consent" to
                "After you accept this Privacy Policy, we use Google AdMob (with UMP consent management) and Firebase services (Analytics, Crashlytics, Cloud Messaging, and Remote Config) to keep the app free and reliable.",
            "4. Usage Statistics" to
                "Usage telemetry (files compressed, converted, resized, and storage saved) is stored strictly on your device in local storage.",
            "5. App Preferences" to
                "Theme, language, default output format, quality, and EXIF preferences are saved locally on your device."
        )

        val inflater = LayoutInflater.from(this)
        sections.forEach { (title, body) ->
            val item = ItemPrivacySectionBinding.inflate(inflater, binding.llSections, false)
            item.tvSectionTitle.text = title
            item.tvSectionBody.text = body
            binding.llSections.addView(item.root)
        }
    }
}

package com.image.resizer.pixconverter.pixcompressor.app.utils

import android.util.Log
import android.view.View
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.image.resizer.pixconverter.pixcompressor.app.R

/**
 * Handles Google Play In-App Updates:
 * - Checks Play Store for a newer version once per session
 * - Prompts the user with a friendly confirmation dialog ("Update Available — Do you want to install?")
 * - Downloads flexibly in the background and shows a Restart Snackbar when ready
 */
class InAppUpdateHelper(
    private val activity: AppCompatActivity,
    private val rootView: () -> View
) {
    private val appUpdateManager: AppUpdateManager = AppUpdateManagerFactory.create(activity)
    private var updatePromptDialog: AlertDialog? = null
    private var hasPromptedThisSession = false
    private var activeUpdateType = AppUpdateType.FLEXIBLE

    private val updateLauncher: ActivityResultLauncher<IntentSenderRequest> =
        activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode != AppCompatActivity.RESULT_OK) {
                Log.d(TAG, "In-app update cancelled or declined (code=${result.resultCode})")
            }
        }

    private val installStateListener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) {
            showUpdateReadySnackbar()
        }
    }

    init {
        runCatching { appUpdateManager.registerListener(installStateListener) }
    }

    fun checkForUpdate() {
        if (activity.isFinishing || activity.isDestroyed) return
        appUpdateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener

                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    showUpdateReadySnackbar()
                    return@addOnSuccessListener
                }

                if (hasPromptedThisSession) return@addOnSuccessListener

                if (info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) {
                    val updateType = when {
                        info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE) -> AppUpdateType.FLEXIBLE
                        info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE) -> AppUpdateType.IMMEDIATE
                        else -> null
                    } ?: return@addOnSuccessListener

                    hasPromptedThisSession = true
                    promptUserToInstall(info, updateType)
                }
            }
            .addOnFailureListener { e ->
                // Expected on sideloaded / debug APKs not installed from Google Play
                Log.d(TAG, "In-app update check skipped: ${e.message}")
            }
    }

    fun onResume() {
        if (activity.isFinishing || activity.isDestroyed) return
        appUpdateManager.appUpdateInfo.addOnSuccessListener { info ->
            if (activity.isFinishing || activity.isDestroyed) return@addOnSuccessListener
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                showUpdateReadySnackbar()
            } else if (activeUpdateType == AppUpdateType.IMMEDIATE &&
                info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            ) {
                startUpdateFlow(info, AppUpdateType.IMMEDIATE)
            }
        }
    }

    private fun promptUserToInstall(info: AppUpdateInfo, updateType: Int) {
        if (activity.isFinishing || activity.isDestroyed) return
        updatePromptDialog?.dismiss()
        updatePromptDialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.update_available_title)
            .setMessage(R.string.update_available_message)
            .setPositiveButton(R.string.update_install_now) { _, _ ->
                startUpdateFlow(info, updateType)
            }
            .setNegativeButton(R.string.update_later, null)
            .show()
    }

    private fun startUpdateFlow(info: AppUpdateInfo, updateType: Int) {
        activeUpdateType = updateType
        runCatching {
            appUpdateManager.startUpdateFlowForResult(
                info,
                updateLauncher,
                AppUpdateOptions.newBuilder(updateType).build()
            )
        }.onFailure { e ->
            Log.w(TAG, "Failed to launch in-app update flow: ${e.message}")
        }
    }

    private fun showUpdateReadySnackbar() {
        if (activity.isFinishing || activity.isDestroyed) return
        runCatching {
            Snackbar.make(
                rootView(),
                R.string.update_downloaded_ready,
                Snackbar.LENGTH_INDEFINITE
            ).setAction(R.string.update_restart) {
                runCatching { appUpdateManager.completeUpdate() }
            }.show()
        }
    }

    fun destroy() {
        updatePromptDialog?.dismiss()
        updatePromptDialog = null
        runCatching { appUpdateManager.unregisterListener(installStateListener) }
    }

    companion object {
        private const val TAG = "InAppUpdateHelper"
    }
}

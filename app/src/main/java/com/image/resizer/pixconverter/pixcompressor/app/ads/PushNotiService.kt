package com.image.resizer.pixconverter.pixcompressor.app.ads

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.image.resizer.pixconverter.pixcompressor.app.R
import com.image.resizer.pixconverter.pixcompressor.app.notifications.DailyNotificationHelper

class PushNotiService : FirebaseMessagingService() {

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onNewToken(token: String) {
        super.onNewToken(token)
        Log.d(TAG, "FCM token refreshed")
    }

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        super.onMessageReceived(remoteMessage)
        val data = remoteMessage.data
        val title = data["title"]?.takeIf { it.isNotBlank() }
            ?: remoteMessage.notification?.title?.takeIf { it.isNotBlank() }
            ?: getString(R.string.home_brand_title)
        val message = data["message"]?.takeIf { it.isNotBlank() }
            ?: remoteMessage.notification?.body?.takeIf { it.isNotBlank() }
            ?: getString(R.string.home_banner_sub)
        val notificationId = data["tag"]?.hashCode() ?: DailyNotificationHelper.ID_PUSH

        DailyNotificationHelper.showNotification(
            context = this,
            title = title,
            message = message,
            notificationId = notificationId
        )
    }

    companion object {
        private const val TAG = "PushNotiService"
    }
}

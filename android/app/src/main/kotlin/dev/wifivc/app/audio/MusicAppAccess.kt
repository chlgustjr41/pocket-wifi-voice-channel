package dev.wifivc.app.audio

import android.service.notification.NotificationListenerService

/**
 * Android shows the player of another app only to apps with such a service. This
 * one never looks at a notification and leaves as soon as Android has called it.
 */
class MusicAppAccess : NotificationListenerService() {
    override fun onListenerConnected() = requestUnbind()
}

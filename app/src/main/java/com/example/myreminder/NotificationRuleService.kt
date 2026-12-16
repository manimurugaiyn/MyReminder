package com.example.myreminder

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Receives every posted notification (once the user grants Notification access)
 * and hands it to the rule engine.
 */
class NotificationRuleService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        try {
            NotificationRuleEngine.handle(applicationContext, sbn)
        } catch (_: Exception) {
            // ignore
        }
    }
}

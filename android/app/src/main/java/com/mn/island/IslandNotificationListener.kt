package com.mn.island

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import org.json.JSONObject

class IslandNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras
        val values = JSONObject().apply {
            put("package", sbn.packageName)
            put("title", extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty())
            put("text", extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty())
            put("id", sbn.id)
            put("ongoing", sbn.isOngoing)
        }
        PackRuntime.dispatch(this, "notification.posted", values)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val values = JSONObject().apply {
            put("package", sbn.packageName)
            put("id", sbn.id)
        }
        PackRuntime.dispatch(this, "notification.removed", values)
    }
}

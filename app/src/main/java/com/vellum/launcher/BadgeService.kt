package com.vellum.launcher

import android.app.Notification
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.vellum.design.VellumPrefs
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

/** Optional notification-access service. It only stores per-package badge counts; never content. */
class BadgeService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val pending = AtomicBoolean(false)

    private val refresh = Runnable {
        pending.set(false)
        try { recompute() } catch (_: Throwable) {}
    }

    private fun schedule() {
        if (pending.compareAndSet(false, true)) handler.postDelayed(refresh, 180)
    }

    override fun onListenerConnected() { schedule() }
    override fun onListenerDisconnected() { schedule() }
    override fun onNotificationPosted(sbn: StatusBarNotification?) { schedule() }
    override fun onNotificationRemoved(sbn: StatusBarNotification?) { schedule() }

    private fun recompute() {
        val counts = HashMap<String, Int>()
        val list = try { activeNotifications } catch (_: Throwable) { null } ?: return
        for (sbn in list) {
            if (sbn.packageName == packageName) continue
            val n = sbn.notification ?: continue
            // Skip group summaries and silent/ongoing foreground-service notifications.
            val flags = n.flags
            if (flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (flags and Notification.FLAG_ONGOING_EVENT != 0) continue
            if (n.category == Notification.CATEGORY_PROGRESS || n.category == Notification.CATEGORY_SERVICE) continue
            counts[sbn.packageName] = (counts[sbn.packageName] ?: 0) + 1
        }
        val obj = JSONObject()
        for ((k, v) in counts) obj.put(k, v)
        VellumPrefs.get(this).edit().putString(VellumPrefs.BADGES, obj.toString()).apply()
        sendBroadcast(Intent(LauncherActivity.ACTION_BADGES).setPackage(packageName))
    }

    override fun onDestroy() {
        handler.removeCallbacks(refresh)
        super.onDestroy()
    }

    companion object {
        fun readCounts(context: android.content.Context): Map<String, Int> {
            val raw = VellumPrefs.get(context).getString(VellumPrefs.BADGES, null) ?: return emptyMap()
            val out = HashMap<String, Int>()
            try {
                val o = JSONObject(raw)
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); out[k] = o.optInt(k, 0) }
            } catch (_: Throwable) {}
            return out
        }
    }
}

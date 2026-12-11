package org.hermes.bridge

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.Locale

/**
 * Reads only ChatGPT-originated notifications. Raw notification text is never persisted.
 * A local Odin alert is raised only for a small set of explicit service/error phrases.
 */
class ChatGptNotificationListener : NotificationListenerService() {
    override fun onListenerConnected() {
        super.onListenerConnected()
        val now = System.currentTimeMillis()
        getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE).edit()
            .putBoolean("chat_health_listener_connected", true)
            .putLong("chat_health_listener_last_connected_time", now)
            .apply()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        val now = System.currentTimeMillis()
        getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE).edit()
            .putBoolean("chat_health_listener_connected", false)
            .putLong("chat_health_listener_last_disconnected_time", now)
            .apply()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName != CHATGPT_PACKAGE) return
        val prefs = getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, MODE_PRIVATE)
        if (prefs.getBoolean(ChatGptAccessibilityService.KEY_MONITORING_PAUSED, false)) return
        val now = System.currentTimeMillis()
        prefs.edit()
            .putInt("chat_health_notification_count", prefs.getInt("chat_health_notification_count", 0) + 1)
            .putLong("chat_health_last_notification_time", now)
            .apply()

        val extras = sbn.notification.extras
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val category = ChatHealthSignals.classify(listOf(title, text, bigText).joinToString(" "))
            ?: return

        // Store only the fixed category and timestamps. Never persist notification content.
        prefs.edit()
            .putInt("chat_health_signal_count", prefs.getInt("chat_health_signal_count", 0) + 1)
            .putLong("chat_health_last_signal_time", now)
            .putString("chat_health_last_signal_category", category)
            .apply()
        val outcome = ChatHealthNotifier.alert(this, category, "notification")
        val edit = prefs.edit()
            .putInt("chat_health_alert_attempt_count", prefs.getInt("chat_health_alert_attempt_count", 0) + 1)
            .putLong("chat_health_last_alert_attempt_time", now)
            .putString("chat_health_last_alert_post_outcome", outcome)
        when (outcome) {
            "POST_ACCEPTED" -> edit.putInt("chat_health_alert_post_accepted_count", prefs.getInt("chat_health_alert_post_accepted_count", 0) + 1)
            "COOLDOWN_SUPPRESSED" -> edit.putInt("chat_health_alert_cooldown_suppressed_count", prefs.getInt("chat_health_alert_cooldown_suppressed_count", 0) + 1)
            "POST_BLOCKED_SECURITY_EXCEPTION" -> edit.putInt("chat_health_alert_post_blocked_count", prefs.getInt("chat_health_alert_post_blocked_count", 0) + 1)
        }
        edit.apply()
    }

    companion object {
        const val CHATGPT_PACKAGE = "com.openai.chatgpt"

        fun isAccessEnabled(context: Context): Boolean {
            val expected = ComponentName(context, ChatGptNotificationListener::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver, "enabled_notification_listeners"
            ).orEmpty()
            return enabled.split(':').any {
                it.equals(expected.flattenToString(), ignoreCase = true)
            }
        }
    }
}

internal object ChatHealthSignals {
    private val explicitFailurePhrases = listOf(
        "something went wrong",
        "there was an error",
        "an error occurred",
        "network error",
        "connection error",
        "request timed out",
        "unable to connect",
        "failed to generate",
        "error generating response",
        "couldn't generate a response",
        "could not generate a response"
    )

    fun classify(notificationText: String): String? {
        val normalized = notificationText.lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ").trim()
        return explicitFailurePhrases.firstOrNull { normalized.contains(it) }
            ?.let { "CHATGPT_EXPLICIT_ERROR" }
    }
}

internal data class ChatHealthDiagnosticsSnapshot(
    val accessEnabled: Boolean,
    val listenerConnected: Boolean,
    val lastConnectedTime: Long,
    val lastDisconnectedTime: Long,
    val notificationCount: Int,
    val lastNotificationTime: Long,
    val signalCount: Int,
    val lastSignalTime: Long,
    val lastSignalCategory: String,
    val alertAttemptCount: Int,
    val lastAlertAttemptTime: Long,
    val lastAlertPostOutcome: String,
    val acceptedPostCount: Int,
    val cooldownSuppressedCount: Int,
    val postBlockedCount: Int
)

internal object ChatHealthDiagnostics {
    fun format(snapshot: ChatHealthDiagnosticsSnapshot, formatTime: (Long) -> String): String = buildString {
        append("ChatGPT notification access: ").append(if (snapshot.accessEnabled) "ENABLED" else "NOT ENABLED").append('\\n')
        append("Notification listener state: ").append(if (snapshot.listenerConnected) "CONNECTED" else "NOT CONNECTED").append('\\n')
        append("Last listener connection: ").append(formatTime(snapshot.lastConnectedTime)).append('\\n')
        append("Last listener disconnection: ").append(formatTime(snapshot.lastDisconnectedTime)).append('\\n')
        append("ChatGPT notifications observed: ").append(snapshot.notificationCount).append('\\n')
        append("Last ChatGPT notification: ").append(formatTime(snapshot.lastNotificationTime)).append('\\n')
        append("Explicit error signals detected: ").append(snapshot.signalCount).append('\\n')
        append("Last signal time: ").append(formatTime(snapshot.lastSignalTime)).append('\\n')
        append("Last signal category: ").append(snapshot.lastSignalCategory).append('\\n')
        append("Alert attempts: ").append(snapshot.alertAttemptCount).append('\\n')
        append("Last alert attempt: ").append(formatTime(snapshot.lastAlertAttemptTime)).append('\\n')
        append("Last alert post outcome: ").append(snapshot.lastAlertPostOutcome).append('\\n')
        append("Alerts accepted by NotificationManager: ").append(snapshot.acceptedPostCount).append('\\n')
        append("Alerts suppressed by cooldown: ").append(snapshot.cooldownSuppressedCount).append('\\n')
        append("Alert posts blocked by SecurityException: ").append(snapshot.postBlockedCount).append('\\n')
    }
}
internal object ChatHealthAlertPolicy {
    fun isCooldownActive(lastCategory: String?, category: String, lastAlertTime: Long, now: Long, cooldownMs: Long): Boolean =
        lastCategory == category && lastAlertTime > 0L && now >= lastAlertTime && now - lastAlertTime < cooldownMs
}

internal object ChatHealthNotifier {
    private const val CHANNEL_ID = "chat_health_alerts"
    private const val NOTIFICATION_ID = 63201
    private const val ALERT_COOLDOWN_MS = 5L * 60L * 1000L

    fun alert(context: Context, category: String, source: String): String {
        val prefs = context.getSharedPreferences(ChatGptAccessibilityService.PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val lastAlert = prefs.getLong("chat_health_last_alert_time", 0L)
        val lastCategory = prefs.getString("chat_health_last_category", "")
        if (ChatHealthAlertPolicy.isCooldownActive(lastCategory, category, lastAlert, now, ALERT_COOLDOWN_MS)) {
            return "COOLDOWN_SUPPRESSED"
        }
        return try {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "ChatGPT health alerts", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "Alerts when ChatGPT publishes an explicit error notification"
                    }
                )
            }
            val openApp = PendingIntent.getActivity(
                context, 63201, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Notification.Builder(context, CHANNEL_ID)
            } else {
                @Suppress("DEPRECATION")
                Notification.Builder(context)
            }.setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentTitle("ChatGPT may need attention")
                .setContentText("Odin detected an explicit ChatGPT error. Open the chat and check its status.")
                .setStyle(Notification.BigTextStyle().bigText(
                    "Odin detected an explicit ChatGPT error signal from a notification. " +
                        "It did not save the notification text or conversation content."
                ))
                .setContentIntent(openApp)
                .setAutoCancel(true)
                .build()
            manager.notify(NOTIFICATION_ID, notification)
            prefs.edit().putLong("chat_health_last_alert_time", now)
                .putString("chat_health_last_category", category)
                .putString("chat_health_last_source", source).apply()
            "POST_ACCEPTED"
        } catch (_: SecurityException) {
            "POST_BLOCKED_SECURITY_EXCEPTION"
        }
    }
}

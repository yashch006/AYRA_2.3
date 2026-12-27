package com.ultron.phone

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

data class ReplyableMessage(
    val packageName: String,
    val appName: String,
    val sender: String,
    val text: String,
    val actionIntent: PendingIntent?,
    val remoteInputs: Array<RemoteInput>?,
    val timestamp: Long = System.currentTimeMillis()
)

class AyraNotificationService : NotificationListenerService() {
    companion object {
        private val supportedApps = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "org.telegram.messenger" to "Telegram",
            "com.instagram.android" to "Instagram"
        )

        var lastMessage: ReplyableMessage? = null
        val recentMessages = mutableMapOf<String, ReplyableMessage>()
        val unreadNotifications = mutableListOf<ReplyableMessage>()

        fun getUnreadSummary(): String {
            if (unreadNotifications.isEmpty()) {
                return "Sir, abhi tak koi naya notification ya message nahi aaya hai."
            }
            val latest = unreadNotifications.takeLast(5).reversed()
            val lines = latest.map { msg ->
                val cleanText = if (msg.text.isBlank()) "ek message" else msg.text
                "${msg.appName} pe ${msg.sender} ji ne bheja hai: $cleanText"
            }
            return lines.joinToString(". ") + "."
        }

        fun sendReply(context: Context, replyText: String, targetSender: String? = null): String {
            val msg = if (!targetSender.isNullOrBlank()) {
                recentMessages.entries.firstOrNull {
                    it.key.contains(targetSender.lowercase())
                }?.value ?: lastMessage
            } else {
                lastMessage
            }

            if (msg == null || msg.actionIntent == null || msg.remoteInputs.isNullOrEmpty()) {
                return "Sir, abhi koi reply karne layak message notification nahi mila."
            }

            return try {
                val intent = Intent()
                val bundle = Bundle()
                for (remoteInput in msg.remoteInputs) {
                    bundle.putCharSequence(remoteInput.resultKey, replyText)
                }
                RemoteInput.addResultsToIntent(msg.remoteInputs, intent, bundle)
                msg.actionIntent.send(context, 0, intent)
                "Ji sir"
            } catch (e: Exception) {
                "Reply bhejne mein dikkat aayi: ${e.message}"
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val pkg = sbn?.packageName ?: return
        val appName = supportedApps[pkg] ?: return
        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return

        val sender = extras.getString(Notification.EXTRA_TITLE) ?: return
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

        var foundIntent: PendingIntent? = null
        var foundInputs: Array<RemoteInput>? = null
        val actions = notification.actions
        if (actions != null) {
            for (action in actions) {
                if (!action.remoteInputs.isNullOrEmpty() && action.actionIntent != null) {
                    foundIntent = action.actionIntent
                    foundInputs = action.remoteInputs
                    break
                }
            }
        }

        val entry = ReplyableMessage(pkg, appName, sender, text, foundIntent, foundInputs)
        lastMessage = entry
        recentMessages[sender.lowercase()] = entry
        unreadNotifications.add(entry)
        if (unreadNotifications.size > 20) {
            unreadNotifications.removeAt(0)
        }
    }
}

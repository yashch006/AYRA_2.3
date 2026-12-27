package com.ultron.phone

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.RingtoneManager
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.Build

class AyraAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val type = intent.getStringExtra("EXTRA_TYPE") ?: "alarm"
        val message = intent.getStringExtra("EXTRA_MESSAGE") ?: "Sir, subah ho gayi hai, uthne ka time ho gaya hai."

        // Wake CPU briefly so Ayra speaks even when phone is locked
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ayra:alarm_wakelock")
        wakeLock.acquire(15_000L)

        try {
            if (type == "lecture") {
                if (AyraHelper.isDndClassMode(context)) {
                    return
                }
                AyraHelper.speak(context, message)
            } else {
                // Morning alarm: play ringtone + vibrate + Ayra wake-up voice
                try {
                    val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                        ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                    val ringtone = RingtoneManager.getRingtone(context, alarmUri)
                    ringtone?.play()
                } catch (_: Exception) {}

                try {
                    val vibrator = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createOneShot(3000, VibrationEffect.DEFAULT_AMPLITUDE))
                    } else {
                        @Suppress("DEPRECATION")
                        vibrator.vibrate(3000)
                    }
                } catch (_: Exception) {}

                AyraHelper.setSleepMode(context, false)
                AyraHelper.speak(context, message)
            }
        } finally {
            if (wakeLock.isHeld) {
                try { wakeLock.release() } catch (_: Exception) {}
            }
        }
    }
}

package com.ultron.phone

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.app.NotificationCompat
import java.util.Locale
import java.util.concurrent.Executors

class AyraVoiceService : Service() {
    private var speechRecognizer: SpeechRecognizer? = null
    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isDestroyed = false
    private var lastLowBatteryAlertPct = -1
    private var lastUnlockGreetingMs = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                            status == BatteryManager.BATTERY_STATUS_FULL
                    if (level >= 0 && scale > 0) {
                        val pct = level * 100 / scale
                        if (!isCharging && pct <= 20 && lastLowBatteryAlertPct == -1 && !AyraHelper.isSleepMode(context)) {
                            lastLowBatteryAlertPct = pct
                            executor.execute {
                                AyraHelper.speak(context, "Sir, aapka phone discharge ho raha hai, aap charge laga lijiye.")
                            }
                        } else if (isCharging || pct > 25) {
                            lastLowBatteryAlertPct = -1
                        }
                    }
                }
                Intent.ACTION_USER_PRESENT -> {
                    val now = System.currentTimeMillis()
                    if (!AyraHelper.isSleepMode(context) && now - lastUnlockGreetingMs > 4 * 60 * 60 * 1000L) {
                        lastUnlockGreetingMs = now
                        executor.execute {
                            AyraHelper.speak(context, "Sir, aaj ka din kaisa chal raha hai?")
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        AyraHelper.initTts(this)
        startForegroundNotif()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(systemReceiver, filter)
        startListeningDelayed(500)
    }

    private fun startForegroundNotif() {
        val channelId = "ayra_bg_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Ayra Background Assistant",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Ayra is active")
            .setContentText("Background touch-safe listening ON")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        startForeground(1, notif)
    }

    private fun startListeningDelayed(delayMs: Long) {
        if (isDestroyed) return
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.postDelayed({ startListening() }, delayMs)
    }

    private fun startListening() {
        if (isDestroyed) return
        try {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
                speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                    override fun onResults(results: Bundle?) {
                        val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                        val spoken = matches?.firstOrNull() ?: ""
                        // Allow direct reply without wake word if Ayra just asked for the morning alarm time
                        if (isWakeWordPresent(spoken) || AyraHelper.isAwaitingAlarmTime(this@AyraVoiceService)) {
                            handleQuery(spoken)
                        }
                        startListeningDelayed(1200)
                    }

                    override fun onError(error: Int) {
                        startListeningDelayed(2500)
                    }

                    override fun onReadyForSpeech(params: Bundle?) {}
                    override fun onBeginningOfSpeech() {}
                    override fun onRmsChanged(rmsdB: Float) {}
                    override fun onBufferReceived(buffer: ByteArray?) {}
                    override fun onEndOfSpeech() {}
                    override fun onPartialResults(partialResults: Bundle?) {}
                    override fun onEvent(eventType: Int, params: Bundle?) {}
                })
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            }
            speechRecognizer?.startListening(intent)
        } catch (_: Exception) {
            startListeningDelayed(3000)
        }
    }

    private fun isWakeWordPresent(text: String): Boolean {
        val t = text.lowercase(Locale.getDefault())
        return listOf("ayra", "aira", "ira", "era", "aaira", "आयर", "आयरा", "ऐरा", "आइरा").any { t.contains(it) }
    }

    private fun handleQuery(query: String) {
        val shouldWrite = listOf("likh", "लिख", "write", "show", "display").any {
            query.contains(it, ignoreCase = true)
        }
        executor.execute {
            val answer = AyraHelper.processCommand(this, query)
            if (answer == "__SLEEPING__") return@execute
            if (shouldWrite) {
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra("EXTRA_QUERY", query)
                    putExtra("EXTRA_ANSWER", answer)
                }
                startActivity(intent)
            } else {
                AyraHelper.speak(this, answer)
            }
        }
    }

    override fun onDestroy() {
        isDestroyed = true
        try {
            unregisterReceiver(systemReceiver)
        } catch (_: Exception) {}
        mainHandler.removeCallbacksAndMessages(null)
        speechRecognizer?.destroy()
        speechRecognizer = null
        executor.shutdownNow()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

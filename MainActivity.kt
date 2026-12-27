package com.ultron.phone

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricPrompt
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private lateinit var chatLog: TextView
    private lateinit var statusView: TextView
    private lateinit var inputBox: EditText
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AyraHelper.initTts(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 60, 40, 30)
        }

        val title = TextView(this).apply {
            text = "Ayra AI Assistant v2.3"
            textSize = 22f
            setPadding(0, 0, 0, 8)
        }

        val gemStatus = if (BuildConfig.GEMINI_API_KEY.isNotBlank()) "OK" else "MISSING"
        val elStatus = if (BuildConfig.ELEVENLABS_API_KEY.isNotBlank()) "OK" else "MISSING (TTS)"
        val mode = if (AyraHelper.isSleepMode(this)) "SLEEP" else "ACTIVE"
        statusView = TextView(this).apply {
            text = "Gemini: $gemStatus | ElevenLabs: $elStatus | Mode: $mode"
            textSize = 12f
            setPadding(0, 0, 0, 12)
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val speakBtn = Button(this).apply {
            text = "Tap to Speak"
            setOnClickListener { openVoicePrompt() }
        }

        val overlayBtn = Button(this).apply {
            text = "Overlay"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                }
            }
        }

        val notifBtn = Button(this).apply {
            text = "Reply Perm"
            setOnClickListener {
                startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
            }
        }

        val sysBtn = Button(this).apply {
            text = "Sys Perm"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                }
            }
        }
        btnRow.addView(speakBtn)
        btnRow.addView(overlayBtn)
        btnRow.addView(notifBtn)
        btnRow.addView(sysBtn)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        chatLog = TextView(this).apply {
            text = "Ready sir! (v2.3)\n- Silent background alarm (no screen needed on Good Night).\n- Automatic college lecture voice reminders.\n- Say 'main class mein hi hoon, disturb mat karo' to pause timetable alerts.\n- Human-like battery alerts & status.\n\n"
            textSize = 15f
            setPadding(0, 16, 0, 16)
        }
        scroll.addView(chatLog)

        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        inputBox = EditText(this).apply {
            hint = "Ask Ayra..."
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sendBtn = Button(this).apply {
            text = "Send"
            setOnClickListener {
                val q = inputBox.text.toString().trim()
                if (q.isNotEmpty()) {
                    inputBox.setText("")
                    runQuery(q)
                }
            }
        }
        inputRow.addView(inputBox)
        inputRow.addView(sendBtn)

        root.addView(title)
        root.addView(statusView)
        root.addView(btnRow)
        root.addView(scroll)
        root.addView(inputRow)
        setContentView(root)

        requestPermissionsAndStart()
        handleIncomingIntent(intent)
    }

    private fun showBiometricForEmail(query: String) {
        val mainExecutor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(this, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                val msg = "Ji sir, verified. Email reply ready hai: $query"
                chatLog.append("Ayra: $msg\n\n")
                executor.execute { AyraHelper.speak(this@MainActivity, msg) }
            }

            override fun onAuthenticationFailed() {
                super.onAuthenticationFailed()
                chatLog.append("Ayra: Verification fail hua, email reply blocked hai.\n\n")
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                chatLog.append("Ayra: Verification cancel/error ($errString).\n\n")
            }
        })
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Ayra Security Lock")
            .setSubtitle("Email reply ke liye Face / Fingerprint verify karein")
            .setNegativeButtonText("Cancel")
            .build()
        prompt.authenticate(info)
    }

    private fun openVoicePrompt() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "hi-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Ayra...")
        }
        try {
            startActivityForResult(intent, 202)
        } catch (e: Exception) {
            chatLog.append("[Mic Error]: ${e.message}\n\n")
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 202 && resultCode == RESULT_OK) {
            val spoken = data?.getStringArrayListExtra(RecognizerIntent.RESULTS_RECOGNITION)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                runQuery(spoken)
            }
        }
    }

    private fun runQuery(query: String) {
        chatLog.append("You: $query\n")
        executor.execute {
            val answer = AyraHelper.processCommand(this, query)
            runOnUiThread {
                if (answer == "__SLEEPING__") {
                    chatLog.append("Ayra: (Sleeping — say 'Ayra wake up')\n\n")
                } else {
                    chatLog.append("Ayra: $answer\n\n")
                }
            }
            AyraHelper.speak(this, answer) { err ->
                runOnUiThread { statusView.text = err }
            }
        }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent) {
        val bioAction = intent.getStringExtra("EXTRA_BIOMETRIC_ACTION")
        val query = intent.getStringExtra("EXTRA_QUERY") ?: ""
        val answer = intent.getStringExtra("EXTRA_ANSWER")
        if (bioAction == "email_reply") {
            showBiometricForEmail(query)
        } else if (query.isNotEmpty() && !answer.isNullOrEmpty()) {
            chatLog.append("You: $query\nAyra: $answer\n\n")
        }
    }

    private fun requestPermissionsAndStart() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, missing.toTypedArray(), 101)
        } else {
            startAyraService()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 101) startAyraService()
    }

    private fun startAyraService() {
        val serviceIntent = Intent(this, AyraVoiceService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
    }
}

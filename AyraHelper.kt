package com.ultron.phone

import android.app.AlarmManager
import android.app.PendingIntent
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.tts.TextToSpeech
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale

object AyraHelper {
    private const val PREFS = "ayra_prefs"
    private val mainHandler = Handler(Looper.getMainLooper())
    private var tts: TextToSpeech? = null

    fun initTts(context: Context) {
        if (tts == null) {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale("hi", "IN")
                }
            }
        }
    }

    fun isSleepMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("sleep_mode", false)

    fun setSleepMode(context: Context, sleep: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("sleep_mode", sleep).apply()
    }

    fun isAwaitingAlarmTime(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("awaiting_alarm", false)

    fun setAwaitingAlarmTime(context: Context, waiting: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("awaiting_alarm", waiting).apply()
    }

    fun isDndClassMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("dnd_class_mode", false)

    fun setDndClassMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("dnd_class_mode", enabled).apply()
    }

    fun isCameraAllowed(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("camera_allowed", true)

    fun setCameraAllowed(context: Context, allowed: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("camera_allowed", allowed).apply()
    }

    fun saveLecture(context: Context, subject: String, hour: Int, minute: Int) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString("lectures_json", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val obj = JSONObject().apply {
            put("subject", subject)
            put("hour", hour)
            put("minute", minute)
        }
        arr.put(obj)
        prefs.edit().putString("lectures_json", arr.toString()).apply()
        scheduleSilentAlarm(
            context,
            requestCode = 3000 + arr.length(),
            hour = hour,
            minute = minute,
            type = "lecture",
            message = "Sir, aapke college ke $subject lecture ka time ho gaya hai, to aapko class mein pahunch jaana chahiye."
        )
    }

    fun getNextLectureSummary(context: Context): String {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("lectures_json", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        if (arr.length() == 0) {
            return "Sir, abhi koi class ya timetable save nahi hai."
        }
        val now = Calendar.getInstance()
        val nowMins = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
        var bestObj: JSONObject? = null
        var bestDiff = Int.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val h = o.getInt("hour")
            val m = o.getInt("minute")
            val diff = (h * 60 + m) - nowMins
            val adjDiff = if (diff >= 0) diff else diff + 24 * 60
            if (adjDiff < bestDiff) {
                bestDiff = adjDiff
                bestObj = o
            }
        }
        return if (bestObj != null) {
            val subj = bestObj.getString("subject")
            val h = bestObj.getInt("hour")
            val m = bestObj.getInt("minute")
            "Sir, aapki agli class $subj ki hai, $h:${String.format("%02d", m)} baje."
        } else {
            "Sir, abhi koi class nahi mili."
        }
    }

    fun scheduleSilentAlarm(
        context: Context,
        requestCode: Int,
        hour: Int,
        minute: Int,
        type: String,
        message: String
    ) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, AyraAlarmReceiver::class.java).apply {
            putExtra("EXTRA_TYPE", type)
            putExtra("EXTRA_MESSAGE", message)
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getBroadcast(context, requestCode, intent, flags)

        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) {
                add(Calendar.DAY_OF_YEAR, 1)
            }
        }

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pendingIntent)
            } else {
                alarmManager.setExact(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pendingIntent)
            }
        } catch (_: Exception) {
            alarmManager.set(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pendingIntent)
        }
    }

    fun getBatteryPercentage(context: Context): Int {
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        return if (level >= 0 && scale > 0) (level * 100 / scale) else -1
    }

    fun setTorch(context: Context, enabled: Boolean): Boolean {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull() ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                cm.setTorchMode(cameraId, enabled)
                true
            } else false
        } catch (_: Exception) {
            false
        }
    }

    fun setVolumePercent(context: Context, percent: Int) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val target = ((percent.coerceIn(0, 100)) * max) / 100
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, AudioManager.FLAG_SHOW_UI)
    }

    fun adjustVolume(context: Context, increase: Boolean) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val dir = if (increase) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI)
    }

    fun setMute(context: Context, mute: Boolean) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        if (mute) {
            audio.ringerMode = AudioManager.RINGER_MODE_SILENT
            audio.setStreamVolume(AudioManager.STREAM_MUSIC, 0, AudioManager.FLAG_SHOW_UI)
        } else {
            audio.ringerMode = AudioManager.RINGER_MODE_NORMAL
        }
    }

    fun setBrightness(context: Context, percent: Int): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return false
        }
        val value = ((percent.coerceIn(5, 100)) * 255) / 100
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
        return true
    }

    fun adjustBrightness(context: Context, increase: Boolean): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            return false
        }
        val current = try {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        } catch (_: Exception) { 128 }
        val delta = if (increase) 50 else -50
        val newVal = (current + delta).coerceIn(10, 255)
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, newVal)
        return true
    }

    fun handleBluetooth(context: Context, enable: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } else {
            @Suppress("DEPRECATION")
            val adapter = BluetoothAdapter.getDefaultAdapter()
            @Suppress("DEPRECATION")
            if (enable) adapter?.enable() else adapter?.disable()
        }
    }

    private fun extractNumber(text: String): Int? {
        val match = Regex("(\\d{1,3})").find(text)
        return match?.groupValues?.get(1)?.toIntOrNull()
    }

    private fun extractTime(q: String): Pair<Int, Int>? {
        val match = Regex("(\\d{1,2})(?::(\\d{2}))?").find(q) ?: return null
        var hour = match.groupValues[1].toIntOrNull() ?: return null
        val min = match.groupValues[2].toIntOrNull() ?: 0
        if (q.contains("shaam") || q.contains("raat") || q.contains("pm") || q.contains("dopahar")) {
            if (hour < 12) hour += 12
        }
        if (q.contains("subah") || q.contains("am")) {
            if (hour == 12) hour = 0
        }
        return Pair(hour.coerceIn(0, 23), min.coerceIn(0, 59))
    }

    private fun extractReplyText(query: String): String? {
        val lower = query.lowercase(Locale.getDefault())
        val patterns = listOf(
            Regex("(?:usko|use|ko|reply|message|bhej do|bhejo|bol do)\\s+(.+?)\\s+(?:bhej do|bhejo|likh do|reply karo|send karo)$"),
            Regex("(?:reply|bhej do|bhejo|send)\\s+(.+)$")
        )
        for (p in patterns) {
            val m = p.find(lower)
            if (m != null) {
                val txt = m.groupValues[1].trim()
                if (txt.isNotEmpty()) return txt
            }
        }
        return null
    }

    fun processCommand(context: Context, query: String): String {
        val q = query.lowercase(Locale.getDefault())

        // 0. If user just answered Good Night with an alarm time (e.g. "subah 7 baje")
        if (isAwaitingAlarmTime(context)) {
            val time = extractTime(q)
            if (time != null) {
                setAwaitingAlarmTime(context, false)
                scheduleSilentAlarm(
                    context,
                    requestCode = 1001,
                    hour = time.first,
                    minute = time.second,
                    type = "alarm",
                    message = "Sir, ${time.first} baj gaye hain, uthne ka time ho gaya hai."
                )
                setSleepMode(context, true)
                return "Ji sir"
            }
        }

        // 1. Sleep / Wake Switch
        if (q.contains("shut down") || q.contains("shutdown") || q.contains("band ho ja") || q.contains("so ja")) {
            setSleepMode(context, true)
            return "Ji sir"
        }
        if (q.contains("wake up") || q.contains("uth ja") || q.contains("chalu ho ja")) {
            setSleepMode(context, false)
            return "Ji sir"
        }
        if (isSleepMode(context)) return "__SLEEPING__"

        // 2. Class DND Mode ("main class mein hi hoon, mujhe disturb mat karo")
        if ((q.contains("class mein") || q.contains("lecture mein")) &&
            (q.contains("disturb mat") || q.contains("mat bol") || q.contains("chup") || q.contains("dnd"))
        ) {
            setDndClassMode(context, true)
            return "Ji sir"
        }

        // 3. Ask for next class (also resets DND class mode if user asks)
        if (q.contains("agli class") || q.contains("next class") || q.contains("agla lecture") || q.contains("timetable batao")) {
            setDndClassMode(context, false)
            return getNextLectureSummary(context)
        }

        // 4. Read Notifications ONLY when user asks
        if (q.contains("notification") || q.contains("kiska message") || q.contains("kiske message") || q.contains("kya message aaya") || q.contains("message kiska aaya")) {
            return AyraNotificationService.getUnreadSummary()
        }

        // 5. Torch / Flashlight
        if (q.contains("torch") || q.contains("flashlight") || q.contains("flash")) {
            val on = q.contains("on") || q.contains("chalu") || q.contains("jala")
            val off = q.contains("off") || q.contains("band") || q.contains("bujha")
            if (on || off) {
                setTorch(context, on && !off)
                return "Ji sir"
            }
        }

        // 6. Mute / Unmute
        if (q.contains("mute") || q.contains("silent")) {
            val unmute = q.contains("unmute") || q.contains("hata") || q.contains("off")
            setMute(context, !unmute)
            return "Ji sir"
        }

        // 7. Volume Control
        if (q.contains("volume") || q.contains("awaz") || q.contains("awaaz") || q.contains("sound")) {
            val pct = extractNumber(q)
            if (pct != null && (q.contains("%") || q.contains("percent") || q.contains("kar do") || q.contains("set"))) {
                setVolumePercent(context, pct)
                return "Ji sir"
            }
            if (q.contains("badha") || q.contains("increase") || q.contains("up") || q.contains("zyada") || q.contains("tez")) {
                adjustVolume(context, true)
                return "Ji sir"
            }
            if (q.contains("kam") || q.contains("decrease") || q.contains("down") || q.contains("ghata") || q.contains("dheere")) {
                adjustVolume(context, false)
                return "Ji sir"
            }
        }

        // 8. Brightness Control
        if (q.contains("brightness") || q.contains("roshni") || q.contains("light")) {
            val pct = extractNumber(q)
            if (pct != null) {
                val ok = setBrightness(context, pct)
                return if (ok) "Ji sir" else "Sir, brightness badalne ke liye Modify system settings permission on kar dein."
            }
            if (q.contains("badha") || q.contains("increase") || q.contains("up") || q.contains("full") || q.contains("zyada")) {
                val ok = adjustBrightness(context, true)
                return if (ok) "Ji sir" else "Sir, brightness ke liye Modify system settings permission allow kar dein."
            }
            if (q.contains("kam") || q.contains("decrease") || q.contains("down") || q.contains("low")) {
                val ok = adjustBrightness(context, false)
                return if (ok) "Ji sir" else "Sir, brightness ke liye Modify system settings permission allow kar dein."
            }
        }

        // 9. Bluetooth Control
        if (q.contains("bluetooth")) {
            val on = q.contains("on") || q.contains("chalu") || q.contains("enable")
            val off = q.contains("off") || q.contains("band") || q.contains("disable")
            if (on || off) {
                handleBluetooth(context, on && !off)
                return "Ji sir"
            }
        }

        // 10. Direct Reply to WhatsApp / Telegram / Instagram (NO Biometrics!)
        val isSocialReply = !q.contains("email") && !q.contains("mail") &&
                (q.contains("bhej do") || q.contains("bhejo") || q.contains("reply") || q.contains("send")) &&
                (q.contains("usko") || q.contains("use") || q.contains("ko") || q.contains("whatsapp") || q.contains("instagram") || q.contains("insta") || q.contains("telegram") || q.contains("message"))
        if (isSocialReply) {
            val replyText = extractReplyText(query) ?: "hello"
            return AyraNotificationService.sendReply(context, replyText)
        }

        // 11. Camera Toggle
        if ((q.contains("camera") || q.contains("cam")) && (q.contains("band") || q.contains("off") || q.contains("disable"))) {
            setCameraAllowed(context, false)
            return "Ji sir"
        }
        if ((q.contains("camera") || q.contains("cam")) && (q.contains("on") || q.contains("chalu") || q.contains("enable"))) {
            setCameraAllowed(context, true)
            return "Ji sir"
        }

        // 12. Good Morning / Good Night Routine
        if (q.contains("good morning") || q.contains("suprabhat")) {
            return "Good morning sir! Aapka din accha ho. Bataiye aaj kya plan hai?"
        }
        if (q.contains("good night") || q.contains("shubh ratri")) {
            setAwaitingAlarmTime(context, true)
            return "Ji sir, okay Good Night, aur aap bata dijiye ki main subah aapke liye kitne baje ka alarm set kar doon?"
        }

        // 13. Silent Background Alarm (no screen opening!)
        if (q.contains("alarm")) {
            val time = extractTime(q)
            if (time != null) {
                setAwaitingAlarmTime(context, false)
                scheduleSilentAlarm(
                    context,
                    requestCode = 1001,
                    hour = time.first,
                    minute = time.second,
                    type = "alarm",
                    message = "Sir, ${time.first} baj gaye hain, uthne ka time ho gaya hai."
                )
                return "Ji sir"
            }
            setAwaitingAlarmTime(context, true)
            return "Sir, kitne baje ka alarm set kar doon?"
        }

        // 14. Save College Lecture / Timetable with automatic reminder
        if (q.contains("timetable") || q.contains("time table") || q.contains("lecture") || q.contains("class")) {
            val time = extractTime(q)
            if (time != null) {
                val subj = query.replace(Regex("(?i)(ayra|aira|timetable|time table|save|karo|baje|subah|shaam|raat|am|pm|\d{1,2}(?::\d{2})?|ka|ki|hai|lecture|class)"), "").trim()
                val finalSubj = if (subj.isBlank()) "agla" else subj
                saveLecture(context, finalSubj, time.first, time.second)
                return "Ji sir"
            }
        }

        // 15. Natural Human-like Battery Response
        if (q.contains("battery") || q.contains("बैटरी") || q.contains("charge") || q.contains("चार्ज")) {
            val pct = getBatteryPercentage(context)
            return if (pct >= 0) {
                "Sir, battery abhi aapke phone mein $pct% hai."
            } else {
                "Sir, battery check karne mein thodi dikkat aayi."
            }
        }

        // 16. Secure Email Reply (ONLY Email triggers Biometric Face/Fingerprint)
        if (q.contains("email") || q.contains("mail")) {
            val intent = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                putExtra("EXTRA_BIOMETRIC_ACTION", "email_reply")
                putExtra("EXTRA_QUERY", query)
            }
            context.startActivity(intent)
            return "Ji sir"
        }

        return askGemini(query)
    }

    fun askGemini(prompt: String): String {
        val apiKey = BuildConfig.GEMINI_API_KEY
        if (apiKey.isBlank()) {
            return "[Error] GEMINI_API_KEY GitHub Secrets mein missing ya empty hai."
        }
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                connectTimeout = 10000
                readTimeout = 15000
                doOutput = true
            }
            val body = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(
                        JSONObject().put(
                            "text",
                            "You are Ayra, a natural, warm human-like personal assistant who calls the user Sir. Reply concisely in the same language as the user: $prompt"
                        )
                    ))
                ))
            }
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) {
                return "[Gemini Error $code]: $resp"
            }
            val json = JSONObject(resp)
            json.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")
                .trim()
        } catch (e: Exception) {
            "[Network/Gemini Error]: ${e.message}"
        }
    }

    fun speak(context: Context, text: String, onStatus: ((String) -> Unit)? = null) {
        if (text == "__SLEEPING__") return
        val apiKey = BuildConfig.ELEVENLABS_API_KEY
        val voiceId = BuildConfig.ELEVENLABS_VOICE_ID
        if (apiKey.isNotBlank() && voiceId.isNotBlank()) {
            try {
                val url = URL("https://api.elevenlabs.io/v1/text-to-speech/$voiceId")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    setRequestProperty("xi-api-key", apiKey)
                    setRequestProperty("Content-Type", "application/json")
                    connectTimeout = 10000
                    readTimeout = 15000
                    doOutput = true
                }
                val body = JSONObject().apply {
                    put("text", text)
                    put("model_id", "eleven_multilingual_v2")
                }
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
                if (conn.responseCode in 200..299) {
                    val tempFile = File(context.cacheDir, "ayra_reply.mp3")
                    FileOutputStream(tempFile).use { out -> conn.inputStream.copyTo(out) }
                    mainHandler.post {
                        try {
                            MediaPlayer().apply {
                                setDataSource(tempFile.absolutePath)
                                prepare()
                                start()
                            }
                        } catch (_: Exception) {}
                    }
                    return
                } else {
                    onStatus?.invoke("ElevenLabs HTTP ${conn.responseCode} — phone TTS use ho raha hai.")
                }
            } catch (e: Exception) {
                onStatus?.invoke("ElevenLabs error: ${e.message} — phone TTS use ho raha hai.")
            }
        }
        initTts(context)
        mainHandler.post {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "ayra_tts")
        }
    }
}

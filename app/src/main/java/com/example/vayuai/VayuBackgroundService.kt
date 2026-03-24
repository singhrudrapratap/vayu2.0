package com.example.vayuai

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.IBinder
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

// --- HARDWARE IMPORTS ---
import android.hardware.camera2.CameraManager
import android.os.BatteryManager

// --- VOSK IMPORTS ---
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import org.vosk.android.StorageService

class VayuBackgroundService : Service(), TextToSpeech.OnInitListener {

    private lateinit var speechRecognizer: SpeechRecognizer
    private lateinit var tts: TextToSpeech
    private lateinit var audioManager: AudioManager
    private val channelId = "VayuServiceChannel"

    private var isListening = false
    private var allInstalledApps = mutableMapOf<String, String>()
    private var ringtone: Ringtone? = null

    // --- Overlay UI Variables ---
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayTextView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    // --- VOSK VARIABLES ---
    private var voskModel: Model? = null
    private var voskSpeechService: SpeechService? = null
    private val tag = "VayuService"

    // --- MESSAGE RECEIVER ---
    private val notificationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val sender = intent?.getStringExtra("sender")
            if (sender != null) {
                speak("Sir, $sender ka message aaya hai.")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createNotificationChannel()

        // ANDROID 14 FIX
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                1,
                getNotification("Vayu Wake Word ke liye sun raha hai..."),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(1, getNotification("Vayu Wake Word ke liye sun raha hai..."))
        }

        // RECEIVER KO CHALU KARNA
        val filter = IntentFilter("VAYU_NEW_MESSAGE")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.registerReceiver(this, notificationReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(this, notificationReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }

        setupOverlayUI()
        loadAllApps()
        initializeSpeechRecognizerForCommands()
        initVosk()
    }

    // --- VOSK SETUP LOGIC ---
    private fun initVosk() {
        showOverlay("Vosk Model load ho raha hai...")
        Log.i(tag, "Unpacking Vosk model from assets...")

        StorageService.unpack(this, "model-hi", "model",
            { model: Model ->
                voskModel = model
                Log.i(tag, "Vosk model load ho gaya!")
                hideOverlay()
                startVoskListening()
            },
            { exception: Exception ->
                Log.e(tag, "Vosk model load karne mein error: ${exception.message}")
                updateOverlayText("Vosk Model Error!")
            }
        )
    }

    private fun startVoskListening() {
        if (voskModel == null) return
        try {
            if (voskSpeechService == null) {
                val recognizer = Recognizer(voskModel, 16000.0f)
                voskSpeechService = SpeechService(recognizer, 16000.0f)
            }
            voskSpeechService?.startListening(voskListener)
            Log.i(tag, "Vosk started listening for Wake Word silently.")
        } catch (e: Exception) {
            Log.e(tag, "Vosk start error: ${e.message}")
        }
    }

    private val voskListener = object : org.vosk.android.RecognitionListener {
        override fun onPartialResult(hypothesis: String?) { checkWakeWord(hypothesis) }
        override fun onResult(hypothesis: String?) { checkWakeWord(hypothesis) }
        override fun onFinalResult(hypothesis: String?) {}
        override fun onError(exception: Exception?) { Log.e(tag, "Vosk Error: ${exception?.message}") }
        override fun onTimeout() {}
    }

    private fun checkWakeWord(jsonStr: String?) {
        if (jsonStr.isNullOrEmpty()) return
        try {
            val jsonObj = JSONObject(jsonStr)
            val text = jsonObj.optString("text", jsonObj.optString("partial", "")).lowercase()

            if (text.isNotBlank()) {
                Log.d(tag, "Vosk Kya Sun Raha Hai -> $text")
            }

            var isWakeWordDetected = false

            val isMediaPlaying = audioManager.isMusicActive

            if (isMediaPlaying) {
                if (text.contains("hey vayu") || text.contains("hello vayu") || text.contains("हैलो वायु") || text.contains("हेलो वायु")) {
                    isWakeWordDetected = true
                }
            } else {
                if (text.contains("vayu") || text.contains("hey vayu") || text.contains("वायु") || text.contains("हैलो वायु") || text.contains("हेलो वायु") || text.contains("भैयू") || text.contains("बायु") || text.contains("बाबू")) {
                    isWakeWordDetected = true
                }
            }

            if (isWakeWordDetected) {
                Log.i(tag, "Vosk: Wake word pakad liya! Text: $text")

                voskSpeechService?.cancel()
                voskSpeechService?.shutdown()
                voskSpeechService = null

                Handler(Looper.getMainLooper()).postDelayed({
                    onWakeWordDetected()
                }, 1000)
            }
        } catch (e: Exception) { }
    }

    private fun onWakeWordDetected() {
        speak("Ji sir")
        showOverlay("Vayu sun raha hai...")
        startListeningForCommand()
    }

    // --- GOOGLE SPEECH RECOGNIZER ---
    private fun initializeSpeechRecognizerForCommands() {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                isListening = false
                Log.e(tag, "SpeechRecognizer Error: $error")
                hideOverlay()
                restartVosk()
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val spokenText = matches[0].lowercase(Locale.ENGLISH)
                    Log.i(tag, "Command Suni: $spokenText")
                    handleSpeech(spokenText)
                } else {
                    hideOverlay()
                }
                restartVosk()
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    private fun restartVosk() {
        Handler(Looper.getMainLooper()).postDelayed({
            startVoskListening()
        }, 1500)
    }

    private fun startListeningForCommand() {
        if (!isListening) {
            Handler(Looper.getMainLooper()).post {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                try {
                    speechRecognizer.startListening(intent)
                    isListening = true
                } catch (e: Exception) {
                    Log.e(tag, "Google Recognizer start error: ${e.message}")
                    restartVosk()
                }
            }
        }
    }

    // --- OVERLAY UI SETUP ---
    private fun setupOverlayUI() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        layoutParams?.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        layoutParams?.y = 100

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER

        val containerParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        containerParams.setMargins(50, 0, 50, 50)
        layout.layoutParams = containerParams
        layout.setPadding(40, 40, 40, 40)

        val shape = GradientDrawable()
        shape.shape = GradientDrawable.RECTANGLE
        shape.cornerRadius = 60f
        shape.setColor("#1C1C1E".toColorInt())
        shape.setStroke(6, "#4285F4".toColorInt())
        layout.background = shape

        overlayTextView = TextView(this)
        overlayTextView?.setTextColor(Color.WHITE)
        overlayTextView?.textSize = 16f
        overlayTextView?.gravity = Gravity.CENTER
        overlayTextView?.text = "Vayu Sun Raha Hai..."

        layout.addView(overlayTextView)
        overlayView = layout
    }

    private fun showOverlay(text: String) {
        Handler(Looper.getMainLooper()).post {
            if (Settings.canDrawOverlays(this)) {
                overlayTextView?.text = text
                if (overlayView?.parent == null) {
                    windowManager?.addView(overlayView, layoutParams)
                }
            } else {
                Toast.makeText(this, "Vayu UI ke liye 'Display over other apps' permission do", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun updateOverlayText(text: String) {
        Handler(Looper.getMainLooper()).post { overlayTextView?.text = text }
    }

    private fun hideOverlay() {
        Handler(Looper.getMainLooper()).post {
            if (overlayView?.parent != null) {
                windowManager?.removeView(overlayView)
            }
        }
    }

    // --- COMMAND HANDLING ---
    private fun handleSpeech(text: String) {

        // --- 🧹 CLEAR MEMORY (Dimaag format karna) ---
        if (text.contains("sab bhool jao") || text.contains("clear memory") || text.contains("memory delete")) {
            val prefs = getSharedPreferences("VayuMemory", Context.MODE_PRIVATE)
            prefs.edit().clear().apply()

            showOverlay("Memory Cleared 🧹")
            speak("Ji sir, maine apni saari purani baatein dimaag se nikal di hain. Ab main ekdum fresh hu.")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 4000)
            return
        }

        // --- 🧠 SMART MEMORY FEATURE (Vayu ki Yaad-daasht) ---

        // 1. YAAD RAKHNA (Storing Information)
        if (text.contains("yaad rakh") || text.contains("note kar") || text.contains("save kar")) {
            val contextToSave = text.replace("vayu", "")
                .replace("yaad rakhna", "")
                .replace("yaad rakh", "")
                .replace("note kar lo", "")
                .replace("note kar", "")
                .replace("save kar lo", "")
                .replace("save kar", "")
                .replace("ki ", " ").trim()

            if (contextToSave.isNotEmpty()) {
                val prefs = getSharedPreferences("VayuMemory", Context.MODE_PRIVATE)
                val currentData = prefs.getString("all_notes", "") ?: ""

                // Nayi baat ko save kar dega
                val updatedData = "$currentData | $contextToSave"
                prefs.edit().putString("all_notes", updatedData).apply()

                showOverlay("Yaad kar liya: $contextToSave")
                speak("Ji sir, maine yaad kar liya hai.")
            } else {
                speak("Sir, kya yaad rakhna hai? Wo toh bataiye.")
            }
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
            return
        }

        // 2. RECALL KARNA (Finding Information)
        val isRecallQuestion = text.contains("kahan hai") || text.contains("kya tha") ||
                text.contains("yaad hai") || text.contains("kya hai") ||
                text.contains("batao") || text.contains("kaun hai") || text.contains("name kya")

        if (isRecallQuestion) {
            val query = text.replace("vayu", "")
                .replace("kahan hai", "").replace("kya tha", "")
                .replace("yaad hai", "").replace("kya hai", "")
                .replace("batao", "").replace("kaun hai", "")
                .replace("name kya hai", "").replace("naam kya hai", "")
                .replace("mera", "").replace("meri", "").trim()

            if (query.isNotEmpty() && query.length > 2) {
                val prefs = getSharedPreferences("VayuMemory", Context.MODE_PRIVATE)
                val allNotes = prefs.getString("all_notes", "") ?: ""

                val noteList = allNotes.split("|")
                var foundNote = ""

                // Smart Search: Jo words tumne bole, unhe alag-alag check karega
                val searchWords = query.split(" ").filter { it.length > 2 }
                for (note in noteList) {
                    for (word in searchWords) {
                        if (note.contains(word, ignoreCase = true) && note.isNotBlank()) {
                            foundNote = note.trim()
                            break
                        }
                    }
                    if (foundNote.isNotEmpty()) break
                }

                // Agar memory mein mil gaya, toh yahan ruk jayega aur bata dega
                if (foundNote.isNotEmpty()) {
                    showOverlay("Memory Found: $foundNote")
                    speak("Sir, mujhe yaad hai: $foundNote")
                    Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
                    return // 🚨 STOP HERE (Nvidia ke paas nahi jayega)
                }
            }
        }

        // Agar memory mein nahi mila, toh code apne aap aage jayega aur Nvidia AI answer dega!


        // --- FIND MY PHONE (Kider hai tu) ---
        if (text.contains("kahan ho") || text.contains("kaha ho") || text.contains("kider hai") || text.contains("kidhar hai") || text.contains("kidhar ho") || text.contains("kaha hai tu") || text.contains("dhoondho") || text.contains("where are you")) {
            showOverlay("Main yahan hu sir! 🚨")

            // Volume full karega taaki aawaz zor se aaye
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVol, 0)
            val maxAlarmVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            audioManager.setStreamVolume(AudioManager.STREAM_ALARM, maxAlarmVol, 0)

            speak("Main yahan hu sir! Aawaz suniye meri!")

            // Thoda ruk ke siren aur flashlight blink karega
            Handler(Looper.getMainLooper()).postDelayed({
                playSiren()
                blinkFlashlight(10) // 10 baar jal-bujh karegi
            }, 1500)

            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
            return
        }

        // --- BATTERY CHECKER & EASTER EGG ---
        if (text.contains("battery") || text.contains("charge") || text.contains("betry") || text.contains("bateri")) {
            val batteryStatus: Intent? = IntentFilter(Intent.ACTION_BATTERY_CHANGED).let { ifilter ->
                applicationContext.registerReceiver(null, ifilter)
            }
            val level: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale: Int = batteryStatus?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
            val batteryPct = (level * 100 / scale.toFloat()).toInt()

            if (batteryPct <= 15) {
                showOverlay("Battery: $batteryPct%\nWARNING!")
                speak("Sir, phone ki battery sirf $batteryPct percent bachi hai, jaldi charge par lagao warna main mar jaunga!")
            } else {
                showOverlay("Battery: $batteryPct%")
                speak("Sir, abhi $batteryPct percent battery bachi hai.")
            }
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 4000)
            return
        }

        // --- FAKE TEST MESSAGE (Simulation) ---
        if (text.contains("test message") || text.contains("check message") || text.contains("demo message")) {
            val prefs = getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE)
            prefs.edit().putString("last_msg_sender", "Tony Stark")
                .putString("last_msg_text", "Bhai Lucky, tera Vayu AI ekdum aag laga raha hai! Proud of you!")
                .apply()

            showOverlay("Test Message Aaya...")
            speak("Sir, Tony Stark ka message aaya hai.")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 4000)
            return
        }

        // --- MESSAGE PADHNE WALI COMMAND ---
        if (text.contains("kya message") || text.contains("kya msg") || text.contains("padh") || text.contains("kya likha")) {
            val prefs = getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE)
            val lastSender = prefs.getString("last_msg_sender", "") ?: ""
            val lastMsg = prefs.getString("last_msg_text", "") ?: ""

            if (lastSender.isNotEmpty() && lastMsg.isNotEmpty()) {
                showOverlay("$lastSender ka message padh raha hu...")
                speak("Sir, $lastSender ne likha hai: $lastMsg")
                prefs.edit().remove("last_msg_sender").remove("last_msg_text").apply()
            } else {
                speak("Sir, abhi koi naya message nahi hai.")
            }
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
            return
        }

        // --- EASTER EGG (Creator) ---
        val askAboutCreator = text.contains("kisne banaya") || text.contains("owner kaun") ||
                text.contains("founder kaun") || text.contains("creator kaun") ||
                text.contains("tumhara malik") || text.contains("banaya kisne") ||
                text.contains("tera baap") || text.contains("tumhara boss")

        if (askAboutCreator) {
            val reply = "Mujhe Rudrapratap Singh ne banaya hai. Wo ek bohot hi brilliant developer, aur mere boss hain. Main sirf unhi ke commands follow karta hu."
            showOverlay("Owner: Rudrapratap Singh")
            speak(reply)
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 6000)
            return
        }

        // --- ALARM & TIMER FEATURE ---
        if (text.contains("timer") || text.contains("timar")) {
            val match = Regex("\\d+").find(text)
            if (match != null) {
                val minutes = match.value.toInt()
                showOverlay("$minutes minute ka timer laga raha hu...")
                speak("Ji sir, $minutes minute ka timer laga raha hu.")

                val intent = Intent(AlarmClock.ACTION_SET_TIMER).apply {
                    putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "Vayu Timer")
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try { startActivity(intent) } catch(e: Exception) { speak("Sir, timer set karne mein problem aa rahi hai.") }
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }
        }

        if (text.contains("alarm")) {
            val match = Regex("\\d+").find(text)
            if (match != null) {
                var hour = match.value.toInt()
                if (text.contains("shaam") || text.contains("raat") || text.contains("pm")) {
                    if (hour < 12) hour += 12
                }
                showOverlay("Alarm set kar raha hu...")
                speak("Ji sir, alarm set kar raha hu.")

                val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, hour)
                    putExtra(AlarmClock.EXTRA_MINUTES, 0)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "Vayu Alarm")
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                try { startActivity(intent) } catch(e: Exception) { speak("Sir, alarm set karne mein problem aa rahi hai.") }
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }
        }

        // --- HARDWARE CONTROLS (FLASHLIGHT & VOLUME) ---
        if (text.contains("flashlight") || text.contains("torch") || text.contains("टॉर्च") || text.contains("फ्लैशलाइट")) {
            val turnOn = text.contains("on") || text.contains("chalu") || text.contains("चालू") || text.contains("जला")
            val turnOff = text.contains("off") || text.contains("band") || text.contains("बंद") || text.contains("बुझा")

            if (turnOn) {
                showOverlay("Flashlight ON kar raha hu...")
                speak("Ji sir, flashlight chalu kar di hai.")
                toggleFlashlight(true)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            } else if (turnOff) {
                showOverlay("Flashlight OFF kar raha hu...")
                speak("Ji sir, flashlight band kar di hai.")
                toggleFlashlight(false)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }
        }

        if (text.contains("volume") || text.contains("sound") || text.contains("aawaz") || text.contains("आवाज")) {
            if (text.contains("full") || text.contains("badha") || text.contains("jyada") || text.contains("तेज") || text.contains("max")) {
                showOverlay("Volume FULL kar raha hu...")
                speak("Ji sir, volume full kar di hai.")
                setVolumeLevel("full")
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            } else if (text.contains("mute") || text.contains("zero") || text.contains("band") || text.contains("बंद")) {
                showOverlay("Volume MUTE kar raha hu...")
                speak("Ji sir, aawaz mute kar di hai.")
                setVolumeLevel("mute")
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            } else if (text.contains("half") || text.contains("kam") || text.contains("कम") || text.contains("aadha")) {
                showOverlay("Volume HALF kar raha hu...")
                speak("Ji sir, volume aadhi kar di hai.")
                setVolumeLevel("half")
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }
        }

        // --- FILES ---
        if (text.contains("file") || text.contains("document") || text.contains("pdf") || text.contains("photo")) {
            val isOpening = text.contains("open") || text.contains("khol") || text.contains("dikha")
            val keyword = text.replace("vayu", "").replace("bhaiyu", "")
                .replace("naam", "").replace("ka", "").replace("ki", "").replace("hai", "")
                .replace("download", "").replace("mein", "").replace("folder", "")
                .replace("usko", "").replace("isko", "").replace("karo", "").replace("kar", "")
                .replace("file", "").replace("document", "").replace("photo", "").replace("pdf", "")
                .replace("dhoondh", "").replace("search", "")
                .replace("open", "").replace("khol", "").replace("dikha", "")
                .replace("send", "").replace("bhej", "").replace("share", "")
                .trim()

            if (keyword.isNotEmpty()) {
                val action = if (isOpening) "open" else "share"
                showOverlay("File '$keyword' dhoondh raha hu...")
                searchFileAndAction(keyword, action)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 4000)
                return
            }
        }

        // --- MEDIA & APPS ---
        if (text.contains("youtube") && (text.contains("laga") || text.contains("play") || text.contains("gaana") || text.contains("song"))) {
            val query = text.replace("youtube", "").replace("par", "").replace("jakar", "").replace("laga", "").replace("play", "").replace("karo", "").replace("vayu", "").trim()
            showOverlay("YouTube par '$query' chala raha hu...")
            speak("Ji sir, YouTube par $query chala raha hu.")
            playOnYouTube(query)
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
            return
        }

        if (text.contains("spotify") && (text.contains("laga") || text.contains("play") || text.contains("gaana") || text.contains("song"))) {
            val query = text.replace("spotify", "").replace("par", "").replace("jakar", "").replace("laga", "").replace("play", "").replace("karo", "").replace("vayu", "").trim()
            showOverlay("Spotify par '$query' play kar raha hu...")
            speak("Ji sir, Spotify par $query play kar raha hu.")
            playOnSpotify(query)
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
            return
        }

        if (text.contains("call") && text.contains("whatsapp")) {
            val name = text.replace("whatsapp", "").replace("par", "").replace("ko", "").replace("call", "").replace("laga", "").replace("karo", "").replace("vayu", "").trim()
            showOverlay("WhatsApp call laga raha hu...")
            makeWhatsAppCall(name)
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
            return
        }

        if (text.contains("call") || text.contains("phone")) {
            val name = text.replace("ko", "").replace("call", "").replace("laga", "").replace("karo", "").replace("vayu", "").replace("phone", "").trim()
            showOverlay("Call laga raha hu...")
            makeNormalCall(name)
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
            return
        }

        if (text.contains("open") || text.contains("kholo")) {
            if (text.contains("whatsapp")) { showOverlay("WhatsApp open kar raha hu..."); openApp("com.whatsapp", "WhatsApp"); Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 2000); return }
            if (text.contains("youtube")) { showOverlay("YouTube open kar raha hu..."); openApp("com.google.android.youtube", "YouTube"); Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 2000); return }
            if (text.contains("instagram")) { showOverlay("Instagram open kar raha hu..."); openApp("com.instagram.android", "Instagram"); Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 2000); return }

            for ((appName, packageName) in allInstalledApps) {
                if (text.contains(appName)) {
                    showOverlay("$appName open kar raha hu...")
                    openApp(packageName, appName)
                    Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 2000)
                    return
                }
            }
            showOverlay("App nahi mili!")
            speak("Sir, ye app nahi mili.")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 2000)
            return
        }

        if (text.contains("message") || text.contains("whatsapp")) {
            showOverlay("Message bhej raha hu...")
            searchContactAndSend(text)
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
            return
        }

        // --- NVIDIA AI ---
        if (text.length >= 10 && !text.contains("message") && !text.contains("call") && !text.contains("file") && !text.contains("document") && !text.contains("pdf")) {
            val query = text.replace("vayu", "").replace("bhaiyu", "").trim()
            if (query.isNotEmpty()) {
                showOverlay("Sawal: $query\nVayu soch raha hai...")
                speak("Ek second sir...")
                callNvidiaAi(query)
                return
            }
        }

        hideOverlay()
    }

    // --- FIND MY PHONE HELPER FUNCTIONS ---
    private fun playSiren() {
        try {
            var alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            if (alarmUri == null) alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

            ringtone = RingtoneManager.getRingtone(applicationContext, alarmUri)
            ringtone?.play()

            // 10 second baad alarm apne aap band ho jayega
            Handler(Looper.getMainLooper()).postDelayed({
                ringtone?.stop()
            }, 10000)
        } catch (e: Exception) {
            Log.e(tag, "Ringtone error: ${e.message}")
        }
    }

    private fun blinkFlashlight(times: Int) {
        val cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            val cameraId = cameraManager.cameraIdList[0]
            Thread {
                for (i in 0 until times) {
                    try {
                        cameraManager.setTorchMode(cameraId, true)
                        Thread.sleep(300) // Jalega
                        cameraManager.setTorchMode(cameraId, false)
                        Thread.sleep(300) // Bujhega
                    } catch (e: Exception) {}
                }
            }.start()
        } catch (e: Exception) {}
    }
    // ------------------------------------------------

    // --- HARDWARE HELPER FUNCTIONS ---
    private fun toggleFlashlight(status: Boolean) {
        try {
            val cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cameraManager.cameraIdList[0] // 0 is usually the back camera flash
            cameraManager.setTorchMode(cameraId, status)
        } catch (e: Exception) {
            Log.e(tag, "Flashlight error: ${e.message}")
            speak("Sir, camera error ki wajah se flashlight nahi khul rahi.")
        }
    }

    private fun setVolumeLevel(level: String) {
        try {
            val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            when (level) {
                "full" -> audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume, 0)
                "mute" -> audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, 0, 0)
                "half" -> audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume / 2, 0)
            }
        } catch (e: Exception) {
            Log.e(tag, "Volume error: ${e.message}")
        }
    }


    // --- ACTION FUNCTIONS ---
    @SuppressLint("Range")
    private fun searchFileAndAction(keyword: String, action: String) {
        Thread {
            var fileUri: Uri? = null
            var exactFileName = ""
            var mimeType = "*/*"

            val urisToSearch = listOfNotNull(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Downloads.EXTERNAL_CONTENT_URI else null,
                MediaStore.Files.getContentUri("external")
            )

            for (searchUri in urisToSearch) {
                if (fileUri != null) break
                val projection = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE)
                val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
                val selectionArgs = arrayOf("%$keyword%")

                try {
                    val cursor = contentResolver.query(searchUri, projection, selection, selectionArgs, null)
                    cursor?.use {
                        if (it.moveToFirst()) {
                            val id = it.getLong(it.getColumnIndex(MediaStore.Files.FileColumns._ID))
                            exactFileName = it.getString(it.getColumnIndex(MediaStore.Files.FileColumns.DISPLAY_NAME))
                            mimeType = it.getString(it.getColumnIndex(MediaStore.Files.FileColumns.MIME_TYPE)) ?: "*/*"
                            fileUri = Uri.withAppendedPath(searchUri, id.toString())
                        }
                    }
                } catch (e: Exception) { e.printStackTrace() }
            }

            Handler(Looper.getMainLooper()).post {
                if (fileUri != null) {
                    if (action == "open") {
                        speak("Ji sir, $exactFileName open kar raha hu.")
                        updateOverlayText("Open kar raha hu: $exactFileName")
                        val openIntent = Intent(Intent.ACTION_VIEW)
                        openIntent.setDataAndType(fileUri, mimeType)
                        openIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                        try { startActivity(openIntent) } catch (e: Exception) { speak("Sir, is file ko open karne wali koi app nahi mili.") }
                    } else {
                        speak("Ji sir, $exactFileName mil gayi. Share kar raha hu.")
                        updateOverlayText("Share kar raha hu: $exactFileName")
                        val shareIntent = Intent(Intent.ACTION_SEND)
                        shareIntent.type = mimeType
                        shareIntent.putExtra(Intent.EXTRA_STREAM, fileUri)
                        shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        val chooser = Intent.createChooser(shareIntent, "File share karein").apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                        try { startActivity(chooser) } catch (e: Exception) { speak("Sir, share karne mein problem aayi.") }
                    }
                } else {
                    speak("Sir, mujhe '$keyword' naam ki koi file nahi mili.")
                    updateOverlayText("File nahi mili: $keyword")
                }
            }
        }.start()
    }

    private fun callNvidiaAi(query: String) {
        Thread {
            try {
                val apiKey = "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"
                val url = URL("https://integrate.api.nvidia.com/v1/chat/completions")
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "POST"
                connection.setRequestProperty("Authorization", "Bearer $apiKey")
                connection.setRequestProperty("Content-Type", "application/json")
                connection.doOutput = true

                val jsonBody = JSONObject()
                jsonBody.put("model", "meta/llama-3.1-8b-instruct")

                val messageArray = JSONArray()
                val messageObj = JSONObject()
                messageObj.put("role", "user")
                val prompt = "Tumhara naam Vayu hai. Tum ek smart AI assistant ho. Sirf Hindi ya Hinglish mein 2-3 line mein point to point jawab do. Sawal: $query"
                messageObj.put("content", prompt)
                messageArray.put(messageObj)
                jsonBody.put("messages", messageArray)
                jsonBody.put("max_tokens", 150)

                val outputStreamWriter = OutputStreamWriter(connection.outputStream)
                outputStreamWriter.write(jsonBody.toString())
                outputStreamWriter.flush()
                outputStreamWriter.close()

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val responseString = connection.inputStream.bufferedReader().use { it.readText() }
                    val choices = JSONObject(responseString).getJSONArray("choices")
                    if (choices.length() > 0) {
                        var replyText = choices.getJSONObject(0).getJSONObject("message").getString("content").replace("*", "").replace("#", "")
                        updateOverlayText("Jawab: $replyText")
                        Handler(Looper.getMainLooper()).post { speak(replyText) }
                        Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 6000)
                    } else {
                        updateOverlayText("Jawab nahi mila.")
                        Handler(Looper.getMainLooper()).post { speak("Sir, mujhe iska jawab nahi mil paya.") }
                        Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                    }
                } else {
                    updateOverlayText("Server error.")
                    Handler(Looper.getMainLooper()).post { speak("Sir, server mein thodi problem aa rahi hai.") }
                    Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                }
                connection.disconnect()
            } catch (e: Exception) {
                e.printStackTrace()
                updateOverlayText("Internet connection error.")
                Handler(Looper.getMainLooper()).post { speak("Sir, internet se connect nahi ho pa raha.") }
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
            }
        }.start()
    }

    private fun playOnYouTube(query: String) {
        val intent = Intent(Intent.ACTION_VIEW, "https://www.youtube.com/results?search_query=$query".toUri())
        intent.setPackage("com.google.android.youtube")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(intent) } catch (e: Exception) { speak("Sir, YouTube install nahi hai.") }
    }

    private fun playOnSpotify(query: String) {
        val intent = Intent(Intent.ACTION_VIEW, "spotify:search:$query".toUri())
        intent.setPackage("com.spotify.music")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(intent) } catch (e: Exception) { speak("Sir, Spotify install nahi hai.") }
    }

    private fun openApp(packageName: String, appName: String) {
        speak("Ji sir, $appName open kar raha hu.")
        try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                startActivity(launchIntent)
            }
        } catch (e: Exception) { speak("Sir, app kholne ki permission nahi hai.") }
    }

    @SuppressLint("Range")
    private fun makeNormalCall(contactName: String) {
        var phoneNumber: String? = null
        var exactName: String? = null
        val cursor = contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)
        cursor?.use {
            while (it.moveToNext()) {
                val name = it.getString(it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)).lowercase(Locale.ENGLISH)
                val firstName = name.split(" ")[0]
                if ((firstName.length >= 3 && contactName.contains(firstName)) || name.contains(contactName)) {
                    phoneNumber = it.getString(it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER))
                    exactName = name
                    break
                }
            }
        }
        if (phoneNumber != null) {
            speak("Ji sir, $exactName ko call laga raha hu.")
            val intent = Intent(Intent.ACTION_CALL)
            intent.data = "tel:$phoneNumber".toUri()
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent) } catch (e: Exception) { speak("Sir, call karne ki permission nahi hai.") }
        } else {
            speak("Sir, aapke phone mein is naam ka contact nahi mila.")
        }
    }

    @SuppressLint("Range")
    private fun makeWhatsAppCall(contactName: String) {
        var foundId: String? = null
        var exactName: String? = null
        val cursor = contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data._ID, ContactsContract.Data.DISPLAY_NAME, ContactsContract.Data.MIMETYPE),
            ContactsContract.Data.MIMETYPE + " = ?", arrayOf("vnd.android.cursor.item/vnd.com.whatsapp.voip.call"), null
        )
        cursor?.use {
            while (it.moveToNext()) {
                val name = it.getString(it.getColumnIndex(ContactsContract.Data.DISPLAY_NAME)).lowercase(Locale.ENGLISH)
                val firstName = name.split(" ")[0]
                if ((firstName.length >= 3 && contactName.contains(firstName)) || name.contains(contactName)) {
                    foundId = it.getString(it.getColumnIndex(ContactsContract.Data._ID))
                    exactName = name
                    break
                }
            }
        }
        if (foundId != null) {
            speak("Ji sir, $exactName ko WhatsApp call laga raha hu.")
            val intent = Intent(Intent.ACTION_VIEW)
            intent.setDataAndType("content://com.android.contacts/data/$foundId".toUri(), "vnd.android.cursor.item/vnd.com.whatsapp.voip.call")
            intent.setPackage("com.whatsapp")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent) } catch (e: Exception) {}
        } else { speak("Sir, WhatsApp par is naam ka contact nahi mila.") }
    }

    @SuppressLint("Range")
    private fun searchContactAndSend(spokenText: String) {
        var phoneNumber: String? = null
        var matchedName: String? = null
        var extractedMessage = "Aapse baat karna chahte hain."

        val sharedPrefs = getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE)
        val senderName = sharedPrefs.getString("user_name", "Lucky") ?: "Lucky"

        val splitKeywords = listOf("message kar ki ", "message karo ki ", "bol ki ", "bhej ki ", " ki ")
        var foundKeyword = false

        for (keyword in splitKeywords) {
            if (spokenText.contains(keyword)) {
                extractedMessage = spokenText.substringAfter(keyword).trim()
                foundKeyword = true
                break
            }
        }

        if (!foundKeyword) {
            val fallbackKeywords = listOf("message karo ", "message kar ", "message bhej ")
            for (keyword in fallbackKeywords) {
                if (spokenText.contains(keyword)) {
                    val potentialMsg = spokenText.substringAfter(keyword).trim()
                    if (potentialMsg.isNotEmpty()) {
                        extractedMessage = potentialMsg
                        break
                    }
                }
            }
        }

        val finalMessageToSend = "Vayu ne message bheja hai $senderName ki taraf se: $extractedMessage"
        val textBeforeMessage = spokenText.substringBefore("message").trim()

        val cursor = contentResolver.query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)
        cursor?.use {
            while (it.moveToNext()) {
                val fullName = it.getString(it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)).lowercase(Locale.ENGLISH)
                val firstName = fullName.split(" ")[0]

                if (firstName.length >= 3 && textBeforeMessage.contains(firstName)) {
                    phoneNumber = it.getString(it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER))
                    matchedName = fullName
                    break
                }
            }
        }

        if (phoneNumber != null && matchedName != null) {
            speak("Ji sir, $matchedName ko message bhej raha hu.")
            @Suppress("ApplySharedPref")
            sharedPrefs.edit().putBoolean("vayu_sending_msg", true).commit()

            var finalNumber = phoneNumber!!.replace("\\s".toRegex(), "").replace("-", "").replace("+", "")
            if (finalNumber.length == 10) finalNumber = "91$finalNumber"
            sendWhatsApp(finalNumber, finalMessageToSend)
        } else {
            speak("Sir, mujhe aapke contacts mein aisi koi detail nahi mili.")
        }
    }

    private fun sendWhatsApp(number: String, message: String) {
        val intent = Intent(Intent.ACTION_VIEW)
        intent.data = "https://api.whatsapp.com/send?phone=$number&text=$message".toUri()
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun loadAllApps() {
        val pm = packageManager
        val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        for (app in packages) {
            if (pm.getLaunchIntentForPackage(app.packageName) != null) {
                val appName = pm.getApplicationLabel(app).toString().lowercase(Locale.ENGLISH)
                allInstalledApps[appName] = app.packageName
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            tts.setSpeechRate(0.85f)
        }
    }

    private fun speak(text: String) {
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, null)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Vayu Service", NotificationManager.IMPORTANCE_DEFAULT)
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun getNotification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else { @Suppress("DEPRECATION") Notification.Builder(this) }
        return builder.setContentTitle("Vayu AI (Active)").setContentText(text).setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        try { unregisterReceiver(notificationReceiver) } catch (e: Exception) {}
        try { ringtone?.stop() } catch (e: Exception) {} // Stop siren if active
        isListening = false
        speechRecognizer.destroy()
        try {
            voskSpeechService?.cancel()
            voskSpeechService?.shutdown()
        } catch (e: Exception) { Log.e(tag, "Failed to stop Vosk: ${e.message}") }
        if (::tts.isInitialized) tts.shutdown()
        hideOverlay()
        super.onDestroy()
    }
}
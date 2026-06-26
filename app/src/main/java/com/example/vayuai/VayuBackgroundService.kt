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
import android.graphics.PixelFormat
import android.media.AudioRecord
import android.media.AudioFormat
import android.media.MediaRecorder
import android.media.AudioManager
import android.media.Ringtone
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.SpeechService
import org.vosk.android.StorageService
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar
import java.util.Locale
import android.hardware.camera2.CameraManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import com.example.vayuai.focus.FocusModeManager
import com.example.vayuai.receiver.ModeChangeReceiver
import kotlin.random.Random
import com.example.vayuai.call.CallStateManager
import com.example.vayuai.call.CallActionHandler
import com.example.vayuai.call.CallCommandHandler
import com.example.vayuai.call.ContactResolver
import com.example.vayuai.file.PdfManager
import com.example.vayuai.file.WhatsAppPdfSender

@SuppressLint("MissingPermission", "Range")
class VayuBackgroundService : Service(), TextToSpeech.OnInitListener {

    // --- COROUTINE SCOPE FOR BACKGROUND TASKS ---
    private val serviceJob = Job()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)

    private lateinit var speechRecognizer: SpeechRecognizer
    private lateinit var tts: TextToSpeech
    private lateinit var audioManager: AudioManager
    private lateinit var cameraManager: CameraManager
    private val channelId = "VayuServiceChannel"

    private var isListening = false
    private var allInstalledApps = mutableMapOf<String, String>()
    private var ringtone: Ringtone? = null

    // Hardware State
    private var isFlashlightOn = false

    // 🔥 WAKELOCK VARIABLE
    private var wakeLock: PowerManager.WakeLock? = null

    // --- Overlay UI Variables ---
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayTextView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    // --- VOSK VARIABLES ---
    private var voskModel: Model? = null

    // 🔥 NAYA: Voice Lock ke variables (YAHAN PASTE KARNA HAI)
    private var voskSpkModel: org.vosk.SpeakerModel? = null

    var isEnrollmentMode = false // Jab button dabayega tab ye true hoga

    private var voskSpeechService: SpeechService? = null
    private var voskJob: Job? = null
    private val tag = "VayuService"

    // --- NEW ARCHITECTURE ---
    private lateinit var taskExecutor: VayuTaskExecutor
    private lateinit var overlayManager: VayuOverlayManager

    // --- API MANAGER ---
    private lateinit var apiManager: ApiManager

    // --- FOCUS MODE MANAGERS ---
    private lateinit var focusModeManager: FocusModeManager
    private lateinit var modeChangeReceiver: ModeChangeReceiver

    // --- CALL MANAGERS ---
    private lateinit var callCommandHandler: CallCommandHandler
    private lateinit var callStateManager: CallStateManager
    private lateinit var callActionHandler: CallActionHandler

    // --- FOLLOW UP ENGINE ---
    private var isWaitingForConfirmation = false
    private var aiResponseUtteranceId = ""

    // --- PERSONALITY ENGINE ---
    private var personalityMode = "normal"
    private var userMood = "neutral"
    private var conversationCount = 0
    private var userName = "Lucky"
    private val roasts = mutableListOf<String>()
    private val compliments = mutableListOf<String>()
    private val wittyComebacks = mutableListOf<String>()

    // --- SELF-LEARNING ENGINE ---
    private lateinit var learningEngine: SelfLearningEngine
    private var lastCommand = ""
    private var lastContext = ""
    private var conversationHistory = mutableListOf<String>()
    private var userPreferences = mutableMapOf<String, String>()

    // 🔥🔥 SMART MEMORY ENGINE 🔥🔥
    private lateinit var memoryManager: MemoryManager

    // --- PROACTIVE ENGINE VARIABLES ---
    private var morningGreetingDone = false
    private var afternoonGreetingDone = false
    private var eveningGreetingDone = false
    private var nightGreetingDone = false
    private var batteryWarning15Done = false
    private var batteryWarning5Done = false
    private var lastBatteryPct = 100
    private var isScreenOn = true
    private var screenOnTime = 0L
    private var lastScreenStateChange = System.currentTimeMillis()

    private val forceListenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == "VAYU_FORCE_LISTEN") {
                startListeningForCommand()
            }
            // 🔥 NAYA: UI se button dabne par aawaz save karne ka trigger
            if (intent?.action == "VAYU_ENROLL_VOICE") {
                startVoiceEnrollment()
            }
        }
    }
    private val notificationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val sender = intent?.getStringExtra("sender")
            val message = intent?.getStringExtra("message") ?: ""
            if (sender != null) {
                learningEngine.trackContactInteraction(sender, "message")
                showOverlay("📩 $sender ka message!")
                speakWithPersonality("Arre wah! $sender ka message aaya hai: $message", "excited")
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
            }
        }
    }

    // Ek variable bana le apni class ke upar
    private var isLowPowerMode = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    Log.d("VayuBatterySaver", "Screen OFF! Vayu ab Low Power Mode mein gaya.")
                    isLowPowerMode = true

                    // 1. Heavy Wakelock chhod do, sirf Mic ON rakho
                    wakeLock?.let { if (it.isHeld) it.release() }

                    // 2. Sirf Partial Wakelock lagao taaki phone deep sleep mein na jaye aur mic sunta rahe
                    val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                    wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VayuAI::MicListen")
                    wakeLock?.acquire(10 * 60 * 1000L /*10 minutes max*/)

                    // Note: Vosk abhi bhi sun raha hai, par hum baki sab features band kar denge.
                }
                Intent.ACTION_SCREEN_ON -> {
                    Log.d("VayuBatterySaver", "Screen ON! Vayu Full Power Mode mein wapas aaya.")
                    isLowPowerMode = false
                }
            }
        }
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                val batteryPct = (level * 100 / scale.toFloat()).toInt()
                val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL

                handleProactiveBattery(batteryPct, isCharging)
                lastBatteryPct = batteryPct
            }
        }
    }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_TIME_TICK) {
                checkTimeBasedGreetings()
                checkProactiveAlerts()
            }
        }
    }

    // 🔥 Naya Receiver jo Alarm bajne par awaz nikalega
    private val reminderSpeechReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: android.content.Context?, intent: android.content.Intent?) {
            val task = intent?.getStringExtra("TASK_TITLE") ?: "kaam"

            // Vayu ki awaz:
            speak("Sir, main yaad dila raha hoon, aapke '$task' ka time ho gaya hai.")
            Log.d("VayuReminder", "Vayu bol raha hai: $task")
        }
    }

    private val callReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                "VAYU_CALL_INCOMING" -> {
                    val caller = intent.getStringExtra("caller_name") ?: "Unknown"
                    callCommandHandler.startCallMode(caller)
                }
                "VAYU_CALL_STOPPED" -> {
                    callCommandHandler.stopRinging()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()

        // 🔥 WAKELOCK CHALU KARNA (CPU KO SONE NAHI DEGA)
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VayuAI::BackgroundListening")
        wakeLock?.acquire()

        tts = TextToSpeech(this, this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        cameraManager = getSystemService(Context.CAMERA_SERVICE) as CameraManager
        createNotificationChannel()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            startForeground(
                1,
                getNotification("Vayu Wake Word ke liye sun raha hai..."),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(1, getNotification("Vayu Wake Word ke liye sun raha hai..."))
        }

        val micFilter = IntentFilter()
        micFilter.addAction("VAYU_FORCE_LISTEN")
        micFilter.addAction("VAYU_ENROLL_VOICE") // 🔥 NAYA
        ContextCompat.registerReceiver(this, forceListenReceiver, micFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        val msgFilter = IntentFilter("VAYU_NEW_MESSAGE")
        ContextCompat.registerReceiver(this, notificationReceiver, msgFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(this, screenReceiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
// ❌ Purana Code (Hata de)
// val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)

// ✅ Naya Code (Battery friendly)
        val batteryFilter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_LOW) // Sirf tab trigger hoga jab battery low hogi
            addAction(Intent.ACTION_BATTERY_OKAY) // Jab charge ho jayegi tab trigger hoga
        }
        registerReceiver(batteryReceiver, batteryFilter)
      //  val timeFilter = IntentFilter(Intent.ACTION_TIME_TICK)
       // ContextCompat.registerReceiver(this, timeReceiver, timeFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val callFilter = IntentFilter()
        callFilter.addAction("VAYU_CALL_INCOMING")
        callFilter.addAction("VAYU_CALL_STOPPED")
        ContextCompat.registerReceiver(this, callReceiver, callFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        val reminderFilter = android.content.IntentFilter("VAYU_PLAY_REMINDER_VOICE")
        androidx.core.content.ContextCompat.registerReceiver(this, reminderSpeechReceiver, reminderFilter, androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED)

        focusModeManager = FocusModeManager(this)
        modeChangeReceiver = ModeChangeReceiver(tts)

        val modeFilter = IntentFilter(FocusModeManager.ACTION_MODE_CHANGED)
        ContextCompat.registerReceiver(this, modeChangeReceiver, modeFilter, ContextCompat.RECEIVER_NOT_EXPORTED)

        callCommandHandler = CallCommandHandler(this, tts)
        callStateManager = CallStateManager(this, focusModeManager, callCommandHandler)
        callActionHandler = CallActionHandler(this)
        callStateManager.startListening()

        setupOverlayUI()
        loadAllApps()
        initializeSpeechRecognizerForCommands()
        initVosk()
        apiManager = ApiManager()
        initPersonalityEngine()

        learningEngine = SelfLearningEngine(this)
        loadLearnedData()

        // 🔥 MEMORY ENGINE INITIALIZE
        memoryManager = MemoryManager(this)

        // --- INITIALIZE NEW ARCHITECTURE ---
        overlayManager = VayuOverlayManager(this)
        taskExecutor = VayuTaskExecutor(
            scope = serviceScope,
            context = this
        )

        val prefs = getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE)
        userName = prefs.getString("user_name", "Lucky") ?: "Lucky"

        startProactiveEngine()
    }

    private fun checkWakeWord(jsonStr: String?) {
        if (jsonStr.isNullOrEmpty()) return
        try {
            val jsonObj = JSONObject(jsonStr)
            val text = jsonObj.optString("text", jsonObj.optString("partial", "")).lowercase()

            // Voice Print Check
            var liveVector: FloatArray? = null
            if (jsonObj.has("spk")) {
                val spkArray = jsonObj.getJSONArray("spk")
                liveVector = FloatArray(spkArray.length())
                for (i in 0 until spkArray.length()) { liveVector[i] = spkArray.getDouble(i).toFloat() }
            }

            // 1. Enrollment Mode Logic
            if (isEnrollmentMode) {
                if (liveVector != null) {
                    // 🔥 FIX 2: Guard lagao! Sirf tabhi save karo jab user actually "Hello Vayu" bole
                    if (text.contains("hello vayu") || text.contains("हैलो वायु") || text.contains("हेलो वायु")) {
                        saveVoicePrint(liveVector)
                        isEnrollmentMode = false
                        speak("Maine aapki aawaz save kar li hai. Ab main aapko sun sakta hoon.")
                        Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 2000)
                    } else {
                        Log.d("VayuDebug", "Awaz aayi par Hello Vayu nahi bola. Ignore kar rahe hain.")
                    }
                }
                return // Enrollment chal raha hai, toh code yahan se wapas bhej do
            }

            // 2. Security Check (Voice Match & Bypass Prevention)
            val savedVector = getSavedVoicePrint()

            if (savedVector != null) {
                if (liveVector == null) return // Partial text bypass rokne ke liye

                val matchScore = cosineSimilarity(savedVector, liveVector)
                Log.d("VayuVoiceLock", "Aawaz Match Score: $matchScore")

                // 🔥 YAHAN APNA NAYA PERFECT THRESHOLD DAAL DO
                if (matchScore < 0.45f) {
                    Log.d("VayuVoiceLock", "Dusre ki aawaz! Score tha: $matchScore")
                    return
                }

                // 👇 YAHAN SE MAGIC CODE SHURU (Bracket ke ANDAR) 👇

                // Jab aawaz match ho jaye (Score > 0.45)...
                Log.d("VayuVoiceLock", "Wake Word Detect ho gaya!")

                // 🔥 MAGIC CODE: Agar screen band hai, toh usko turant ON karo!
                val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
                if (!powerManager.isInteractive) {
                    Log.d("VayuDebug", "Screen OFF thi, Vayu ab screen ON kar raha hai!")

                    @Suppress("DEPRECATION")
                    val screenWakeLock = powerManager.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "VayuAI::WakeUpScreen"
                    )
                    screenWakeLock.acquire(3000) // 3 second ke liye screen jalegi
                    screenWakeLock.release() // Screen jalne ke baad lock chhod do
                }

                // Iske baad Vayu ka dialogue aayega...
                speak("Ji, main sun raha hoon")

            } // 👈 DEKH, CLOSING BRACKET YAHAN SABSE NEECHE AAYEGA!
// ... aur tera baaki ka Command processing shuru hoga

// 🔥 YE LOGS ADD KAR (Verify karne ke liye)
            if (savedVector == null) {
                Log.e("VayuDebug", "🚨 SAVED VECTOR NULL HAI! Lock kaam nahi karega.")
            } else {
                Log.d("VayuDebug", "✅ SAVED VECTOR MIL GAYA! Size: ${savedVector.size}")
            }

            // 3. Command & Wake-Word Logic
            if (CallCommandHandler.isCallActive) {
                callCommandHandler.processText(text)
                return
            }

            var isWakeWordDetected = false
            val isMediaPlaying = audioManager.isMusicActive

            // Yahan check kar rahe hain "Hello Vayu"
            if (text.contains("hello vayu") || text.contains("हैलो वायु") || text.contains("हेलो वायु")) {
                speak("Ji Lucky, main sun raha hoon.")
                isWakeWordDetected = true
            } else if (!isMediaPlaying && (text.contains("vayu") || text.contains("वायु"))) {
                isWakeWordDetected = true
            }

            if (isWakeWordDetected) {
                stopVosk()
                Handler(Looper.getMainLooper()).postDelayed({ onWakeWordDetected() }, 1000)
            }

        } catch (e: Exception) {
            Log.e("VayuDebug", "Error: ${e.message}")
        }
    }

    // ========================================================
    // SELF LEARNING ENGINE
    // ========================================================
    inner class SelfLearningEngine(private val context: Context) {
        private val prefs = context.getSharedPreferences("VayuLearning", Context.MODE_PRIVATE)
        private val commandFrequency = mutableMapOf<String, Int>()
        private val appUsageCount = mutableMapOf<String, Int>()
        private val contactFrequency = mutableMapOf<String, Int>()
        private val synonymMap = mutableMapOf<String, String>()
        private val contextPatterns = mutableMapOf<String, MutableList<String>>()
        private val commandSuccessRate = mutableMapOf<String, Pair<Int, Int>>()
        private val timePatterns = mutableMapOf<Int, MutableList<String>>()
        private var preferredCity = "Delhi"
        private var preferredMusicApp = "spotify"
        private var preferredContact = ""

        init { loadAllData() }

        fun learnCommand(command: String, success: Boolean, context: String = "") {
            commandFrequency[command] = (commandFrequency[command] ?: 0) + 1
            val current = commandSuccessRate[command] ?: Pair(0, 0)
            commandSuccessRate[command] = Pair(if (success) current.first + 1 else current.first, current.second + 1)
            if (lastCommand.isNotEmpty() && context.isNotEmpty()) {
                val patterns = contextPatterns.getOrPut(lastCommand) { mutableListOf() }
                patterns.add(command)
                if (patterns.size > 10) patterns.removeAt(0)
            }
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val timeCmds = timePatterns.getOrPut(hour) { mutableListOf() }
            timeCmds.add(command)
            if (timeCmds.size > 5) timeCmds.removeAt(0)
            if (Random.nextInt(5) == 0) saveAllData()
            lastCommand = command
        }

        fun learnAppUsage(appName: String) { appUsageCount[appName] = (appUsageCount[appName] ?: 0) + 1 }
        fun trackContactInteraction(contactName: String, type: String) {
            val key = "$contactName:$type"
            contactFrequency[key] = (contactFrequency[key] ?: 0) + 1
            val maxFreq = contactFrequency.maxByOrNull { it.value }?.key
            if (maxFreq != null) { preferredContact = maxFreq.split(":")[0] }
        }
        fun learnSynonym(userWord: String, formalWord: String) {
            synonymMap[userWord.lowercase()] = formalWord.lowercase()
            saveAllData()
        }
        fun learnPreference(key: String, value: String) {
            when (key) {
                "city" -> preferredCity = value
                "music_app" -> preferredMusicApp = value
                else -> userPreferences[key] = value
            }
            saveAllData()
        }

        fun getSuggestedCommand(currentInput: String): String? {
            synonymMap.forEach { (slang, formal) ->
                if (currentInput.contains(slang)) return currentInput.replace(slang, formal)
            }
            return null
        }

        fun getSmartGreeting(): String {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val topCommand = timePatterns[hour]?.groupingBy { it }?.eachCount()?.maxByOrNull { it.value }?.key
            return when {
                topCommand?.contains("weather") == true -> "Good morning $userName! Aaj mausam check karein kya?"
                topCommand?.contains("spotify") == true -> "Good morning $userName! Gaane sunne hain?"
                topCommand?.contains("youtube") == true -> "Good morning $userName! Kuch dekhna hai?"
                else -> "Good morning $userName!"
            }
        }

        fun getProactiveSuggestion(): String? {
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            if (hour in 8..10 && timePatterns[hour]?.any { it.contains("weather") } == true) return "Aap roz subah mausam check karte ho, aaj bhi karun?"
            if (hour in 12..14 && timePatterns[hour]?.any { it.contains("spotify") || it.contains("music") } == true) return "Lunch time! Aap music sunna pasand karte ho, lagaun?"
            if (hour in 18..20 && appUsageCount["com.whatsapp"] ?: 0 > 5) return "Sham ho gayi! WhatsApp check karein?"
            val topApp = appUsageCount.maxByOrNull { it.value }?.key
            if (topApp != null && Random.nextInt(5) == 0) {
                val appName = topApp.split(".").last()
                return "Aap $appName zyada use karte ho, kholun kya?"
            }
            return null
        }

        fun getPersonalizedResponse(baseResponse: String): String {
            val topContact = preferredContact
            val topApp = appUsageCount.maxByOrNull { it.value }?.key?.split(".")?.last()
            return when {
                baseResponse.contains("call") && topContact.isNotEmpty() -> "$baseResponse (Aap $topContact ko zyada call karte ho!)"
                baseResponse.contains("open") && topApp != null -> "$baseResponse (Aapka favourite app!)"
                else -> baseResponse
            }
        }

        private fun saveAllData() {
            val editor = prefs.edit()
            editor.putString("command_freq", JSONObject(commandFrequency as Map<*, *>).toString())
            editor.putString("app_usage", JSONObject(appUsageCount as Map<*, *>).toString())
            editor.putString("contact_freq", JSONObject(contactFrequency as Map<*, *>).toString())
            editor.putString("synonyms", JSONObject(synonymMap as Map<*, *>).toString())
            editor.putString("preferred_city", preferredCity)
            editor.putString("preferred_music", preferredMusicApp)
            editor.putString("preferred_contact", preferredContact)
            editor.apply()
        }

        private fun loadAllData() {
            try { val json = JSONObject(prefs.getString("command_freq", "{}")); json.keys().forEach { commandFrequency[it] = json.getInt(it) } } catch (e: Exception) {}
            try { val json = JSONObject(prefs.getString("app_usage", "{}")); json.keys().forEach { appUsageCount[it] = json.getInt(it) } } catch (e: Exception) {}
            try { val json = JSONObject(prefs.getString("contact_freq", "{}")); json.keys().forEach { contactFrequency[it] = json.getInt(it) } } catch (e: Exception) {}
            try { val json = JSONObject(prefs.getString("synonyms", "{}")); json.keys().forEach { synonymMap[it] = json.getString(it) } } catch (e: Exception) {}
            preferredCity = prefs.getString("preferred_city", "Delhi") ?: "Delhi"
            preferredMusicApp = prefs.getString("preferred_music", "spotify") ?: "spotify"
            preferredContact = prefs.getString("preferred_contact", "") ?: ""
        }
    }

    private fun loadLearnedData() {
        val prefs = getSharedPreferences("VayuLearning", Context.MODE_PRIVATE)
        val historyStr = prefs.getString("conversation_history", "") ?: ""
        if (historyStr.isNotEmpty()) conversationHistory.addAll(historyStr.split("|"))
    }

    private fun saveLearnedData() {
        val prefs = getSharedPreferences("VayuLearning", Context.MODE_PRIVATE)
        val historyStr = conversationHistory.takeLast(20).joinToString("|")
        prefs.edit().putString("conversation_history", historyStr).apply()
    }

    private fun initPersonalityEngine() {
        wittyComebacks.addAll(listOf("Arre wah! Kya baat hai sir!", "Haan haan, main samajh gaya!", "Sir, aapke jokes mast hain!", "Wah wah! Aap toh Sherlock nikle!"))
        roasts.addAll(listOf("Sir, battery low hai aur aap commands de rahe hain!", "Sir, thoda rest lijiye!"))
        compliments.addAll(listOf("Sir, aaj aap bade handsome lag rahe hain!", "Aap toh bade smart hain sir!"))
    }

    private fun speakWithPersonality(text: String, detectedMood: String = "neutral", utteranceId: String? = null) {
        userMood = detectedMood
        conversationCount++
        conversationHistory.add("${System.currentTimeMillis()}: $text")
        if (conversationHistory.size > 50) conversationHistory.removeAt(0)
        if (conversationCount % 10 == 0) saveLearnedData()

        val personalizedText = learningEngine.getPersonalizedResponse(text)
        val finalText = when (personalityMode) {
            "witty" -> makeWitty(personalizedText)
            "savage" -> makeSavage(personalizedText)
            "friendly" -> makeFriendly(personalizedText)
            "flirty" -> makeFlirty(personalizedText)
            else -> makeNormal(personalizedText)
        }

        if (conversationCount % 5 == 0 && personalityMode == "normal") {
            speak("$finalText\n\n${wittyComebacks.random()}", utteranceId)
        } else {
            speak(finalText, utteranceId)
        }
    }

    private fun makeWitty(text: String): String = if (Random.nextBoolean()) "Arre wah! $text" else text
    private fun makeSavage(text: String): String = if (Random.nextInt(3) == 0) "${roasts.random()}\n\nAnyway, $text" else text
    private fun makeFriendly(text: String): String = "Ji sir! $text"
    private fun makeFlirty(text: String): String = if (Random.nextInt(4) == 0) "${compliments.random()}\n\nBy the way, $text" else text
    private fun makeNormal(text: String): String = text

    private fun detectMoodFromText(text: String): String {
        return when {
            text.contains("thank") || text.contains("mast") -> "happy"
            text.contains("gussa") || text.contains("chup") -> "angry"
            text.contains("thak") || text.contains("bore") -> "bored"
            text.contains("wow") || text.contains("super") -> "excited"
            text.contains("sad") || text.contains("stress") -> "sad"
            else -> "neutral"
        }
    }

    private fun startProactiveEngine() {
        Handler(Looper.getMainLooper()).postDelayed({
            checkTimeBasedGreetings()
            checkProactiveAlerts()
        }, 3000)
    }

    private fun checkTimeBasedGreetings() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val minute = Calendar.getInstance().get(Calendar.MINUTE)

        if (hour in 6..10 && !morningGreetingDone) {
            morningGreetingDone = true; afternoonGreetingDone = false; eveningGreetingDone = false; nightGreetingDone = false
            showOverlay("☀️ ${learningEngine.getSmartGreeting().take(30)}...")
            speakWithPersonality(learningEngine.getSmartGreeting(), "excited")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 6000)
            return
        }
        if (hour in 12..14 && !afternoonGreetingDone) {
            afternoonGreetingDone = true
            val msg = learningEngine.getProactiveSuggestion() ?: "Sir, dopahar ke 12 baj gaye hain. Kuch khaya peeya?"
            showOverlay("🍽️ Lunch Time!")
            speakWithPersonality(msg, "friendly")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
            return
        }
        if (hour in 18..20 && !eveningGreetingDone) {
            eveningGreetingDone = true
            val msg = learningEngine.getProactiveSuggestion() ?: "Good evening sir! Din bhar kaam kiya, ab thoda rest karein."
            showOverlay("🌙 Good Evening!")
            speakWithPersonality(msg, "friendly")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
            return
        }
        if (hour in 22..23 && !nightGreetingDone) {
            nightGreetingDone = true
            showOverlay("😴 Sleep Time!")
            speakWithPersonality("Sir, raat ke 10 baj gaye hain. Phone chhod ke so jaiye!", "friendly")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
            return
        }
        if (hour == 0 && minute == 0) {
            morningGreetingDone = false; afternoonGreetingDone = false; eveningGreetingDone = false; nightGreetingDone = false
            batteryWarning15Done = false; batteryWarning5Done = false
        }
    }

    private fun handleProactiveBattery(batteryPct: Int, isCharging: Boolean) {
        if (batteryPct <= 15 && batteryPct > 5 && !batteryWarning15Done && !isCharging) {
            batteryWarning15Done = true
            showOverlay("⚠️ Battery Low: $batteryPct%")
            speakWithPersonality("Warning sir! Battery sirf $batteryPct percent bachi hai. Jaldi charger lagao!", "sad")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 6000)
        }
        if (batteryPct <= 5 && !batteryWarning5Done && !isCharging) {
            batteryWarning5Done = true
            showOverlay("🚨 CRITICAL: $batteryPct%")
            speakWithPersonality("Emergency sir! Battery sirf $batteryPct percent bachi hai! Abhi charger lagao!", "sad")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 6000)
        }
        if (isCharging && lastBatteryPct < 100 && batteryPct >= 100) {
            showOverlay("🔋 Fully Charged!")
            speakWithPersonality("Sir, phone 100 percent charge ho gaya hai. Charger nikal do!", "happy")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
        }
        if (isCharging && batteryPct > 20) {
            batteryWarning15Done = false
            batteryWarning5Done = false
        }
    }

    private fun checkProactiveAlerts() {
        if (screenOnTime > 4 * 60 * 60 * 1000 && isScreenOn) {
            showOverlay("👀 Eye Rest Reminder")
            speakWithPersonality("Sir, aap 4 ghante se screen dekh rahe hain. Aankhon ko rest do!", "friendly")
            screenOnTime = 0
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
        }
        val suggestion = learningEngine.getProactiveSuggestion()
        if (suggestion != null && Random.nextInt(8) == 0) {
            showOverlay("💡 Smart Suggestion")
            speakWithPersonality(suggestion, "friendly")
            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 5000)
        }
    }

    private fun loadAllApps() {
        val pm = packageManager
        val packages = pm.getInstalledApplications(PackageManager.GET_META_DATA)
        for (app in packages) {
            if (pm.getLaunchIntentForPackage(app.packageName) != null) {
                allInstalledApps[pm.getApplicationLabel(app).toString().lowercase(Locale.ENGLISH)] = app.packageName
            }
        }
    }

    private fun initVosk() {
        // 🔥 NAYA: Manual Copy
        copyAssetsToFiles(this)

        showOverlay("Vosk Model load ho raha hai...")
        StorageService.unpack(this, "model-hi", "model",
            { model: Model ->
                voskModel = model

                try {
                    // Ab hum jante hain ki file yahan hai
                    val spkPath = filesDir.absolutePath + "/model-hi/spk_model"
                    val spkFolder = java.io.File(spkPath)

                    if (spkFolder.exists()) {
                        voskSpkModel = org.vosk.SpeakerModel(spkPath)
                        Log.d("VayuDebug", "Speaker Model Loaded Successfully!")
                    } else {
                        Log.e("VayuDebug", "Still not found at: $spkPath")
                    }
                } catch (e: Exception) {
                    Log.e("VayuDebug", "Error: ${e.message}")
                }
                hideOverlay()
                startVoskListening()
            },
            { e -> updateOverlayText("Error!") }
        )
    }
    // 🔥 Optimized Mic & Vosk Loop 🔥
    private fun startVoskListening() {
        if (voskModel == null) return
        
        // Purane loop/service ko band karo
        stopVosk()

        val spk = voskSpkModel
        val recognizer = if (spk != null) {
            Recognizer(voskModel, 16000.0f, spk)
        } else {
            Recognizer(voskModel, 16000.0f)
        }

        // 3. Vosk ko Lightweight Mode mein dalo (CPU Saver)
        recognizer.setWords(false)
        recognizer.setPartialWords(false)

        voskJob = serviceScope.launch(Dispatchers.IO) {
            var audioRecord: AudioRecord? = null
            try {
                // 1. Ek hi buffer ko reuse karo (Memory & Battery saver)
                val bufferSize = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val audioBuffer = ByteArray(bufferSize * 2)

                // 2. VOICE_RECOGNITION use karo (Hardware Optimization)
                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_RECOGNITION,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    bufferSize * 2
                )

                audioRecord.startRecording()
                Log.d(tag, "Vosk Optimized Loop Started")

                while (isActive) {
                    // Agar Google SR chal raha hai (isListening == true), toh Vosk ko pause karo
                    if (isListening) {
                        delay(500)
                        continue
                    }

                    val bytesRead = audioRecord.read(audioBuffer, 0, audioBuffer.size)
                    if (bytesRead > 0) {
                        val isFinal = recognizer.acceptWaveForm(audioBuffer, bytesRead)
                        withContext(Dispatchers.Main) {
                            if (isFinal) checkWakeWord(recognizer.result)
                            else checkWakeWord(recognizer.partialResult)
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e(tag, "Vosk Loop Error: ${e.message}")
            } finally {
                try {
                    audioRecord?.stop()
                    audioRecord?.release()
                } catch (e: Exception) {}
            }
        }
    }

    private fun stopVosk() {
        voskJob?.cancel()
        voskJob = null
        try {
            voskSpeechService?.cancel()
            voskSpeechService?.shutdown()
            voskSpeechService = null
        } catch (e: Exception) {}
    }

    private fun onWakeWordDetected() {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "Good morning $userName! ☀️"
            in 12..16 -> "Good afternoon $userName! 🌤️"
            in 17..21 -> "Good evening $userName! 🌙"
            else -> "Working late $userName? 💻"
        }
        showOverlay("Vayu sun raha hai...")
        speak(greeting)
        Handler(Looper.getMainLooper()).postDelayed({ startListeningForCommand() }, 2500)
    }

    private fun initializeSpeechRecognizerForCommands() {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { updateOverlayText("Boliye $userName... 🎤") }
            override fun onBeginningOfSpeech() { updateOverlayText("Sun raha hoon... 👂") }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() { updateOverlayText("Soch raha hoon... 🤔") }

            override fun onError(error: Int) {
                isListening = false
                try {
                    learningEngine.learnCommand(lastCommand, false, "error_$error")
                } catch (e: Exception) {}

                if (CallCommandHandler.isCallActive && CallCommandHandler.isRinging) {
                    Handler(Looper.getMainLooper()).postDelayed({ startListeningForCommand() }, 500)
                    return
                }

                when (error) {
                    SpeechRecognizer.ERROR_NO_MATCH -> speakWithPersonality("$userName, maine kuch suna nahi. Kripya dobara boliye.", "friendly")
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> speakWithPersonality("$userName, time khatam ho gaya.", "friendly")
                    else -> speakWithPersonality("$userName, kuch technical problem aa gayi.", "witty")
                }
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay(); restartVosk() }, 3000)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val spokenText = matches[0].lowercase(Locale.ENGLISH)
                    updateOverlayText("Samajha: $spokenText")

                    // ==========================================
                    // 🔥 THE ROOT-LEVEL CHECKPOST (TOLL PLAZA) 🔥
                    // ==========================================
                    if (SmartModeInterceptor.isSmartModeActivation(spokenText)) {
                        android.util.Log.e("VAYU_DEBUG", "🚨 CHECKPOST: Smart Mode ON intercepted at Root!")
                        com.example.vayuai.SmartModeManager.isSmartModeActive = true
                        speakWithPersonality("Smart mode activated sir. Main lagataar sun rahi hoon.", "friendly")
                        // Mic ko dobara lagataar sunne ke liye chalu karo
                        Handler(Looper.getMainLooper()).postDelayed({ startListeningForCommand() }, 3000)
                        return // 🛑 RAASHTA BLOCK! Iske aage API tak nahi jayega.
                    }

                    if (SmartModeInterceptor.isSmartModeDeactivation(spokenText)) {
                        android.util.Log.e("VAYU_DEBUG", "🚨 CHECKPOST: Smart Mode OFF intercepted at Root!")
                        com.example.vayuai.SmartModeManager.isSmartModeActive = false
                        speakWithPersonality("Smart mode deactivated sir. Main standby mein jaa rahi hoon.", "friendly")
                        // Overlay chupao aur offline Vosk par wapas jao
                        Handler(Looper.getMainLooper()).postDelayed({ hideOverlay(); restartVosk() }, 3000)
                        return // 🛑 RAASHTA BLOCK!
                    }
                    // ==========================================

                    if (CallCommandHandler.isCallActive && CallCommandHandler.isRinging) {
                        handleSpeech(spokenText, detectMoodFromText(spokenText))
                        if (CallCommandHandler.isRinging) {
                            Handler(Looper.getMainLooper()).postDelayed({ startListeningForCommand() }, 1000)
                        }
                        return
                    }

                    if (spokenText.contains("chup") || spokenText.contains("so ja") || spokenText.contains("stop")) {
                        isWaitingForConfirmation = false
                        speakWithPersonality("Theek hai Sir, main chup ho jaata hoon.", "friendly")
                        Handler(Looper.getMainLooper()).postDelayed({ hideOverlay(); restartVosk() }, 3000)
                        return
                    }

                    if (isWaitingForConfirmation) {
                        isWaitingForConfirmation = false
                        if (spokenText.contains("haa") || spokenText.contains("yes") || spokenText.contains("ha")) {
                            speakWithPersonality("Ji Sir, boliye kya karun?", "friendly")
                            Handler(Looper.getMainLooper()).postDelayed({ startListeningForCommand() }, 2500)
                            return
                        } else if (spokenText.contains("nahi") || spokenText.contains("no")) {
                            speakWithPersonality("Theek hai Sir, standing by.", "friendly")
                            Handler(Looper.getMainLooper()).postDelayed({ hideOverlay(); restartVosk() }, 3000)
                            return
                        } else {
                            handleSpeech(spokenText, detectMoodFromText(spokenText))
                            return
                        }
                    }

                    // Agar checkpost ne nahi roka, tabhi ye normal API ke paas jayega
                    handleSpeech(spokenText, detectMoodFromText(spokenText))
                } else {
                    if (CallCommandHandler.isCallActive && CallCommandHandler.isRinging) {
                        Handler(Looper.getMainLooper()).postDelayed({ startListeningForCommand() }, 500)
                        return
                    }
                    speakWithPersonality("$userName, maine kuch samjha nahi.", "witty")
                    Handler(Looper.getMainLooper()).postDelayed({ hideOverlay(); restartVosk() }, 3000)
                }
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.get(0)
                if (!partial.isNullOrEmpty()) updateOverlayText("Partial: $partial")
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    // 🔥 MIC LOCK FIX: Cancel speechRecognizer before restarting Vosk 🔥
    private fun restartVosk() {
        Log.d(tag, "Restarting Vosk...")
        isListening = false
        try {
            speechRecognizer.cancel()
        } catch (e: Exception) {}

        Handler(Looper.getMainLooper()).postDelayed({ startVoskListening() }, 1000)
    }

    // 🔥 MIC LOCK FIX: Cancel Vosk before starting speechRecognizer 🔥
    private fun startListeningForCommand() {
        if (!isListening) {
            Handler(Looper.getMainLooper()).post {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                try {
                    stopVosk()

                    speechRecognizer.startListening(intent)
                    isListening = true
                } catch (e: Exception) { restartVosk() }
            }
        }
    }

    private fun setupOverlayUI() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        )
        layoutParams?.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        layoutParams?.y = 16

        val inflater = LayoutInflater.from(this)
        overlayView = inflater.inflate(R.layout.vayu_overlay_layout, null, false)
        overlayTextView = overlayView?.findViewById(R.id.overlay_text)
    }

    private fun showOverlay(text: String) {
        // Main thread par UI update karo, background thread se crash hota hai
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try {
                if (overlayView == null) {
                    // Yahan apna layout inflate karo
                    overlayView = LayoutInflater.from(this).inflate(R.layout.vayu_overlay_layout, null)
                }
                // Text update karo
                val textView = overlayView?.findViewById<TextView>(R.id.overlay_text)

                // Add view agar attach nahi hai
                if (overlayView?.parent == null) {
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                        PixelFormat.TRANSLUCENT // Bas yahan value likh do, '_format =' hata do!
                    )
                    // 🔥 YE LINE ADD KARO:
                    params.gravity = android.view.Gravity.BOTTOM
                    params.y = 200 // Thoda upar uthane ke liye
                    windowManager?.addView(overlayView, params)
                }
            } catch (e: Exception) {
                Log.e(tag, "Overlay Error: ${e.message}")
            }
        }
    }

    private fun updateOverlayText(text: String) {
        Handler(Looper.getMainLooper()).post {
            try {
                // Agar overlay khula hai, toh text update kar do
                overlayView?.findViewById<TextView>(R.id.overlay_text)?.text = text
            } catch (e: Exception) {
                Log.e("VayuDebug", "Overlay update error: ${e.message}")
            }
        }
    }

    private fun hideOverlay() {
        try {
            if (overlayView != null) {
                // 🔥 NAYA FIX: WindowManager ke aage ?. laga diya
                windowManager?.removeView(overlayView)
                overlayView = null
            }
        } catch (e: Exception) {
            Log.e(tag, "Overlay already removed")
        }
    }

    private fun speak(text: String, utteranceId: String? = null) {
        updateOverlayText(text)

        val params = Bundle()
        if (utteranceId != null) {
            params.putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }

        // 🔥 Yahan 'textToSpeech' ki jagah 'tts' likho
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
    }

    private fun askFollowUp() {
        tts.speak("Theek hai Sir, standing by.", TextToSpeech.QUEUE_ADD, null, null)
        Handler(Looper.getMainLooper()).postDelayed({ hideOverlay(); restartVosk() }, 2500)
    }

    private fun String.containsAny(vararg keywords: String): Boolean {
        return keywords.any { this.contains(it, ignoreCase = true) }
    }

    // ============================================================
    // 🛠️ HELPER FUNCTIONS
    // ============================================================
    private fun extractPdfName(text: String): String {
        return text.lowercase()
            .replace("vayu", "")
            .replace("pdf", "")
            .replace("file", "")
            .replace("document", "")
            .replace("open", "")
            .replace("karo", "")
            .replace("kar", "")
            .replace("de", "")
            .replace("do", "")
            .replace("dikhao", "")
            .replace("kholo", "")
            .replace("show", "")
            .replace("bhejo", "")
            .replace("send", "")
            .replace("share", "")
            .replace("sign", "")
            .replace("forward", "")
            .replace("ko", "")
            .replace("waali", "")
            .replace("wala", "")
            .replace("hai", "")
            .replace("ka", "")
            .replace("ke", "")
            .replace("ki", "")
            .replace("पीडीएफ", "")
            .replace("फाइल", "")
            .replace("खोलो", "")
            .replace("दिखाओ", "")
            .replace("भेजो", "")
            .replace("कर", "")
            .replace("दे", "")
            .replace("दो", "")
            .trim()
            .replace(Regex("\\s+"), " ")
    }

    private fun extractContactName(text: String): String {
        var lower = text.lowercase()
        lower = lower.replace(Regex("\\bman\\b"), "maa")

        val koIndex = lower.indexOf(" ko ")
        if (koIndex > 0) {
            val beforeKo = lower.substring(0, koIndex).trim().split(" ").last()
            if (beforeKo.length > 2 && !isCommandWord(beforeKo)) {
                return beforeKo.replaceFirstChar { it.uppercase() }
            }
        }

        val actionWords = listOf("call", "phone", "message", "whatsapp", "pdf", "bhejo", "send", "msg", "sms")
        for (word in actionWords) {
            val idx = lower.indexOf("$word ")
            if (idx >= 0) {
                val after = lower.substring(idx + word.length + 1).trim().split(" ").first()
                if (after.length > 2 && !isCommandWord(after)) {
                    return after.replaceFirstChar { it.uppercase() }
                }
            }
        }
        return ""
    }

    private fun extractMessageBody(text: String, contactName: String): String {
        var lower = text.lowercase()
        lower = lower.replace(contactName.lowercase(), "")

        val wordsToRemove = listOf(
            "vayu", "bhaiyu", "whatsapp", "message", "msg", "sms", "bhejo",
            "send", "karo", "kar", "likho", "ko", "par", "pe", "bol", "de", "do"
        )

        for (word in wordsToRemove) {
            lower = lower.replace(Regex("\\b$word\\b"), "")
        }
        return lower.trim().replace(Regex("\\s+"), " ")
    }

    private fun isCommandWord(word: String): Boolean {
        val commands = setOf(
            "call", "phone", "whatsapp", "youtube", "spotify", "45", "message", "msg", "sms",
            "send", "open", "kholo", "play", "bajao", "laga", "pdf", "file",
            "कॉल", "फोन", "व्हाट्सएप", "यूट्यूब", "खोलो", "बजाओ", "लगा",
            "flashlight", "torch", "brightness", "bluetooth", "volume", "silent", "camera", "selfie"
        )
        return commands.contains(word.lowercase())
    }

    private fun openPdfFromSpeech(text: String) {
        serviceScope.launch {
            val pdfName = extractPdfName(text)
            val pdfFile = withContext(Dispatchers.IO) {
                PdfManager.findPdf(this@VayuBackgroundService, pdfName)
            }

            withContext(Dispatchers.Main) {
                if (pdfFile != null) {
                    showOverlay("PDF: ${pdfFile.name}")
                    speakWithPersonality("Ji $userName! ${pdfFile.nameWithoutExtension} PDF open kar raha hu.", "happy")
                    PdfManager.openPdf(this@VayuBackgroundService, pdfFile)
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                } else {
                    val all = withContext(Dispatchers.IO) {
                        PdfManager.listAllPdfs(this@VayuBackgroundService)
                    }
                    if (all.isEmpty()) {
                        speakWithPersonality("$userName, phone mein koi PDF nahi hai.", "friendly")
                    } else {
                        speakWithPersonality("$userName, $pdfName nahi mila.", "friendly")
                    }
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 4000)
                }
            }
        }
    }

    private fun sendPdfViaWhatsApp(text: String) {
        serviceScope.launch {
            val pdfName = extractPdfName(text)
            val contactName = extractContactName(text)
            val pdfFile = withContext(Dispatchers.IO) {
                PdfManager.findPdf(this@VayuBackgroundService, pdfName)
            }

            withContext(Dispatchers.Main) {
                if (pdfFile != null && contactName.isNotBlank()) {
                    showOverlay("WhatsApp: $contactName")
                    speakWithPersonality("Ji $userName! ${pdfFile.nameWithoutExtension} $contactName ko bhej raha hu.", "happy")
                    WhatsAppPdfSender.sendPdfToContact(this@VayuBackgroundService, pdfFile, contactName)
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                } else if (pdfFile == null) {
                    speakWithPersonality("$userName, $pdfName PDF nahi mili.", "friendly")
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                } else {
                    speakWithPersonality("$userName, kis ko bhejna hai? Naam samajh nahi aaya.", "friendly")
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                }
            }
        }
    }

    private fun openYouTube(context: Context, query: String) {
        val search = if (query.isBlank()) "latest hindi songs" else query
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("https://www.youtube.com/results?search_query=${Uri.encode(search)}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                val intent = context.packageManager.getLaunchIntentForPackage("com.google.android.youtube")
                intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent != null) context.startActivity(intent)
            } catch (e2: Exception) {}
        }
    }

    private fun openSpotify(context: Context, query: String) {
        val search = if (query.isBlank()) "trending" else query
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                data = Uri.parse("spotify:search:${Uri.encode(search)}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                val intent = context.packageManager.getLaunchIntentForPackage("com.spotify.music")
                intent?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (intent != null) context.startActivity(intent)
            } catch (e2: Exception) {}
        }
    }

    private fun formatPhone(num: String): String {
        return when {
            num.startsWith("+") -> num.replace("+", "")
            num.startsWith("0") -> "91${num.substring(1)}"
            num.length == 10 -> "91$num"
            else -> num
        }
    }

    // ============================================================
    // 🛠️ HARDWARE CONTROL LOGIC
    // ============================================================
    private fun controlFlashlight(turnOn: Boolean) {
        try {
            val cameraIdList = cameraManager.cameraIdList
            if (cameraIdList.isNotEmpty()) {
                val cameraId = cameraIdList[0]
                cameraManager.setTorchMode(cameraId, turnOn)
                isFlashlightOn = turnOn
                val status = if (turnOn) "on" else "off"
                speakWithPersonality("Ji $userName! Flashlight $status kar di hai.", "happy")
            } else {
                speakWithPersonality("Sir, Flashlight nahi mili.", "sad")
            }
        } catch (e: Exception) {
            speakWithPersonality("Sir, Flashlight control karne mein error aayi.", "sad")
            Log.e("VayuService", "Flashlight Error: ${e.message}")
        }
        Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
    }

    private fun controlBluetooth(turnOn: Boolean) {
        val bluetoothManager = getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
        val bluetoothAdapter = bluetoothManager.adapter

        if (bluetoothAdapter == null) {
            speakWithPersonality("Sir, aapke phone mein Bluetooth nahi hai.", "sad")
            Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
            return
        }

        try {
            if (turnOn) {
                if (!bluetoothAdapter.isEnabled) {
                    val intent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(intent)
                    speakWithPersonality("Ji $userName! Bluetooth on karne ki permission maangi hai.", "friendly")
                } else {
                    speakWithPersonality("Sir, Bluetooth pehle se on hai.", "friendly")
                }
            } else {
                val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(intent)
                speakWithPersonality("Ji $userName! Bluetooth settings khol di hai, wahan se off kar lijiye.", "friendly")
            }
        } catch (e: Exception) {
            speakWithPersonality("Sir, Bluetooth control nahi ho paaya.", "sad")
            Log.e("VayuService", "Bluetooth Error: ${e.message}")
        }
        Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
    }

    private fun controlVolumeAndProfile(command: String) {
        try {
            when {
                command.containsAny("silent", "chup", "mute") -> {
                    val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !notificationManager.isNotificationPolicyAccessGranted) {
                        speakWithPersonality("Sir, DND access chahiye silent karne ke liye. Permission de dijiye.", "friendly")
                        try {
                            val intent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(intent)
                        } catch (e: Exception) {
                            Log.e("VayuService", "Settings kholne mein error: ${e.message}")
                        }
                    } else {
                        audioManager.ringerMode = AudioManager.RINGER_MODE_SILENT
                        speakWithPersonality("Ji $userName! Phone silent kar diya hai.", "friendly")
                    }
                }
                command.containsAny("vibrate", "vibration") -> {
                    audioManager.ringerMode = AudioManager.RINGER_MODE_VIBRATE
                    speakWithPersonality("Ji $userName! Phone vibrate mode pe hai.", "friendly")
                }
                command.containsAny("full", "tej", "loud") -> {
                    audioManager.ringerMode = AudioManager.RINGER_MODE_NORMAL
                    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume, 0)
                    speakWithPersonality("Ji $userName! Volume full kar di hai.", "excited")
                }
                command.containsAny("kam", "slow", "low") -> {
                    val maxVolume = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume / 4, 0)
                    speakWithPersonality("Ji $userName! Volume kam kar di hai.", "friendly")
                }
            }
        } catch (e: Exception) {
            speakWithPersonality("Sir, volume control nahi ho paaya.", "sad")
            Log.e("VayuService", "Volume Error: ${e.message}")
        }
        Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
    }

    private fun controlBrightness(command: String) {
        if (!Settings.System.canWrite(this)) {
            speakWithPersonality("Sir, Brightness change karne ke liye permission chahiye.", "friendly")
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)
            intent.data = Uri.parse("package:$packageName")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
            Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
            return
        }

        try {
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            when {
                command.containsAny("full", "tej", "high", "jyada", "max") -> {
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 255)
                    speakWithPersonality("Ji $userName! Brightness full kar di hai.", "happy")
                }
                command.containsAny("kam", "low", "dim") -> {
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 30)
                    speakWithPersonality("Ji $userName! Brightness kam kar di hai.", "friendly")
                }
                command.containsAny("medium", "normal", "bich", "half") -> {
                    Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 127)
                    speakWithPersonality("Ji $userName! Brightness medium kar di hai.", "friendly")
                }
            }
        } catch (e: Exception) {
            speakWithPersonality("Sir, Brightness change nahi ho paayi.", "sad")
            Log.e("VayuService", "Brightness Error: ${e.message}")
        }
        Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
    }

    private fun openCamera(isSelfie: Boolean) {
        try {
            val intent = if (isSelfie) {
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                    putExtra("android.intent.extras.CAMERA_FACING", 1)
                    putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                    putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            } else {
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            startActivity(intent)

            if (isSelfie) {
                speakWithPersonality("Smile kijiye $userName! Selfie camera khol diya hai.", "excited")
            } else {
                speakWithPersonality("Ji $userName! Camera khol diya hai.", "friendly")
            }
        } catch (e: Exception) {
            speakWithPersonality("Sir, Camera app nahi mila.", "sad")
            Log.e("VayuService", "Camera Error: ${e.message}")
        }
        Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
    }

    // ============================================================
    // 🧠 MAIN SPEECH HANDLER
    // ============================================================
    private fun handleSpeech(text: String, detectedMood: String = "neutral") {

        if (CallCommandHandler.isCallActive) {
            callCommandHandler.processText(text.lowercase())
            return
        }

        lastCommand = text
        lastContext = text

        try {
            learningEngine.learnCommand(text, true, lastCommand)
        } catch (e: Exception) {
            Log.e("VayuService", "Learning Engine Error: ${e.message}")
        }

        // 🔥🔥 SMART MEMORY - CLEAR ALL 🔥🔥
        if (text.contains("sab bhool jao") || text.contains("clear memory") || text.contains("memory delete") || text.contains("sab delete")) {
            try {
                memoryManager.clearAll()
                showOverlay("Memory Cleared 🧹")
                speak("Ji sir, maine apni saari purani baatein dimaag se nikal di hain. Ab main ekdum fresh hu.")
            } catch (e: Exception) {
                Log.e("VayuService", "Memory Clear Error: ${e.message}")
            }
            Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 4000)
            return
        }
// 🔥🔥 SMART MEMORY - SAVE 🔥🔥
        if (text.contains("yaad rakh") || text.contains("yad rakh") || text.contains("note kar") || text.contains("save kar") || text.contains("meri baat sun") || text.contains("yaad rakho") || text.contains("yad rakho")) {

            Log.d("VayuService", "🧠 MEMORY SAVE COMMAND DETECTED: $text")

            try {
                val result = memoryManager.saveMemory(text)

                if (result.contains("Yaad kar liya", ignoreCase = true) || result.contains("Yaad", ignoreCase = true)) {
                    showOverlay(result)
                    speak("Ji sir, maine yaad kar liya hai.")
                } else {
                    speak("Sir, main samajh nahi paaya ki kya yaad rakhna hai.")
                }
            } catch (e: Exception) {
                Log.e("VayuService", "Memory Save Error: ${e.message}")
            }
            Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
            return
        }

        // 🔥🔥 SMART MEMORY - SEARCH/RETRIEVE 🔥🔥
        if (text.contains("kahan hai") || text.contains("kya tha") || text.contains("yaad hai") || text.contains("kya hai") || text.contains("batao") || text.contains("kaun hai") || text.contains("name kya") || text.contains("naam kya") || text.contains("mera naam") || text.contains("batana") || text.contains("bata")) {

            Log.d("VayuService", "🔍 MEMORY SEARCH COMMAND DETECTED")
            Log.d("VayuService", "🔍 RAW TEXT: $text")

            // 🔥🔥 SAHI QUERY CLEANING 🔥🔥
            var query = text.lowercase(Locale.ENGLISH)

            // Sirf question words hatao, content mat hatao!
            query = query.replace("vayu", "")
            query = query.replace("bhaiyu", "")
            query = query.replace("bhai", "")
            query = query.replace("kahan hai", "")
            query = query.replace("kya tha", "")
            query = query.replace("yaad hai", "")
            query = query.replace("kya hai", "")
            query = query.replace("batao", "")
            query = query.replace("kaun hai", "")
            query = query.replace("batana", "")
            query = query.replace("bata", "")

            query = query.replace(Regex("\\s+"), " ").trim()

            Log.d("VayuService", "🔍 CLEANED QUERY BHEJ RAHA HU: '$query'")

            if (query.isNotEmpty() && query.length > 2) {
                try {
                    // Yahan ye tera naya Room DB wala MemoryManager call hoga
                    val result = memoryManager.searchMemory(query)
                    Log.d("VayuService", "🔍 SEARCH RESULT AAYA: '$result'")

                    if (result != null) {
                        showOverlay("Yaad Hai: $result")
                        speak("Sir, mujhe yaad hai: $result")
                        Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 5000)
                        return // Agar mil gaya tabhi return karega, aage Groq pe nahi jayega
                    }

                    Log.d("VayuService", "🔍 MEMORY ME NAHI MILA, SENDING TO GROQ AI")
                    // Agar null aaya, to code aage flow hoga aur Groq se poochega (ex: "India ka PM")

                } catch (e: Exception) {
                    Log.e("VayuService", "Memory Search Error: ${e.message}")
                }
            }
        }
        // 0. Hardware Controls
        if (text.containsAny("flashlight", "torch")) {
            if (text.containsAny("on", "jala", "chalu")) controlFlashlight(true)
            else if (text.containsAny("off", "band", "bhuja")) controlFlashlight(false)
            else controlFlashlight(!isFlashlightOn)
            return
        }

        if (text.containsAny("bluetooth")) {
            if (text.containsAny("on", "chalu")) controlBluetooth(true)
            else if (text.containsAny("off", "band")) controlBluetooth(false)
            return
        }

        if (text.containsAny("volume", "awaz", "silent", "chup", "vibrate", "vibration")) {
            controlVolumeAndProfile(text)
            return
        }

        if (text.containsAny("brightness", "roshni")) {
            controlBrightness(text)
            return
        }

        if (text.containsAny("camera", "selfie", "photo")) {
            if (text.containsAny("selfie", "front")) openCamera(true)
            else openCamera(false)
            return
        }

        // 🔥 FIREWALL: Pehle Vayu check karega ki kya ye Reminder hai?
        val isReminderHandled = parseAndSetHinglishReminder(text)
        if (isReminderHandled) {
            // Agar reminder set ho gaya, toh Vayu ko wapas listening mode mein bhejo
            Log.d("VayuState", "Reminder set. Resetting mic to listen for Wake Word again.")
            Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
            return
        }

        // 1. WhatsApp
        if (text.containsAny("whatsapp", "message", "msg", "sms", "मैसेज", "व्हाट्सएप")) {
            val contactName = extractContactName(text)
            if (contactName.isNotBlank()) {
                if (text.containsAny("call", "कॉल", "phone")) {
                    showOverlay("📞 WhatsApp call: $contactName")
                    speakWithPersonality("Ji $userName! WhatsApp pe $contactName ko call laga raha hu.", "friendly")

                    try {
                        val resolver = contentResolver
                        val cursor = resolver.query(
                            android.provider.ContactsContract.Data.CONTENT_URI,
                            arrayOf(android.provider.ContactsContract.Data._ID, android.provider.ContactsContract.Data.DISPLAY_NAME),
                            "${android.provider.ContactsContract.Data.MIMETYPE} = ?",
                            arrayOf("vnd.android.cursor.item/vnd.com.whatsapp.voip.call"),
                            null
                        )

                        var bestId: String? = null
                        var startsWithId: String? = null
                        var fallbackId: String? = null

                        if (cursor != null) {
                            val idIndex = cursor.getColumnIndex(android.provider.ContactsContract.Data._ID)
                            val nameIndex = cursor.getColumnIndex(android.provider.ContactsContract.Data.DISPLAY_NAME)

                            while (cursor.moveToNext()) {
                                val currentName = cursor.getString(nameIndex) ?: ""
                                val currentId = cursor.getString(idIndex)
                                val lowerCurrent = currentName.lowercase()
                                val lowerSearch = contactName.lowercase()

                                if (lowerCurrent.contains(lowerSearch)) {
                                    if (fallbackId == null) fallbackId = currentId
                                    if (lowerCurrent == lowerSearch) {
                                        bestId = currentId
                                        break
                                    } else if (lowerCurrent.startsWith(lowerSearch) && startsWithId == null) {
                                        startsWithId = currentId
                                    }
                                }
                            }
                            cursor.close()
                        }

                        val finalWaId = bestId ?: startsWithId ?: fallbackId

                        if (finalWaId != null) {
                            val waIntent = Intent(Intent.ACTION_VIEW)
                            waIntent.setDataAndType(Uri.parse("content://com.android.contacts/data/$finalWaId"), "vnd.android.cursor.item/vnd.com.whatsapp.voip.call")
                            waIntent.setPackage("com.whatsapp")
                            waIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            startActivity(waIntent)
                        } else {
                            val phoneNumber = ContactResolver.getPhoneNumber(this, contactName)
                            if (phoneNumber != null) {
                                val formatted = formatPhone(phoneNumber)
                                val waChat = Intent(Intent.ACTION_VIEW).apply {
                                    data = Uri.parse("https://wa.me/$formatted")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    setPackage("com.whatsapp")
                                }
                                startActivity(waChat)
                                speakWithPersonality("$contactName ka direct WhatsApp call nahi mila, chat khol di hai.", "friendly")
                            } else {
                                speakWithPersonality("$contactName ka number nahi mila.", "friendly")
                            }
                        }
                    } catch (e: Exception) {
                        speakWithPersonality("WhatsApp call lagane mein error aayi.", "friendly")
                    }
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                    return
                }

                val messageBody = extractMessageBody(text, contactName)

                if (messageBody.isNotBlank()) {
                    val finalMessage = "Vayu:- $messageBody"
                    showOverlay("💬 WhatsApp: $contactName\nMessage: $finalMessage")
                    speakWithPersonality("Ji $userName! $contactName ko likh raha hu: $messageBody", "friendly")

                    try {
                        val phoneNumber = ContactResolver.getPhoneNumber(this, contactName)
                        if (phoneNumber != null) {
                            val formatted = formatPhone(phoneNumber)
                            val waChat = Intent(Intent.ACTION_VIEW).apply {
                                data = Uri.parse("https://api.whatsapp.com/send?phone=$formatted&text=${Uri.encode(finalMessage)}")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                setPackage("com.whatsapp")
                            }
                            AutoSendManager.isAutoSendPending = true
                            startActivity(waChat)
                        } else {
                            speakWithPersonality("$contactName ka number nahi mila.", "sad")
                        }
                    } catch (e: Exception) {
                        speakWithPersonality("WhatsApp kholne mein error aayi.", "sad")
                    }
                } else {
                    showOverlay("💬 WhatsApp: $contactName")
                    speakWithPersonality("Ji $userName! $contactName ka WhatsApp chat khul raha hai.", "friendly")
                    try {
                        val phoneNumber = ContactResolver.getPhoneNumber(this, contactName)
                        if (phoneNumber != null) {
                            val formatted = formatPhone(phoneNumber)
                            val waChat = Intent(Intent.ACTION_VIEW).apply {
                                data = Uri.parse("https://api.whatsapp.com/send?phone=$formatted")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                setPackage("com.whatsapp")
                            }
                            startActivity(waChat)
                        } else {
                            speakWithPersonality("$contactName ka number nahi mila.", "sad")
                        }
                    } catch (e: Exception) {}
                }

                Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                return
            }
        }

        // 2. Normal Call
        if (text.containsAny("call", "phone", "dial", "कॉल", "फोन") && !text.containsAny("whatsapp", "व्हाट्सएप", "message", "msg", "sms", "मैसेज")) {
            if (!text.containsAny("youtube", "spotify", "song", "gaane", "music", "बजाओ", "लगा")) {
                val contactName = extractContactName(text)
                if (contactName.isNotBlank()) {
                    showOverlay("📞 Normal Call: $contactName")
                    speakWithPersonality("Ji $userName! $contactName ko normal call laga raha hu.", "friendly")

                    try {
                        val phoneNumber = ContactResolver.getPhoneNumber(this, contactName)
                        if (phoneNumber != null) {
                            val normalCall = Intent(Intent.ACTION_CALL).apply {
                                data = Uri.parse("tel:$phoneNumber")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(normalCall)
                        } else {
                            speakWithPersonality("$contactName ka number nahi mila.", "friendly")
                        }
                    } catch (e: Exception) {
                        speakWithPersonality("Contact dhundne mein problem aayi.", "friendly")
                    }
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                    return
                }
            }
        }

        // 3. PDF
        if (text.containsAny("pdf", "file", "document", "पीडीएफ", "फाइल")) {
            if (text.containsAny("open", "kholo", "dikhao", "show", "खोलो", "दिखाओ")) {
                openPdfFromSpeech(text)
                return
            }
            if (text.containsAny("send", "bhejo", "share", "sign", "भेजो")) {
                sendPdfViaWhatsApp(text)
                return
            }
        }

        // 4. Music (Spotify & YouTube)
        if (text.containsAny("song", "gaane", "bajao", "play", "music", "laga", "लगा", "बजाओ", "गाने", "45", "spotify")) {
            val songName = text.lowercase()
                .replace("youtube", "")
                .replace("spotify", "")
                .replace("45", "")
                .replace("vayu", "")
                .replace("song", "")
                .replace("gaane", "")
                .replace("bajao", "")
                .replace("play", "")
                .replace("music", "")
                .replace("laga", "")
                .replace("लगा", "")
                .replace("बजाओ", "")
                .replace("गाने", "")
                .replace("per", "")
                .replace("pe", "")
                .replace("main", "")
                .trim()
                .replace(Regex("\\s+"), " ")

            if (text.containsAny("spotify", "45")) {
                showOverlay("🎵 Spotify: $songName")
                speakWithPersonality("Ji $userName! Spotify pe $songName laga raha hu.", "happy")
                openSpotify(this, songName)
            } else {
                showOverlay("🎵 YouTube: $songName")
                speakWithPersonality("Ji $userName! YouTube pe $songName laga raha hu.", "happy")
                openYouTube(this, songName)
            }
            Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
            return
        }

        // 5. Apps
        if (text.containsAny("open", "kholo", "start", "खोलो")) {
            var appFound = false
            for ((appName, packageName) in allInstalledApps) {
                if (text.contains(appName)) {
                    showOverlay("$appName open kar raha hu...")
                    speakWithPersonality("Ji $userName! $appName open kar raha hu.", "friendly")
                    try {
                        packageManager.getLaunchIntentForPackage(packageName)?.let {
                            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            startActivity(it)
                        }
                    } catch (e: Exception) {}
                    appFound = true
                    Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 2000)
                    return
                }
            }
            if(!appFound) {
                speakWithPersonality("Sir, ye app nahi mili.", "sad")
                Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 2000)
                return
            }
        }

        // 6. Groq AI (FIREWALL: Sirf tab chalega jab local commands match na hon)
        val query = text.replace("vayu", "").replace("bhaiyu", "").trim()

        if (query.length >= 5) {
            showOverlay("Sawal: $query\nVayu soch raha hai... 🧠")
            try {
                // Yahan Cloud AI ko call tabhi jayega jab upar ke kisi block ne 'return' na kiya ho
                processUserSpeech(query)
            } catch (e: Exception) {
                Log.e("VayuService", "Groq AI call failed: ${e.message}")
                speakWithPersonality("Sir, abhi samajh nahi pa raha.", "sad")
                Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
            }
            return
        }

        speakWithPersonality("$userName, maine thoda confuse ho gaya. Kripya dobara boliye.", "witty")
        Handler(Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
    }

    // File: VayuBackgroundService.kt
    private fun processUserSpeech(query: String) {
        serviceScope.launch {
            try {
                // 1. LOCAL DIMAAG (SmolLM2): 2-second mein check karega ki user chahta kya hai
                val jsonResponse = com.example.vayuai.VayuBrain.generateResponse(query)
                Log.d("VayuAI_Router", "🎯 Traffic Police Decision: $jsonResponse")

                // Anti-Crash JSON Parser
                val cleanJson = jsonResponse.replace(Regex("^[^{]*"), "").replace(Regex("[^}]*$"), "")
                val jsonObject = org.json.JSONObject(cleanJson)
                val type = jsonObject.optString("type", "unknown")

                // 🔀 DECISION TIME
                if (type == "action") {
                    // 🔥 RASTA 1: OFFLINE MULTI-TASKING MODE
                    val intentsArray = jsonObject.optJSONArray("intents")

                    if (intentsArray != null && intentsArray.length() > 0) {
                        val intentsList = mutableListOf<String>()
                        for (i in 0 until intentsArray.length()) {
                            intentsList.add(intentsArray.getString(i))
                        }

                        withContext(Dispatchers.Main) {
                            speakWithPersonality("Ji sir, saare kaam ek sath karta hoon.", "witty", java.util.UUID.randomUUID().toString())

                            // 1. Show overlay
                            overlayManager.show(R.layout.vayu_overlay_layout)

                            // 2. Map intents to tasks
                            val tasks = intentsList.map { mapIntentToTask(it, query) }

                            // 3. Bind overlay to executor completion
                            overlayManager.bindToExecutor(taskExecutor)

                            // 4. Enqueue and execute
                            taskExecutor.enqueue(tasks)
                        }
                    }
                }
                else if (type == "question") {
                    // ... (Tera Online Cloud API / Groq wala code yahan as it is rahega) ...
                    // 🌐 RASTA 2: ONLINE CLOUD API MODE (Sirf gyaan ke liye)
                    val sharedPrefs = getSharedPreferences("VayuPrefs", Context.MODE_PRIVATE)
                    val apiKey = sharedPrefs.getString("API_KEY", "")?.trim() ?: ""

                    if (apiKey.isNullOrEmpty()) {
                        // Agar chaabi (key) nahi hai toh pyar se bol do
                        withContext(Dispatchers.Main) {
                            speakWithPersonality("Sir, is sawal ke liye mujhe internet chahiye. Kripya Dashboard mein API key daal dijiye.", "witty", java.util.UUID.randomUUID().toString())
                        }
                    } else {
                        // Agar chaabi hai, toh cloud ko bhej do
                        withContext(Dispatchers.Main) {
                            // speakWithPersonality("Soch raha hoon...", "witty", java.util.UUID.randomUUID().toString())
                            Log.d("VayuAI_Online", "Calling Cloud API with Key...")
                        }

                        // 🔥 NAYA: Cloud API call trigger
                        fetchAnswerFromCloud(query, apiKey)
                    }
                }
                else {
                    // Agar model confuse ho jaye
                    withContext(Dispatchers.Main) {
                        speakWithPersonality("Sir, kripya dobara boliye.", "witty", java.util.UUID.randomUUID().toString())
                    }
                }

            } catch (e: Exception) {
                Log.e("VayuAI_Error", "❌ Router Error: ${e.message}")
                withContext(Dispatchers.Main) {
                    speakWithPersonality("Sir, processing mein kuch error aa gaya.", "witty", java.util.UUID.randomUUID().toString())
                }
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale("hi", "IN")
            tts.setSpeechRate(0.85f)

            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId == aiResponseUtteranceId) {
                        Handler(Looper.getMainLooper()).postDelayed({
                            askFollowUp()
                        }, 500)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                }
            })
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(
                NotificationChannel(channelId, "Vayu Service", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    private fun getNotification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, channelId) else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder.setContentTitle("Vayu AI (Active)").setContentText(text).setSmallIcon(android.R.drawable.ic_btn_speak_now).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null

    // ============================================================
    // 🔒 VOICE LOCK HELPER FUNCTIONS (MATH AUR MEMORY)
    // ============================================================
    private fun cosineSimilarity(vectorA: FloatArray, vectorB: FloatArray): Float {
        var dotProduct = 0.0f
        var normA = 0.0f
        var normB = 0.0f
        for (i in vectorA.indices) {
            dotProduct += vectorA[i] * vectorB[i]
            normA += vectorA[i] * vectorA[i]
            normB += vectorB[i] * vectorB[i]
        }
        return if (normA == 0.0f || normB == 0.0f) 0.0f else (dotProduct / (Math.sqrt(normA.toDouble()) * Math.sqrt(normB.toDouble()))).toFloat()
    }

    private fun saveVoicePrint(vector: FloatArray) {
        // 1. SharedPreferences file kholo (Same naam se jo getSavedVoicePrint mein hai)
        val prefs = getSharedPreferences("VayuVoiceLock", Context.MODE_PRIVATE)
        val editor = prefs.edit()

        // 2. FloatArray ko comma-separated String mein badlo (e.g., "0.12,-0.45,0.89...")
        val vectorString = vector.joinToString(",")

        // 3. String ko same key "lucky_voice_vector" ke andar save karo
        editor.putString("lucky_voice_vector", vectorString)

        // 4. Sabse Zaroori: Save apply karo! (Iske bina save nahi hota)
        editor.apply()

        android.util.Log.d("VayuVoiceLock", "✅ Voice Print Local Memory mein SAVE ho gaya! Size: ${vector.size}")
    }

    private fun getSavedVoicePrint(): FloatArray? {
        val prefs = getSharedPreferences("VayuVoiceLock", Context.MODE_PRIVATE)
        val vectorString = prefs.getString("lucky_voice_vector", null) ?: return null
        return vectorString.split(",").map { it.toFloat() }.toFloatArray()
    }

    // Dashboard UI ke button se is function ko call karna
    fun startVoiceEnrollment() {
        showOverlay("Recording Mode... Kripya boliye: 'Hello Vayu'")

        // 🔥 FIX 1: Vayu ab khud 'Hello Vayu' nahi bolega!
        speak("Sir, voice lock set karne ke liye, ab apni aawaz dijiye.")

        isEnrollmentMode = false

        // Timer ko 4 second kar diya taaki Vosk purani aawaz bhool jaye
        Handler(Looper.getMainLooper()).postDelayed({
            isEnrollmentMode = true
            Log.d("VayuDebug", "Vayu chup. Ab user asli aawaz dega!")
        }, 4000)
    }
    override fun onDestroy() {
        wakeLock?.let { if (it.isHeld) it.release() }
        try { unregisterReceiver(notificationReceiver) } catch (e: Exception) {}
        try { unregisterReceiver(screenReceiver) } catch (e: Exception) {}
        try { unregisterReceiver(batteryReceiver) } catch (e: Exception) {}
      //  try { unregisterReceiver(timeReceiver) } catch (e: Exception) {}
        try { unregisterReceiver(callReceiver) } catch (e: Exception) {}
        try { unregisterReceiver(reminderSpeechReceiver) } catch (e: Exception) {}
        try { unregisterReceiver(modeChangeReceiver) } catch (e: Exception) {}
        try { unregisterReceiver(forceListenReceiver) } catch (e: Exception) {}
        try { callStateManager.stopListening() } catch (e: Exception) {}
        callCommandHandler.cleanup()
        try { ringtone?.stop() } catch (e: Exception) {}
        isListening = false
        speechRecognizer.destroy()
        stopVosk()
        if (::tts.isInitialized) tts.shutdown()

        // --- CLEANUP NEW ARCHITECTURE ---
        if (::overlayManager.isInitialized) overlayManager.destroy()
        if (::taskExecutor.isInitialized) taskExecutor.shutdown()

        hideOverlay()

        serviceJob.cancel()
        super.onDestroy()
    }
    fun parseAndSetHinglishReminder(command: String): Boolean {
        var lowerCommand = command.lowercase().trim()

        // Numbers convert karo
        lowerCommand = lowerCommand
            .replace("ek", "1").replace("one", "1")
            .replace("do", "2").replace("two", "2")
            .replace("teen", "3").replace("three", "3")
            .replace("char", "4").replace("four", "4")
            .replace("panch", "5").replace("five", "5")
            .replace("das", "10").replace("ten", "10")

        // 🔥 NAYA FIX: Har tarah ke "Yaad" aur "Reminder" words ko pakdega
        val isReminderIntent = lowerCommand.contains("reminder") ||
                lowerCommand.contains("yaad dila") ||
                lowerCommand.contains("yad dila") ||
                lowerCommand.contains("bad me") ||
                lowerCommand.contains("baad mein")

        if (isReminderIntent) {
            val timePattern = "(\\d+)\\s*(minute|min|minutes|ghante|ghanta|hour|hours)".toRegex()
            val matchResult = timePattern.find(lowerCommand)

            if (matchResult != null) {
                val timeValue = matchResult.groupValues[1].toLong()
                val timeUnit = matchResult.groupValues[2]

                var delayInMillis = 0L
                if (timeUnit.contains("min")) delayInMillis = timeValue * 60 * 1000
                else if (timeUnit.contains("ghante") || timeUnit.contains("ghanta") || timeUnit.contains("hour")) {
                    delayInMillis = timeValue * 60 * 60 * 1000
                }

                val triggerTimeInMillis = System.currentTimeMillis() + delayInMillis

                var cleanTitle = lowerCommand
                    .replace("vayu", "").replace(matchResult.value, "")
                    .replace("baad mein", "").replace("bad me", "")
                    .replace("yaad dila dena", "").replace("yaad dilana", "")
                    .replace("yad dila", "").replace("yaad dila", "")
                    .replace("reminder dena", "").replace("reminder do", "")
                    .replace("mujhe", "").replace("hai", "").replace("ko", "").trim()

                if (cleanTitle.isEmpty()) cleanTitle = "Important Task"

                // Alarm set karo
                scheduleVayuTask(this, triggerTimeInMillis, cleanTitle)
                speak("Ji, main aapko $timeValue $timeUnit baad '$cleanTitle' ke liye yaad dila doonga.")
                Log.d("VayuReminder", "Reminder set for: $cleanTitle at $triggerTimeInMillis")

                return true // 👈 Yahan se TRUE jayega matlab Reminder Set Ho Gaya!
            } else {
                speak("Sir, aapne time nahi bataya. Kripya bataiye kitne minute ya ghante baad yaad dilau?")
                return true // 👈 Yahan bhi TRUE jayega taaki API gyaan na de.
            }
        }

        return false // 👈 Agar reminder ka word nahi tha, tabhi FALSE jayega.
    }

    fun scheduleVayuTask(context: android.content.Context, triggerTimeInMillis: Long, taskTitle: String) {
        val alarmManager = context.getSystemService(android.content.Context.ALARM_SERVICE) as android.app.AlarmManager
        val intent = android.content.Intent(context, VayuAlarmReceiver::class.java)

        // 🔥 NAYA: Task ka naam receiver ko bhej rahe hain
        intent.putExtra("TASK_TITLE", taskTitle)

        // 🔥 NAYA: System.currentTimeMillis().toInt() lagaya taaki ek saath 10 reminder bhi set ho sakein!
        val pendingIntent = android.app.PendingIntent.getBroadcast(
            context, System.currentTimeMillis().toInt(), intent,
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
        )

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
            if (alarmManager.canScheduleExactAlarms()) {
                alarmManager.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, triggerTimeInMillis, pendingIntent)
            } else {
                alarmManager.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, triggerTimeInMillis, pendingIntent)
            }
        } else {
            alarmManager.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, triggerTimeInMillis, pendingIntent)
        }
    }

    private fun copyAssetsToFiles(context: Context) {
        val assetManager = context.assets
        val targetDir = java.io.File(filesDir, "model-hi/spk_model")
        if (!targetDir.exists()) {
            targetDir.mkdirs()
            // Assets se saari files copy karo
            assetManager.list("model-hi/spk_model")?.forEach { fileName ->
                val inputStream = assetManager.open("model-hi/spk_model/$fileName")
                val outputFile = java.io.File(targetDir, fileName)
                inputStream.use { input ->
                    outputFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            }
        }
    }

    // 🔥 THE CLOUD API FUNCTION (Groq)
    private suspend fun fetchAnswerFromCloud(query: String, apiKey: String) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val client = okhttp3.OkHttpClient()
                val jsonMediaType = "application/json; charset=utf-8".toMediaType()

                // Groq API ka Prompt Setup (Vayu ki Personality)
                val jsonBody = """
                    {
                     "model": "llama-3.1-8b-instant",
                        "messages": [
                            {"role": "system", "content": "You are Vayu, a helpful, witty, and extremely fast AI voice assistant created by Lucky. Give very short, direct answers in Hindi or Hinglish. Never write code unless asked."},
                            {"role": "user", "content": "$query"}
                        ],
                        "max_tokens": 150
                    }
                """.trimIndent()

                val requestBody = jsonBody.toRequestBody(jsonMediaType)
                val request = okhttp3.Request.Builder()
                    .url("https://api.groq.com/openai/v1/chat/completions")
                    .addHeader("Authorization", "Bearer $apiKey") // User ki daali hui key yahan use hogi
                    .post(requestBody)
                    .build()

                val response = client.newCall(request).execute()
                val responseBody = response.body?.string()

                if (response.isSuccessful && responseBody != null) {
                    // Response se answer nikalna
                    val jsonObject = org.json.JSONObject(responseBody)
                    val choices = jsonObject.getJSONArray("choices")
                    val answer = choices.getJSONObject(0).getJSONObject("message").getString("content")

                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        Log.d("VayuAI_Online", "☁️ Cloud Answer: $answer")
                        // Vayu aawaz mein jawab dega
                        aiResponseUtteranceId = java.util.UUID.randomUUID().toString()
                        speakWithPersonality(answer, "neutral", aiResponseUtteranceId)
                    }
                } else {
                    // 🔥 ERROR AAYA TOH KYA KARNA HAI (Freeze Fix)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        // Exact error logcat mein print hoga taaki apun ko sachai pata chale
                        Log.e("VayuAI_Online", "❌ Groq ne reject kiya! Code: ${response.code}, Body: $responseBody")
                        speakWithPersonality("Sir, lagta hai API key galat hai ya limit cross ho gayi hai.", "sad", java.util.UUID.randomUUID().toString())
                        
                        // 🔥 Yahan UI hatane aur Mic on karne wala code
                        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                    }
                }
            } catch (e: Exception) {
                // 🔥 INTERNET NAHI HAI TOH (Freeze Fix)
                Log.e("VayuAI_Online", "❌ API Error: ${e.message}")
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    speakWithPersonality("Sir, internet connection mein kuch problem hai.", "sad", java.util.UUID.randomUUID().toString())
                    
                    // 🔥 Mic wapas ON karne wala code
                    android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ askFollowUp() }, 3000)
                }
            }
        }
    }

    // 🔥 THE ACTION EXECUTOR (Vayu ke Haath-Pair)
    private fun executeAction(intentString: String) {
        when (intentString) {
            "wifi_on" -> {
                Log.d("VayuAction", "📶 WiFi chalu kar raha hoon...")
                // Note: Android 10+ mein direct WiFi on karna mushkil hai,
                // isliye hum user ko WiFi settings panel dikha sakte hain.
                val panelIntent = android.content.Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)
                panelIntent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                startActivity(panelIntent)
            }

            "open_youtube" -> {
                Log.d("VayuAction", "▶️ YouTube khol raha hoon...")
                val ytIntent = packageManager.getLaunchIntentForPackage("com.google.android.youtube")
                if (ytIntent != null) {
                    ytIntent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    startActivity(ytIntent)
                } else {
                    // Agar YouTube install nahi hai toh browser mein kholo
                    val webIntent = android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com"))
                    webIntent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    startActivity(webIntent)
                }
            }

            "msg_shivam_hello" -> {
                Log.d("VayuAction", "💬 Shivam ko message bhej raha hoon...")
                // Yahan tera wo Accessibility Service wala AutoSendManager call hoga
                // jo Shivam ka chat khol kar usme "Hello" type karke send dabayega.
            }

            else -> {
                Log.d("VayuAction", "⚠️ Ye action abhi code nahi kiya: $intentString")
            }
        }
    }

    // --- NEW TASK MAPPING ---
    private fun mapIntentToTask(intentId: String, transcript: String): VayuTask {
        return when (intentId) {
            "wifi_on" -> VayuTask.SystemTask(action = {
                toggleWifi(true)
            })

            "open_youtube" -> VayuTask.ActivityTask(
                intentBuilder = {
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://youtube.com"))
                },
                minimumDelayMs = 1500L // YouTube needs more time
            )

            "msg_shivam_hello" -> VayuTask.AccessibilityTask(
                command = AccessibilityCommand(
                    type = AccessibilityCommand.CommandType.SEND_WHATSAPP,
                    contactName = "Shivam",
                    message = "Hello",
                    originalTranscript = transcript
                )
            )

            else -> VayuTask.SystemTask(action = {
                // Fallback to legacy executeAction for non-refactored intents
                withContext(Dispatchers.Main) {
                    executeAction(intentId)
                }
                Result.success(Unit)
            })
        }
    }

    private suspend fun toggleWifi(enable: Boolean): Result<Unit> {
        return try {
            // Modern Android: open panel instead of direct toggle
            val intent = Intent(Settings.ACTION_WIFI_SETTINGS).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(intent)
            delay(800)
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
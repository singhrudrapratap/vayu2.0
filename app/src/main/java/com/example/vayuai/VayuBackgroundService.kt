package com.example.vayuai

import android.R
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.ContactsContract
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Toast
import java.util.Locale

class VayuBackgroundService : Service(), TextToSpeech.OnInitListener {

    private lateinit var speechRecognizer: SpeechRecognizer
    private lateinit var tts: TextToSpeech
    private lateinit var audioManager: AudioManager
    private val CHANNEL_ID = "VayuServiceChannel"

    private var isListening = false
    private var isWaitingForCommand = false
    private var allInstalledApps = mutableMapOf<String, String>()

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        startForeground(1, getNotification("Vayu is silently waiting..."))

        loadAllApps()
        initializeSpeechRecognizer()
        startListeningSilent()
    }

    private fun initializeSpeechRecognizer() {
        speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
        speechRecognizer.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}

            override fun onError(error: Int) {
                isListening = false
                Handler(Looper.getMainLooper()).postDelayed({ startListeningSilent() }, 1000)
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!matches.isNullOrEmpty()) {
                    val spokenText = matches[0].lowercase(Locale.ENGLISH)
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(applicationContext, "Heard: $spokenText", Toast.LENGTH_SHORT).show()
                    }
                    handleSpeech(spokenText)
                }
                Handler(Looper.getMainLooper()).postDelayed({ startListeningSilent() }, 1000)
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

    // ULTRA MUTE SYSTEM FOR BEEP (Google Mic Hack)
    private fun startListeningSilent() {
        if (!isListening) {
            audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_MUTE, 0)
            audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_MUTE, 0)
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0)

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            speechRecognizer.startListening(intent)
            isListening = true

            Handler(Looper.getMainLooper()).postDelayed({
                audioManager.adjustStreamVolume(AudioManager.STREAM_SYSTEM, AudioManager.ADJUST_UNMUTE, 0)
                audioManager.adjustStreamVolume(AudioManager.STREAM_NOTIFICATION, AudioManager.ADJUST_UNMUTE, 0)
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0)
            }, 800)
        }
    }

    private fun handleSpeech(text: String) {
        val isWakeWordSaid = text.contains("vayu") || text.contains("bhaiyu")

        if (isWakeWordSaid || isWaitingForCommand) {

            if (text.contains("youtube") && (text.contains("laga") || text.contains("play") || text.contains("gaana") || text.contains("song"))) {
                val query = text.replace("youtube", "").replace("par", "").replace("jakar", "").replace("laga", "").replace("play", "").replace("karo", "").replace("vayu", "").trim()
                speak("Ji sir, YouTube par $query chala raha hu.")
                isWaitingForCommand = false
                playOnYouTube(query)
                return
            }

            if (text.contains("spotify") && (text.contains("laga") || text.contains("play") || text.contains("gaana") || text.contains("song"))) {
                val query = text.replace("spotify", "").replace("par", "").replace("jakar", "").replace("laga", "").replace("play", "").replace("karo", "").replace("vayu", "").trim()
                speak("Ji sir, Spotify par $query play kar raha hu.")
                isWaitingForCommand = false
                playOnSpotify(query)
                return
            }

            if (text.contains("call") && text.contains("whatsapp")) {
                val name = text.replace("whatsapp", "").replace("par", "").replace("ko", "").replace("call", "").replace("laga", "").replace("karo", "").replace("vayu", "").trim()
                isWaitingForCommand = false
                makeWhatsAppCall(name)
                return
            }

            if (text.contains("call") || text.contains("phone")) {
                val name = text.replace("ko", "").replace("call", "").replace("laga", "").replace("karo", "").replace("vayu", "").replace("phone", "").trim()
                isWaitingForCommand = false
                makeNormalCall(name)
                return
            }

            if (text.contains("open") || text.contains("kholo")) {
                isWaitingForCommand = false
                if (text.contains("whatsapp")) { openApp("com.whatsapp", "WhatsApp"); return }
                if (text.contains("youtube")) { openApp("com.google.android.youtube", "YouTube"); return }
                if (text.contains("instagram")) { openApp("com.instagram.android", "Instagram"); return }

                for ((appName, packageName) in allInstalledApps) {
                    if (text.contains(appName)) {
                        openApp(packageName, appName)
                        return
                    }
                }
                speak("Sir, ye app nahi mili.")
                return
            }

            if (text.contains("message") || text.contains("whatsapp")) {
                isWaitingForCommand = false
                searchContactAndSend(text)
                return
            }

            if (isWakeWordSaid && text.length < 15) {
                speak("Ji sir")
                isWaitingForCommand = true
            }
        }
    }

    private fun playOnYouTube(query: String) {
        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/results?search_query=$query")
        )
        intent.setPackage("com.google.android.youtube")
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(intent) } catch (e: Exception) { speak("Sir, YouTube install nahi hai.") }
    }

    private fun playOnSpotify(query: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:$query"))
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
        } catch (e: Exception) {
            speak("Sir, app kholne ki permission nahi hai.")
        }
    }

    @SuppressLint("Range")
    private fun makeNormalCall(contactName: String) {
        var phoneNumber: String? = null
        var exactName: String? = null
        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        val cursor = contentResolver.query(uri, projection, null, null, null)
        cursor?.use {
            while (it.moveToNext()) {
                val name = it.getString(it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)).lowercase(
                    Locale.ENGLISH)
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
            intent.data = Uri.parse("tel:$phoneNumber")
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
            ContactsContract.Data.MIMETYPE + " = ?",
            arrayOf("vnd.android.cursor.item/vnd.com.whatsapp.voip.call"), null
        )
        cursor?.use {
            while (it.moveToNext()) {
                val name = it.getString(it.getColumnIndex(ContactsContract.Data.DISPLAY_NAME)).lowercase(
                    Locale.ENGLISH)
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
            intent.setDataAndType(Uri.parse("content://com.android.contacts/data/$foundId"), "vnd.android.cursor.item/vnd.com.whatsapp.voip.call")
            intent.setPackage("com.whatsapp")
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent) } catch (e: Exception) {}
        } else {
            speak("Sir, WhatsApp par is naam ka contact nahi mila.")
        }
    }

    @SuppressLint("Range")
    private fun searchContactAndSend(spokenText: String) {
        var phoneNumber: String? = null
        var matchedName: String? = null
        var extractedMessage = "Aapse baat karna chahte hain."

        val sharedPrefs = getSharedPreferences("VayuPrefs", MODE_PRIVATE)
        val senderName = sharedPrefs.getString("user_name", "Laki") ?: "Laki"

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

        val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val projection = arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER)
        val cursor = contentResolver.query(uri, projection, null, null, null)

        cursor?.use {
            while (it.moveToNext()) {
                val fullName = it.getString(it.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)).lowercase(
                    Locale.ENGLISH)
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
            sharedPrefs.edit().putBoolean("vayu_sending_msg", true).apply()

            var finalNumber = phoneNumber!!.replace("\\s".toRegex(), "").replace("-", "").replace("+", "")
            if (finalNumber.length == 10) finalNumber = "91$finalNumber"

            sendWhatsApp(finalNumber, finalMessageToSend)
        } else {
            speak("Sir, mujhe aapke contacts mein aisi koi detail nahi mili.")
        }
    }

    private fun sendWhatsApp(number: String, message: String) {
        val intent = Intent(Intent.ACTION_VIEW)
        intent.data = Uri.parse("https://api.whatsapp.com/send?phone=$number&text=$message")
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
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Vayu Service",
                NotificationManager.IMPORTANCE_DEFAULT
            )
            // Yahan se "Context." hata diya aur null safety ke liye "?" laga diya
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    private fun getNotification(text: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else { Notification.Builder(this) }
        return builder.setContentTitle("Vayu AI (Active)").setContentText(text).setSmallIcon(R.drawable.ic_btn_speak_now).build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() {
        isListening = false
        speechRecognizer.destroy()
        if (::tts.isInitialized) tts.shutdown()
        super.onDestroy()
    }
}
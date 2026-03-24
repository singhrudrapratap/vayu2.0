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
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class VayuBackgroundService : Service(), TextToSpeech.OnInitListener {

    private lateinit var speechRecognizer: SpeechRecognizer
    private lateinit var tts: TextToSpeech
    private lateinit var audioManager: AudioManager
    private val CHANNEL_ID = "VayuServiceChannel"

    private var isListening = false
    private var isWaitingForCommand = false
    private var allInstalledApps = mutableMapOf<String, String>()

    // --- Overlay UI Variables ---
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var overlayTextView: TextView? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(this, this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        createNotificationChannel()
        startForeground(1, getNotification("Vayu is silently waiting..."))

        setupOverlayUI()
        loadAllApps()
        initializeSpeechRecognizer()
        startListeningSilent()
    }

    // --- OVERLAY UI SETUP ---
    private fun setupOverlayUI() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        layoutParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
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
        shape.setColor(Color.parseColor("#1C1C1E"))
        shape.setStroke(6, Color.parseColor("#4285F4"))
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
        Handler(Looper.getMainLooper()).post {
            overlayTextView?.text = text
        }
    }

    private fun hideOverlay() {
        Handler(Looper.getMainLooper()).post {
            if (overlayView?.parent != null) {
                windowManager?.removeView(overlayView)
            }
        }
    }
    // -------------------------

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
                    handleSpeech(spokenText)
                }
                Handler(Looper.getMainLooper()).postDelayed({ startListeningSilent() }, 1000)
            }
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
    }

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

            if (isWakeWordSaid && text.length < 15) {
                speak("Ji sir")
                isWaitingForCommand = true
                showOverlay("Vayu sun raha hai...")
                return
            }

            // --- NAYA FEATURE: FILE SEARCH, OPEN AUR SHARE ---
            if (text.contains("file") || text.contains("document") || text.contains("pdf") || text.contains("photo")) {

                // Vayu samjhega ki open karna hai ya send karna hai
                val isOpening = text.contains("open") || text.contains("khol") || text.contains("dikha")
                val isSending = text.contains("send") || text.contains("bhej") || text.contains("share")

                // Faltu words hata kar sirf main keyword nikalna
                var keyword = text.replace("vayu", "").replace("bhaiyu", "")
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
                    isWaitingForCommand = false
                    searchFileAndAction(keyword, action)
                    Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 4000)
                    return
                }
            }

            if (text.contains("youtube") && (text.contains("laga") || text.contains("play") || text.contains("gaana") || text.contains("song"))) {
                val query = text.replace("youtube", "").replace("par", "").replace("jakar", "").replace("laga", "").replace("play", "").replace("karo", "").replace("vayu", "").trim()
                showOverlay("YouTube par '$query' chala raha hu...")
                speak("Ji sir, YouTube par $query chala raha hu.")
                isWaitingForCommand = false
                playOnYouTube(query)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }

            if (text.contains("spotify") && (text.contains("laga") || text.contains("play") || text.contains("gaana") || text.contains("song"))) {
                val query = text.replace("spotify", "").replace("par", "").replace("jakar", "").replace("laga", "").replace("play", "").replace("karo", "").replace("vayu", "").trim()
                showOverlay("Spotify par '$query' play kar raha hu...")
                speak("Ji sir, Spotify par $query play kar raha hu.")
                isWaitingForCommand = false
                playOnSpotify(query)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }

            if (text.contains("call") && text.contains("whatsapp")) {
                val name = text.replace("whatsapp", "").replace("par", "").replace("ko", "").replace("call", "").replace("laga", "").replace("karo", "").replace("vayu", "").trim()
                showOverlay("WhatsApp call laga raha hu...")
                isWaitingForCommand = false
                makeWhatsAppCall(name)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }

            if (text.contains("call") || text.contains("phone")) {
                val name = text.replace("ko", "").replace("call", "").replace("laga", "").replace("karo", "").replace("vayu", "").replace("phone", "").trim()
                showOverlay("Call laga raha hu...")
                isWaitingForCommand = false
                makeNormalCall(name)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }

            if (text.contains("open") || text.contains("kholo")) {
                isWaitingForCommand = false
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
                isWaitingForCommand = false
                showOverlay("Message bhej raha hu...")
                searchContactAndSend(text)
                Handler(Looper.getMainLooper()).postDelayed({ hideOverlay() }, 3000)
                return
            }

            if (isWakeWordSaid && text.length >= 15 && !text.contains("message") && !text.contains("call") && !text.contains("file") && !text.contains("document") && !text.contains("pdf")) {
                val query = text.replace("vayu", "").replace("bhaiyu", "").trim()
                if (query.isNotEmpty()) {
                    isWaitingForCommand = false
                    showOverlay("Sawal: $query\nVayu soch raha hai...")
                    speak("Ek second sir...")
                    callNvidiaAi(query)
                    return
                }
            }
        }
    }

    // --- NAYA LOGIC: FILE DHOONDHNA, OPEN YA SHARE KARNA ---
    @SuppressLint("Range")
    private fun searchFileAndAction(keyword: String, action: String) {
        Thread {
            var fileUri: Uri? = null
            var exactFileName = ""
            var mimeType = "*/*"

            // Naye Android (10+) mein Downloads folder properly access karne ke liye
            val urisToSearch = listOf(
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) MediaStore.Downloads.EXTERNAL_CONTENT_URI else null,
                MediaStore.Files.getContentUri("external")
            ).filterNotNull()

            for (searchUri in urisToSearch) {
                if (fileUri != null) break

                val projection = arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.Files.FileColumns.DISPLAY_NAME, MediaStore.Files.FileColumns.MIME_TYPE)
                val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?"
                // Keyword match karega, chahe aage peeche kuch bhi ho (%RRB%)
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
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }

            Handler(Looper.getMainLooper()).post {
                if (fileUri != null) {
                    if (action == "open") {
                        speak("Ji sir, $exactFileName open kar raha hu.")
                        updateOverlayText("Open kar raha hu: $exactFileName")

                        val openIntent = Intent(Intent.ACTION_VIEW)
                        openIntent.setDataAndType(fileUri, mimeType)
                        openIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

                        try {
                            startActivity(openIntent)
                        } catch (e: Exception) {
                            speak("Sir, is file ko open karne wali koi app nahi mili.")
                        }
                    } else { // Share karna
                        speak("Ji sir, $exactFileName mil gayi. Share kar raha hu.")
                        updateOverlayText("Share kar raha hu: $exactFileName")

                        val shareIntent = Intent(Intent.ACTION_SEND)
                        shareIntent.type = mimeType
                        shareIntent.putExtra(Intent.EXTRA_STREAM, fileUri)
                        shareIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)

                        val chooser = Intent.createChooser(shareIntent, "File share karein").apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        try {
                            startActivity(chooser)
                        } catch (e: Exception) {
                            speak("Sir, share karne mein problem aayi.")
                        }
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

                val responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    val inputStream = connection.inputStream
                    val responseString = inputStream.bufferedReader().use { it.readText() }
                    inputStream.close()

                    val jsonResponse = JSONObject(responseString)
                    val choices = jsonResponse.getJSONArray("choices")
                    if (choices.length() > 0) {
                        val message = choices.getJSONObject(0).getJSONObject("message")
                        var replyText = message.getString("content")
                        replyText = replyText.replace("*", "").replace("#", "")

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
        hideOverlay()
        super.onDestroy()
    }
}
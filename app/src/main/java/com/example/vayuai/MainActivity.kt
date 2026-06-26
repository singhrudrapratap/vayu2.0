package com.example.vayuai

import com.example.vayuai.BuildConfig
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

// 🔥 NAYE IMPORTS VAYU KE DIMAAG KE LIYE
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.example.vayuai.VayuBrain  // ✅ ".ai" hatao
class MainActivity : AppCompatActivity() {

    // --- CALL PERMISSIONS ARRAY ---
    private val callPermissions = arrayOf(
        Manifest.permission.READ_PHONE_STATE,
        Manifest.permission.READ_CONTACTS,
        Manifest.permission.CALL_PHONE,
        Manifest.permission.ANSWER_PHONE_CALLS
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // ==========================================
        // 🧠 VAYU KA DIMAAG LOAD KARNA
        // ==========================================
        lifecycleScope.launch {
            VayuBrain.loadBrain(this@MainActivity)
        }
        // ==========================================

        val switchVayu: Switch = findViewById(R.id.switchVayu)
        val switchNotification: Switch = findViewById(R.id.switchNotification)
        val btnPermissions: Button = findViewById(R.id.btnPermissions)
        val etUserName: EditText = findViewById(R.id.etUserName)
        val btnSaveName: Button = findViewById(R.id.btnSaveName)

        // 🔥 NAYA: Voice Lock Button ko UI se link kiya
        val btnVoiceLock: Button = findViewById(R.id.btnVoiceLock)

        val sharedPrefs = getSharedPreferences("VayuPrefs", MODE_PRIVATE)
        etUserName.setText(sharedPrefs.getString("user_name", "Lucky"))

        // 1. UI Elements ko link kiya
        val etApiKey = findViewById<EditText>(R.id.etApiKey)
        val btnSaveApiKey = findViewById<Button>(R.id.btnSaveApiKey)

        // 2. Phone ki memory (SharedPreferences) se purani key load karo
        val savedKey = sharedPrefs.getString("API_KEY", "")
        if (!savedKey.isNullOrEmpty()) {
            etApiKey.setText(savedKey) // Agar key pehle se save hai toh box mein dikha do
        }

        // 3. Save Button par click karne ka jadoo
        btnSaveApiKey.setOnClickListener {
            val keyToSave = etApiKey.text.toString().trim()

            if (keyToSave.isNotEmpty()) {
                // Key ko VayuPrefs mein safe kar diya
                sharedPrefs.edit().putString("API_KEY", keyToSave).apply()
                Toast.makeText(this, "Vayu Online Mode Ready! 🚀", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "Bhai, API Key empty hai!", Toast.LENGTH_SHORT).show()
            }
        }

        // ==========================================
        // YAHAN TERA NAYA PERMISSION BLOCK ADD KIYA
        // ==========================================
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val permissionsToRequest = mutableListOf<String>()

            if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_CONTACTS)
            }

            if (permissionsToRequest.isNotEmpty()) {
                requestPermissions(permissionsToRequest.toTypedArray(), 100)
            }
        }

        // Baki call permissions bhi check kar lega
        checkCallPermissions()

        btnSaveName.setOnClickListener {
            val typedName = etUserName.text.toString().trim()
            if (typedName.isNotEmpty()) {
                sharedPrefs.edit().putString("user_name", typedName).apply()
                Toast.makeText(this, "Naam set ho gaya: $typedName", Toast.LENGTH_SHORT).show()
            }
        }

        switchVayu.isChecked = sharedPrefs.getBoolean("vayu_state", false)
        switchNotification.isChecked = sharedPrefs.getBoolean("read_messages", false)

        switchVayu.setOnCheckedChangeListener { _, isChecked ->
            sharedPrefs.edit().putBoolean("vayu_state", isChecked).apply()
            val serviceIntent = Intent(this, VayuBackgroundService::class.java)
            if (isChecked) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
                Toast.makeText(this, "Vayu ON", Toast.LENGTH_SHORT).show()
            } else {
                stopService(serviceIntent)
                Toast.makeText(this, "Vayu Stopped", Toast.LENGTH_SHORT).show()
            }
        }

        switchNotification.setOnCheckedChangeListener { _, isChecked ->
            sharedPrefs.edit().putBoolean("read_messages", isChecked).apply()
        }

        btnPermissions.setOnClickListener {
            // Permission Button pe click karne par Mic + Call + Storage dono ki permissions ek sath mangega
            val allPermissions = arrayOf(
                Manifest.permission.RECORD_AUDIO,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) + callPermissions

            ActivityCompat.requestPermissions(this, allPermissions, 101)

            // --- ANDROID 11+ DEEP FILE ACCESS LOGIC ---
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                if (!Environment.isExternalStorageManager()) {
                    try {
                        // Ye try karega ki direct tere app ki setting khule
                        val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                        intent.addCategory("android.intent.category.DEFAULT")
                        intent.data = Uri.parse(String.format("package:%s", applicationContext.packageName))
                        startActivity(intent)
                    } catch (e: Exception) {
                        // Agar fail hua toh general list khol dega
                        val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                        startActivity(intent)
                    }
                }
            }

            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        // 🔥 NAYA: Voice Lock Button ka Click Logic
        btnVoiceLock.setOnClickListener {
            // Vayu Background Service ko order bhej rahe hain ki aawaz record kar!
            val enrollIntent = Intent("VAYU_ENROLL_VOICE")
            enrollIntent.setPackage(packageName) // Service ko target karne ke liye
            sendBroadcast(enrollIntent)

            Toast.makeText(this, "Vayu Sun Raha Hai... Boliye: 'Hello Vayu'", Toast.LENGTH_LONG).show()
        }

        // (TESTING) API Key sahi se load hui ya nahi, yeh check karne ke liye:
        val myApiKey = BuildConfig.NVIDIA_API_KEY
        Log.d("VayuAI", "API Key mil gayi! Length: ${myApiKey.length}")
    }

    // --- PERMISSION CHECK FUNCTION ---
    private fun checkCallPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val missing = callPermissions.filter {
                checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED
            }
            if (missing.isNotEmpty()) {
                requestPermissions(missing.toTypedArray(), 102)
            }
        }
    }

    // YAHAN AAYEGA TERA NVIDIA KO CALL KARNE KA MAIN LOGIC
    private fun callNvidiaAi(userInputText: String) {
        val apiKey = BuildConfig.NVIDIA_API_KEY
        Toast.makeText(this, "Vayu soch raha hai...", Toast.LENGTH_SHORT).show()
        Log.d("VayuAI", "Sending data to NVIDIA...")
    }
}
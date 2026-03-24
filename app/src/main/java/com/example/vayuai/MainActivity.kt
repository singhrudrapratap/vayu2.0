package com.example.vayuai

import com.example.vayuai.BuildConfig
import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat

class MainActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val switchVayu: Switch = findViewById(R.id.switchVayu)
        val switchNotification: Switch = findViewById(R.id.switchNotification)
        val btnPermissions: Button = findViewById(R.id.btnPermissions)
        val etUserName: EditText = findViewById(R.id.etUserName)
        val btnSaveName: Button = findViewById(R.id.btnSaveName)

        val sharedPrefs = getSharedPreferences("VayuPrefs", MODE_PRIVATE)
        etUserName.setText(sharedPrefs.getString("user_name", "Laki"))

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
            ActivityCompat.requestPermissions(this, arrayOf(
                Manifest.permission.RECORD_AUDIO, Manifest.permission.CALL_PHONE, Manifest.permission.READ_CONTACTS
            ), 101)
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        // (TESTING) API Key sahi se load hui ya nahi, yeh check karne ke liye:
        val myApiKey = BuildConfig.NVIDIA_API_KEY
        Log.d("VayuAI", "API Key mil gayi! Length: ${myApiKey.length}")
    }

    // YAHAN AAYEGA TERA NVIDIA KO CALL KARNE KA MAIN LOGIC
    private fun callNvidiaAi(userInputText: String) {
        // Apni API key ko variable mein le liya
        val apiKey = BuildConfig.NVIDIA_API_KEY

        Toast.makeText(this, "Vayu soch raha hai...", Toast.LENGTH_SHORT).show()
        Log.d("VayuAI", "Sending data to NVIDIA...")

        // TODO: Yahan par hum aage chal kar 'OkHttp' ya 'Retrofit' ka use karke
        // NVIDIA ke server ko actual internet request bhejenge.
    }
}
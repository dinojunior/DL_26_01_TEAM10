package com.disaster.classifier

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var settings: SettingsManager
    private lateinit var etServerUrl: EditText
    private lateinit var switchLang: SwitchCompat
    private lateinit var tvPermissionStatus: TextView
    private lateinit var progressBar: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = SettingsManager(this)
        SettingsManager.applyLanguage(this, settings.lang)
        setContentView(R.layout.activity_settings)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 100)
        }

        setupViews()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
    }

    private fun setupViews() {
        etServerUrl = findViewById(R.id.etServerUrl)
        switchLang = findViewById(R.id.switchLang)
        tvPermissionStatus = findViewById(R.id.tvPermissionStatus)
        progressBar = findViewById(R.id.progressBar)

        findViewById<Button>(R.id.btnBack).setOnClickListener { finish() }

        etServerUrl.setText(settings.serverUrl)

        // 리스너 설정 전에 isChecked 초기화 (재귀 방지)
        switchLang.setOnCheckedChangeListener(null)
        switchLang.isChecked = settings.lang == "en"
        switchLang.setOnCheckedChangeListener { _, isChecked ->
            val lang = if (isChecked) "en" else "ko"
            settings.lang = lang
            SettingsManager.applyLanguage(this, lang)
            recreate()
        }

        findViewById<Button>(R.id.btnSaveUrl).setOnClickListener {
            val raw = etServerUrl.text.toString().trim()
            if (raw.isNotBlank()) {
                settings.serverUrl = if (raw.endsWith("/")) raw else "$raw/"
                etServerUrl.setText(settings.serverUrl)
                Toast.makeText(this, getString(R.string.url_saved), Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnTestConnection).setOnClickListener {
            testConnection()
        }

        findViewById<Button>(R.id.btnOpenNotificationSettings).setOnClickListener {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
    }

    private fun testConnection() {
        val raw = etServerUrl.text.toString().trim()
        if (raw.isBlank()) return
        val url = if (raw.endsWith("/")) raw else "$raw/"
        progressBar.visibility = View.VISIBLE
        lifecycleScope.launch {
            try {
                ApiService.create(url).health()
                Toast.makeText(this@SettingsActivity, getString(R.string.connection_ok), Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@SettingsActivity,
                    getString(R.string.connection_fail, e.message ?: ""),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                progressBar.visibility = View.GONE
            }
        }
    }

    private fun updatePermissionStatus() {
        val granted = isNotificationListenerGranted()
        tvPermissionStatus.text = if (granted)
            getString(R.string.permission_granted)
        else
            getString(R.string.permission_not_granted)
        tvPermissionStatus.setTextColor(
            if (granted) getColor(R.color.level1) else getColor(R.color.priority_urgent)
        )
    }

    private fun isNotificationListenerGranted(): Boolean {
        val flat = Settings.Secure.getString(
            contentResolver, "enabled_notification_listeners"
        ) ?: return false
        return flat.contains(packageName)
    }
}

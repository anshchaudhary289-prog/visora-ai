package com.visora.ai

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.PowerManager
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.visora.ai.databinding.ActivityMainBinding
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var prefs: SharedPreferences

    private val REQUIRED_PERMISSIONS = arrayOf(
        Manifest.permission.CAMERA,
        Manifest.permission.POST_NOTIFICATIONS
    )

    private val PREFS_KEY = "visora_camera_prefs"
    private val KEY_FRAME_COUNT = "frame_count"
    private val KEY_LAST_CAPTURE = "last_capture_time"
    private val KEY_BACKEND_URL = "backend_url"
    private val KEY_UPLOAD_INTERVAL_SECONDS = "upload_interval_seconds"
    private val KEY_DEVICE_TOKEN = "device_token"
    private val KEY_DEVICE_NAME = "device_name"
    private val KEY_IS_PAIRED = "is_paired"

    private val REQUEST_CODE_PERMISSIONS = 1001
    private val statusHandler = Handler(Looper.getMainLooper())
    private val statusRunnable = Runnable { updateUploadStatus() }
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = getSharedPreferences(PREFS_KEY, MODE_PRIVATE)

        binding.appName.text = getString(R.string.app_name)

        binding.btnStart.setOnClickListener { startCapture() }
        binding.btnStop.setOnClickListener { stopCapture() }
        binding.btnSaveConfig.setOnClickListener { saveConfig() }
        binding.btnPairDevice.setOnClickListener { pairDevice() }
        binding.btnTestConnection.setOnClickListener { testConnection() }
        binding.btnRevokeToken.setOnClickListener { revokeToken() }

        // Load saved configuration
        binding.backendUrlInput.setText(prefs.getString(KEY_BACKEND_URL, "http://127.0.0.1:8000"))
        binding.uploadIntervalInput.setText(
            prefs.getInt(KEY_UPLOAD_INTERVAL_SECONDS, 5).toString()
        )

        // Load pairing state
        val isPaired = prefs.getBoolean(KEY_IS_PAIRED, false)
        val deviceToken = prefs.getString(KEY_DEVICE_TOKEN, "") ?: ""
        val deviceName = prefs.getString(KEY_DEVICE_NAME, "") ?: ""

        if (isPaired && deviceToken.isNotEmpty()) {
            binding.pairingStatus.text = getString(R.string.pairing_status_paired)
            pairingStoreDeviceToken = deviceToken
            pairingStoreDeviceName = deviceName
            binding.btnPairDevice.isEnabled = false
            binding.btnRevokeToken.isEnabled = true
        } else {
            binding.pairingStatus.text = getString(R.string.pairing_status_not_paired)
            binding.btnPairDevice.isEnabled = true
            binding.btnRevokeToken.isEnabled = false
        }

        updatePermissionStatus()
        updateStats()
        startStatusPolling()
        checkBatteryOptimization()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        updateStats()
        updateUploadStatus()
    }

    override fun onPause() {
        super.onPause()
        statusHandler.removeCallbacks(statusRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        statusHandler.removeCallbacks(statusRunnable)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            updatePermissionStatus()
            updateStats()
            if (grantResults.isNotEmpty() && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, R.string.permission_granted, Toast.LENGTH_SHORT).show()
            } else {
                binding.errorMessage.text = getString(R.string.error_permission_denied)
                binding.errorMessage.visibility = android.view.View.VISIBLE
            }
        }
    }

    private fun saveConfig() {
        val url = binding.backendUrlInput.text.toString().trim()
        val intervalStr = binding.uploadIntervalInput.text.toString().trim()
        var interval = 5L
        try {
            interval = intervalStr.toLong()
            if (interval < 1) interval = 1
        } catch (e: NumberFormatException) {
            interval = 5
        }

        // Save to shared preferences
        prefs.edit()
            .putString(KEY_BACKEND_URL, url)
            .putLong(KEY_UPLOAD_INTERVAL_SECONDS, interval)
            .apply()

        // Show confirmation
        val msg = getString(R.string.config_saved, url, interval)
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    private fun pairDevice() {
        val pairingToken = binding.pairingTokenInput.text.toString().trim()
        if (pairingToken.isEmpty()) {
            binding.errorMessage.text = "Please enter a pairing token"
            binding.errorMessage.visibility = android.view.View.VISIBLE
            return
        }

        val backendUrl = binding.backendUrlInput.text.toString().trim()
        if (backendUrl.isEmpty()) {
            binding.errorMessage.text = "Please enter a backend URL"
            binding.errorMessage.visibility = android.view.View.VISIBLE
            return
        }

        // Show pairing in progress
        binding.btnPairDevice.isEnabled = false
        binding.errorMessage.visibility = android.view.View.GONE

        // Call the backend pairing endpoint
        val url = "$backendUrl/api/pairing/verify"
        val json = """{"pairing_token":"$pairingToken","device_name":"Android Device"}"""

        val thread = Thread {
            try {
                val urlObj = java.net.URL(url)
                val connection = urlObj.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.connectTimeout = 15000
                connection.readTimeout = 15000

                connection.outputStream.write(json.toByteArray())
                connection.outputStream.flush()

                val responseCode = connection.responseCode
                val responseBody = connection.inputStream.bufferedReader().use { it.readText() }

                mainHandler.post {
                    if (responseCode >= 200 && responseCode < 300) {
                        try {
                            val jsonObj = org.json.JSONObject(responseBody)
                            val deviceToken = jsonObj.getString("device_token")
                            val deviceName = jsonObj.optString("device_name", "Android Device")

                            // Save device token securely
                            prefs.edit()
                                .putBoolean(KEY_IS_PAIRED, true)
                                .putString(KEY_DEVICE_TOKEN, deviceToken)
                                .putString(KEY_DEVICE_NAME, deviceName)
                                .apply()

                            pairingStoreDeviceToken = deviceToken
                            pairingStoreDeviceName = deviceName

                            binding.pairingStatus.text = getString(R.string.pairing_status_paired)
                            binding.btnPairDevice.isEnabled = false
                            binding.btnRevokeToken.isEnabled = true
                            binding.pairingTokenInput.setText("")

                            Toast.makeText(this@MainActivity, R.string.pairing_success, Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            binding.errorMessage.text = "Pairing response error: ${e.message}"
                            binding.errorMessage.visibility = android.view.View.VISIBLE
                            binding.btnPairDevice.isEnabled = true
                        }
                    } else {
                        binding.errorMessage.text = getString(R.string.pairing_failed, responseBody)
                        binding.errorMessage.visibility = android.view.View.VISIBLE
                        binding.btnPairDevice.isEnabled = true
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    binding.errorMessage.text = getString(R.string.pairing_failed, e.message)
                    binding.errorMessage.visibility = android.view.View.VISIBLE
                    binding.btnPairDevice.isEnabled = true
                }
            }
        }
        thread.start()
    }

    private fun revokeToken() {
        val backendUrl = binding.backendUrlInput.text.toString().trim()
        val deviceToken = pairingStoreDeviceToken

        if (deviceToken.isEmpty()) {
            binding.errorMessage.text = "No device token to revoke"
            binding.errorMessage.visibility = android.view.View.VISIBLE
            return
        }

        val url = "$backendUrl/api/pairing/devices/$deviceToken/revoke"

        val thread = Thread {
            try {
                val urlObj = java.net.URL(url)
                val connection = urlObj.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.connectTimeout = 15000
                connection.readTimeout = 15000

                val responseCode = connection.responseCode

                mainHandler.post {
                    if (responseCode >= 200 && responseCode < 300) {
                        // Clear local pairing state
                        prefs.edit()
                            .putBoolean(KEY_IS_PAIRED, false)
                            .putString(KEY_DEVICE_TOKEN, "")
                            .putString(KEY_DEVICE_NAME, "")
                            .apply()

                        pairingStoreDeviceToken = ""
                        pairingStoreDeviceName = ""

                        binding.pairingStatus.text = getString(R.string.pairing_status_not_paired)
                        binding.btnPairDevice.isEnabled = true
                        binding.btnRevokeToken.isEnabled = false

                        Toast.makeText(this@MainActivity, R.string.token_revoked, Toast.LENGTH_SHORT).show()
                    } else {
                        binding.errorMessage.text = "Revoke failed: HTTP $responseCode"
                        binding.errorMessage.visibility = android.view.View.VISIBLE
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    binding.errorMessage.text = "Revoke error: ${e.message}"
                    binding.errorMessage.visibility = android.view.View.VISIBLE
                }
            }
        }
        thread.start()
    }

    private fun testConnection() {
        val backendUrl = binding.backendUrlInput.text.toString().trim()
        if (backendUrl.isEmpty()) {
            binding.errorMessage.text = "Please enter a backend URL"
            binding.errorMessage.visibility = android.view.View.VISIBLE
            return
        }

        val url = "$backendUrl/api/status"

        val thread = Thread {
            try {
                val urlObj = java.net.URL(url)
                val connection = urlObj.openConnection() as java.net.HttpURLConnection
                connection.requestMethod = "GET"
                connection.connectTimeout = 15000
                connection.readTimeout = 15000

                val responseCode = connection.responseCode

                mainHandler.post {
                    if (responseCode >= 200 && responseCode < 300) {
                        binding.errorMessage.text = getString(R.string.connection_success)
                        binding.errorMessage.setTextColor(android.graphics.Color.GREEN)
                        binding.errorMessage.visibility = android.view.View.VISIBLE
                    } else {
                        binding.errorMessage.text = getString(R.string.connection_failed, "HTTP $responseCode")
                        binding.errorMessage.visibility = android.view.View.VISIBLE
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    binding.errorMessage.text = getString(R.string.connection_failed, e.message)
                    binding.errorMessage.visibility = android.view.View.VISIBLE
                }
            }
        }
        thread.start()
    }

    private fun startStatusPolling() {
        statusHandler.postDelayed(statusRunnable, 2000)
    }

    private fun updateUploadStatus() {
        // Read upload status from shared preferences (written by CameraForegroundService)
        val status = prefs.getString("upload_status", "Idle")
        val result = prefs.getString("last_upload_result", null)

        binding.uploadStatus.text = status
        val stats = if (result != null) {
            if (result == "success") getString(R.string.upload_success)
            else getString(R.string.upload_failed)
        } else {
            getString(R.string.upload_idle_stats)
        }
        binding.uploadStats.text = stats

        // Continue polling
        statusHandler.postDelayed(statusRunnable, 2000)
    }

    private fun updatePermissionStatus() {
        val cameraGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.CAMERA
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        val notifGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.POST_NOTIFICATIONS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        binding.permissionStatus.text = if (cameraGranted && notifGranted) {
            getString(R.string.permission_granted)
        } else {
            getString(R.string.permission_required)
        }
    }

    private fun updateStats() {
        val count = prefs.getInt(KEY_FRAME_COUNT, 0)
        binding.frameCount.text = getString(R.string.frame_count_format, count)

        val lastTime = prefs.getLong(KEY_LAST_CAPTURE, 0)
        binding.lastCapture.text = if (lastTime > 0) {
            val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            getString(R.string.last_capture_format, sdf.format(Date(lastTime)))
        } else {
            getString(R.string.last_capture_none)
        }

        val isRunning = isServiceRunning()
        binding.statusIndicator.text = if (isRunning) {
            getString(R.string.status_running)
        } else {
            getString(R.string.status_stopped)
        }
        binding.btnStart.isEnabled = !isRunning
        binding.btnStop.isEnabled = isRunning
    }

    private fun isServiceRunning(): Boolean {
        val manager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        for (service in manager.getRunningServices(Int.MAX_VALUE)) {
            if (service.service.className == "${packageName}.CameraForegroundService") {
                return true
            }
        }
        return false
    }

    private fun startCapture() {
        if (!allPermissionsGranted()) {
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS)
            return
        }

        // Check pairing status
        if (!prefs.getBoolean(KEY_IS_PAIRED, false)) {
            binding.errorMessage.text = "Please pair with the laptop first"
            binding.errorMessage.visibility = android.view.View.VISIBLE
            return
        }

        // Reset stats for a new session
        prefs.edit()
            .putInt(KEY_FRAME_COUNT, 0)
            .putLong(KEY_LAST_CAPTURE, 0)
            .apply()

        binding.errorMessage.visibility = android.view.View.GONE

        val intent = Intent(this, CameraForegroundService::class.java).apply {
            action = CameraForegroundService.ACTION_START
        }

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }

        updateStats()
    }

    private fun stopCapture() {
        val intent = Intent(this, CameraForegroundService::class.java).apply {
            action = CameraForegroundService.ACTION_STOP
        }
        stopService(intent)
        updateStats()
    }

    private fun allPermissionsGranted(): Boolean {
        return REQUIRED_PERMISSIONS.all {
            ContextCompat.checkSelfPermission(this, it) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
    }

    // Device token stored in SharedPreferences (accessed by FrameUploader)
    private var pairingStoreDeviceToken: String = ""
        private set

    private var pairingStoreDeviceName: String = ""
        private set

    fun getDeviceToken(): String {
        return prefs.getString(KEY_DEVICE_TOKEN, "") ?: ""
    }

    fun getBackendUrl(): String {
        return prefs.getString(KEY_BACKEND_URL, "http://127.0.0.1:8000") ?: "http://127.0.0.1:8000"
    }

    fun isPaired(): Boolean {
        return prefs.getBoolean(KEY_IS_PAIRED, false)
    }

    private fun checkBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
                binding.batteryOptStatus.text = getString(R.string.battery_optimization_warning)
                binding.batteryOptStatus.setTextColor(android.graphics.Color.YELLOW)
                binding.batteryOptStatus.visibility = android.view.View.VISIBLE
            } else {
                binding.batteryOptStatus.text = getString(R.string.battery_optimization_ok)
                binding.batteryOptStatus.setTextColor(android.graphics.Color.GREEN)
                binding.batteryOptStatus.visibility = android.view.View.VISIBLE
            }
        }
    }
}

package com.visora.ai

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

    private val REQUEST_CODE_PERMISSIONS = 1001
    private val statusHandler = Handler(Looper.getMainLooper())
    private val statusRunnable = Runnable { updateUploadStatus() }

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = getSharedPreferences(PREFS_KEY, MODE_PRIVATE)
        CameraHolder.context = applicationContext

        binding.appName.text = getString(R.string.app_name)

        // Provide the Preview surface to the camera service when the view is ready
        binding.previewView.post {
            CameraHolder.previewSurfaceProvider = binding.previewView.surfaceProvider
            CameraHolder.applyPendingSurfaceProvider()
        }

        binding.btnStart.setOnClickListener { startCapture() }
        binding.btnStop.setOnClickListener { stopCapture() }
        binding.btnSaveConfig.setOnClickListener { saveConfig() }

        // Load saved configuration
        binding.backendUrlInput.setText(prefs.getString(KEY_BACKEND_URL, "http://127.0.0.1:8000"))
        binding.uploadIntervalInput.setText(
            prefs.getInt(KEY_UPLOAD_INTERVAL_SECONDS, 5).toString()
        )

        updatePermissionStatus()
        updateStats()
        startStatusPolling()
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
}

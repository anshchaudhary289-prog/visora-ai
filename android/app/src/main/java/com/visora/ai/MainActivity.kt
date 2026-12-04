package com.visora.ai

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.widget.Button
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

    private val REQUEST_CODE_PERMISSIONS = 1001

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

        updatePermissionStatus()
        updateStats()
    }

    override fun onResume() {
        super.onResume()
        updatePermissionStatus()
        updateStats()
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
}

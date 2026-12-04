package com.visora.ai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.core.app.NotificationCompat
import java.nio.ByteBuffer
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * CameraForegroundService runs CameraX ImageAnalysis in a foreground service.
 *
 * It captures frames at approximately 1 FPS while the screen is on or off.
 * Frame counting persists to SharedPreferences so MainActivity can read it.
 *
 * ImageAnalysis is bound to the service lifecycle WITHOUT a Preview surface,
 * so camera capture continues even when the screen is off.
 */
class CameraForegroundService : LifecycleService() {

    companion object {
        const val ACTION_START = "com.visora.ai.action.START"
        const val ACTION_STOP = "com.visora.ai.action.STOP"
        const val ACTION_TOGGLE = "com.visora.ai.action.TOGGLE"

        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "visora_camera_channel"
        private const val CHANNEL_NAME = "Visora AI Camera"

        private const val PREFS_KEY = "visora_camera_prefs"
        private const val KEY_FRAME_COUNT = "frame_count"
        private const val KEY_LAST_CAPTURE = "last_capture_time"
        private const val KEY_ERROR = "last_error"
        private const val KEY_UPLOAD_STATUS = "upload_status"
        private const val KEY_LAST_UPLOAD_RESULT = "last_upload_result"

        // ~1 FPS camera capture target
        private const val FRAME_INTERVAL_MS: Long = 1000

        // WakeLock tag for screen-off camera operation
        private const val WAKE_LOCK_TAG = "VisoraAI:CameraWakeLock"
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var imageAnalysisUseCase: ImageAnalysis? = null
    private var lastFrameTime = 0L
    private var lastUploadTime = 0L
    private lateinit var prefs: SharedPreferences
    private var cameraError: String? = null
    private var uploadError: String? = null
    private var uploadStatus: String = "Idle"
    private var frameUploader: FrameUploader? = null

    // WakeLock to keep CPU awake during screen-off capture
    private var wakeLock: PowerManager.WakeLock? = null
    private var isWakeLockAcquired = false

    // Dedicated executor for ImageAnalysis (not main thread)
    private val imageAnalysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences(PREFS_KEY, Context.MODE_PRIVATE)
        frameUploader = FrameUploader.get(this)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        when (action) {
            ACTION_START -> startCameraCapture()
            ACTION_STOP -> stopCameraCapture()
            ACTION_TOGGLE -> {
                if (isCapturing()) {
                    stopCameraCapture()
                } else {
                    startCameraCapture()
                }
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent): IBinder? {
        return null
    }

    override fun onDestroy() {
        stopCameraCapture()
        frameUploader?.shutdown()
        imageAnalysisExecutor.shutdown()
        releaseWakeLock()
        super.onDestroy()
    }

    private fun isCapturing(): Boolean {
        return cameraProvider != null && imageAnalysisUseCase != null
    }

    private fun startCameraCapture() {
        if (isCapturing()) return

        // Check camera permission before starting
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraError = "Camera permission not granted"
            saveError(cameraError)
            Log.e("VisoraAI", cameraError!!)
            stopSelf()
            return
        }

        cameraError = null
        uploadError = null
        uploadStatus = "Idle"
        saveError(null)
        saveUploadStatus("Idle")
        saveLastUploadResult(null)

        // Acquire WakeLock to keep CPU awake during screen-off capture
        acquireWakeLock()

        // Start foreground with a persistent notification
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                androidx.core.app.ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    0x40
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }

        // Initialize CameraX - ImageAnalysis only (no Preview dependency)
        val cameraProviderFuture = ProcessCameraProvider.getInstance(this)
        cameraProviderFuture.addListener({
            try {
                cameraProvider = cameraProviderFuture.get()
                bindCameraUseCases()
            } catch (e: Exception) {
                cameraError = "Failed to initialize camera: ${e.message}"
                saveError(cameraError)
                Log.e("VisoraAI", cameraError, e)
                releaseWakeLock()
                stopCameraCapture()
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCameraCapture() {
        try {
            imageAnalysisUseCase?.clearAnalyzer()
            imageAnalysisUseCase = null
            cameraProvider?.unbindAll()
            cameraProvider = null
        } catch (e: Exception) {
            cameraError = "Error stopping camera: ${e.message}"
            saveError(cameraError)
        }

        // Clean up CameraHolder references
        cameraProvider = null
        imageAnalysisUseCase = null

        releaseWakeLock()
        stopForeground(true)
        stopSelf()
    }

    private fun bindCameraUseCases() {
        val imageAnalysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        imageAnalysisUseCase = imageAnalysis

        // Analyzer on dedicated background executor (not main thread)
        imageAnalysis.setAnalyzer(imageAnalysisExecutor) { imageProxy ->
            processFrame(imageProxy)
        }

        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

        try {
            cameraProvider?.unbindAll()
            cameraProvider?.bindToLifecycle(
                this, // LifecycleService is a LifecycleOwner
                cameraSelector,
                imageAnalysis
            )
        } catch (e: Exception) {
            cameraError = "Camera bind failed: ${e.message}"
            saveError(cameraError)
            Log.e("VisoraAI", cameraError, e)
            stopCameraCapture()
        }
    }

    private fun processFrame(imageProxy: ImageProxy) {
        val currentTime = System.currentTimeMillis()

        // Throttle camera capture to ~1 FPS
        if (currentTime - lastFrameTime < FRAME_INTERVAL_MS) {
            imageProxy.close()
            return
        }
        lastFrameTime = currentTime

        // Verify camera permission is still granted
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            cameraError = "Camera permission revoked"
            saveError(cameraError)
            imageProxy.close()
            stopCameraCapture()
            return
        }

        // Count the frame
        val count = prefs.getInt(KEY_FRAME_COUNT, 0) + 1
        prefs.edit()
            .putInt(KEY_FRAME_COUNT, count)
            .putLong(KEY_LAST_CAPTURE, currentTime)
            .apply()

        // Upload frame via Wi-Fi at the configured interval
        val uploader = frameUploader
        if (uploader != null && uploader.canUpload()) {
            val intervalSeconds = uploader.getUploadIntervalSeconds()
            if (currentTime - lastUploadTime >= intervalSeconds * 1000) {
                val bitmap = imageProxyToBitmap(imageProxy)
                if (bitmap != null) {
                    uploadStatus = "Uploading…"
                    saveUploadStatus("Uploading…")
                    lastUploadTime = currentTime

                    uploader.uploadBitmap(bitmap, "frame_${currentTime}.jpg", analyze = false) { success, error ->
                        uploadStatus = if (success) "Uploaded" else "Error: $error"
                        uploadError = error
                        saveUploadStatus(uploadStatus)
                        saveLastUploadResult(if (success) "success" else "failed")
                        bitmap.recycle()
                    }
                } else {
                    imageProxy.close()
                    return
                }
            }
        }

        // Close the ImageProxy to release the image buffer
        imageProxy.close()
    }

    private fun imageProxyToBitmap(imageProxy: ImageProxy): Bitmap? {
        return try {
            val yBuffer = imageProxy.planes[0].buffer
            val uBuffer = imageProxy.planes[1].buffer
            val vBuffer = imageProxy.planes[2].buffer

            val ySize = yBuffer.remaining()
            val uSize = uBuffer.remaining()
            val vSize = vBuffer.remaining()

            val nv21 = ByteArray(ySize + uSize + vSize)
            yBuffer.get(nv21, 0, ySize)
            vBuffer.get(nv21, ySize, vSize)
            uBuffer.get(nv21, ySize + vSize, uSize)

            val width = imageProxy.width
            val height = imageProxy.height

            BitmapFactory.decodeByteArray(nv21, 0, nv21.size, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.RGB_565
            })
        } catch (e: Exception) {
            Log.e("VisoraAI", "Failed to convert ImageProxy to Bitmap", e)
            null
        }
    }

    private fun acquireWakeLock() {
        if (wakeLock == null) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = powerManager.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                WAKE_LOCK_TAG
            )
            
        }
        if (wakeLock != null && !wakeLock!!.isHeld) {
            wakeLock!!.acquire()
            isWakeLockAcquired = true
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
        wakeLock = null
        isWakeLockAcquired = false
    }

    private fun checkBatteryOptimization() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (!powerManager.isIgnoringBatteryOptimizations(packageName)) {
                saveError("Battery optimization may affect camera operation. Consider adding Visora AI to 'Never sleeping apps'.")
            }
        }
    }

    private fun saveError(error: String?) {
        prefs.edit().putString(KEY_ERROR, error).apply()
    }

    private fun getSavedError(): String? {
        return prefs.getString(KEY_ERROR, null)
    }

    private fun saveUploadStatus(status: String) {
        prefs.edit().putString(KEY_UPLOAD_STATUS, status).apply()
    }

    private fun saveLastUploadResult(result: String?) {
        prefs.edit().putString(KEY_LAST_UPLOAD_RESULT, result).apply()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                CHANNEL_NAME,
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_description)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, CameraForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this, 0, stopIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val mainIntent = Intent(this, MainActivity::class.java).apply {
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val mainPendingIntent = PendingIntent.getActivity(
            this, 0, mainIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notification_content_title))
            .setContentText(getString(R.string.notification_content_text))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .addAction(android.R.drawable.ic_media_pause, getString(R.string.button_stop_from_notification), stopPendingIntent)
            .setContentIntent(mainPendingIntent)
            .build()
    }
}

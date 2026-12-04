package com.visora.ai

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Uploads camera frames to the Visora AI backend over Wi-Fi using
 * multipart/form-data (same format as the existing /api/capture endpoint).
 *
 * All network I/O runs on a dedicated background thread. Results are
 * delivered to callbacks on the main thread.
 *
 * Features:
 * - Device token authentication (Bearer header)
 * - Retry with exponential backoff
 * - Network availability checking
 * - Upload timeout handling
 * - No duplicate/overlapping uploads
 */
class FrameUploader private constructor(context: Context) {

    companion object {
        @Volatile private var instance: FrameUploader? = null

        fun get(context: Context): FrameUploader {
            return instance ?: synchronized(this) {
                instance ?: FrameUploader(context.applicationContext).also { instance = it }
            }
        }

        private const val DEFAULT_BACKEND_URL = "http://127.0.0.1:8000"
        private const val DEFAULT_UPLOAD_INTERVAL_SECONDS = 5L
        private const val UPLOAD_TIMEOUT_SECONDS = 15L
        private const val MAX_RETRY_ATTEMPTS = 3
        private const val INITIAL_RETRY_DELAY_MS = 1000L
    }

    // Preference keys (instance-level, not const)
    private val PREFS_KEY = "visora_camera_prefs"
    private val KEY_BACKEND_URL = "backend_url"
    private val KEY_UPLOAD_INTERVAL_SECONDS = "upload_interval_seconds"
    private val KEY_UPLOAD_ENABLED = "upload_enabled"
    private val KEY_DEVICE_TOKEN = "device_token"

    private val context: Context
    private val prefs: SharedPreferences
    private val handlerThread: HandlerThread
    private val bgHandler: Handler
    private val mainHandler: Handler

    private var lastUploadTime = 0L
    private var isUploading = false
    private var lastError: String? = null
    private var lastSuccessTime = 0L
    private var totalUploads = 0
    private var failedUploads = 0

    init {
        this.context = context
        prefs = context.getSharedPreferences(PREFS_KEY, Context.MODE_PRIVATE)

        handlerThread = HandlerThread("VisoraUploader", android.os.Process.THREAD_PRIORITY_BACKGROUND)
        handlerThread.start()
        bgHandler = Handler(handlerThread.looper)
        mainHandler = Handler(Looper.getMainLooper())
    }

    /**
     * Returns the configured backend URL (e.g. "http://192.168.1.50:8000").
     */
    fun getBackendUrl(): String {
        return prefs.getString(KEY_BACKEND_URL, DEFAULT_BACKEND_URL) ?: DEFAULT_BACKEND_URL
    }

    /**
     * Sets the backend URL.
     */
    fun setBackendUrl(url: String) {
        prefs.edit().putString(KEY_BACKEND_URL, url).apply()
    }

    /**
     * Returns the upload interval in seconds.
     */
    fun getUploadIntervalSeconds(): Long {
        return prefs.getLong(KEY_UPLOAD_INTERVAL_SECONDS, DEFAULT_UPLOAD_INTERVAL_SECONDS)
    }

    /**
     * Sets the upload interval in seconds.
     */
    fun setUploadIntervalSeconds(seconds: Long) {
        prefs.edit().putLong(KEY_UPLOAD_INTERVAL_SECONDS, seconds).apply()
    }

    /**
     * Returns whether automatic uploads are enabled.
     */
    fun isUploadEnabled(): Boolean {
        return prefs.getBoolean(KEY_UPLOAD_ENABLED, true)
    }

    /**
     * Sets whether automatic uploads are enabled.
     */
    fun setUploadEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_UPLOAD_ENABLED, enabled).apply()
    }

    /**
     * Returns the device token for authentication, or empty string if not paired.
     */
    fun getDeviceToken(): String {
        return prefs.getString(KEY_DEVICE_TOKEN, "") ?: ""
    }

    /**
     * Returns true if the device is paired (has a device token).
     */
    fun isPaired(): Boolean {
        return prefs.getString(KEY_DEVICE_TOKEN, "")?.isNotEmpty() ?: false
    }

    /**
     * Returns true if the device has an active network connection.
     */
    fun isNetworkAvailable(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            val network = cm.activeNetwork
            if (network == null) return false
            val caps = cm.getNetworkCapabilities(network)
            return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        }
        val info = cm.activeNetworkInfo
        return info != null && info.isConnected
    }

    /**
     * Returns the number of milliseconds since the last upload (0 if never).
     */
    fun timeSinceLastUploadMs(): Long {
        return System.currentTimeMillis() - lastUploadTime
    }

    /**
     * Returns true if enough time has passed since the last upload to upload again.
     */
    fun canUpload(): Boolean {
        return !isUploading &&
            (System.currentTimeMillis() - lastUploadTime) >= (getUploadIntervalSeconds() * 1000)
    }

    /**
     * Current upload status string for the UI.
     */
    fun getStatusString(): String {
        if (isUploading) return "Uploading\u2026"
        if (lastError != null) return "Error: $lastError"
        if (lastSuccessTime > 0) {
            val sdf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            return "Last upload: ${sdf.format(Date(lastSuccessTime))}"
        }
        return "Idle"
    }

    /**
     * Upload stats for the UI.
     */
    fun getStatsString(): String {
        return "Uploads: $totalUploads, Failed: $failedUploads"
    }

    /**
     * Upload a bitmap to the backend. Runs on the background thread.
     * The callback is invoked on the main thread.
     * Implements retry with exponential backoff.
     */
    fun uploadBitmap(
        bitmap: Bitmap,
        filename: String,
        analyze: Boolean = false,
        callback: (Boolean, String?) -> Unit,
    ) {
        if (!isNetworkAvailable()) {
            mainHandler.post {
                callback(false, "No network connection")
            }
            return
        }

        if (!isPaired()) {
            mainHandler.post {
                callback(false, "Not paired with laptop. Please pair device first.")
            }
            return
        }

        bgHandler.post {
            val success = uploadBitmapWithRetry(bitmap, filename, analyze)
            mainHandler.post {
                callback(success, lastError)
            }
        }
    }

    /**
     * Upload a JPEG-compressed version of the bitmap with retry logic.
     */
    private fun uploadBitmapWithRetry(
        bitmap: Bitmap,
        filename: String,
        analyze: Boolean,
    ): Boolean {
        var outputStream: DataOutputStream? = null
        var inputStream: InputStream? = null
        var connection: HttpURLConnection? = null

        var attempt = 0
        var lastErrorMsg: String? = null

        while (attempt < MAX_RETRY_ATTEMPTS) {
            attempt++

            try {
                isUploading = true
                lastError = null

                // Compress bitmap to JPEG
                val baos = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, baos)
                val imageBytes = baos.toByteArray()
                baos.close()

                val boundary = "----VisoraBoundary${System.currentTimeMillis()}"
                val url = URL("${getBackendUrl()}/api/frames/upload")
                connection = url.openConnection() as HttpURLConnection
                connection.doOutput = true
                connection.useCaches = false
                connection.requestMethod = "POST"
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.setRequestProperty("Connection", "close")

                // Add device token authentication
                val deviceToken = prefs.getString(KEY_DEVICE_TOKEN, "") ?: ""
                if (deviceToken.isNotEmpty()) {
                    connection.setRequestProperty("Authorization", "Bearer $deviceToken")
                }

                connection.connectTimeout = (UPLOAD_TIMEOUT_SECONDS * 1000).toInt()
                connection.readTimeout = (UPLOAD_TIMEOUT_SECONDS * 1000).toInt()

                outputStream = DataOutputStream(connection.outputStream)

                // Write image part
                outputStream.writeBytes("--$boundary\r\n")
                outputStream.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n")
                outputStream.writeBytes("Content-Type: image/jpeg\r\n\r\n")
                outputStream.write(imageBytes)
                outputStream.writeBytes("\r\n")

                // Write analyze part
                outputStream.writeBytes("--$boundary\r\n")
                outputStream.writeBytes("Content-Disposition: form-data; name=\"analyze\"\r\n\r\n")
                outputStream.writeBytes(if (analyze) "true" else "false")
                outputStream.writeBytes("\r\n")

                // End boundary
                outputStream.writeBytes("--$boundary--\r\n")
                outputStream.flush()

                val responseCode = connection.responseCode
                inputStream = connection.inputStream

                if (responseCode >= 200 && responseCode < 300) {
                    lastUploadTime = System.currentTimeMillis()
                    lastSuccessTime = lastUploadTime
                    totalUploads++
                    isUploading = false
                    Log.d("VisoraAI", "Frame uploaded successfully: $filename ($responseCode)")
                    return true
                } else if (responseCode == 401 || responseCode == 403) {
                    // Authentication error - don't retry
                    lastError = "Authentication failed: HTTP $responseCode. Please re-pair device."
                    failedUploads++
                    isUploading = false
                    Log.e("VisoraAI", "Upload auth failed: $lastError")
                    return false
                } else {
                    lastError = "Server returned HTTP $responseCode"
                    failedUploads++
                    isUploading = false
                    Log.e("VisoraAI", "Upload failed: $lastError")
                    return false
                }

            } catch (e: IOException) {
                lastError = "Network error: ${e.message}"
                failedUploads++
                lastErrorMsg = lastError

                // Don't retry immediately - wait with backoff
                if (attempt < MAX_RETRY_ATTEMPTS) {
                    val delayMs = when (attempt) {
                1 -> 1000L
                2 -> 2000L
                3 -> 4000L
                4 -> 8000L
                5 -> 16000L
                else -> 16000L
            }
                    Thread.sleep(delayMs)
                }
                continue
            } catch (e: Exception) {
                lastError = "Upload error: ${e.message}"
                failedUploads++
                lastErrorMsg = lastError
                isUploading = false
                Log.e("VisoraAI", "Upload error", e)
                return false
            } finally {
                try { outputStream?.close() } catch (_: Exception) {}
                try { inputStream?.close() } catch (_: Exception) {}
                connection?.disconnect()
                isUploading = false
            }
        }

        return false
    }

    /**
     * Shutdown the uploader (call from service onDestroy).
     */
    fun shutdown() {
        bgHandler.post {
            handlerThread.quitSafely()
        }
    }
}

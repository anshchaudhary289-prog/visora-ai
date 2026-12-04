package com.visora.ai

import android.content.Context
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import com.google.common.util.concurrent.ListenableFuture

/**
 * Singleton holder for shared CameraX state between MainActivity and CameraForegroundService.
 *
 * MainActivity provides the Preview surface (for when the screen is on).
 * CameraForegroundService binds Preview + ImageAnalysis to its own lifecycle
 * (so frame capture continues while the screen is off).
 */
object CameraHolder {

    var cameraProvider: ProcessCameraProvider? = null
    var preview: Preview? = null
    var previewSurfaceProvider: androidx.camera.core.Preview.SurfaceProvider? = null
    var isBound = false
    var context: Context? = null

    fun getProviderFuture(): ListenableFuture<ProcessCameraProvider> {
        return ProcessCameraProvider.getInstance(context!!)
    }

    fun applyPendingSurfaceProvider() {
        preview?.setSurfaceProvider(previewSurfaceProvider)
    }
}

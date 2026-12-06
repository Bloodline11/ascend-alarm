package com.shadow.ascend.ui.components

import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** CameraX preview + on-device ML Kit barcode scanning (bundled model, no network). */
@Composable
fun BarcodeScanner(modifier: Modifier, onCode: (String) -> Unit, onError: (Throwable) -> Unit, torchOn: Boolean = false) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    val camera = remember { mutableStateOf<Camera?>(null) }
    LaunchedEffect(torchOn, camera.value) {
        camera.value?.let { cam -> if (cam.cameraInfo.hasFlashUnit()) runCatching { cam.cameraControl.enableTorch(torchOn) } }
    }
    val latestOnCode by rememberUpdatedState(onCode)
    val latestOnError by rememberUpdatedState(onError)

    DisposableEffect(lifecycleOwner) {
        val analysisExecutor = Executors.newSingleThreadExecutor()
        val mainExecutor = ContextCompat.getMainExecutor(context)
        val scanner = BarcodeScanning.getClient()
        val busy = AtomicBoolean(false)
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val provider = future.get()
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(previewView.surfaceProvider)
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(analysisExecutor) { proxy ->
                    if (!busy.compareAndSet(false, true)) {
                        proxy.close()
                        return@setAnalyzer
                    }
                    val rotation = proxy.imageInfo.rotationDegrees
                    val bitmap = runCatching { proxy.toBitmap() }.getOrNull()
                    proxy.close()
                    if (bitmap == null) {
                        busy.set(false)
                        return@setAnalyzer
                    }
                    scanner.process(InputImage.fromBitmap(bitmap, rotation))
                        .addOnSuccessListener(mainExecutor) { codes ->
                            codes.firstNotNullOfOrNull { it.rawValue }?.let { latestOnCode(it) }
                        }
                        .addOnCompleteListener(mainExecutor) { busy.set(false) }
                }
                provider.unbindAll()
                camera.value = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
            } catch (e: Exception) {
                latestOnError(e)
            }
        }, mainExecutor)

        onDispose {
            runCatching { if (future.isDone) future.get().unbindAll() }
            scanner.close()
            analysisExecutor.shutdown()
        }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

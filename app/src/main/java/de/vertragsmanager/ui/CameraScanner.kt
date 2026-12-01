package de.vertragsmanager.ui

import android.graphics.ImageFormat
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import de.vertragsmanager.data.MAX_DOCUMENT_BYTES

@Composable
internal fun CameraScanner(close: () -> Unit, capture: (ByteArray) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE } }
    val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
    var ready by remember { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val active = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    val complete by rememberUpdatedState(capture)
    val executor = ContextCompat.getMainExecutor(context)
    DisposableEffect(owner, previewView) {
        active.set(true)
        val provider = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        provider.addListener({
            if (active.get()) runCatching {
                provider.get().bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
                ready = true
            }.onFailure { error = "Die Rückkamera konnte nicht geöffnet werden." }
        }, executor)
        onDispose {
            active.set(false)
            if (provider.isDone) runCatching { provider.get().unbind(preview, imageCapture) }
        }
    }
    AlertDialog(onDismissRequest = close, title = { Text("Dokument scannen") }, text = {
        Column {
            AndroidView({ previewView }, modifier = Modifier.fillMaxWidth().height(340.dp))
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
    }, confirmButton = {
        Button(enabled = ready && !taking, onClick = {
            taking = true
            previewView.display?.let { imageCapture.targetRotation = it.rotation }
            imageCapture.takePicture(executor, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val result = runCatching {
                        check(image.format == ImageFormat.JPEG)
                        val buffer = image.planes.single().buffer
                        check(buffer.remaining().toLong() in 1..MAX_DOCUMENT_BYTES)
                        ByteArray(buffer.remaining()).also { buffer.get(it) }
                    }
                    image.close()
                    if (active.get()) {
                        taking = false
                        result.onSuccess(complete).onFailure { error = "Der Scan konnte nicht verarbeitet werden." }
                    } else result.getOrNull()?.fill(0)
                }

                override fun onError(exception: ImageCaptureException) {
                    if (active.get()) { taking = false; error = "Die Aufnahme ist fehlgeschlagen." }
                }
            })
        }) { Text("Aufnehmen") }
    }, dismissButton = { TextButton(onClick = close) { Text("Abbrechen") } })
}

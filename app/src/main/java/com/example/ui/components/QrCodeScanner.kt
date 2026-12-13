package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Size
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import androidx.core.graphics.toColorInt
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.NeonPurple
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Real-time CameraX + ZXing QR code scanner for pairing with the desktop companion.
 * Supports torch control, front/back lens switching, main-thread detection callbacks,
 * and scan pausing while pairing is in progress.
 */
@Composable
fun QrCodeCameraScanner(
    onQrDetected: (String) -> Unit,
    modifier: Modifier = Modifier,
    isScanningEnabled: Boolean = true,
    torchEnabled: Boolean = false,
    useFrontCamera: Boolean = false,
    showDefaultReticle: Boolean = true,
    onTorchAvailabilityChanged: (Boolean) -> Unit = {},
    onCanFlipCameraChanged: (Boolean) -> Unit = {},
    onCameraUnavailable: () -> Unit = {}
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val reader = remember {
        MultiFormatReader().apply {
            setHints(
                mapOf(
                    DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                    DecodeHintType.TRY_HARDER to true
                )
            )
        }
    }

    val latestOnQrDetected by rememberUpdatedState(onQrDetected)
    val latestOnTorchAvail by rememberUpdatedState(onTorchAvailabilityChanged)
    val latestOnCanFlip by rememberUpdatedState(onCanFlipCameraChanged)
    val latestOnUnavailable by rememberUpdatedState(onCameraUnavailable)
    val scanningFlag = remember { AtomicBoolean(isScanningEnabled) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var previewViewRef by remember { mutableStateOf<PreviewView?>(null) }

    LaunchedEffect(isScanningEnabled) {
        scanningFlag.set(isScanningEnabled)
    }

    LaunchedEffect(torchEnabled, boundCamera) {
        val cam = boundCamera ?: return@LaunchedEffect
        if (cam.cameraInfo.hasFlashUnit()) {
            runCatching { cam.cameraControl.enableTorch(torchEnabled) }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { boundCamera?.cameraControl?.enableTorch(false) }
            runCatching { cameraProvider?.unbindAll() }
            executor.shutdown()
        }
    }

    LaunchedEffect(cameraProvider, previewViewRef, useFrontCamera, lifecycleOwner) {
        val provider = cameraProvider ?: return@LaunchedEffect
        val previewView = previewViewRef ?: return@LaunchedEffect
        val mainExecutor = ContextCompat.getMainExecutor(previewView.context)

        val hasBack = runCatching { provider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) }.getOrDefault(false)
        val hasFront = runCatching { provider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) }.getOrDefault(false)
        latestOnCanFlip(hasBack && hasFront)

        val selector = when {
            useFrontCamera && hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
            !useFrontCamera && hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
            hasBack -> CameraSelector.DEFAULT_BACK_CAMERA
            hasFront -> CameraSelector.DEFAULT_FRONT_CAMERA
            else -> {
                latestOnUnavailable()
                return@LaunchedEffect
            }
        }

        val preview = Preview.Builder().build().also {
            it.surfaceProvider = previewView.surfaceProvider
        }
        val resolutionSelector = ResolutionSelector.Builder()
            .setResolutionStrategy(
                ResolutionStrategy(
                    Size(960, 720),
                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                )
            )
            .build()
        val analysis = ImageAnalysis.Builder()
            .setResolutionSelector(resolutionSelector)
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build()

        analysis.setAnalyzer(executor) { imageProxy ->
            try {
                if (!scanningFlag.get()) return@setAnalyzer
                val plane = imageProxy.planes.firstOrNull() ?: return@setAnalyzer
                val width = imageProxy.width
                val height = imageProxy.height
                val rowStride = plane.rowStride
                val buffer = plane.buffer
                buffer.rewind()
                val bytes = ByteArray(width * height)
                if (rowStride == width && buffer.remaining() >= bytes.size) {
                    buffer.get(bytes)
                } else {
                    val rowBuf = ByteArray(rowStride)
                    for (row in 0 until height) {
                        val copyLen = minOf(width, buffer.remaining())
                        if (row == height - 1) {
                            buffer.get(bytes, row * width, copyLen)
                        } else {
                            val rowRead = minOf(rowStride, buffer.remaining())
                            buffer.get(rowBuf, 0, rowRead)
                            System.arraycopy(rowBuf, 0, bytes, row * width, minOf(width, rowRead))
                        }
                    }
                }
                val source = PlanarYUVLuminanceSource(
                    bytes,
                    width,
                    height,
                    0,
                    0,
                    width,
                    height,
                    false
                )
                val bitmap = BinaryBitmap(HybridBinarizer(source))
                val result = runCatching { reader.decodeWithState(bitmap) }.getOrNull()
                if (result != null && result.text.isNotBlank()) {
                    val decoded = result.text
                    mainExecutor.execute {
                        latestOnQrDetected(decoded)
                    }
                }
            } finally {
                reader.reset()
                imageProxy.close()
            }
        }

        runCatching {
            provider.unbindAll()
            val cam = provider.bindToLifecycle(
                lifecycleOwner,
                selector,
                preview,
                analysis
            )
            boundCamera = cam
            val hasFlash = cam.cameraInfo.hasFlashUnit()
            latestOnTorchAvail(hasFlash)
            if (hasFlash) {
                cam.cameraControl.enableTorch(torchEnabled)
            }
        }.onFailure {
            latestOnUnavailable()
        }
    }

    Box(modifier = modifier.clip(RoundedCornerShape(if (showDefaultReticle) 20.dp else 0.dp))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                previewViewRef = previewView
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    val provider = runCatching { cameraProviderFuture.get() }.getOrNull()
                    if (provider != null) {
                        cameraProvider = provider
                    } else {
                        latestOnUnavailable()
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            }
        )

        if (showDefaultReticle) {
            Surface(
                modifier = Modifier
                    .size(200.dp)
                    .align(Alignment.Center)
                    .padding(4.dp),
                color = androidx.compose.ui.graphics.Color.Transparent,
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(2.dp, NeonPurple)
            ) {}
        }
    }
}

object QrBitmapGenerator {
    fun generate(content: String, sizePx: Int = 512): Bitmap? = runCatching {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
        val bmp = createBitmap(sizePx, sizePx)
        val bgColor = "#0D0A17".toColorInt()
        for (x in 0 until sizePx) {
            for (y in 0 until sizePx) {
                bmp[x, y] = if (matrix[x, y]) Color.WHITE else bgColor
            }
        }
        bmp
    }.getOrNull()
}

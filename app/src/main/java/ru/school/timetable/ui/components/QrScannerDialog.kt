package ru.school.timetable.ui.components

import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import ru.school.timetable.R
import ru.school.timetable.core.AppLog
import ru.school.timetable.data.WeekTemplatePayload
import ru.school.timetable.domain.qr.QrScheduleCodec
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Полноэкранный сканер QR-кода расписания. Камера привязывается только пока
 * диалог находится в композиции: при закрытии/распознавании use case'ы
 * немедленно отвязываются, а поток анализа останавливается.
 */
@Composable
fun QrScannerDialog(
    onDismiss: () -> Unit,
    onScanned: (WeekTemplatePayload) -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        QrScannerContent(onDismiss = onDismiss, onScanned = onScanned)
    }
}

@Composable
private fun QrScannerContent(
    onDismiss: () -> Unit,
    onScanned: (WeekTemplatePayload) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val currentOnScanned by rememberUpdatedState(onScanned)
    var cameraError by remember { mutableStateOf(false) }
    var invalidQr by remember { mutableStateOf(false) }
    val previewView = remember(context) {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView, context) {
        val released = AtomicBoolean(false)
        val delivered = AtomicBoolean(false)
        val invalidNotified = AtomicBoolean(false)
        val analysisExecutor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "timetable-qr-analyzer").apply { isDaemon = true }
        }
        var provider: ProcessCameraProvider? = null
        val analyzer = QrFrameAnalyzer(
            onPayload = { payload ->
                if (delivered.compareAndSet(false, true) && !released.get()) {
                    mainExecutor.execute {
                        if (!released.get()) currentOnScanned(payload)
                    }
                }
            },
            onInvalidQr = {
                if (invalidNotified.compareAndSet(false, true) && !released.get()) {
                    mainExecutor.execute {
                        if (!released.get()) invalidQr = true
                    }
                }
            },
        )
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener(
            {
                if (released.get()) return@addListener
                runCatching {
                    val cameraProvider = future.get()
                    provider = cameraProvider
                    val preview = Preview.Builder().build().apply {
                        setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val resolutionSelector = ResolutionSelector.Builder()
                        .setResolutionStrategy(
                            ResolutionStrategy(
                                android.util.Size(1280, 720),
                                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                            ),
                        )
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setResolutionSelector(resolutionSelector)
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    analysis.setAnalyzer(analysisExecutor, analyzer)
                    cameraProvider.unbindAll()
                    cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
                        preview,
                        analysis,
                    )
                }.onFailure { error ->
                    AppLog.w(TAG, "QR scanner camera initialization failed", error)
                    if (!released.get()) cameraError = true
                }
            },
            mainExecutor,
        )

        onDispose {
            released.set(true)
            runCatching { provider?.unbindAll() }
            runCatching { analysisExecutor.shutdownNow() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize(),
        )
        QrScannerFrame(modifier = Modifier.fillMaxSize())
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.qr_scan_button),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            TextButton(
                onClick = onDismiss,
                colors = ButtonDefaults.textButtonColors(contentColor = Color.White),
            ) {
                Text(stringResource(R.string.qr_close))
            }
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (cameraError) {
                Text(
                    text = stringResource(R.string.qr_scanner_unavailable),
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            } else {
                if (invalidQr) {
                    Text(
                        text = stringResource(R.string.qr_scanner_invalid),
                        color = Color(0xFFFFB4AB),
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                    )
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Text(
                        text = stringResource(R.string.qr_scanner_hint),
                        color = Color.White,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun QrScannerFrame(modifier: Modifier = Modifier) {
    val cornerRadius = 24.dp
    val strokeWidth = 3.dp
    Canvas(modifier = modifier) {
        val side = minOf(size.width, size.height) * 0.72f
        val left = (size.width - side) / 2f
        val top = (size.height - side) / 2f
        val scrim = Color.Black.copy(alpha = 0.45f)
        drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, top))
        drawRect(
            scrim,
            topLeft = Offset(0f, top + side),
            size = Size(size.width, size.height - top - side),
        )
        drawRect(scrim, topLeft = Offset(0f, top), size = Size(left, side))
        drawRect(
            scrim,
            topLeft = Offset(left + side, top),
            size = Size(size.width - left - side, side),
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(left, top),
            size = Size(side, side),
            cornerRadius = CornerRadius(cornerRadius.toPx()),
            style = Stroke(width = strokeWidth.toPx()),
        )
    }
}

/**
 * Покадровый анализ кадров CameraX через ZXing MultiFormatReader. Работает
 * только один кадр за раз (STRATEGY_KEEP_ONLY_LATEST), без таймеров и циклов.
 */
private class QrFrameAnalyzer(
    private val onPayload: (WeekTemplatePayload) -> Unit,
    private val onInvalidQr: () -> Unit,
) : ImageAnalysis.Analyzer {

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.CHARACTER_SET to "UTF-8",
            ),
        )
    }
    private var luminance = ByteArray(0)
    private var rotated = ByteArray(0)

    override fun analyze(image: ImageProxy) {
        try {
            val source = buildLuminanceSource(image) ?: return
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = try {
                reader.decodeWithState(bitmap)
            } catch (_: ReaderException) {
                null
            } finally {
                reader.reset()
            }
            if (result != null) {
                val payload = runCatching { QrScheduleCodec.decode(result.text) }.getOrNull()
                if (payload != null) {
                    onPayload(payload)
                } else {
                    onInvalidQr()
                }
            }
        } catch (error: Exception) {
            AppLog.w(TAG, "QR frame analysis failed", error)
        } finally {
            image.close()
        }
    }

    private fun buildLuminanceSource(image: ImageProxy): PlanarYUVLuminanceSource? {
        val plane = image.planes.firstOrNull() ?: return null
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        val size = width * height
        if (luminance.size < size) luminance = ByteArray(size)
        val buffer = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        buffer.position(0)
        if (pixelStride == 1 && rowStride == width) {
            buffer.get(luminance, 0, size)
        } else if (pixelStride == 1) {
            val row = ByteArray(width)
            var offset = 0
            for (y in 0 until height) {
                buffer.position(y * rowStride)
                buffer.get(row, 0, width)
                System.arraycopy(row, 0, luminance, offset, width)
                offset += width
            }
        } else {
            var offset = 0
            for (y in 0 until height) {
                val rowStart = y * rowStride
                for (x in 0 until width) {
                    luminance[offset++] = buffer.get(rowStart + x * pixelStride)
                }
            }
        }
        return when (image.imageInfo.rotationDegrees) {
            90 -> rotate90(width, height)
            180 -> rotate180(width, height)
            270 -> rotate270(width, height)
            else -> PlanarYUVLuminanceSource(
                luminance,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
        }
    }

    private fun rotate90(width: Int, height: Int): PlanarYUVLuminanceSource {
        val outWidth = height
        val outHeight = width
        val out = rotatedBuffer(width * height)
        for (y in 0 until height) {
            val srcRow = y * width
            for (x in 0 until width) {
                out[x * outWidth + (height - 1 - y)] = luminance[srcRow + x]
            }
        }
        return PlanarYUVLuminanceSource(out, outWidth, outHeight, 0, 0, outWidth, outHeight, false)
    }

    private fun rotate180(width: Int, height: Int): PlanarYUVLuminanceSource {
        val out = rotatedBuffer(width * height)
        for (y in 0 until height) {
            val srcRow = y * width
            val dstRow = (height - 1 - y) * width
            for (x in 0 until width) {
                out[dstRow + (width - 1 - x)] = luminance[srcRow + x]
            }
        }
        return PlanarYUVLuminanceSource(out, width, height, 0, 0, width, height, false)
    }

    private fun rotate270(width: Int, height: Int): PlanarYUVLuminanceSource {
        val outWidth = height
        val outHeight = width
        val out = rotatedBuffer(width * height)
        for (y in 0 until height) {
            val srcRow = y * width
            for (x in 0 until width) {
                out[(width - 1 - x) * outWidth + y] = luminance[srcRow + x]
            }
        }
        return PlanarYUVLuminanceSource(out, outWidth, outHeight, 0, 0, outWidth, outHeight, false)
    }

    private fun rotatedBuffer(size: Int): ByteArray {
        if (rotated.size < size) rotated = ByteArray(size)
        return rotated
    }

    private companion object {
        const val TAG = "QrScanner"
    }
}

private const val TAG = "QrScannerDialog"

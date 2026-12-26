package com.lankapos.app.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.ToneGenerator
import android.util.Size
import android.view.MotionEvent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.ZoomSuggestionOptions
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.delay
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/**
 * Feedback state displayed directly over the embedded live scanner strip
 * so the cashier ALWAYS sees the exact product name & price that just scanned.
 */
data class ScannerFeedbackBanner(
    val barcode: String,
    val title: String,
    val subtitle: String = "",
    val found: Boolean = true,
    val timestampMs: Long = System.currentTimeMillis()
)

private const val SCAN_COOLDOWN_MS = 2000L
private val ZOOM_STEPS = floatArrayOf(1.0f, 1.8f, 2.8f)

/**
 * Synthesized supermarket laser-scanner "Tick-Beep" sound engine (2550 Hz crisp attack + clean tail).
 * Plays on USAGE_MEDIA so the cashier hears a crisp loud "ටික්!" even if notification ringer is low.
 */
private object PosScannerSound {
    private const val SAMPLE_RATE = 44100
    private val soundExecutor = Executors.newSingleThreadExecutor()

    private val tickPcm: ShortArray by lazy {
        val durationMs = 68
        val totalSamples = (SAMPLE_RATE * durationMs) / 1000
        ShortArray(totalSamples) { i ->
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / totalSamples
            // Sharp crisp click attack (first 6ms) + clean high-pitched supermarket beep (2550 Hz)
            val attack = if (progress < 0.06) progress / 0.06 else 1.0
            val decay = if (progress > 0.65) (1.0 - (progress - 0.65) / 0.35).coerceAtLeast(0.0) else 1.0
            val tickClick = exp(-t * 220.0) * sin(2.0 * PI * 3600.0 * t) * 0.45
            val beepTone = sin(2.0 * PI * 2550.0 * t) * 0.85
            val sample = ((tickClick + beepTone) * attack * decay).coerceIn(-1.0, 1.0)
            (sample * Short.MAX_VALUE * 0.92).toInt().toShort()
        }
    }

    fun playTick() {
        soundExecutor.execute {
            val played = runCatching {
                val pcm = tickPcm
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(95L)
                runCatching { track.stop() }
                runCatching { track.release() }
                true
            }.getOrDefault(false)

            if (!played) {
                runCatching {
                    val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 100)
                    tg.startTone(ToneGenerator.TONE_PROP_BEEP, 80)
                    Thread.sleep(120L)
                    tg.release()
                }
            }
        }
    }
}

/**
 * Universal ML Kit scanner supporting EVERY 1D & 2D barcode format + ML Kit Auto-Zoom
 * for small or distant retail labels.
 */
private fun createUniversalScannerClient(
    onSuggestZoom: (Float) -> Boolean
): BarcodeScanner = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder()
        .setBarcodeFormats(Barcode.FORMAT_ALL_FORMATS)
        .setZoomSuggestionOptions(
            ZoomSuggestionOptions.Builder { zoomRatio ->
                onSuggestZoom(zoomRatio)
            }.setMaxSupportedZoomRatio(2.8f).build()
        )
        .build()
)

private fun createOfflineTextRecognizer(): TextRecognizer =
    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

private fun extractBarcodeValue(barcodes: List<Barcode>): String? =
    barcodes.firstNotNullOfOrNull { bc ->
        bc.rawValue?.trim()?.takeIf { it.isNotEmpty() }
            ?: bc.displayValue?.trim()?.takeIf { it.isNotEmpty() }
            ?: bc.rawBytes?.let { bytes ->
                String(bytes, Charsets.UTF_8).trim().takeIf { s ->
                    s.isNotEmpty() && s.all { ch -> ch.code in 32..126 }
                }
            }
    }

private fun applyCameraZoomSafe(camera: Camera?, requestedRatio: Float): Boolean {
    val cam = camera ?: return false
    val zoomState = cam.cameraInfo.zoomState.value ?: return false
    val clamped = requestedRatio.coerceIn(zoomState.minZoomRatio, minOf(zoomState.maxZoomRatio, 3.0f))
    if (abs(clamped - zoomState.zoomRatio) < 0.08f) return true
    cam.cameraControl.setZoomRatio(clamped)
    return true
}

@SuppressLint("ClickableViewAccessibility")
private fun attachTapAndCenterFocus(previewView: PreviewView, camera: Camera?) {
    if (camera == null) return
    // Trigger initial center-reticle AF/AE lock so close-up labels snap sharp immediately
    previewView.post {
        val w = previewView.width.toFloat().takeIf { it > 0f } ?: 1000f
        val h = previewView.height.toFloat().takeIf { it > 0f } ?: 1000f
        val centerPt = previewView.meteringPointFactory.createPoint(w * 0.5f, h * 0.5f)
        runCatching {
            camera.cameraControl.startFocusAndMetering(
                FocusMeteringAction.Builder(centerPt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                    .setAutoCancelDuration(3, TimeUnit.SECONDS)
                    .build()
            )
        }
    }
    // Allow tapping anywhere on the live camera to focus directly on tiny/glossy barcodes
    previewView.setOnTouchListener { v, event ->
        if (event.action == MotionEvent.ACTION_UP) {
            val pt = previewView.meteringPointFactory.createPoint(event.x, event.y)
            runCatching {
                camera.cameraControl.startFocusAndMetering(
                    FocusMeteringAction.Builder(pt, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                        .setAutoCancelDuration(3, TimeUnit.SECONDS)
                        .build()
                )
            }
            v.performClick()
        }
        true
    }
}

private fun buildHighResImageAnalysis(): ImageAnalysis {
    val resSelector = ResolutionSelector.Builder()
        .setResolutionStrategy(
            ResolutionStrategy(
                Size(1920, 1080),
                ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
            )
        )
        .build()
    return ImageAnalysis.Builder()
        .setResolutionSelector(resSelector)
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .build()
}

/**
 * Shared Dual-Engine + Offline Printed-Code OCR frame analyzer:
 * 1) Runs ML Kit (ALL_FORMATS + Auto-Zoom) on every frame.
 * 2) When ML Kit misses (every 3rd frame), runs ZXing 3.5.3 on copied Y-plane bytes
 *    (normal, 90-degree vertical, inverted white-on-black, glossy GlobalHistogram, RSS/GS1 DataBar).
 * 3) When user taps "123 Read Code", runs offline ML Kit Text Recognition on the current frame
 *    and extracts printed product/fake-barcode codes (e.g. "6 ZC8633 638ZC" -> "6ZC8633638ZC").
 */
private fun attachUniversalAnalyzer(
    analysis: ImageAnalysis,
    executor: ExecutorService,
    mainExecutor: Executor,
    scanner: BarcodeScanner,
    textRecognizer: TextRecognizer,
    closed: AtomicBoolean,
    isPausedProvider: () -> Boolean,
    nextScanAllowedAt: AtomicLong,
    ocrRequested: AtomicBoolean,
    onCodeDecoded: (code: String, fromOcr: Boolean) -> Unit,
    onOcrResultFeedback: (found: Boolean) -> Unit
) {
    val frameCounter = AtomicInteger(0)
    val zxingBusy = AtomicBoolean(false)

    analysis.setAnalyzer(executor) { imageProxy ->
        @SuppressLint("UnsafeOptInUsageError")
        val mediaImage = imageProxy.image
        val nowCheck = System.currentTimeMillis()
        val wantOcr = ocrRequested.compareAndSet(true, false)

        if (mediaImage == null || closed.get() || isPausedProvider() || (!wantOcr && nowCheck < nextScanAllowedAt.get())) {
            imageProxy.close()
            return@setAnalyzer
        }

        val rotation = imageProxy.imageInfo.rotationDegrees
        val img = InputImage.fromMediaImage(mediaImage, rotation)

        if (wantOcr) {
            val imgW = if (rotation == 90 || rotation == 270) imageProxy.height else imageProxy.width
            val imgH = if (rotation == 90 || rotation == 270) imageProxy.width else imageProxy.height
            val cx = imgW / 2f
            val cy = imgH / 2f

            textRecognizer.process(img)
                .addOnSuccessListener { visionText ->
                    val allLines = visionText.textBlocks.flatMap { it.lines }
                    // Prioritize lines closest to the aiming reticle center first
                    val sortedByCenter = allLines.sortedBy { line ->
                        val box = line.boundingBox
                        if (box == null) Float.MAX_VALUE
                        else {
                            val dx = box.exactCenterX() - cx
                            val dy = box.exactCenterY() - cy
                            dx * dx + dy * dy
                        }
                    }
                    val centerLines = sortedByCenter
                        .filter { line ->
                            val box = line.boundingBox ?: return@filter false
                            abs(box.exactCenterX() - cx) <= imgW * 0.42f &&
                                abs(box.exactCenterY() - cy) <= imgH * 0.38f
                        }
                        .map { it.text }

                    val extracted = UniversalBarcodeEngine.extractPrintedBarcodeCode(centerLines)
                        ?: UniversalBarcodeEngine.extractPrintedBarcodeCode(sortedByCenter.map { it.text })

                    if (!extracted.isNullOrEmpty() && !closed.get() && !isPausedProvider()) {
                        mainExecutor.execute { onOcrResultFeedback(true) }
                        onCodeDecoded(extracted, true)
                    } else {
                        mainExecutor.execute { onOcrResultFeedback(false) }
                    }
                }
                .addOnFailureListener {
                    mainExecutor.execute { onOcrResultFeedback(false) }
                }
                .addOnCompleteListener { imageProxy.close() }
            return@setAnalyzer
        }

        // Capture Y-plane bytes synchronously only on every 3rd frame for zero-stall ZXing fallback
        val frameIdx = frameCounter.incrementAndGet()
        val ySnapshot: ByteArray?
        val yWidth: Int
        val yHeight: Int
        if (frameIdx % 3 == 0 && !zxingBusy.get()) {
            val plane0 = imageProxy.planes[0]
            yWidth = imageProxy.width
            yHeight = imageProxy.height
            ySnapshot = runCatching {
                UniversalBarcodeEngine.copyYPlaneTightly(
                    plane0.buffer,
                    yWidth,
                    yHeight,
                    plane0.rowStride,
                    plane0.pixelStride
                )
            }.getOrNull()
        } else {
            ySnapshot = null
            yWidth = 0
            yHeight = 0
        }

        scanner.process(img)
            .addOnSuccessListener { barcodes ->
                val mlCode = extractBarcodeValue(barcodes)
                if (!mlCode.isNullOrEmpty() && !closed.get() && !isPausedProvider()) {
                    onCodeDecoded(mlCode, false)
                } else if (ySnapshot != null && !closed.get() && !isPausedProvider() && zxingBusy.compareAndSet(false, true)) {
                    executor.execute {
                        try {
                            if (!closed.get() && !isPausedProvider() && System.currentTimeMillis() >= nextScanAllowedAt.get()) {
                                val zxCode = UniversalBarcodeEngine.decodeYPlaneWithZxing(ySnapshot, yWidth, yHeight)
                                if (!zxCode.isNullOrEmpty() && !closed.get() && !isPausedProvider()) {
                                    onCodeDecoded(zxCode, false)
                                }
                            }
                        } finally {
                            zxingBusy.set(false)
                        }
                    }
                }
            }
            .addOnCompleteListener { imageProxy.close() }
    }
}

/**
 * Compact split-screen embedded live CameraX + Dual-Engine (ML Kit + ZXing) + Offline OCR scanner for ZELVO POS:
 * - Scans ALL standard 1D/2D barcodes INSTANTLY (EAN-13/8, UPC-A/E, Code-128/39/93, ITF, Codabar,
 *   GS1 DataBar/RSS, QR, DataMatrix, PDF417, Aztec, vertical & inverted white-on-black labels)
 * - Auto-Zoom + Full HD 1080p + Tap-to-Focus for tiny/glossy labels
 * - 1-Tap "123 Read Code" OCR button reads fake/decorative packaging codes (e.g. "6 ZC8633 638ZC") & torn labels!
 * - Enforces strict 2.0-second cooldown lock after each scan so accidental double/triple scans NEVER happen.
 */
@Composable
fun EmbeddedBarcodeScanner(
    modifier: Modifier = Modifier,
    isPaused: Boolean = false,
    feedback: ScannerFeedbackBanner? = null,
    onBarcodeDetected: (String) -> Unit,
    onOpenCatalog: () -> Unit,
    onAddUnknownBarcode: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalHapticFeedback.current

    var hasPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var zoomStepIdx by remember { mutableIntStateOf(0) }
    var soundOn by remember { mutableStateOf(true) }
    var ocrScanning by remember { mutableStateOf(false) }
    var ocrHintMsg by remember { mutableStateOf<String?>(null) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var cooldownEndsAt by remember { mutableLongStateOf(0L) }
    var cooldownRemainingMs by remember { mutableLongStateOf(0L) }

    val currentOnDetected by rememberUpdatedState(onBarcodeDetected)
    val currentPaused by rememberUpdatedState(isPaused)
    val currentSoundOn by rememberUpdatedState(soundOn)

    // Strict atomic 2.0s cooldown timestamp prevents concurrent frames from ever double-firing!
    val nextScanAllowedAt = remember { AtomicLong(0L) }
    val ocrRequested = remember { AtomicBoolean(false) }
    val closed = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val scanner = remember {
        createUniversalScannerClient { suggestedZoom ->
            mainExecutor.execute {
                applyCameraZoomSafe(camera, suggestedZoom)
            }
            true
        }
    }
    val textRecognizer = remember { createOfflineTextRecognizer() }

    // Smooth visual countdown progress bar during the 2.0-second lock
    LaunchedEffect(cooldownEndsAt) {
        if (cooldownEndsAt <= 0L) {
            cooldownRemainingMs = 0L
            return@LaunchedEffect
        }
        while (true) {
            val rem = (cooldownEndsAt - System.currentTimeMillis()).coerceAtLeast(0L)
            cooldownRemainingMs = rem
            if (rem <= 0L) break
            delay(50L)
        }
    }

    // Auto-clear temporary OCR status pill after 2.8 seconds
    LaunchedEffect(ocrHintMsg) {
        if (ocrHintMsg != null) {
            delay(2800L)
            ocrHintMsg = null
        }
    }

    // Auto-hide feedback banner after 3.2 seconds
    var showFeedback by remember { mutableStateOf(false) }
    LaunchedEffect(feedback?.timestampMs) {
        if (feedback != null) {
            showFeedback = true
            delay(3200L)
            showFeedback = false
        } else {
            showFeedback = false
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            closed.set(true)
            runCatching { cameraProviderRef?.unbindAll() }
            runCatching { scanner.close() }
            runCatching { textRecognizer.close() }
            executor.shutdown()
        }
    }

    val isCoolingDown = cooldownRemainingMs > 0L
    val cooldownFraction = (cooldownRemainingMs.toFloat() / SCAN_COOLDOWN_MS.toFloat()).coerceIn(0f, 1f)
    val activeZoomLabel = when (zoomStepIdx) {
        1 -> "1.8×"
        2 -> "2.8×"
        else -> "1×"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xFF090D16))
    ) {
        if (!hasPerm) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.QrCodeScanner, null, tint = Color(0xFF93C5FD), modifier = Modifier.size(36.dp))
                Text(
                    "Enable camera to scan barcodes & QR live",
                    color = Color.White,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                    ) {
                        Text("Allow Camera", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onOpenCatalog,
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                    ) {
                        Text("Catalog", color = Color.White, fontSize = 12.5.sp)
                    }
                }
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                    }
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                        val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
                        cameraProviderRef = provider
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = buildHighResImageAnalysis()

                        attachUniversalAnalyzer(
                            analysis = analysis,
                            executor = executor,
                            mainExecutor = mainExecutor,
                            scanner = scanner,
                            textRecognizer = textRecognizer,
                            closed = closed,
                            isPausedProvider = { currentPaused },
                            nextScanAllowedAt = nextScanAllowedAt,
                            ocrRequested = ocrRequested,
                            onCodeDecoded = { code, fromOcr ->
                                val now = System.currentTimeMillis()
                                val allowedAt = nextScanAllowedAt.get()
                                val canFire = if (fromOcr) {
                                    nextScanAllowedAt.set(now + SCAN_COOLDOWN_MS)
                                    true
                                } else {
                                    now >= allowedAt && nextScanAllowedAt.compareAndSet(allowedAt, now + SCAN_COOLDOWN_MS)
                                }
                                if (canFire) {
                                    val lockUntil = now + SCAN_COOLDOWN_MS
                                    if (currentSoundOn) PosScannerSound.playTick()
                                    mainExecutor.execute {
                                        if (!closed.get() && !currentPaused) {
                                            cooldownEndsAt = lockUntil
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            currentOnDetected(code)
                                        }
                                    }
                                }
                            },
                            onOcrResultFeedback = { found ->
                                ocrScanning = false
                                if (!found) {
                                    ocrHintMsg = "Hold the printed numbers inside the box & tap 123 again"
                                }
                            }
                        )

                        runCatching {
                            provider.unbindAll()
                            val boundCam = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                            camera = boundCam
                            attachTapAndCenterFocus(previewView, boundCam)
                        }
                    }, mainExecutor)
                    previewView
                }
            )

            // Subtle top & bottom gradient for sharp control readability
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.45f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.56f)
                            )
                        )
                    )
            )

            // Crisp corner-bracket aiming reticle + 2.0s visual cooldown bar
            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Canvas(modifier = Modifier.size(width = 236.dp, height = 106.dp)) {
                    val stroke = 3.4.dp.toPx()
                    val corner = 22.dp.toPx()
                    val color = when {
                        ocrScanning -> Color(0xFF38BDF8)
                        isCoolingDown && feedback?.found == false -> Color(0xFFF87171)
                        isCoolingDown -> Color(0xFF4ADE80)
                        else -> Color.White.copy(alpha = 0.92f)
                    }
                    // Top-left
                    drawLine(color, Offset(0f, corner), Offset(0f, 0f), stroke, StrokeCap.Round)
                    drawLine(color, Offset(0f, 0f), Offset(corner, 0f), stroke, StrokeCap.Round)
                    // Top-right
                    drawLine(color, Offset(size.width - corner, 0f), Offset(size.width, 0f), stroke, StrokeCap.Round)
                    drawLine(color, Offset(size.width, 0f), Offset(size.width, corner), stroke, StrokeCap.Round)
                    // Bottom-left
                    drawLine(color, Offset(0f, size.height - corner), Offset(0f, size.height), stroke, StrokeCap.Round)
                    drawLine(color, Offset(0f, size.height), Offset(corner, size.height), stroke, StrokeCap.Round)
                    // Bottom-right
                    drawLine(color, Offset(size.width - corner, size.height), Offset(size.width, size.height), stroke, StrokeCap.Round)
                    drawLine(color, Offset(size.width, size.height - corner), Offset(size.width, size.height), stroke, StrokeCap.Round)
                }

                if (isCoolingDown) {
                    Box(
                        modifier = Modifier
                            .width(160.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(cooldownFraction)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFF4ADE80))
                        )
                    }
                }
            }

            // Top bar: Left = Catalog switch pill + 123 Read Code OCR pill; Right = Sound + Zoom + Flash
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 9.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.58f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable(onClick = onOpenCatalog)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Default.GridView, null, tint = Color.White, modifier = Modifier.size(14.dp))
                            Text("Catalog", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    // 1-Tap Printed Code OCR Reader for fake/decorative/scratched barcodes (e.g. 6 ZC8633 638ZC)
                    Surface(
                        color = if (ocrScanning) Color(0xFF0284C7) else Color(0xFF065F46).copy(alpha = 0.88f),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.clickable(enabled = !ocrScanning) {
                            ocrScanning = true
                            ocrHintMsg = null
                            ocrRequested.set(true)
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (ocrScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = Color.White
                                )
                            } else {
                                Icon(Icons.Default.DocumentScanner, null, tint = Color(0xFFA7F3D0), modifier = Modifier.size(14.dp))
                            }
                            Text(
                                if (ocrScanning) "Reading..." else "123 Read",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { soundOn = !soundOn },
                        modifier = Modifier
                            .size(34.dp)
                            .background(Color.Black.copy(alpha = 0.58f), CircleShape)
                    ) {
                        Icon(
                            if (soundOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = "Scan Sound",
                            tint = if (soundOn) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                    Surface(
                        onClick = {
                            zoomStepIdx = (zoomStepIdx + 1) % ZOOM_STEPS.size
                            applyCameraZoomSafe(camera, ZOOM_STEPS[zoomStepIdx])
                        },
                        color = if (zoomStepIdx > 0) Color(0xFF1D4ED8).copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.58f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            activeZoomLabel,
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 7.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            torchOn = !torchOn
                            camera?.cameraControl?.enableTorch(torchOn)
                        },
                        modifier = Modifier
                            .size(34.dp)
                            .background(Color.Black.copy(alpha = 0.58f), CircleShape)
                    ) {
                        Icon(
                            if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "Flash",
                            tint = if (torchOn) Color(0xFFFACC15) else Color.White,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }

            // Bottom live feedback pill showing EXACT scanned item name, price & 2.0s lock countdown
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                if (ocrHintMsg != null) {
                    Surface(color = Color(0xFFD97706), shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = ocrHintMsg.orEmpty(),
                            color = Color.White,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    AnimatedVisibility(
                        visible = showFeedback && feedback != null,
                        enter = fadeIn(),
                        exit = fadeOut()
                    ) {
                        feedback?.let { fb ->
                            val secStr = if (isCoolingDown) {
                                val tenths = ((cooldownRemainingMs + 99L) / 100L)
                                "${tenths / 10}.${tenths % 10}s"
                            } else ""
                            Surface(
                                color = if (fb.found) Color(0xFF15803D) else Color(0xFFB91C1C),
                                shape = RoundedCornerShape(999.dp),
                                shadowElevation = 4.dp,
                                modifier = if (!fb.found && onAddUnknownBarcode != null) {
                                    Modifier.clickable { onAddUnknownBarcode(fb.barcode) }
                                } else Modifier
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Icon(
                                        if (fb.found) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                        null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (fb.subtitle.isNotBlank()) "${fb.title} • ${fb.subtitle}" else fb.title,
                                        color = Color.White,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (secStr.isNotEmpty() && fb.found) {
                                        Surface(color = Color.Black.copy(alpha = 0.25f), shape = RoundedCornerShape(999.dp)) {
                                            Text(
                                                text = secStr,
                                                color = Color.White,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (!fb.found && onAddUnknownBarcode != null) {
                                        Surface(color = Color.White.copy(alpha = 0.22f), shape = RoundedCornerShape(999.dp)) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(Icons.Default.Add, null, tint = Color.White, modifier = Modifier.size(13.dp))
                                                Text("Add", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (!showFeedback || feedback == null) {
                        Text(
                            text = "Tap to focus • Dual-Engine Scan • Fake/damaged? Tap 123 Read",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Full-screen Dual-Engine (ML Kit + ZXing) + Offline OCR barcode scanner dialog
 * used for Inventory product entry, Rapid Entry, Barcode Studio, and Tuition Gate Attendance.
 */
@Composable
fun BarcodeScannerDialog(
    continuousMode: Boolean = false,
    onBarcodeDetected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var hasPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        hasPerm = granted
    }
    LaunchedEffect(Unit) {
        if (!hasPerm) permLauncher.launch(Manifest.permission.CAMERA)
    }

    var camera by remember { mutableStateOf<Camera?>(null) }
    var torchOn by remember { mutableStateOf(false) }
    var zoomStepIdx by remember { mutableIntStateOf(0) }
    var lastScanLabel by remember { mutableStateOf("") }
    var ocrScanning by remember { mutableStateOf(false) }
    var ocrStatusMsg by remember { mutableStateOf<String?>(null) }

    val currentOnDetected by rememberUpdatedState(onBarcodeDetected)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentContinuous by rememberUpdatedState(continuousMode)

    val nextScanAllowedAt = remember { AtomicLong(0L) }
    val ocrRequested = remember { AtomicBoolean(false) }
    val closed = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val scanner = remember {
        createUniversalScannerClient { suggestedZoom ->
            mainExecutor.execute {
                applyCameraZoomSafe(camera, suggestedZoom)
            }
            true
        }
    }
    val textRecognizer = remember { createOfflineTextRecognizer() }

    LaunchedEffect(ocrStatusMsg) {
        if (ocrStatusMsg != null) {
            delay(2800L)
            ocrStatusMsg = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            closed.set(true)
            runCatching { scanner.close() }
            runCatching { textRecognizer.close() }
            executor.shutdown()
        }
    }

    val activeZoomLabel = when (zoomStepIdx) {
        1 -> "1.8×"
        2 -> "2.8×"
        else -> "1×"
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
            if (!hasPerm) {
                Column(
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Default.QrCodeScanner, null, tint = Color.White, modifier = Modifier.size(56.dp))
                    Text("Camera permission is required to scan barcodes", color = Color.White)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onDismiss) { Text("Cancel", color = Color.White) }
                        Button(onClick = { permLauncher.launch(Manifest.permission.CAMERA) }) { Text("Grant Camera") }
                    }
                }
            } else {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val previewView = PreviewView(ctx).apply {
                            scaleType = PreviewView.ScaleType.FILL_CENTER
                        }
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val analysis = buildHighResImageAnalysis()

                            attachUniversalAnalyzer(
                                analysis = analysis,
                                executor = executor,
                                mainExecutor = mainExecutor,
                                scanner = scanner,
                                textRecognizer = textRecognizer,
                                closed = closed,
                                isPausedProvider = { false },
                                nextScanAllowedAt = nextScanAllowedAt,
                                ocrRequested = ocrRequested,
                                onCodeDecoded = { code, fromOcr ->
                                    val now = System.currentTimeMillis()
                                    val allowedAt = nextScanAllowedAt.get()
                                    val canFire = if (fromOcr) {
                                        nextScanAllowedAt.set(now + SCAN_COOLDOWN_MS)
                                        true
                                    } else {
                                        now >= allowedAt && nextScanAllowedAt.compareAndSet(allowedAt, now + SCAN_COOLDOWN_MS)
                                    }
                                    if (canFire) {
                                        PosScannerSound.playTick()
                                        mainExecutor.execute {
                                            if (!closed.get()) {
                                                lastScanLabel = if (fromOcr) "$code (OCR)" else code
                                                currentOnDetected(code)
                                                if (!currentContinuous) {
                                                    closed.set(true)
                                                    currentOnDismiss()
                                                }
                                            }
                                        }
                                    }
                                },
                                onOcrResultFeedback = { found ->
                                    ocrScanning = false
                                    if (!found) {
                                        ocrStatusMsg = "Aim directly at the printed numbers under the barcode & tap Read Code"
                                    }
                                }
                            )

                            runCatching {
                                provider.unbindAll()
                                val boundCam = provider.bindToLifecycle(
                                    lifecycleOwner,
                                    CameraSelector.DEFAULT_BACK_CAMERA,
                                    preview,
                                    analysis
                                )
                                camera = boundCam
                                attachTapAndCenterFocus(previewView, boundCam)
                            }
                        }, mainExecutor)
                        previewView
                    }
                )

                // Clean aiming frame
                Box(
                    modifier = Modifier
                        .size(width = 290.dp, height = 165.dp)
                        .align(Alignment.Center)
                        .border(
                            2.5.dp,
                            if (ocrScanning) Color(0xFF38BDF8) else Color(0xFF60A5FA),
                            RoundedCornerShape(18.dp)
                        )
                )

                // Top bar controls
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(color = Color.Black.copy(alpha = 0.6f), shape = RoundedCornerShape(999.dp)) {
                        Text(
                            text = if (continuousMode) "Continuous Scan" else "Universal Scan",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Surface(
                            onClick = {
                                zoomStepIdx = (zoomStepIdx + 1) % ZOOM_STEPS.size
                                applyCameraZoomSafe(camera, ZOOM_STEPS[zoomStepIdx])
                            },
                            color = if (zoomStepIdx > 0) Color(0xFF1D4ED8) else Color.Black.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(999.dp)
                        ) {
                            Text(
                                activeZoomLabel,
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                            )
                        }
                        IconButton(
                            onClick = {
                                torchOn = !torchOn
                                camera?.cameraControl?.enableTorch(torchOn)
                            },
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff, "Torch", tint = if (torchOn) Color(0xFFFACC15) else Color.White)
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(Icons.Default.Close, "Close", tint = Color.White)
                        }
                    }
                }

                // Bottom feedback + 1-Tap Printed Code OCR Button
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (lastScanLabel.isNotBlank()) {
                        Surface(color = Color(0xFF16A34A), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                text = "Scanned: $lastScanLabel",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }
                    }
                    ocrStatusMsg?.let { msg ->
                        Surface(color = Color(0xFFD97706), shape = RoundedCornerShape(999.dp)) {
                            Text(
                                text = msg,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                            )
                        }
                    }

                    Button(
                        onClick = {
                            ocrScanning = true
                            ocrStatusMsg = null
                            ocrRequested.set(true)
                        },
                        enabled = !ocrScanning,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF047857), contentColor = Color.White),
                        shape = RoundedCornerShape(999.dp),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        if (ocrScanning) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text("Reading Printed Code...", fontWeight = FontWeight.ExtraBold)
                        } else {
                            Icon(Icons.Default.DocumentScanner, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("123 Read Printed Code (Fake / Damaged Barcode)", fontWeight = FontWeight.ExtraBold, fontSize = 12.5.sp)
                        }
                    }

                    Text(
                        text = "Tap screen to focus • Supports ALL 1D/2D, vertical & inverted barcodes",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

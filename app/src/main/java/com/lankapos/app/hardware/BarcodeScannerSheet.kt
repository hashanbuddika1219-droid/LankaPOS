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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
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
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.ZoomIn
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
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.delay
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.PI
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

private fun createRetailScannerClient() = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
            Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39,
            Barcode.FORMAT_CODE_93, Barcode.FORMAT_ITF,
            Barcode.FORMAT_CODABAR, Barcode.FORMAT_QR_CODE,
            Barcode.FORMAT_DATA_MATRIX, Barcode.FORMAT_PDF417, Barcode.FORMAT_AZTEC
        )
        .build()
)

/**
 * Compact split-screen embedded live CameraX + ML Kit barcode/QR scanner for ZELVO POS:
 * - Scans INSTANTLY (0ms delay) on barcode entry with loud crisp "ටික්!" beep + haptic pulse
 * - Enforces strict 2.0-second cooldown lock after each scan so accidental double/triple scans
 *   NEVER happen, while smoothly allowing intentional 2-second repeat scans for multi-qty!
 * - Shows animated green reticle + 2.0s countdown bar & exact scanned item name/price.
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
    var zoomed by remember { mutableStateOf(false) }
    var soundOn by remember { mutableStateOf(true) }
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var cooldownEndsAt by remember { mutableLongStateOf(0L) }
    var cooldownRemainingMs by remember { mutableLongStateOf(0L) }

    val currentOnDetected by rememberUpdatedState(onBarcodeDetected)
    val currentPaused by rememberUpdatedState(isPaused)
    val currentSoundOn by rememberUpdatedState(soundOn)

    // Strict atomic 2.0s cooldown timestamp prevents concurrent ML Kit frames from ever double-firing!
    val nextScanAllowedAt = remember { AtomicLong(0L) }
    val closed = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val scanner = remember { createRetailScannerClient() }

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
            executor.shutdown()
        }
    }

    val isCoolingDown = cooldownRemainingMs > 0L
    val cooldownFraction = (cooldownRemainingMs.toFloat() / SCAN_COOLDOWN_MS.toFloat()).coerceIn(0f, 1f)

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
                        val resSelector = ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(
                                    Size(1280, 720),
                                    ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER
                                )
                            )
                            .build()
                        val analysis = ImageAnalysis.Builder()
                            .setResolutionSelector(resSelector)
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()

                        analysis.setAnalyzer(executor) { imageProxy ->
                            @SuppressLint("UnsafeOptInUsageError")
                            val mediaImage = imageProxy.image
                            val nowCheck = System.currentTimeMillis()
                            if (mediaImage == null || closed.get() || currentPaused || nowCheck < nextScanAllowedAt.get()) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            val img = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                            scanner.process(img)
                                .addOnSuccessListener { barcodes ->
                                    val code = barcodes.firstNotNullOfOrNull { it.rawValue?.trim() }
                                    if (!code.isNullOrEmpty() && !closed.get() && !currentPaused) {
                                        val now = System.currentTimeMillis()
                                        val allowedAt = nextScanAllowedAt.get()
                                        if (now >= allowedAt && nextScanAllowedAt.compareAndSet(allowedAt, now + SCAN_COOLDOWN_MS)) {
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
                                    }
                                }
                                .addOnCompleteListener { imageProxy.close() }
                        }
                        runCatching {
                            provider.unbindAll()
                            camera = provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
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
                Canvas(modifier = Modifier.size(width = 230.dp, height = 104.dp)) {
                    val stroke = 3.4.dp.toPx()
                    val corner = 22.dp.toPx()
                    val color = when {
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

            // Top bar: Left = Catalog switch pill, Right = Sound + Zoom + Flash icon buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.58f),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.clickable(onClick = onOpenCatalog)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Default.GridView, null, tint = Color.White, modifier = Modifier.size(15.dp))
                        Text("Catalog", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    IconButton(
                        onClick = { soundOn = !soundOn },
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color.Black.copy(alpha = 0.58f), CircleShape)
                    ) {
                        Icon(
                            if (soundOn) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = "Scan Sound",
                            tint = if (soundOn) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.65f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            zoomed = !zoomed
                            camera?.cameraControl?.setZoomRatio(if (zoomed) 2.0f else 1.0f)
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color.Black.copy(alpha = 0.58f), CircleShape)
                    ) {
                        Icon(
                            Icons.Default.ZoomIn,
                            contentDescription = "Zoom",
                            tint = if (zoomed) Color(0xFF60A5FA) else Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            torchOn = !torchOn
                            camera?.cameraControl?.enableTorch(torchOn)
                        },
                        modifier = Modifier
                            .size(36.dp)
                            .background(Color.Black.copy(alpha = 0.58f), CircleShape)
                    ) {
                        Icon(
                            if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "Flash",
                            tint = if (torchOn) Color(0xFFFACC15) else Color.White,
                            modifier = Modifier.size(18.dp)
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
                        text = "Ready — hold barcode to scan (2s anti-double-scan)",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

/**
 * Full-screen ML Kit CameraX barcode scanner dialog used for single-shot scans
 * (such as Inventory product barcode entry).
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
    var zoomed by remember { mutableStateOf(false) }
    var lastScanLabel by remember { mutableStateOf("") }

    val currentOnDetected by rememberUpdatedState(onBarcodeDetected)
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentContinuous by rememberUpdatedState(continuousMode)

    val nextScanAllowedAt = remember { AtomicLong(0L) }
    val closed = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    val scanner = remember { createRetailScannerClient() }

    DisposableEffect(Unit) {
        onDispose {
            closed.set(true)
            runCatching { scanner.close() }
            executor.shutdown()
        }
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
                        val previewView = PreviewView(ctx)
                        val future = ProcessCameraProvider.getInstance(ctx)
                        future.addListener({
                            val provider = runCatching { future.get() }.getOrNull() ?: return@addListener
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val resSelector = ResolutionSelector.Builder()
                                .setResolutionStrategy(ResolutionStrategy(Size(1280, 720), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER))
                                .build()
                            val analysis = ImageAnalysis.Builder()
                                .setResolutionSelector(resSelector)
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()

                            analysis.setAnalyzer(executor) { imageProxy ->
                                @SuppressLint("UnsafeOptInUsageError")
                                val mediaImage = imageProxy.image
                                val nowCheck = System.currentTimeMillis()
                                if (mediaImage == null || closed.get() || nowCheck < nextScanAllowedAt.get()) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val img = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                scanner.process(img)
                                    .addOnSuccessListener { barcodes ->
                                        val code = barcodes.firstNotNullOfOrNull { it.rawValue?.trim() }
                                        if (!code.isNullOrEmpty() && !closed.get()) {
                                            val now = System.currentTimeMillis()
                                            val allowedAt = nextScanAllowedAt.get()
                                            if (now >= allowedAt && nextScanAllowedAt.compareAndSet(allowedAt, now + SCAN_COOLDOWN_MS)) {
                                                PosScannerSound.playTick()
                                                mainExecutor.execute {
                                                    if (!closed.get()) {
                                                        lastScanLabel = code
                                                        currentOnDetected(code)
                                                        if (!currentContinuous) {
                                                            closed.set(true)
                                                            currentOnDismiss()
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    .addOnCompleteListener { imageProxy.close() }
                            }
                            runCatching {
                                provider.unbindAll()
                                camera = provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                            }
                        }, mainExecutor)
                        previewView
                    }
                )

                // Clean aiming frame
                Box(
                    modifier = Modifier
                        .size(width = 280.dp, height = 160.dp)
                        .align(Alignment.Center)
                        .border(2.5.dp, Color(0xFF60A5FA), RoundedCornerShape(18.dp))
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
                            text = if (continuousMode) "Continuous Scan" else "Single Scan",
                            color = Color.White,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        IconButton(
                            onClick = {
                                zoomed = !zoomed
                                camera?.cameraControl?.setZoomRatio(if (zoomed) 2.0f else 1.0f)
                            },
                            modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), CircleShape)
                        ) {
                            Icon(Icons.Default.ZoomIn, "Zoom", tint = if (zoomed) Color(0xFF60A5FA) else Color.White)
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

                // Bottom feedback pill
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 28.dp),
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
                    Text(
                        text = "Point camera at EAN-13, UPC, Code-128 or QR barcode",
                        color = Color.White.copy(alpha = 0.85f),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

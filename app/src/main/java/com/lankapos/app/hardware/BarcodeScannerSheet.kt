package com.lankapos.app.hardware

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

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

private fun playScanBeep() {
    runCatching {
        val tg = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        tg.startTone(ToneGenerator.TONE_PROP_BEEP, 85)
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            runCatching { tg.release() }
        }, 180L)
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
 * Compact split-screen embedded live CameraX + ML Kit barcode/QR scanner for ZELVO POS.
 * Sits cleanly in the top strip while the Current Active Order stays clearly visible underneath!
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
    var cameraProviderRef by remember { mutableStateOf<ProcessCameraProvider?>(null) }

    val currentOnDetected by rememberUpdatedState(onBarcodeDetected)
    val currentPaused by rememberUpdatedState(isPaused)

    val lastCode = remember { AtomicReference("") }
    val lastTime = remember { AtomicLong(0L) }
    val closed = remember { AtomicBoolean(false) }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val scanner = remember { createRetailScannerClient() }

    // Auto-hide feedback banner after 3.5 seconds
    var showFeedback by remember { mutableStateOf(false) }
    LaunchedEffect(feedback?.timestampMs) {
        if (feedback != null) {
            showFeedback = true
            kotlinx.coroutines.delay(3500L)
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
                            if (mediaImage == null || closed.get() || currentPaused) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            val img = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                            scanner.process(img)
                                .addOnSuccessListener { barcodes ->
                                    val code = barcodes.firstNotNullOfOrNull { it.rawValue?.trim() }
                                    if (!code.isNullOrEmpty() && !closed.get() && !currentPaused) {
                                        val now = System.currentTimeMillis()
                                        val prevCode = lastCode.get()
                                        val prevTime = lastTime.get()
                                        // Prevent accidental duplicate frames of the same item while allowing instant scans of different items
                                        if (code != prevCode || (now - prevTime) > 1350L) {
                                            lastCode.set(code)
                                            lastTime.set(now)
                                            mainExecutor.execute {
                                                if (!closed.get() && !currentPaused) {
                                                    playScanBeep()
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

            // Subtle dark vignette at top & bottom edges for crystal-clear control legibility
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Black.copy(alpha = 0.45f),
                                Color.Transparent,
                                Color.Transparent,
                                Color.Black.copy(alpha = 0.52f)
                            )
                        )
                    )
            )

            // Crisp corner-bracket aiming reticle
            Canvas(
                modifier = Modifier
                    .size(width = 230.dp, height = 112.dp)
                    .align(Alignment.Center)
            ) {
                val stroke = 3.2.dp.toPx()
                val corner = 22.dp.toPx()
                val color = if (showFeedback && feedback?.found == true) Color(0xFF4ADE80) else Color.White.copy(alpha = 0.92f)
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

            // Top bar: Left = Catalog switch pill, Right = Zoom + Flash icon buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .align(Alignment.TopCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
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

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconButton(
                        onClick = {
                            zoomed = !zoomed
                            camera?.cameraControl?.setZoomRatio(if (zoomed) 2.0f else 1.0f)
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    ) {
                        Icon(
                            Icons.Default.ZoomIn,
                            contentDescription = "Zoom",
                            tint = if (zoomed) Color(0xFF60A5FA) else Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            torchOn = !torchOn
                            camera?.cameraControl?.enableTorch(torchOn)
                        },
                        modifier = Modifier
                            .size(38.dp)
                            .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    ) {
                        Icon(
                            if (torchOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                            contentDescription = "Flash",
                            tint = if (torchOn) Color(0xFFFACC15) else Color.White,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Bottom live feedback pill showing EXACT scanned item name & price (or Add button if unknown)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showFeedback && feedback != null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    feedback?.let { fb ->
                        Surface(
                            color = if (fb.found) Color(0xFF15803D) else Color(0xFFB91C1C),
                            shape = RoundedCornerShape(999.dp),
                            shadowElevation = 4.dp,
                            modifier = if (!fb.found && onAddUnknownBarcode != null) {
                                Modifier.clickable { onAddUnknownBarcode(fb.barcode) }
                            } else Modifier
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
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
                        text = "Scan barcode or QR — items appear below",
                        color = Color.White.copy(alpha = 0.85f),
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

    val lastCode = remember { AtomicReference("") }
    val lastTime = remember { AtomicLong(0L) }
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
                                if (mediaImage == null || closed.get()) {
                                    imageProxy.close()
                                    return@setAnalyzer
                                }
                                val img = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                scanner.process(img)
                                    .addOnSuccessListener { barcodes ->
                                        val code = barcodes.firstNotNullOfOrNull { it.rawValue?.trim() }
                                        if (!code.isNullOrEmpty() && !closed.get()) {
                                            val now = System.currentTimeMillis()
                                            val prevCode = lastCode.get()
                                            val prevTime = lastTime.get()
                                            if (code != prevCode || (now - prevTime) > 1300L) {
                                                lastCode.set(code)
                                                lastTime.set(now)
                                                mainExecutor.execute {
                                                    if (!closed.get()) {
                                                        playScanBeep()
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

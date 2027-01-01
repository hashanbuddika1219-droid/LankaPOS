package com.lankapos.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.lankapos.app.BuildConfig
import com.lankapos.app.R
import com.lankapos.app.core.AppUpdateInfo
import com.lankapos.app.core.AppUpdateManager
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.AppUpdateUiState

private val UpdateNavyDeep = Color(0xFF061B54)
private val UpdateNavyMid = Color(0xFF0A2A7A)
private val UpdateBlueBright = Color(0xFF0A66FF)
private val UpdateBlueElectric = Color(0xFF1D4ED8)
private val UpdateCyanGlow = Color(0xFF5CE1FF)

private fun formatMb(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

/**
 * Compact Dashboard banner shown when an update is available and the popup was temporarily closed.
 */
@Composable
fun DashboardUpdateBanner(
    info: AppUpdateInfo,
    onOpenUpdate: () -> Unit
) {
    Surface(
        onClick = onOpenUpdate,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .background(
                        Brush.linearGradient(listOf(UpdateBlueBright, UpdateNavyMid)),
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Sync, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "BILLQIVA v${info.versionName} Update Ready",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.5.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "100% Data Safe • Tap to Update Now",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Surface(color = UpdateBlueBright, shape = RoundedCornerShape(999.dp)) {
                Text(
                    "Update",
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/**
 * Premium BILLQIVA "New Update" Modal Card — shown every time the user enters the app
 * until they update to the latest release, with live in-button % progress loading and
 * 100% zero-data-loss in-place installation.
 */
@Composable
fun AppUpdateDialog(
    state: AppUpdateUiState,
    onStartUpdate: (AppUpdateInfo) -> Unit,
    onInstallVerifiedApk: (String) -> Unit,
    onDismissOptional: (AppUpdateInfo) -> Unit,
    onDismissError: () -> Unit
) {
    val context = LocalContext.current

    val shouldShow = when (state) {
        is AppUpdateUiState.Available -> state.showDialog || state.info.isMandatory
        is AppUpdateUiState.BackingUpData,
        is AppUpdateUiState.Downloading,
        is AppUpdateUiState.NeedsInstallPermission,
        is AppUpdateUiState.ReadyToInstall,
        is AppUpdateUiState.Failed -> true
        else -> false
    }
    if (!shouldShow) return

    val info: AppUpdateInfo? = when (state) {
        is AppUpdateUiState.Available -> state.info
        is AppUpdateUiState.BackingUpData -> state.info
        is AppUpdateUiState.Downloading -> state.info
        is AppUpdateUiState.NeedsInstallPermission -> state.info
        is AppUpdateUiState.ReadyToInstall -> state.info
        is AppUpdateUiState.Failed -> state.info
        else -> null
    }
    val mandatory = info?.isMandatory == true
    val isBusy = state is AppUpdateUiState.BackingUpData || state is AppUpdateUiState.Downloading
    val canDismiss = when (state) {
        is AppUpdateUiState.Available -> !mandatory
        is AppUpdateUiState.Failed -> !mandatory
        is AppUpdateUiState.ReadyToInstall -> !mandatory
        is AppUpdateUiState.NeedsInstallPermission -> !mandatory
        else -> false
    }

    // Unified 0..100% progress inside the Update Now button
    val rawPercent: Int = when (state) {
        is AppUpdateUiState.BackingUpData -> state.progressPercent.coerceIn(5, 19)
        is AppUpdateUiState.Downloading -> {
            if (state.totalBytes > 0L) {
                val dlFrac = (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                (20 + (dlFrac * 78f).toInt()).coerceIn(20, 98)
            } else {
                55
            }
        }
        is AppUpdateUiState.ReadyToInstall -> 100
        else -> 0
    }
    val animatedProgress by animateFloatAsState(
        targetValue = (rawPercent / 100f).coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "updateBtnFill"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "updateSpin")
    val spinAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1050, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "spin"
    )

    Dialog(
        onDismissRequest = {
            if (canDismiss) {
                when (state) {
                    is AppUpdateUiState.Available -> onDismissOptional(state.info)
                    is AppUpdateUiState.Failed -> onDismissError()
                    is AppUpdateUiState.ReadyToInstall -> onDismissOptional(state.info)
                    is AppUpdateUiState.NeedsInstallPermission -> onDismissOptional(state.info)
                    else -> Unit
                }
            }
        },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = canDismiss,
            usePlatformDefaultWidth = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .shadow(22.dp, RoundedCornerShape(28.dp), ambientColor = UpdateBlueBright, spotColor = UpdateBlueBright)
                    .clip(RoundedCornerShape(28.dp))
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(Color(0xFFFFFFFF), Color(0xFFF3F8FF), Color(0xFFE7F0FF))
                        )
                    )
                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(28.dp))
            ) {
                // Subtle diagonal radiant sheen + bottom curved royal-blue wave
                Canvas(modifier = Modifier.matchParentSize()) {
                    val w = size.width
                    val h = size.height

                    // Soft radial blue glow top-right behind megaphone
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(Color(0x332563EB), Color.Transparent),
                            center = Offset(w * 0.82f, h * 0.24f),
                            radius = w * 0.56f
                        ),
                        radius = w * 0.56f,
                        center = Offset(w * 0.82f, h * 0.24f)
                    )

                    // Subtle diagonal glass highlight stripe
                    val stripe = Path().apply {
                        moveTo(w * 0.42f, 0f)
                        lineTo(w * 0.68f, 0f)
                        lineTo(w * 0.26f, h * 0.52f)
                        lineTo(0f, h * 0.52f)
                        close()
                    }
                    drawPath(stripe, color = Color(0x16FFFFFF))

                    // Upper bright blue wave accent at bottom
                    val waveTopY = h * 0.755f
                    val backWave = Path().apply {
                        moveTo(0f, waveTopY - 12f)
                        cubicTo(
                            w * 0.28f, waveTopY + 46f,
                            w * 0.66f, waveTopY - 42f,
                            w, waveTopY - 10f
                        )
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(
                        path = backWave,
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF0072FF), Color(0xFF1D4ED8), Color(0xFF0062FF))
                        )
                    )

                    // Main deep-navy foreground curved wave
                    val frontWave = Path().apply {
                        moveTo(0f, waveTopY + 12f)
                        cubicTo(
                            w * 0.30f, waveTopY + 58f,
                            w * 0.70f, waveTopY - 22f,
                            w, waveTopY + 10f
                        )
                        lineTo(w, h)
                        lineTo(0f, h)
                        close()
                    }
                    drawPath(
                        path = frontWave,
                        brush = Brush.verticalGradient(
                            colors = listOf(Color(0xFF06256D), Color(0xFF041442)),
                            startY = waveTopY,
                            endY = h
                        )
                    )
                }

                // Foreground card content
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Top Hero Zone: Brand Logo + Megaphone + Close X
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 16.dp, top = 16.dp)
                    ) {
                        // Top-right Close (X) button
                        if (canDismiss) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(UpdateNavyDeep)
                                    .clickable {
                                        when (state) {
                                            is AppUpdateUiState.Available -> onDismissOptional(state.info)
                                            is AppUpdateUiState.Failed -> onDismissError()
                                            is AppUpdateUiState.ReadyToInstall -> onDismissOptional(state.info)
                                            is AppUpdateUiState.NeedsInstallPermission -> onDismissOptional(state.info)
                                            else -> Unit
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Close,
                                    contentDescription = "Close",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Left: BILLQIVA Logo + Wordmark + Tilted "New / Update" Ribbons
                            Column(
                                modifier = Modifier.weight(1.18f),
                                horizontalAlignment = Alignment.Start
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Image(
                                        painter = painterResource(R.drawable.zelvo_logo),
                                        contentDescription = "BILLQIVA",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .border(1.dp, Color(0xFFD6E4FA), RoundedCornerShape(12.dp))
                                    )
                                    Column {
                                        Text(
                                            text = buildAnnotatedString {
                                                withStyle(SpanStyle(color = UpdateNavyDeep, fontWeight = FontWeight.Black)) {
                                                    append("BILL")
                                                }
                                                withStyle(SpanStyle(color = UpdateBlueBright, fontWeight = FontWeight.Black)) {
                                                    append("Q")
                                                }
                                                withStyle(SpanStyle(color = UpdateNavyDeep, fontWeight = FontWeight.Black)) {
                                                    append("IVA")
                                                }
                                            },
                                            fontSize = 21.sp,
                                            letterSpacing = 0.5.sp,
                                            lineHeight = 22.sp
                                        )
                                        Text(
                                            text = "— All Business. One System. —",
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF334155),
                                            maxLines = 1
                                        )
                                    }
                                }

                                Spacer(Modifier.height(14.dp))

                                // Stacked Tilted "New" + "Update" Glossy Ribbons
                                Box(modifier = Modifier.padding(start = 2.dp)) {
                                    Column(verticalArrangement = Arrangement.spacedBy((-6).dp)) {
                                        Box(
                                            modifier = Modifier
                                                .rotate(-3f)
                                                .shadow(8.dp, RoundedCornerShape(12.dp), ambientColor = UpdateBlueBright, spotColor = UpdateBlueBright)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(Color(0xFF007BFF), Color(0xFF1D4ED8))
                                                    )
                                                )
                                                .border(1.dp, Color(0x9993C5FD), RoundedCornerShape(12.dp))
                                                .padding(horizontal = 18.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "New",
                                                color = Color.White,
                                                fontSize = 26.sp,
                                                fontWeight = FontWeight.Black,
                                                fontStyle = FontStyle.Italic,
                                                letterSpacing = (-0.5).sp
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .padding(start = 14.dp)
                                                .rotate(-3f)
                                                .shadow(10.dp, RoundedCornerShape(12.dp), ambientColor = UpdateNavyDeep, spotColor = UpdateNavyDeep)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(
                                                    Brush.horizontalGradient(
                                                        listOf(Color(0xFF061E5B), Color(0xFF0E3FA9))
                                                    )
                                                )
                                                .border(1.dp, Color(0x7760A5FA), RoundedCornerShape(12.dp))
                                                .padding(horizontal = 20.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = "Update",
                                                color = Color.White,
                                                fontSize = 26.sp,
                                                fontWeight = FontWeight.Black,
                                                fontStyle = FontStyle.Italic,
                                                letterSpacing = (-0.5).sp
                                            )
                                        }
                                    }
                                }
                            }

                            // Right: Crisp 3D-Styled Glossy Blue Megaphone Vector
                            Box(
                                modifier = Modifier
                                    .weight(0.82f)
                                    .padding(top = 26.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                GlossyMegaphoneGraphic(modifier = Modifier.size(124.dp))
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Version & 100% Data Safe Pill
                    if (info != null) {
                        val dlSize = info.effectiveDownloadBytes
                        val pillText = buildString {
                            append("v${BuildConfig.VERSION_NAME} → v${info.versionName}")
                            if (dlSize > 0L) {
                                append(if (info.isDeltaPatch) "  •  ⚡ ${formatMb(dlSize)}" else "  •  ${formatMb(dlSize)}")
                            }
                            append("  •  100% Data Safe")
                        }
                        Surface(
                            color = Color(0xFFE0ECFF),
                            shape = RoundedCornerShape(999.dp),
                            border = BorderStroke(1.dp, Color(0xFFBFD7FF)),
                            modifier = Modifier.padding(horizontal = 18.dp)
                        ) {
                            Text(
                                text = pillText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = UpdateNavyMid,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Bold Italic Tagline + Curved Blue Accent Swoosh
                    Column(
                        modifier = Modifier.padding(horizontal = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "A Better & Smarter Experience\nfor Your Business!",
                            color = UpdateNavyDeep,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontStyle = FontStyle.Italic,
                            textAlign = TextAlign.Center,
                            lineHeight = 21.sp
                        )
                        Canvas(
                            modifier = Modifier
                                .width(150.dp)
                                .height(6.dp)
                                .padding(top = 2.dp)
                        ) {
                            val swoosh = Path().apply {
                                moveTo(0f, size.height)
                                quadraticTo(size.width * 0.5f, 0f, size.width, size.height * 0.65f)
                            }
                            drawPath(
                                swoosh,
                                brush = Brush.horizontalGradient(listOf(UpdateBlueBright, UpdateCyanGlow, Color.Transparent)),
                                style = Stroke(width = 3.2f, cap = StrokeCap.Round)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Frosted White 4-Feature Strip (Improved Performance | Enhanced Security | New Features | Bug Fixes)
                    Surface(
                        color = Color.White.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFFD5E4FA)),
                        shadowElevation = 2.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 11.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            FeatureStripItem(Icons.Default.RocketLaunch, "Improved\nPerformance", Modifier.weight(1f))
                            FeatureDivider()
                            FeatureStripItem(Icons.Default.VerifiedUser, "Enhanced\nSecurity", Modifier.weight(1f))
                            FeatureDivider()
                            FeatureStripItem(Icons.Default.Star, "New\nFeatures", Modifier.weight(1f))
                            FeatureDivider()
                            FeatureStripItem(Icons.Default.BugReport, "Bug Fixes", Modifier.weight(1f))
                        }
                    }

                    // Contextual Status / Error / Permission Hint right above the Update Button
                    when (state) {
                        is AppUpdateUiState.NeedsInstallPermission -> {
                            Surface(
                                color = Color(0xFFFFFBEB),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFFF59E0B)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                            ) {
                                Text(
                                    text = "1-Time Permission: Tap the button below and enable 'Allow from this source' — BILLQIVA will install immediately!",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF92400E),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        is AppUpdateUiState.Failed -> {
                            Surface(
                                color = Color(0xFFFEF2F2),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, top = 10.dp)
                            ) {
                                Text(
                                    text = state.message,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = RoseDanger,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                        else -> Unit
                    }

                    Spacer(Modifier.height(18.dp))

                    // Glowing Pill "Update Now" Button WITH In-Button Live % Progress Fill!
                    val btnLabel: String = when (state) {
                        is AppUpdateUiState.Available -> "Update Now"
                        is AppUpdateUiState.BackingUpData -> "Preparing... $rawPercent%"
                        is AppUpdateUiState.Downloading -> {
                            val mbInfo = if (state.totalBytes > 0L) {
                                " (${formatMb(state.downloadedBytes)}/${formatMb(state.totalBytes)})"
                            } else ""
                            "Updating... $rawPercent%$mbInfo"
                        }
                        is AppUpdateUiState.NeedsInstallPermission -> "Allow Updates (1-Time)"
                        is AppUpdateUiState.ReadyToInstall -> "Install Now • 100%"
                        is AppUpdateUiState.Failed -> "Retry Update"
                        else -> "Update Now"
                    }

                    val buttonEnabled = !isBusy
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp)
                            .height(54.dp)
                            .shadow(14.dp, RoundedCornerShape(999.dp), ambientColor = UpdateCyanGlow, spotColor = UpdateCyanGlow)
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (isBusy) {
                                    Brush.horizontalGradient(listOf(Color(0xFF041645), Color(0xFF08266E)))
                                } else {
                                    Brush.verticalGradient(listOf(Color(0xFF0D7BFF), Color(0xFF0A43C4), Color(0xFF062578)))
                                }
                            )
                            .border(
                                width = 2.dp,
                                brush = Brush.horizontalGradient(listOf(Color(0xFF93D5FF), Color(0xFFFFFFFF), Color(0xFF60B5FF))),
                                shape = RoundedCornerShape(999.dp)
                            )
                            .clickable(enabled = buttonEnabled) {
                                when (state) {
                                    is AppUpdateUiState.Available -> onStartUpdate(state.info)
                                    is AppUpdateUiState.NeedsInstallPermission -> {
                                        runCatching {
                                            context.startActivity(AppUpdateManager.buildManageUnknownSourcesIntent(context))
                                        }
                                    }
                                    is AppUpdateUiState.ReadyToInstall -> onInstallVerifiedApk(state.apkPath)
                                    is AppUpdateUiState.Failed -> {
                                        if (state.info != null) onStartUpdate(state.info) else onDismissError()
                                    }
                                    else -> Unit
                                }
                            }
                    ) {
                        // Live left-to-right glowing % fill right inside the button!
                        if (isBusy || state is AppUpdateUiState.ReadyToInstall) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(animatedProgress.coerceAtLeast(0.06f))
                                    .background(
                                        Brush.horizontalGradient(
                                            colors = if (state is AppUpdateUiState.ReadyToInstall) {
                                                listOf(Color(0xFF10B981), Color(0xFF059669))
                                            } else {
                                                listOf(Color(0xFF00B4FF), Color(0xFF0A66FF), Color(0xFF2563EB))
                                            }
                                        )
                                    )
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 18.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = when (state) {
                                    is AppUpdateUiState.NeedsInstallPermission -> Icons.Default.SettingsApplications
                                    is AppUpdateUiState.ReadyToInstall -> Icons.Default.CheckCircle
                                    else -> Icons.Default.Sync
                                },
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier
                                    .size(23.dp)
                                    .rotate(if (isBusy) spinAngle else 0f)
                            )
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .width(1.5.dp)
                                    .height(22.dp)
                                    .background(Color.White.copy(alpha = 0.55f))
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = btnLabel,
                                color = Color.White,
                                fontSize = if (btnLabel.length > 20) 14.5.sp else 18.sp,
                                fontWeight = FontWeight.ExtraBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum")
                            )
                        }
                    }

                    // Live subtle backup/step sub-status while updating (or browser fallback on error)
                    if (isBusy) {
                        val subStatus = when (state) {
                            is AppUpdateUiState.BackingUpData -> state.stepLabel
                            is AppUpdateUiState.Downloading -> state.backupStatus.ifBlank { "100% Data-Safe In-Place Update..." }
                            else -> ""
                        }
                        if (subStatus.isNotBlank()) {
                            Text(
                                text = subStatus,
                                color = Color(0xFFBAE6FD),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 7.dp, start = 20.dp, end = 20.dp)
                            )
                        }
                    } else if (state is AppUpdateUiState.Failed && state.info != null) {
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(state.info.apkUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                }
                            },
                            contentPadding = PaddingValues(vertical = 2.dp, horizontal = 10.dp)
                        ) {
                            Text(
                                "Download via Browser instead →",
                                color = Color(0xFF93C5FD),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Footer Caption on the Dark Navy Wave
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 18.dp, top = 11.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.45f))
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Keep Your BILLQIVA App Up to Date\nfor a Smooth Business Journey!",
                            color = Color.White.copy(alpha = 0.94f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontStyle = FontStyle.Italic,
                            textAlign = TextAlign.Center,
                            lineHeight = 15.sp,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .width(20.dp)
                                .height(1.dp)
                                .background(Color.White.copy(alpha = 0.45f))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FeatureStripItem(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = UpdateBlueBright,
            modifier = Modifier.size(23.dp)
        )
        Text(
            text = label,
            color = UpdateNavyDeep,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            lineHeight = 12.5.sp,
            maxLines = 2
        )
    }
}

@Composable
private fun FeatureDivider() {
    Box(
        modifier = Modifier
            .padding(top = 8.dp)
            .width(1.dp)
            .height(34.dp)
            .background(Color(0xFFD5E4FA))
    )
}

/**
 * Crisp 3D-shaded Glossy Blue & White Megaphone with 3 radiant sound rays
 * matching the BILLQIVA New Update card identity.
 */
@Composable
private fun GlossyMegaphoneGraphic(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // 3 Electric Blue Sound Rays (left of bell)
        val rayBrush = Brush.linearGradient(listOf(Color(0xFF0096FF), Color(0xFF1D4ED8)))
        val ray1 = Path().apply {
            moveTo(w * 0.08f, h * 0.22f)
            lineTo(w * 0.30f, h * 0.31f)
            lineTo(w * 0.27f, h * 0.37f)
            lineTo(w * 0.05f, h * 0.29f)
            close()
        }
        val ray2 = Path().apply {
            moveTo(w * 0.02f, h * 0.42f)
            lineTo(w * 0.25f, h * 0.44f)
            lineTo(w * 0.25f, h * 0.50f)
            lineTo(w * 0.02f, h * 0.49f)
            close()
        }
        val ray3 = Path().apply {
            moveTo(w * 0.08f, h * 0.62f)
            lineTo(w * 0.27f, h * 0.56f)
            lineTo(w * 0.30f, h * 0.61f)
            lineTo(w * 0.11f, h * 0.68f)
            close()
        }
        drawPath(ray1, brush = rayBrush)
        drawPath(ray2, brush = rayBrush)
        drawPath(ray3, brush = rayBrush)

        // Megaphone Handle (angled blue grip)
        rotate(degrees = 18f, pivot = Offset(w * 0.68f, h * 0.72f)) {
            drawRoundRect(
                brush = Brush.linearGradient(listOf(Color(0xFF0A66FF), Color(0xFF062578))),
                topLeft = Offset(w * 0.60f, h * 0.58f),
                size = Size(w * 0.14f, h * 0.32f),
                cornerRadius = CornerRadius(12f, 12f)
            )
        }

        // White Glossy Cone Body
        val cone = Path().apply {
            moveTo(w * 0.44f, h * 0.18f)
            lineTo(w * 0.87f, h * 0.35f)
            lineTo(w * 0.82f, h * 0.66f)
            lineTo(w * 0.40f, h * 0.74f)
            close()
        }
        drawPath(
            cone,
            brush = Brush.verticalGradient(
                colors = listOf(Color(0xFFFFFFFF), Color(0xFFE2EEFF), Color(0xFFCBD9F0)),
                startY = h * 0.18f,
                endY = h * 0.74f
            )
        )

        // Back Blue Cap
        drawOval(
            brush = Brush.linearGradient(listOf(Color(0xFF1D4ED8), Color(0xFF061B54))),
            topLeft = Offset(w * 0.77f, h * 0.35f),
            size = Size(w * 0.18f, h * 0.30f)
        )

        // Outer Glossy Blue Bell Rim
        drawOval(
            brush = Brush.linearGradient(listOf(Color(0xFF0096FF), Color(0xFF0A43C4), Color(0xFF062066))),
            topLeft = Offset(w * 0.25f, h * 0.15f),
            size = Size(w * 0.34f, h * 0.62f)
        )

        // Inner Deep Blue Cone Mouth
        drawOval(
            brush = Brush.radialGradient(
                colors = listOf(Color(0xFF021A5E), Color(0xFF0A54E8)),
                center = Offset(w * 0.43f, h * 0.46f),
                radius = w * 0.26f
            ),
            topLeft = Offset(w * 0.29f, h * 0.20f),
            size = Size(w * 0.26f, h * 0.52f)
        )

        // Inner White Speaker Diffuser Cap
        drawOval(
            brush = Brush.linearGradient(listOf(Color.White, Color(0xFFD6E6FF))),
            topLeft = Offset(w * 0.38f, h * 0.38f),
            size = Size(w * 0.14f, h * 0.18f)
        )
    }
}

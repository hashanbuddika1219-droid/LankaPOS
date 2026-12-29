package com.lankapos.app.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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

private fun formatMb(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(java.util.Locale.US, "%.1f MB", mb)
}

/**
 * Compact Dashboard banner shown when an optional BILLQIVA update is available and the popup was dismissed.
 */
@Composable
fun DashboardUpdateBanner(
    info: AppUpdateInfo,
    onOpenUpdate: () -> Unit
) {
    Surface(
        onClick = onOpenUpdate,
        shape = RoundedCornerShape(16.dp),
        color = BrandBlueSoft,
        border = BorderStroke(1.dp, BrandBlue.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier.size(36.dp).background(BrandBlue, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.SystemUpdate, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "BILLQIVA v${info.versionName} Update Ready",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.5.sp,
                    color = BrandBlueDark
                )
                Text(
                    "100% Data Safe • Auto Backup + In-App Update",
                    fontSize = 11.sp,
                    color = InkMuted
                )
            }
            Surface(color = BrandBlue, shape = RoundedCornerShape(10.dp)) {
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
 * Zero-Data-Loss In-App Update Dialog.
 * Supports optional updates (dismissible) and Admin-enforced mandatory updates (non-dismissible).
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
    val canDismiss = when (state) {
        is AppUpdateUiState.Available -> !mandatory
        is AppUpdateUiState.Failed -> !mandatory
        is AppUpdateUiState.ReadyToInstall -> !mandatory
        is AppUpdateUiState.NeedsInstallPermission -> !mandatory
        else -> false
    }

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
            dismissOnClickOutside = canDismiss
        )
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val s = com.lankapos.app.i18n.LocalAppStrings.current
                // Header: BILLQIVA Logo + Title + Version pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.zelvo_logo),
                        contentDescription = "BILLQIVA",
                        modifier = Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (mandatory) s.mandatoryUpdateTitle else s.updateAvailableTitle,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp
                        )
                        if (info?.isDeltaPatch == true) {
                            Text(
                                text = "⚡ ${s.smartPatchBadge}${if (info.savedBytes > 0L) " • Saves ${formatMb(info.savedBytes)}" else ""}",
                                fontSize = 12.sp,
                                color = EmeraldPay,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (info != null) {
                    Surface(
                        color = BrandBlueSoft,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "v${BuildConfig.VERSION_NAME}  →  v${info.versionName}",
                                fontWeight = FontWeight.ExtraBold,
                                color = BrandBlueDark,
                                fontSize = 13.5.sp
                            )
                            val dlSize = info.effectiveDownloadBytes
                            if (dlSize > 0L) {
                                StatusBadge(
                                    text = if (info.isDeltaPatch) "⚡ ${formatMb(dlSize)}" else formatMb(dlSize),
                                    fg = if (info.isDeltaPatch) EmeraldPay else BrandBlueDark,
                                    bg = Color.White
                                )
                            }
                        }
                    }
                }

                // 100% Data Safety Guarantee Card
                Surface(
                    color = EmeraldBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, EmeraldPay.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.VerifiedUser, null, tint = EmeraldPay, modifier = Modifier.size(18.dp))
                            Text(
                                "100% Data-Safe Update Guarantee",
                                fontWeight = FontWeight.ExtraBold,
                                color = EmeraldPay,
                                fontSize = 12.5.sp
                            )
                        }
                        Text(
                            "✓ ${s.updateZeroDataLoss}",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "✓ ${s.updateAutoBackup}",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            "✓ ${s.updateVerifiedSignature}",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                // State-specific content
                when (state) {
                    is AppUpdateUiState.Available -> {
                        if (state.info.releaseNotes.isNotBlank()) {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    state.info.releaseNotes,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(11.dp)
                                )
                            }
                        }

                        Button(
                            onClick = { onStartUpdate(state.info) },
                            colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth().height(50.dp)
                        ) {
                            Icon(Icons.Default.SecurityUpdateGood, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(s.backupAndUpdateNow, fontWeight = FontWeight.ExtraBold, fontSize = 14.5.sp)
                        }

                        if (!mandatory) {
                            TextButton(
                                onClick = { onDismissOptional(state.info) },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(s.laterUpdate, color = InkMuted, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    is AppUpdateUiState.BackingUpData -> {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(color = EmeraldPay, strokeWidth = 3.dp)
                            Text(
                                state.stepLabel,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                s.pleaseWaitUpdating,
                                fontSize = 11.5.sp,
                                color = InkSubtle,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    is AppUpdateUiState.Downloading -> {
                        val frac = if (state.totalBytes > 0L) {
                            (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                        } else null
                        val pct = frac?.let { (it * 100f).toInt() }

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (state.backupStatus.isNotBlank()) {
                                Text(state.backupStatus, fontSize = 11.5.sp, color = EmeraldPay, fontWeight = FontWeight.Bold)
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    if (state.info.isDeltaPatch) "Downloading Smart Patch..." else "Downloading & Verifying Update...",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp
                                )
                                Text(
                                    if (pct != null) "$pct%" else formatMb(state.downloadedBytes),
                                    fontWeight = FontWeight.ExtraBold,
                                    color = BrandBlue,
                                    fontSize = 13.sp
                                )
                            }
                            if (frac != null) {
                                LinearProgressIndicator(
                                    progress = { frac },
                                    color = BrandBlue,
                                    trackColor = BrandBlueSoft,
                                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp))
                                )
                                Text(
                                    "${formatMb(state.downloadedBytes)} / ${formatMb(state.totalBytes)}",
                                    fontSize = 11.5.sp,
                                    color = InkSubtle,
                                    modifier = Modifier.align(Alignment.End)
                                )
                            } else {
                                LinearProgressIndicator(
                                    color = BrandBlue,
                                    trackColor = BrandBlueSoft,
                                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(999.dp))
                                )
                            }
                        }
                    }

                    is AppUpdateUiState.NeedsInstallPermission -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (state.backupStatus.isNotBlank()) {
                                Text(state.backupStatus, fontSize = 11.5.sp, color = EmeraldPay, fontWeight = FontWeight.Bold)
                            }
                            Surface(color = AmberBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Text(
                                    s.allowInstallHint,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(11.dp)
                                )
                            }
                            Button(
                                onClick = {
                                    runCatching {
                                        context.startActivity(AppUpdateManager.buildManageUnknownSourcesIntent(context))
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = BrandBlue, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp)
                            ) {
                                Icon(Icons.Default.SettingsApplications, null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Allow BILLQIVA Updates (1-Time)", fontWeight = FontWeight.ExtraBold)
                            }
                            if (!mandatory) {
                                TextButton(onClick = { onDismissOptional(state.info) }, modifier = Modifier.fillMaxWidth()) {
                                    Text(s.cancel, color = InkMuted)
                                }
                            }
                        }
                    }

                    is AppUpdateUiState.ReadyToInstall -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (state.backupStatus.isNotBlank()) {
                                Text(state.backupStatus, fontSize = 11.5.sp, color = EmeraldPay, fontWeight = FontWeight.Bold)
                            }
                            Text(
                                "✓ APK Verified! Tap 'Install Update' below and press 'Update' on the Android prompt.",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Button(
                                onClick = { onInstallVerifiedApk(state.apkPath) },
                                colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth().height(50.dp)
                            ) {
                                Icon(Icons.Default.InstallMobile, null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Install Update Now", fontWeight = FontWeight.ExtraBold)
                            }
                            if (!mandatory) {
                                TextButton(onClick = { onDismissOptional(state.info) }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Close", color = InkMuted)
                                }
                            }
                        }
                    }

                    is AppUpdateUiState.Failed -> {
                        Surface(color = RoseBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Text(
                                state.message,
                                fontSize = 12.sp,
                                color = RoseDanger,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(11.dp)
                            )
                        }
                        if (state.info != null) {
                            Button(
                                onClick = { onStartUpdate(state.info) },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Icon(Icons.Default.Refresh, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Try Again", fontWeight = FontWeight.Bold)
                            }
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(state.info.apkUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.OpenInBrowser, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Download via Browser", fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (!mandatory) {
                            TextButton(onClick = onDismissError, modifier = Modifier.fillMaxWidth()) {
                                Text("Close", color = InkMuted)
                            }
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

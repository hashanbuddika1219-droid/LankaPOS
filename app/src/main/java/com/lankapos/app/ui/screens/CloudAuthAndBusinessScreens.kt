package com.lankapos.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.lankapos.app.core.Money
import com.lankapos.app.data.cloud.CloudSyncState
import com.lankapos.app.data.cloud.FirebaseBootstrap
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
fun CloudSyncScreen(
    isFirebaseConfigured: Boolean,
    syncState: CloudSyncState,
    pendingCount: Int,
    lastSyncMs: Long,
    onSyncNow: () -> Unit,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = remember { FirebaseBootstrap.authOrNull(context) }
    var currentEmail by remember { mutableStateOf(auth?.currentUser?.email.orEmpty()) }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var isBusy by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Cloud Account & Sync", onBack)
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                PosCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Sync Status", fontWeight = FontWeight.Bold)
                        val label = when (syncState) {
                            CloudSyncState.LocalOnly -> "Local-only Mode (Add google-services.json for Cloud Sync)"
                            CloudSyncState.Idle -> "Ready • $pendingCount pending changes"
                            is CloudSyncState.Syncing -> syncState.message
                            is CloudSyncState.Error -> "Error: ${syncState.message}"
                        }
                        StatusBadge(label, if (syncState is CloudSyncState.Error) RoseDanger else BrandBlue, if (syncState is CloudSyncState.Error) RoseBg else BrandBlueTint)
                        Text("Last synced: ${Money.formatDateTime(lastSyncMs.takeIf { it > 0 })}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        Button(onClick = onSyncNow, enabled = isFirebaseConfigured && currentEmail.isNotBlank() && syncState !is CloudSyncState.Syncing, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.CloudSync, null); Spacer(Modifier.width(8.dp)); Text("Sync Now")
                        }
                    }
                }
            }

            item {
                PosCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Firebase Account", fontWeight = FontWeight.Bold)
                        if (!isFirebaseConfigured) {
                            Text(
                                "To activate Firebase Auth & Cloud Firestore for LankaPOS:\n" +
                                    "1. In Firebase Console, add Android app with exact package name: com.lankapos.app (do NOT reuse bill-softwere's google-services.json).\n" +
                                    "2. Enable Authentication → Email/Password and Cloud Firestore Database.\n" +
                                    "3. Save the downloaded google-services.json as GitHub Secret GOOGLE_SERVICES_JSON in hashanbuddika1219-droid/LankaPOS (or place at app/google-services.json) and deploy firestore.rules.\n\n" +
                                    "Note: Until then, LankaPOS runs 100% fast & offline using Room SQLite with zero data loss!",
                                style = MaterialTheme.typography.bodySmall, color = InkMuted
                            )
                        } else if (currentEmail.isNotBlank()) {
                            Text("Signed in as: $currentEmail", color = EmeraldPay, fontWeight = FontWeight.Bold)
                            OutlinedButton(onClick = { auth?.signOut(); currentEmail = ""; onNotify("Signed out — local data kept safe") }, modifier = Modifier.fillMaxWidth()) {
                                Text("Sign Out")
                            }
                        } else {
                            OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password (min 6 chars)") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(enabled = !isBusy && email.isNotBlank() && pass.length >= 6, onClick = {
                                    scope.launch {
                                        isBusy = true
                                        runCatching { auth!!.signInWithEmailAndPassword(email.trim(), pass).await() }
                                            .onSuccess { currentEmail = it.user?.email.orEmpty(); onNotify("Signed in!") }
                                            .onFailure { onNotify(it.localizedMessage ?: "Sign-in failed") }
                                        isBusy = false
                                    }
                                }, modifier = Modifier.weight(1f)) { Text("Sign In") }
                                OutlinedButton(enabled = !isBusy && email.isNotBlank() && pass.length >= 6, onClick = {
                                    scope.launch {
                                        isBusy = true
                                        runCatching { auth!!.createUserWithEmailAndPassword(email.trim(), pass).await() }
                                            .onSuccess { currentEmail = it.user?.email.orEmpty(); onNotify("Account created!") }
                                            .onFailure { onNotify(it.localizedMessage ?: "Registration failed") }
                                        isBusy = false
                                    }
                                }, modifier = Modifier.weight(1f)) { Text("Create Account") }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun BusinessProfilesScreen(
    shops: List<ShopEntity>,
    activeShopId: String,
    onSelect: (String) -> Unit,
    onCreate: (String, String, String) -> Unit,
    onBack: () -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Business Profiles", onBack, actions = {
            IconButton(onClick = { showAdd = true }) { Icon(Icons.Default.AddBusiness, "Add Business", tint = BrandBlue) }
        })
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(shops, key = { it.id }) { sh ->
                PosCard(onClick = { onSelect(sh.id); onBack() }) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column {
                            Text(sh.name, fontWeight = FontWeight.Bold)
                            Text("${sh.businessType} • ${sh.currency}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        }
                        if (sh.id == activeShopId) StatusBadge("Active", EmeraldPay, EmeraldBg)
                    }
                }
            }
        }
    }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf("Grocery / Retail") }
        var phone by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false }, title = { Text("New Business Profile") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Shop Name*") }, singleLine = true)
                OutlinedTextField(value = type, onValueChange = { type = it }, label = { Text("Business Type") }, singleLine = true)
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone") }, singleLine = true)
            } },
            confirmButton = { Button(enabled = name.isNotBlank(), onClick = { onCreate(name, type, phone); showAdd = false }) { Text("Create") } },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }
}

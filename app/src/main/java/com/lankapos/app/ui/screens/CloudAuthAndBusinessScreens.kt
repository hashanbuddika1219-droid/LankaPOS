package com.lankapos.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.lankapos.app.BuildConfig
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

private fun Context.findActivityOrNull(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private fun friendlyAuthError(e: Throwable): String {
    val code = (e as? FirebaseAuthException)?.errorCode.orEmpty()
    val msg = e.localizedMessage ?: "Authentication failed"
    return when (code) {
        "ERROR_INVALID_CREDENTIAL", "INVALID_LOGIN_CREDENTIALS", "ERROR_WRONG_PASSWORD" ->
            "Email හෝ Password වැරදියි (or account not created yet). අලුත් කෙනෙක් නම් 'Create Account' හෝ 'Continue with Google' tap කරන්න. [$code]"
        "ERROR_USER_NOT_FOUND" ->
            "මේ email එකට account එකක් නැහැ. මුලින් 'Create Account' හෝ 'Continue with Google' tap කරන්න. [$code]"
        "ERROR_EMAIL_ALREADY_IN_USE" ->
            "මේ email එකට දැනටමත් account එකක් තියෙනවා. 'Sign In' tap කරන්න. [$code]"
        "ERROR_INVALID_EMAIL" ->
            "Email address එක නිවැරදි නැහැ (check spaces/spelling). [$code]"
        "ERROR_WEAK_PASSWORD" ->
            "Password එක අවම අකුරු/ඉලක්කම් 6ක් වෙන්න ඕන. [$code]"
        "ERROR_NETWORK_REQUEST_FAILED" ->
            "Internet connection එක check කරලා නැවත try කරන්න. [$code]"
        "ERROR_TOO_MANY_REQUESTS" ->
            "ගොඩක් වාර try කළා. ටික වෙලාවකින් නැවත try කරන්න. [$code]"
        "ERROR_OPERATION_NOT_ALLOWED" ->
            "Firebase sign-in method disabled. [$code]"
        else -> if (code.isNotBlank()) "$msg [$code]" else msg
    }
}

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
    val webClientId = remember(context) {
        val id = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        if (id != 0) context.getString(id) else ""
    }
    var currentEmail by remember { mutableStateOf(auth?.currentUser?.email.orEmpty()) }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var showPass by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var infoMsg by remember { mutableStateOf<String?>(null) }

    val cleanEmail = email.trim()
    val credsValid = cleanEmail.contains("@") && cleanEmail.contains(".") && pass.length >= 6

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Cloud Account & Sync", onBack)
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                PosCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Sync Status", fontWeight = FontWeight.Bold)
                            Text("v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        }
                        val label = when (syncState) {
                            CloudSyncState.LocalOnly -> "Local-only Mode (Add google-services.json)"
                            CloudSyncState.Idle -> if (currentEmail.isNotBlank()) "Connected • $pendingCount pending" else "Sign in below • $pendingCount pending"
                            is CloudSyncState.Syncing -> syncState.message
                            is CloudSyncState.Error -> "Error: ${syncState.message}"
                        }
                        StatusBadge(label, if (syncState is CloudSyncState.Error) RoseDanger else BrandBlue, if (syncState is CloudSyncState.Error) RoseBg else BrandBlueTint)
                        Text(
                            "DB: ${FirebaseBootstrap.FIRESTORE_DATABASE_ID} • Last sync: ${Money.formatDateTime(lastSyncMs.takeIf { it > 0 })}",
                            style = MaterialTheme.typography.labelSmall, color = InkSubtle
                        )
                        Button(onClick = onSyncNow, enabled = isFirebaseConfigured && currentEmail.isNotBlank() && syncState !is CloudSyncState.Syncing, modifier = Modifier.fillMaxWidth()) {
                            Icon(Icons.Default.CloudSync, null); Spacer(Modifier.width(8.dp)); Text("Sync Now")
                        }
                    }
                }
            }

            item {
                PosCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Firebase Account", fontWeight = FontWeight.Bold)
                        if (!isFirebaseConfigured || auth == null) {
                            Text(
                                "Firebase is not bundled in this APK (v${BuildConfig.VERSION_NAME}). Install the latest v1.1.2+ Firebase-enabled LankaPOS APK.\n\nUntil then, LankaPOS runs 100% fast & offline using Room SQLite!",
                                style = MaterialTheme.typography.bodySmall, color = InkMuted
                            )
                        } else if (currentEmail.isNotBlank()) {
                            Surface(color = EmeraldBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Default.VerifiedUser, null, tint = EmeraldPay)
                                    Column {
                                        Text("Signed in", style = MaterialTheme.typography.labelSmall, color = EmeraldPay)
                                        Text(currentEmail, color = EmeraldPay, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                            OutlinedButton(onClick = {
                                auth.signOut()
                                currentEmail = ""
                                errorMsg = null
                                infoMsg = "Signed out — local shop data kept safe."
                                onNotify("Signed out — local data kept safe")
                            }, modifier = Modifier.fillMaxWidth()) {
                                Text("Sign Out")
                            }
                        } else {
                            // Persistent inline error & success banners
                            errorMsg?.let { err ->
                                Surface(color = RoseBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Icon(Icons.Default.ErrorOutline, null, tint = RoseDanger, modifier = Modifier.size(18.dp))
                                        Text(err, style = MaterialTheme.typography.bodySmall, color = RoseDanger, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                            infoMsg?.let { msg ->
                                Surface(color = EmeraldBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    Text(msg, style = MaterialTheme.typography.bodySmall, color = EmeraldPay, modifier = Modifier.padding(10.dp))
                                }
                            }

                            // 1-Tap Google Sign-In via Android Credential Manager
                            if (webClientId.isNotBlank()) {
                                Button(
                                    enabled = !isBusy,
                                    onClick = {
                                        val act = context.findActivityOrNull()
                                        if (act == null) {
                                            errorMsg = "Could not open Google Sign-In dialog (no Activity)."
                                            return@Button
                                        }
                                        scope.launch {
                                            isBusy = true
                                            errorMsg = null
                                            infoMsg = null
                                            try {
                                                val googleIdOption = GetGoogleIdOption.Builder()
                                                    .setFilterByAuthorizedAccounts(false)
                                                    .setServerClientId(webClientId)
                                                    .setAutoSelectEnabled(false)
                                                    .build()
                                                val request = GetCredentialRequest.Builder()
                                                    .addCredentialOption(googleIdOption)
                                                    .build()
                                                val cm = CredentialManager.create(act)
                                                val res = cm.getCredential(act, request)
                                                val cred = res.credential
                                                if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                                                    val tokenCred = GoogleIdTokenCredential.createFrom(cred.data)
                                                    val fbCred = GoogleAuthProvider.getCredential(tokenCred.idToken, null)
                                                    val authRes = auth.signInWithCredential(fbCred).await()
                                                    currentEmail = authRes.user?.email.orEmpty()
                                                    onNotify("Signed in with Google!")
                                                } else {
                                                    errorMsg = "Unexpected Google credential type."
                                                }
                                            } catch (_: GetCredentialCancellationException) {
                                                // User cancelled picker — stay silent
                                            } catch (e: GetCredentialException) {
                                                errorMsg = "Google Sign-In failed: ${e.localizedMessage ?: e.type}. Try Email/Password below."
                                            } catch (e: Exception) {
                                                errorMsg = friendlyAuthError(e)
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    if (isBusy) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                                        Spacer(Modifier.width(8.dp))
                                    } else {
                                        Icon(Icons.Default.AccountCircle, null, modifier = Modifier.size(19.dp))
                                        Spacer(Modifier.width(8.dp))
                                    }
                                    Text("Continue with Google", fontWeight = FontWeight.Bold)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
                            }

                            Text(
                                "First time? Use 'Continue with Google' or enter email & password and tap 'Create Account'.",
                                style = MaterialTheme.typography.labelSmall, color = InkMuted
                            )
                            OutlinedTextField(
                                value = email,
                                onValueChange = { email = it; errorMsg = null },
                                label = { Text("Email") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = pass,
                                onValueChange = { pass = it; errorMsg = null },
                                label = { Text("Password (min 6 chars)") },
                                visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                                trailingIcon = {
                                    IconButton(onClick = { showPass = !showPass }) {
                                        Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Toggle password")
                                    }
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    enabled = !isBusy && credsValid,
                                    onClick = {
                                        scope.launch {
                                            isBusy = true; errorMsg = null; infoMsg = null
                                            runCatching { auth.signInWithEmailAndPassword(cleanEmail, pass).await() }
                                                .onSuccess { currentEmail = it.user?.email.orEmpty(); onNotify("Signed in!") }
                                                .onFailure { errorMsg = friendlyAuthError(it); onNotify(errorMsg!!) }
                                            isBusy = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Sign In") }
                                OutlinedButton(
                                    enabled = !isBusy && credsValid,
                                    onClick = {
                                        scope.launch {
                                            isBusy = true; errorMsg = null; infoMsg = null
                                            runCatching { auth.createUserWithEmailAndPassword(cleanEmail, pass).await() }
                                                .onSuccess { currentEmail = it.user?.email.orEmpty(); onNotify("Account created!") }
                                                .onFailure { errorMsg = friendlyAuthError(it); onNotify(errorMsg!!) }
                                            isBusy = false
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Create Account") }
                            }
                            TextButton(
                                enabled = !isBusy && cleanEmail.contains("@"),
                                onClick = {
                                    scope.launch {
                                        isBusy = true; errorMsg = null; infoMsg = null
                                        runCatching { auth.sendPasswordResetEmail(cleanEmail).await() }
                                            .onSuccess { infoMsg = "Password reset link sent to $cleanEmail (check Spam too)." }
                                            .onFailure { errorMsg = friendlyAuthError(it) }
                                        isBusy = false
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 4.dp)
                            ) { Text("Forgot password?") }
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

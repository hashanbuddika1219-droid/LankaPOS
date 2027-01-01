package com.lankapos.app.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.GoogleAuthProvider
import com.lankapos.app.BuildConfig
import com.lankapos.app.R
import com.lankapos.app.core.Money
import com.lankapos.app.data.cloud.CloudSyncState
import com.lankapos.app.data.cloud.FirebaseBootstrap
import com.lankapos.app.data.local.ShopEntity
import com.lankapos.app.i18n.AppLanguage
import com.lankapos.app.i18n.LocalAppStrings
import com.lankapos.app.ui.components.PosCard
import com.lankapos.app.ui.components.PosChip
import com.lankapos.app.ui.components.StatusBadge
import com.lankapos.app.ui.components.TopBarHeader
import com.lankapos.app.ui.theme.*
import com.lankapos.app.ui.viewmodel.CloudUserInfo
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
            "Invalid email or password (or account not created yet). Tap Create Account or Continue with Google. [$code]"
        "ERROR_USER_NOT_FOUND" ->
            "No account found for this email. Tap Create Account or Continue with Google first. [$code]"
        "ERROR_EMAIL_ALREADY_IN_USE" ->
            "An account already exists for this email. Switch to the Sign In tab. [$code]"
        "ERROR_INVALID_EMAIL" ->
            "Invalid email address. Please check spelling and spaces. [$code]"
        "ERROR_WEAK_PASSWORD" ->
            "Password must be at least 6 characters. [$code]"
        "ERROR_NETWORK_REQUEST_FAILED" ->
            "Please check your internet connection and try again. [$code]"
        "ERROR_TOO_MANY_REQUESTS" ->
            "Too many attempts. Please wait a moment and try again. [$code]"
        "ERROR_OPERATION_NOT_ALLOWED" ->
            "Firebase sign-in method disabled. [$code]"
        else -> if (code.isNotBlank()) "$msg [$code]" else msg
    }
}

/** Crisp multicolor Google 'G' emblem drawn via Compose Canvas (zero external drawable deps). */
@Composable
fun GoogleGIcon(modifier: Modifier = Modifier.size(20.dp)) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.21f
        val inset = stroke / 2f
        val arcSize = Size(size.width - stroke, size.height - stroke)
        val topLeft = Offset(inset, inset)
        // Red top-left arc
        drawArc(Color(0xFFEA4335), startAngle = 215f, sweepAngle = 100f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        // Yellow left arc
        drawArc(Color(0xFFFBBC05), startAngle = 140f, sweepAngle = 78f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        // Green bottom arc
        drawArc(Color(0xFF34A853), startAngle = 42f, sweepAngle = 102f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        // Blue right arc
        drawArc(Color(0xFF4285F4), startAngle = -8f, sweepAngle = 55f, useCenter = false, topLeft = topLeft, size = arcSize, style = Stroke(stroke, cap = StrokeCap.Butt))
        // Blue horizontal bar
        drawLine(
            color = Color(0xFF4285F4),
            start = Offset(size.width * 0.52f, size.height * 0.50f),
            end = Offset(size.width - inset * 0.5f, size.height * 0.50f),
            strokeWidth = stroke,
            cap = StrokeCap.Butt
        )
    }
}

/** Reusable Sign-In / Create Account + 1-Tap Google Sign-In panel used in WelcomeLoginScreen & CloudSyncScreen. */
@Composable
fun AuthSignInPanel(
    isFirebaseConfigured: Boolean,
    pendingRepCode: String = "",
    onPendingRepCodeChange: (String) -> Unit = {},
    onSignedIn: () -> Unit,
    onNotify: (String) -> Unit
) {
    val s = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val auth = remember { FirebaseBootstrap.authOrNull(context) }
    val webClientId = remember(context) {
        val id = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
        val fromRes = if (id != 0) context.getString(id).trim() else ""
        fromRes.ifBlank { BuildConfig.GOOGLE_WEB_CLIENT_ID.trim() }
    }

    var isSignUpMode by remember { mutableStateOf(false) }
    var fullName by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var confirmPass by remember { mutableStateOf("") }
    var repCodeText by remember(pendingRepCode) { mutableStateOf(com.lankapos.app.core.SalesRepUtils.sanitizeCodeInput(pendingRepCode)) }
    var showPass by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var infoMsg by remember { mutableStateOf<String?>(null) }

    val cleanEmail = email.trim()
    val cleanName = fullName.trim()
    val emailValid = cleanEmail.contains("@") && cleanEmail.contains(".")
    val passValid = pass.length >= 6
    val confirmOk = !isSignUpMode || (confirmPass == pass && cleanName.isNotBlank())
    val repCodeComplete = com.lankapos.app.core.SalesRepUtils.isValid4DigitCode(repCodeText)

    if (!isFirebaseConfigured || auth == null) {
        Surface(color = AmberBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                "Firebase is not bundled in this build (v${BuildConfig.VERSION_NAME}). Install the latest BILLQIVA APK to use Google & Email Cloud Sign-In.",
                style = MaterialTheme.typography.bodySmall,
                color = AmberWarn,
                modifier = Modifier.padding(12.dp)
            )
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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

        // 4-Digit Sales Rep / Referral Partner Code Box (applies to both Google & Email registration)
        Surface(
            color = if (repCodeComplete) EmeraldBg.copy(alpha = 0.72f) else BrandBlueSoft.copy(alpha = 0.72f),
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(
                1.dp,
                if (repCodeComplete) EmeraldPay.copy(alpha = 0.65f) else BrandBlueTint
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(
                            Icons.Default.Badge,
                            null,
                            tint = if (repCodeComplete) EmeraldPay else BrandBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            "Sales Rep Code (4 Digits)",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                            color = if (repCodeComplete) EmeraldPay else BrandBlueDark
                        )
                    }
                    if (repCodeComplete) {
                        StatusBadge("✓ #$repCodeText Ready", EmeraldPay, Color.White)
                    } else {
                        Text("Optional", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                    }
                }
                Text(
                    "Enter your Sales Rep's 4-digit code if referred (automatically linked after Sign-In).",
                    style = MaterialTheme.typography.labelSmall,
                    color = InkMuted
                )
                OutlinedTextField(
                    value = repCodeText,
                    onValueChange = { raw ->
                        val clean = com.lankapos.app.core.SalesRepUtils.sanitizeCodeInput(raw)
                        repCodeText = clean
                        onPendingRepCodeChange(clean)
                    },
                    placeholder = { Text("e.g. 4821 (4 digits)") },
                    leadingIcon = { Icon(Icons.Default.Pin, null, tint = if (repCodeComplete) EmeraldPay else BrandBlue, modifier = Modifier.size(19.dp)) },
                    trailingIcon = if (repCodeText.isNotEmpty()) {
                        {
                            IconButton(onClick = {
                                repCodeText = ""
                                onPendingRepCodeChange("")
                            }) { Icon(Icons.Default.Close, "Clear code", modifier = Modifier.size(18.dp)) }
                        }
                    } else null,
                    supportingText = if (repCodeText.isNotEmpty() && !repCodeComplete) {
                        { Text("Enter all 4 digits (${repCodeText.length}/4)", color = AmberWarn) }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = LocalTextStyle.current.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        letterSpacing = 4.sp
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Prominent Google Sign-In Button (uses official GetSignInWithGoogleOption + fallback)
        Surface(
            onClick = {
                if (isBusy) return@Surface
                if (webClientId.isBlank()) {
                    errorMsg = "Google Sign-In client ID missing in build. Use Email/Password below."
                    return@Surface
                }
                val act = context.findActivityOrNull()
                if (act == null) {
                    errorMsg = "Could not open Google Sign-In dialog (no Activity)."
                    return@Surface
                }
                scope.launch {
                    isBusy = true
                    errorMsg = null
                    infoMsg = null
                    try {
                        val cm = CredentialManager.create(act)
                        val res = try {
                            // Explicit "Continue with Google" button flow — always opens full Google account picker
                            val btnOpt = GetSignInWithGoogleOption.Builder(webClientId).build()
                            cm.getCredential(act, GetCredentialRequest.Builder().addCredentialOption(btnOpt).build())
                        } catch (_: NoCredentialException) {
                            // Fallback to standard Google ID option
                            val fallbackOpt = GetGoogleIdOption.Builder()
                                .setFilterByAuthorizedAccounts(false)
                                .setServerClientId(webClientId)
                                .setAutoSelectEnabled(false)
                                .build()
                            cm.getCredential(act, GetCredentialRequest.Builder().addCredentialOption(fallbackOpt).build())
                        }
                        val cred = res.credential
                        if (cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                            val tokenCred = GoogleIdTokenCredential.createFrom(cred.data)
                            val fbCred = GoogleAuthProvider.getCredential(tokenCred.idToken, null)
                            auth.signInWithCredential(fbCred).await()
                            onNotify("Signed in with Google!")
                            onSignedIn()
                        } else {
                            errorMsg = "Unexpected Google credential type. Try Email/Password below."
                        }
                    } catch (e: GetCredentialCancellationException) {
                        val raw = e.errorMessage?.toString().orEmpty()
                        // Show non-empty Play Services failure messages (e.g., [16] reauth/SHA-1 errors) instead of hiding them
                        if (raw.contains("16") || raw.contains("28444") || raw.contains("failed", ignoreCase = true) || raw.contains("error", ignoreCase = true)) {
                            errorMsg = "Google Sign-In error: $raw"
                        }
                    } catch (e: GetCredentialException) {
                        errorMsg = "Google Sign-In failed: ${e.errorMessage ?: e.localizedMessage ?: e.type}. Try again or use Email/Password below."
                    } catch (e: Exception) {
                        errorMsg = friendlyAuthError(e)
                    } finally {
                        isBusy = false
                    }
                }
            },
            shape = RoundedCornerShape(14.dp),
            color = Color.White,
            border = BorderStroke(1.2.dp, Color(0xFFCBD5E1)),
            shadowElevation = 1.dp,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isBusy) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = BrandBlue)
                } else {
                    GoogleGIcon(Modifier.size(21.dp))
                }
                Spacer(Modifier.width(12.dp))
                Text(
                    s.continueWithGoogle,
                    color = Color(0xFF1E293B),
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            }
        }

        // Clean "OR" Divider
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
            Text("OR", style = MaterialTheme.typography.labelSmall, color = InkSubtle, fontWeight = FontWeight.SemiBold)
            HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))
        }

        // Mode Toggle: Sign In vs Create Account
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PosChip(s.signIn, !isSignUpMode, { isSignUpMode = false; errorMsg = null; infoMsg = null }, modifier = Modifier.weight(1f))
            PosChip(s.createAccount, isSignUpMode, { isSignUpMode = true; errorMsg = null; infoMsg = null }, modifier = Modifier.weight(1f))
        }

        if (isSignUpMode) {
            OutlinedTextField(
                value = fullName,
                onValueChange = { fullName = it; errorMsg = null },
                label = { Text("Business / Owner Name *") },
                leadingIcon = { Icon(Icons.Default.Storefront, null, tint = BrandBlue, modifier = Modifier.size(19.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            )
        }
        OutlinedTextField(
            value = email,
            onValueChange = { email = it; errorMsg = null },
            label = { Text("Email") },
            leadingIcon = { Icon(Icons.Default.Email, null, tint = BrandBlue, modifier = Modifier.size(19.dp)) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
            modifier = Modifier.fillMaxWidth()
        )
        OutlinedTextField(
            value = pass,
            onValueChange = { pass = it; errorMsg = null },
            label = { Text("Password (min 6 chars)") },
            leadingIcon = { Icon(Icons.Default.Lock, null, tint = BrandBlue, modifier = Modifier.size(19.dp)) },
            visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showPass = !showPass }) {
                    Icon(if (showPass) Icons.Default.VisibilityOff else Icons.Default.Visibility, "Toggle password")
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth()
        )

        if (isSignUpMode) {
            OutlinedTextField(
                value = confirmPass,
                onValueChange = { confirmPass = it; errorMsg = null },
                label = { Text("Confirm Password") },
                leadingIcon = { Icon(Icons.Default.LockReset, null, tint = BrandBlue, modifier = Modifier.size(19.dp)) },
                visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                isError = confirmPass.isNotEmpty() && confirmPass != pass,
                supportingText = if (confirmPass.isNotEmpty() && confirmPass != pass) {
                    { Text("Passwords do not match", color = RoseDanger) }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth()
            )
        }

        Button(
            enabled = !isBusy && emailValid && passValid && confirmOk,
            shape = RoundedCornerShape(14.dp),
            onClick = {
                scope.launch {
                    isBusy = true; errorMsg = null; infoMsg = null
                    val task = if (isSignUpMode) {
                        runCatching {
                            val res = auth.createUserWithEmailAndPassword(cleanEmail, pass).await()
                            if (cleanName.isNotBlank()) {
                                val req = com.google.firebase.auth.UserProfileChangeRequest.Builder()
                                    .setDisplayName(cleanName.take(80))
                                    .build()
                                runCatching { res.user?.updateProfile(req)?.await() }
                                runCatching { res.user?.reload()?.await() }
                            }
                            res
                        }
                    } else {
                        runCatching { auth.signInWithEmailAndPassword(cleanEmail, pass).await() }
                    }
                    task.onSuccess {
                        onNotify(if (isSignUpMode) "Account created!" else "Signed in!")
                        onSignedIn()
                    }.onFailure {
                        errorMsg = friendlyAuthError(it)
                    }
                    isBusy = false
                }
            },
            modifier = Modifier.fillMaxWidth().height(50.dp)
        ) {
            if (isBusy) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (isSignUpMode) s.createAccount else s.signIn, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }

        if (!isSignUpMode) {
            TextButton(
                enabled = !isBusy && emailValid,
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
            ) { Text(s.forgotPassword) }
        }
    }
}

/** Full-screen Welcome & Login screen shown on first launch, after Sign Out, or when tapping Sign In. */
@Composable
fun WelcomeLoginScreen(
    isFirebaseConfigured: Boolean,
    language: AppLanguage,
    canClose: Boolean,
    pendingRepCode: String = "",
    onPendingRepCodeChange: (String) -> Unit = {},
    onLanguage: (AppLanguage) -> Unit,
    onSignedIn: () -> Unit,
    onContinueOffline: () -> Unit,
    onNotify: (String) -> Unit
) {
    val s = LocalAppStrings.current
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top bar: Language picker + optional Back/Close
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppLanguage.entries.forEach { lang ->
                        PosChip(lang.label, language == lang, { onLanguage(lang) })
                    }
                }
                if (canClose) {
                    IconButton(onClick = onContinueOffline) {
                        Icon(Icons.Default.Close, s.close)
                    }
                }
            }

            // Brand Hero Banner
            Surface(
                shape = RoundedCornerShape(22.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.linearGradient(listOf(BrandBlueDark, BrandBlue)))
                        .padding(20.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Image(
                            painter = painterResource(R.drawable.zelvo_logo),
                            contentDescription = "BILLQIVA",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(62.dp).clip(RoundedCornerShape(16.dp))
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("BILLQIVA", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                                Surface(color = Color.White.copy(alpha = 0.2f), shape = RoundedCornerShape(999.dp)) {
                                    Text("v${BuildConfig.VERSION_NAME}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                                }
                            }
                            Text("Smart POS & Billing • ${s.welcomeTagline}", color = Color.White.copy(alpha = 0.88f), fontSize = 12.5.sp, lineHeight = 16.sp)
                        }
                    }
                }
            }

            // Auth Card (Google + Email Sign In / Create Account)
            PosCard(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "${s.signIn} / ${s.createAccount}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold)
                    )
                    Text(
                        "Sign in with Google or Email for automatic cloud backup & multi-device sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    AuthSignInPanel(
                        isFirebaseConfigured = isFirebaseConfigured,
                        pendingRepCode = pendingRepCode,
                        onPendingRepCodeChange = onPendingRepCodeChange,
                        onSignedIn = onSignedIn,
                        onNotify = onNotify
                    )
                }
            }

            // Continue Offline option
            OutlinedButton(
                onClick = onContinueOffline,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Default.WifiOff, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(s.continueOffline, fontWeight = FontWeight.SemiBold)
            }
            Text(
                "Offline mode works 100% without internet. You can sign in anytime from Dashboard or More.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
            )
        }
    }
}

/** Confirmation dialog for Sign Out used across Dashboard, More Hub, and Cloud Sync screens. */
@Composable
fun SignOutConfirmDialog(
    email: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalAppStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = RoseDanger) },
        title = { Text("${s.signOut}?") },
        text = {
            Text(
                "Sign out of ${email.ifBlank { "your cloud account" }}?\n\nYour shop data stays safely stored offline on this phone."
            )
        },
        confirmButton = {
            Button(
                colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                onClick = onConfirm
            ) { Text(s.signOut) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(s.cancel) }
        }
    )
}

/** Quick Account & Sync bottom sheet opened from Dashboard header avatar/chip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountQuickSheet(
    user: CloudUserInfo,
    syncState: CloudSyncState,
    pendingCount: Int,
    lastSyncMs: Long,
    onSyncNow: () -> Unit,
    onOpenCloudScreen: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit
) {
    val s = LocalAppStrings.current
    var askSignOut by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier.size(48.dp).background(BrandBlue, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(user.initial, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                }
                Column(Modifier.weight(1f)) {
                    Text(user.label, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(user.email, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                StatusBadge(
                    if (pendingCount > 0) "$pendingCount pending" else s.synced,
                    if (pendingCount > 0) AmberWarn else EmeraldPay,
                    if (pendingCount > 0) AmberBg else EmeraldBg
                )
            }

            Text(
                "Last sync: ${Money.formatDateTime(lastSyncMs.takeIf { it > 0 })} • DB: ${FirebaseBootstrap.FIRESTORE_DATABASE_ID}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Button(
                onClick = { onSyncNow(); onDismiss() },
                enabled = syncState !is CloudSyncState.Syncing,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Default.CloudSync, null)
                Spacer(Modifier.width(8.dp))
                Text(if (syncState is CloudSyncState.Syncing) syncState.message else s.syncNow, fontWeight = FontWeight.Bold)
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { onDismiss(); onOpenCloudScreen() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.Default.CloudDone, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Cloud Details")
                }
                OutlinedButton(
                    onClick = { askSignOut = true },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                    modifier = Modifier.weight(1f).height(46.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Logout, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(s.signOut, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (askSignOut) {
        SignOutConfirmDialog(
            email = user.email,
            onConfirm = { askSignOut = false; onDismiss(); onSignOut() },
            onDismiss = { askSignOut = false }
        )
    }
}

@Composable
fun CloudSyncScreen(
    isFirebaseConfigured: Boolean,
    currentUser: CloudUserInfo?,
    autoSyncEnabled: Boolean,
    syncState: CloudSyncState,
    pendingCount: Int,
    lastSyncMs: Long,
    linkedRepCode: String = "",
    linkedRepName: String = "",
    pendingRepCode: String = "",
    onPendingRepCodeChange: (String) -> Unit = {},
    onLookupRepCode: suspend (String) -> Result<com.lankapos.app.data.cloud.RepCodeLookupResult?> = { Result.success(null) },
    onAttachRepCode: (String, (Boolean, String) -> Unit) -> Unit = { _, _ -> },
    onToggleAutoSync: (Boolean) -> Unit,
    onSyncNow: () -> Unit,
    onSignedIn: () -> Unit,
    onSignOut: () -> Unit,
    onBack: () -> Unit,
    onNotify: (String) -> Unit
) {
    val s = LocalAppStrings.current
    var askSignOut by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader(s.cloudSync, onBack)
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                PosCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Sync Status", fontWeight = FontWeight.Bold)
                            Text("v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall, color = InkSubtle)
                        }
                        val label = when (syncState) {
                            CloudSyncState.LocalOnly -> "Local-only Mode"
                            CloudSyncState.Idle -> if (currentUser != null) "Connected • $pendingCount pending" else "${s.notSignedIn} • $pendingCount pending"
                            is CloudSyncState.Syncing -> syncState.message
                            is CloudSyncState.Error -> "Error: ${syncState.message}"
                        }
                        StatusBadge(label, if (syncState is CloudSyncState.Error) RoseDanger else BrandBlue, if (syncState is CloudSyncState.Error) RoseBg else BrandBlueTint)
                        Text(
                            "DB: ${FirebaseBootstrap.FIRESTORE_DATABASE_ID} • Last sync: ${Money.formatDateTime(lastSyncMs.takeIf { it > 0 })}",
                            style = MaterialTheme.typography.labelSmall, color = InkSubtle
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Auto-Sync when online", style = MaterialTheme.typography.bodyMedium)
                            Switch(checked = autoSyncEnabled, onCheckedChange = onToggleAutoSync)
                        }
                        Button(
                            onClick = onSyncNow,
                            enabled = isFirebaseConfigured && currentUser != null && syncState !is CloudSyncState.Syncing,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CloudSync, null); Spacer(Modifier.width(8.dp)); Text(s.syncNow, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Sales Rep Referral Partner Card (visible when signed in)
            if (currentUser != null && !currentUser.isSuperAdmin) {
                item {
                    SalesRepLinkCard(
                        linkedRepCode = linkedRepCode,
                        linkedRepName = linkedRepName,
                        onLookupRepCode = onLookupRepCode,
                        onAttachRepCode = onAttachRepCode
                    )
                }
            }

            item {
                PosCard {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Firebase Account", fontWeight = FontWeight.Bold)
                        if (currentUser != null) {
                            Surface(color = EmeraldBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Box(Modifier.size(40.dp).background(EmeraldPay, CircleShape), contentAlignment = Alignment.Center) {
                                        Text(currentUser.initial, color = Color.White, fontWeight = FontWeight.ExtraBold)
                                    }
                                    Column(Modifier.weight(1f)) {
                                        Text(s.signedInAs, style = MaterialTheme.typography.labelSmall, color = EmeraldPay)
                                        if (currentUser.displayName.isNotBlank()) {
                                            Text(currentUser.displayName, color = EmeraldPay, fontWeight = FontWeight.ExtraBold)
                                        }
                                        Text(currentUser.email, color = EmeraldPay, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = { askSignOut = true },
                                border = BorderStroke(1.dp, RoseDanger.copy(alpha = 0.7f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = RoseDanger),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Logout, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(s.signOut, fontWeight = FontWeight.Bold)
                            }
                        } else {
                            AuthSignInPanel(
                                isFirebaseConfigured = isFirebaseConfigured,
                                pendingRepCode = pendingRepCode,
                                onPendingRepCodeChange = onPendingRepCodeChange,
                                onSignedIn = onSignedIn,
                                onNotify = onNotify
                            )
                        }
                    }
                }
            }
        }
    }

    if (askSignOut && currentUser != null) {
        SignOutConfirmDialog(
            email = currentUser.email,
            onConfirm = { askSignOut = false; onSignOut() },
            onDismiss = { askSignOut = false }
        )
    }
}

@Composable
private fun SalesRepLinkCard(
    linkedRepCode: String,
    linkedRepName: String,
    onLookupRepCode: suspend (String) -> Result<com.lankapos.app.data.cloud.RepCodeLookupResult?>,
    onAttachRepCode: (String, (Boolean, String) -> Unit) -> Unit
) {
    var codeInput by remember { mutableStateOf("") }
    var lookupBusy by remember { mutableStateOf(false) }
    var lookupResult by remember { mutableStateOf<com.lankapos.app.data.cloud.RepCodeLookupResult?>(null) }
    var lookupError by remember { mutableStateOf<String?>(null) }
    var attachBusy by remember { mutableStateOf(false) }

    LaunchedEffect(codeInput, linkedRepCode) {
        if (linkedRepCode.isNotBlank()) return@LaunchedEffect
        if (codeInput.length == 4) {
            lookupBusy = true
            lookupResult = null
            lookupError = null
            onLookupRepCode(codeInput)
                .onSuccess { res ->
                    when {
                        res == null -> lookupError = "Rep code #$codeInput not found"
                        !res.active -> lookupError = "Rep code #$codeInput (${res.repName}) is currently inactive"
                        else -> lookupResult = res
                    }
                }
                .onFailure { err ->
                    lookupError = err.localizedMessage ?: "Could not check code"
                }
            lookupBusy = false
        } else {
            lookupBusy = false
            lookupResult = null
            lookupError = null
        }
    }

    PosCard(borderColor = if (linkedRepCode.isNotBlank()) EmeraldPay.copy(alpha = 0.55f) else BrandBlueTint) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Badge, null, tint = if (linkedRepCode.isNotBlank()) EmeraldPay else BrandBlue)
                    Text("Sales Rep / Partner Code", fontWeight = FontWeight.ExtraBold)
                }
                if (linkedRepCode.isNotBlank()) {
                    StatusBadge("LINKED ✓", EmeraldPay, EmeraldBg)
                }
            }

            if (linkedRepCode.isNotBlank()) {
                Surface(color = EmeraldBg, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Referred by Sales Rep", style = MaterialTheme.typography.labelSmall, color = EmeraldPay)
                            Text(
                                linkedRepName.ifBlank { "BILLQIVA Sales Rep" },
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = EmeraldPay
                            )
                        }
                        Surface(color = Color.White, shape = RoundedCornerShape(10.dp)) {
                            Text(
                                "#$linkedRepCode",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 16.sp,
                                letterSpacing = 2.sp,
                                color = EmeraldPay,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            } else {
                Text(
                    "If a Sales Rep introduced BILLQIVA to you, enter their 4-digit referral code here (one-time).",
                    style = MaterialTheme.typography.bodySmall,
                    color = InkMuted
                )
                OutlinedTextField(
                    value = codeInput,
                    onValueChange = { raw ->
                        codeInput = com.lankapos.app.core.SalesRepUtils.sanitizeCodeInput(raw)
                    },
                    label = { Text("4-Digit Rep Code") },
                    placeholder = { Text("e.g. 4821") },
                    leadingIcon = { Icon(Icons.Default.Pin, null, tint = BrandBlue) },
                    trailingIcon = {
                        when {
                            lookupBusy -> CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            lookupResult != null -> Icon(Icons.Default.CheckCircle, null, tint = EmeraldPay)
                            codeInput.isNotEmpty() -> IconButton(onClick = { codeInput = "" }) {
                                Icon(Icons.Default.Close, "Clear", modifier = Modifier.size(18.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = LocalTextStyle.current.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        letterSpacing = 4.sp
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                lookupResult?.let { res ->
                    Surface(color = EmeraldBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Verified, null, tint = EmeraldPay, modifier = Modifier.size(18.dp))
                            Text(
                                "Verified Rep: ${res.repName} (#${res.code})",
                                color = EmeraldPay,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }
                lookupError?.let { err ->
                    Surface(color = RoseBg, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                        Text(err, color = RoseDanger, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                    }
                }

                Button(
                    onClick = {
                        attachBusy = true
                        onAttachRepCode(codeInput) { ok, _ ->
                            attachBusy = false
                            if (ok) codeInput = ""
                        }
                    },
                    enabled = !attachBusy && !lookupBusy && lookupResult != null,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(46.dp)
                ) {
                    if (attachBusy) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(Icons.Default.Link, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                    }
                    Text("Verify & Link Rep Code", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun BusinessProfilesScreen(
    shops: List<ShopEntity>,
    activeShopId: String,
    recoverableDeviceShops: List<ShopEntity> = emptyList(),
    onReclaimShop: (String) -> Unit = {},
    onSelect: (String) -> Unit,
    onCreate: (String, String, String) -> Unit,
    onUpdateBusinessType: (ShopEntity, String) -> Unit = { _, _ -> },
    onDeleteShop: (ShopEntity) -> Unit = {},
    onBack: () -> Unit
) {
    var showAdd by remember { mutableStateOf(false) }
    var editTypeShop by remember { mutableStateOf<ShopEntity?>(null) }
    var deleteConfirmShop by remember { mutableStateOf<ShopEntity?>(null) }

    val businessTypeOptions = remember {
        com.lankapos.app.core.BusinessProfileCatalog.ALL_PROFILES.map { p ->
            com.lankapos.app.ui.components.PosDropdownOption(
                value = p.displayName,
                label = "${p.iconEmoji} ${p.displayName}",
                subtitle = "${p.group} • ${p.subtitle}"
            )
        }
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopBarHeader("Business Profiles", onBack, actions = {
            IconButton(onClick = { showAdd = true }) { Icon(Icons.Default.AddBusiness, "Add Business", tint = BrandBlue) }
        })
        LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Surface(
                    color = BrandBlueSoft,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, BrandBlueTint),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.AutoAwesome, null, tint = BrandBlue, modifier = Modifier.size(22.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Auto-Customize by Business Type", fontWeight = FontWeight.ExtraBold, fontSize = 13.5.sp, color = BrandBlueDark)
                            Text(
                                "Choosing your Business Type automatically tailors the entire workspace (e.g. Retail, Tuition, Company Attendance).",
                                fontSize = 11.5.sp,
                                color = InkMuted
                            )
                        }
                    }
                }
            }
            items(shops, key = { it.id }) { sh ->
                val prof = remember(sh.businessType) { com.lankapos.app.core.BusinessProfileCatalog.resolve(sh.businessType) }
                PosCard(onClick = { onSelect(sh.id); onBack() }) {
                    Row(
                        Modifier.fillMaxWidth().padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(prof.iconEmoji, fontSize = 18.sp)
                                Text(sh.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(
                                "${prof.displayName} • ${sh.currency}",
                                style = MaterialTheme.typography.labelSmall,
                                color = InkSubtle
                            )
                            Text(
                                prof.group + when {
                                    prof.isCompanyAttendanceMode -> " • Clean Attendance Mode (No Barcode/POS)"
                                    prof.isTuitionMode -> " • Dedicated Attendance & Fees Mode"
                                    else -> ""
                                },
                                fontSize = 10.5.sp,
                                color = if (prof.isCompanyAttendanceMode) Color(0xFF0369A1) else BrandBlue,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(onClick = { editTypeShop = sh }, modifier = Modifier.size(34.dp)) {
                                Icon(Icons.Default.Tune, "Change Business Type", tint = BrandBlue, modifier = Modifier.size(18.dp))
                            }
                            if (shops.size > 1) {
                                IconButton(onClick = { deleteConfirmShop = sh }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Default.DeleteOutline, "Delete Business Profile", tint = RoseDanger, modifier = Modifier.size(18.dp))
                                }
                            }
                            if (sh.id == activeShopId) StatusBadge("Active", EmeraldPay, EmeraldBg)
                        }
                    }
                }
            }
            if (recoverableDeviceShops.isNotEmpty()) {
                item {
                    Surface(
                        color = AmberBg,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, AmberWarn.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(Icons.Default.Restore, null, tint = AmberWarn, modifier = Modifier.size(20.dp))
                                Text("Recover Other Local Shops on This Device", fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, color = InkDark)
                            }
                            recoverableDeviceShops.forEach { legacy ->
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(legacy.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${legacy.businessType} • ${legacy.id}", fontSize = 11.sp, color = InkSubtle)
                                    }
                                    Button(
                                        onClick = { onReclaimShop(legacy.id); onBack() },
                                        colors = ButtonDefaults.buttonColors(containerColor = EmeraldPay, contentColor = Color.White),
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp)
                                    ) {
                                        Text("Recover", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            item {
                Button(
                    onClick = { showAdd = true },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Default.AddBusiness, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Create New Business Profile", fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    if (showAdd) {
        var name by remember { mutableStateOf("") }
        var type by remember { mutableStateOf(com.lankapos.app.core.BusinessProfileCatalog.DEFAULT_PROFILE.displayName) }
        var phone by remember { mutableStateOf("") }
        val selectedProfile = remember(type) { com.lankapos.app.core.BusinessProfileCatalog.resolve(type) }

        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("New Business Profile", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = {
                            Text(
                                when {
                                    selectedProfile.isCompanyAttendanceMode -> "Company / Organization Name*"
                                    selectedProfile.isTuitionMode -> "Institute / Class Name*"
                                    else -> "Business / Shop Name*"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    com.lankapos.app.ui.components.PosDropdownField(
                        label = "Business Type",
                        selectedLabel = "${selectedProfile.iconEmoji} ${selectedProfile.displayName}",
                        options = businessTypeOptions,
                        allowCustom = true,
                        onSelect = { opt -> type = opt.value }
                    )
                    // Live Auto-Customization Preview Card
                    val isSpecialMode = selectedProfile.isTuitionMode || selectedProfile.isCompanyAttendanceMode
                    Surface(
                        color = if (isSpecialMode) EmeraldBg else BrandBlueSoft,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (isSpecialMode) EmeraldPay.copy(alpha = 0.4f) else BrandBlueTint),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "${selectedProfile.iconEmoji} ${selectedProfile.group} — Auto-Customized!",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 12.sp,
                                color = if (isSpecialMode) EmeraldPay else BrandBlueDark
                            )
                            Text(
                                selectedProfile.featureSummary,
                                fontSize = 11.5.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "${if (selectedProfile.isCompanyAttendanceMode) "Default ${selectedProfile.terminology.itemPlural}" else "Categories"}: ${selectedProfile.defaultCategories.take(5).joinToString(", ")}...",
                                fontSize = 10.5.sp,
                                color = InkSubtle,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    OutlinedTextField(
                        value = phone,
                        onValueChange = { phone = it },
                        label = { Text("Phone") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank(),
                    onClick = { onCreate(name, type, phone); showAdd = false }
                ) { Text("Create & Customize", fontWeight = FontWeight.Bold) }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } }
        )
    }

    // Edit Business Type Dialog for an existing shop
    editTypeShop?.let { sh ->
        var type by remember(sh.id) { mutableStateOf(sh.businessType) }
        val selectedProfile = remember(type) { com.lankapos.app.core.BusinessProfileCatalog.resolve(type) }
        val isSpecialEdit = selectedProfile.isTuitionMode || selectedProfile.isCompanyAttendanceMode
        AlertDialog(
            onDismissRequest = { editTypeShop = null },
            title = { Text("Change Business Type", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(sh.name, fontWeight = FontWeight.Bold, color = BrandBlue)
                    com.lankapos.app.ui.components.PosDropdownField(
                        label = "Business Type",
                        selectedLabel = "${selectedProfile.iconEmoji} ${selectedProfile.displayName}",
                        options = businessTypeOptions,
                        allowCustom = true,
                        onSelect = { opt -> type = opt.value }
                    )
                    Surface(
                        color = if (isSpecialEdit) EmeraldBg else BrandBlueSoft,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "${selectedProfile.iconEmoji} ${selectedProfile.group}",
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.sp,
                                color = if (isSpecialEdit) EmeraldPay else BrandBlueDark
                            )
                            Text(selectedProfile.featureSummary, fontSize = 11.5.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { onUpdateBusinessType(sh, type); editTypeShop = null }) {
                    Text("Save & Apply", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { editTypeShop = null }) { Text("Cancel") } }
        )
    }

    // Delete Business Profile Confirmation Dialog
    deleteConfirmShop?.let { sh ->
        val prof = remember(sh.businessType) { com.lankapos.app.core.BusinessProfileCatalog.resolve(sh.businessType) }
        AlertDialog(
            onDismissRequest = { deleteConfirmShop = null },
            icon = { Icon(Icons.Default.DeleteForever, null, tint = RoseDanger) },
            title = { Text("Delete Business Profile?", fontWeight = FontWeight.ExtraBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "${prof.iconEmoji} ${sh.name}",
                        fontWeight = FontWeight.ExtraBold,
                        color = RoseDanger
                    )
                    Text(
                        "This will permanently delete this business profile (${prof.displayName}) and its items, bills, customers, and local/cloud records. Your other business profiles will stay completely safe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = RoseDanger, contentColor = Color.White),
                    onClick = {
                        onDeleteShop(sh)
                        deleteConfirmShop = null
                    }
                ) { Text("Delete", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(onClick = { deleteConfirmShop = null }) { Text("Cancel") }
            }
        )
    }
}

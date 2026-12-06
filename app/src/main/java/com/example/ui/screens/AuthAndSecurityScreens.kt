package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.fragment.app.FragmentActivity
import com.example.R
import com.example.security.BiometricHelper
import com.example.security.PinSecurityManager
import com.example.ui.components.AnimatedRgbBackground
import com.example.ui.components.NeonGlowButton
import com.example.ui.components.RgbNeonBorderCard
import com.example.ui.theme.ElevatedSlate
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonCrimson
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.NeonPink
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * 1. Silent Auto-Sign-In on Startup (single GetGoogleIdOption per GetCredentialRequest).
 */
fun attemptAutoSignIn(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onUnauthenticated: () -> Unit,
    scope: CoroutineScope
) {
    if (Firebase.auth.currentUser != null) {
        onAuthSuccess()
        return
    }
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onUnauthenticated()
        return
    }
    val googleIdOption = GetGoogleIdOption.Builder()
        .setFilterByAuthorizedAccounts(true)
        .setServerClientId(clientId)
        .setAutoSelectEnabled(true)
        .build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(googleIdOption)
        .build()

    scope.launch {
        try {
            val cred = credentialManager.getCredential(context, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onUnauthenticated()
            }
        } catch (_: Exception) {
            onUnauthenticated()
        }
    }
}

/**
 * 2. Interactive Google Sign-In (single GetSignInWithGoogleOption per GetCredentialRequest).
 */
fun onGoogleSignInClicked(
    context: Context,
    credentialManager: CredentialManager,
    onAuthSuccess: () -> Unit,
    onAuthError: (String) -> Unit,
    scope: CoroutineScope,
    onAuthCancelled: () -> Unit = {}
) {
    val clientId = try {
        context.getString(R.string.default_web_client_id)
    } catch (_: Exception) {
        onAuthError("Google Sign-In configuration missing: default_web_client_id not found")
        return
    }
    val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
    val request = GetCredentialRequest.Builder()
        .addCredentialOption(signInOption)
        .build()

    scope.launch {
        try {
            val activity = context as? Activity
                ?: throw IllegalStateException("Activity context required for Google Sign-In")
            val cred = credentialManager.getCredential(activity, request).credential
            if (cred is CustomCredential && cred.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val token = GoogleIdTokenCredential.createFrom(cred.data).idToken
                Firebase.auth.signInWithCredential(GoogleAuthProvider.getCredential(token, null)).await()
                onAuthSuccess()
            } else {
                onAuthError("Unexpected credential type returned.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w("Auth", "Google Sign-In cancelled or dismissed: ${e.message}", e)
            onAuthCancelled()
        } catch (e: Exception) {
            Log.e("Auth", "Google Sign-In failed", e)
            onAuthError(e.localizedMessage ?: "Google Sign-In failed")
        }
    }
}

fun signOutVault(
    credentialManager: CredentialManager,
    scope: CoroutineScope,
    onSignOutComplete: () -> Unit = {}
) {
    scope.launch {
        withContext(NonCancellable) {
            try {
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w("Auth", "Failed to clear credential state: ${e.message}")
            } finally {
                Firebase.auth.signOut()
                onSignOutComplete()
            }
        }
    }
}

// Screen 1: Splash Screen
@Composable
fun SplashScreen(
    onFinished: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val pulse = rememberInfiniteTransition(label = "splash_pulse")
    val scale by pulse.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(tween(1200), RepeatMode.Reverse),
        label = "scale"
    )

    LaunchedEffect(Unit) {
        delay(800L)
        attemptAutoSignIn(
            context = context,
            credentialManager = credentialManager,
            onAuthSuccess = { onFinished(true) },
            onUnauthenticated = { onFinished(false) },
            scope = scope
        )
    }

    AnimatedRgbBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(132.dp)
                    .scale(scale)
                    .clip(RoundedCornerShape(28.dp))
                    .border(
                        width = 2.dp,
                        brush = Brush.linearGradient(listOf(NeonCyan, NeonPurple, NeonPink)),
                        shape = RoundedCornerShape(28.dp)
                    )
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_neon_vault_logo),
                    contentDescription = "NEON VAULT Logo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "NEON VAULT",
                style = MaterialTheme.typography.displayLarge,
                color = NeonCyan
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "ENCRYPTED GAMING ACCOUNT & FINANCE COMMAND",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(28.dp))
            CircularProgressIndicator(
                color = NeonPurple,
                strokeWidth = 3.dp,
                modifier = Modifier.size(32.dp)
            )
        }
    }
}

// Screen 2: Google Login
@Composable
fun GoogleLoginScreen(
    onAuthSuccess: () -> Unit,
    onOpenEmailLogin: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AnimatedRgbBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Column(
                modifier = Modifier.widthIn(max = 520.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                RgbNeonBorderCard(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_vault_banner),
                        contentDescription = "NEON VAULT Command Center",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_neon_vault_logo),
                            contentDescription = "NEON VAULT Emblem",
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text("NEON VAULT", style = MaterialTheme.typography.headlineMedium, color = NeonCyan)
                            Text("Zero-Trust RGB Gaming Vault", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                        }
                    }
                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        "Authenticate with your Google account to unlock user-isolated Firestore sync, AES-256-GCM Keystore encryption, verified phone tracking, and financial telemetry.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    if (errorMsg != null) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = errorMsg!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = NeonCrimson
                        )
                    }
                    Spacer(modifier = Modifier.height(20.dp))
                    NeonGlowButton(
                        text = if (isLoading) "Signing In..." else "Sign in with Google",
                        icon = Icons.Default.Shield,
                        enabled = !isLoading,
                        onClick = {
                            isLoading = true
                            errorMsg = null
                            onGoogleSignInClicked(
                                context = context,
                                credentialManager = credentialManager,
                                onAuthSuccess = {
                                    isLoading = false
                                    onAuthSuccess()
                                },
                                onAuthError = { msg ->
                                    isLoading = false
                                    errorMsg = msg
                                },
                                scope = scope,
                                onAuthCancelled = {
                                    isLoading = false
                                }
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        testTag = "google_sign_in_button"
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onOpenEmailLogin,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("open_email_login_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.Email, contentDescription = null, tint = NeonPurple)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Email Login / Password Reset", color = TextPrimary)
                    }
                }
            }
        }
    }
}

// Screen 3: Email Login & Password Reset (Guides Firebase Console Email Provider + Google Sign-In)
@Composable
fun EmailLoginScreen(
    onBack: () -> Unit,
    onAuthSuccess: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var isRegisterMode by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isResetLoading by remember { mutableStateOf(false) }

    AnimatedRgbBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack, modifier = Modifier.testTag("email_login_back")) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
                }
                Text("Email Access & Recovery", style = MaterialTheme.typography.titleLarge, color = TextPrimary)
            }
            Spacer(modifier = Modifier.height(12.dp))
            RgbNeonBorderCard(modifier = Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
                Text(
                    if (isRegisterMode) "Register Email Credentials" else "Email Sign-In Portal",
                    style = MaterialTheme.typography.titleMedium,
                    color = NeonPurple
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    "Note: Google Sign-In is provisioned automatically for NEON VAULT. Direct Email/Password sign-in requires enabling the Email/Password provider in Firebase Console Authentication.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = email,
                    onValueChange = { email = it },
                    label = { Text("Email Address") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("email_login_input")
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().testTag("email_password_input")
                )
                if (statusMessage != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(statusMessage!!, style = MaterialTheme.typography.bodyMedium, color = NeonCyan)
                }
                Spacer(modifier = Modifier.height(14.dp))
                NeonGlowButton(
                    text = if (isRegisterMode) "Check Email Registration Setup" else "Continue with Email",
                    onClick = {
                        val trimmed = email.trim()
                        if (!trimmed.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                            statusMessage = "Enter a valid email address."
                        } else if (password.length < 8) {
                            statusMessage = "Password must be at least 8 characters."
                        } else {
                            statusMessage = "Enable Email/Password provider in Firebase Console to authenticate $trimmed directly, or tap 'Sign in with Google' below for instant access."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = NeonPurple,
                    contentColor = TextPrimary,
                    testTag = "email_submit_button"
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(onClick = { isRegisterMode = !isRegisterMode }) {
                        Text(if (isRegisterMode) "Have an account? Login" else "Create Account", color = NeonCyan)
                    }
                    TextButton(
                        enabled = !isResetLoading,
                        onClick = {
                            val clean = email.trim()
                            if (!clean.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                                statusMessage = "Enter your email above to send a password reset email."
                            } else {
                                isResetLoading = true
                                Firebase.auth.sendPasswordResetEmail(clean)
                                    .addOnCompleteListener { task ->
                                        isResetLoading = false
                                        statusMessage = if (task.isSuccessful) {
                                            "Password reset email sent to $clean (if registered)."
                                        } else {
                                            task.exception?.localizedMessage ?: "Unable to send reset email."
                                        }
                                    }
                            }
                        }
                    ) {
                        Text("Reset Password", color = NeonPink)
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                NeonGlowButton(
                    text = "Sign in with Google Instead",
                    icon = Icons.Default.Shield,
                    onClick = {
                        onGoogleSignInClicked(
                            context = context,
                            credentialManager = credentialManager,
                            onAuthSuccess = onAuthSuccess,
                            onAuthError = { msg -> statusMessage = msg },
                            scope = scope
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "email_fallback_google_button"
                )
            }
        }
    }
}

// Screen 4: PIN Setup & Vault Lock Screen (4-8 digits + Optional Biometric)
@Composable
fun PinSetupScreen(
    isConfiguredMode: Boolean,
    biometricEnabled: Boolean,
    errorMessage: String?,
    lockoutRemainingSeconds: Long,
    onPinSubmit: (String, Boolean) -> Unit,
    onBiometricUnlock: () -> Unit,
    onCancelSetup: (() -> Unit)? = null
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirmStep by remember { mutableStateOf(false) }
    var enableBiometric by remember { mutableStateOf(biometricEnabled) }
    var localError by remember { mutableStateOf<String?>(null) }
    val biometricSupported = remember { BiometricHelper.isBiometricAvailable(context) }

    val displayError = localError ?: errorMessage

    LaunchedEffect(Unit) {
        if (isConfiguredMode && biometricEnabled && biometricSupported) {
            val activity = context as? FragmentActivity
            if (activity != null) {
                BiometricHelper.authenticate(
                    activity = activity,
                    onSuccess = onBiometricUnlock,
                    onError = { localError = it }
                )
            }
        }
    }

    AnimatedRgbBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            RgbNeonBorderCard(modifier = Modifier.widthIn(max = 460.dp).fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(28.dp))
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = when {
                                !isConfiguredMode && !isConfirmStep -> "Create Vault PIN (4–8 digits)"
                                !isConfiguredMode && isConfirmStep -> "Confirm Vault PIN"
                                else -> "Unlock NEON VAULT"
                            },
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary
                        )
                        Text(
                            text = "AES-256-GCM Keystore Protected",
                            style = MaterialTheme.typography.labelSmall,
                            color = NeonEmerald
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))

                // PIN Dots Indicator
                val activeText = if (isConfirmStep) confirmPin else pinInput
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) {
                    val slotCount = maxOf(activeText.length, 4).coerceAtMost(8)
                    repeat(8) { index ->
                        val filled = index < activeText.length
                        val visibleSlot = index < slotCount || index < 4
                        if (visibleSlot) {
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 5.dp)
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(if (filled) NeonCyan else ElevatedSlate)
                                    .border(1.dp, if (filled) NeonPink else TextSecondary.copy(alpha = 0.4f), CircleShape)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "${activeText.length} / 8 digits",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = TextSecondary,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                )

                if (displayError != null) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = displayError,
                        style = MaterialTheme.typography.bodyMedium,
                        color = NeonCrimson,
                        modifier = Modifier.align(Alignment.CenterHorizontally)
                    )
                }

                if (!isConfiguredMode && biometricSupported) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Enable Biometric Unlock", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Switch(checked = enableBiometric, onCheckedChange = { enableBiometric = it })
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Numeric Keypad
                val rows = listOf(
                    listOf("1", "2", "3"),
                    listOf("4", "5", "6"),
                    listOf("7", "8", "9"),
                    listOf("BIO", "0", "DEL")
                )
                rows.forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        row.forEach { key ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(54.dp)
                                    .padding(vertical = 3.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(ElevatedSlate)
                                    .clickable(enabled = lockoutRemainingSeconds <= 0L) {
                                        localError = null
                                        when (key) {
                                            "DEL" -> {
                                                if (isConfirmStep && confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
                                                else if (!isConfirmStep && pinInput.isNotEmpty()) pinInput = pinInput.dropLast(1)
                                            }
                                            "BIO" -> {
                                                val activity = context as? FragmentActivity
                                                if (isConfiguredMode && biometricEnabled && biometricSupported && activity != null) {
                                                    BiometricHelper.authenticate(
                                                        activity = activity,
                                                        onSuccess = onBiometricUnlock,
                                                        onError = { localError = it }
                                                    )
                                                }
                                            }
                                            else -> {
                                                if (isConfirmStep) {
                                                    if (confirmPin.length < 8) confirmPin += key
                                                } else {
                                                    if (pinInput.length < 8) pinInput += key
                                                }
                                            }
                                        }
                                    }
                                    .testTag("pin_key_$key"),
                                contentAlignment = Alignment.Center
                            ) {
                                when (key) {
                                    "DEL" -> Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Delete digit", tint = NeonPink)
                                    "BIO" -> if (isConfiguredMode && biometricEnabled && biometricSupported) {
                                        Icon(Icons.Default.Fingerprint, contentDescription = "Biometric Unlock", tint = NeonCyan)
                                    }
                                    else -> Text(
                                        text = key,
                                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                                        color = TextPrimary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                NeonGlowButton(
                    text = when {
                        !isConfiguredMode && !isConfirmStep -> "Next: Confirm PIN"
                        !isConfiguredMode && isConfirmStep -> "Save Encrypted PIN"
                        else -> "Unlock Vault"
                    },
                    enabled = activeText.length >= 4 && lockoutRemainingSeconds <= 0L,
                    onClick = {
                        if (!isConfiguredMode) {
                            if (!isConfirmStep) {
                                if (PinSecurityManager.isValidPinFormat(pinInput)) {
                                    isConfirmStep = true
                                } else {
                                    localError = "Enter 4 to 8 digits."
                                }
                            } else {
                                if (confirmPin == pinInput) {
                                    onPinSubmit(pinInput, enableBiometric)
                                } else {
                                    localError = "PINs do not match."
                                    confirmPin = ""
                                }
                            }
                        } else {
                            onPinSubmit(pinInput, biometricEnabled)
                            pinInput = ""
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "pin_submit_button"
                )
                if (onCancelSetup != null) {
                    Spacer(modifier = Modifier.height(6.dp))
                    TextButton(onClick = onCancelSetup, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text("Back", color = TextSecondary)
                    }
                }
            }
        }
    }
}

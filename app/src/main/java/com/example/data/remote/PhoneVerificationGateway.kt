package com.example.data.remote

import android.app.Activity
import android.util.Log
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

sealed interface OtpDispatchResult {
    data class CodeSent(
        val verificationId: String,
        val expiresAtMillis: Long,
        val resendAvailableAtMillis: Long = expiresAtMillis
    ) : OtpDispatchResult

    data class AutoVerified(val verifiedPhoneNumber: String) : OtpDispatchResult
    data class RateLimited(val waitSeconds: Long) : OtpDispatchResult
    data class Failed(val message: String) : OtpDispatchResult
}

sealed interface OtpVerifyResult {
    data class Verified(val verifiedPhoneNumber: String) : OtpVerifyResult
    data object Expired : OtpVerifyResult
    data class InvalidCode(val message: String) : OtpVerifyResult
    data class Failed(val message: String) : OtpVerifyResult
}

/**
 * Abstraction for legitimate Firebase Phone Authentication OTP verification.
 * Never logs, persists, or caches OTP codes.
 */
interface PhoneVerificationGateway {
    fun canRequestOtp(normalizedE164: String, nowMillis: Long = System.currentTimeMillis()): Long
    suspend fun sendVerificationCode(
        normalizedE164: String,
        activity: Activity?
    ): OtpDispatchResult

    suspend fun verifyOtpCode(
        verificationId: String,
        otpCode: String,
        expiresAtMillis: Long,
        nowMillis: Long = System.currentTimeMillis()
    ): OtpVerifyResult

    fun currentVerifiedAuthPhone(): String?
}

class FirebasePhoneVerificationGateway(
    private val auth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val resendCooldownMs: Long = 60_000L,
    private val otpTtlMs: Long = 60_000L
) : PhoneVerificationGateway {

    private val lastRequestTimestampByNumber = mutableMapOf<String, Long>()
    private val resendTokensByNumber = mutableMapOf<String, PhoneAuthProvider.ForceResendingToken>()
    private val hourlyAttemptsByUser = mutableListOf<Long>()

    override fun canRequestOtp(normalizedE164: String, nowMillis: Long): Long {
        val last = lastRequestTimestampByNumber[normalizedE164] ?: 0L
        val diff = nowMillis - last
        if (diff < resendCooldownMs) {
            return ((resendCooldownMs - diff) + 999L) / 1000L
        }
        hourlyAttemptsByUser.removeAll { nowMillis - it > 3_600_000L }
        if (hourlyAttemptsByUser.size >= MAX_REQUESTS_PER_HOUR) {
            val oldest = hourlyAttemptsByUser.first()
            return ((3_600_000L - (nowMillis - oldest)) + 999L) / 1000L
        }
        return 0L
    }

    override suspend fun sendVerificationCode(
        normalizedE164: String,
        activity: Activity?
    ): OtpDispatchResult {
        val now = System.currentTimeMillis()
        val waitSec = canRequestOtp(normalizedE164, now)
        if (waitSec > 0L) {
            return OtpDispatchResult.RateLimited(waitSec)
        }
        if (activity == null) {
            return OtpDispatchResult.Failed("An active screen context is required for Firebase Phone verification.")
        }

        lastRequestTimestampByNumber[normalizedE164] = now
        hourlyAttemptsByUser.add(now)

        return suspendCancellableCoroutine { cont ->
            val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    // Instant or auto-retrieval verification within the 60s window without manual OTP entry
                    val currentUser = auth.currentUser
                    if (currentUser == null) {
                        if (cont.isActive) cont.resume(OtpDispatchResult.Failed("Sign in with Google first."))
                        return
                    }
                    currentUser.updatePhoneNumber(credential)
                        .addOnSuccessListener {
                            currentUser.getIdToken(true)
                                .addOnCompleteListener {
                                    if (cont.isActive) {
                                        cont.resume(OtpDispatchResult.AutoVerified(normalizedE164))
                                    }
                                }
                        }
                        .addOnFailureListener { e ->
                            Log.w(TAG, "Auto phone verification link failed: ${e.message}")
                            if (cont.isActive) {
                                cont.resume(
                                    OtpDispatchResult.Failed(
                                        e.localizedMessage ?: "Verification failed."
                                    )
                                )
                            }
                        }
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    Log.w(TAG, "Firebase Phone Auth failed: ${e.message}")
                    val errorCode = (e as? FirebaseAuthException)?.errorCode
                    if (errorCode != "ERROR_TOO_MANY_REQUESTS") {
                        lastRequestTimestampByNumber.remove(normalizedE164)
                    }
                    if (cont.isActive) {
                        val msg = when (errorCode) {
                            "ERROR_OPERATION_NOT_ALLOWED" ->
                                "Enable Phone sign-in provider in Firebase Console Authentication settings to verify live SMS numbers."
                            "ERROR_TOO_MANY_REQUESTS" ->
                                "Too many SMS requests from this device. Please wait before retrying."
                            "ERROR_INVALID_PHONE_NUMBER" ->
                                "Enter a valid phone number in international E.164 format (e.g. +8801712345678)."
                            "ERROR_MISSING_CLIENT_IDENTIFIER" ->
                                "Add this app's SHA-1 & SHA-256 fingerprints in Firebase Console Project Settings for <1m SMS delivery."
                            else -> e.localizedMessage ?: "Unable to start SMS verification."
                        }
                        cont.resume(OtpDispatchResult.Failed(msg))
                    }
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    resendTokensByNumber[normalizedE164] = token
                    val sentAt = System.currentTimeMillis()
                    if (cont.isActive) {
                        cont.resume(
                            OtpDispatchResult.CodeSent(
                                verificationId = verificationId,
                                expiresAtMillis = sentAt + otpTtlMs,
                                resendAvailableAtMillis = sentAt + resendCooldownMs
                            )
                        )
                    }
                }
            }

            val timeoutSeconds = (otpTtlMs / 1000L).coerceIn(30L, 120L)
            val optionsBuilder = PhoneAuthOptions.newBuilder(auth)
                .setPhoneNumber(normalizedE164)
                .setTimeout(timeoutSeconds, TimeUnit.SECONDS)
                .setActivity(activity)
                .setCallbacks(callbacks)
            resendTokensByNumber[normalizedE164]?.let { token ->
                optionsBuilder.setForceResendingToken(token)
            }
            PhoneAuthProvider.verifyPhoneNumber(optionsBuilder.build())
        }
    }

    override suspend fun verifyOtpCode(
        verificationId: String,
        otpCode: String,
        expiresAtMillis: Long,
        nowMillis: Long
    ): OtpVerifyResult {
        if (nowMillis > expiresAtMillis) {
            return OtpVerifyResult.Expired
        }
        val cleanCode = otpCode.trim()
        if (cleanCode.length != 6 || !cleanCode.all { it.isDigit() }) {
            return OtpVerifyResult.InvalidCode("Enter the 6-digit verification code.")
        }
        val user = auth.currentUser
            ?: return OtpVerifyResult.Failed("User must be signed in with Google first.")

        return try {
            val credential = PhoneAuthProvider.getCredential(verificationId, cleanCode)
            user.updatePhoneNumber(credential).await()
            user.getIdToken(true).await()
            val verifiedPhone = user.phoneNumber
            if (verifiedPhone.isNullOrBlank()) {
                OtpVerifyResult.Failed("Firebase Auth did not confirm phone ownership.")
            } else {
                OtpVerifyResult.Verified(verifiedPhone)
            }
        } catch (e: FirebaseAuthException) {
            when (e.errorCode) {
                "ERROR_INVALID_VERIFICATION_CODE" ->
                    OtpVerifyResult.InvalidCode("Incorrect verification code.")
                "ERROR_SESSION_EXPIRED" ->
                    OtpVerifyResult.Expired
                else ->
                    OtpVerifyResult.Failed(e.localizedMessage ?: "Phone verification failed.")
            }
        } catch (e: Exception) {
            OtpVerifyResult.Failed(e.localizedMessage ?: "Phone verification failed.")
        }
    }

    override fun currentVerifiedAuthPhone(): String? =
        runCatching { auth.currentUser?.phoneNumber }.getOrNull()

    companion object {
        private const val TAG = "PhoneVerifyGateway"
        private const val MAX_REQUESTS_PER_HOUR = 8
    }
}

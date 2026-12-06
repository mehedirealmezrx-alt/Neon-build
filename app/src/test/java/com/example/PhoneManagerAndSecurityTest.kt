package com.example

import android.app.Activity
import com.example.data.remote.DuplicatePhoneException
import com.example.data.remote.OtpDispatchResult
import com.example.data.remote.OtpVerifyResult
import com.example.data.remote.PhoneVerificationGateway
import com.example.domain.BackupPayloadCodec
import com.example.domain.PhoneCategory
import com.example.domain.PhoneNormalizer
import com.example.domain.PhoneRecord
import com.example.domain.PhoneStatus
import com.example.domain.PhoneValidationResult
import com.example.domain.VaultSnapshot
import com.example.security.CryptoManager
import com.google.firebase.Timestamp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * In-memory deterministic phone store + verification gateway test harness mirroring
 * VaultRepository transaction locks, rate limits, OTP expiration, one-time verification policy,
 * and strict zero-trust authorization checks.
 */
private class FakePhoneVerificationGateway(
    private val expectedCode: String = "654321",
    private var simulatedAuthPhone: String? = null
) : PhoneVerificationGateway {
    private val lastRequestMs = mutableMapOf<String, Long>()
    private val resendCooldownMs = 60_000L
    private val otpTtlMs = 60_000L
    var currentNowMillis: Long = 1_700_000_000_000L

    override fun canRequestOtp(normalizedE164: String, nowMillis: Long): Long {
        val last = lastRequestMs[normalizedE164] ?: 0L
        val elapsed = nowMillis - last
        return if (elapsed < resendCooldownMs) ((resendCooldownMs - elapsed) + 999L) / 1000L else 0L
    }

    override suspend fun sendVerificationCode(normalizedE164: String, activity: Activity?): OtpDispatchResult {
        val wait = canRequestOtp(normalizedE164, currentNowMillis)
        if (wait > 0L) return OtpDispatchResult.RateLimited(wait)
        lastRequestMs[normalizedE164] = currentNowMillis
        return OtpDispatchResult.CodeSent(
            verificationId = "ver_${normalizedE164.hashCode()}",
            expiresAtMillis = currentNowMillis + otpTtlMs,
            resendAvailableAtMillis = currentNowMillis + resendCooldownMs
        )
    }

    override suspend fun verifyOtpCode(
        verificationId: String,
        otpCode: String,
        expiresAtMillis: Long,
        nowMillis: Long
    ): OtpVerifyResult {
        if (nowMillis > expiresAtMillis) return OtpVerifyResult.Expired
        return if (otpCode == expectedCode) {
            val num = simulatedAuthPhone ?: "+8801712345678"
            simulatedAuthPhone = num
            OtpVerifyResult.Verified(num)
        } else {
            OtpVerifyResult.InvalidCode("Incorrect verification code.")
        }
    }

    override fun currentVerifiedAuthPhone(): String? = simulatedAuthPhone
}

private class InMemoryPhoneVaultService(
    private val uid: String = "user_neon_1",
    private val gateway: FakePhoneVerificationGateway = FakePhoneVerificationGateway()
) {
    private val mutex = Mutex()
    private val locks = mutableSetOf<String>()
    private val records = mutableMapOf<String, PhoneRecord>()
    private var seq = 0

    suspend fun addPhone(raw: String, dialCode: String, category: PhoneCategory, notes: String? = null): PhoneRecord {
        val valid = PhoneNormalizer.normalizeAndValidate(raw, dialCode)
        if (valid is PhoneValidationResult.Invalid) throw IllegalArgumentException(valid.reason)
        val ok = valid as PhoneValidationResult.Valid
        val lockId = PhoneNormalizer.deterministicLockId(uid, ok.normalizedE164)

        // Simulate slight network latency before atomic transaction check to stress concurrent races
        delay(10)
        return mutex.withLock {
            if (locks.contains(lockId)) {
                throw DuplicatePhoneException("This phone number has already been added.")
            }
            locks.add(lockId)
            val id = "ph_${++seq}"
            val rec = PhoneRecord(
                phoneId = id,
                lockId = lockId,
                normalizedNumber = ok.normalizedE164,
                maskedNumber = ok.maskedNumber,
                countryCode = ok.country.dialCode,
                category = category.name,
                status = PhoneStatus.UNVERIFIED.name,
                notes = notes,
                createdAt = Timestamp(1_700_000_000L, 0)
            )
            records[id] = rec
            rec
        }
    }

    suspend fun requestOtp(phoneId: String): OtpDispatchResult {
        val rec = records[phoneId] ?: error("Missing record")
        if (rec.statusEnum == PhoneStatus.VERIFIED) {
            throw IllegalStateException("One-time verification policy: already verified.")
        }
        val res = gateway.sendVerificationCode(rec.normalizedNumber, null)
        if (res is OtpDispatchResult.CodeSent) {
            records[phoneId] = rec.copy(status = PhoneStatus.PENDING.name)
        }
        return res
    }

    suspend fun submitOtp(phoneId: String, verId: String, code: String, expiresAt: Long, nowMs: Long): OtpVerifyResult {
        val rec = records[phoneId] ?: error("Missing record")
        val res = gateway.verifyOtpCode(verId, code, expiresAt, nowMs)
        when (res) {
            is OtpVerifyResult.Verified -> {
                records[phoneId] = rec.copy(
                    status = PhoneStatus.VERIFIED.name,
                    verificationMethod = "FIREBASE_PHONE_AUTH",
                    verifiedAt = Timestamp(nowMs / 1000L, 0)
                )
            }
            is OtpVerifyResult.Expired -> {
                records[phoneId] = rec.copy(status = PhoneStatus.FAILED.name)
            }
            else -> Unit
        }
        return res
    }

    suspend fun editPhone(phoneId: String, rawNew: String, dialCode: String, category: PhoneCategory, notes: String?): PhoneRecord {
        val existing = records[phoneId] ?: error("Missing record")
        val valid = PhoneNormalizer.normalizeAndValidate(rawNew, dialCode)
        if (valid is PhoneValidationResult.Invalid) throw IllegalArgumentException(valid.reason)
        val ok = valid as PhoneValidationResult.Valid

        return mutex.withLock {
            if (ok.normalizedE164 == existing.normalizedNumber) {
                val updated = existing.copy(category = category.name, notes = notes)
                records[phoneId] = updated
                updated
            } else {
                val newLock = PhoneNormalizer.deterministicLockId(uid, ok.normalizedE164)
                if (locks.contains(newLock)) throw DuplicatePhoneException("This phone number has already been added.")
                locks.remove(existing.lockId)
                locks.add(newLock)
                val updated = existing.copy(
                    lockId = newLock,
                    normalizedNumber = ok.normalizedE164,
                    maskedNumber = ok.maskedNumber,
                    countryCode = ok.country.dialCode,
                    category = category.name,
                    status = PhoneStatus.UNVERIFIED.name,
                    verifiedAt = null,
                    verificationMethod = null,
                    notes = notes
                )
                records[phoneId] = updated
                updated
            }
        }
    }

    fun attemptUnauthorizedDirectVerify(phoneId: String, authTokenPhone: String?): Boolean {
        val rec = records[phoneId] ?: return false
        // Mirrors firestore.rules `isPhoneAuthVerified(data)`
        return authTokenPhone != null && authTokenPhone == rec.normalizedNumber
    }

    fun get(phoneId: String): PhoneRecord? = records[phoneId]
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PhoneManagerAndSecurityTest {

    @Test
    fun `country code validation and E164 normalization work accurately`() {
        val bdLeadingZero = PhoneNormalizer.normalizeAndValidate("01712-345678", "+880")
        assertTrue(bdLeadingZero is PhoneValidationResult.Valid)
        val ok = bdLeadingZero as PhoneValidationResult.Valid
        assertEquals("+8801712345678", ok.normalizedE164)
        assertEquals("+88017****678", ok.maskedNumber)

        val usSpaced = PhoneNormalizer.normalizeAndValidate("(415) 555-2671", "+1")
        assertTrue(usSpaced is PhoneValidationResult.Valid)
        assertEquals("+14155552671", (usSpaced as PhoneValidationResult.Valid).normalizedE164)

        val badCountry = PhoneNormalizer.normalizeAndValidate("01712345678", "880")
        assertTrue(badCountry is PhoneValidationResult.Invalid)

        val mismatchedCode = PhoneNormalizer.normalizeAndValidate("+447911123456", "+1")
        assertTrue(mismatchedCode is PhoneValidationResult.Invalid)
    }

    @Test
    fun `duplicate number rejection and concurrent duplicate race protection`() = runBlocking {
        val service = InMemoryPhoneVaultService()
        val first = service.addPhone("01712345678", "+880", PhoneCategory.GAMING)
        assertEquals("+8801712345678", first.normalizedNumber)

        // Sequential duplicate rejection
        val seqDup = runCatching {
            service.addPhone("+880 1712 345678", "+880", PhoneCategory.PERSONAL)
        }
        assertTrue(seqDup.exceptionOrNull() is DuplicatePhoneException)
        assertEquals("This phone number has already been added.", seqDup.exceptionOrNull()?.message)

        // Concurrent duplicate requests for a brand new number -> exactly 1 succeeds, others rejected
        val results = (1..5).map {
            async {
                runCatching {
                    service.addPhone("4155551234", "+1", PhoneCategory.FINANCE)
                }
            }
        }.awaitAll()

        assertEquals(1, results.count { it.isSuccess })
        assertEquals(4, results.count { it.exceptionOrNull() is DuplicatePhoneException })
    }

    @Test
    fun `OTP success failure expiration resend throttling and one-time verification policy`() = runBlocking {
        val gateway = FakePhoneVerificationGateway(expectedCode = "998877")
        val service = InMemoryPhoneVaultService(gateway = gateway)
        val record = service.addPhone("01712345678", "+880", PhoneCategory.GAMING)

        // Initial OTP send succeeds -> PENDING
        val dispatch1 = service.requestOtp(record.phoneId)
        assertTrue(dispatch1 is OtpDispatchResult.CodeSent)
        val sent = dispatch1 as OtpDispatchResult.CodeSent
        assertEquals(PhoneStatus.PENDING, service.get(record.phoneId)?.statusEnum)

        // Resend throttling blocks immediate repeat request
        gateway.currentNowMillis += 10_000L
        val throttled = service.requestOtp(record.phoneId)
        assertTrue(throttled is OtpDispatchResult.RateLimited)

        // Wrong OTP fails
        val wrongRes = service.submitOtp(record.phoneId, sent.verificationId, "000000", sent.expiresAtMillis, gateway.currentNowMillis)
        assertTrue(wrongRes is OtpVerifyResult.InvalidCode)
        assertNotEquals(PhoneStatus.VERIFIED, service.get(record.phoneId)?.statusEnum)

        // Expired OTP rejected
        val expiredRes = service.submitOtp(record.phoneId, sent.verificationId, "998877", sent.expiresAtMillis, sent.expiresAtMillis + 5_000L)
        assertTrue(expiredRes is OtpVerifyResult.Expired)
        assertEquals(PhoneStatus.FAILED, service.get(record.phoneId)?.statusEnum)

        // After cooldown, request fresh OTP and verify successfully
        gateway.currentNowMillis += 70_000L
        val sent2 = service.requestOtp(record.phoneId) as OtpDispatchResult.CodeSent
        val okRes = service.submitOtp(record.phoneId, sent2.verificationId, "998877", sent2.expiresAtMillis, gateway.currentNowMillis + 2_000L)
        assertTrue(okRes is OtpVerifyResult.Verified)

        val verifiedRec = service.get(record.phoneId)!!
        assertEquals(PhoneStatus.VERIFIED, verifiedRec.statusEnum)
        assertNotNull(verifiedRec.verifiedAt)

        // One-time verification policy blocks redundant OTP requests while already VERIFIED
        val redundant = runCatching { service.requestOtp(record.phoneId) }
        assertTrue(redundant.isFailure)
    }

    @Test
    fun `editing metadata preserves VERIFIED state while changing phone number resets it`() = runBlocking {
        val gateway = FakePhoneVerificationGateway(expectedCode = "123456")
        val service = InMemoryPhoneVaultService(gateway = gateway)
        val rec = service.addPhone("01712345678", "+880", PhoneCategory.GAMING)
        val sent = service.requestOtp(rec.phoneId) as OtpDispatchResult.CodeSent
        service.submitOtp(rec.phoneId, sent.verificationId, "123456", sent.expiresAtMillis, gateway.currentNowMillis)

        val verified = service.get(rec.phoneId)!!
        assertEquals(PhoneStatus.VERIFIED, verified.statusEnum)

        // Metadata edit preserves VERIFIED & verifiedAt
        val metadataUpdated = service.editPhone(rec.phoneId, "+8801712345678", "+880", PhoneCategory.FINANCE, "Updated note")
        assertEquals(PhoneStatus.VERIFIED, metadataUpdated.statusEnum)
        assertEquals(verified.verifiedAt, metadataUpdated.verifiedAt)

        // Phone number change resets verification status & clears verifiedAt
        val numberChanged = service.editPhone(rec.phoneId, "01812345678", "+880", PhoneCategory.FINANCE, "New SIM")
        assertEquals("+8801812345678", numberChanged.normalizedNumber)
        assertEquals(PhoneStatus.UNVERIFIED, numberChanged.statusEnum)
        assertNull(numberChanged.verifiedAt)
    }

    @Test
    fun `unauthorized VERIFIED status modification is rejected`() = runBlocking {
        val service = InMemoryPhoneVaultService()
        val rec = service.addPhone("01712345678", "+880", PhoneCategory.PERSONAL)
        assertFalse(service.attemptUnauthorizedDirectVerify(rec.phoneId, authTokenPhone = null))
        assertFalse(service.attemptUnauthorizedDirectVerify(rec.phoneId, authTokenPhone = "+19998887777"))
        assertTrue(service.attemptUnauthorizedDirectVerify(rec.phoneId, authTokenPhone = "+8801712345678"))
    }

    @Test
    fun `AES256 encrypted backup roundtrip and zero-trust phone verification restore validation`() {
        val crypto = CryptoManager(useInMemoryFallbackForTests = true)
        val verifiedPhone = PhoneRecord(
            phoneId = "ph_1",
            lockId = PhoneNormalizer.deterministicLockId("u1", "+8801712345678"),
            normalizedNumber = "+8801712345678",
            maskedNumber = "+88017****678",
            countryCode = "+880",
            category = PhoneCategory.GAMING.name,
            status = PhoneStatus.VERIFIED.name,
            verificationMethod = "FIREBASE_PHONE_AUTH",
            verifiedAt = Timestamp(1_700_000_000L, 0)
        )
        val snapshot = VaultSnapshot(
            version = 1,
            userUid = "u1",
            phones = listOf(verifiedPhone)
        )
        val json = BackupPayloadCodec.toJsonString(snapshot)
        val encrypted = crypto.encryptBytes(json.toByteArray())
        val checksum = crypto.sha256Hex(encrypted)
        assertEquals(64, checksum.length)

        val decryptedJson = String(crypto.decryptBytes(encrypted))

        // Restore when ownership CANNOT be established -> downgrades VERIFIED to UNVERIFIED
        val untrustedRestore = BackupPayloadCodec.fromJsonString(
            decryptedJson,
            trustedCurrentAuthPhoneNumber = null
        )
        val restoredPhone = untrustedRestore.phones.single()
        assertEquals(PhoneStatus.UNVERIFIED, restoredPhone.statusEnum)
        assertNull(restoredPhone.verifiedAt)

        // Restore when Firebase Auth confirms ownership -> preserves VERIFIED
        val trustedRestore = BackupPayloadCodec.fromJsonString(
            decryptedJson,
            trustedCurrentAuthPhoneNumber = "+8801712345678"
        )
        assertEquals(PhoneStatus.VERIFIED, trustedRestore.phones.single().statusEnum)
    }
}

package com.example.domain

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

data class CountryDialInfo(
    val isoCode: String,
    val name: String,
    val dialCode: String,
    val flagEmoji: String,
    val minNationalDigits: Int,
    val maxNationalDigits: Int,
    val stripLeadingZero: Boolean = true
)

sealed interface PhoneValidationResult {
    data class Valid(
        val normalizedE164: String,
        val maskedNumber: String,
        val country: CountryDialInfo
    ) : PhoneValidationResult

    data class Invalid(val reason: String) : PhoneValidationResult
}

/**
 * Pure Kotlin E.164 phone number normalizer, country code validator, masking formatter,
 * and deterministic lock-ID generator (never exposing raw phone numbers in document IDs).
 */
object PhoneNormalizer {

    val SUPPORTED_COUNTRIES: List<CountryDialInfo> = listOf(
        CountryDialInfo("BD", "Bangladesh", "+880", "\uD83C\uDDE7\uD83C\uDDE9", 10, 10, stripLeadingZero = true),
        CountryDialInfo("US", "United States", "+1", "\uD83C\uDDFA\uD83C\uDDF8", 10, 10, stripLeadingZero = false),
        CountryDialInfo("GB", "United Kingdom", "+44", "\uD83C\uDDEC\uD83C\uDDE7", 10, 10, stripLeadingZero = true),
        CountryDialInfo("IN", "India", "+91", "\uD83C\uDDEE\uD83C\uDDF3", 10, 10, stripLeadingZero = true),
        CountryDialInfo("SG", "Singapore", "+65", "\uD83C\uDDF8\uD83C\uDDEC", 8, 8, stripLeadingZero = false),
        CountryDialInfo("MY", "Malaysia", "+60", "\uD83C\uDDF2\uD83C\uDDFE", 9, 10, stripLeadingZero = true),
        CountryDialInfo("ID", "Indonesia", "+62", "\uD83C\uDDEE\uD83C\uDDE9", 9, 12, stripLeadingZero = true),
        CountryDialInfo("PH", "Philippines", "+63", "\uD83C\uDDF5\uD83C\uDDED", 10, 10, stripLeadingZero = true),
        CountryDialInfo("AE", "United Arab Emirates", "+971", "\uD83C\uDDE6\uD83C\uDDEA", 9, 9, stripLeadingZero = true),
        CountryDialInfo("SA", "Saudi Arabia", "+966", "\uD83C\uDDF8\uD83C\uDDE6", 9, 9, stripLeadingZero = true),
        CountryDialInfo("DE", "Germany", "+49", "\uD83C\uDDE9\uD83C\uDDEA", 10, 11, stripLeadingZero = true),
        CountryDialInfo("FR", "France", "+33", "\uD83C\uDDEB\uD83C\uDDF7", 9, 9, stripLeadingZero = true),
        CountryDialInfo("JP", "Japan", "+81", "\uD83C\uDDEF\uD83C\uDDF5", 10, 10, stripLeadingZero = true),
        CountryDialInfo("KR", "South Korea", "+82", "\uD83C\uDDF0\uD83C\uDDF7", 9, 10, stripLeadingZero = true),
        CountryDialInfo("AU", "Australia", "+61", "\uD83C\uDDE6\uD83C\uDDFA", 9, 9, stripLeadingZero = true),
        CountryDialInfo("BR", "Brazil", "+55", "\uD83C\uDDE7\uD83C\uDDF7", 10, 11, stripLeadingZero = true),
        CountryDialInfo("TR", "Turkey", "+90", "\uD83C\uDDF9\uD83C\uDDF7", 10, 10, stripLeadingZero = true)
    )

    private val countriesByDialLengthDesc = SUPPORTED_COUNTRIES.sortedByDescending { it.dialCode.length }

    fun findCountryByDialCode(dialCode: String): CountryDialInfo? =
        SUPPORTED_COUNTRIES.firstOrNull { it.dialCode == dialCode.trim() }

    fun detectCountryFromE164(e164: String): CountryDialInfo? =
        countriesByDialLengthDesc.firstOrNull { e164.startsWith(it.dialCode) }

    fun normalizeAndValidate(rawInput: String, selectedDialCode: String): PhoneValidationResult {
        val trimmedCode = selectedDialCode.trim()
        if (!trimmedCode.startsWith("+") || trimmedCode.length !in 2..5 || !trimmedCode.drop(1).all { it.isDigit() }) {
            return PhoneValidationResult.Invalid("Invalid country dial code.")
        }
        val country = findCountryByDialCode(trimmedCode)
            ?: CountryDialInfo("INTL", "International", trimmedCode, "\uD83C\uDF10", 6, 14, stripLeadingZero = true)

        val cleaned = rawInput.trim().replace(Regex("[\\s\\-().]"), "")
        if (cleaned.isEmpty()) {
            return PhoneValidationResult.Invalid("Phone number is required.")
        }

        val codeDigits = trimmedCode.drop(1)
        val nationalDigits: String = when {
            cleaned.startsWith("+") -> {
                val allDigits = cleaned.drop(1)
                if (!allDigits.all { it.isDigit() }) {
                    return PhoneValidationResult.Invalid("Phone number must contain digits only.")
                }
                if (!allDigits.startsWith(codeDigits)) {
                    return PhoneValidationResult.Invalid("Country code mismatch with selected $trimmedCode.")
                }
                allDigits.removePrefix(codeDigits)
            }
            cleaned.startsWith("00$codeDigits") -> {
                val rest = cleaned.drop(2 + codeDigits.length)
                if (!rest.all { it.isDigit() }) {
                    return PhoneValidationResult.Invalid("Phone number must contain digits only.")
                }
                rest
            }
            else -> {
                if (!cleaned.all { it.isDigit() }) {
                    return PhoneValidationResult.Invalid("Phone number must contain digits only.")
                }
                if (country.stripLeadingZero && cleaned.startsWith("0") && cleaned.length > country.minNationalDigits) {
                    cleaned.drop(1)
                } else {
                    cleaned
                }
            }
        }

        val strippedNational = if (country.stripLeadingZero && nationalDigits.startsWith("0") &&
            nationalDigits.length > country.minNationalDigits
        ) {
            nationalDigits.drop(1)
        } else {
            nationalDigits
        }

        if (strippedNational.length !in country.minNationalDigits..country.maxNationalDigits) {
            val expectedRange = if (country.minNationalDigits == country.maxNationalDigits) {
                "${country.minNationalDigits}"
            } else {
                "${country.minNationalDigits}-${country.maxNationalDigits}"
            }
            return PhoneValidationResult.Invalid(
                "Invalid ${country.name} number length (expected $expectedRange digits after $trimmedCode)."
            )
        }

        val e164 = "$trimmedCode$strippedNational"
        if (!e164.matches(Regex("^\\+[1-9][0-9]{6,14}$"))) {
            return PhoneValidationResult.Invalid("Number does not conform to E.164 format.")
        }

        return PhoneValidationResult.Valid(
            normalizedE164 = e164,
            maskedNumber = maskE164(e164, trimmedCode),
            country = country
        )
    }

    fun maskE164(e164: String, dialCode: String): String {
        val local = e164.removePrefix(dialCode)
        return when {
            local.length <= 4 -> "$dialCode****"
            local.length <= 7 -> "$dialCode${local.take(1)}***${local.takeLast(2)}"
            else -> "$dialCode${local.take(2)}****${local.takeLast(3)}"
        }
    }

    /**
     * Deterministic per-user lock identifier (SHA-256 hex of uid + normalized E.164).
     * Never exposes the raw phone number in Firestore document IDs.
     */
    fun deterministicLockId(uid: String, normalizedE164: String): String {
        require(uid.isNotBlank()) { "User ID required for lock calculation" }
        val input = "neon_vault_phone_lock:v1:$uid:$normalizedE164"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(40)
    }
}

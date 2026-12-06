package com.example.domain

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

enum class AccountStatus(val label: String) {
    ACTIVE("Active"),
    IDLE("Idle"),
    SUSPENDED("Suspended"),
    ARCHIVED("Archived");

    companion object {
        fun fromRaw(raw: String?): AccountStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class EmailCategory(val label: String) {
    PRIMARY("Primary"),
    GAMING("Gaming"),
    FINANCE("Finance"),
    RECOVERY("Recovery"),
    WORK("Work"),
    OTHER("Other");

    companion object {
        fun fromRaw(raw: String?): EmailCategory =
            entries.firstOrNull { it.name == raw } ?: GAMING
    }
}

enum class EmailStatus(val label: String) {
    ACTIVE("Active"),
    VERIFIED("Verified"),
    RESTRICTED("Restricted"),
    ARCHIVED("Archived");

    companion object {
        fun fromRaw(raw: String?): EmailStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class PhoneCategory(val label: String) {
    PERSONAL("Personal"),
    GAMING("Gaming"),
    FINANCE("Finance"),
    RECOVERY("Recovery"),
    BUSINESS("Business"),
    OTHER("Other");

    companion object {
        fun fromRaw(raw: String?): PhoneCategory =
            entries.firstOrNull { it.name == raw } ?: GAMING
    }
}

enum class PhoneStatus(val label: String) {
    UNVERIFIED("Unverified"),
    PENDING("Pending OTP"),
    VERIFIED("Verified"),
    FAILED("Failed"),
    REVOKED("Revoked");

    companion object {
        fun fromRaw(raw: String?): PhoneStatus =
            entries.firstOrNull { it.name == raw } ?: UNVERIFIED
    }
}

enum class TransactionType(val label: String, val isCashInflow: Boolean, val isPnlEntry: Boolean) {
    DEPOSIT("Deposit", true, false),
    WITHDRAWAL("Withdrawal", false, false),
    INCOME("Daily Income", true, false),
    EXPENSE("Daily Expense", false, false),
    PROFIT_ENTRY("Verified Profit", true, true),
    LOSS_ENTRY("Verified Loss", false, true);

    companion object {
        fun fromRaw(raw: String?): TransactionType =
            entries.firstOrNull { it.name == raw } ?: DEPOSIT
    }
}

enum class BackupStatus(val label: String) {
    COMPLETED("Encrypted & Synced"),
    RESTORED("Restored"),
    VERIFIED("Integrity Verified"),
    FAILED("Failed");

    companion object {
        fun fromRaw(raw: String?): BackupStatus =
            entries.firstOrNull { it.name == raw } ?: COMPLETED
    }
}

enum class AuditSeverity {
    INFO,
    WARNING,
    CRITICAL;

    companion object {
        fun fromRaw(raw: String?): AuditSeverity =
            entries.firstOrNull { it.name == raw } ?: INFO
    }
}

@Keep
@IgnoreExtraProperties
data class UserProfile(
    val uid: String = "",
    val displayName: String = "Vault Operator",
    val email: String? = null,
    val reportEmail: String? = null,
    val dailyReportEnabled: Boolean = false,
    val reportTimeHour: Int = 21,
    val reportTimeMinute: Int = 0,
    val autoBackupEnabled: Boolean = true,
    val nextReferenceSeq: Long = 1L,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class GamingAccount(
    @DocumentId val id: String = "",
    val serialNumber: String = "",
    val referenceNumber: Long = 0L,
    val accountName: String = "",
    val accountIdentifier: String = "",
    val emailAddress: String? = null,
    val phoneNumber: String? = null,
    val registrationDate: String? = null,
    val notes: String? = null,
    val status: String = AccountStatus.ACTIVE.name,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val statusEnum: AccountStatus get() = AccountStatus.fromRaw(status)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "serialNumber" to serialNumber,
        "referenceNumber" to referenceNumber,
        "accountName" to accountName.trim(),
        "accountIdentifier" to accountIdentifier.trim(),
        "emailAddress" to emailAddress?.trim()?.takeIf { it.isNotEmpty() },
        "phoneNumber" to phoneNumber?.trim()?.takeIf { it.isNotEmpty() },
        "registrationDate" to registrationDate?.trim()?.takeIf { it.isNotEmpty() },
        "notes" to notes?.trim()?.takeIf { it.isNotEmpty() },
        "status" to AccountStatus.fromRaw(status).name,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null }.mapValues { it.value!! }
}

@Keep
@IgnoreExtraProperties
data class EmailRecord(
    @DocumentId val id: String = "",
    val emailAddress: String = "",
    val category: String = EmailCategory.GAMING.name,
    val status: String = EmailStatus.ACTIVE.name,
    val registrationHistory: String? = null,
    val notes: String? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val categoryEnum: EmailCategory get() = EmailCategory.fromRaw(category)
    val statusEnum: EmailStatus get() = EmailStatus.fromRaw(status)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "emailAddress" to emailAddress.trim().lowercase(),
        "category" to EmailCategory.fromRaw(category).name,
        "status" to EmailStatus.fromRaw(status).name,
        "registrationHistory" to registrationHistory?.trim()?.takeIf { it.isNotEmpty() },
        "notes" to notes?.trim()?.takeIf { it.isNotEmpty() },
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null }.mapValues { it.value!! }
}

@Keep
@IgnoreExtraProperties
data class PhoneRecord(
    val phoneId: String = "",
    val lockId: String = "",
    val normalizedNumber: String = "",
    val maskedNumber: String = "",
    val countryCode: String = "+880",
    val category: String = PhoneCategory.GAMING.name,
    val status: String = PhoneStatus.UNVERIFIED.name,
    val verificationMethod: String? = null,
    val registrationHistory: String? = null,
    val notes: String? = null,
    val verifiedAt: Timestamp? = null,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val categoryEnum: PhoneCategory get() = PhoneCategory.fromRaw(category)
    val statusEnum: PhoneStatus get() = PhoneStatus.fromRaw(status)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "phoneId" to phoneId,
        "lockId" to lockId,
        "normalizedNumber" to normalizedNumber,
        "maskedNumber" to maskedNumber,
        "countryCode" to countryCode,
        "category" to PhoneCategory.fromRaw(category).name,
        "status" to PhoneStatus.fromRaw(status).name,
        "verificationMethod" to verificationMethod?.takeIf { it.isNotEmpty() },
        "registrationHistory" to registrationHistory?.trim()?.takeIf { it.isNotEmpty() },
        "notes" to notes?.trim()?.takeIf { it.isNotEmpty() },
        "verifiedAt" to verifiedAt,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null }.mapValues { it.value!! }
}

@Keep
@IgnoreExtraProperties
data class FinancialTransaction(
    val transactionId: String = "",
    val dateMillis: Long = System.currentTimeMillis(),
    val type: String = TransactionType.DEPOSIT.name,
    val amount: Double = 0.0,
    val description: String = "",
    val associatedAccountId: String? = null,
    val associatedAccountName: String? = null,
    val verifiedProfit: Boolean = false,
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val typeEnum: TransactionType get() = TransactionType.fromRaw(type)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "transactionId" to transactionId,
        "dateMillis" to dateMillis,
        "type" to TransactionType.fromRaw(type).name,
        "amount" to amount,
        "description" to description.trim(),
        "associatedAccountId" to associatedAccountId?.takeIf { it.isNotBlank() },
        "associatedAccountName" to associatedAccountName?.takeIf { it.isNotBlank() },
        "verifiedProfit" to verifiedProfit,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null }.mapValues { it.value!! }
}

@Keep
@IgnoreExtraProperties
data class BackupRecord(
    val backupId: String = "",
    val version: Long = 1L,
    val storagePath: String = "",
    val checksumSha256: String = "",
    val recordCount: Long = 0L,
    val encryptedSizeBytes: Long = 0L,
    val status: String = BackupStatus.COMPLETED.name,
    val notes: String? = null,
    val createdAt: Timestamp? = null
) {
    val statusEnum: BackupStatus get() = BackupStatus.fromRaw(status)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "backupId" to backupId,
        "version" to version,
        "storagePath" to storagePath,
        "checksumSha256" to checksumSha256,
        "recordCount" to recordCount,
        "encryptedSizeBytes" to encryptedSizeBytes,
        "status" to BackupStatus.fromRaw(status).name,
        "notes" to notes?.trim()?.takeIf { it.isNotEmpty() },
        "createdAt" to FieldValue.serverTimestamp()
    ).filterValues { it != null }.mapValues { it.value!! }
}

@Keep
@IgnoreExtraProperties
data class AuditLog(
    @DocumentId val id: String = "",
    val eventType: String = "",
    val summary: String = "",
    val severity: String = AuditSeverity.INFO.name,
    val createdAt: Timestamp? = null
) {
    val severityEnum: AuditSeverity get() = AuditSeverity.fromRaw(severity)
}

data class FinancialSummary(
    val totalDeposits: Double = 0.0,
    val totalWithdrawals: Double = 0.0,
    val totalIncome: Double = 0.0,
    val totalExpenses: Double = 0.0,
    val netCashFlowBalance: Double = 0.0,
    val userEnteredProfit: Double = 0.0,
    val userEnteredLoss: Double = 0.0,
    val netVerifiedProfitLoss: Double = 0.0,
    val totalTransactions: Int = 0
)

data class PhoneStats(
    val totalNumbers: Int = 0,
    val verifiedNumbers: Int = 0,
    val pendingNumbers: Int = 0,
    val unverifiedNumbers: Int = 0
)

enum class MessageDirection(val label: String) {
    INBOUND("Received"),
    OUTBOUND("Sent");

    companion object {
        fun fromRaw(raw: String?): MessageDirection =
            entries.firstOrNull { it.name == raw } ?: OUTBOUND
    }
}

enum class MessageDeliveryStatus(val label: String) {
    SENT("Sent"),
    DELIVERED("Delivered"),
    RECEIVED("Received"),
    QUEUED_DEVICE("Device App"),
    FAILED("Send Failed");

    companion object {
        fun fromRaw(raw: String?): MessageDeliveryStatus =
            entries.firstOrNull { it.name == raw } ?: SENT
    }
}

@Keep
@IgnoreExtraProperties
data class EmailMessage(
    val messageId: String = "",
    val emailAccountAddress: String = "",
    val peerAddress: String = "",
    val subject: String = "",
    val body: String = "",
    val direction: String = MessageDirection.OUTBOUND.name,
    val deliveryStatus: String = MessageDeliveryStatus.SENT.name,
    val messageRead: Boolean = true,
    val starred: Boolean = false,
    val sentAtMillis: Long = System.currentTimeMillis(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val directionEnum: MessageDirection get() = MessageDirection.fromRaw(direction)
    val deliveryStatusEnum: MessageDeliveryStatus get() = MessageDeliveryStatus.fromRaw(deliveryStatus)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "messageId" to messageId,
        "emailAccountAddress" to emailAccountAddress.trim().lowercase(),
        "peerAddress" to peerAddress.trim().lowercase(),
        "subject" to subject.trim().take(200).ifBlank { "(No Subject)" },
        "body" to body.trim().take(20000),
        "direction" to MessageDirection.fromRaw(direction).name,
        "deliveryStatus" to MessageDeliveryStatus.fromRaw(deliveryStatus).name,
        "messageRead" to messageRead,
        "starred" to starred,
        "sentAtMillis" to sentAtMillis,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

@Keep
@IgnoreExtraProperties
data class PhoneMessage(
    val messageId: String = "",
    val ownerPhoneNumber: String = "",
    val peerNumber: String = "",
    val body: String = "",
    val direction: String = MessageDirection.OUTBOUND.name,
    val deliveryStatus: String = MessageDeliveryStatus.SENT.name,
    val messageRead: Boolean = true,
    val starred: Boolean = false,
    val sentAtMillis: Long = System.currentTimeMillis(),
    val createdAt: Timestamp? = null,
    val updatedAt: Timestamp? = null
) {
    val directionEnum: MessageDirection get() = MessageDirection.fromRaw(direction)
    val deliveryStatusEnum: MessageDeliveryStatus get() = MessageDeliveryStatus.fromRaw(deliveryStatus)

    fun toCreateMap(): Map<String, Any> = mapOf(
        "messageId" to messageId,
        "ownerPhoneNumber" to ownerPhoneNumber.trim(),
        "peerNumber" to peerNumber.trim().take(24),
        "body" to body.trim().take(2000),
        "direction" to MessageDirection.fromRaw(direction).name,
        "deliveryStatus" to MessageDeliveryStatus.fromRaw(deliveryStatus).name,
        "messageRead" to messageRead,
        "starred" to starred,
        "sentAtMillis" to sentAtMillis,
        "createdAt" to FieldValue.serverTimestamp(),
        "updatedAt" to FieldValue.serverTimestamp()
    )
}

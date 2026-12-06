package com.example.domain

import com.google.firebase.Timestamp
import org.json.JSONArray
import org.json.JSONObject

data class EmailMessageBackupItem(
    val emailId: String = "",
    val message: EmailMessage = EmailMessage()
)

data class PhoneMessageBackupItem(
    val phoneId: String = "",
    val message: PhoneMessage = PhoneMessage()
)

data class VaultSnapshot(
    val version: Int = 2,
    val exportedAtMillis: Long = System.currentTimeMillis(),
    val userUid: String = "",
    val accounts: List<GamingAccount> = emptyList(),
    val emails: List<EmailRecord> = emptyList(),
    val phones: List<PhoneRecord> = emptyList(),
    val transactions: List<FinancialTransaction> = emptyList(),
    val emailMessages: List<EmailMessageBackupItem> = emptyList(),
    val phoneMessages: List<PhoneMessageBackupItem> = emptyList()
)

/**
 * Serializes/deserializes NEON VAULT records to JSON & CSV, and enforces strict verification-status
 * safety during backup restore (never blindly restoring VERIFIED status without trusted proof).
 */
object BackupPayloadCodec {

    fun toJsonString(snapshot: VaultSnapshot): String {
        val root = JSONObject().apply {
            put("version", snapshot.version)
            put("exportedAtMillis", snapshot.exportedAtMillis)
            put("userUid", snapshot.userUid)
            put("accounts", JSONArray().apply {
                snapshot.accounts.forEach { acc ->
                    put(JSONObject().apply {
                        put("id", acc.id)
                        put("serialNumber", acc.serialNumber)
                        put("referenceNumber", acc.referenceNumber)
                        put("accountName", acc.accountName)
                        put("accountIdentifier", acc.accountIdentifier)
                        put("emailAddress", acc.emailAddress ?: "")
                        put("phoneNumber", acc.phoneNumber ?: "")
                        put("registrationDate", acc.registrationDate ?: "")
                        put("notes", acc.notes ?: "")
                        put("status", acc.status)
                    })
                }
            })
            put("emails", JSONArray().apply {
                snapshot.emails.forEach { em ->
                    put(JSONObject().apply {
                        put("id", em.id)
                        put("emailAddress", em.emailAddress)
                        put("category", em.category)
                        put("status", em.status)
                        put("registrationHistory", em.registrationHistory ?: "")
                        put("notes", em.notes ?: "")
                    })
                }
            })
            put("phones", JSONArray().apply {
                snapshot.phones.forEach { ph ->
                    put(JSONObject().apply {
                        put("phoneId", ph.phoneId)
                        put("lockId", ph.lockId)
                        put("normalizedNumber", ph.normalizedNumber)
                        put("maskedNumber", ph.maskedNumber)
                        put("countryCode", ph.countryCode)
                        put("category", ph.category)
                        put("status", ph.status)
                        put("verificationMethod", ph.verificationMethod ?: "")
                        put("registrationHistory", ph.registrationHistory ?: "")
                        put("notes", ph.notes ?: "")
                        put("createdAtSeconds", ph.createdAt?.seconds ?: 0L)
                        put("verifiedAtSeconds", ph.verifiedAt?.seconds ?: 0L)
                    })
                }
            })
            put("transactions", JSONArray().apply {
                snapshot.transactions.forEach { tx ->
                    put(JSONObject().apply {
                        put("transactionId", tx.transactionId)
                        put("dateMillis", tx.dateMillis)
                        put("type", tx.type)
                        put("amount", tx.amount)
                        put("description", tx.description)
                        put("associatedAccountId", tx.associatedAccountId ?: "")
                        put("associatedAccountName", tx.associatedAccountName ?: "")
                        put("verifiedProfit", tx.verifiedProfit)
                    })
                }
            })
            put("emailMessages", JSONArray().apply {
                snapshot.emailMessages.forEach { item ->
                    val m = item.message
                    put(JSONObject().apply {
                        put("emailId", item.emailId)
                        put("messageId", m.messageId)
                        put("emailAccountAddress", m.emailAccountAddress)
                        put("peerAddress", m.peerAddress)
                        put("subject", m.subject)
                        put("body", m.body)
                        put("direction", m.direction)
                        put("deliveryStatus", m.deliveryStatus)
                        put("messageRead", m.messageRead)
                        put("starred", m.starred)
                        put("sentAtMillis", m.sentAtMillis)
                    })
                }
            })
            put("phoneMessages", JSONArray().apply {
                snapshot.phoneMessages.forEach { item ->
                    val m = item.message
                    put(JSONObject().apply {
                        put("phoneId", item.phoneId)
                        put("messageId", m.messageId)
                        put("ownerPhoneNumber", m.ownerPhoneNumber)
                        put("peerNumber", m.peerNumber)
                        put("body", m.body)
                        put("direction", m.direction)
                        put("deliveryStatus", m.deliveryStatus)
                        put("messageRead", m.messageRead)
                        put("starred", m.starred)
                        put("sentAtMillis", m.sentAtMillis)
                    })
                }
            })
        }
        return root.toString(2)
    }

    fun fromJsonString(
        jsonString: String,
        trustedCurrentAuthPhoneNumber: String? = null
    ): VaultSnapshot {
        val root = JSONObject(jsonString)
        val version = root.optInt("version", 1)
        val exportedAt = root.optLong("exportedAtMillis", System.currentTimeMillis())
        val userUid = root.optString("userUid", "")

        val accountsArr = root.optJSONArray("accounts") ?: JSONArray()
        val accounts = (0 until accountsArr.length()).map { idx ->
            val o = accountsArr.getJSONObject(idx)
            GamingAccount(
                id = o.optString("id"),
                serialNumber = o.optString("serialNumber"),
                referenceNumber = o.optLong("referenceNumber", (idx + 1).toLong()),
                accountName = o.optString("accountName"),
                accountIdentifier = o.optString("accountIdentifier"),
                emailAddress = o.optString("emailAddress").takeIf { it.isNotBlank() },
                phoneNumber = o.optString("phoneNumber").takeIf { it.isNotBlank() },
                registrationDate = o.optString("registrationDate").takeIf { it.isNotBlank() },
                notes = o.optString("notes").takeIf { it.isNotBlank() },
                status = AccountStatus.fromRaw(o.optString("status")).name
            )
        }

        val emailsArr = root.optJSONArray("emails") ?: JSONArray()
        val emails = (0 until emailsArr.length()).map { idx ->
            val o = emailsArr.getJSONObject(idx)
            EmailRecord(
                id = o.optString("id"),
                emailAddress = o.optString("emailAddress"),
                category = EmailCategory.fromRaw(o.optString("category")).name,
                status = EmailStatus.fromRaw(o.optString("status")).name,
                registrationHistory = o.optString("registrationHistory").takeIf { it.isNotBlank() },
                notes = o.optString("notes").takeIf { it.isNotBlank() }
            )
        }

        val phonesArr = root.optJSONArray("phones") ?: JSONArray()
        val phones = (0 until phonesArr.length()).map { idx ->
            val o = phonesArr.getJSONObject(idx)
            val verifiedSec = o.optLong("verifiedAtSeconds", 0L)
            val createdSec = o.optLong("createdAtSeconds", 0L)
            val rawRecord = PhoneRecord(
                phoneId = o.optString("phoneId"),
                lockId = o.optString("lockId"),
                normalizedNumber = o.optString("normalizedNumber"),
                maskedNumber = o.optString("maskedNumber"),
                countryCode = o.optString("countryCode"),
                category = PhoneCategory.fromRaw(o.optString("category")).name,
                status = PhoneStatus.fromRaw(o.optString("status")).name,
                verificationMethod = o.optString("verificationMethod").takeIf { it.isNotBlank() },
                registrationHistory = o.optString("registrationHistory").takeIf { it.isNotBlank() },
                notes = o.optString("notes").takeIf { it.isNotBlank() },
                verifiedAt = if (verifiedSec > 0L) Timestamp(verifiedSec, 0) else null,
                createdAt = if (createdSec > 0L) Timestamp(createdSec, 0) else null
            )
            validateRestoredPhone(rawRecord, trustedCurrentAuthPhoneNumber)
        }

        val txArr = root.optJSONArray("transactions") ?: JSONArray()
        val transactions = (0 until txArr.length()).map { idx ->
            val o = txArr.getJSONObject(idx)
            FinancialTransaction(
                transactionId = o.optString("transactionId"),
                dateMillis = o.optLong("dateMillis", System.currentTimeMillis()),
                type = TransactionType.fromRaw(o.optString("type")).name,
                amount = o.optDouble("amount", 0.0),
                description = o.optString("description"),
                associatedAccountId = o.optString("associatedAccountId").takeIf { it.isNotBlank() },
                associatedAccountName = o.optString("associatedAccountName").takeIf { it.isNotBlank() },
                verifiedProfit = o.optBoolean("verifiedProfit", false)
            )
        }

        val emailMsgArr = root.optJSONArray("emailMessages") ?: JSONArray()
        val emailMessages = (0 until emailMsgArr.length()).map { idx ->
            val o = emailMsgArr.getJSONObject(idx)
            EmailMessageBackupItem(
                emailId = o.optString("emailId"),
                message = EmailMessage(
                    messageId = o.optString("messageId"),
                    emailAccountAddress = o.optString("emailAccountAddress"),
                    peerAddress = o.optString("peerAddress"),
                    subject = o.optString("subject"),
                    body = o.optString("body"),
                    direction = MessageDirection.fromRaw(o.optString("direction")).name,
                    deliveryStatus = MessageDeliveryStatus.fromRaw(o.optString("deliveryStatus")).name,
                    messageRead = o.optBoolean("messageRead", true),
                    starred = o.optBoolean("starred", false),
                    sentAtMillis = o.optLong("sentAtMillis", System.currentTimeMillis())
                )
            )
        }

        val phoneMsgArr = root.optJSONArray("phoneMessages") ?: JSONArray()
        val phoneMessages = (0 until phoneMsgArr.length()).map { idx ->
            val o = phoneMsgArr.getJSONObject(idx)
            PhoneMessageBackupItem(
                phoneId = o.optString("phoneId"),
                message = PhoneMessage(
                    messageId = o.optString("messageId"),
                    ownerPhoneNumber = o.optString("ownerPhoneNumber"),
                    peerNumber = o.optString("peerNumber"),
                    body = o.optString("body"),
                    direction = MessageDirection.fromRaw(o.optString("direction")).name,
                    deliveryStatus = MessageDeliveryStatus.fromRaw(o.optString("deliveryStatus")).name,
                    messageRead = o.optBoolean("messageRead", true),
                    starred = o.optBoolean("starred", false),
                    sentAtMillis = o.optLong("sentAtMillis", System.currentTimeMillis())
                )
            )
        }

        return VaultSnapshot(
            version = version,
            exportedAtMillis = exportedAt,
            userUid = userUid,
            accounts = accounts,
            emails = emails,
            phones = phones,
            transactions = transactions,
            emailMessages = emailMessages,
            phoneMessages = phoneMessages
        )
    }

    /**
     * Never restore a VERIFIED status blindly.
     * A restored phone record only keeps VERIFIED status if the authenticated Firebase user's
     * currently verified phone_number matches normalizedNumber AND trusted verification metadata exists.
     * Otherwise, it is downgraded to UNVERIFIED with an audit note in registrationHistory.
     */
    fun validateRestoredPhone(
        record: PhoneRecord,
        trustedCurrentAuthPhoneNumber: String?
    ): PhoneRecord {
        val isTrustedMatch = record.statusEnum == PhoneStatus.VERIFIED &&
            !trustedCurrentAuthPhoneNumber.isNullOrBlank() &&
            trustedCurrentAuthPhoneNumber == record.normalizedNumber &&
            record.verificationMethod == "FIREBASE_PHONE_AUTH" &&
            record.verifiedAt != null

        return if (isTrustedMatch) {
            record
        } else if (record.statusEnum == PhoneStatus.VERIFIED) {
            val prevHistory = record.registrationHistory?.takeIf { it.isNotBlank() }
            val auditLine = "Restored from encrypted backup (re-verification required)"
            record.copy(
                status = PhoneStatus.UNVERIFIED.name,
                verifiedAt = null,
                verificationMethod = null,
                registrationHistory = if (prevHistory != null) "$prevHistory\n$auditLine" else auditLine
            )
        } else {
            record.copy(
                verifiedAt = null,
                status = if (record.statusEnum == PhoneStatus.PENDING) PhoneStatus.UNVERIFIED.name else record.status
            )
        }
    }

    fun toCsvString(snapshot: VaultSnapshot): String {
        val sb = StringBuilder()
        sb.appendLine("SECTION,ID,PRIMARY_LABEL,SECONDARY_VALUE,CATEGORY_OR_TYPE,STATUS,AMOUNT_OR_EXTRA,NOTES")
        snapshot.accounts.forEach { acc ->
            sb.appendLine(
                listOf(
                    "ACCOUNT",
                    acc.serialNumber,
                    acc.accountName,
                    acc.accountIdentifier,
                    acc.emailAddress ?: "",
                    acc.status,
                    acc.registrationDate ?: "",
                    acc.notes ?: ""
                ).joinToString(",") { escapeCsv(it) }
            )
        }
        snapshot.emails.forEach { em ->
            sb.appendLine(
                listOf(
                    "EMAIL",
                    em.id,
                    em.emailAddress,
                    em.registrationHistory ?: "",
                    em.category,
                    em.status,
                    "",
                    em.notes ?: ""
                ).joinToString(",") { escapeCsv(it) }
            )
        }
        snapshot.phones.forEach { ph ->
            sb.appendLine(
                listOf(
                    "PHONE",
                    ph.phoneId,
                    ph.normalizedNumber,
                    ph.countryCode,
                    ph.category,
                    ph.status,
                    ph.verifiedAt?.seconds?.toString() ?: "",
                    ph.notes ?: ""
                ).joinToString(",") { escapeCsv(it) }
            )
        }
        snapshot.transactions.forEach { tx ->
            sb.appendLine(
                listOf(
                    "TRANSACTION",
                    tx.transactionId,
                    tx.description,
                    tx.associatedAccountName ?: "",
                    tx.type,
                    if (tx.verifiedProfit) "VERIFIED_PNL" else "CASH_FLOW",
                    tx.amount.toString(),
                    tx.dateMillis.toString()
                ).joinToString(",") { escapeCsv(it) }
            )
        }
        snapshot.emailMessages.forEach { item ->
            val m = item.message
            sb.appendLine(
                listOf(
                    "EMAIL_INBOX",
                    m.messageId,
                    m.emailAccountAddress,
                    m.peerAddress,
                    "${m.direction}:${m.subject}",
                    m.deliveryStatus,
                    m.sentAtMillis.toString(),
                    m.body
                ).joinToString(",") { escapeCsv(it) }
            )
        }
        snapshot.phoneMessages.forEach { item ->
            val m = item.message
            sb.appendLine(
                listOf(
                    "PHONE_INBOX",
                    m.messageId,
                    m.ownerPhoneNumber,
                    m.peerNumber,
                    m.direction,
                    m.deliveryStatus,
                    m.sentAtMillis.toString(),
                    m.body
                ).joinToString(",") { escapeCsv(it) }
            )
        }
        return sb.toString()
    }

    private fun escapeCsv(value: String): String {
        val cleaned = value.replace("\r", " ").replace("\n", " ")
        return if (cleaned.contains(",") || cleaned.contains("\"")) {
            "\"${cleaned.replace("\"", "\"\"")}\""
        } else {
            cleaned
        }
    }
}

package com.example.data.remote

import android.app.Activity
import android.content.Context
import android.util.Log
import com.example.R
import com.example.data.local.EncryptedAccountEntity
import com.example.data.local.EncryptedEmailEntity
import com.example.data.local.EncryptedEmailMessageEntity
import com.example.data.local.EncryptedPhoneEntity
import com.example.data.local.EncryptedPhoneMessageEntity
import com.example.data.local.EncryptedTransactionEntity
import com.example.data.local.LocalBackupEntity
import com.example.data.local.VaultDatabase
import com.example.domain.AccountStatus
import com.example.domain.AuditLog
import com.example.domain.AuditSeverity
import com.example.domain.BackupPayloadCodec
import com.example.domain.BackupRecord
import com.example.domain.BackupStatus
import com.example.domain.EmailCategory
import com.example.domain.EmailMessage
import com.example.domain.EmailMessageBackupItem
import com.example.domain.EmailRecord
import com.example.domain.EmailStatus
import com.example.domain.FinancialTransaction
import com.example.domain.GamingAccount
import com.example.domain.MessageDeliveryStatus
import com.example.domain.MessageDirection
import com.example.domain.PhoneCategory
import com.example.domain.PhoneMessage
import com.example.domain.PhoneMessageBackupItem
import com.example.domain.PhoneNormalizer
import com.example.domain.PhoneRecord
import com.example.domain.PhoneStats
import com.example.domain.PhoneStatus
import com.example.domain.PhoneValidationResult
import com.example.domain.TransactionType
import com.example.domain.UserProfile
import com.example.domain.VaultSnapshot
import com.example.security.CryptoManager
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.AggregateSource
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.storage.FirebaseStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class DuplicatePhoneException(message: String) : Exception(message)

data class PhonePageResult(
    val items: List<PhoneRecord>,
    val lastSnapshot: DocumentSnapshot?,
    val hasMore: Boolean
)

data class InboxSendResult<T>(
    val message: T,
    val cloudDispatched: Boolean,
    val statusNote: String
)

class VaultRepository(
    private val context: Context,
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
    private val cryptoManager: CryptoManager = CryptoManager(),
    private val localDb: VaultDatabase = VaultDatabase.getInstance(context),
    val phoneGateway: PhoneVerificationGateway = FirebasePhoneVerificationGateway(auth)
) {
    constructor(context: Context) : this(
        context = context.applicationContext,
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing NEON VAULT.")

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    // --- User Profile & Sequential Reference Counter ---

    suspend fun ensureUserProfile(): Result<UserProfile> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            val docRef = userDoc(uid)
            val snap = docRef.get().await()
            if (snap.exists()) {
                val existing = snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                Result.success(existing ?: UserProfile(uid = uid))
            } else {
                val user = auth.currentUser
                val payload = mapOf(
                    "uid" to uid,
                    "displayName" to (user?.displayName?.takeIf { it.isNotBlank() } ?: "Vault Operator"),
                    "email" to user?.email,
                    "reportEmail" to user?.email,
                    "dailyReportEnabled" to false,
                    "reportTimeHour" to 21,
                    "reportTimeMinute" to 0,
                    "autoBackupEnabled" to true,
                    "nextReferenceSeq" to 1L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                ).filterValues { it != null }.mapValues { it.value!! }
                docRef.set(payload).await()
                val created = docRef.get().await().toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                Result.success(created ?: UserProfile(uid = uid))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(userId: String): Flow<UserProfile?> = flow {
        val path = "users/$userId"
        emitAll(
            userDoc(userId)
                .snapshots()
                .map { snap ->
                    if (snap.exists()) {
                        snap.toObject(UserProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    } else null
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, userId)
                }
        )
    }

    suspend fun updateUserSettings(
        displayName: String,
        reportEmail: String?,
        dailyReportEnabled: Boolean,
        reportTimeHour: Int,
        reportTimeMinute: Int,
        autoBackupEnabled: Boolean
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid"
        return try {
            require(displayName.trim().length in 1..100) { "Display name must be 1–100 characters." }
            val updates = mutableMapOf<String, Any>(
                "displayName" to displayName.trim(),
                "dailyReportEnabled" to dailyReportEnabled,
                "reportTimeHour" to reportTimeHour.coerceIn(0, 23),
                "reportTimeMinute" to reportTimeMinute.coerceIn(0, 59),
                "autoBackupEnabled" to autoBackupEnabled,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            if (!reportEmail.isNullOrBlank()) {
                updates["reportEmail"] = reportEmail.trim()
            }
            userDoc(uid).update(updates).await()
            logAuditEvent(uid, "SETTINGS_UPDATED", "Updated vault report & backup configuration", AuditSeverity.INFO)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    // --- Gaming Accounts ---

    fun observeAccounts(userId: String): Flow<List<GamingAccount>> = flow {
        val path = "users/$userId/accounts"
        emitAll(
            userDoc(userId).collection("accounts")
                .orderBy("referenceNumber", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    val items = snapshot.toObjects(
                        GamingAccount::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    cacheAccountsEncrypted(userId, items)
                    items
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    suspend fun addAccount(
        accountName: String,
        accountIdentifier: String,
        emailAddress: String?,
        phoneNumber: String?,
        registrationDate: String?,
        notes: String?,
        status: AccountStatus
    ): Result<GamingAccount> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/accounts"
        return try {
            require(accountName.trim().isNotEmpty()) { "Account name is required." }
            require(accountIdentifier.trim().isNotEmpty()) { "Account ID / username is required." }
            ensureUserProfile().getOrThrow()

            val created = db.runTransaction { tx ->
                val userRef = userDoc(uid)
                val userSnap = tx.get(userRef)
                val seq = (userSnap.getLong("nextReferenceSeq") ?: 1L).coerceAtLeast(1L)
                val serial = "NV-%05d".format(seq)
                val accRef = userRef.collection("accounts").document()

                val model = GamingAccount(
                    id = accRef.id,
                    serialNumber = serial,
                    referenceNumber = seq,
                    accountName = accountName.trim(),
                    accountIdentifier = accountIdentifier.trim(),
                    emailAddress = emailAddress?.trim()?.takeIf { it.isNotEmpty() },
                    phoneNumber = phoneNumber?.trim()?.takeIf { it.isNotEmpty() },
                    registrationDate = registrationDate?.trim()?.takeIf { it.isNotEmpty() },
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                    status = status.name
                )
                tx.update(
                    userRef,
                    mapOf(
                        "nextReferenceSeq" to (seq + 1L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.set(accRef, model.toCreateMap())
                model
            }.await()

            logAuditEvent(uid, "ACCOUNT_ADDED", "Added gaming account ${created.serialNumber}", AuditSeverity.INFO)
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateAccount(
        accountId: String,
        accountName: String,
        accountIdentifier: String,
        emailAddress: String?,
        phoneNumber: String?,
        registrationDate: String?,
        notes: String?,
        status: AccountStatus
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/accounts/$accountId"
        return try {
            require(accountId.isNotBlank()) { "Account ID required." }
            require(accountName.trim().isNotEmpty()) { "Account name is required." }
            require(accountIdentifier.trim().isNotEmpty()) { "Account ID / username is required." }

            val updates = mutableMapOf<String, Any>(
                "accountName" to accountName.trim(),
                "accountIdentifier" to accountIdentifier.trim(),
                "status" to status.name,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            updates["emailAddress"] = emailAddress?.trim()?.takeIf { it.isNotEmpty() } ?: ""
            updates["phoneNumber"] = phoneNumber?.trim()?.takeIf { it.isNotEmpty() } ?: ""
            updates["registrationDate"] = registrationDate?.trim()?.takeIf { it.isNotEmpty() } ?: ""
            updates["notes"] = notes?.trim()?.takeIf { it.isNotEmpty() } ?: ""

            userDoc(uid).collection("accounts").document(accountId).update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteAccount(accountId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/accounts/$accountId"
        return try {
            userDoc(uid).collection("accounts").document(accountId).delete().await()
            logAuditEvent(uid, "ACCOUNT_DELETED", "Removed gaming account record $accountId", AuditSeverity.WARNING)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Email Manager ---

    fun observeEmails(userId: String): Flow<List<EmailRecord>> = flow {
        val path = "users/$userId/emails"
        emitAll(
            userDoc(userId).collection("emails")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    val items = snapshot.toObjects(
                        EmailRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    cacheEmailsEncrypted(userId, items)
                    items
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    suspend fun addEmail(
        emailAddress: String,
        category: EmailCategory,
        status: EmailStatus,
        registrationHistory: String?,
        notes: String?
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emails"
        return try {
            val clean = emailAddress.trim().lowercase()
            require(clean.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                "Enter a valid email address."
            }
            val docRef = userDoc(uid).collection("emails").document()
            val model = EmailRecord(
                id = docRef.id,
                emailAddress = clean,
                category = category.name,
                status = status.name,
                registrationHistory = registrationHistory,
                notes = notes
            )
            docRef.set(model.toCreateMap()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateEmail(
        emailId: String,
        emailAddress: String,
        category: EmailCategory,
        status: EmailStatus,
        registrationHistory: String?,
        notes: String?
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emails/$emailId"
        return try {
            val clean = emailAddress.trim().lowercase()
            require(clean.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                "Enter a valid email address."
            }
            userDoc(uid).collection("emails").document(emailId).update(
                mapOf(
                    "emailAddress" to clean,
                    "category" to category.name,
                    "status" to status.name,
                    "registrationHistory" to (registrationHistory?.trim() ?: ""),
                    "notes" to (notes?.trim() ?: ""),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteEmail(emailId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emails/$emailId"
        return try {
            val emailRef = userDoc(uid).collection("emails").document(emailId)
            val msgs = emailRef.collection("messages").get().await().documents
            msgs.forEach { it.reference.delete().await() }
            emailRef.delete().await()
            withContext(Dispatchers.IO) {
                localDb.vaultDao().clearEmailInbox(uid, emailId)
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Dedicated Persistent Email Inbox ---

    fun observeEmailMessages(userId: String, emailId: String): Flow<List<EmailMessage>> = flow {
        val path = "users/$userId/emails/$emailId/messages"
        emitAll(
            userDoc(userId).collection("emails").document(emailId)
                .collection("messages")
                .orderBy("sentAtMillis", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    val items = snapshot.toObjects(
                        EmailMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    cacheEmailMessagesEncrypted(userId, emailId, items)
                    items
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    suspend fun sendEmailMessage(
        emailId: String,
        senderEmail: String,
        peerAddress: String,
        subject: String,
        body: String,
        sendViaCloud: Boolean
    ): Result<InboxSendResult<EmailMessage>> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emails/$emailId/messages"
        return try {
            val cleanPeer = peerAddress.trim().lowercase()
            require(cleanPeer.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                "Enter a valid recipient email address."
            }
            val cleanSubject = subject.trim().take(200).ifBlank { "(No Subject)" }
            val cleanBody = body.trim()
            require(cleanBody.isNotEmpty() && cleanBody.length <= 20000) {
                "Message body must be 1–20,000 characters."
            }

            val msgRef = userDoc(uid).collection("emails").document(emailId)
                .collection("messages").document()
            val msgId = msgRef.id
            val nowMs = System.currentTimeMillis()
            val initialStatus = if (sendViaCloud) MessageDeliveryStatus.SENT else MessageDeliveryStatus.QUEUED_DEVICE

            val model = EmailMessage(
                messageId = msgId,
                emailAccountAddress = senderEmail.trim().lowercase(),
                peerAddress = cleanPeer,
                subject = cleanSubject,
                body = cleanBody,
                direction = MessageDirection.OUTBOUND.name,
                deliveryStatus = initialStatus.name,
                messageRead = true,
                starred = false,
                sentAtMillis = nowMs
            )
            msgRef.set(model.toCreateMap()).await()

            var dispatchedCloud = false
            var statusNote = "Saved permanently to Email Inbox & opened device mail app."
            var finalModel = model

            if (sendViaCloud) {
                try {
                    val data = hashMapOf(
                        "emailId" to emailId,
                        "messageId" to msgId,
                        "senderEmail" to model.emailAccountAddress,
                        "recipientEmail" to cleanPeer,
                        "subject" to cleanSubject,
                        "body" to cleanBody,
                        "databaseId" to context.getString(R.string.firestore_database_id)
                    )
                    FirebaseFunctions.getInstance()
                        .getHttpsCallable("sendVaultEmail")
                        .call(data)
                        .await()
                    dispatchedCloud = true
                    statusNote = "Email sent via Cloud SMTP and archived permanently."
                } catch (fnEx: Exception) {
                    Log.w(TAG, "Cloud SMTP unavailable; preserved in vault with QUEUED_DEVICE status", fnEx)
                    msgRef.update(
                        mapOf(
                            "deliveryStatus" to MessageDeliveryStatus.QUEUED_DEVICE.name,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    finalModel = model.copy(deliveryStatus = MessageDeliveryStatus.QUEUED_DEVICE.name)
                    statusNote = "Saved permanently in Email Inbox. Configure SMTP secrets for Cloud dispatch or send via Mail app."
                }
            }

            logAuditEvent(
                uid,
                "EMAIL_MESSAGE_OUTBOUND",
                "Archived outbound email from ${model.emailAccountAddress} to $cleanPeer",
                AuditSeverity.INFO
            )
            Result.success(InboxSendResult(finalModel, dispatchedCloud, statusNote))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun logReceivedEmailMessage(
        emailId: String,
        accountEmail: String,
        fromAddress: String,
        subject: String,
        body: String
    ): Result<EmailMessage> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emails/$emailId/messages"
        return try {
            val cleanFrom = fromAddress.trim().lowercase()
            require(cleanFrom.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                "Enter a valid sender email address."
            }
            val cleanSubject = subject.trim().take(200).ifBlank { "(No Subject)" }
            val cleanBody = body.trim()
            require(cleanBody.isNotEmpty() && cleanBody.length <= 20000) {
                "Message body must be 1–20,000 characters."
            }

            val msgRef = userDoc(uid).collection("emails").document(emailId)
                .collection("messages").document()
            val model = EmailMessage(
                messageId = msgRef.id,
                emailAccountAddress = accountEmail.trim().lowercase(),
                peerAddress = cleanFrom,
                subject = cleanSubject,
                body = cleanBody,
                direction = MessageDirection.INBOUND.name,
                deliveryStatus = MessageDeliveryStatus.RECEIVED.name,
                messageRead = false,
                starred = false,
                sentAtMillis = System.currentTimeMillis()
            )
            msgRef.set(model.toCreateMap()).await()
            Result.success(model)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateEmailMessageFlags(
        emailId: String,
        messageId: String,
        messageRead: Boolean? = null,
        starred: Boolean? = null,
        deliveryStatus: MessageDeliveryStatus? = null
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emails/$emailId/messages/$messageId"
        return try {
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            messageRead?.let { updates["messageRead"] = it }
            starred?.let { updates["starred"] = it }
            deliveryStatus?.let { updates["deliveryStatus"] = it.name }
            userDoc(uid).collection("emails").document(emailId)
                .collection("messages").document(messageId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteEmailMessage(emailId: String, messageId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/emails/$emailId/messages/$messageId"
        return try {
            userDoc(uid).collection("emails").document(emailId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Unlimited Paginated Phone Number Manager (Duplicate-Proof & One-Time Verification) ---

    suspend fun fetchPhoneStats(userId: String): Result<PhoneStats> {
        val path = "users/$userId/phones"
        return try {
            val col = userDoc(userId).collection("phones")
            val total = col.count().get(AggregateSource.SERVER).await().count.toInt()
            val verified = col.whereEqualTo("status", PhoneStatus.VERIFIED.name).count().get(AggregateSource.SERVER).await().count.toInt()
            val pending = col.whereEqualTo("status", PhoneStatus.PENDING.name).count().get(AggregateSource.SERVER).await().count.toInt()
            val unverified = col.whereEqualTo("status", PhoneStatus.UNVERIFIED.name).count().get(AggregateSource.SERVER).await().count.toInt()
            Result.success(
                PhoneStats(
                    totalNumbers = total,
                    verifiedNumbers = verified,
                    pendingNumbers = pending,
                    unverifiedNumbers = unverified
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    /**
     * Cursor-paginated Firestore query so unlimited phone records never load all into memory at once.
     */
    suspend fun loadPhonePage(
        userId: String,
        pageSize: Long = 25L,
        lastSnapshot: DocumentSnapshot? = null,
        sortAscending: Boolean = false
    ): Result<PhonePageResult> {
        val path = "users/$userId/phones"
        return try {
            val direction = if (sortAscending) Query.Direction.ASCENDING else Query.Direction.DESCENDING
            var query = userDoc(userId).collection("phones")
                .orderBy("createdAt", direction)
                .limit(pageSize)
            if (lastSnapshot != null) {
                query = query.startAfter(lastSnapshot)
            }
            val snap = query.get().await()
            val items = snap.toObjects(
                PhoneRecord::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            cachePhonesEncrypted(userId, items)
            Result.success(
                PhonePageResult(
                    items = items,
                    lastSnapshot = snap.documents.lastOrNull(),
                    hasMore = snap.documents.size.toLong() >= pageSize
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    /**
     * Atomically reserves a deterministic hashed phone lock (`users/{uid}/phone_locks/{lockId}`)
     * and creates the phone record in a single Firestore transaction so concurrent duplicate requests
     * cannot register the same E.164 number twice.
     */
    suspend fun registerPhoneRecordAtomic(
        rawNumber: String,
        selectedCountryCode: String,
        category: PhoneCategory,
        notes: String?,
        registrationHistory: String?,
        initialStatus: PhoneStatus = PhoneStatus.UNVERIFIED
    ): Result<PhoneRecord> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones"
        return try {
            val validation = PhoneNormalizer.normalizeAndValidate(rawNumber, selectedCountryCode)
            if (validation is PhoneValidationResult.Invalid) {
                return Result.failure(IllegalArgumentException(validation.reason))
            }
            val valid = validation as PhoneValidationResult.Valid
            val lockId = PhoneNormalizer.deterministicLockId(uid, valid.normalizedE164)

            val created = db.runTransaction { tx ->
                val userRef = userDoc(uid)
                val lockRef = userRef.collection("phone_locks").document(lockId)
                val lockSnap = tx.get(lockRef)
                if (lockSnap.exists()) {
                    throw DuplicatePhoneException("This phone number has already been added.")
                }

                val phoneRef = userRef.collection("phones").document()
                val phoneId = phoneRef.id
                val record = PhoneRecord(
                    phoneId = phoneId,
                    lockId = lockId,
                    normalizedNumber = valid.normalizedE164,
                    maskedNumber = valid.maskedNumber,
                    countryCode = valid.country.dialCode,
                    category = category.name,
                    status = if (initialStatus == PhoneStatus.PENDING) PhoneStatus.PENDING.name else PhoneStatus.UNVERIFIED.name,
                    registrationHistory = registrationHistory?.trim()?.takeIf { it.isNotEmpty() },
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() }
                )
                tx.set(
                    lockRef,
                    mapOf(
                        "phoneId" to phoneId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
                tx.set(phoneRef, record.toCreateMap())
                record
            }.await()

            cachePhonesEncrypted(uid, listOf(created))
            logAuditEvent(
                uid,
                "PHONE_ADDED",
                "Registered ${created.maskedNumber} (${created.status})",
                AuditSeverity.INFO
            )
            Result.success(created)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DuplicatePhoneException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun startPhoneOtpVerification(
        phone: PhoneRecord,
        activity: Activity?
    ): Result<OtpDispatchResult> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        if (phone.statusEnum == PhoneStatus.VERIFIED) {
            return Result.failure(IllegalStateException("Number is already verified under one-time verification policy."))
        }
        val path = "users/$uid/phones/${phone.phoneId}"
        return try {
            val dispatch = phoneGateway.sendVerificationCode(phone.normalizedNumber, activity)
            when (dispatch) {
                is OtpDispatchResult.CodeSent -> {
                    userDoc(uid).collection("phones").document(phone.phoneId).update(
                        mapOf(
                            "status" to PhoneStatus.PENDING.name,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    logAuditEvent(uid, "PHONE_OTP_SENT", "Verification SMS requested for ${phone.maskedNumber}", AuditSeverity.INFO)
                }
                is OtpDispatchResult.AutoVerified -> {
                    finalizeVerifiedPhoneStatus(uid, phone)
                }
                is OtpDispatchResult.Failed -> {
                    userDoc(uid).collection("phones").document(phone.phoneId).update(
                        mapOf(
                            "status" to PhoneStatus.FAILED.name,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    logAuditEvent(uid, "PHONE_OTP_FAILED", "Verification failed for ${phone.maskedNumber}", AuditSeverity.WARNING)
                }
                is OtpDispatchResult.RateLimited -> Unit
            }
            Result.success(dispatch)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun submitPhoneOtpCode(
        phone: PhoneRecord,
        verificationId: String,
        otpCode: String,
        expiresAtMillis: Long
    ): Result<OtpVerifyResult> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        if (phone.statusEnum == PhoneStatus.VERIFIED) {
            return Result.success(OtpVerifyResult.Verified(phone.normalizedNumber))
        }
        val path = "users/$uid/phones/${phone.phoneId}"
        return try {
            val verifyResult = phoneGateway.verifyOtpCode(verificationId, otpCode, expiresAtMillis)
            when (verifyResult) {
                is OtpVerifyResult.Verified -> {
                    finalizeVerifiedPhoneStatus(uid, phone)
                }
                is OtpVerifyResult.Expired -> {
                    userDoc(uid).collection("phones").document(phone.phoneId).update(
                        mapOf(
                            "status" to PhoneStatus.FAILED.name,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                }
                is OtpVerifyResult.InvalidCode, is OtpVerifyResult.Failed -> {
                    logAuditEvent(uid, "PHONE_OTP_REJECTED", "OTP verification attempt failed for ${phone.maskedNumber}", AuditSeverity.WARNING)
                }
            }
            Result.success(verifyResult)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    private suspend fun finalizeVerifiedPhoneStatus(uid: String, phone: PhoneRecord) {
        val prevHistory = phone.registrationHistory?.takeIf { it.isNotBlank() }
        val newHistory = listOfNotNull(prevHistory, "Verified via Firebase Phone Auth").joinToString("\n")
        userDoc(uid).collection("phones").document(phone.phoneId).update(
            mapOf(
                "status" to PhoneStatus.VERIFIED.name,
                "verificationMethod" to "FIREBASE_PHONE_AUTH",
                "verifiedAt" to FieldValue.serverTimestamp(),
                "registrationHistory" to newHistory,
                "updatedAt" to FieldValue.serverTimestamp()
            )
        ).await()
        logAuditEvent(uid, "PHONE_VERIFIED", "Verified ownership of ${phone.maskedNumber}", AuditSeverity.INFO)
    }

    /**
     * Enforces one-time verification policy:
     * - If number is unchanged: preserves VERIFIED status and verifiedAt timestamp.
     * - If number changes: atomically swaps lockId, rejects duplicates, and resets verification status.
     */
    suspend fun editPhoneRecord(
        existing: PhoneRecord,
        rawNewNumber: String,
        newCountryCode: String,
        newCategory: PhoneCategory,
        newNotes: String?
    ): Result<PhoneRecord> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones/${existing.phoneId}"
        return try {
            val validation = PhoneNormalizer.normalizeAndValidate(rawNewNumber, newCountryCode)
            if (validation is PhoneValidationResult.Invalid) {
                return Result.failure(IllegalArgumentException(validation.reason))
            }
            val valid = validation as PhoneValidationResult.Valid
            val numberChanged = valid.normalizedE164 != existing.normalizedNumber

            if (!numberChanged) {
                userDoc(uid).collection("phones").document(existing.phoneId).update(
                    mapOf(
                        "category" to newCategory.name,
                        "notes" to (newNotes?.trim() ?: ""),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
                val updated = existing.copy(
                    category = newCategory.name,
                    notes = newNotes?.trim()
                )
                cachePhonesEncrypted(uid, listOf(updated))
                return Result.success(updated)
            }

            // Number changed -> check duplicate lock atomically, release old lock, reset VERIFIED
            val newLockId = PhoneNormalizer.deterministicLockId(uid, valid.normalizedE164)
            val updated = db.runTransaction { tx ->
                val userRef = userDoc(uid)
                val newLockRef = userRef.collection("phone_locks").document(newLockId)
                if (tx.get(newLockRef).exists()) {
                    throw DuplicatePhoneException("This phone number has already been added.")
                }
                val oldLockRef = userRef.collection("phone_locks").document(existing.lockId)
                val phoneRef = userRef.collection("phones").document(existing.phoneId)

                tx.delete(oldLockRef)
                tx.set(
                    newLockRef,
                    mapOf(
                        "phoneId" to existing.phoneId,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )

                val prevHistory = existing.registrationHistory?.takeIf { it.isNotBlank() }
                val historyNote = "Number updated from ${existing.maskedNumber} -> ${valid.maskedNumber}; fresh verification required"
                val newHistory = listOfNotNull(prevHistory, historyNote).joinToString("\n")

                val updates = mutableMapOf<String, Any>(
                    "lockId" to newLockId,
                    "normalizedNumber" to valid.normalizedE164,
                    "maskedNumber" to valid.maskedNumber,
                    "countryCode" to valid.country.dialCode,
                    "category" to newCategory.name,
                    "status" to PhoneStatus.UNVERIFIED.name,
                    "verificationMethod" to "",
                    "registrationHistory" to newHistory,
                    "notes" to (newNotes?.trim() ?: ""),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (existing.verifiedAt != null) {
                    updates["verifiedAt"] = FieldValue.delete()
                }
                tx.update(phoneRef, updates)

                existing.copy(
                    lockId = newLockId,
                    normalizedNumber = valid.normalizedE164,
                    maskedNumber = valid.maskedNumber,
                    countryCode = valid.country.dialCode,
                    category = newCategory.name,
                    status = PhoneStatus.UNVERIFIED.name,
                    verificationMethod = null,
                    verifiedAt = null,
                    registrationHistory = newHistory,
                    notes = newNotes?.trim()
                )
            }.await()

            cachePhonesEncrypted(uid, listOf(updated))
            logAuditEvent(uid, "PHONE_NUMBER_CHANGED", "Changed phone number to ${updated.maskedNumber}; status reset", AuditSeverity.WARNING)
            Result.success(updated)
        } catch (e: CancellationException) {
            throw e
        } catch (e: DuplicatePhoneException) {
            Result.failure(e)
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun revokePhone(phone: PhoneRecord): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones/${phone.phoneId}"
        return try {
            userDoc(uid).collection("phones").document(phone.phoneId).update(
                mapOf(
                    "status" to PhoneStatus.REVOKED.name,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            logAuditEvent(uid, "PHONE_REVOKED", "Revoked phone number ${phone.maskedNumber}", AuditSeverity.WARNING)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePhone(phone: PhoneRecord): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones/${phone.phoneId}"
        return try {
            val phoneRef = userDoc(uid).collection("phones").document(phone.phoneId)
            val msgs = phoneRef.collection("messages").get().await().documents
            msgs.forEach { it.reference.delete().await() }
            db.runTransaction { tx ->
                val userRef = userDoc(uid)
                tx.delete(userRef.collection("phones").document(phone.phoneId))
                tx.delete(userRef.collection("phone_locks").document(phone.lockId))
            }.await()
            withContext(Dispatchers.IO) {
                localDb.vaultDao().deletePhone(uid, phone.phoneId)
                localDb.vaultDao().clearPhoneInbox(uid, phone.phoneId)
            }
            logAuditEvent(uid, "PHONE_DELETED", "Deleted phone number ${phone.maskedNumber}", AuditSeverity.WARNING)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Dedicated Persistent Phone Number Inbox ---

    fun observePhoneMessages(userId: String, phoneId: String): Flow<List<PhoneMessage>> = flow {
        val path = "users/$userId/phones/$phoneId/messages"
        emitAll(
            userDoc(userId).collection("phones").document(phoneId)
                .collection("messages")
                .orderBy("sentAtMillis", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    val items = snapshot.toObjects(
                        PhoneMessage::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    cachePhoneMessagesEncrypted(userId, phoneId, items)
                    items
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    suspend fun sendPhoneMessage(
        phoneId: String,
        ownerPhoneNumber: String,
        peerNumber: String,
        body: String,
        sendViaCloud: Boolean
    ): Result<InboxSendResult<PhoneMessage>> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones/$phoneId/messages"
        return try {
            val cleanPeer = peerNumber.trim()
            require(cleanPeer.length in 4..24) {
                "Enter a valid recipient phone number (4–24 characters)."
            }
            val cleanBody = body.trim()
            require(cleanBody.isNotEmpty() && cleanBody.length <= 2000) {
                "Message text must be 1–2,000 characters."
            }

            val msgRef = userDoc(uid).collection("phones").document(phoneId)
                .collection("messages").document()
            val msgId = msgRef.id
            val nowMs = System.currentTimeMillis()
            val initialStatus = if (sendViaCloud) MessageDeliveryStatus.SENT else MessageDeliveryStatus.QUEUED_DEVICE

            val model = PhoneMessage(
                messageId = msgId,
                ownerPhoneNumber = ownerPhoneNumber.trim(),
                peerNumber = cleanPeer,
                body = cleanBody,
                direction = MessageDirection.OUTBOUND.name,
                deliveryStatus = initialStatus.name,
                messageRead = true,
                starred = false,
                sentAtMillis = nowMs
            )
            msgRef.set(model.toCreateMap()).await()

            var dispatchedCloud = false
            var statusNote = "Saved permanently to Number Inbox & opened device SMS app."
            var finalModel = model

            if (sendViaCloud) {
                try {
                    val data = hashMapOf(
                        "phoneId" to phoneId,
                        "messageId" to msgId,
                        "fromNumber" to model.ownerPhoneNumber,
                        "toNumber" to cleanPeer,
                        "body" to cleanBody,
                        "databaseId" to context.getString(R.string.firestore_database_id)
                    )
                    FirebaseFunctions.getInstance()
                        .getHttpsCallable("sendVaultSms")
                        .call(data)
                        .await()
                    dispatchedCloud = true
                    statusNote = "SMS sent via Cloud Gateway and archived permanently."
                } catch (fnEx: Exception) {
                    Log.w(TAG, "Cloud SMS gateway unavailable; preserved in vault with QUEUED_DEVICE status", fnEx)
                    msgRef.update(
                        mapOf(
                            "deliveryStatus" to MessageDeliveryStatus.QUEUED_DEVICE.name,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    ).await()
                    finalModel = model.copy(deliveryStatus = MessageDeliveryStatus.QUEUED_DEVICE.name)
                    statusNote = "Saved permanently in Number Inbox. Configure SMS gateway secret or send via device Messages app."
                }
            }

            logAuditEvent(
                uid,
                "PHONE_MESSAGE_OUTBOUND",
                "Archived outbound message to $cleanPeer",
                AuditSeverity.INFO
            )
            Result.success(InboxSendResult(finalModel, dispatchedCloud, statusNote))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun logReceivedPhoneMessage(
        phoneId: String,
        ownerPhoneNumber: String,
        fromNumber: String,
        body: String
    ): Result<PhoneMessage> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones/$phoneId/messages"
        return try {
            val cleanFrom = fromNumber.trim()
            require(cleanFrom.length in 4..24) {
                "Enter a valid sender number (4–24 characters)."
            }
            val cleanBody = body.trim()
            require(cleanBody.isNotEmpty() && cleanBody.length <= 2000) {
                "Message text must be 1–2,000 characters."
            }

            val msgRef = userDoc(uid).collection("phones").document(phoneId)
                .collection("messages").document()
            val model = PhoneMessage(
                messageId = msgRef.id,
                ownerPhoneNumber = ownerPhoneNumber.trim(),
                peerNumber = cleanFrom,
                body = cleanBody,
                direction = MessageDirection.INBOUND.name,
                deliveryStatus = MessageDeliveryStatus.RECEIVED.name,
                messageRead = false,
                starred = false,
                sentAtMillis = System.currentTimeMillis()
            )
            msgRef.set(model.toCreateMap()).await()
            Result.success(model)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updatePhoneMessageFlags(
        phoneId: String,
        messageId: String,
        messageRead: Boolean? = null,
        starred: Boolean? = null,
        deliveryStatus: MessageDeliveryStatus? = null
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones/$phoneId/messages/$messageId"
        return try {
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            messageRead?.let { updates["messageRead"] = it }
            starred?.let { updates["starred"] = it }
            deliveryStatus?.let { updates["deliveryStatus"] = it.name }
            userDoc(uid).collection("phones").document(phoneId)
                .collection("messages").document(messageId)
                .update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePhoneMessage(phoneId: String, messageId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/phones/$phoneId/messages/$messageId"
        return try {
            userDoc(uid).collection("phones").document(phoneId)
                .collection("messages").document(messageId)
                .delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Financial Tracker ---

    fun observeTransactions(userId: String): Flow<List<FinancialTransaction>> = flow {
        val path = "users/$userId/transactions"
        emitAll(
            userDoc(userId).collection("transactions")
                .orderBy("dateMillis", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    val items = snapshot.toObjects(
                        FinancialTransaction::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                    cacheTransactionsEncrypted(userId, items)
                    items
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    suspend fun addTransaction(
        type: TransactionType,
        amount: Double,
        description: String,
        dateMillis: Long,
        associatedAccountId: String?,
        associatedAccountName: String?
    ): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/transactions"
        return try {
            require(amount > 0.0 && amount <= 1_000_000_000.0) { "Amount must be greater than zero." }
            require(description.trim().isNotEmpty()) { "Description is required." }

            val docRef = userDoc(uid).collection("transactions").document()
            val tx = FinancialTransaction(
                transactionId = docRef.id,
                dateMillis = dateMillis,
                type = type.name,
                amount = amount,
                description = description.trim(),
                associatedAccountId = associatedAccountId,
                associatedAccountName = associatedAccountName,
                verifiedProfit = type.isPnlEntry
            )
            docRef.set(tx.toCreateMap()).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteTransaction(transactionId: String): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/transactions/$transactionId"
        return try {
            userDoc(uid).collection("transactions").document(transactionId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    // --- Cloud & Local Encrypted Backup / Restore / Export ---

    fun observeBackups(userId: String): Flow<List<BackupRecord>> = flow {
        val path = "users/$userId/backups"
        emitAll(
            userDoc(userId).collection("backups")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BackupRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    suspend fun buildCurrentVaultSnapshot(): Result<VaultSnapshot> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        return try {
            val userRef = userDoc(uid)
            val accounts = userRef.collection("accounts").get().await()
                .toObjects(GamingAccount::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val emails = userRef.collection("emails").get().await()
                .toObjects(EmailRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val phones = userRef.collection("phones").get().await()
                .toObjects(PhoneRecord::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val txs = userRef.collection("transactions").get().await()
                .toObjects(FinancialTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

            val emailMessages = mutableListOf<EmailMessageBackupItem>()
            emails.forEach { em ->
                if (em.id.isNotBlank()) {
                    val msgs = userRef.collection("emails").document(em.id)
                        .collection("messages").get().await()
                        .toObjects(EmailMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    msgs.forEach { msg ->
                        emailMessages.add(EmailMessageBackupItem(emailId = em.id, message = msg))
                    }
                }
            }

            val phoneMessages = mutableListOf<PhoneMessageBackupItem>()
            phones.forEach { ph ->
                if (ph.phoneId.isNotBlank()) {
                    val msgs = userRef.collection("phones").document(ph.phoneId)
                        .collection("messages").get().await()
                        .toObjects(PhoneMessage::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                    msgs.forEach { msg ->
                        phoneMessages.add(PhoneMessageBackupItem(phoneId = ph.phoneId, message = msg))
                    }
                }
            }

            Result.success(
                VaultSnapshot(
                    version = 2,
                    exportedAtMillis = System.currentTimeMillis(),
                    userUid = uid,
                    accounts = accounts,
                    emails = emails,
                    phones = phones,
                    transactions = txs,
                    emailMessages = emailMessages,
                    phoneMessages = phoneMessages
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, "users/$uid/snapshot")
            Result.failure(e)
        }
    }

    suspend fun createEncryptedBackup(notes: String? = null): Result<BackupRecord> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val backupId = "bkp_${UUID.randomUUID().toString().replace("-", "").take(16)}"
        val path = "users/$uid/backups/$backupId"
        return try {
            val snapshot = buildCurrentVaultSnapshot().getOrThrow()
            val plainJson = BackupPayloadCodec.toJsonString(snapshot)
            val encryptedBytes = cryptoManager.encryptBytes(plainJson.toByteArray(Charsets.UTF_8))
            val checksum = cryptoManager.sha256Hex(encryptedBytes)

            // Save local encrypted backup file
            val backupDir = File(context.filesDir, "backups/$uid").apply { mkdirs() }
            val localFile = File(backupDir, "$backupId.nvenc")
            withContext(Dispatchers.IO) {
                localFile.writeBytes(encryptedBytes)
            }

            // Attempt upload to Firebase Cloud Storage (gracefully retains local encrypted copy if Storage is not enabled in console)
            val cloudStoragePath = "backups/$uid/$backupId.nvenc"
            var uploadedToCloud = false
            try {
                FirebaseStorage.getInstance().reference
                    .child(cloudStoragePath)
                    .putBytes(encryptedBytes)
                    .await()
                uploadedToCloud = true
            } catch (storageEx: Exception) {
                Log.w(TAG, "Cloud Storage upload skipped/unavailable; local encrypted backup preserved: ${storageEx.message}")
            }

            val existingCount = userDoc(uid).collection("backups").count()
                .get(AggregateSource.SERVER).await().count
            val version = existingCount + 1L
            val recordCount = (snapshot.accounts.size + snapshot.emails.size +
                snapshot.phones.size + snapshot.transactions.size +
                snapshot.emailMessages.size + snapshot.phoneMessages.size).toLong()

            val effectiveNotes = listOfNotNull(
                notes?.trim()?.takeIf { it.isNotEmpty() },
                if (uploadedToCloud) "Synced to Firebase Storage + Local AES-256-GCM"
                else "Saved as Local AES-256-GCM encrypted file (enable Firebase Storage for remote binary sync)"
            ).joinToString(" | ")

            val record = BackupRecord(
                backupId = backupId,
                version = version,
                storagePath = if (uploadedToCloud) cloudStoragePath else localFile.absolutePath,
                checksumSha256 = checksum,
                recordCount = recordCount,
                encryptedSizeBytes = encryptedBytes.size.toLong(),
                status = BackupStatus.COMPLETED.name,
                notes = effectiveNotes
            )

            userDoc(uid).collection("backups").document(backupId).set(record.toCreateMap()).await()
            localDb.vaultDao().insertBackup(
                LocalBackupEntity(
                    backupId = backupId,
                    userId = uid,
                    version = version,
                    filePath = localFile.absolutePath,
                    checksumSha256 = checksum,
                    recordCount = recordCount,
                    encryptedSizeBytes = encryptedBytes.size.toLong(),
                    status = BackupStatus.COMPLETED.name,
                    createdAtMillis = System.currentTimeMillis()
                )
            )
            logAuditEvent(uid, "BACKUP_CREATED", "Encrypted backup v$version ($recordCount records)", AuditSeverity.INFO)
            Result.success(record)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun verifyBackupIntegrity(backup: BackupRecord): Result<Boolean> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        return try {
            val bytes = readEncryptedBackupBytes(uid, backup)
                ?: return Result.failure(IllegalStateException("Encrypted backup payload not found locally or in cloud storage."))
            val actualHash = cryptoManager.sha256Hex(bytes)
            val valid = actualHash.equals(backup.checksumSha256, ignoreCase = true)
            if (valid) {
                userDoc(uid).collection("backups").document(backup.backupId).update(
                    mapOf("status" to BackupStatus.VERIFIED.name)
                ).await()
            }
            Result.success(valid)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun restoreBackup(backup: BackupRecord): Result<VaultSnapshot> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        val path = "users/$uid/backups/${backup.backupId}"
        return try {
            val bytes = readEncryptedBackupBytes(uid, backup)
                ?: return Result.failure(IllegalStateException("Backup file unavailable."))
            val actualHash = cryptoManager.sha256Hex(bytes)
            if (!actualHash.equals(backup.checksumSha256, ignoreCase = true)) {
                return Result.failure(SecurityException("Backup SHA-256 integrity check failed."))
            }
            val plainJson = String(cryptoManager.decryptBytes(bytes), Charsets.UTF_8)
            val trustedPhone = phoneGateway.currentVerifiedAuthPhone()
            val snapshot = BackupPayloadCodec.fromJsonString(plainJson, trustedPhone)

            // Restore accounts, emails, phones (with conflict resolution + strict verification validation), transactions
            val userRef = userDoc(uid)
            snapshot.accounts.forEach { acc ->
                val docRef = if (acc.id.isNotBlank()) userRef.collection("accounts").document(acc.id)
                else userRef.collection("accounts").document()
                docRef.set(acc.toCreateMap()).await()
            }
            snapshot.emails.forEach { em ->
                val docRef = if (em.id.isNotBlank()) userRef.collection("emails").document(em.id)
                else userRef.collection("emails").document()
                docRef.set(em.toCreateMap()).await()
            }
            snapshot.phones.forEach { ph ->
                val lockId = PhoneNormalizer.deterministicLockId(uid, ph.normalizedNumber)
                val phoneId = ph.phoneId.ifBlank { userRef.collection("phones").document().id }
                val safePhone = ph.copy(phoneId = phoneId, lockId = lockId)
                db.runTransaction { tx ->
                    val lockRef = userRef.collection("phone_locks").document(lockId)
                    if (!tx.get(lockRef).exists()) {
                        tx.set(lockRef, mapOf("phoneId" to phoneId, "createdAt" to FieldValue.serverTimestamp()))
                        tx.set(userRef.collection("phones").document(phoneId), safePhone.toCreateMap())
                    }
                }.await()
            }
            snapshot.transactions.forEach { txItem ->
                val txId = txItem.transactionId.ifBlank { userRef.collection("transactions").document().id }
                userRef.collection("transactions").document(txId)
                    .set(txItem.copy(transactionId = txId).toCreateMap()).await()
            }
            snapshot.emailMessages.forEach { item ->
                if (item.emailId.isNotBlank()) {
                    val col = userRef.collection("emails").document(item.emailId).collection("messages")
                    val msgId = item.message.messageId.ifBlank { col.document().id }
                    col.document(msgId).set(item.message.copy(messageId = msgId).toCreateMap()).await()
                }
            }
            snapshot.phoneMessages.forEach { item ->
                if (item.phoneId.isNotBlank()) {
                    val col = userRef.collection("phones").document(item.phoneId).collection("messages")
                    val msgId = item.message.messageId.ifBlank { col.document().id }
                    col.document(msgId).set(item.message.copy(messageId = msgId).toCreateMap()).await()
                }
            }

            userRef.collection("backups").document(backup.backupId).update(
                mapOf("status" to BackupStatus.RESTORED.name)
            ).await()
            logAuditEvent(uid, "BACKUP_RESTORED", "Restored encrypted backup v${backup.version}", AuditSeverity.WARNING)
            Result.success(snapshot)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    private suspend fun readEncryptedBackupBytes(uid: String, backup: BackupRecord): ByteArray? =
        withContext(Dispatchers.IO) {
            val localFile = File(context.filesDir, "backups/$uid/${backup.backupId}.nvenc")
            if (localFile.exists()) return@withContext localFile.readBytes()
            if (backup.storagePath.startsWith("/")) {
                val explicit = File(backup.storagePath)
                if (explicit.exists()) return@withContext explicit.readBytes()
            }
            try {
                FirebaseStorage.getInstance().reference
                    .child(backup.storagePath)
                    .getBytes(10L * 1024L * 1024L)
                    .await()
            } catch (_: Exception) {
                null
            }
        }

    // --- Cloud Function Trigger for Daily Email Report ---

    suspend fun triggerDailyReportEmail(recipientEmail: String): Result<String> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        return try {
            val clean = recipientEmail.trim()
            require(clean.matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))) {
                "Enter a valid recipient email."
            }
            val data = hashMapOf(
                "uid" to uid,
                "recipientEmail" to clean,
                "databaseId" to context.getString(R.string.firestore_database_id)
            )
            val result = FirebaseFunctions.getInstance()
                .getHttpsCallable("sendDailyFinancialReport")
                .call(data)
                .await()
            val message = (result.getData() as? Map<*, *>)?.get("message")?.toString()
                ?: "Daily report dispatched to $clean."
            logAuditEvent(uid, "REPORT_SENT", "Dispatched daily financial report to $clean", AuditSeverity.INFO)
            Result.success(message)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    // --- Audit Logs & Full Data Purge ---

    fun observeAuditLogs(userId: String): Flow<List<AuditLog>> = flow {
        val path = "users/$userId/audit_logs"
        emitAll(
            userDoc(userId).collection("audit_logs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { it.toObjects(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE) }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    suspend fun logAuditEvent(
        uid: String,
        eventType: String,
        summary: String,
        severity: AuditSeverity
    ) {
        runCatching {
            userDoc(uid).collection("audit_logs").document().set(
                mapOf(
                    "eventType" to eventType.take(60),
                    "summary" to summary.take(400),
                    "severity" to severity.name,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    suspend fun purgeAllUserData(): Result<Unit> {
        val uid = auth.currentUser?.uid ?: return Result.failure(IllegalStateException("Not signed in"))
        return try {
            val userRef = userDoc(uid)
            val emailDocs = userRef.collection("emails").get().await().documents
            emailDocs.forEach { emailDoc ->
                emailDoc.reference.collection("messages").get().await().documents.forEach {
                    it.reference.delete().await()
                }
                emailDoc.reference.delete().await()
            }
            val phoneDocs = userRef.collection("phones").get().await().documents
            phoneDocs.forEach { phoneDoc ->
                phoneDoc.reference.collection("messages").get().await().documents.forEach {
                    it.reference.delete().await()
                }
                phoneDoc.reference.delete().await()
            }
            listOf("accounts", "phone_locks", "transactions", "backups", "audit_logs").forEach { sub ->
                val docs = userRef.collection(sub).get().await().documents
                docs.forEach { it.reference.delete().await() }
            }
            userRef.delete().await()
            withContext(Dispatchers.IO) {
                localDb.vaultDao().purgeAccounts(uid)
                localDb.vaultDao().purgeEmails(uid)
                localDb.vaultDao().purgeEmailMessages(uid)
                localDb.vaultDao().purgePhones(uid)
                localDb.vaultDao().purgePhoneMessages(uid)
                localDb.vaultDao().purgeTransactions(uid)
                localDb.vaultDao().purgeBackups(uid)
                File(context.filesDir, "backups/$uid").deleteRecursively()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, "users/$uid")
            Result.failure(e)
        }
    }

    // --- Encrypted Room Caching Helpers ---

    private suspend fun cacheAccountsEncrypted(uid: String, items: List<GamingAccount>) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = items.map { acc ->
                    EncryptedAccountEntity(
                        id = acc.id,
                        userId = uid,
                        serialNumber = acc.serialNumber,
                        referenceNumber = acc.referenceNumber,
                        encryptedPayload = cryptoManager.encrypt("${acc.accountName}|${acc.accountIdentifier}|${acc.notes.orEmpty()}"),
                        status = acc.status,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                }
                localDb.vaultDao().clearAccounts(uid)
                localDb.vaultDao().upsertAccounts(entities)
            }
        }
    }

    private suspend fun cacheEmailsEncrypted(uid: String, items: List<EmailRecord>) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = items.map { em ->
                    EncryptedEmailEntity(
                        id = em.id,
                        userId = uid,
                        category = em.category,
                        status = em.status,
                        encryptedPayload = cryptoManager.encrypt("${em.emailAddress}|${em.notes.orEmpty()}"),
                        updatedAtMillis = System.currentTimeMillis()
                    )
                }
                localDb.vaultDao().clearEmails(uid)
                localDb.vaultDao().upsertEmails(entities)
            }
        }
    }

    private suspend fun cachePhonesEncrypted(uid: String, items: List<PhoneRecord>) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = items.map { ph ->
                    EncryptedPhoneEntity(
                        phoneId = ph.phoneId,
                        userId = uid,
                        lockId = ph.lockId,
                        countryCode = ph.countryCode,
                        category = ph.category,
                        status = ph.status,
                        encryptedPayload = cryptoManager.encrypt("${ph.normalizedNumber}|${ph.notes.orEmpty()}"),
                        verifiedAtMillis = ph.verifiedAt?.toDate()?.time,
                        updatedAtMillis = System.currentTimeMillis()
                    )
                }
                localDb.vaultDao().upsertPhones(entities)
            }
        }
    }

    private suspend fun cacheTransactionsEncrypted(uid: String, items: List<FinancialTransaction>) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = items.map { tx ->
                    EncryptedTransactionEntity(
                        transactionId = tx.transactionId,
                        userId = uid,
                        type = tx.type,
                        dateMillis = tx.dateMillis,
                        verifiedProfit = tx.verifiedProfit,
                        encryptedPayload = cryptoManager.encrypt("${tx.amount}|${tx.description}"),
                        updatedAtMillis = System.currentTimeMillis()
                    )
                }
                localDb.vaultDao().clearTransactions(uid)
                localDb.vaultDao().upsertTransactions(entities)
            }
        }
    }

    private suspend fun cacheEmailMessagesEncrypted(uid: String, emailId: String, items: List<EmailMessage>) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = items.map { msg ->
                    EncryptedEmailMessageEntity(
                        messageId = msg.messageId,
                        userId = uid,
                        emailId = emailId,
                        direction = msg.direction,
                        deliveryStatus = msg.deliveryStatus,
                        messageRead = msg.messageRead,
                        starred = msg.starred,
                        sentAtMillis = msg.sentAtMillis,
                        encryptedPayload = cryptoManager.encrypt("${msg.peerAddress}|${msg.subject}|${msg.body}")
                    )
                }
                localDb.vaultDao().clearEmailInbox(uid, emailId)
                localDb.vaultDao().upsertEmailMessages(entities)
            }
        }
    }

    private suspend fun cachePhoneMessagesEncrypted(uid: String, phoneId: String, items: List<PhoneMessage>) {
        withContext(Dispatchers.IO) {
            runCatching {
                val entities = items.map { msg ->
                    EncryptedPhoneMessageEntity(
                        messageId = msg.messageId,
                        userId = uid,
                        phoneId = phoneId,
                        direction = msg.direction,
                        deliveryStatus = msg.deliveryStatus,
                        messageRead = msg.messageRead,
                        starred = msg.starred,
                        sentAtMillis = msg.sentAtMillis,
                        encryptedPayload = cryptoManager.encrypt("${msg.peerNumber}|${msg.body}")
                    )
                }
                localDb.vaultDao().clearPhoneInbox(uid, phoneId)
                localDb.vaultDao().upsertPhoneMessages(entities)
            }
        }
    }

    private fun handleFlowError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ): Nothing {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val ex = firestoreError ?: (error as? Exception)
        if (ex != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(ex, operationType, path)
        }
        throw error
    }

    companion object {
        private const val TAG = "VaultRepository"
    }
}

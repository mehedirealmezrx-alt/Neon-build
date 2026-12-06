package com.example.ui

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.DuplicatePhoneException
import com.example.data.remote.OtpDispatchResult
import com.example.data.remote.OtpVerifyResult
import com.example.data.remote.VaultRepository
import com.example.domain.AccountStatus
import com.example.domain.AuditLog
import com.example.domain.BackupPayloadCodec
import com.example.domain.BackupRecord
import com.example.domain.EmailCategory
import com.example.domain.EmailMessage
import com.example.domain.EmailRecord
import com.example.domain.EmailStatus
import com.example.domain.FinancialSummary
import com.example.domain.FinancialTransaction
import com.example.domain.GamingAccount
import com.example.domain.PhoneCategory
import com.example.domain.PhoneMessage
import com.example.domain.PhoneRecord
import com.example.domain.PhoneStats
import com.example.domain.PhoneStatus
import com.example.domain.TransactionType
import com.example.domain.UiState
import com.example.domain.UserProfile
import com.example.security.CryptoManager
import com.example.security.PinSecurityManager
import com.example.security.PinVerifyResult
import com.example.security.SecurityState
import com.example.worker.VaultWorkScheduler
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class OtpSessionUiState(
    val phone: PhoneRecord,
    val verificationId: String? = null,
    val expiresAtMillis: Long = 0L,
    val resendAvailableAtMillis: Long = 0L,
    val isSending: Boolean = false,
    val isVerifying: Boolean = false,
    val infoMessage: String? = null,
    val errorMessage: String? = null
)

data class PhonePaginationState(
    val items: List<PhoneRecord> = emptyList(),
    val lastSnapshot: DocumentSnapshot? = null,
    val hasMore: Boolean = false,
    val isLoading: Boolean = false,
    val sortAscending: Boolean = false,
    val error: String? = null,
    val stats: PhoneStats = PhoneStats()
)

class VaultViewModel(
    private val repository: VaultRepository,
    private val pinSecurityManager: PinSecurityManager,
    private val cryptoManager: CryptoManager,
    private val currentUserId: String,
    private val appContext: Context
) : ViewModel() {

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _isUnlocked = MutableStateFlow(false)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _pinError = MutableStateFlow<String?>(null)
    val pinError: StateFlow<String?> = _pinError.asStateFlow()

    private val _phonePageState = MutableStateFlow(PhonePaginationState())
    val phonePageState: StateFlow<PhonePaginationState> = _phonePageState.asStateFlow()

    private val _otpSession = MutableStateFlow<OtpSessionUiState?>(null)
    val otpSession: StateFlow<OtpSessionUiState?> = _otpSession.asStateFlow()

    val securityState: StateFlow<SecurityState> = pinSecurityManager.securityState
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), SecurityState())

    val userProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { e -> if (unwrapFirestoreError(e) == null && e is CancellationException) throw e }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val accountsState: StateFlow<UiState<List<GamingAccount>>> = repository.observeAccounts(currentUserId)
        .map<List<GamingAccount>, UiState<List<GamingAccount>>> { UiState.Success(it) }
        .catch { e -> emit(handleStreamError(e, "accounts")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val emailsState: StateFlow<UiState<List<EmailRecord>>> = repository.observeEmails(currentUserId)
        .map<List<EmailRecord>, UiState<List<EmailRecord>>> { UiState.Success(it) }
        .catch { e -> emit(handleStreamError(e, "emails")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val transactionsState: StateFlow<UiState<List<FinancialTransaction>>> = repository.observeTransactions(currentUserId)
        .map<List<FinancialTransaction>, UiState<List<FinancialTransaction>>> { UiState.Success(it) }
        .catch { e -> emit(handleStreamError(e, "transactions")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val financialSummary: StateFlow<FinancialSummary> = transactionsState
        .map { state ->
            val list = (state as? UiState.Success)?.data ?: emptyList()
            computeFinancialSummary(list)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), FinancialSummary())

    val backupsState: StateFlow<UiState<List<BackupRecord>>> = repository.observeBackups(currentUserId)
        .map<List<BackupRecord>, UiState<List<BackupRecord>>> { UiState.Success(it) }
        .catch { e -> emit(handleStreamError(e, "backups")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    val auditLogsState: StateFlow<UiState<List<AuditLog>>> = repository.observeAuditLogs(currentUserId)
        .map<List<AuditLog>, UiState<List<AuditLog>>> { UiState.Success(it) }
        .catch { e -> emit(handleStreamError(e, "audit_logs")) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _selectedEmailInboxId = MutableStateFlow<String?>(null)
    private val _selectedPhoneInboxId = MutableStateFlow<String?>(null)

    @OptIn(ExperimentalCoroutinesApi::class)
    val emailInboxState: StateFlow<UiState<List<EmailMessage>>> = _selectedEmailInboxId
        .flatMapLatest { emailId ->
            if (emailId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observeEmailMessages(currentUserId, emailId)
                    .map<List<EmailMessage>, UiState<List<EmailMessage>>> { UiState.Success(it) }
                    .catch { e -> emit(handleStreamError(e, "email_inbox")) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    @OptIn(ExperimentalCoroutinesApi::class)
    val phoneInboxState: StateFlow<UiState<List<PhoneMessage>>> = _selectedPhoneInboxId
        .flatMapLatest { phoneId ->
            if (phoneId.isNullOrBlank()) {
                flowOf(UiState.Success(emptyList()))
            } else {
                repository.observePhoneMessages(currentUserId, phoneId)
                    .map<List<PhoneMessage>, UiState<List<PhoneMessage>>> { UiState.Success(it) }
                    .catch { e -> emit(handleStreamError(e, "phone_inbox")) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    init {
        viewModelScope.launch {
            repository.ensureUserProfile()
            val sec = pinSecurityManager.getSnapshot()
            _isUnlocked.value = !sec.pinConfigured || !pinSecurityManager.shouldRequireUnlock()
            refreshPhones(reset = true)
        }
    }

    fun consumeToast() {
        _toastMessage.value = null
    }

    fun showMessage(msg: String) {
        _toastMessage.value = msg
    }

    fun clearPinError() {
        _pinError.value = null
    }

    // --- PIN & Session Security ---

    fun setupPin(pin: String, enableBiometric: Boolean) {
        viewModelScope.launch {
            val res = pinSecurityManager.setPin(pin)
            if (res.isSuccess) {
                pinSecurityManager.setBiometricEnabled(enableBiometric)
                _pinError.value = null
                _isUnlocked.value = true
                _toastMessage.value = "Vault PIN locked and encrypted in Android Keystore."
            } else {
                _pinError.value = res.exceptionOrNull()?.message ?: "Invalid PIN."
            }
        }
    }

    fun verifyPin(pin: String) {
        viewModelScope.launch {
            when (val res = pinSecurityManager.verifyPin(pin)) {
                is PinVerifyResult.Success -> {
                    _pinError.value = null
                    _isUnlocked.value = true
                }
                is PinVerifyResult.Invalid -> {
                    _pinError.value = "Incorrect PIN. ${res.remainingAttempts} attempts before cooldown."
                }
                is PinVerifyResult.LockedOut -> {
                    _pinError.value = "Too many failed attempts. Try again in ${res.remainingSeconds}s."
                }
                PinVerifyResult.NotConfigured -> {
                    _isUnlocked.value = true
                }
            }
        }
    }

    fun unlockWithBiometric() {
        viewModelScope.launch {
            pinSecurityManager.touchSession()
            _pinError.value = null
            _isUnlocked.value = true
        }
    }

    fun lockVaultNow() {
        _isUnlocked.value = false
    }

    fun setBiometricEnabled(enabled: Boolean) {
        viewModelScope.launch {
            pinSecurityManager.setBiometricEnabled(enabled)
            _toastMessage.value = if (enabled) "Biometric unlock enabled." else "Biometric unlock disabled."
        }
    }

    fun setAutoLockMinutes(minutes: Int) {
        viewModelScope.launch {
            pinSecurityManager.setAutoLockMinutes(minutes)
            _toastMessage.value = "Session auto-lock set to $minutes min."
        }
    }

    fun isHardwareKeystoreActive(): Boolean = cryptoManager.isKeystoreBacked()

    // --- Accounts ---

    fun addAccount(
        name: String,
        identifier: String,
        email: String?,
        phone: String?,
        regDate: String?,
        notes: String?,
        status: AccountStatus
    ) {
        viewModelScope.launch {
            val res = repository.addAccount(name, identifier, email, phone, regDate, notes, status)
            _toastMessage.value = if (res.isSuccess) {
                "Account ${res.getOrNull()?.serialNumber} added."
            } else {
                res.exceptionOrNull()?.message ?: "Failed to add account."
            }
        }
    }

    fun updateAccount(
        accountId: String,
        name: String,
        identifier: String,
        email: String?,
        phone: String?,
        regDate: String?,
        notes: String?,
        status: AccountStatus
    ) {
        viewModelScope.launch {
            val res = repository.updateAccount(accountId, name, identifier, email, phone, regDate, notes, status)
            _toastMessage.value = if (res.isSuccess) "Account updated." else res.exceptionOrNull()?.message ?: "Update failed."
        }
    }

    fun deleteAccount(accountId: String) {
        viewModelScope.launch {
            val res = repository.deleteAccount(accountId)
            _toastMessage.value = if (res.isSuccess) "Account deleted." else res.exceptionOrNull()?.message ?: "Delete failed."
        }
    }

    // --- Emails ---

    fun addEmail(email: String, category: EmailCategory, status: EmailStatus, history: String?, notes: String?) {
        viewModelScope.launch {
            val res = repository.addEmail(email, category, status, history, notes)
            _toastMessage.value = if (res.isSuccess) "Email saved." else res.exceptionOrNull()?.message ?: "Failed to save email."
        }
    }

    fun updateEmail(id: String, email: String, category: EmailCategory, status: EmailStatus, history: String?, notes: String?) {
        viewModelScope.launch {
            val res = repository.updateEmail(id, email, category, status, history, notes)
            _toastMessage.value = if (res.isSuccess) "Email updated." else res.exceptionOrNull()?.message ?: "Failed to update email."
        }
    }

    fun deleteEmail(id: String) {
        viewModelScope.launch {
            val res = repository.deleteEmail(id)
            _toastMessage.value = if (res.isSuccess) "Email deleted." else res.exceptionOrNull()?.message ?: "Failed to delete email."
        }
    }

    // --- Email Inbox ---

    fun openEmailInbox(emailId: String) {
        _selectedEmailInboxId.value = emailId
    }

    fun sendEmailMessage(
        emailId: String,
        senderEmail: String,
        peerAddress: String,
        subject: String,
        body: String,
        sendViaCloud: Boolean,
        onOpenDeviceMailApp: ((String, String, String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val res = repository.sendEmailMessage(emailId, senderEmail, peerAddress, subject, body, sendViaCloud)
            if (res.isSuccess) {
                val info = res.getOrThrow()
                _toastMessage.value = info.statusNote
                if (!info.cloudDispatched) {
                    onOpenDeviceMailApp?.invoke(peerAddress.trim(), subject.trim(), body.trim())
                }
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Failed to send email message."
            }
        }
    }

    fun logReceivedEmailMessage(
        emailId: String,
        accountEmail: String,
        fromAddress: String,
        subject: String,
        body: String
    ) {
        viewModelScope.launch {
            val res = repository.logReceivedEmailMessage(emailId, accountEmail, fromAddress, subject, body)
            _toastMessage.value = if (res.isSuccess) {
                "Received email archived permanently in Email Inbox."
            } else {
                res.exceptionOrNull()?.message ?: "Failed to archive incoming email."
            }
        }
    }

    fun toggleEmailMessageRead(emailId: String, messageId: String, currentRead: Boolean) {
        viewModelScope.launch {
            repository.updateEmailMessageFlags(emailId, messageId, messageRead = !currentRead)
        }
    }

    fun toggleEmailMessageStar(emailId: String, messageId: String, currentStarred: Boolean) {
        viewModelScope.launch {
            repository.updateEmailMessageFlags(emailId, messageId, starred = !currentStarred)
        }
    }

    fun deleteEmailMessage(emailId: String, messageId: String) {
        viewModelScope.launch {
            val res = repository.deleteEmailMessage(emailId, messageId)
            _toastMessage.value = if (res.isSuccess) "Message deleted." else res.exceptionOrNull()?.message ?: "Delete failed."
        }
    }

    // --- Unlimited Paginated Phone Number Manager ---

    fun refreshPhones(reset: Boolean = true, sortAscending: Boolean = _phonePageState.value.sortAscending) {
        viewModelScope.launch {
            val current = _phonePageState.value
            val cursor = if (reset) null else current.lastSnapshot
            if (!reset && (!current.hasMore || current.isLoading)) return@launch

            _phonePageState.value = current.copy(isLoading = true, error = null, sortAscending = sortAscending)
            val statsResult = if (reset) repository.fetchPhoneStats(currentUserId) else null
            val pageResult = repository.loadPhonePage(
                userId = currentUserId,
                pageSize = 25L,
                lastSnapshot = cursor,
                sortAscending = sortAscending
            )

            if (pageResult.isSuccess) {
                val page = pageResult.getOrThrow()
                val merged = if (reset) page.items else (current.items + page.items).distinctBy { it.phoneId }
                _phonePageState.value = _phonePageState.value.copy(
                    items = merged,
                    lastSnapshot = page.lastSnapshot,
                    hasMore = page.hasMore,
                    isLoading = false,
                    stats = statsResult?.getOrNull() ?: _phonePageState.value.stats
                )
            } else {
                _phonePageState.value = _phonePageState.value.copy(
                    isLoading = false,
                    error = pageResult.exceptionOrNull()?.message ?: "Failed to load phone numbers."
                )
            }
        }
    }

    fun addPhoneAndMaybeVerify(
        rawNumber: String,
        countryCode: String,
        category: PhoneCategory,
        notes: String?,
        history: String?,
        verifyImmediately: Boolean,
        activity: Activity?
    ) {
        viewModelScope.launch {
            val res = repository.registerPhoneRecordAtomic(
                rawNumber = rawNumber,
                selectedCountryCode = countryCode,
                category = category,
                notes = notes,
                registrationHistory = history,
                initialStatus = if (verifyImmediately) PhoneStatus.PENDING else PhoneStatus.UNVERIFIED
            )
            if (res.isSuccess) {
                val record = res.getOrThrow()
                refreshPhones(reset = true)
                if (verifyImmediately) {
                    beginPhoneVerification(record, activity)
                } else {
                    _toastMessage.value = "Phone ${record.maskedNumber} saved."
                }
            } else {
                val ex = res.exceptionOrNull()
                _toastMessage.value = when (ex) {
                    is DuplicatePhoneException -> "This phone number has already been added."
                    else -> ex?.message ?: "Could not add phone number."
                }
            }
        }
    }

    fun editPhone(
        existing: PhoneRecord,
        rawNewNumber: String,
        countryCode: String,
        category: PhoneCategory,
        notes: String?
    ) {
        viewModelScope.launch {
            val res = repository.editPhoneRecord(existing, rawNewNumber, countryCode, category, notes)
            if (res.isSuccess) {
                val updated = res.getOrThrow()
                refreshPhones(reset = true)
                _toastMessage.value = if (updated.normalizedNumber == existing.normalizedNumber) {
                    "Updated metadata (verification status preserved)."
                } else {
                    "Number updated. Fresh OTP verification is required."
                }
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Failed to update phone number."
            }
        }
    }

    fun beginPhoneVerification(phone: PhoneRecord, activity: Activity?) {
        if (phone.statusEnum == PhoneStatus.VERIFIED) {
            _toastMessage.value = "Already verified under one-time verification policy."
            return
        }
        viewModelScope.launch {
            _otpSession.value = OtpSessionUiState(
                phone = phone,
                isSending = true,
                infoMessage = "Requesting 1-minute Firebase SMS code for ${phone.maskedNumber}..."
            )
            val res = repository.startPhoneOtpVerification(phone, activity)
            val dispatch = res.getOrNull()
            when (dispatch) {
                is OtpDispatchResult.CodeSent -> {
                    _otpSession.value = OtpSessionUiState(
                        phone = phone,
                        verificationId = dispatch.verificationId,
                        expiresAtMillis = dispatch.expiresAtMillis,
                        resendAvailableAtMillis = dispatch.resendAvailableAtMillis,
                        isSending = false,
                        infoMessage = "1-minute SMS code requested. Enter the 6-digit code sent to ${phone.maskedNumber}."
                    )
                    refreshPhones(reset = true)
                }
                is OtpDispatchResult.AutoVerified -> {
                    _otpSession.value = null
                    refreshPhones(reset = true)
                    _toastMessage.value = "Phone ${phone.maskedNumber} verified!"
                }
                is OtpDispatchResult.RateLimited -> {
                    _otpSession.value = OtpSessionUiState(
                        phone = phone,
                        resendAvailableAtMillis = System.currentTimeMillis() + dispatch.waitSeconds * 1000L,
                        isSending = false,
                        errorMessage = "Please wait ${dispatch.waitSeconds}s before requesting another code."
                    )
                }
                is OtpDispatchResult.Failed -> {
                    _otpSession.value = OtpSessionUiState(
                        phone = phone,
                        isSending = false,
                        errorMessage = dispatch.message
                    )
                    refreshPhones(reset = true)
                }
                null -> {
                    _otpSession.value = OtpSessionUiState(
                        phone = phone,
                        isSending = false,
                        errorMessage = res.exceptionOrNull()?.message ?: "Failed to send SMS."
                    )
                }
            }
        }
    }

    fun submitOtp(otpCode: String) {
        val session = _otpSession.value ?: return
        val verId = session.verificationId ?: return
        viewModelScope.launch {
            _otpSession.value = session.copy(isVerifying = true, errorMessage = null)
            val res = repository.submitPhoneOtpCode(
                phone = session.phone,
                verificationId = verId,
                otpCode = otpCode,
                expiresAtMillis = session.expiresAtMillis
            )
            when (val verify = res.getOrNull()) {
                is OtpVerifyResult.Verified -> {
                    _otpSession.value = null
                    refreshPhones(reset = true)
                    _toastMessage.value = "Phone ${session.phone.maskedNumber} marked VERIFIED."
                }
                is OtpVerifyResult.Expired -> {
                    _otpSession.value = session.copy(
                        isVerifying = false,
                        errorMessage = "Verification code expired. Please request a new code."
                    )
                    refreshPhones(reset = true)
                }
                is OtpVerifyResult.InvalidCode -> {
                    _otpSession.value = session.copy(
                        isVerifying = false,
                        errorMessage = verify.message
                    )
                }
                is OtpVerifyResult.Failed -> {
                    _otpSession.value = session.copy(
                        isVerifying = false,
                        errorMessage = verify.message
                    )
                }
                null -> {
                    _otpSession.value = session.copy(
                        isVerifying = false,
                        errorMessage = res.exceptionOrNull()?.message ?: "OTP check failed."
                    )
                }
            }
        }
    }

    fun dismissOtpSession() {
        _otpSession.value = null
    }

    fun revokePhone(phone: PhoneRecord) {
        viewModelScope.launch {
            val res = repository.revokePhone(phone)
            if (res.isSuccess) {
                refreshPhones(reset = true)
                _toastMessage.value = "Phone ${phone.maskedNumber} revoked."
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Failed to revoke number."
            }
        }
    }

    fun deletePhone(phone: PhoneRecord) {
        viewModelScope.launch {
            val res = repository.deletePhone(phone)
            if (res.isSuccess) {
                refreshPhones(reset = true)
                _toastMessage.value = "Phone record deleted."
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Delete failed."
            }
        }
    }

    // --- Phone Number Inbox ---

    fun openPhoneInbox(phoneId: String) {
        _selectedPhoneInboxId.value = phoneId
    }

    fun sendPhoneMessage(
        phoneId: String,
        ownerPhoneNumber: String,
        peerNumber: String,
        body: String,
        sendViaCloud: Boolean,
        onOpenDeviceSmsApp: ((String, String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            val res = repository.sendPhoneMessage(phoneId, ownerPhoneNumber, peerNumber, body, sendViaCloud)
            if (res.isSuccess) {
                val info = res.getOrThrow()
                _toastMessage.value = info.statusNote
                if (!info.cloudDispatched) {
                    onOpenDeviceSmsApp?.invoke(peerNumber.trim(), body.trim())
                }
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Failed to send message."
            }
        }
    }

    fun logReceivedPhoneMessage(
        phoneId: String,
        ownerPhoneNumber: String,
        fromNumber: String,
        body: String
    ) {
        viewModelScope.launch {
            val res = repository.logReceivedPhoneMessage(phoneId, ownerPhoneNumber, fromNumber, body)
            _toastMessage.value = if (res.isSuccess) {
                "Incoming message archived permanently in Number Inbox."
            } else {
                res.exceptionOrNull()?.message ?: "Failed to save incoming message."
            }
        }
    }

    fun togglePhoneMessageRead(phoneId: String, messageId: String, currentRead: Boolean) {
        viewModelScope.launch {
            repository.updatePhoneMessageFlags(phoneId, messageId, messageRead = !currentRead)
        }
    }

    fun togglePhoneMessageStar(phoneId: String, messageId: String, currentStarred: Boolean) {
        viewModelScope.launch {
            repository.updatePhoneMessageFlags(phoneId, messageId, starred = !currentStarred)
        }
    }

    fun deletePhoneMessage(phoneId: String, messageId: String) {
        viewModelScope.launch {
            val res = repository.deletePhoneMessage(phoneId, messageId)
            _toastMessage.value = if (res.isSuccess) "Message deleted." else res.exceptionOrNull()?.message ?: "Delete failed."
        }
    }

    // --- Financials ---

    fun addTransaction(
        type: TransactionType,
        amount: Double,
        description: String,
        dateMillis: Long,
        accountId: String?,
        accountName: String?
    ) {
        viewModelScope.launch {
            val res = repository.addTransaction(type, amount, description, dateMillis, accountId, accountName)
            _toastMessage.value = if (res.isSuccess) "Transaction recorded." else res.exceptionOrNull()?.message ?: "Failed to record transaction."
        }
    }

    fun deleteTransaction(txId: String) {
        viewModelScope.launch {
            val res = repository.deleteTransaction(txId)
            _toastMessage.value = if (res.isSuccess) "Transaction deleted." else res.exceptionOrNull()?.message ?: "Delete failed."
        }
    }

    // --- Backups, Export & Reports ---

    fun createEncryptedBackup(notes: String? = null) {
        viewModelScope.launch {
            val res = repository.createEncryptedBackup(notes)
            _toastMessage.value = if (res.isSuccess) {
                "Encrypted backup v${res.getOrNull()?.version} created."
            } else {
                res.exceptionOrNull()?.message ?: "Backup failed."
            }
        }
    }

    fun verifyBackup(backup: BackupRecord) {
        viewModelScope.launch {
            val res = repository.verifyBackupIntegrity(backup)
            _toastMessage.value = when {
                res.getOrNull() == true -> "SHA-256 integrity verified for v${backup.version}."
                res.getOrNull() == false -> "Integrity mismatch detected!"
                else -> res.exceptionOrNull()?.message ?: "Verification error."
            }
        }
    }

    fun restoreBackup(backup: BackupRecord) {
        viewModelScope.launch {
            val res = repository.restoreBackup(backup)
            if (res.isSuccess) {
                refreshPhones(reset = true)
                _toastMessage.value = "Restored backup v${backup.version} (phone verifications validated)."
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Restore failed."
            }
        }
    }

    suspend fun generateExportContent(asCsv: Boolean): Result<String> {
        val snapRes = repository.buildCurrentVaultSnapshot()
        return snapRes.map { snap ->
            if (asCsv) BackupPayloadCodec.toCsvString(snap)
            else BackupPayloadCodec.toJsonString(snap)
        }
    }

    fun saveSettings(
        displayName: String,
        reportEmail: String?,
        dailyReportEnabled: Boolean,
        reportHour: Int,
        reportMinute: Int,
        autoBackupEnabled: Boolean
    ) {
        viewModelScope.launch {
            val res = repository.updateUserSettings(
                displayName = displayName,
                reportEmail = reportEmail,
                dailyReportEnabled = dailyReportEnabled,
                reportTimeHour = reportHour,
                reportTimeMinute = reportMinute,
                autoBackupEnabled = autoBackupEnabled
            )
            if (res.isSuccess) {
                VaultWorkScheduler.schedulePeriodicBackup(appContext, autoBackupEnabled)
                VaultWorkScheduler.scheduleDailyReport(appContext, dailyReportEnabled)
                _toastMessage.value = "Vault settings & WorkManager schedules updated."
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Failed to update settings."
            }
        }
    }

    fun sendDailyReportNow(recipientEmail: String) {
        viewModelScope.launch {
            val res = repository.triggerDailyReportEmail(recipientEmail)
            _toastMessage.value = if (res.isSuccess) {
                res.getOrNull() ?: "Daily financial report dispatched."
            } else {
                "Cloud Function dispatch unavailable until deployed: ${res.exceptionOrNull()?.localizedMessage ?: ""}"
            }
        }
    }

    fun purgeAllData(onDone: () -> Unit) {
        viewModelScope.launch {
            val res = repository.purgeAllUserData()
            if (res.isSuccess) {
                pinSecurityManager.clearPin()
                _toastMessage.value = "All cloud & local encrypted vault data purged."
                onDone()
            } else {
                _toastMessage.value = res.exceptionOrNull()?.message ?: "Purge failed."
            }
        }
    }

    private fun unwrapFirestoreError(error: Throwable): FirebaseFirestoreException? =
        generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()

    private fun <T> handleStreamError(error: Throwable, tag: String): UiState<T> {
        val firestoreError = unwrapFirestoreError(error)
        if (firestoreError == null && error is CancellationException) throw error
        val root = firestoreError ?: error
        Log.w("VaultVM", "Error observing $tag", root)
        return UiState.Error(root.message ?: "Failed to load $tag")
    }

    companion object {
        fun computeFinancialSummary(transactions: List<FinancialTransaction>): FinancialSummary {
            var deposits = 0.0
            var withdrawals = 0.0
            var income = 0.0
            var expenses = 0.0
            var profit = 0.0
            var loss = 0.0
            transactions.forEach { tx ->
                when (tx.typeEnum) {
                    TransactionType.DEPOSIT -> deposits += tx.amount
                    TransactionType.WITHDRAWAL -> withdrawals += tx.amount
                    TransactionType.INCOME -> income += tx.amount
                    TransactionType.EXPENSE -> expenses += tx.amount
                    TransactionType.PROFIT_ENTRY -> profit += tx.amount
                    TransactionType.LOSS_ENTRY -> loss += tx.amount
                }
            }
            val netCashFlow = (deposits + income) - (withdrawals + expenses)
            return FinancialSummary(
                totalDeposits = deposits,
                totalWithdrawals = withdrawals,
                totalIncome = income,
                totalExpenses = expenses,
                netCashFlowBalance = netCashFlow,
                userEnteredProfit = profit,
                userEnteredLoss = loss,
                netVerifiedProfitLoss = profit - loss,
                totalTransactions = transactions.size
            )
        }
    }
}

package com.example.ui.screens

import android.app.Activity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.domain.PhoneCategory
import com.example.domain.PhoneNormalizer
import com.example.domain.PhoneRecord
import com.example.domain.PhoneStatus
import com.example.domain.PhoneValidationResult
import com.example.ui.OtpSessionUiState
import com.example.ui.PhonePaginationState
import com.example.ui.components.NeonEmptyState
import com.example.ui.components.NeonGlowButton
import com.example.ui.components.NeonSearchBar
import com.example.ui.components.NeonStatusChip
import com.example.ui.components.RgbNeonBorderCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonAmber
import com.example.ui.theme.NeonBlue
import com.example.ui.theme.NeonCrimson
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.NeonPink
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Screen 8: Unlimited Paginated Phone Number Manager
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneManagerScreen(
    pageState: PhonePaginationState,
    otpSession: OtpSessionUiState?,
    onLoadMore: () -> Unit,
    onToggleSort: () -> Unit,
    onAddPhone: (String, String, PhoneCategory, String?, String?, Boolean, Activity?) -> Unit,
    onEditPhone: (PhoneRecord, String, String, PhoneCategory, String?) -> Unit,
    onStartOtp: (PhoneRecord, Activity?) -> Unit,
    onSubmitOtp: (String) -> Unit,
    onDismissOtp: () -> Unit,
    onRevokePhone: (PhoneRecord) -> Unit,
    onDeletePhone: (PhoneRecord) -> Unit,
    onOpenInbox: (PhoneRecord) -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val clipboard = LocalClipboardManager.current

    var search by remember { mutableStateOf("") }
    var countryFilter by remember { mutableStateOf<String?>(null) }
    var categoryFilter by remember { mutableStateOf<PhoneCategory?>(null) }
    var statusFilter by remember { mutableStateOf<PhoneStatus?>(null) }

    var showAddDialog by remember { mutableStateOf(false) }
    var editingPhone by remember { mutableStateOf<PhoneRecord?>(null) }
    var detailPhone by remember { mutableStateOf<PhoneRecord?>(null) }
    var deletingPhone by remember { mutableStateOf<PhoneRecord?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = NeonEmerald,
                contentColor = ObsidianVoid,
                modifier = Modifier.padding(bottom = 74.dp).testTag("add_phone_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Phone Number")
            }
        },
        modifier = modifier
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Phone Vault", style = MaterialTheme.typography.headlineMedium, color = NeonEmerald)
                    Text("Duplicate-proof E.164 & one-time verification", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                IconButton(onClick = onToggleSort, modifier = Modifier.testTag("phone_sort_button")) {
                    Icon(Icons.Default.Sort, contentDescription = "Sort Order", tint = NeonCyan)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Phone Dashboard Counters
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PhoneStatMini("Total", pageState.stats.totalNumbers, NeonCyan, Modifier.weight(1f))
                PhoneStatMini("Verified", pageState.stats.verifiedNumbers, NeonEmerald, Modifier.weight(1f))
                PhoneStatMini("Pending", pageState.stats.pendingNumbers, NeonAmber, Modifier.weight(1f))
                PhoneStatMini("Unverified", pageState.stats.unverifiedNumbers, NeonPink, Modifier.weight(1f))
            }

            Spacer(modifier = Modifier.height(10.dp))
            NeonSearchBar(
                query = search,
                onQueryChange = { search = it },
                placeholder = "Search masked, E.164, or notes...",
                testTag = "phone_search"
            )
            Spacer(modifier = Modifier.height(8.dp))

            // Verification Status Filter Row
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(selected = statusFilter == null, onClick = { statusFilter = null }, label = { Text("All Status") })
                }
                items(PhoneStatus.entries) { st ->
                    FilterChip(
                        selected = statusFilter == st,
                        onClick = { statusFilter = if (statusFilter == st) null else st },
                        label = { Text(st.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            // Category + Country Filters
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(selected = categoryFilter == null, onClick = { categoryFilter = null }, label = { Text("All Categories") })
                }
                items(PhoneCategory.entries) { cat ->
                    FilterChip(
                        selected = categoryFilter == cat,
                        onClick = { categoryFilter = if (categoryFilter == cat) null else cat },
                        label = { Text(cat.label) }
                    )
                }
                items(PhoneNormalizer.SUPPORTED_COUNTRIES.take(8)) { country ->
                    FilterChip(
                        selected = countryFilter == country.dialCode,
                        onClick = { countryFilter = if (countryFilter == country.dialCode) null else country.dialCode },
                        label = { Text("${country.flagEmoji} ${country.dialCode}") }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            if (pageState.error != null) {
                Text(pageState.error, color = NeonCrimson, style = MaterialTheme.typography.bodyMedium)
            }

            val filtered = pageState.items.filter { ph ->
                (statusFilter == null || ph.statusEnum == statusFilter) &&
                    (categoryFilter == null || ph.categoryEnum == categoryFilter) &&
                    (countryFilter == null || ph.countryCode == countryFilter) &&
                    (search.isBlank() ||
                        ph.normalizedNumber.contains(search, true) ||
                        ph.maskedNumber.contains(search, true) ||
                        (ph.notes?.contains(search, true) == true))
            }

            if (filtered.isEmpty() && !pageState.isLoading) {
                NeonEmptyState(
                    icon = Icons.Default.PhoneAndroid,
                    title = "No Phone Records Matching Filter",
                    subtitle = "Tap + to add a user-owned number in E.164 format with duplicate protection."
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 110.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.phoneId }) { phone ->
                        PhoneRecordCard(
                            phone = phone,
                            onCopy = {
                                clipboard.setText(AnnotatedString(phone.normalizedNumber))
                                onCopied("Copied ${phone.maskedNumber}")
                            },
                            onDetails = { detailPhone = phone },
                            onEdit = { editingPhone = phone },
                            onVerify = { onStartOtp(phone, activity) },
                            onRevoke = { onRevokePhone(phone) },
                            onDelete = { deletingPhone = phone },
                            onOpenInbox = { onOpenInbox(phone) }
                        )
                    }
                    if (pageState.hasMore) {
                        item {
                            OutlinedButton(
                                onClick = onLoadMore,
                                enabled = !pageState.isLoading,
                                modifier = Modifier.fillMaxWidth().testTag("load_more_phones")
                            ) {
                                if (pageState.isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Load More Records", color = NeonCyan)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddPhoneDialog(
            onDismiss = { showAddDialog = false },
            onSave = { rawNum, dialCode, cat, notes, history, verifyNow ->
                showAddDialog = false
                onAddPhone(rawNum, dialCode, cat, notes, history, verifyNow, activity)
            }
        )
    }

    editingPhone?.let { existing ->
        EditPhoneDialog(
            existing = existing,
            onDismiss = { editingPhone = null },
            onSave = { rawNum, dialCode, cat, notes ->
                editingPhone = null
                onEditPhone(existing, rawNum, dialCode, cat, notes)
            }
        )
    }

    otpSession?.let { session ->
        OtpVerificationDialog(
            session = session,
            onSubmitOtp = onSubmitOtp,
            onResendOtp = { onStartOtp(session.phone, activity) },
            onDismiss = onDismissOtp
        )
    }

    detailPhone?.let { ph ->
        val country = PhoneNormalizer.findCountryByDialCode(ph.countryCode)
        val verifiedDateStr = ph.verifiedAt?.toDate()?.let {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(it)
        } ?: "Not verified"
        AlertDialog(
            onDismissRequest = { detailPhone = null },
            title = { Text("${country?.flagEmoji ?: ""} ${ph.maskedNumber}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Normalized E.164: ${ph.normalizedNumber}", style = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily))
                    Text("Country: ${country?.name ?: ph.countryCode} (${ph.countryCode})")
                    Text("Category: ${ph.categoryEnum.label}")
                    Text("Status: ${ph.statusEnum.label}")
                    Text("Verified Date: $verifiedDateStr")
                    ph.verificationMethod?.let { Text("Method: $it") }
                    ph.registrationHistory?.let { Text("History:\n$it", style = MaterialTheme.typography.bodyMedium, color = TextSecondary) }
                    ph.notes?.let { Text("Notes: $it", color = TextSecondary) }
                }
            },
            confirmButton = { TextButton(onClick = { detailPhone = null }) { Text("Close") } }
        )
    }

    deletingPhone?.let { ph ->
        AlertDialog(
            onDismissRequest = { deletingPhone = null },
            title = { Text("Delete Phone Number?") },
            text = { Text("Remove ${ph.maskedNumber} and release its uniqueness lock?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeletePhone(ph)
                    deletingPhone = null
                }) { Text("Delete", color = NeonCrimson) }
            },
            dismissButton = { TextButton(onClick = { deletingPhone = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PhoneStatMini(label: String, count: Int, color: Color, modifier: Modifier = Modifier) {
    RgbNeonBorderCard(
        modifier = modifier,
        animateBorder = false,
        accentColors = listOf(color, NeonPurple),
        cornerRadius = 12.dp
    ) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFontFamily),
            color = color
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 1)
    }
}

@Composable
private fun PhoneRecordCard(
    phone: PhoneRecord,
    onCopy: () -> Unit,
    onDetails: () -> Unit,
    onEdit: () -> Unit,
    onVerify: () -> Unit,
    onRevoke: () -> Unit,
    onDelete: () -> Unit,
    onOpenInbox: () -> Unit
) {
    val country = PhoneNormalizer.findCountryByDialCode(phone.countryCode)
    val statusColor = when (phone.statusEnum) {
        PhoneStatus.VERIFIED -> NeonEmerald
        PhoneStatus.PENDING -> NeonAmber
        PhoneStatus.UNVERIFIED -> NeonBlue
        PhoneStatus.FAILED -> NeonCrimson
        PhoneStatus.REVOKED -> NeonPink
    }
    RgbNeonBorderCard(
        modifier = Modifier.fillMaxWidth(),
        animateBorder = false,
        accentColors = listOf(statusColor, NeonPurple),
        onClick = onDetails
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(country?.flagEmoji ?: "\uD83C\uDF10", style = MaterialTheme.typography.titleLarge)
                Spacer(modifier = Modifier.width(8.dp))
                Column {
                    Text(
                        text = phone.maskedNumber,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = TextPrimary
                    )
                    Text(
                        text = "${country?.name ?: phone.countryCode} • ${phone.categoryEnum.label}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
            NeonStatusChip(label = phone.statusEnum.label, color = statusColor)
        }

        if (phone.statusEnum == PhoneStatus.VERIFIED && phone.verifiedAt != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.CheckCircle, contentDescription = "Verified", tint = NeonEmerald, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(phone.verifiedAt.toDate())
                Text(
                    text = "Verified on $dateFmt (One-Time Policy Active)",
                    style = MaterialTheme.typography.labelSmall,
                    color = NeonEmerald
                )
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                NeonGlowButton(
                    text = "Inbox",
                    icon = Icons.Default.Sms,
                    onClick = onOpenInbox,
                    containerColor = NeonCyan,
                    contentColor = ObsidianVoid,
                    testTag = "open_phone_inbox_${phone.phoneId}"
                )
                if (phone.statusEnum != PhoneStatus.VERIFIED && phone.statusEnum != PhoneStatus.REVOKED) {
                    NeonGlowButton(
                        text = if (phone.statusEnum == PhoneStatus.PENDING) "Retry" else "Verify",
                        icon = Icons.Default.VerifiedUser,
                        onClick = onVerify,
                        containerColor = NeonEmerald,
                        contentColor = ObsidianVoid,
                        testTag = "verify_phone_${phone.phoneId}"
                    )
                }
            }
            Row {
                IconButton(onClick = onCopy) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy Number", tint = NeonCyan)
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit Phone", tint = NeonPurple)
                }
                if (phone.statusEnum == PhoneStatus.VERIFIED) {
                    IconButton(onClick = onRevoke) {
                        Icon(Icons.Default.Block, contentDescription = "Revoke Phone", tint = NeonAmber)
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Phone", tint = NeonPink)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPhoneDialog(
    onDismiss: () -> Unit,
    onSave: (String, String, PhoneCategory, String?, String?, Boolean) -> Unit
) {
    var selectedCountry by remember { mutableStateOf(PhoneNormalizer.SUPPORTED_COUNTRIES.first()) }
    var rawNumber by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(PhoneCategory.GAMING) }
    var notes by remember { mutableStateOf("") }
    var history by remember { mutableStateOf("") }
    var verifyNow by remember { mutableStateOf(false) }

    val validation = remember(rawNumber, selectedCountry) {
        if (rawNumber.isBlank()) null else PhoneNormalizer.normalizeAndValidate(rawNumber, selectedCountry.dialCode)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add User-Owned Phone") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Select Country Code", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(PhoneNormalizer.SUPPORTED_COUNTRIES) { country ->
                        FilterChip(
                            selected = selectedCountry.isoCode == country.isoCode,
                            onClick = { selectedCountry = country },
                            label = { Text("${country.flagEmoji} ${country.dialCode}") }
                        )
                    }
                }
                OutlinedTextField(
                    value = rawNumber,
                    onValueChange = { rawNumber = it },
                    label = { Text("Phone Number (${selectedCountry.dialCode} ...)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("phone_number_input")
                )
                when (validation) {
                    is PhoneValidationResult.Valid -> Text(
                        "E.164: ${validation.normalizedE164} (${validation.maskedNumber})",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonEmerald
                    )
                    is PhoneValidationResult.Invalid -> Text(
                        validation.reason,
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonCrimson
                    )
                    null -> Unit
                }
                Text("Category", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhoneCategory.entries.forEach { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) })
                    }
                }
                OutlinedTextField(value = history, onValueChange = { history = it }, label = { Text("Registration History") }, maxLines = 2)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = verifyNow, onCheckedChange = { verifyNow = it })
                    Text("Send 1-min Firebase OTP verification right away", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = validation is PhoneValidationResult.Valid,
                onClick = {
                    onSave(rawNumber, selectedCountry.dialCode, category, notes, history, verifyNow)
                },
                modifier = Modifier.testTag("save_phone_button")
            ) { Text("Save", color = NeonEmerald) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditPhoneDialog(
    existing: PhoneRecord,
    onDismiss: () -> Unit,
    onSave: (String, String, PhoneCategory, String?) -> Unit
) {
    var selectedCountry by remember {
        mutableStateOf(
            PhoneNormalizer.findCountryByDialCode(existing.countryCode)
                ?: PhoneNormalizer.SUPPORTED_COUNTRIES.first()
        )
    }
    var rawNumber by remember { mutableStateOf(existing.normalizedNumber) }
    var category by remember { mutableStateOf(existing.categoryEnum) }
    var notes by remember { mutableStateOf(existing.notes ?: "") }
    val validation = remember(rawNumber, selectedCountry) {
        PhoneNormalizer.normalizeAndValidate(rawNumber, selectedCountry.dialCode)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Phone Record") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (existing.statusEnum == PhoneStatus.VERIFIED) {
                    Text(
                        "One-time policy: editing category/notes keeps VERIFIED status. Changing the phone number resets status and requires fresh verification.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NeonAmber
                    )
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(PhoneNormalizer.SUPPORTED_COUNTRIES) { country ->
                        FilterChip(
                            selected = selectedCountry.isoCode == country.isoCode,
                            onClick = { selectedCountry = country },
                            label = { Text("${country.flagEmoji} ${country.dialCode}") }
                        )
                    }
                }
                OutlinedTextField(
                    value = rawNumber,
                    onValueChange = { rawNumber = it },
                    label = { Text("Phone Number") },
                    singleLine = true
                )
                if (validation is PhoneValidationResult.Invalid) {
                    Text(validation.reason, style = MaterialTheme.typography.labelSmall, color = NeonCrimson)
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PhoneCategory.entries.forEach { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) })
                    }
                }
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 2)
            }
        },
        confirmButton = {
            TextButton(
                enabled = validation is PhoneValidationResult.Valid,
                onClick = { onSave(rawNumber, selectedCountry.dialCode, category, notes) }
            ) { Text("Update", color = NeonCyan) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun OtpVerificationDialog(
    session: OtpSessionUiState,
    onSubmitOtp: (String) -> Unit,
    onResendOtp: () -> Unit,
    onDismiss: () -> Unit
) {
    var otpCode by remember { mutableStateOf("") }
    var nowMillis by remember(session.verificationId, session.expiresAtMillis, session.resendAvailableAtMillis) {
        mutableLongStateOf(System.currentTimeMillis())
    }

    LaunchedEffect(session.verificationId, session.expiresAtMillis, session.resendAvailableAtMillis) {
        while (session.expiresAtMillis > 0L || session.resendAvailableAtMillis > 0L) {
            nowMillis = System.currentTimeMillis()
            if (nowMillis >= maxOf(session.expiresAtMillis, session.resendAvailableAtMillis)) {
                break
            }
            delay(1_000L)
        }
    }

    val remainingExpireSec = ((session.expiresAtMillis - nowMillis) / 1000L).coerceAtLeast(0L)
    val remainingResendSec = (((session.resendAvailableAtMillis - nowMillis) + 999L) / 1000L).coerceAtLeast(0L)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Verify ${session.phone.maskedNumber}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                session.infoMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = NeonCyan) }
                session.errorMessage?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = NeonCrimson) }

                if (session.expiresAtMillis > 0L && !session.isSending) {
                    val mm = (remainingExpireSec / 60L).toString().padStart(2, '0')
                    val ss = (remainingExpireSec % 60L).toString().padStart(2, '0')
                    val timerColor = when {
                        remainingExpireSec == 0L -> NeonCrimson
                        remainingExpireSec <= 15L -> NeonAmber
                        else -> NeonEmerald
                    }
                    NeonStatusChip(
                        label = if (remainingExpireSec > 0L) {
                            "1-Min Code Window: $mm:$ss"
                        } else {
                            "Code Window Expired — Tap Resend"
                        },
                        color = timerColor
                    )
                }

                if (session.isSending) {
                    CircularProgressIndicator(color = NeonEmerald, modifier = Modifier.align(Alignment.CenterHorizontally))
                } else if (session.verificationId != null) {
                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { if (it.length <= 6 && it.all(Char::isDigit)) otpCode = it },
                        label = { Text("6-Digit SMS OTP") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("otp_code_input")
                    )
                    Text(
                        "OTP values are verified directly by Firebase Auth within 60s and never stored or logged.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }
        },
        confirmButton = {
            if (session.verificationId != null) {
                TextButton(
                    enabled = otpCode.length == 6 && !session.isVerifying && remainingExpireSec > 0L,
                    onClick = { onSubmitOtp(otpCode) },
                    modifier = Modifier.testTag("otp_verify_submit")
                ) {
                    Text(if (session.isVerifying) "Verifying..." else "Verify OTP", color = NeonEmerald)
                }
            } else {
                TextButton(
                    enabled = !session.isSending && remainingResendSec == 0L,
                    onClick = onResendOtp
                ) {
                    Text(
                        text = if (remainingResendSec > 0L) "Retry (${remainingResendSec}s)" else "Retry SMS",
                        color = NeonCyan
                    )
                }
            }
        },
        dismissButton = {
            Row {
                if (session.verificationId != null) {
                    TextButton(
                        enabled = !session.isSending && remainingResendSec == 0L,
                        onClick = onResendOtp,
                        modifier = Modifier.testTag("otp_resend_button")
                    ) {
                        Text(
                            text = if (remainingResendSec > 0L) "Resend (${remainingResendSec}s)" else "Resend Code",
                            color = NeonAmber
                        )
                    }
                }
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        }
    )
}

package com.example.ui.screens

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.Inbox
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.domain.AccountStatus
import com.example.domain.EmailCategory
import com.example.domain.EmailRecord
import com.example.domain.EmailStatus
import com.example.domain.GamingAccount
import com.example.domain.UiState
import com.example.ui.components.NeonEmptyState
import com.example.ui.components.NeonGlowButton
import com.example.ui.components.NeonSearchBar
import com.example.ui.components.NeonStatusChip
import com.example.ui.components.RgbNeonBorderCard
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.NeonAmber
import com.example.ui.theme.NeonCrimson
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.NeonEmerald
import com.example.ui.theme.NeonPink
import com.example.ui.theme.NeonPurple
import com.example.ui.theme.ObsidianVoid
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

// Screen 6: Account Manager
@Composable
fun AccountManagerScreen(
    state: UiState<List<GamingAccount>>,
    onAddAccount: (String, String, String?, String?, String?, String?, AccountStatus) -> Unit,
    onUpdateAccount: (String, String, String, String?, String?, String?, String?, AccountStatus) -> Unit,
    onDeleteAccount: (String) -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var search by remember { mutableStateOf("") }
    var editingAccount by remember { mutableStateOf<GamingAccount?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }
    var detailAccount by remember { mutableStateOf<GamingAccount?>(null) }
    var deletingAccount by remember { mutableStateOf<GamingAccount?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = NeonCyan,
                contentColor = ObsidianVoid,
                modifier = Modifier.padding(bottom = 74.dp).testTag("add_account_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Account")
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
            Text("Account Manager", style = MaterialTheme.typography.headlineMedium, color = NeonCyan)
            Text("Sequential serial registry for gaming accounts", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Spacer(modifier = Modifier.height(10.dp))
            NeonSearchBar(
                query = search,
                onQueryChange = { search = it },
                placeholder = "Search by serial, name, ID, or email...",
                testTag = "account_search"
            )
            Spacer(modifier = Modifier.height(12.dp))

            when (state) {
                UiState.Loading -> CircularProgressIndicator(color = NeonCyan)
                is UiState.Error -> Text(state.message, color = NeonCrimson)
                is UiState.Success -> {
                    val filtered = state.data.filter { acc ->
                        search.isBlank() ||
                            acc.serialNumber.contains(search, true) ||
                            acc.accountName.contains(search, true) ||
                            acc.accountIdentifier.contains(search, true) ||
                            (acc.emailAddress?.contains(search, true) == true)
                    }
                    if (filtered.isEmpty()) {
                        NeonEmptyState(
                            icon = Icons.Default.Gamepad,
                            title = "No Gaming Accounts Found",
                            subtitle = "Tap + to register an account with an automatic NV-0000X serial number."
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 100.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.id }) { acc ->
                                RgbNeonBorderCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    animateBorder = false,
                                    onClick = { detailAccount = acc }
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = acc.serialNumber,
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                            color = NeonCyan
                                        )
                                        NeonStatusChip(
                                            label = acc.statusEnum.label,
                                            color = when (acc.statusEnum) {
                                                AccountStatus.ACTIVE -> NeonEmerald
                                                AccountStatus.IDLE -> NeonAmber
                                                AccountStatus.SUSPENDED -> NeonCrimson
                                                AccountStatus.ARCHIVED -> TextSecondary
                                            }
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(acc.accountName, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    Text("ID: ${acc.accountIdentifier}", style = MaterialTheme.typography.bodyMedium, color = NeonPurple)
                                    if (!acc.emailAddress.isNullOrBlank()) {
                                        Text("Email: ${acc.emailAddress}", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                                        IconButton(onClick = {
                                            clipboard.setText(AnnotatedString(acc.accountIdentifier))
                                            onCopied("Copied account ID")
                                        }) {
                                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy ID", tint = NeonCyan)
                                        }
                                        IconButton(onClick = { editingAccount = acc }) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit Account", tint = NeonPurple)
                                        }
                                        IconButton(onClick = { deletingAccount = acc }) {
                                            Icon(Icons.Default.Delete, contentDescription = "Delete Account", tint = NeonPink)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog || editingAccount != null) {
        AccountEditorDialog(
            initial = editingAccount,
            onDismiss = {
                showAddDialog = false
                editingAccount = null
            },
            onSave = { name, idVal, email, phone, regDate, notes, status ->
                val target = editingAccount
                if (target == null) {
                    onAddAccount(name, idVal, email, phone, regDate, notes, status)
                } else {
                    onUpdateAccount(target.id, name, idVal, email, phone, regDate, notes, status)
                }
                showAddDialog = false
                editingAccount = null
            }
        )
    }

    detailAccount?.let { acc ->
        AlertDialog(
            onDismissRequest = { detailAccount = null },
            title = { Text("${acc.serialNumber} — ${acc.accountName}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CopyableFieldRow("Account ID", acc.accountIdentifier) {
                        clipboard.setText(AnnotatedString(acc.accountIdentifier))
                        onCopied("Copied Account ID")
                    }
                    acc.emailAddress?.let {
                        CopyableFieldRow("Email", it) {
                            clipboard.setText(AnnotatedString(it))
                            onCopied("Copied Email")
                        }
                    }
                    acc.phoneNumber?.let {
                        CopyableFieldRow("Phone", it) {
                            clipboard.setText(AnnotatedString(it))
                            onCopied("Copied Phone")
                        }
                    }
                    acc.registrationDate?.let { Text("Registered: $it", color = TextSecondary) }
                    acc.notes?.let { Text("Notes: $it", color = TextSecondary) }
                }
            },
            confirmButton = {
                TextButton(onClick = { detailAccount = null }) { Text("Close") }
            }
        )
    }

    deletingAccount?.let { acc ->
        AlertDialog(
            onDismissRequest = { deletingAccount = null },
            title = { Text("Delete Account ${acc.serialNumber}?") },
            text = { Text("Are you sure you want to permanently delete '${acc.accountName}'?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteAccount(acc.id)
                    deletingAccount = null
                }) { Text("Delete", color = NeonCrimson) }
            },
            dismissButton = {
                TextButton(onClick = { deletingAccount = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun CopyableFieldRow(label: String, value: String, onCopy: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Text(value, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
        }
        IconButton(onClick = onCopy) {
            Icon(Icons.Default.ContentCopy, contentDescription = "Copy $label", tint = NeonCyan)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountEditorDialog(
    initial: GamingAccount?,
    onDismiss: () -> Unit,
    onSave: (String, String, String?, String?, String?, String?, AccountStatus) -> Unit
) {
    var name by remember { mutableStateOf(initial?.accountName ?: "") }
    var identifier by remember { mutableStateOf(initial?.accountIdentifier ?: "") }
    var email by remember { mutableStateOf(initial?.emailAddress ?: "") }
    var phone by remember { mutableStateOf(initial?.phoneNumber ?: "") }
    var regDate by remember { mutableStateOf(initial?.registrationDate ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }
    var status by remember { mutableStateOf(initial?.statusEnum ?: AccountStatus.ACTIVE) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add Gaming Account" else "Edit ${initial.serialNumber}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Account Name *") }, singleLine = true)
                OutlinedTextField(value = identifier, onValueChange = { identifier = it }, label = { Text("Account ID / Username *") }, singleLine = true)
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email Address") }, singleLine = true)
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Phone Number") }, singleLine = true)
                OutlinedTextField(value = regDate, onValueChange = { regDate = it }, label = { Text("Registration Date (YYYY-MM-DD)") }, singleLine = true)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 3)
                Text("Status", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AccountStatus.entries.forEach { st ->
                        FilterChip(
                            selected = status == st,
                            onClick = { status = st },
                            label = { Text(st.label) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && identifier.isNotBlank(),
                onClick = { onSave(name, identifier, email, phone, regDate, notes, status) }
            ) { Text("Save", color = NeonCyan) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// Screen 7: Email Manager
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmailManagerScreen(
    state: UiState<List<EmailRecord>>,
    onAddEmail: (String, EmailCategory, EmailStatus, String?, String?) -> Unit,
    onUpdateEmail: (String, String, EmailCategory, EmailStatus, String?, String?) -> Unit,
    onDeleteEmail: (String) -> Unit,
    onOpenInbox: (EmailRecord) -> Unit,
    onCopied: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var search by remember { mutableStateOf("") }
    var categoryFilter by remember { mutableStateOf<EmailCategory?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var editingEmail by remember { mutableStateOf<EmailRecord?>(null) }
    var deletingEmail by remember { mutableStateOf<EmailRecord?>(null) }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAdd = true },
                containerColor = NeonPurple,
                contentColor = TextPrimary,
                modifier = Modifier.padding(bottom = 74.dp).testTag("add_email_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Add Email")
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
            Text("Email Manager", style = MaterialTheme.typography.headlineMedium, color = NeonPurple)
            Text("Organize personal & gaming email addresses", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
            Spacer(modifier = Modifier.height(10.dp))
            NeonSearchBar(
                query = search,
                onQueryChange = { search = it },
                placeholder = "Search emails or registration history...",
                testTag = "email_search"
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = categoryFilter == null, onClick = { categoryFilter = null }, label = { Text("All") })
                EmailCategory.entries.forEach { cat ->
                    FilterChip(
                        selected = categoryFilter == cat,
                        onClick = { categoryFilter = if (categoryFilter == cat) null else cat },
                        label = { Text(cat.label) }
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))

            when (state) {
                UiState.Loading -> CircularProgressIndicator(color = NeonPurple)
                is UiState.Error -> Text(state.message, color = NeonCrimson)
                is UiState.Success -> {
                    val filtered = state.data.filter { em ->
                        (categoryFilter == null || em.categoryEnum == categoryFilter) &&
                            (search.isBlank() || em.emailAddress.contains(search, true) ||
                                (em.registrationHistory?.contains(search, true) == true))
                    }
                    if (filtered.isEmpty()) {
                        NeonEmptyState(
                            icon = Icons.Default.Email,
                            title = "No Emails Saved",
                            subtitle = "Add your verified personal, gaming, or recovery emails."
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 100.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.id }) { em ->
                                RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        NeonStatusChip(label = em.categoryEnum.label, color = NeonPurple)
                                        NeonStatusChip(
                                            label = em.statusEnum.label,
                                            color = if (em.statusEnum == EmailStatus.VERIFIED) NeonEmerald else NeonCyan
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(em.emailAddress, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                                    em.registrationHistory?.let {
                                        Text("History: $it", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                    }
                                    em.notes?.let {
                                        Text(it, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        NeonGlowButton(
                                            text = "Inbox",
                                            icon = Icons.Default.Inbox,
                                            onClick = { onOpenInbox(em) },
                                            containerColor = NeonPurple,
                                            contentColor = TextPrimary,
                                            testTag = "open_email_inbox_${em.id}"
                                        )
                                        Row {
                                            IconButton(onClick = {
                                                clipboard.setText(AnnotatedString(em.emailAddress))
                                                onCopied("Copied ${em.emailAddress}")
                                            }) {
                                                Icon(Icons.Default.ContentCopy, contentDescription = "Copy Email", tint = NeonCyan)
                                            }
                                            IconButton(onClick = { editingEmail = em }) {
                                                Icon(Icons.Default.Edit, contentDescription = "Edit Email", tint = NeonPurple)
                                            }
                                            IconButton(onClick = { deletingEmail = em }) {
                                                Icon(Icons.Default.Delete, contentDescription = "Delete Email", tint = NeonPink)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAdd || editingEmail != null) {
        EmailEditorDialog(
            initial = editingEmail,
            onDismiss = {
                showAdd = false
                editingEmail = null
            },
            onSave = { addr, cat, status, history, notes ->
                val target = editingEmail
                if (target == null) onAddEmail(addr, cat, status, history, notes)
                else onUpdateEmail(target.id, addr, cat, status, history, notes)
                showAdd = false
                editingEmail = null
            }
        )
    }

    deletingEmail?.let { em ->
        AlertDialog(
            onDismissRequest = { deletingEmail = null },
            title = { Text("Delete Email?") },
            text = { Text("Remove ${em.emailAddress} from NEON VAULT?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteEmail(em.id)
                    deletingEmail = null
                }) { Text("Delete", color = NeonCrimson) }
            },
            dismissButton = { TextButton(onClick = { deletingEmail = null }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EmailEditorDialog(
    initial: EmailRecord?,
    onDismiss: () -> Unit,
    onSave: (String, EmailCategory, EmailStatus, String?, String?) -> Unit
) {
    var address by remember { mutableStateOf(initial?.emailAddress ?: "") }
    var category by remember { mutableStateOf(initial?.categoryEnum ?: EmailCategory.GAMING) }
    var status by remember { mutableStateOf(initial?.statusEnum ?: EmailStatus.ACTIVE) }
    var history by remember { mutableStateOf(initial?.registrationHistory ?: "") }
    var notes by remember { mutableStateOf(initial?.notes ?: "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Save Email Address" else "Edit Email Address") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Email Address *") }, singleLine = true)
                Text("Category", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EmailCategory.entries.forEach { cat ->
                        FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) })
                    }
                }
                Text("Status", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    EmailStatus.entries.forEach { st ->
                        FilterChip(selected = status == st, onClick = { status = st }, label = { Text(st.label) })
                    }
                }
                OutlinedTextField(value = history, onValueChange = { history = it }, label = { Text("Registration History") }, maxLines = 2)
                OutlinedTextField(value = notes, onValueChange = { notes = it }, label = { Text("Notes") }, maxLines = 2)
            }
        },
        confirmButton = {
            TextButton(
                enabled = address.trim().contains("@"),
                onClick = { onSave(address, category, status, history, notes) }
            ) { Text("Save", color = NeonPurple) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

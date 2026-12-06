package com.example.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.MarkEmailRead
import androidx.compose.material.icons.filled.MarkEmailUnread
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.EmailMessage
import com.example.domain.EmailRecord
import com.example.domain.MessageDeliveryStatus
import com.example.domain.MessageDirection
import com.example.domain.PhoneMessage
import com.example.domain.PhoneNormalizer
import com.example.domain.PhoneRecord
import com.example.domain.UiState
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

private enum class InboxFilter(val label: String) {
    ALL("All"),
    INBOUND("Received"),
    OUTBOUND("Sent"),
    UNREAD("Unread"),
    STARRED("Starred")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmailInboxScreen(
    emailRecord: EmailRecord?,
    messagesState: UiState<List<EmailMessage>>,
    onSendEmail: (String, String, String, String, String, Boolean, (String, String, String) -> Unit) -> Unit,
    onLogReceived: (String, String, String, String, String) -> Unit,
    onToggleRead: (String, String, Boolean) -> Unit,
    onToggleStar: (String, String, Boolean) -> Unit,
    onDeleteMessage: (String, String) -> Unit,
    onCopied: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(InboxFilter.ALL) }
    var showCompose by remember { mutableStateOf(false) }
    var replyInitialPeer by remember { mutableStateOf("") }
    var replyInitialSubject by remember { mutableStateOf("") }
    var showLogInbound by remember { mutableStateOf(false) }
    var detailMessage by remember { mutableStateOf<EmailMessage?>(null) }
    var deletingMessage by remember { mutableStateOf<EmailMessage?>(null) }

    if (emailRecord == null) {
        Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
            }
            NeonEmptyState(
                icon = Icons.Default.Email,
                title = "Email Record Unavailable",
                subtitle = "Return to Email Manager and select a saved email."
            )
        }
        return
    }

    val messagesList = (messagesState as? UiState.Success)?.data ?: emptyList()
    val unreadCount = messagesList.count { !it.messageRead }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    replyInitialPeer = ""
                    replyInitialSubject = ""
                    showCompose = true
                },
                containerColor = NeonPurple,
                contentColor = TextPrimary,
                modifier = Modifier.testTag("compose_email_inbox_fab")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Compose Email")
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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("email_inbox_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
                    }
                    Column {
                        Text("Email Inbox", style = MaterialTheme.typography.headlineMedium, color = NeonPurple)
                        Text(
                            text = emailRecord.emailAddress,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = NeonCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                NeonStatusChip(
                    label = if (unreadCount > 0) "$unreadCount Unread" else "${messagesList.size} Saved",
                    color = if (unreadCount > 0) NeonPink else NeonEmerald
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            RgbNeonBorderCard(
                modifier = Modifier.fillMaxWidth(),
                animateBorder = false,
                accentColors = listOf(NeonPurple, NeonCyan)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Lifetime Persistent Archive Active",
                            style = MaterialTheme.typography.titleMedium,
                            color = NeonEmerald
                        )
                        Text(
                            "Every sent & received message here stays saved in Cloud + AES-256 Backups.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    OutlinedButton(
                        onClick = { showLogInbound = true },
                        modifier = Modifier.testTag("log_received_email_button")
                    ) {
                        Icon(Icons.Default.Archive, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Save Received", color = NeonCyan)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            NeonSearchBar(
                query = search,
                onQueryChange = { search = it },
                placeholder = "Search sender, recipient, subject, or message...",
                testTag = "email_inbox_search"
            )
            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InboxFilter.entries.forEach { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        label = { Text(item.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when (messagesState) {
                UiState.Loading -> CircularProgressIndicator(color = NeonPurple)
                is UiState.Error -> Text(messagesState.message, color = NeonCrimson)
                is UiState.Success -> {
                    val filtered = messagesState.data.filter { msg ->
                        val matchesFilter = when (filter) {
                            InboxFilter.ALL -> true
                            InboxFilter.INBOUND -> msg.directionEnum == MessageDirection.INBOUND
                            InboxFilter.OUTBOUND -> msg.directionEnum == MessageDirection.OUTBOUND
                            InboxFilter.UNREAD -> !msg.messageRead
                            InboxFilter.STARRED -> msg.starred
                        }
                        val matchesSearch = search.isBlank() ||
                            msg.peerAddress.contains(search, true) ||
                            msg.subject.contains(search, true) ||
                            msg.body.contains(search, true)
                        matchesFilter && matchesSearch
                    }

                    if (filtered.isEmpty()) {
                        NeonEmptyState(
                            icon = Icons.Default.Email,
                            title = "No Messages In This Inbox",
                            subtitle = "Tap the Send button to mail someone, or tap 'Save Received' / connect your Cloud inbound webhook to keep every email permanently."
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 100.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.messageId }) { msg ->
                                EmailMessageCard(
                                    msg = msg,
                                    onOpen = {
                                        detailMessage = msg
                                        if (!msg.messageRead) {
                                            onToggleRead(emailRecord.id, msg.messageId, false)
                                        }
                                    },
                                    onToggleStar = { onToggleStar(emailRecord.id, msg.messageId, msg.starred) },
                                    onToggleRead = { onToggleRead(emailRecord.id, msg.messageId, msg.messageRead) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCompose) {
        ComposeEmailDialog(
            senderAddress = emailRecord.emailAddress,
            initialTo = replyInitialPeer,
            initialSubject = replyInitialSubject,
            onDismiss = { showCompose = false },
            onSend = { to, subject, body, sendViaCloud ->
                showCompose = false
                onSendEmail(emailRecord.id, emailRecord.emailAddress, to, subject, body, sendViaCloud) { peer, subj, text ->
                    launchEmailApp(context, peer, subj, text)
                }
            }
        )
    }

    if (showLogInbound) {
        LogReceivedEmailDialog(
            accountAddress = emailRecord.emailAddress,
            onDismiss = { showLogInbound = false },
            onSave = { fromAddr, subj, body ->
                showLogInbound = false
                onLogReceived(emailRecord.id, emailRecord.emailAddress, fromAddr, subj, body)
            }
        )
    }

    detailMessage?.let { msg ->
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(msg.sentAtMillis))
        AlertDialog(
            onDismissRequest = { detailMessage = null },
            title = { Text(msg.subject, color = TextPrimary) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (msg.directionEnum == MessageDirection.INBOUND) "From: ${msg.peerAddress}" else "To: ${msg.peerAddress}",
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = NeonCyan
                    )
                    Text("Account: ${msg.emailAccountAddress}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text("Date: $dateText • ${msg.deliveryStatusEnum.label}", style = MaterialTheme.typography.labelSmall, color = NeonPurple)
                    Text(msg.body, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(msg.body))
                        onCopied("Copied message text")
                    }) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Copy")
                    }
                    TextButton(onClick = {
                        replyInitialPeer = msg.peerAddress
                        replyInitialSubject = if (msg.subject.startsWith("Re:", ignoreCase = true)) msg.subject else "Re: ${msg.subject}"
                        detailMessage = null
                        showCompose = true
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, tint = NeonEmerald, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Reply", color = NeonEmerald)
                    }
                    TextButton(onClick = { detailMessage = null }) { Text("Close") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    deletingMessage = msg
                    detailMessage = null
                }) {
                    Text("Delete", color = NeonCrimson)
                }
            }
        )
    }

    deletingMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { deletingMessage = null },
            title = { Text("Delete Archived Email?") },
            text = { Text("Permanently remove '${msg.subject}' from this inbox?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteMessage(emailRecord.id, msg.messageId)
                    deletingMessage = null
                }) { Text("Delete", color = NeonCrimson) }
            },
            dismissButton = { TextButton(onClick = { deletingMessage = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EmailMessageCard(
    msg: EmailMessage,
    onOpen: () -> Unit,
    onToggleStar: () -> Unit,
    onToggleRead: () -> Unit
) {
    val dirColor = if (msg.directionEnum == MessageDirection.INBOUND) NeonEmerald else NeonCyan
    val statusColor = when (msg.deliveryStatusEnum) {
        MessageDeliveryStatus.RECEIVED -> NeonEmerald
        MessageDeliveryStatus.SENT, MessageDeliveryStatus.DELIVERED -> NeonCyan
        MessageDeliveryStatus.QUEUED_DEVICE -> NeonAmber
        MessageDeliveryStatus.FAILED -> NeonCrimson
    }
    val timeStr = SimpleDateFormat("MMM dd, HH:mm", Locale.US).format(Date(msg.sentAtMillis))

    RgbNeonBorderCard(
        modifier = Modifier.fillMaxWidth(),
        animateBorder = false,
        accentColors = if (!msg.messageRead) listOf(NeonPink, NeonCyan) else listOf(dirColor, NeonPurple),
        onClick = onOpen
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                NeonStatusChip(label = msg.directionEnum.label, color = dirColor)
                NeonStatusChip(label = msg.deliveryStatusEnum.label, color = statusColor)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(timeStr, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (msg.starred) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Star Message",
                        tint = if (msg.starred) NeonAmber else TextSecondary
                    )
                }
                IconButton(onClick = onToggleRead) {
                    Icon(
                        imageVector = if (msg.messageRead) Icons.Default.MarkEmailRead else Icons.Default.MarkEmailUnread,
                        contentDescription = "Toggle Read",
                        tint = if (!msg.messageRead) NeonPink else TextSecondary
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (msg.directionEnum == MessageDirection.INBOUND) "From: ${msg.peerAddress}" else "To: ${msg.peerAddress}",
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
            color = NeonCyan,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = msg.subject,
            style = MaterialTheme.typography.titleMedium.copy(
                fontWeight = if (!msg.messageRead) FontWeight.Bold else FontWeight.SemiBold
            ),
            color = TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = msg.body,
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ComposeEmailDialog(
    senderAddress: String,
    initialTo: String,
    initialSubject: String,
    onDismiss: () -> Unit,
    onSend: (String, String, String, Boolean) -> Unit
) {
    var toEmail by remember { mutableStateOf(initialTo) }
    var subject by remember { mutableStateOf(initialSubject) }
    var body by remember { mutableStateOf("") }
    var sendViaCloud by remember { mutableStateOf(true) }
    val validTo = toEmail.trim().matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send Email") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("From: $senderAddress", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = NeonCyan)
                OutlinedTextField(
                    value = toEmail,
                    onValueChange = { toEmail = it },
                    label = { Text("Recipient Email *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("compose_email_to")
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { if (it.length <= 200) subject = it },
                    label = { Text("Subject *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("compose_email_subject")
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= 20000) body = it },
                    label = { Text("Message *") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth().testTag("compose_email_body")
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = sendViaCloud, onCheckedChange = { sendViaCloud = it })
                    Text(
                        "Dispatch via Cloud SMTP (falls back cleanly to device Mail app if unconfigured)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = validTo && subject.isNotBlank() && body.isNotBlank(),
                onClick = { onSend(toEmail, subject, body, sendViaCloud) },
                modifier = Modifier.testTag("confirm_send_email")
            ) { Text("Send & Save", color = NeonPurple) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun LogReceivedEmailDialog(
    accountAddress: String,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var fromEmail by remember { mutableStateOf("") }
    var subject by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val validFrom = fromEmail.trim().matches(Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Archive Received Email") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Inbox: $accountAddress", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                Text(
                    "Save incoming correspondence permanently in this inbox (or connect Cloud webhook `receiveVaultEmailWebhook` for automatic capture).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = fromEmail,
                    onValueChange = { fromEmail = it },
                    label = { Text("Sender Email *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = subject,
                    onValueChange = { if (it.length <= 200) subject = it },
                    label = { Text("Subject *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= 20000) body = it },
                    label = { Text("Email Body *") },
                    minLines = 4,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = validFrom && subject.isNotBlank() && body.isNotBlank(),
                onClick = { onSave(fromEmail, subject, body) }
            ) { Text("Save Permanently", color = NeonEmerald) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// =====================================================================
// PHONE NUMBER DEDICATED INBOX
// =====================================================================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhoneInboxScreen(
    phoneRecord: PhoneRecord?,
    messagesState: UiState<List<PhoneMessage>>,
    onSendSms: (String, String, String, String, Boolean, (String, String) -> Unit) -> Unit,
    onLogReceived: (String, String, String, String) -> Unit,
    onToggleRead: (String, String, Boolean) -> Unit,
    onToggleStar: (String, String, Boolean) -> Unit,
    onDeleteMessage: (String, String) -> Unit,
    onCopied: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(InboxFilter.ALL) }
    var showCompose by remember { mutableStateOf(false) }
    var replyInitialPeer by remember { mutableStateOf("") }
    var showLogInbound by remember { mutableStateOf(false) }
    var showGatewayGuide by remember { mutableStateOf(false) }
    var detailMessage by remember { mutableStateOf<PhoneMessage?>(null) }
    var deletingMessage by remember { mutableStateOf<PhoneMessage?>(null) }

    if (phoneRecord == null) {
        Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
            }
            NeonEmptyState(
                icon = Icons.Default.Sms,
                title = "Phone Number Unavailable",
                subtitle = "Return to Phone Vault and select a saved phone number."
            )
        }
        return
    }

    val country = PhoneNormalizer.findCountryByDialCode(phoneRecord.countryCode)
    val messagesList = (messagesState as? UiState.Success)?.data ?: emptyList()
    val unreadCount = messagesList.count { !it.messageRead }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    replyInitialPeer = ""
                    showCompose = true
                },
                containerColor = NeonEmerald,
                contentColor = ObsidianVoid,
                modifier = Modifier.testTag("compose_phone_inbox_fab")
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send Message")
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
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("phone_inbox_back")) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
                    }
                    Column {
                        Text("Number Inbox", style = MaterialTheme.typography.headlineMedium, color = NeonEmerald)
                        Text(
                            text = "${country?.flagEmoji ?: ""} ${phoneRecord.normalizedNumber}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = NeonCyan,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                NeonStatusChip(
                    label = if (unreadCount > 0) "$unreadCount Unread" else "${messagesList.size} Saved",
                    color = if (unreadCount > 0) NeonPink else NeonEmerald
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            RgbNeonBorderCard(
                modifier = Modifier.fillMaxWidth(),
                animateBorder = false,
                accentColors = listOf(NeonEmerald, NeonBlue)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Live Sync (<1m Code Delivery)",
                            style = MaterialTheme.typography.titleMedium,
                            color = NeonEmerald,
                            modifier = Modifier.weight(1f)
                        )
                        NeonStatusChip(label = "REALTIME", color = NeonCyan)
                    }
                    Text(
                        "Messages and codes sent to ${phoneRecord.normalizedNumber} via Firebase Phone Auth or `receiveVaultSmsWebhook` appear here instantly and stay saved permanently.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showLogInbound = true },
                            modifier = Modifier.testTag("log_received_phone_button")
                        ) {
                            Icon(Icons.Default.Archive, contentDescription = null, tint = NeonCyan, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Save Received", color = NeonCyan)
                        }
                        OutlinedButton(
                            onClick = { showGatewayGuide = true },
                            modifier = Modifier.testTag("phone_gateway_setup_button")
                        ) {
                            Icon(Icons.Default.Sms, contentDescription = null, tint = NeonEmerald, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Fast Routing", color = NeonEmerald)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            NeonSearchBar(
                query = search,
                onQueryChange = { search = it },
                placeholder = "Search number or message text...",
                testTag = "phone_inbox_search"
            )
            Spacer(modifier = Modifier.height(8.dp))

            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                InboxFilter.entries.forEach { item ->
                    FilterChip(
                        selected = filter == item,
                        onClick = { filter = item },
                        label = { Text(item.label) }
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            when (messagesState) {
                UiState.Loading -> CircularProgressIndicator(color = NeonEmerald)
                is UiState.Error -> Text(messagesState.message, color = NeonCrimson)
                is UiState.Success -> {
                    val filtered = messagesState.data.filter { msg ->
                        val matchesFilter = when (filter) {
                            InboxFilter.ALL -> true
                            InboxFilter.INBOUND -> msg.directionEnum == MessageDirection.INBOUND
                            InboxFilter.OUTBOUND -> msg.directionEnum == MessageDirection.OUTBOUND
                            InboxFilter.UNREAD -> !msg.messageRead
                            InboxFilter.STARRED -> msg.starred
                        }
                        val matchesSearch = search.isBlank() ||
                            msg.peerNumber.contains(search, true) ||
                            msg.body.contains(search, true)
                        matchesFilter && matchesSearch
                    }

                    if (filtered.isEmpty()) {
                        NeonEmptyState(
                            icon = Icons.Default.Sms,
                            title = "No Messages In Number Inbox",
                            subtitle = "Tap Send to message a contact, or tap 'Save Received' / link `receiveVaultSmsWebhook` for persistent history."
                        )
                    } else {
                        LazyColumn(
                            contentPadding = PaddingValues(bottom = 100.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(filtered, key = { it.messageId }) { msg ->
                                PhoneMessageCard(
                                    msg = msg,
                                    onOpen = {
                                        detailMessage = msg
                                        if (!msg.messageRead) {
                                            onToggleRead(phoneRecord.phoneId, msg.messageId, false)
                                        }
                                    },
                                    onCopyCode = { code ->
                                        clipboard.setText(AnnotatedString(code))
                                        onCopied("Copied code $code")
                                    },
                                    onToggleStar = { onToggleStar(phoneRecord.phoneId, msg.messageId, msg.starred) },
                                    onToggleRead = { onToggleRead(phoneRecord.phoneId, msg.messageId, msg.messageRead) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCompose) {
        ComposePhoneMessageDialog(
            ownerNumber = phoneRecord.normalizedNumber,
            initialTo = replyInitialPeer,
            onDismiss = { showCompose = false },
            onSend = { toNum, body, sendViaCloud ->
                showCompose = false
                onSendSms(phoneRecord.phoneId, phoneRecord.normalizedNumber, toNum, body, sendViaCloud) { peer, text ->
                    launchSmsApp(context, peer, text)
                }
            }
        )
    }

    if (showLogInbound) {
        LogReceivedPhoneMessageDialog(
            ownerNumber = phoneRecord.normalizedNumber,
            onDismiss = { showLogInbound = false },
            onSave = { fromNum, body ->
                showLogInbound = false
                onLogReceived(phoneRecord.phoneId, phoneRecord.normalizedNumber, fromNum, body)
            }
        )
    }

    if (showGatewayGuide) {
        AlertDialog(
            onDismissRequest = { showGatewayGuide = false },
            title = { Text("Fast <1m Code & SMS Routing") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Saved Line: ${phoneRecord.normalizedNumber}",
                        style = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily),
                        color = NeonEmerald
                    )
                    Text(
                        "1. Firebase OTP codes use a strict 60-second window with ForceResendingToken fast retry.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary
                    )
                    Text(
                        "2. External SMS gateways (Twilio / Vonage / forwarding webhooks) can POST `To`, `From`, `Body` directly to `receiveVaultSmsWebhook` with your `INBOUND_WEBHOOK_SECRET` header.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                    Text(
                        "3. Cloud Functions automatically look up ${phoneRecord.normalizedNumber} and push incoming messages straight to this inbox in under 1 second.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NeonCyan
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(phoneRecord.normalizedNumber))
                    onCopied("Copied ${phoneRecord.normalizedNumber}")
                }) { Text("Copy Number", color = NeonCyan) }
            },
            dismissButton = {
                TextButton(onClick = { showGatewayGuide = false }) { Text("Close") }
            }
        )
    }

    detailMessage?.let { msg ->
        val dateText = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(msg.sentAtMillis))
        AlertDialog(
            onDismissRequest = { detailMessage = null },
            title = {
                Text(
                    if (msg.directionEnum == MessageDirection.INBOUND) "From ${msg.peerNumber}" else "To ${msg.peerNumber}",
                    color = TextPrimary
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Vault Line: ${msg.ownerPhoneNumber}", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                    Text("Date: $dateText • ${msg.deliveryStatusEnum.label}", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                    Text(msg.body, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                }
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        clipboard.setText(AnnotatedString(msg.body))
                        onCopied("Copied message text")
                    }) { Text("Copy") }
                    TextButton(onClick = {
                        replyInitialPeer = msg.peerNumber
                        detailMessage = null
                        showCompose = true
                    }) { Text("Reply", color = NeonEmerald) }
                    TextButton(onClick = { detailMessage = null }) { Text("Close") }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    deletingMessage = msg
                    detailMessage = null
                }) { Text("Delete", color = NeonCrimson) }
            }
        )
    }

    deletingMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { deletingMessage = null },
            title = { Text("Delete Archived Message?") },
            text = { Text("Permanently remove this message with ${msg.peerNumber}?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteMessage(phoneRecord.phoneId, msg.messageId)
                    deletingMessage = null
                }) { Text("Delete", color = NeonCrimson) }
            },
            dismissButton = { TextButton(onClick = { deletingMessage = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PhoneMessageCard(
    msg: PhoneMessage,
    onOpen: () -> Unit,
    onCopyCode: (String) -> Unit,
    onToggleStar: () -> Unit,
    onToggleRead: () -> Unit
) {
    val dirColor = if (msg.directionEnum == MessageDirection.INBOUND) NeonEmerald else NeonCyan
    val statusColor = when (msg.deliveryStatusEnum) {
        MessageDeliveryStatus.RECEIVED -> NeonEmerald
        MessageDeliveryStatus.SENT, MessageDeliveryStatus.DELIVERED -> NeonCyan
        MessageDeliveryStatus.QUEUED_DEVICE -> NeonAmber
        MessageDeliveryStatus.FAILED -> NeonCrimson
    }
    val timeStr = SimpleDateFormat("MMM dd, HH:mm", Locale.US).format(Date(msg.sentAtMillis))
    val isRecentArrival = msg.directionEnum == MessageDirection.INBOUND &&
        (System.currentTimeMillis() - msg.sentAtMillis) in 0L..60_000L
    val detectedCode = remember(msg.body, msg.direction) {
        if (msg.directionEnum == MessageDirection.INBOUND) {
            Regex("\\b(\\d{4,8})\\b").find(msg.body)?.groupValues?.getOrNull(1)
        } else {
            null
        }
    }

    RgbNeonBorderCard(
        modifier = Modifier.fillMaxWidth(),
        animateBorder = false,
        accentColors = if (!msg.messageRead) listOf(NeonPink, NeonEmerald) else listOf(dirColor, NeonBlue),
        onClick = onOpen
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                NeonStatusChip(label = msg.directionEnum.label, color = dirColor)
                NeonStatusChip(label = msg.deliveryStatusEnum.label, color = statusColor)
                if (isRecentArrival) {
                    NeonStatusChip(label = "JUST NOW", color = NeonAmber)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(timeStr, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                IconButton(onClick = onToggleStar) {
                    Icon(
                        imageVector = if (msg.starred) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Star Message",
                        tint = if (msg.starred) NeonAmber else TextSecondary
                    )
                }
                IconButton(onClick = onToggleRead) {
                    Icon(
                        imageVector = if (msg.messageRead) Icons.Default.MarkEmailRead else Icons.Default.MarkEmailUnread,
                        contentDescription = "Toggle Read",
                        tint = if (!msg.messageRead) NeonPink else TextSecondary
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (msg.directionEnum == MessageDirection.INBOUND) "From: ${msg.peerNumber}" else "To: ${msg.peerNumber}",
            style = MaterialTheme.typography.titleMedium.copy(
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = if (!msg.messageRead) FontWeight.Bold else FontWeight.SemiBold
            ),
            color = NeonCyan
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = msg.body,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
        if (detectedCode != null) {
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { onCopyCode(detectedCode) },
                modifier = Modifier.testTag("copy_inbox_code_${msg.messageId}")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, tint = NeonEmerald, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Copy Code: $detectedCode", color = NeonEmerald)
            }
        }
    }
}

@Composable
private fun ComposePhoneMessageDialog(
    ownerNumber: String,
    initialTo: String,
    onDismiss: () -> Unit,
    onSend: (String, String, Boolean) -> Unit
) {
    var toNumber by remember { mutableStateOf(initialTo) }
    var body by remember { mutableStateOf("") }
    var sendViaCloud by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Send Number Message") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("From: $ownerNumber", style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily), color = NeonEmerald)
                OutlinedTextField(
                    value = toNumber,
                    onValueChange = { if (it.length <= 24) toNumber = it },
                    label = { Text("Recipient Phone Number *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("compose_phone_to")
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= 2000) body = it },
                    label = { Text("Message *") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth().testTag("compose_phone_body")
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = sendViaCloud, onCheckedChange = { sendViaCloud = it })
                    Text(
                        "Dispatch via Cloud SMS Gateway (opens device SMS app if gateway isn't configured)",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = toNumber.trim().length in 4..24 && body.isNotBlank(),
                onClick = { onSend(toNumber, body, sendViaCloud) },
                modifier = Modifier.testTag("confirm_send_phone_msg")
            ) { Text("Send & Save", color = NeonEmerald) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun LogReceivedPhoneMessageDialog(
    ownerNumber: String,
    onDismiss: () -> Unit,
    onSave: (String, String) -> Unit
) {
    var fromNumber by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Archive Received Message") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Line: $ownerNumber", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                Text(
                    "Save incoming conversation permanently to this number's archive (or link `receiveVaultSmsWebhook` for automated gateway routing).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                OutlinedTextField(
                    value = fromNumber,
                    onValueChange = { if (it.length <= 24) fromNumber = it },
                    label = { Text("Sender Number *") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = body,
                    onValueChange = { if (it.length <= 2000) body = it },
                    label = { Text("Message Text *") },
                    minLines = 3,
                    maxLines = 6,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = fromNumber.trim().length in 4..24 && body.isNotBlank(),
                onClick = { onSave(fromNumber, body) }
            ) { Text("Save Permanently", color = NeonEmerald) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun launchEmailApp(context: Context, recipient: String, subject: String, body: String) {
    runCatching {
        val uri = Uri.parse(
            "mailto:${Uri.encode(recipient)}?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}"
        )
        val intent = Intent(Intent.ACTION_SENDTO, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

private fun launchSmsApp(context: Context, recipientNumber: String, body: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(recipientNumber)}")).apply {
            putExtra("sms_body", body)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

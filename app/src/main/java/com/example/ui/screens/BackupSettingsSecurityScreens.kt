package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.LockReset
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.AuditLog
import com.example.domain.AuditSeverity
import com.example.domain.BackupRecord
import com.example.domain.BackupStatus
import com.example.domain.UiState
import com.example.domain.UserProfile
import com.example.security.SecurityState
import com.example.ui.components.NeonEmptyState
import com.example.ui.components.NeonGlowButton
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

// Screen 12: Cloud & Local Encrypted Backup
@Composable
fun CloudBackupScreen(
    backupsState: UiState<List<BackupRecord>>,
    autoBackupEnabled: Boolean,
    onCreateBackup: (String?) -> Unit,
    onVerifyBackup: (BackupRecord) -> Unit,
    onRestoreBackup: (BackupRecord) -> Unit,
    onGenerateExport: suspend (Boolean) -> Result<String>,
    onToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var restoreConfirmTarget by remember { mutableStateOf<BackupRecord?>(null) }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val content = onGenerateExport(true).getOrElse { onToast(it.message ?: "Failed"); return@launch }
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) } }
                    .onSuccess { onToast("CSV exported.") }
            }
        }
    }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val content = onGenerateExport(false).getOrElse { onToast(it.message ?: "Failed"); return@launch }
                runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) } }
                    .onSuccess { onToast("JSON exported.") }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
            }
            Text("Cloud & Encrypted Backup", style = MaterialTheme.typography.headlineMedium, color = NeonPink)
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth()) {
            Text("AES-256-GCM VAULT SNAPSHOTS", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Backups encrypt your vault locally with Android Keystore AES-256-GCM and sync metadata/files to Firebase. WorkManager periodic backup is ${if (autoBackupEnabled) "ENABLED (OS-scheduled ~24h window)" else "DISABLED"}.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(10.dp))
            NeonGlowButton(
                text = "Create Encrypted Backup Now",
                icon = Icons.Default.Backup,
                onClick = { onCreateBackup("Manual encrypted backup") },
                containerColor = NeonPink,
                contentColor = TextPrimary,
                modifier = Modifier.fillMaxWidth().testTag("create_backup_button")
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { csvLauncher.launch("neon_vault_backup.csv") }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Download, contentDescription = null, tint = NeonCyan)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("CSV", color = NeonCyan)
                }
                OutlinedButton(onClick = { jsonLauncher.launch("neon_vault_backup.json") }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Download, contentDescription = null, tint = NeonPurple)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("JSON", color = NeonPurple)
                }
            }
        }

        when (backupsState) {
            UiState.Loading -> CircularProgressIndicator(color = NeonPink)
            is UiState.Error -> Text(backupsState.message, color = NeonCrimson)
            is UiState.Success -> {
                if (backupsState.data.isEmpty()) {
                    NeonEmptyState(
                        icon = Icons.Default.Backup,
                        title = "No Backup Versions Yet",
                        subtitle = "Create your first AES-256-GCM encrypted snapshot above."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 100.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(backupsState.data, key = { it.backupId }) { bkp ->
                            RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Version v${bkp.version}", style = MaterialTheme.typography.titleMedium, color = NeonCyan)
                                    NeonStatusChip(
                                        label = bkp.statusEnum.label,
                                        color = if (bkp.statusEnum == BackupStatus.FAILED) NeonCrimson else NeonEmerald
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    "Records: ${bkp.recordCount} • Size: ${bkp.encryptedSizeBytes} bytes",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                                Text(
                                    "SHA-256: ${bkp.checksumSha256.take(24)}...",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                    color = TextSecondary
                                )
                                bkp.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = TextSecondary) }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { onVerifyBackup(bkp) }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Verified, contentDescription = null, tint = NeonEmerald)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Verify", color = NeonEmerald)
                                    }
                                    OutlinedButton(onClick = { restoreConfirmTarget = bkp }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Restore, contentDescription = null, tint = NeonCyan)
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Restore", color = NeonCyan)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    restoreConfirmTarget?.let { bkp ->
        AlertDialog(
            onDismissRequest = { restoreConfirmTarget = null },
            title = { Text("Restore Backup v${bkp.version}?") },
            text = {
                Text(
                    "SHA-256 integrity will be verified before restoring. Restored phone numbers will NOT keep VERIFIED status unless ownership matches your current verified Firebase phone authentication."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRestoreBackup(bkp)
                    restoreConfirmTarget = null
                }) { Text("Verify & Restore", color = NeonCyan) }
            },
            dismissButton = { TextButton(onClick = { restoreConfirmTarget = null }) { Text("Cancel") } }
        )
    }
}

// Screen 13: Settings
@Composable
fun SettingsScreen(
    profile: UserProfile?,
    securityState: SecurityState,
    onSaveSettings: (String, String?, Boolean, Int, Int, Boolean) -> Unit,
    onAutoLockChange: (Int) -> Unit,
    onSignOut: () -> Unit,
    onPurgeAllData: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var displayName by remember(profile) { mutableStateOf(profile?.displayName ?: "Vault Operator") }
    var reportEmail by remember(profile) { mutableStateOf(profile?.reportEmail ?: profile?.email ?: "") }
    var dailyReportEnabled by remember(profile) { mutableStateOf(profile?.dailyReportEnabled ?: false) }
    var reportHour by remember(profile) { mutableFloatStateOf((profile?.reportTimeHour ?: 21).toFloat()) }
    var autoBackupEnabled by remember(profile) { mutableStateOf(profile?.autoBackupEnabled ?: true) }
    var autoLockMin by remember(securityState) { mutableFloatStateOf(securityState.autoLockMinutes.toFloat()) }
    var showPurgeDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
            }
            Text("Vault Settings", style = MaterialTheme.typography.headlineMedium, color = NeonAmber)
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth()) {
            Text("OPERATOR & DAILY REPORT", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = displayName,
                onValueChange = { displayName = it },
                label = { Text("Operator Display Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = reportEmail,
                onValueChange = { reportEmail = it },
                label = { Text("Daily Report Email") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Enable Daily Financial Email Report", color = TextPrimary)
                Switch(checked = dailyReportEnabled, onCheckedChange = { dailyReportEnabled = it })
            }
            Text(
                "Preferred Delivery Hour: ${reportHour.toInt()}:00 (Android WorkManager schedules flexibly around battery constraints)",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Slider(
                value = reportHour,
                onValueChange = { reportHour = it },
                valueRange = 0f..23f,
                steps = 22
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Automatic Periodic Cloud Backup", color = TextPrimary)
                Switch(checked = autoBackupEnabled, onCheckedChange = { autoBackupEnabled = it })
            }
            Spacer(modifier = Modifier.height(8.dp))
            NeonGlowButton(
                text = "Save Preferences",
                onClick = {
                    onSaveSettings(displayName, reportEmail, dailyReportEnabled, reportHour.toInt(), 0, autoBackupEnabled)
                },
                modifier = Modifier.fillMaxWidth(),
                testTag = "save_settings_button"
            )
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
            Text("SESSION TIMEOUT", style = MaterialTheme.typography.labelSmall, color = NeonPurple)
            Text("Auto-lock after ${autoLockMin.toInt()} minutes of inactivity", color = TextPrimary)
            Slider(
                value = autoLockMin,
                onValueChange = { autoLockMin = it },
                onValueChangeFinished = { onAutoLockChange(autoLockMin.toInt()) },
                valueRange = 1f..30f
            )
        }

        OutlinedButton(
            onClick = onSignOut,
            modifier = Modifier.fillMaxWidth().testTag("sign_out_button")
        ) {
            Icon(Icons.AutoMirrored.Filled.Logout, contentDescription = null, tint = NeonCyan)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Sign Out of Google Session", color = NeonCyan)
        }

        OutlinedButton(
            onClick = { showPurgeDialog = true },
            modifier = Modifier.fillMaxWidth().testTag("purge_data_button")
        ) {
            Icon(Icons.Default.DeleteForever, contentDescription = null, tint = NeonCrimson)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Request Full Vault Data Deletion", color = NeonCrimson)
        }
        Spacer(modifier = Modifier.height(90.dp))
    }

    if (showPurgeDialog) {
        AlertDialog(
            onDismissRequest = { showPurgeDialog = false },
            title = { Text("Delete All NEON VAULT Data?") },
            text = {
                Text("This permanently deletes all accounts, emails, phone numbers, financial records, and encrypted backups from Firestore and local storage. This cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showPurgeDialog = false
                    onPurgeAllData()
                }) { Text("Permanently Delete", color = NeonCrimson) }
            },
            dismissButton = { TextButton(onClick = { showPurgeDialog = false }) { Text("Cancel") } }
        )
    }
}

// Screen 14: Security Center
@Composable
fun SecurityCenterScreen(
    securityState: SecurityState,
    hardwareKeystoreActive: Boolean,
    auditLogsState: UiState<List<AuditLog>>,
    onOpenPinSetup: () -> Unit,
    onToggleBiometric: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
            }
            Text("Security Center", style = MaterialTheme.typography.headlineMedium, color = NeonEmerald)
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.img_security_shield),
                    contentDescription = "Security Shield",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(14.dp))
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text("ZERO-TRUST DEFENSE", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                    Text(
                        if (hardwareKeystoreActive) "Android Keystore AES-256-GCM Active" else "AES-256-GCM Cipher Active",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        "No OTPs, Google auth codes, or recovery secrets are ever stored.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Vault PIN Lock (4–8 Digits)", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        if (securityState.pinConfigured) "PIN configured (PBKDF2 + AES-256-GCM)" else "Not configured yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (securityState.pinConfigured) NeonEmerald else NeonAmber
                    )
                }
                NeonGlowButton(
                    text = if (securityState.pinConfigured) "Change PIN" else "Set PIN",
                    icon = Icons.Default.LockReset,
                    onClick = onOpenPinSetup,
                    containerColor = NeonCyan,
                    contentColor = ObsidianVoid,
                    testTag = "open_pin_setup_button"
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Biometric Unlock", style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
                Switch(
                    checked = securityState.biometricEnabled,
                    enabled = securityState.pinConfigured,
                    onCheckedChange = onToggleBiometric
                )
            }
            Text(
                "Failed PIN Attempts: ${securityState.failedAttempts} | Lockout active: ${securityState.isLockedOut()}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        Text("SECURITY & VERIFICATION AUDIT LOG", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        when (auditLogsState) {
            UiState.Loading -> CircularProgressIndicator(color = NeonEmerald)
            is UiState.Error -> Text(auditLogsState.message, color = NeonCrimson)
            is UiState.Success -> {
                if (auditLogsState.data.isEmpty()) {
                    Text("No audit events recorded yet.", color = TextSecondary)
                } else {
                    auditLogsState.data.forEach { log ->
                        val color = when (log.severityEnum) {
                            AuditSeverity.INFO -> NeonCyan
                            AuditSeverity.WARNING -> NeonAmber
                            AuditSeverity.CRITICAL -> NeonCrimson
                        }
                        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                NeonStatusChip(label = log.eventType, color = color)
                                val ts = log.createdAt?.toDate()?.let {
                                    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(it)
                                } ?: ""
                                Text(ts, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(log.summary, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(90.dp))
    }
}

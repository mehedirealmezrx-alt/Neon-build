package com.example.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.AuditLog
import com.example.domain.FinancialSummary
import com.example.domain.PhoneStats
import com.example.domain.UserProfile
import com.example.ui.components.AnimatedMoneyCounter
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
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.util.Locale

// Screen 5: Premium Gaming Dashboard
@Composable
fun DashboardScreen(
    profile: UserProfile?,
    accountsCount: Int,
    emailsCount: Int,
    phoneStats: PhoneStats,
    financialSummary: FinancialSummary,
    auditLogs: List<AuditLog>,
    onNavigate: (String) -> Unit,
    onLockVault: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.ic_neon_vault_logo),
                    contentDescription = "NEON VAULT",
                    modifier = Modifier.size(40.dp).clip(RoundedCornerShape(10.dp))
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column {
                    Text("NEON VAULT", style = MaterialTheme.typography.headlineMedium, color = NeonCyan)
                    Text(
                        text = profile?.displayName ?: "Vault Operator",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
            Row {
                IconButton(onClick = onLockVault, modifier = Modifier.testTag("lock_vault_button")) {
                    Icon(Icons.Default.Lock, contentDescription = "Lock Vault", tint = NeonPink)
                }
                IconButton(onClick = { onNavigate("settings") }, modifier = Modifier.testTag("dashboard_settings_button")) {
                    Icon(Icons.Default.Settings, contentDescription = "Settings", tint = NeonCyan)
                }
            }
        }

        // Hero Net Cash Flow & Verified Profit/Loss Card
        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.img_vault_banner),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(82.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("RECORDED CASH FLOW BALANCE", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                NeonStatusChip(label = "AES-256-GCM", color = NeonEmerald)
            }
            Spacer(modifier = Modifier.height(4.dp))
            AnimatedMoneyCounter(
                amount = financialSummary.netCashFlowBalance,
                color = if (financialSummary.netCashFlowBalance >= 0) NeonCyan else NeonCrimson
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MetricColumn("Deposits", financialSummary.totalDeposits, NeonEmerald)
                MetricColumn("Withdrawals", financialSummary.totalWithdrawals, NeonPink)
                MetricColumn(
                    "Verified P&L",
                    financialSummary.netVerifiedProfitLoss,
                    if (financialSummary.netVerifiedProfitLoss >= 0) NeonCyan else NeonAmber
                )
            }
        }

        // Core Vault Counters
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            QuickStatCard(
                title = "Accounts",
                value = accountsCount.toString(),
                subtitle = "Sequential IDs",
                icon = Icons.Default.Gamepad,
                accent = NeonCyan,
                onClick = { onNavigate("accounts") },
                modifier = Modifier.weight(1f),
                testTag = "dash_card_accounts"
            )
            QuickStatCard(
                title = "Emails",
                value = emailsCount.toString(),
                subtitle = "Categorized",
                icon = Icons.Default.Email,
                accent = NeonPurple,
                onClick = { onNavigate("emails") },
                modifier = Modifier.weight(1f),
                testTag = "dash_card_emails"
            )
            QuickStatCard(
                title = "Phones",
                value = phoneStats.totalNumbers.toString(),
                subtitle = "${phoneStats.verifiedNumbers} Verified",
                icon = Icons.Default.PhoneAndroid,
                accent = NeonEmerald,
                onClick = { onNavigate("phones") },
                modifier = Modifier.weight(1f),
                testTag = "dash_card_phones"
            )
        }

        // Command Hub Grid (All Modules)
        Text("COMMAND MODULES", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        val modules = listOf(
            ModuleTile("finance", "Finance Tracker", "Cash flow & P&L", Icons.Default.AccountBalanceWallet, NeonCyan),
            ModuleTile("history", "Ledger History", "${financialSummary.totalTransactions} entries", Icons.Default.History, NeonBlue),
            ModuleTile("reports", "Reports & Export", "Monthly / Email / CSV", Icons.Default.Assessment, NeonPurple),
            ModuleTile("backup", "Cloud Backup", "Encrypted sync", Icons.Default.CloudUpload, NeonPink),
            ModuleTile("security", "Security Center", "Keystore & Audit", Icons.Default.Security, NeonEmerald),
            ModuleTile("settings", "Vault Settings", "Reports & Schedule", Icons.Default.Settings, NeonAmber)
        )
        modules.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { item ->
                    RgbNeonBorderCard(
                        modifier = Modifier.weight(1f).testTag("dash_module_${item.route}"),
                        animateBorder = false,
                        accentColors = listOf(item.accent, NeonPurple),
                        onClick = { onNavigate(item.route) }
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(item.icon, contentDescription = item.title, tint = item.accent, modifier = Modifier.size(22.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(item.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        }
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(item.subtitle, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                }
            }
        }

        // Recent Security Audit Snapshot
        if (auditLogs.isNotEmpty()) {
            RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("RECENT SECURITY TELEMETRY", style = MaterialTheme.typography.labelSmall, color = NeonCyan)
                    Text(
                        "View All",
                        style = MaterialTheme.typography.labelSmall,
                        color = NeonPurple
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                auditLogs.take(3).forEach { log ->
                    Text(
                        text = "• [${log.eventType}] ${log.summary}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(84.dp))
    }
}

private data class ModuleTile(
    val route: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val accent: Color
)

@Composable
private fun MetricColumn(label: String, value: Double, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(
            text = String.format(Locale.US, "$%,.2f", value),
            style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
            color = color
        )
    }
}

@Composable
private fun QuickStatCard(
    title: String,
    value: String,
    subtitle: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    testTag: String
) {
    RgbNeonBorderCard(
        modifier = modifier.testTag(testTag),
        animateBorder = false,
        accentColors = listOf(accent, NeonPurple),
        onClick = onClick
    ) {
        Icon(icon, contentDescription = title, tint = accent, modifier = Modifier.size(20.dp))
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.headlineMedium.copy(fontFamily = JetBrainsMonoFontFamily),
            color = TextPrimary
        )
        Text(title, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
        Text(subtitle, style = MaterialTheme.typography.labelSmall, color = accent)
    }
}

package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.History
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.FinancialSummary
import com.example.domain.FinancialTransaction
import com.example.domain.GamingAccount
import com.example.domain.TransactionType
import com.example.domain.UiState
import com.example.domain.UserProfile
import com.example.ui.components.AnimatedMoneyCounter
import com.example.ui.components.FinancialCashFlowChart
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// Screen 9: Financial Tracker
@Composable
fun FinancialTrackerScreen(
    summary: FinancialSummary,
    transactionsState: UiState<List<FinancialTransaction>>,
    accounts: List<GamingAccount>,
    onAddTransaction: (TransactionType, Double, String, Long, String?, String?) -> Unit,
    onOpenHistory: () -> Unit,
    onOpenReports: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showAddDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = Color.Transparent,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showAddDialog = true },
                containerColor = NeonCyan,
                contentColor = ObsidianVoid,
                modifier = Modifier.padding(bottom = 74.dp).testTag("add_tx_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Record Entry")
            }
        },
        modifier = modifier
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Financial Tracker", style = MaterialTheme.typography.headlineMedium, color = NeonCyan)
            Text(
                "Recorded cash flow is separated from user-entered verified Profit/Loss.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )

            // Cash Flow Card
            RgbNeonBorderCard(modifier = Modifier.fillMaxWidth()) {
                Text("RECORDED CASH FLOW BALANCE", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                AnimatedMoneyCounter(
                    amount = summary.netCashFlowBalance,
                    color = if (summary.netCashFlowBalance >= 0) NeonCyan else NeonCrimson
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    FinMiniStat("Deposits", summary.totalDeposits, NeonEmerald)
                    FinMiniStat("Withdrawals", summary.totalWithdrawals, NeonPink)
                    FinMiniStat("Income", summary.totalIncome, NeonCyan)
                    FinMiniStat("Expenses", summary.totalExpenses, NeonAmber)
                }
            }

            // Verified P&L Card
            RgbNeonBorderCard(
                modifier = Modifier.fillMaxWidth(),
                animateBorder = false,
                accentColors = listOf(NeonEmerald, NeonBlue)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("USER-ENTERED VERIFIED P&L", style = MaterialTheme.typography.labelSmall, color = NeonEmerald)
                    NeonStatusChip("VERIFIED P&L", NeonEmerald)
                }
                Spacer(modifier = Modifier.height(4.dp))
                AnimatedMoneyCounter(
                    amount = summary.netVerifiedProfitLoss,
                    color = if (summary.netVerifiedProfitLoss >= 0) NeonEmerald else NeonCrimson
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = String.format(
                        Locale.US,
                        "Profit Entries: $%,.2f   |   Loss Entries: $%,.2f",
                        summary.userEnteredProfit,
                        summary.userEnteredLoss
                    ),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    color = TextSecondary
                )
            }

            // Chart
            RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
                FinancialCashFlowChart(
                    depositsAndIncome = summary.totalDeposits + summary.totalIncome,
                    withdrawalsAndExpenses = summary.totalWithdrawals + summary.totalExpenses,
                    verifiedNetPnl = summary.netVerifiedProfitLoss
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                NeonGlowButton(
                    text = "Full Ledger",
                    onClick = onOpenHistory,
                    modifier = Modifier.weight(1f),
                    containerColor = NeonBlue,
                    contentColor = TextPrimary,
                    testTag = "open_tx_history_button"
                )
                NeonGlowButton(
                    text = "Monthly / Yearly",
                    onClick = onOpenReports,
                    modifier = Modifier.weight(1f),
                    containerColor = NeonPurple,
                    contentColor = TextPrimary,
                    testTag = "open_reports_button"
                )
            }

            // Recent entries preview
            if (transactionsState is UiState.Success && transactionsState.data.isNotEmpty()) {
                Text("RECENT ENTRIES", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                transactionsState.data.take(4).forEach { tx ->
                    TransactionCard(tx = tx, onDelete = null)
                }
            }
            Spacer(modifier = Modifier.height(90.dp))
        }
    }

    if (showAddDialog) {
        AddTransactionDialog(
            accounts = accounts,
            onDismiss = { showAddDialog = false },
            onSave = { type, amount, desc, dateMillis, accId, accName ->
                showAddDialog = false
                onAddTransaction(type, amount, desc, dateMillis, accId, accName)
            }
        )
    }
}

@Composable
private fun FinMiniStat(label: String, value: Double, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(
            text = String.format(Locale.US, "$%,.0f", value),
            style = MaterialTheme.typography.labelLarge.copy(fontFamily = JetBrainsMonoFontFamily),
            color = color
        )
    }
}

// Screen 10: Transaction History
@Composable
fun TransactionHistoryScreen(
    transactionsState: UiState<List<FinancialTransaction>>,
    onDeleteTransaction: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var search by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf<TransactionType?>(null) }
    var dateRangeDays by remember { mutableStateOf<Int?>(null) } // null = All, 1 = Today, 7, 30
    var deletingTx by remember { mutableStateOf<FinancialTransaction?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = NeonCyan)
            }
            Text("Transaction History", style = MaterialTheme.typography.headlineMedium, color = NeonBlue)
        }
        Spacer(modifier = Modifier.height(8.dp))
        NeonSearchBar(
            query = search,
            onQueryChange = { search = it },
            placeholder = "Search ID, description, or account..."
        )
        Spacer(modifier = Modifier.height(8.dp))

        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ranges = listOf(null to "All Dates", 1 to "Today", 7 to "7 Days", 30 to "30 Days")
            items(ranges) { (days, label) ->
                FilterChip(
                    selected = dateRangeDays == days,
                    onClick = { dateRangeDays = days },
                    label = { Text(label) }
                )
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            item {
                FilterChip(selected = typeFilter == null, onClick = { typeFilter = null }, label = { Text("All Types") })
            }
            items(TransactionType.entries) { t ->
                FilterChip(
                    selected = typeFilter == t,
                    onClick = { typeFilter = if (typeFilter == t) null else t },
                    label = { Text(t.label) }
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))

        when (transactionsState) {
            UiState.Loading -> CircularProgressIndicator(color = NeonCyan)
            is UiState.Error -> Text(transactionsState.message, color = NeonCrimson)
            is UiState.Success -> {
                val now = System.currentTimeMillis()
                val cutoff = dateRangeDays?.let { now - it * 86_400_000L } ?: 0L
                val filtered = transactionsState.data.filter { tx ->
                    (typeFilter == null || tx.typeEnum == typeFilter) &&
                        (tx.dateMillis >= cutoff) &&
                        (search.isBlank() ||
                            tx.description.contains(search, true) ||
                            tx.transactionId.contains(search, true) ||
                            (tx.associatedAccountName?.contains(search, true) == true))
                }
                if (filtered.isEmpty()) {
                    NeonEmptyState(
                        icon = Icons.Default.History,
                        title = "No Transactions Found",
                        subtitle = "Record deposits, withdrawals, income, expenses, or daily P&L entries."
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filtered, key = { it.transactionId }) { tx ->
                            TransactionCard(tx = tx, onDelete = { deletingTx = tx })
                        }
                    }
                }
            }
        }
    }

    deletingTx?.let { tx ->
        AlertDialog(
            onDismissRequest = { deletingTx = null },
            title = { Text("Delete Transaction?") },
            text = { Text("Delete ${tx.typeEnum.label} (${tx.description})?") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteTransaction(tx.transactionId)
                    deletingTx = null
                }) { Text("Delete", color = NeonCrimson) }
            },
            dismissButton = { TextButton(onClick = { deletingTx = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun TransactionCard(tx: FinancialTransaction, onDelete: (() -> Unit)?) {
    val color = when (tx.typeEnum) {
        TransactionType.DEPOSIT, TransactionType.INCOME -> NeonCyan
        TransactionType.WITHDRAWAL, TransactionType.EXPENSE -> NeonPink
        TransactionType.PROFIT_ENTRY -> NeonEmerald
        TransactionType.LOSS_ENTRY -> NeonCrimson
    }
    val dateStr = remember(tx.dateMillis) {
        SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(tx.dateMillis))
    }
    RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NeonStatusChip(label = tx.typeEnum.label, color = color)
            Text(
                text = String.format(Locale.US, "%s$%,.2f", if (tx.typeEnum.isCashInflow) "+" else "-", tx.amount),
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                color = color
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(tx.description, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("ID: ${tx.transactionId.take(12)} • $dateStr", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                tx.associatedAccountName?.let {
                    Text("Account: $it", style = MaterialTheme.typography.bodyMedium, color = NeonPurple)
                }
            }
            if (onDelete != null) {
                IconButton(onClick = onDelete) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete Transaction", tint = NeonPink)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddTransactionDialog(
    accounts: List<GamingAccount>,
    onDismiss: () -> Unit,
    onSave: (TransactionType, Double, String, Long, String?, String?) -> Unit
) {
    var selectedType by remember { mutableStateOf(TransactionType.DEPOSIT) }
    var amountStr by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var selectedAccount by remember { mutableStateOf<GamingAccount?>(null) }

    val parsedAmount = amountStr.toDoubleOrNull()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Record Financial Entry") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text("Entry Type", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TransactionType.entries.forEach { t ->
                        FilterChip(selected = selectedType == t, onClick = { selectedType = t }, label = { Text(t.label) })
                    }
                }
                OutlinedTextField(
                    value = amountStr,
                    onValueChange = { amountStr = it },
                    label = { Text("Amount (USD) *") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Description *") },
                    singleLine = true
                )
                if (accounts.isNotEmpty()) {
                    Text("Associated Account (Optional)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            FilterChip(selected = selectedAccount == null, onClick = { selectedAccount = null }, label = { Text("None") })
                        }
                        items(accounts) { acc ->
                            FilterChip(
                                selected = selectedAccount?.id == acc.id,
                                onClick = { selectedAccount = acc },
                                label = { Text("${acc.serialNumber} ${acc.accountName}") }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = parsedAmount != null && parsedAmount > 0.0 && description.isNotBlank(),
                onClick = {
                    onSave(
                        selectedType,
                        parsedAmount!!,
                        description,
                        System.currentTimeMillis(),
                        selectedAccount?.id,
                        selectedAccount?.accountName
                    )
                }
            ) { Text("Record", color = NeonCyan) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

// Screen 11: Reports (Monthly, Yearly, Daily Email Report & CSV/JSON Export)
@Composable
fun ReportsScreen(
    profile: UserProfile?,
    transactionsState: UiState<List<FinancialTransaction>>,
    summary: FinancialSummary,
    onSendDailyReport: (String) -> Unit,
    onGenerateExport: suspend (Boolean) -> Result<String>,
    onToast: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isMonthly by remember { mutableStateOf(true) }
    var recipientEmail by remember(profile) { mutableStateOf(profile?.reportEmail ?: profile?.email ?: "") }

    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val content = onGenerateExport(true).getOrElse {
                    onToast(it.message ?: "Export failed"); return@launch
                }
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                }.onSuccess { onToast("CSV report exported.") }.onFailure { onToast("Write error: ${it.message}") }
            }
        }
    }
    val jsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val content = onGenerateExport(false).getOrElse {
                    onToast(it.message ?: "Export failed"); return@launch
                }
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                }.onSuccess { onToast("JSON vault export saved.") }.onFailure { onToast("Write error: ${it.message}") }
            }
        }
    }

    val allTx = (transactionsState as? UiState.Success)?.data ?: emptyList()
    val periodStats = remember(allTx, isMonthly) {
        val cal = Calendar.getInstance()
        val currentYear = cal.get(Calendar.YEAR)
        val currentMonth = cal.get(Calendar.MONTH)
        val filtered = allTx.filter { tx ->
            val c = Calendar.getInstance().apply { timeInMillis = tx.dateMillis }
            if (isMonthly) c.get(Calendar.YEAR) == currentYear && c.get(Calendar.MONTH) == currentMonth
            else c.get(Calendar.YEAR) == currentYear
        }
        val dep = filtered.filter { it.typeEnum == TransactionType.DEPOSIT }.sumOf { it.amount }
        val wd = filtered.filter { it.typeEnum == TransactionType.WITHDRAWAL }.sumOf { it.amount }
        val inc = filtered.filter { it.typeEnum == TransactionType.INCOME }.sumOf { it.amount }
        val exp = filtered.filter { it.typeEnum == TransactionType.EXPENSE }.sumOf { it.amount }
        val pnl = filtered.filter { it.typeEnum == TransactionType.PROFIT_ENTRY }.sumOf { it.amount } -
            filtered.filter { it.typeEnum == TransactionType.LOSS_ENTRY }.sumOf { it.amount }
        listOf(dep, wd, inc, exp, pnl)
    }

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
            Text("Reports & Analytics", style = MaterialTheme.typography.headlineMedium, color = NeonPurple)
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = isMonthly, onClick = { isMonthly = true }, label = { Text("This Month") })
            FilterChip(selected = !isMonthly, onClick = { isMonthly = false }, label = { Text("This Year") })
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth()) {
            Text(
                if (isMonthly) "MONTHLY PERFORMANCE" else "YEARLY PERFORMANCE",
                style = MaterialTheme.typography.labelSmall,
                color = NeonCyan
            )
            Spacer(modifier = Modifier.height(8.dp))
            ReportLine("Deposits", periodStats[0], NeonEmerald)
            ReportLine("Withdrawals", periodStats[1], NeonPink)
            ReportLine("Daily Income", periodStats[2], NeonCyan)
            ReportLine("Daily Expenses", periodStats[3], NeonAmber)
            ReportLine("User-Entered Net P&L", periodStats[4], if (periodStats[4] >= 0) NeonEmerald else NeonCrimson)
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
            FinancialCashFlowChart(
                depositsAndIncome = summary.totalDeposits + summary.totalIncome,
                withdrawalsAndExpenses = summary.totalWithdrawals + summary.totalExpenses,
                verifiedNetPnl = summary.netVerifiedProfitLoss
            )
        }

        RgbNeonBorderCard(modifier = Modifier.fillMaxWidth(), animateBorder = false) {
            Text("DAILY EMAIL REPORT (CLOUD FUNCTION)", style = MaterialTheme.typography.labelSmall, color = NeonPurple)
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "Dispatches total deposits, withdrawals, user-entered P&L, transaction count, and account summary via server-side Cloud Function.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = recipientEmail,
                onValueChange = { recipientEmail = it },
                label = { Text("Recipient Email") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(10.dp))
            NeonGlowButton(
                text = "Send Daily Financial Report Now",
                icon = Icons.Default.Email,
                onClick = { onSendDailyReport(recipientEmail) },
                containerColor = NeonPurple,
                contentColor = TextPrimary,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { csvLauncher.launch("neon_vault_export.csv") },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Download, contentDescription = null, tint = NeonCyan)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export CSV", color = NeonCyan)
            }
            OutlinedButton(
                onClick = { jsonLauncher.launch("neon_vault_export.json") },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Download, contentDescription = null, tint = NeonPink)
                Spacer(modifier = Modifier.width(6.dp))
                Text("Export JSON", color = NeonPink)
            }
        }
        Spacer(modifier = Modifier.height(90.dp))
    }
}

@Composable
private fun ReportLine(label: String, value: Double, color: Color) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, color = TextPrimary)
        Text(
            String.format(Locale.US, "$%,.2f", value),
            style = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily),
            color = color
        )
    }
}

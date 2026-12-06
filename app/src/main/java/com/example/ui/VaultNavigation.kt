package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Gamepad
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.data.remote.VaultRepository
import com.example.domain.PhoneStats
import com.example.domain.UiState
import com.example.security.CryptoManager
import com.example.security.PinSecurityManager
import com.example.ui.components.AnimatedRgbBackground
import com.example.ui.components.NavBarItem
import com.example.ui.components.NeonCustomBottomBar
import com.example.ui.screens.AccountManagerScreen
import com.example.ui.screens.CloudBackupScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.EmailInboxScreen
import com.example.ui.screens.EmailLoginScreen
import com.example.ui.screens.EmailManagerScreen
import com.example.ui.screens.FinancialTrackerScreen
import com.example.ui.screens.GoogleLoginScreen
import com.example.ui.screens.PhoneInboxScreen
import com.example.ui.screens.PhoneManagerScreen
import com.example.ui.screens.PinSetupScreen
import com.example.ui.screens.ReportsScreen
import com.example.ui.screens.SecurityCenterScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashScreen
import com.example.ui.screens.TransactionHistoryScreen
import com.example.ui.screens.signOutVault
import com.example.ui.theme.CyberSurface
import com.example.ui.theme.NeonCyan
import com.example.ui.theme.TextSecondary
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore

@Composable
fun AppContent() {
    var showSplash by remember { mutableStateOf(true) }
    var showEmailAuthScreen by remember { mutableStateOf(false) }
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose { Firebase.auth.removeAuthStateListener(listener) }
    }

    when {
        showSplash -> {
            SplashScreen(
                onFinished = { signedIn ->
                    showSplash = false
                    if (signedIn) currentUser = Firebase.auth.currentUser
                }
            )
        }
        currentUser == null -> {
            if (showEmailAuthScreen) {
                EmailLoginScreen(
                    onBack = { showEmailAuthScreen = false },
                    onAuthSuccess = {
                        showEmailAuthScreen = false
                        currentUser = Firebase.auth.currentUser
                    }
                )
            } else {
                GoogleLoginScreen(
                    onAuthSuccess = { currentUser = Firebase.auth.currentUser },
                    onOpenEmailLogin = { showEmailAuthScreen = true }
                )
            }
        }
        else -> {
            val uid = currentUser!!.uid
            key(uid) {
                AuthenticatedVaultShell(currentUserId = uid)
            }
        }
    }
}

@Composable
private fun AuthenticatedVaultShell(currentUserId: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }

    val viewModel: VaultViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                val databaseId = app.getString(R.string.firestore_database_id)
                val db = FirebaseFirestore.getInstance(databaseId)
                val crypto = CryptoManager()
                val repo = VaultRepository(app, db, Firebase.auth, crypto)
                val pinMgr = PinSecurityManager(app, crypto)
                VaultViewModel(repo, pinMgr, crypto, currentUserId, app)
            }
        }
    )

    val isUnlocked by viewModel.isUnlocked.collectAsStateWithLifecycle()
    val securityState by viewModel.securityState.collectAsStateWithLifecycle()
    val pinError by viewModel.pinError.collectAsStateWithLifecycle()
    val toastMsg by viewModel.toastMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toastMsg) {
        toastMsg?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeToast()
        }
    }

    if (!isUnlocked && securityState.pinConfigured) {
        PinSetupScreen(
            isConfiguredMode = true,
            biometricEnabled = securityState.biometricEnabled,
            errorMessage = pinError,
            lockoutRemainingSeconds = if (securityState.isLockedOut()) securityState.remainingLockoutSeconds() else 0L,
            onPinSubmit = { pin, _ -> viewModel.verifyPin(pin) },
            onBiometricUnlock = { viewModel.unlockWithBiometric() }
        )
        return
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: "dashboard"

    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val accountsState by viewModel.accountsState.collectAsStateWithLifecycle()
    val emailsState by viewModel.emailsState.collectAsStateWithLifecycle()
    val phonePageState by viewModel.phonePageState.collectAsStateWithLifecycle()
    val otpSession by viewModel.otpSession.collectAsStateWithLifecycle()
    val transactionsState by viewModel.transactionsState.collectAsStateWithLifecycle()
    val financialSummary by viewModel.financialSummary.collectAsStateWithLifecycle()
    val backupsState by viewModel.backupsState.collectAsStateWithLifecycle()
    val auditLogsState by viewModel.auditLogsState.collectAsStateWithLifecycle()
    val emailInboxState by viewModel.emailInboxState.collectAsStateWithLifecycle()
    val phoneInboxState by viewModel.phoneInboxState.collectAsStateWithLifecycle()

    val accountsList = (accountsState as? UiState.Success)?.data ?: emptyList()
    val emailsList = (emailsState as? UiState.Success)?.data ?: emptyList()

    val primaryNavItems = remember {
        listOf(
            NavBarItem("dashboard", "Home", Icons.Default.Dashboard),
            NavBarItem("accounts", "Accounts", Icons.Default.Gamepad),
            NavBarItem("emails", "Emails", Icons.Default.Email),
            NavBarItem("phones", "Phones", Icons.Default.PhoneAndroid),
            NavBarItem("finance", "Finance", Icons.Default.AccountBalanceWallet)
        )
    }

    val isExpandedWidth = LocalConfiguration.current.screenWidthDp >= 720
    val showBottomBar = currentRoute in primaryNavItems.map { it.route } && !isExpandedWidth

    fun navigateSingleTop(route: String) {
        navController.navigate(route) {
            launchSingleTop = true
            restoreState = true
        }
    }

    AnimatedRgbBackground {
        Scaffold(
            containerColor = Color.Transparent,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (showBottomBar) {
                    NeonCustomBottomBar(
                        items = primaryNavItems,
                        currentRoute = currentRoute,
                        onNavigate = ::navigateSingleTop
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isExpandedWidth) {
                    NavigationRail(containerColor = CyberSurface) {
                        primaryNavItems.forEach { item ->
                            NavigationRailItem(
                                selected = currentRoute == item.route,
                                onClick = { navigateSingleTop(item.route) },
                                icon = {
                                    Icon(
                                        item.icon,
                                        contentDescription = item.label,
                                        tint = if (currentRoute == item.route) NeonCyan else TextSecondary
                                    )
                                },
                                label = { Text(item.label) }
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(navController = navController, startDestination = "dashboard") {
                        composable("dashboard") {
                            DashboardScreen(
                                profile = profile,
                                accountsCount = accountsList.size,
                                emailsCount = emailsList.size,
                                phoneStats = phonePageState.stats.takeIf { it.totalNumbers > 0 }
                                    ?: PhoneStats(totalNumbers = phonePageState.items.size),
                                financialSummary = financialSummary,
                                auditLogs = (auditLogsState as? UiState.Success)?.data ?: emptyList(),
                                onNavigate = ::navigateSingleTop,
                                onLockVault = {
                                    if (securityState.pinConfigured) viewModel.lockVaultNow()
                                    else navigateSingleTop("pin_setup")
                                }
                            )
                        }
                        composable("accounts") {
                            AccountManagerScreen(
                                state = accountsState,
                                onAddAccount = viewModel::addAccount,
                                onUpdateAccount = viewModel::updateAccount,
                                onDeleteAccount = viewModel::deleteAccount,
                                onCopied = viewModel::showMessage
                            )
                        }
                        composable("emails") {
                            EmailManagerScreen(
                                state = emailsState,
                                onAddEmail = viewModel::addEmail,
                                onUpdateEmail = viewModel::updateEmail,
                                onDeleteEmail = viewModel::deleteEmail,
                                onOpenInbox = { em ->
                                    viewModel.openEmailInbox(em.id)
                                    navController.navigate("email_inbox/${em.id}") {
                                        launchSingleTop = true
                                    }
                                },
                                onCopied = viewModel::showMessage
                            )
                        }
                        composable("email_inbox/{emailId}") { backStackEntry ->
                            val emailId = backStackEntry.arguments?.getString("emailId").orEmpty()
                            LaunchedEffect(emailId) {
                                if (emailId.isNotBlank()) viewModel.openEmailInbox(emailId)
                            }
                            val emailRecord = emailsList.firstOrNull { it.id == emailId }
                            EmailInboxScreen(
                                emailRecord = emailRecord,
                                messagesState = emailInboxState,
                                onSendEmail = viewModel::sendEmailMessage,
                                onLogReceived = viewModel::logReceivedEmailMessage,
                                onToggleRead = viewModel::toggleEmailMessageRead,
                                onToggleStar = viewModel::toggleEmailMessageStar,
                                onDeleteMessage = viewModel::deleteEmailMessage,
                                onCopied = viewModel::showMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("phones") {
                            PhoneManagerScreen(
                                pageState = phonePageState,
                                otpSession = otpSession,
                                onLoadMore = { viewModel.refreshPhones(reset = false) },
                                onToggleSort = { viewModel.refreshPhones(reset = true, sortAscending = !phonePageState.sortAscending) },
                                onAddPhone = viewModel::addPhoneAndMaybeVerify,
                                onEditPhone = viewModel::editPhone,
                                onStartOtp = viewModel::beginPhoneVerification,
                                onSubmitOtp = viewModel::submitOtp,
                                onDismissOtp = viewModel::dismissOtpSession,
                                onRevokePhone = viewModel::revokePhone,
                                onDeletePhone = viewModel::deletePhone,
                                onOpenInbox = { ph ->
                                    viewModel.openPhoneInbox(ph.phoneId)
                                    navController.navigate("phone_inbox/${ph.phoneId}") {
                                        launchSingleTop = true
                                    }
                                },
                                onCopied = viewModel::showMessage
                            )
                        }
                        composable("phone_inbox/{phoneId}") { backStackEntry ->
                            val phoneId = backStackEntry.arguments?.getString("phoneId").orEmpty()
                            LaunchedEffect(phoneId) {
                                if (phoneId.isNotBlank()) viewModel.openPhoneInbox(phoneId)
                            }
                            val phoneRecord = phonePageState.items.firstOrNull { it.phoneId == phoneId }
                            PhoneInboxScreen(
                                phoneRecord = phoneRecord,
                                messagesState = phoneInboxState,
                                onSendSms = viewModel::sendPhoneMessage,
                                onLogReceived = viewModel::logReceivedPhoneMessage,
                                onToggleRead = viewModel::togglePhoneMessageRead,
                                onToggleStar = viewModel::togglePhoneMessageStar,
                                onDeleteMessage = viewModel::deletePhoneMessage,
                                onCopied = viewModel::showMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("finance") {
                            FinancialTrackerScreen(
                                summary = financialSummary,
                                transactionsState = transactionsState,
                                accounts = accountsList,
                                onAddTransaction = viewModel::addTransaction,
                                onOpenHistory = { navigateSingleTop("history") },
                                onOpenReports = { navigateSingleTop("reports") }
                            )
                        }
                        composable("history") {
                            TransactionHistoryScreen(
                                transactionsState = transactionsState,
                                onDeleteTransaction = viewModel::deleteTransaction,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("reports") {
                            ReportsScreen(
                                profile = profile,
                                transactionsState = transactionsState,
                                summary = financialSummary,
                                onSendDailyReport = viewModel::sendDailyReportNow,
                                onGenerateExport = viewModel::generateExportContent,
                                onToast = viewModel::showMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("backup") {
                            CloudBackupScreen(
                                backupsState = backupsState,
                                autoBackupEnabled = profile?.autoBackupEnabled ?: true,
                                onCreateBackup = viewModel::createEncryptedBackup,
                                onVerifyBackup = viewModel::verifyBackup,
                                onRestoreBackup = viewModel::restoreBackup,
                                onGenerateExport = viewModel::generateExportContent,
                                onToast = viewModel::showMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("settings") {
                            SettingsScreen(
                                profile = profile,
                                securityState = securityState,
                                onSaveSettings = viewModel::saveSettings,
                                onAutoLockChange = viewModel::setAutoLockMinutes,
                                onSignOut = {
                                    signOutVault(credentialManager, scope)
                                },
                                onPurgeAllData = {
                                    viewModel.purgeAllData {
                                        signOutVault(credentialManager, scope)
                                    }
                                },
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("security") {
                            SecurityCenterScreen(
                                securityState = securityState,
                                hardwareKeystoreActive = viewModel.isHardwareKeystoreActive(),
                                auditLogsState = auditLogsState,
                                onOpenPinSetup = { navigateSingleTop("pin_setup") },
                                onToggleBiometric = viewModel::setBiometricEnabled,
                                onBack = { navController.popBackStack() }
                            )
                        }
                        composable("pin_setup") {
                            PinSetupScreen(
                                isConfiguredMode = false,
                                biometricEnabled = securityState.biometricEnabled,
                                errorMessage = pinError,
                                lockoutRemainingSeconds = 0L,
                                onPinSubmit = { pin, bio ->
                                    viewModel.setupPin(pin, bio)
                                    navController.popBackStack()
                                },
                                onBiometricUnlock = {},
                                onCancelSetup = { navController.popBackStack() }
                            )
                        }
                    }
                }
            }
        }
    }
}

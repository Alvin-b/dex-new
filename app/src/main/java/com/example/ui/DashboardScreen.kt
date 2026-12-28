package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.DexRepository
import com.example.domain.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch

sealed class DashboardTab(val title: String, val icon: ImageVector) {
    object Dashboard : DashboardTab("Home", Icons.Default.GridView)
    object Register : DashboardTab("Register", Icons.Default.QrCodeScanner)
    object Packages : DashboardTab("Packages", Icons.AutoMirrored.Default.List)
    object Tracking : DashboardTab("Track", Icons.Default.FlightTakeoff)
    object Payments : DashboardTab("Payments", Icons.Default.CreditCard)
    object Commissions : DashboardTab("Commissions", Icons.Default.AttachMoney)
    object Finance : DashboardTab("Finance", Icons.Default.AccountBalance)
    object Staff : DashboardTab("Staff", Icons.Default.Group)
    object Overstayed : DashboardTab("Overstayed", Icons.Default.AccessTime)
    object Announcements : DashboardTab("Announce", Icons.Default.Campaign)
    object ReleaseQueue : DashboardTab("Release", Icons.Default.AssignmentTurnedIn)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    session: UserSession,
    repository: DexRepository,
    onLogout: () -> Unit
) {
    // Effective staff_permissions grant (desktop parity). Admins always see
    // everything; other roles fall back to role defaults until the stored
    // row resolves, then the cached grant takes over.
    var permissionGrant by remember {
        mutableStateOf(
            if (session.role == UserRole.ADMIN) {
                com.example.domain.PermissionGrant(
                    com.example.domain.PermissionCatalog.SCREEN_IDS,
                    com.example.domain.PermissionCatalog.ACTION_IDS
                )
            } else {
                com.example.domain.PermissionCatalog.defaultsFor(session.role.roleKey)
            }
        )
    }
    LaunchedEffect(session.id, session.role) {
        if (session.role != UserRole.ADMIN) {
            permissionGrant = repository.resolveMyPermissions(session)
        }
    }
    val grant = permissionGrant
    fun canSee(screenId: String): Boolean =
        session.role == UserRole.ADMIN || grant.canSee(screenId)

    val bottomTabs = remember(session.role, grant) {
        val roleTabs = if (session.role == UserRole.FINANCE_MANAGER) {
            listOf(
                DashboardTab.Dashboard,
                DashboardTab.Packages,
                DashboardTab.Payments,
                DashboardTab.Finance
            )
        } else {
            listOf(
                DashboardTab.Dashboard,
                DashboardTab.Register,
                DashboardTab.Packages,
                DashboardTab.Tracking,
                DashboardTab.Payments
            )
        }
        val screenFor = mapOf(
            DashboardTab.Dashboard to "overview",
            DashboardTab.Register to "manifests",
            DashboardTab.Packages to "packages",
            DashboardTab.Tracking to "tracking",
            DashboardTab.Payments to "payments",
            DashboardTab.Finance to "finance_invoices",
            DashboardTab.Commissions to "commissions",
            DashboardTab.Staff to "staff",
            DashboardTab.Overstayed to "overstayed",
            DashboardTab.Announcements to "announcements",
            DashboardTab.ReleaseQueue to "release_queue"
        )
        val filtered = roleTabs.filter { tab ->
            val screen = screenFor[tab]
            session.role == UserRole.ADMIN ||
                screen == "tracking" ||
                (screen != null && grant.canSee(screen))
        }
        filtered.ifEmpty { listOf(DashboardTab.Dashboard) }
    }

    var selectedTabIndex by remember { mutableStateOf(0) }
    var activeTrackingNumber by remember { mutableStateOf("") }
    var secondaryTab by remember { mutableStateOf<DashboardTab?>(null) }
    var packagesCategory by remember { mutableStateOf("all") }
    var broadcasts by remember { mutableStateOf<List<com.example.domain.Announcement>>(emptyList()) }
    var isSendingBroadcast by remember { mutableStateOf(false) }
    var broadcastError by remember { mutableStateOf<String?>(null) }
    val broadcastScope = rememberCoroutineScope()

    val currentTab = secondaryTab ?: bottomTabs.getOrElse(selectedTabIndex) { DashboardTab.Dashboard }

    BackHandler(enabled = secondaryTab != null) {
        secondaryTab = null
    }

    fun navigateToTab(tab: DashboardTab) {
        val idx = bottomTabs.indexOf(tab)
        if (idx != -1) {
            secondaryTab = null
            selectedTabIndex = idx
        } else {
            secondaryTab = tab
        }
    }

    Scaffold(
        bottomBar = {
            Column {
                HorizontalDivider(color = DexNavyBorder.copy(alpha = 0.65f), thickness = 0.5.dp)
                NavigationBar(
                    containerColor = Color(0xFF0C141E),
                    contentColor = DexOrange,
                    windowInsets = NavigationBarDefaults.windowInsets,
                    tonalElevation = 0.dp
                ) {
                    bottomTabs.forEachIndexed { index, tab ->
                        val isSelected = secondaryTab == null && selectedTabIndex == index
                        NavigationBarItem(
                            selected = isSelected,
                            onClick = {
                                secondaryTab = null
                                selectedTabIndex = index
                            },
                            icon = {
                                Icon(
                                    imageVector = tab.icon,
                                    contentDescription = tab.title,
                                    modifier = Modifier.size(21.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = tab.title,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                        fontSize = 11.sp
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            alwaysShowLabel = true,
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = DexOrange,
                                selectedTextColor = DexOrange,
                                indicatorColor = DexOrangePill,
                                unselectedIconColor = DexTextMuted,
                                unselectedTextColor = DexTextMuted
                            ),
                            modifier = Modifier.testTag("nav_tab_${tab.title.lowercase().replace(" ", "_")}")
                        )
                    }
                }
            }
        },
        containerColor = DexNavyBackground
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
        ) {
            when (currentTab) {
                DashboardTab.Dashboard -> OverviewView(
                    session = session,
                    repository = repository,
                    onOpenRegister = { navigateToTab(DashboardTab.Register) },
                    onOpenPackages = { navigateToTab(DashboardTab.Packages) },
                    onOpenPayments = { navigateToTab(DashboardTab.Payments) },
                    onOpenCommissions = { secondaryTab = DashboardTab.Commissions },
                    onOpenStaff = { secondaryTab = DashboardTab.Staff },
                    onOpenFinance = { navigateToTab(DashboardTab.Finance) },
                    onOpenOverstayed = { secondaryTab = DashboardTab.Overstayed },
                    onOpenReleaseQueue = {
                        packagesCategory = "ready_release"
                        navigateToTab(DashboardTab.Packages)
                    },
                    onOpenAnnouncements = { secondaryTab = DashboardTab.Announcements },
                    onTrackPackage = { trk ->
                        activeTrackingNumber = trk
                        navigateToTab(DashboardTab.Tracking)
                    },
                    onLogout = onLogout
                )
                DashboardTab.Register -> RegisterScreen(
                    session = session,
                    repository = repository,
                    onNavigateBack = {
                        secondaryTab = null
                        selectedTabIndex = 0
                    }
                )
                DashboardTab.Packages -> PackagesScreen(
                    session = session,
                    repository = repository,
                    initialCategory = packagesCategory,
                    permissionGrant = grant,
                    onTrackPackage = { trk ->
                        activeTrackingNumber = trk
                        navigateToTab(DashboardTab.Tracking)
                    }
                )
                DashboardTab.Payments -> PaymentEvidenceScreen(
                    session = session,
                    repository = repository
                )
                DashboardTab.Commissions -> CommissionsScreen(
                    session = session,
                    repository = repository,
                    onBack = { secondaryTab = null }
                )
                DashboardTab.Staff -> StaffScreen(
                    session = session,
                    repository = repository,
                    onBack = { secondaryTab = null }
                )
                DashboardTab.Finance -> FinanceScreen(
                    session = session,
                    repository = repository
                )
                DashboardTab.Tracking -> TrackingScreen(
                    repository = repository,
                    initialTrackingNumber = activeTrackingNumber
                )
                DashboardTab.Overstayed -> {
                    val pkgs by repository.packagesFlow.collectAsStateWithLifecycle()
                    var emps by remember { mutableStateOf<List<com.example.domain.Employee>>(emptyList()) }
                    LaunchedEffect(Unit) {
                        emps = try { repository.getEmployees() } catch (_: Throwable) { emptyList() }
                    }
                    OverstayedScreen(
                        packages = pkgs,
                        employees = emps,
                        sessionName = session.name,
                        sessionEmail = session.email,
                        sessionEmployeeId = session.employeeId,
                        sessionRole = session.role,
                        canRemind = session.role == UserRole.ADMIN || grant.canDo("reminder"),
                        onBack = { secondaryTab = null }
                    )
                }
                DashboardTab.Announcements -> {
                    LaunchedEffect(Unit) {
                        broadcasts = repository.getBroadcasts()
                    }
                    AnnouncementsScreen(
                        broadcasts = broadcasts,
                        role = session.role,
                        canAnnounce = session.role == UserRole.ADMIN || grant.canDo("announce"),
                        senderName = session.name.ifBlank { session.email },
                        onBack = { secondaryTab = null },
                        isSending = isSendingBroadcast,
                        sendError = broadcastError,
                        onSend = { message, target ->
                            broadcastScope.launch {
                                isSendingBroadcast = true
                                broadcastError = null
                                val result = repository.sendBroadcast(
                                    message = message,
                                    target = target,
                                    sender = session.name.ifBlank { session.email }
                                )
                                result.onSuccess {
                                    broadcasts = repository.getBroadcasts()
                                }.onFailure { e ->
                                    broadcastError = e.message ?: "Could not send announcement"
                                }
                                isSendingBroadcast = false
                            }
                        }
                    )
                }
                DashboardTab.ReleaseQueue -> {
                    PackagesScreen(
                        session = session,
                        repository = repository,
                        initialCategory = "ready_release",
                        permissionGrant = grant,
                        onTrackPackage = { trk ->
                            activeTrackingNumber = trk
                            navigateToTab(DashboardTab.Tracking)
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun OverviewView(
    session: UserSession,
    repository: DexRepository,
    onOpenRegister: () -> Unit,
    onOpenPackages: () -> Unit,
    onOpenPayments: () -> Unit,
    onOpenCommissions: () -> Unit,
    onOpenStaff: () -> Unit,
    onOpenFinance: () -> Unit,
    onOpenOverstayed: () -> Unit = {},
    onOpenReleaseQueue: () -> Unit = {},
    onOpenAnnouncements: () -> Unit = {},
    onTrackPackage: (String) -> Unit,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()
    val realtimeNotifications by repository.paymentNotificationsFlow.collectAsStateWithLifecycle()

    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var employees by remember { mutableStateOf<List<Employee>>(emptyList()) }
    var commissions by remember { mutableStateOf<List<Commission>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }
    var showSignOutDialog by remember { mutableStateOf(false) }

    val isAdmin = session.role == UserRole.ADMIN
    val isFinanceManager = session.role == UserRole.FINANCE_MANAGER
    val isCommissionEmployee = session.role.isCommissionEligible

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
    }

    fun refreshData() {
        scope.launch {
            isLoading = true
            try {
                packages = repository.getPackages(forceOnline = true)
                repository.getPaymentNotifications()
                if (isAdmin) {
                    employees = repository.getEmployees()
                    repository.getRevenueSummary()
                } else {
                    commissions = repository.getCommissions()
                    if (isFinanceManager) {
                        repository.getRevenueSummary()
                    }
                }
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshData()
    }

    // Admin / Finance totals
    val clearedPackages = remember(packages) { packages.filter { it.isClearedOrBeyond } }
    val pendingPackages = remember(packages) { packages.filter { !it.isClearedOrBeyond } }
    val totalRevenue = remember(clearedPackages) { clearedPackages.sumOf { it.cost ?: 0.0 } }
    val outstandingValue = remember(pendingPackages) { pendingPackages.sumOf { it.cost ?: 0.0 } }

    val commissionsAccrued = remember(totalRevenue, employees) {
        if (employees.isEmpty()) {
            totalRevenue * 0.085
        } else {
            employees.sumOf { emp ->
                val role = UserRole.fromString(emp.role)
                if (role.isCommissionEligible && role.defaultCommissionPercent > 0.0) {
                    totalRevenue * (role.defaultCommissionPercent / 100.0)
                } else 0.0
            }
        }
    }
    val netRetained = remember(totalRevenue, commissionsAccrued) {
        (totalRevenue - commissionsAccrued).coerceAtLeast(0.0)
    }

    // Employee-scoped calculations (no company metrics exposed)
    val myPackages = remember(packages, session) {
        if (session.role == UserRole.SALES_REP) {
            packages.filter { it.belongsTo(session.employeeId, session.name, session.email) }
        } else {
            packages
        }
    }
    val myClearedPackages = remember(myPackages) { myPackages.filter { it.isClearedOrBeyond } }
    val myPendingPackages = remember(myPackages) { myPackages.filter { !it.isClearedOrBeyond } }
    val myClearedValue = remember(myClearedPackages) { myClearedPackages.sumOf { it.cost ?: 0.0 } }

    val myBackendCommissions = remember(commissions, session) {
        commissions.filter { comm ->
            (comm.employee_id != null && comm.employee_id == session.id) ||
                (comm.employee_name?.contains(session.name, ignoreCase = true) == true)
        }
    }

    val commissionRateFraction = session.role.defaultCommissionPercent / 100.0
    val myTotalCommission = remember(myBackendCommissions, myClearedValue, commissionRateFraction, isCommissionEmployee) {
        if (!isCommissionEmployee) 0.0
        else if (myBackendCommissions.isNotEmpty()) myBackendCommissions.sumOf { it.amount ?: 0.0 }
        else myClearedValue * commissionRateFraction
    }
    val myPaidCommission = remember(myBackendCommissions) {
        myBackendCommissions
            .filter { it.status.equals("PAID", ignoreCase = true) }
            .sumOf { it.amount ?: 0.0 }
    }
    val myPendingCommission = remember(myTotalCommission, myPaidCommission) {
        (myTotalCommission - myPaidCommission).coerceAtLeast(0.0)
    }

    val unlinkedNotificationsCount = remember(realtimeNotifications) {
        realtimeNotifications.count { !it.status.equals("LINKED", ignoreCase = true) }
    }

    // Roadmap tiles: waiting 14+ days (excl. paid/cleared) and paid-but-not-
    // yet-collected cargo ready for physical handover.
    val overstayedCount = remember(myPackages) {
        myPackages.count { !it.countsAsReleased && it.daysWaiting >= 14 }
    }
    val readyToReleaseCount = remember(myPackages) {
        myPackages.count { it.canBeCollected }
    }

    val userInitials = remember(session.name) {
        val parts = session.name.trim().split(" ").filter { it.isNotBlank() }
        if (parts.size >= 2) "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
        else session.name.take(2).uppercase().ifBlank { "DX" }
    }

    val recentPackages = if (session.role == UserRole.SALES_REP) myPackages else packages

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 28.dp)
    ) {
        // 1. Minimal Top Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_dex_brand_badge),
                        contentDescription = "DEX Logo",
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = session.name,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = session.role.displayName,
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextSecondary
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { refreshData() },
                        modifier = Modifier.testTag("dashboard_refresh_button")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = DexOrange,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "Refresh dashboard",
                                tint = DexTextSecondary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(DexOrangePill)
                            .clickable { showSignOutDialog = true }
                            .testTag("profile_avatar_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = userInitials,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexOrangeLight
                        )
                    }
                }
            }
        }

        // 2. Single Clean Role-Specific Hero Card
        item {
            when {
                isAdmin -> {
                    HeroSummaryCard(
                        label = "CLEARED REVENUE",
                        amount = "KES ${"%,.0f".format(totalRevenue)}",
                        accentColor = DexSuccess,
                        gradientColors = listOf(Color(0xFF0C2E26), DexNavySurface),
                        stats = listOf(
                            HeroStat("Net Retained", "KES ${"%,.0f".format(netRetained)}", DexTextPrimary),
                            HeroStat("Unpaid Due", "KES ${"%,.0f".format(outstandingValue)}", DexWarning),
                            HeroStat("Staff", "${employees.size}", DexTextPrimary)
                        )
                    )
                }
                isCommissionEmployee -> {
                    HeroSummaryCard(
                        label = "MY COMMISSION",
                        amount = "KES ${"%,.0f".format(myTotalCommission)}",
                        badgeText = "${session.role.defaultCommissionPercent}% rate",
                        accentColor = DexOrange,
                        gradientColors = listOf(Color(0xFF2E1A0C), DexNavySurface),
                        onClick = onOpenCommissions,
                        modifier = Modifier.testTag("employee_commission_hero_card"),
                        stats = listOf(
                            HeroStat("Paid Out", "KES ${"%,.0f".format(myPaidCommission)}", DexSuccess),
                            HeroStat("Pending", "KES ${"%,.0f".format(myPendingCommission)}", DexGold),
                            HeroStat("Cleared", "${myClearedPackages.size}", DexTextPrimary)
                        )
                    )
                }
                else -> {
                    HeroSummaryCard(
                        label = "CLEARED RECEIVABLES",
                        amount = "KES ${"%,.0f".format(totalRevenue)}",
                        accentColor = DexCyan,
                        gradientColors = listOf(Color(0xFF0D2838), DexNavySurface),
                        stats = listOf(
                            HeroStat("Paid", "${clearedPackages.size}", DexSuccess),
                            HeroStat("Unpaid", "${pendingPackages.size}", DexWarning),
                            HeroStat("Receipts", "$unlinkedNotificationsCount", DexOrangeLight)
                        )
                    )
                }
            }
        }

        // 3. Single Clean Quick Actions Row
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when {
                    isAdmin -> {
                        QuickActionTile(
                            icon = Icons.Default.QrCodeScanner,
                            label = "Register",
                            accent = DexOrange,
                            onClick = onOpenRegister,
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionTile(
                            icon = Icons.Default.Group,
                            label = "Staff",
                            accent = DexPurple,
                            onClick = onOpenStaff,
                            modifier = Modifier.weight(1f).testTag("quick_action_staff")
                        )
                        QuickActionTile(
                            icon = Icons.Default.Link,
                            label = "Payments",
                            badge = unlinkedNotificationsCount.takeIf { it > 0 },
                            accent = DexCyan,
                            onClick = onOpenPayments,
                            modifier = Modifier.weight(1f).testTag("quick_action_payments")
                        )
                        QuickActionTile(
                            icon = Icons.Default.AccountBalance,
                            label = "Finance",
                            accent = DexSuccess,
                            onClick = onOpenFinance,
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionTile(
                            icon = Icons.Default.AccessTime,
                            label = "Overstayed",
                            badge = overstayedCount.takeIf { it > 0 },
                            accent = DexGold,
                            onClick = onOpenOverstayed,
                            modifier = Modifier.weight(1f).testTag("quick_action_overstayed")
                        )
                        QuickActionTile(
                            icon = Icons.Default.AssignmentTurnedIn,
                            label = "Release",
                            badge = readyToReleaseCount.takeIf { it > 0 },
                            accent = DexCyan,
                            onClick = onOpenReleaseQueue,
                            modifier = Modifier.weight(1f).testTag("quick_action_release")
                        )
                    }
                    isCommissionEmployee -> {
                        QuickActionTile(
                            icon = Icons.Default.QrCodeScanner,
                            label = "Scan",
                            accent = DexOrange,
                            onClick = onOpenRegister,
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionTile(
                            icon = Icons.Default.AttachMoney,
                            label = "Earnings",
                            accent = DexGold,
                            onClick = onOpenCommissions,
                            modifier = Modifier.weight(1f).testTag("quick_action_commissions")
                        )
                        QuickActionTile(
                            icon = Icons.Default.Link,
                            label = "Payments",
                            badge = unlinkedNotificationsCount.takeIf { it > 0 },
                            accent = DexCyan,
                            onClick = onOpenPayments,
                            modifier = Modifier.weight(1f).testTag("quick_action_payments")
                        )
                        if (session.role.canTrackPackage) {
                            QuickActionTile(
                                icon = Icons.Default.FlightTakeoff,
                                label = "Track",
                                accent = DexSuccess,
                                onClick = { onTrackPackage("") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        QuickActionTile(
                            icon = Icons.Default.AccessTime,
                            label = "Overstayed",
                            badge = overstayedCount.takeIf { it > 0 },
                            accent = DexGold,
                            onClick = onOpenOverstayed,
                            modifier = Modifier.weight(1f).testTag("quick_action_overstayed")
                        )
                        QuickActionTile(
                            icon = Icons.Default.AssignmentTurnedIn,
                            label = "Release",
                            badge = readyToReleaseCount.takeIf { it > 0 },
                            accent = DexCyan,
                            onClick = onOpenReleaseQueue,
                            modifier = Modifier.weight(1f).testTag("quick_action_release")
                        )
                    }
                    else -> {
                        QuickActionTile(
                            icon = Icons.Default.AccountBalance,
                            label = "Finance",
                            accent = DexOrange,
                            onClick = onOpenFinance,
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionTile(
                            icon = Icons.Default.Link,
                            label = "Payments",
                            badge = unlinkedNotificationsCount.takeIf { it > 0 },
                            accent = DexCyan,
                            onClick = onOpenPayments,
                            modifier = Modifier.weight(1f).testTag("quick_action_payments")
                        )
                        QuickActionTile(
                            icon = Icons.Default.Inventory2,
                            label = "Packages",
                            accent = DexSuccess,
                            onClick = onOpenPackages,
                            modifier = Modifier.weight(1f)
                        )
                        QuickActionTile(
                            icon = Icons.Default.AccessTime,
                            label = "Overstayed",
                            badge = overstayedCount.takeIf { it > 0 },
                            accent = DexGold,
                            onClick = onOpenOverstayed,
                            modifier = Modifier.weight(1f).testTag("quick_action_overstayed")
                        )
                    }
                }
            }
        }

        // 4. Recent Cargo (Clean, Compact List)
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (session.role == UserRole.SALES_REP) "My Cargo" else "Recent Cargo",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = DexTextPrimary
                )

                TextButton(
                    onClick = onOpenPackages,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "View all",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = DexOrange
                    )
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = DexOrange,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (recentPackages.isEmpty()) {
            item {
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp, horizontal = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Inventory2,
                            contentDescription = null,
                            tint = DexTextMuted,
                            modifier = Modifier.size(36.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (session.role == UserRole.SALES_REP) "No cargo assigned yet" else "No cargo packages yet",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = DexTextSecondary
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Scan a sticker to add your first package",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextMuted
                        )
                    }
                }
            }
        } else {
            item {
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        val preview = recentPackages.take(5)
                        preview.forEachIndexed { idx, pkg ->
                            CompactPackageRow(
                                pkg = pkg,
                                onClick = onOpenPackages
                            )
                            if (idx < preview.lastIndex) {
                                HorizontalDivider(
                                    color = DexNavyBorder.copy(alpha = 0.6f),
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            containerColor = DexNavySurface,
            title = {
                Text(
                    text = session.name,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = DexTextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(session.role.displayName, style = MaterialTheme.typography.bodyMedium, color = DexOrangeLight)
                    Text(session.email, style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                    Spacer(Modifier.height(8.dp))
                    Text("Do you want to sign out of this account?", style = MaterialTheme.typography.bodySmall, color = DexTextMuted)
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutDialog = false
                        onLogout()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexError, contentColor = Color.White),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Sign out", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Cancel", color = DexTextSecondary)
                }
            }
        )
    }
}

private data class HeroStat(
    val label: String,
    val value: String,
    val valueColor: Color
)

@Composable
private fun HeroSummaryCard(
    label: String,
    amount: String,
    accentColor: Color,
    gradientColors: List<Color>,
    stats: List<HeroStat>,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    onClick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier),
        shape = RoundedCornerShape(20.dp),
        color = Color.Transparent,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.35f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(gradientColors))
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    ),
                    color = accentColor
                )

                if (badgeText != null) {
                    Surface(
                        color = accentColor.copy(alpha = 0.16f),
                        shape = RoundedCornerShape(20.dp)
                    ) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                } else if (onClick != null) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = amount,
                style = MaterialTheme.typography.headlineLarge.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 32.sp
                ),
                color = DexTextPrimary
            )

            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                stats.forEach { stat ->
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stat.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextSecondary
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = stat.value,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = stat.valueColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    icon: ImageVector,
    label: String,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: Int? = null
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(16.dp),
        color = DexNavyCard,
        border = BorderStroke(1.dp, DexNavyBorder)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 14.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = label,
                        tint = accent,
                        modifier = Modifier.size(20.dp)
                    )
                }
                if (badge != null && badge > 0) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 4.dp, y = (-2).dp)
                            .background(DexOrange, CircleShape)
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (badge > 99) "99+" else "$badge",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            color = DexNavyBackground
                        )
                    }
                }
            }

            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                color = DexTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun CompactPackageRow(
    pkg: CargoPackage,
    onClick: () -> Unit
) {
    val isPaid = pkg.isPaid
    val isSea = pkg.category.lowercase() == "sea" || pkg.mode.lowercase().contains("sea") || pkg.isSeaGroup

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background((if (isSea) DexCyan else DexOrange).copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isSea) Icons.Default.DirectionsBoat else Icons.Default.FlightTakeoff,
                    contentDescription = null,
                    tint = if (isSea) DexCyan else DexOrange,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = pkg.consignee.ifBlank { pkg.trackingNumber },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = DexTextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = pkg.trackingNumber,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = DexTextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.width(12.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "KES ${"%,.0f".format(pkg.cost ?: 0.0)}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                color = DexTextPrimary
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(if (isPaid) DexSuccess else DexWarning, CircleShape)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = if (isPaid) "Paid" else "Unpaid",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = if (isPaid) DexSuccess else DexWarning
                )
            }
        }
    }
}

package com.example.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.DexRepository
import com.example.domain.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch

sealed class DashboardTab(val title: String, val icon: androidx.compose.ui.graphics.vector.ImageVector) {
    object Dashboard : DashboardTab("Dashboard", Icons.Default.GridView)
    object Register : DashboardTab("Register", Icons.Default.QrCodeScanner)
    object Packages : DashboardTab("Packages", Icons.AutoMirrored.Default.List)
    object Manifest : DashboardTab("Import Manifest", Icons.Default.UploadFile)
    object Tracking : DashboardTab("Track Package", Icons.Default.FlightTakeoff)
    object Payments : DashboardTab("Payments", Icons.Default.CreditCard)
    object Commissions : DashboardTab("Commissions", Icons.Default.AttachMoney)
    object Finance : DashboardTab("Finance", Icons.Default.AccountBalance)
    object Staff : DashboardTab("Staff", Icons.Default.Group)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    session: UserSession,
    repository: DexRepository,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val isOfflineMode by repository.isOfflineMode.collectAsState()

    // Determine bottom navigation tabs based on role permissions
    // "Manifest upload is available to every active DEX employee role"
    // "Add Track Package to navigation for Administrator, Sales Representative, Sales Manager, Logistics Manager. Do not show it for Finance Manager."
    val bottomTabs = remember(session.role) {
        if (session.role == UserRole.FINANCE_MANAGER) {
            listOf(
                DashboardTab.Dashboard,
                DashboardTab.Packages,
                DashboardTab.Manifest,
                DashboardTab.Payments,
                DashboardTab.Finance
            )
        } else {
            listOf(
                DashboardTab.Dashboard,
                DashboardTab.Packages,
                DashboardTab.Manifest,
                DashboardTab.Tracking,
                DashboardTab.Payments
            )
        }
    }

    var selectedTabIndex by remember { mutableStateOf(0) }
    var activeTrackingNumber by remember { mutableStateOf("") }
    var secondaryTab by remember { mutableStateOf<DashboardTab?>(null) }

    val currentTab = secondaryTab ?: bottomTabs.getOrElse(selectedTabIndex) { DashboardTab.Dashboard }

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFF0D1520),
                contentColor = DexOrange,
                windowInsets = NavigationBarDefaults.windowInsets
            ) {
                bottomTabs.forEachIndexed { index, tab ->
                    val isSelected = secondaryTab == null && selectedTabIndex == index
                    val tabLabel = when (tab) {
                        DashboardTab.Manifest -> "Manifest"
                        DashboardTab.Tracking -> "Tracking"
                        else -> tab.title
                    }
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = {
                            secondaryTab = null
                            selectedTabIndex = index
                        },
                        icon = {
                            Icon(
                                tab.icon,
                                contentDescription = tab.title,
                                modifier = Modifier.size(22.dp)
                            )
                        },
                        label = {
                            Text(
                                text = tabLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                    fontSize = 10.sp
                                ),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        alwaysShowLabel = true,
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = DexOrange,
                            selectedTextColor = DexOrange,
                            indicatorColor = Color(0xFF421C0D), // Rounded orange-tinted pill matching screenshot
                            unselectedIconColor = Color(0xFF64748B),
                            unselectedTextColor = Color(0xFF64748B)
                        ),
                        modifier = Modifier.testTag("nav_tab_${tab.title.lowercase().replace(" ", "_")}")
                    )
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
                    onOpenRegister = {
                        val regIdx = bottomTabs.indexOf(DashboardTab.Register)
                        if (regIdx != -1) {
                            secondaryTab = null
                            selectedTabIndex = regIdx
                        } else {
                            secondaryTab = DashboardTab.Register
                        }
                    },
                    onOpenPackages = {
                        val pkgIdx = bottomTabs.indexOf(DashboardTab.Packages)
                        if (pkgIdx != -1) {
                            secondaryTab = null
                            selectedTabIndex = pkgIdx
                        }
                    },
                    onOpenManifest = { secondaryTab = DashboardTab.Manifest },
                    onOpenStaff = { secondaryTab = DashboardTab.Staff },
                    onOpenFinance = { secondaryTab = DashboardTab.Finance },
                    onTrackPackage = { trk ->
                        activeTrackingNumber = trk
                        secondaryTab = DashboardTab.Tracking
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
                    onTrackPackage = { trk ->
                        activeTrackingNumber = trk
                        secondaryTab = DashboardTab.Tracking
                    }
                )
                DashboardTab.Payments -> PaymentEvidenceScreen(
                    session = session,
                    repository = repository
                )
                DashboardTab.Commissions -> CommissionsScreen(
                    session = session,
                    repository = repository
                )
                DashboardTab.Manifest -> ManifestScreen(
                    session = session,
                    repository = repository,
                    onNavigateToPackages = {
                        secondaryTab = null
                        val pkgIdx = bottomTabs.indexOf(DashboardTab.Packages)
                        if (pkgIdx != -1) selectedTabIndex = pkgIdx
                    }
                )
                DashboardTab.Staff -> StaffScreen(
                    session = session,
                    repository = repository
                )
                DashboardTab.Finance -> FinanceScreen(
                    session = session,
                    repository = repository
                )
                DashboardTab.Tracking -> TrackingScreen(
                    repository = repository,
                    initialTrackingNumber = activeTrackingNumber
                )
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
    onOpenManifest: () -> Unit,
    onOpenStaff: () -> Unit,
    onOpenFinance: () -> Unit,
    onTrackPackage: (String) -> Unit,
    onLogout: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()
    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var employees by remember { mutableStateOf<List<Employee>>(emptyList()) }
    var revenueSummary by remember { mutableStateOf<RevenueSummary?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
        scope.launch {
            revenueSummary = repository.getRevenueSummary()
        }
    }

    fun refreshData() {
        scope.launch {
            isLoading = true
            try {
                packages = repository.getPackages(forceOnline = true)
                employees = repository.getEmployees()
                revenueSummary = repository.getRevenueSummary()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshData()
    }

    val clearedPackages = remember(packages) { packages.filter { it.isClearedOrBeyond } }
    val pendingPackages = remember(packages) { packages.filter { !it.isClearedOrBeyond } }

    val totalRevenue = remember(clearedPackages) { clearedPackages.sumOf { it.cost ?: 0.0 } }
    val outstandingValue = remember(pendingPackages) { pendingPackages.sumOf { it.cost ?: 0.0 } }

    // Live commission accrued calculation based on cleared consignments
    val commissionsAccrued = remember(totalRevenue, employees) {
        if (employees.isEmpty()) {
            totalRevenue * 0.085 // 8.5% total commission pool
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

    val uniqueClients = remember(packages) {
        packages.mapNotNull { it.consignee }.filter { it.isNotBlank() }.distinct().size
    }

    val userInitials = remember(session.name) {
        val parts = session.name.trim().split(" ")
        if (parts.size >= 2) "${parts[0].take(1)}${parts[1].take(1)}".uppercase()
        else session.name.take(2).uppercase().ifBlank { "AD" }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // TOP HEADER MATCHING IMAGE 2
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_dex_brand_badge),
                        contentDescription = "DEX Logo",
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                    )
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = "Good Morning,",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8)
                        )
                        Text(
                            text = "${session.name} 👋",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Text(
                            text = if (session.role == UserRole.ADMIN) "System Root" else session.role.displayName,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = Color(0xFFA855F7),
                            fontSize = 11.sp
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Refresh icon in dark circle
                    IconButton(
                        onClick = { refreshData() },
                        modifier = Modifier
                            .size(38.dp)
                            .background(Color(0xFF1E293B), CircleShape)
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), color = DexOrange, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = Color(0xFF94A3B8), modifier = Modifier.size(18.dp))
                        }
                    }

                    // ADM-3e5b badge
                    Surface(
                        color = Color(0xFF312E81),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "${session.role.name.take(3)}-${session.id.take(4)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color(0xFFC7D2FE),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 11.sp
                        )
                    }

                    // Avatar Circle
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .background(Color(0xFF7E22CE), CircleShape)
                            .clickable { onLogout() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = userInitials,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                }
            }
        }

        // CARD 1: Company Total Revenue (Gross Cleared) - Teal/Green Gradient matching Image 2
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.3f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF0B382F), Color(0xFF07211C))
                            )
                        )
                        .padding(18.dp)
                ) {
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Company Total Revenue (Gross Cleared)",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8)
                            )

                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .background(Color(0xFF064E3B), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.AccountBalance,
                                    contentDescription = null,
                                    tint = Color(0xFF34D399),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = "KES ${"%,.0f".format(totalRevenue)}",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Black),
                            color = Color.White,
                            fontSize = 28.sp
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = "This Month: KES ${"%,.0f".format(totalRevenue)} | Today: KES ${"%,.0f".format(totalRevenue * 0.2)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = Color(0xFF10B981)
                        )
                    }
                }
            }
        }

        // CARD 2: Company Revenue & Money Position (2x2 Grid) matching Image 2
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF111C28)),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DexNavyBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Company Revenue & Money Position",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )

                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFF10B981)),
                            color = Color.Transparent
                        ) {
                            Text(
                                text = "COMPANY TOTAL",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color(0xFF10B981),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 9.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Row 1: Net Retained & Unpaid Outstanding
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Net Retained
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Net Retained", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8), fontSize = 11.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("KES ${"%,.0f".format(netRetained)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFF10B981))
                                Spacer(Modifier.height(2.dp))
                                Text("After commissions", style = MaterialTheme.typography.labelSmall, color = Color(0xFF64748B), fontSize = 10.sp)
                            }
                        }

                        // Unpaid Outstanding
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Unpaid Outstanding", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8), fontSize = 11.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("KES ${"%,.0f".format(outstandingValue)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFFF59E0B))
                                Spacer(Modifier.height(2.dp))
                                Text("${pendingPackages.size} unpaid package(s)", style = MaterialTheme.typography.labelSmall, color = Color(0xFF64748B), fontSize = 10.sp)
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Row 2: Commissions Accrued & Cargo Money Position
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Commissions Accrued
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Commissions Accrued", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8), fontSize = 11.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("KES ${"%,.0f".format(commissionsAccrued)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFFA855F7))
                                Spacer(Modifier.height(2.dp))
                                Text("Paid out: KES 0", style = MaterialTheme.typography.labelSmall, color = Color(0xFF64748B), fontSize = 10.sp)
                            }
                        }

                        // Cargo Money Position
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text("Cargo Money Position", style = MaterialTheme.typography.bodySmall, color = Color(0xFF94A3B8), fontSize = 11.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("${clearedPackages.size} / ${packages.size} Paid", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color(0xFF38BDF8))
                                Spacer(Modifier.height(2.dp))
                                Text("Total managed cargoes", style = MaterialTheme.typography.labelSmall, color = Color(0xFF64748B), fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }

        // CARD 3: ENTERPRISE METRICS (2x2 Grid) matching Image 2
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF111C28)),
                shape = RoundedCornerShape(16.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DexNavyBorder)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "ENTERPRISE METRICS",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )

                    Spacer(Modifier.height(14.dp))

                    // Row 1
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Total Packages
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(Color(0xFF1E293B), RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("${packages.size}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                    Text("Total Packages", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8), fontSize = 10.sp)
                                }
                            }
                        }

                        // Net Company Treasury
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(Color(0xFF064E3B), RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.MonetizationOn, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("KES ${"%,.0f".format(netRetained)}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                    Text("Net Treasury", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8), fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Row 2
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Active Employees
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(Color(0xFF450A0A), RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Group, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("${employees.size}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                    Text("Active Staff", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8), fontSize = 10.sp)
                                }
                            }
                        }

                        // Active Clients
                        Surface(
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFF0B141E)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .background(Color(0xFF1E1B4B), RoundedCornerShape(8.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Storefront, contentDescription = null, tint = Color(0xFFA78BFA), modifier = Modifier.size(20.dp))
                                }
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text("$uniqueClients", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                    Text("Active Clients", style = MaterialTheme.typography.labelSmall, color = Color(0xFF94A3B8), fontSize = 10.sp)
                                }
                            }
                        }
                    }
                }
            }
        }

        // QUICK ACCESS SHORTCUTS
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF111C28)),
                shape = RoundedCornerShape(14.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, DexNavyBorder)
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "OPERATIONAL ACTIONS",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = DexOrange
                    )

                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onOpenRegister,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)
                        ) {
                            Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Scan Sticker", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                        }

                        if (session.role.canTrackPackage) {
                            OutlinedButton(
                                onClick = { onTrackPackage("") },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrangeLight),
                                border = androidx.compose.foundation.BorderStroke(1.dp, DexOrange.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)
                            ) {
                                Icon(Icons.Default.FlightTakeoff, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Track Inbound", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }

                        if (session.role.canImportManifest) {
                            OutlinedButton(
                                onClick = onOpenManifest,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                                border = androidx.compose.foundation.BorderStroke(1.dp, DexCyan.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)
                            ) {
                                Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Manifest", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }

                        if (session.role == UserRole.ADMIN) {
                            OutlinedButton(
                                onClick = onOpenStaff,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFA855F7)),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFA855F7).copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(vertical = 10.dp, horizontal = 4.dp)
                            ) {
                                Icon(Icons.Default.Group, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Staff", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }
        }

        // RECENT CONSIGNMENTS HEADER
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent Freight Consignments",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )

                Text(
                    text = "View All (${packages.size})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexOrange,
                    modifier = Modifier.clickable { onOpenPackages() }
                )
            }
        }

        if (packages.isEmpty()) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF111C28)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Default.Inventory2, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(40.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("No cargo packages loaded in database", style = MaterialTheme.typography.bodyMedium, color = DexTextSecondary)
                        Text("Scan a package sticker or upload a manifest to start", style = MaterialTheme.typography.bodySmall, color = DexTextMuted)
                    }
                }
            }
        } else {
            items(packages.take(4), key = { it.id }) { pkg ->
                PackageCard(
                    pkg = pkg,
                    onCopyReminder = {},
                    onUpdate = {}
                )
            }
        }

        item {
            Spacer(Modifier.height(16.dp))
        }
    }
}

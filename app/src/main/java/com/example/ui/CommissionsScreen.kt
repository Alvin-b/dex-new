package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.DexRepository
import com.example.domain.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommissionsScreen(
    session: UserSession,
    repository: DexRepository
) {
    val scope = rememberCoroutineScope()
    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()
    var commissions by remember { mutableStateOf<List<Commission>>(emptyList()) }
    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
    }

    fun loadData() {
        scope.launch {
            isLoading = true
            try {
                commissions = repository.getCommissions()
                packages = repository.getPackages(forceOnline = true)
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadData()
    }

    // Role calculations:
    // Administrator and Finance manager do not receive commission.
    // Sales representatives: 5%
    // Sales managers: 2%
    // Logistics managers: 1.5%
    val isEligible = session.role.isCommissionEligible

    // Filter commissions if Sales Rep
    val displayCommissions = if (session.role == UserRole.SALES_REP) {
        commissions.filter { it.employee_name?.contains(session.name, ignoreCase = true) == true || it.employee_id == session.id }
    } else {
        commissions
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            if (session.role == UserRole.SALES_REP) "My Commissions" else "Staff Commission Ledger",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            "Sales Rep (5%) • Sales Manager (2%) • Logistics (1.5%)",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexOrange
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { loadData() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = DexOrange)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DexNavySurface,
                    titleContentColor = DexTextPrimary
                )
            )
        },
        containerColor = DexNavyBackground
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Rules Banner
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Commission Policy", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = DexOrange)
                            Text("Per Cleared Package", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = if (isEligible) {
                                "Your role (${session.role.displayName}) earns ${session.role.defaultCommissionPercent}% commission on every cleared and paid consignment."
                            } else {
                                "Administrators and Finance managers maintain governance and do not draw percentage commissions."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextSecondary
                        )
                    }
                }
            }

            // Summary Card
            item {
                val totalCommission = if (displayCommissions.isNotEmpty()) {
                    displayCommissions.sumOf { it.amount ?: 0.0 }
                } else if (isEligible) {
                    val cleared = packages.filter { it.isClearedOrBeyond }
                    cleared.sumOf { (it.cost ?: 0.0) * (session.role.defaultCommissionPercent / 100.0) }
                } else {
                    0.0
                }

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Calculated Total Commission", style = MaterialTheme.typography.bodySmall, color = DexTextMuted)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "KES ${"%,.0f".format(totalCommission)}",
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexSuccess
                            )
                        }

                        Surface(
                            color = DexCyan.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "${session.role.defaultCommissionPercent}% Rate",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }

            item {
                Text("Commission Events", style = MaterialTheme.typography.titleMedium, color = DexTextPrimary)
            }

            if (displayCommissions.isEmpty()) {
                item {
                    // Show calculated virtual entries from cleared packages if database table has not yet populated
                    val cleared = packages.filter { it.isClearedOrBeyond }
                    if (cleared.isEmpty()) {
                        Surface(
                            color = DexNavyCard,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.MonetizationOn, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(42.dp))
                                Spacer(Modifier.height(8.dp))
                                Text("No commission yet", style = MaterialTheme.typography.titleSmall, color = DexTextSecondary)
                                Text("Commissions accrue automatically when cargo packages are cleared and paid.", style = MaterialTheme.typography.bodySmall, color = DexTextMuted)
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            cleared.take(6).forEach { pkg ->
                                val amt = (pkg.cost ?: 0.0) * (session.role.defaultCommissionPercent / 100.0)
                                CommissionItemCard(
                                    tracking = pkg.trackingNumber,
                                    client = pkg.consignee,
                                    rep = pkg.sales_rep ?: session.name,
                                    role = session.role.displayName,
                                    amount = amt,
                                    status = "ACCRUED"
                                )
                            }
                        }
                    }
                }
            } else {
                items(displayCommissions) { comm ->
                    CommissionItemCard(
                        tracking = comm.tracking_number ?: "PKG-${comm.id.take(6)}",
                        client = "Consignment Shipment",
                        rep = comm.employee_name ?: "Staff Member",
                        role = comm.role ?: "Sales Rep",
                        amount = comm.amount ?: 0.0,
                        status = comm.status ?: "PAID"
                    )
                }
            }
        }
    }
}

@Composable
fun CommissionItemCard(
    tracking: String,
    client: String,
    rep: String,
    role: String,
    amount: Double,
    status: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = tracking,
                    style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                    color = DexOrange
                )
                Text(
                    text = "$rep • $role",
                    style = MaterialTheme.typography.bodySmall,
                    color = DexTextPrimary
                )
                Text(client, style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
            }

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "+KES ${"%,.0f".format(amount)}",
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                    color = DexSuccess
                )
                Surface(
                    color = DexSuccess.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = status.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = DexSuccess,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

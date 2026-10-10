package com.example.ui

import android.widget.Toast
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.DexRepository
import com.example.domain.*
import com.example.ui.theme.*
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceScreen(
    session: UserSession,
    repository: DexRepository
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(0) }
    val tabs = listOf("Overview & Billing", "eTIMS KRA Compliance", "Profitability Calc")

    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()
    var etimsSettings by remember { mutableStateOf<EtimsSettings?>(null) }
    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var revenueSummary by remember { mutableStateOf<RevenueSummary?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
        scope.launch {
            revenueSummary = repository.getRevenueSummary()
        }
    }

    // eTIMS submission dialog state
    var showEtimsDialog by remember { mutableStateOf(false) }
    var invoiceNumberInput by remember { mutableStateOf("INV-" + UUID.randomUUID().toString().take(6).uppercase()) }
    var customerPinInput by remember { mutableStateOf("A009876543Z") }
    var customerNameInput by remember { mutableStateOf("Simba Auto Parts Ltd") }
    var totalAmountInput by remember { mutableStateOf("28000") }
    var etimsReceiptResult by remember { mutableStateOf<EtimsSubmitResponse?>(null) }
    var isSubmittingEtims by remember { mutableStateOf(false) }

    // Profitability calculator inputs
    var calcGrossFreight by remember { mutableStateOf("45000") }
    var calcAirlineCost by remember { mutableStateOf("28000") }
    var calcCustomsDuty by remember { mutableStateOf("6500") }
    var calcHandlingWarehouse by remember { mutableStateOf("2000") }

    fun loadFinanceData() {
        scope.launch {
            isLoading = true
            try {
                etimsSettings = repository.getEtimsSettings()
                packages = repository.getPackages(forceOnline = true)
                revenueSummary = repository.getRevenueSummary()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadFinanceData()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Finance Workspace", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        Text("Invoices • Receivables • eTIMS KRA Gateway", style = MaterialTheme.typography.bodySmall, color = DexOrange)
                    }
                },
                actions = {
                    IconButton(onClick = { loadFinanceData() }) {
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Tab Selector
            TabRow(
                selectedTabIndex = activeTab,
                containerColor = DexNavySurface,
                contentColor = DexOrange,
                divider = { HorizontalDivider(color = DexNavyBorder) }
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = activeTab == index,
                        onClick = { activeTab = index },
                        text = { Text(title, style = MaterialTheme.typography.bodyMedium) }
                    )
                }
            }

            when (activeTab) {
                0 -> FinanceOverviewTab(
                    packages = packages,
                    revenueSummary = revenueSummary,
                    onOpenEtims = { activeTab = 1 }
                )
                1 -> EtimsKraTab(
                    settings = etimsSettings,
                    lastReceipt = etimsReceiptResult,
                    onOpenSubmit = { showEtimsDialog = true }
                )
                2 -> ProfitabilityCalculatorTab(
                    gross = calcGrossFreight,
                    airline = calcAirlineCost,
                    customs = calcCustomsDuty,
                    handling = calcHandlingWarehouse,
                    onGrossChange = { calcGrossFreight = it },
                    onAirlineChange = { calcAirlineCost = it },
                    onCustomsChange = { calcCustomsDuty = it },
                    onHandlingChange = { calcHandlingWarehouse = it }
                )
            }
        }
    }

    // Submit eTIMS Modal
    if (showEtimsDialog) {
        AlertDialog(
            onDismissRequest = { showEtimsDialog = false },
            title = {
                Text("Transmit Invoice to KRA eTIMS", style = MaterialTheme.typography.titleMedium, color = DexOrange)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = invoiceNumberInput,
                        onValueChange = { invoiceNumberInput = it },
                        label = { Text("Invoice #") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DexOrange,
                            unfocusedBorderColor = DexNavyBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = customerPinInput,
                        onValueChange = { customerPinInput = it },
                        label = { Text("Customer KRA PIN") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DexOrange,
                            unfocusedBorderColor = DexNavyBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = customerNameInput,
                        onValueChange = { customerNameInput = it },
                        label = { Text("Customer Name") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DexOrange,
                            unfocusedBorderColor = DexNavyBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = totalAmountInput,
                        onValueChange = { totalAmountInput = it },
                        label = { Text("Total Amount (KES)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DexOrange,
                            unfocusedBorderColor = DexNavyBorder
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val total = totalAmountInput.toDoubleOrNull() ?: 0.0
                        val tax = total * 0.16 // 16% VAT standard rate
                        val req = EtimsSubmitRequest(
                            invoiceNumber = invoiceNumberInput,
                            customerPin = customerPinInput,
                            customerName = customerNameInput,
                            totalAmount = total,
                            taxAmount = tax,
                            items = listOf("Air Freight Logistics & Customs Clearance")
                        )
                        scope.launch {
                            isSubmittingEtims = true
                            try {
                                val res = repository.submitEtims(req)
                                if (res.isSuccess) {
                                    etimsReceiptResult = res.getOrNull()
                                    Toast.makeText(context, "eTIMS Receipt Generated!", Toast.LENGTH_SHORT).show()
                                    showEtimsDialog = false
                                } else {
                                    Toast.makeText(context, "eTIMS transmission failed", Toast.LENGTH_SHORT).show()
                                }
                            } finally {
                                isSubmittingEtims = false
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                    enabled = !isSubmittingEtims
                ) {
                    if (isSubmittingEtims) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = DexNavyBackground)
                    } else {
                        Text("Transmit to KRA")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showEtimsDialog = false }) {
                    Text("Cancel", color = DexTextSecondary)
                }
            },
            containerColor = DexNavySurface
        )
    }
}

@Composable
fun FinanceOverviewTab(
    packages: List<CargoPackage>,
    revenueSummary: RevenueSummary?,
    onOpenEtims: () -> Unit
) {
    val cleared = packages.filter { it.isClearedOrBeyond }
    val pending = packages.filter { !it.isClearedOrBeyond }
    val totalRevenue = cleared.sumOf { it.cost ?: 0.0 }
    val outstanding = pending.sumOf { it.cost ?: 0.0 }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            // Revenue Cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Cleared Revenue", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "KES ${"%,.0f".format(totalRevenue)}",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = DexSuccess
                        )
                        Text("${cleared.size} cleared packages", style = MaterialTheme.typography.labelSmall, color = DexTextSecondary)
                    }
                }

                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Outstanding Receivables", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "KES ${"%,.0f".format(outstanding)}",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = DexWarning
                        )
                        Text("${pending.size} pending payment", style = MaterialTheme.typography.labelSmall, color = DexTextSecondary)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DexNavySurface),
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
                        Text("KRA eTIMS Fiscalization", style = MaterialTheme.typography.titleMedium, color = DexTextPrimary)
                        Text("Generate compliant electronic tax invoices", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                    }

                    Button(
                        onClick = onOpenEtims,
                        colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground)
                    ) {
                        Text("Open eTIMS")
                    }
                }
            }
        }

        item {
            Text("Recent Invoiced Cargo Packages", style = MaterialTheme.typography.titleMedium, color = DexTextPrimary)
        }

        items(packages.take(8)) { pkg ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                shape = RoundedCornerShape(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "${pkg.trackingNumber} • ${pkg.consignee}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = DexTextPrimary
                        )
                        Text(
                            text = "${pkg.mode} • ${pkg.pieces} pcs • ${pkg.weight} kg",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextSecondary
                        )
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "KES ${"%,.0f".format(pkg.cost ?: 0.0)}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = if (pkg.isClearedOrBeyond) DexSuccess else DexOrange
                        )
                        StatusBadge(status = pkg.status)
                    }
                }
            }
        }
    }
}

@Composable
fun EtimsKraTab(
    settings: EtimsSettings?,
    lastReceipt: EtimsSubmitResponse?,
    onOpenSubmit: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Kenya Revenue Authority eTIMS Profile", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DexOrange)
                        Surface(
                            color = DexSuccess.copy(alpha = 0.2f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                "ACTIVE GATEWAY",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexSuccess,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    val tin = settings?.traderTin ?: "P051234567Z"
                    val branch = settings?.branchId ?: "00"
                    val serial = settings?.deviceSerial ?: "DEX-ETIMS-01"
                    val env = settings?.environment ?: "Production"

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Trader PIN:", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                        Text(tin, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = DexTextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Branch ID:", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                        Text(branch, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = DexTextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Device Serial:", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                        Text(serial, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = DexTextPrimary)
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Environment:", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                        Text(env, style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold), color = DexCyan)
                    }

                    Spacer(Modifier.height(16.dp))

                    Button(
                        onClick = onOpenSubmit,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground)
                    ) {
                        Icon(Icons.Default.Send, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Transmit Invoice to eTIMS")
                    }
                }
            }
        }

        lastReceipt?.let { rcpt ->
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Last KRA Fiscal Receipt", style = MaterialTheme.typography.titleMedium, color = DexSuccess)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Receipt #: ${rcpt.etimsReceiptNumber ?: "KRA-998822001"}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text("Invoice #: ${rcpt.invoiceNumber ?: "INV-100"}", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                        Spacer(Modifier.height(6.dp))
                        Text(rcpt.message ?: "Successfully fiscalized with KRA server", style = MaterialTheme.typography.labelSmall, color = DexSuccess)
                    }
                }
            }
        }
    }
}

@Composable
fun ProfitabilityCalculatorTab(
    gross: String,
    airline: String,
    customs: String,
    handling: String,
    onGrossChange: (String) -> Unit,
    onAirlineChange: (String) -> Unit,
    onCustomsChange: (String) -> Unit,
    onHandlingChange: (String) -> Unit
) {
    val grossVal = gross.toDoubleOrNull() ?: 0.0
    val airlineVal = airline.toDoubleOrNull() ?: 0.0
    val customsVal = customs.toDoubleOrNull() ?: 0.0
    val handlingVal = handling.toDoubleOrNull() ?: 0.0

    val totalCosts = airlineVal + customsVal + handlingVal
    val netProfit = grossVal - totalCosts
    val margin = if (grossVal > 0) (netProfit / grossVal) * 100.0 else 0.0

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Consignment Profitability Engine", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DexOrange)
                    Text("Model margins after air freight, KRA customs duty, and hub handling", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)

                    Spacer(Modifier.height(14.dp))

                    OutlinedTextField(
                        value = gross,
                        onValueChange = onGrossChange,
                        label = { Text("Client Gross Freight (KES)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DexOrange, unfocusedBorderColor = DexNavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = airline,
                        onValueChange = onAirlineChange,
                        label = { Text("Airline Carrier Cost (KES)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DexOrange, unfocusedBorderColor = DexNavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = customs,
                        onValueChange = onCustomsChange,
                        label = { Text("KRA Customs Clearance Duty (KES)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DexOrange, unfocusedBorderColor = DexNavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(8.dp))

                    OutlinedTextField(
                        value = handling,
                        onValueChange = onHandlingChange,
                        label = { Text("Warehouse & Ground Handling (KES)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = DexOrange, unfocusedBorderColor = DexNavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                shape = RoundedCornerShape(12.dp)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Margin Breakdown", style = MaterialTheme.typography.titleMedium, color = DexTextPrimary)
                    Spacer(Modifier.height(10.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Gross Revenue:", color = DexTextSecondary)
                        Text("KES ${"%,.0f".format(grossVal)}", fontWeight = FontWeight.Bold, color = DexTextPrimary)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Total Costs:", color = DexTextSecondary)
                        Text("KES ${"%,.0f".format(totalCosts)}", fontWeight = FontWeight.Bold, color = DexError)
                    }
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = DexNavyBorder)
                    Spacer(Modifier.height(8.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Net Contribution:", color = DexTextPrimary, fontWeight = FontWeight.Bold)
                        Text("KES ${"%,.0f".format(netProfit)}", fontWeight = FontWeight.Bold, color = if (netProfit >= 0) DexSuccess else DexError)
                    }
                    Spacer(Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Profit Margin:", color = DexTextSecondary)
                        Text("${"%.1f".format(margin)}%", fontWeight = FontWeight.Bold, color = if (margin >= 20.0) DexSuccess else DexWarning)
                    }
                }
            }
        }
    }
}

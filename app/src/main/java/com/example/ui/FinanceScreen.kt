package com.example.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.DexRepository
import com.example.domain.*
import com.example.ui.components.BrandedInvoiceBuilderDialog
import com.example.ui.components.DexLogisticsBrandLogo
import com.example.ui.components.InvoiceBrandingDialog
import com.example.ui.theme.*
import com.example.util.DexInvoiceData
import com.example.util.DexInvoicePdfGenerator
import com.example.util.InvoiceStore
import com.example.util.SavedInvoiceRecord
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceScreen(
    session: UserSession,
    repository: DexRepository
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(0) }
    val tabs = listOf("Overview", "Invoices")

    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()
    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var revenueSummary by remember { mutableStateOf<RevenueSummary?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    var savedInvoices by remember { mutableStateOf<List<SavedInvoiceRecord>>(emptyList()) }
    var branding by remember { mutableStateOf(InvoiceStore.loadBranding(context)) }
    var activeInvoiceDraft by remember { mutableStateOf<DexInvoiceData?>(null) }
    var showInvoiceBuilder by remember { mutableStateOf(false) }
    var showBrandingDialog by remember { mutableStateOf(false) }

    fun refreshSavedInvoices() {
        savedInvoices = InvoiceStore.loadHistory(context)
        branding = InvoiceStore.loadBranding(context)
    }

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
        scope.launch {
            revenueSummary = repository.getRevenueSummary()
        }
    }

    fun loadFinanceData() {
        scope.launch {
            isLoading = true
            try {
                packages = repository.getPackages(forceOnline = true)
                revenueSummary = repository.getRevenueSummary()
                refreshSavedInvoices()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        refreshSavedInvoices()
        loadFinanceData()
    }

    fun openNewInvoice(pkg: CargoPackage? = null) {
        activeInvoiceDraft = pkg?.let { InvoiceStore.createDraftFromPackage(context, it) }
        showInvoiceBuilder = true
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "Finance",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    )
                },
                actions = {
                    IconButton(
                        onClick = { showBrandingDialog = true },
                        modifier = Modifier.testTag("finance_branding_button")
                    ) {
                        Icon(Icons.Default.Storefront, contentDescription = "Invoice branding settings", tint = DexOrange)
                    }
                    IconButton(onClick = { loadFinanceData() }) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), color = DexOrange, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = DexTextSecondary)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = DexNavyBackground,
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
            TabRow(
                selectedTabIndex = activeTab,
                containerColor = DexNavyBackground,
                contentColor = DexOrange,
                divider = { HorizontalDivider(color = DexNavyBorder.copy(alpha = 0.6f)) }
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = activeTab == index,
                        onClick = { activeTab = index },
                        text = { Text(title, style = MaterialTheme.typography.labelLarge) },
                        modifier = Modifier.testTag("finance_tab_${title.lowercase()}")
                    )
                }
            }

            when (activeTab) {
                0 -> FinanceOverviewTab(
                    packages = packages,
                    savedCount = savedInvoices.size,
                    brandingCompanyName = branding.companyName,
                    onCreateInvoice = { openNewInvoice(null) },
                    onInvoicePackage = { openNewInvoice(it) },
                    onViewInvoices = { activeTab = 1 }
                )
                1 -> BrandedInvoicesTab(
                    invoices = savedInvoices,
                    branding = branding,
                    onCreateNew = { openNewInvoice(null) },
                    onEditBranding = { showBrandingDialog = true },
                    onOpenPdf = { DexInvoicePdfGenerator.openPdf(context, it) },
                    onSharePdf = { DexInvoicePdfGenerator.sharePdf(context, it) },
                    onDeletePdf = { record ->
                        InvoiceStore.deleteRecord(context, record)
                        refreshSavedInvoices()
                        Toast.makeText(context, "Deleted ${record.invoiceNumber}", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
    }

    if (showInvoiceBuilder) {
        BrandedInvoiceBuilderDialog(
            initialInvoice = activeInvoiceDraft,
            availablePackages = packages,
            onDismiss = { showInvoiceBuilder = false },
            onSaved = {
                refreshSavedInvoices()
            }
        )
    }

    if (showBrandingDialog) {
        InvoiceBrandingDialog(
            initial = branding,
            onDismiss = { showBrandingDialog = false },
            onSave = { updated ->
                InvoiceStore.saveBranding(context, updated)
                branding = updated
                showBrandingDialog = false
                Toast.makeText(context, "Invoice branding saved", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun FinanceOverviewTab(
    packages: List<CargoPackage>,
    savedCount: Int,
    brandingCompanyName: String,
    onCreateInvoice: () -> Unit,
    onInvoicePackage: (CargoPackage) -> Unit,
    onViewInvoices: () -> Unit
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Cleared Revenue", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            DexInvoicePdfGenerator.formatKes(totalRevenue),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexSuccess,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text("${cleared.size} paid packages", style = MaterialTheme.typography.labelSmall, color = DexTextSecondary)
                    }
                }

                Card(
                    modifier = Modifier.weight(1f),
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Outstanding", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            DexInvoicePdfGenerator.formatKes(outstanding),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexWarning,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text("${pending.size} unpaid packages", style = MaterialTheme.typography.labelSmall, color = DexTextSecondary)
                    }
                }
            }
        }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.4f)),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DexLogisticsBrandLogo(size = 44.dp, showCardContainer = true)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Branded Invoices",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexTextPrimary
                            )
                            Text(
                                "Generate & share $brandingCompanyName PDF invoices",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextSecondary
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onCreateInvoice,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DexOrange,
                                contentColor = DexNavyBackground
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1.3f)
                                .height(48.dp)
                                .testTag("overview_create_invoice_button")
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Create Invoice", fontWeight = FontWeight.Bold)
                        }

                        OutlinedButton(
                            onClick = onViewInvoices,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                            border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.5f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("overview_saved_invoices_button")
                        ) {
                            Text("Saved ($savedCount)", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        item {
            Text(
                "Tap a Package to Invoice",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = DexTextPrimary
            )
        }

        items(packages.take(12), key = { it.id }) { pkg ->
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onInvoicePackage(pkg) },
                colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                border = BorderStroke(1.dp, DexNavyBorder),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${pkg.trackingNumber} • ${pkg.consignee.ifBlank { "Customer" }}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = DexTextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${pkg.mode} • ${pkg.pieces} pcs • ${pkg.weight ?: 0.0} kg",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextSecondary
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                text = DexInvoicePdfGenerator.formatKes(pkg.cost ?: 0.0),
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (pkg.isClearedOrBeyond) DexSuccess else DexOrange
                            )
                            StatusBadge(status = pkg.status)
                        }
                        IconButton(
                            onClick = { onInvoicePackage(pkg) },
                            modifier = Modifier.testTag("invoice_pkg_${pkg.id}")
                        ) {
                            Icon(
                                Icons.Default.ReceiptLong,
                                contentDescription = "Generate invoice for ${pkg.trackingNumber}",
                                tint = DexOrange
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BrandedInvoicesTab(
    invoices: List<SavedInvoiceRecord>,
    branding: com.example.util.InvoiceBrandingConfig,
    onCreateNew: () -> Unit,
    onEditBranding: () -> Unit,
    onOpenPdf: (SavedInvoiceRecord) -> Unit,
    onSharePdf: (SavedInvoiceRecord) -> Unit,
    onDeletePdf: (SavedInvoiceRecord) -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onCreateNew,
                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1.4f).height(48.dp).testTag("invoices_new_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Invoice", fontWeight = FontWeight.Bold)
                }

                OutlinedButton(
                    onClick = onEditBranding,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexTextPrimary),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f).height(48.dp).testTag("invoices_edit_branding_button")
                ) {
                    Icon(Icons.Default.Storefront, contentDescription = null, modifier = Modifier.size(18.dp), tint = DexOrange)
                    Spacer(Modifier.width(6.dp))
                    Text("Branding")
                }
            }
        }

        // Compact active branding preview banner
        item {
            Surface(
                color = DexNavySurface,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DexNavyBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DexLogisticsBrandLogo(size = 40.dp, showCardContainer = true)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            branding.companyName,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        val meta = listOf(branding.phone, branding.email).filter { it.isNotBlank() }.joinToString(" • ")
                        Text(
                            meta.ifBlank { "Tap Branding to add phone, email & payment info" },
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (invoices.isEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.ReceiptLong,
                            contentDescription = null,
                            tint = DexOrange.copy(alpha = 0.8f),
                            modifier = Modifier.size(44.dp)
                        )
                        Text(
                            "No Invoices Generated Yet",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text(
                            "Create a branded PDF invoice for any shipment or custom service and share it directly with customers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextSecondary
                        )
                    }
                }
            }
        } else {
            items(invoices, key = { it.id }) { record ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    record.invoiceNumber,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    color = DexCyan
                                )
                                Text(
                                    record.customerName.ifBlank { "Customer" },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = DexTextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val details = listOf(
                                    record.issueDate,
                                    record.trackingNumber.takeIf { it.isNotBlank() }?.let { "Trk: $it" }
                                ).filterNotNull().joinToString(" • ")
                                Text(details, style = MaterialTheme.typography.labelSmall, color = DexTextSecondary)
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    DexInvoicePdfGenerator.formatKes(record.totalAmount),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (record.isPaid) DexSuccess else DexOrange
                                )
                                StatusBadge(status = if (record.isPaid) "paid" else "unpaid")
                            }
                        }

                        HorizontalDivider(color = DexNavyBorder.copy(alpha = 0.6f))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { onOpenPdf(record) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open")
                                }
                                Button(
                                    onClick = { onSharePdf(record) },
                                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share", fontWeight = FontWeight.Bold)
                                }
                            }

                            IconButton(onClick = { onDeletePdf(record) }) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete invoice ${record.invoiceNumber}", tint = DexError)
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DexRepository
import com.example.domain.CargoPackage
import com.example.domain.CargoPackageLine
import com.example.domain.PackageStatusHelper
import com.example.domain.UserRole
import com.example.domain.UserSession
import com.example.ui.theme.*
import kotlinx.coroutines.launch

/**
 * Unified representation for either a single Air package or a consolidated Sea Cargo consignment.
 */
data class PackageDisplayGroup(
    val groupKey: String,
    val leadPackage: CargoPackage,
    val isSeaGroup: Boolean,
    val childLines: List<CargoPackageLine>,
    val totalPieces: Int,
    val totalWeight: Double,
    val totalCbm: Double,
    val totalCost: Double,
    val isPaid: Boolean,
    val packagesInGroup: List<CargoPackage>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackagesScreen(
    session: UserSession,
    repository: DexRepository,
    onTrackPackage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("all") }
    var isLoading by remember { mutableStateOf(false) }

    // Dialog states
    var releaseDialogGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var reminderDialogPackage by remember { mutableStateOf<CargoPackage?>(null) }
    var mpesaDialogPackage by remember { mutableStateOf<CargoPackage?>(null) }
    val isOfflineMode by repository.isOfflineMode.collectAsState()

    fun loadData() {
        scope.launch {
            isLoading = true
            try {
                packages = repository.getPackages(forceOnline = true)
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadData()
    }

    // Role-specific scoping: If SALES_REP, prioritize or filter to their assigned packages
    val roleScopedPackages = remember(packages, session) {
        if (session.role == UserRole.SALES_REP) {
            val myPkgs = packages.filter {
                it.sales_rep?.contains(session.name, ignoreCase = true) == true ||
                it.sales_rep?.contains(session.email, ignoreCase = true) == true
            }
            if (myPkgs.isNotEmpty()) myPkgs else packages
        } else {
            packages
        }
    }

    // Category filtering based on desktop requirements:
    // - All
    // - General Cargo · Air
    // - Special Cargo · Air
    // - Sea Cargo
    // - Unpaid
    // - Paid
    val filteredRawPackages = remember(roleScopedPackages, searchQuery, selectedCategory) {
        roleScopedPackages.filter { pkg ->
            val cat = pkg.category.lowercase()
            val mode = pkg.mode.lowercase()
            val isSea = cat == "sea" || mode.contains("sea") || pkg.isSeaGroup

            val categoryMatch = when (selectedCategory) {
                "all" -> true
                "general_air" -> !isSea && (cat.contains("general") || mode.contains("air")) && !cat.contains("special")
                "special_air" -> !isSea && cat.contains("special")
                "sea" -> isSea
                "unpaid" -> !pkg.isPaid
                "paid" -> pkg.isPaid
                else -> true
            }

            val searchMatch = if (searchQuery.isBlank()) {
                true
            } else {
                val q = searchQuery.trim().lowercase()
                listOfNotNull(
                    pkg.trackingNumber,
                    pkg.consignee,
                    pkg.phone,
                    pkg.effectiveDescription,
                    pkg.manifest_name,
                    pkg.origin,
                    pkg.effectiveDestination,
                    pkg.sales_rep,
                    pkg.status
                ).any { it.lowercase().contains(q) }
            }

            categoryMatch && searchMatch
        }
    }

    // Sea Cargo grouping:
    // "Sea Cargo rows that belong to the same parent consignment or sharing the same client/billing details
    // should display as one grouped package row:
    // Show 'X cargo lines', allow expanding or tapping to view child cargo lines (warehouse receipt, pieces, CBM, description).
    // Do not explode them into many independent packages in the main list."
    val displayGroups = remember(filteredRawPackages) {
        val airPackages = filteredRawPackages.filter {
            val isSea = it.category.lowercase() == "sea" || it.mode.lowercase().contains("sea") || it.isSeaGroup
            !isSea
        }.map { pkg ->
            PackageDisplayGroup(
                groupKey = "air_${pkg.id}",
                leadPackage = pkg,
                isSeaGroup = false,
                childLines = emptyList(),
                totalPieces = pkg.pieces,
                totalWeight = pkg.weight ?: 0.0,
                totalCbm = pkg.cbm,
                totalCost = pkg.cost ?: 0.0,
                isPaid = pkg.isPaid,
                packagesInGroup = listOf(pkg)
            )
        }

        val seaPackages = filteredRawPackages.filter {
            it.category.lowercase() == "sea" || it.mode.lowercase().contains("sea") || it.isSeaGroup
        }

        val seaGroups = seaPackages.groupBy {
            val clientKey = it.consignee.trim().lowercase()
            val manifestKey = it.manifest_name?.trim()?.lowercase().orEmpty()
            val billKey = it.billing_formula.orEmpty()
            "${clientKey}_${manifestKey}_$billKey"
        }.map { (key, groupPkgs) ->
            val lead = groupPkgs.first()
            val allChildLines = mutableListOf<CargoPackageLine>()
            groupPkgs.forEach { pkg ->
                val children = pkg.child_packages
                if (!children.isNullOrEmpty()) {
                    allChildLines.addAll(children)
                } else {
                    allChildLines.add(
                        CargoPackageLine(
                            warehouse_receipt = pkg.warehouse_receipt ?: pkg.trackingNumber,
                            receipt_number = pkg.warehouse_receipt,
                            pcs = pkg.pcs?.toDouble() ?: 1.0,
                            weight = pkg.weight ?: 0.0,
                            cbm = pkg.volume_cbm ?: pkg.cbm,
                            item_description = pkg.effectiveDescription,
                            container_position = pkg.container_position
                        )
                    )
                }
            }

            val totalPcs = groupPkgs.sumOf { it.pieces }
            val totalWeight = groupPkgs.sumOf { it.weight ?: 0.0 }
            val totalCbm = groupPkgs.sumOf { it.cbm }
            val totalCost = groupPkgs.sumOf { it.cost ?: 0.0 }
            val isAllPaid = groupPkgs.all { it.isPaid }

            PackageDisplayGroup(
                groupKey = "sea_$key",
                leadPackage = lead,
                isSeaGroup = true,
                childLines = allChildLines,
                totalPieces = totalPcs,
                totalWeight = totalWeight,
                totalCbm = totalCbm,
                totalCost = totalCost,
                isPaid = isAllPaid,
                packagesInGroup = groupPkgs
            )
        }

        airPackages + seaGroups
    }

    val paidCount = remember(roleScopedPackages) { roleScopedPackages.count { it.isPaid } }
    val unpaidCount = remember(roleScopedPackages) { roleScopedPackages.count { !it.isPaid } }
    val totalPaidRevenue = remember(roleScopedPackages) { roleScopedPackages.filter { it.isPaid }.sumOf { it.cost ?: 0.0 } }
    val totalUnpaidPending = remember(roleScopedPackages) { roleScopedPackages.filter { !it.isPaid }.sumOf { it.cost ?: 0.0 } }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DexNavySurface)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (session.role == UserRole.SALES_REP) "My Assigned Packages" else "All Cargo Packages",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text(
                            text = "${displayGroups.size} cargo rows (${filteredRawPackages.size} packages) • " + if (isOfflineMode) "Offline Mode" else "Live Cloud Sync",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOfflineMode) DexWarning else DexSuccess
                        )
                    }

                    IconButton(
                        onClick = { loadData() },
                        modifier = Modifier.testTag("refresh_packages_button")
                    ) {
                        if (isLoading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), color = DexOrange, strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = "Refresh", tint = DexOrange)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Search field
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search tracking #, client, phone, description...", color = DexTextMuted) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search", tint = DexOrange) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", tint = DexTextSecondary)
                            }
                        }
                    },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("packages_search_input")
                )

                Spacer(Modifier.height(8.dp))

                // Desktop-aligned Category Tabs:
                // All, General Cargo · Air, Special Cargo · Air, Sea Cargo, Unpaid, Paid
                val filterOptions = listOf(
                    "all" to "All",
                    "general_air" to "General Cargo · Air",
                    "special_air" to "Special Cargo · Air",
                    "sea" to "Sea Cargo",
                    "unpaid" to "Unpaid ($unpaidCount)",
                    "paid" to "Paid ($paidCount)"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    filterOptions.forEach { (key, label) ->
                        FilterChip(
                            selected = selectedCategory == key,
                            onClick = { selectedCategory = key },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = DexOrange,
                                selectedLabelColor = DexNavyBackground,
                                containerColor = DexNavyCard,
                                labelColor = DexTextSecondary
                            )
                        )
                    }
                }
            }
        },
        containerColor = DexNavyBackground
    ) { innerPadding ->
        if (displayGroups.isEmpty() && !isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Inventory2, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(56.dp))
                    Spacer(Modifier.height(12.dp))
                    Text("No cargo packages found", style = MaterialTheme.typography.titleMedium, color = DexTextSecondary)
                    Text("Try changing search query or category filter", style = MaterialTheme.typography.bodySmall, color = DexTextMuted)
                    Spacer(Modifier.height(16.dp))
                    Button(
                        onClick = { loadData() },
                        colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground)
                    ) {
                        Text("Refresh")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // REVENUE & PAYMENT ACCOUNTING SUMMARY CARD
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DexNavyBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(DexSuccess, CircleShape)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Accounted Paid",
                                        fontSize = 11.sp,
                                        color = DexSuccess,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "KES ${"%,.0f".format(totalPaidRevenue)}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "$paidCount paid packages",
                                    fontSize = 10.sp,
                                    color = DexTextSecondary
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(38.dp)
                                    .background(DexNavyBorder)
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                horizontalAlignment = Alignment.End
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .background(DexWarning, CircleShape)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Pending Unpaid",
                                        fontSize = 11.sp,
                                        color = DexWarning,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = "KES ${"%,.0f".format(totalUnpaidPending)}",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White
                                )
                                Text(
                                    text = "$unpaidCount unpaid packages",
                                    fontSize = 10.sp,
                                    color = DexTextSecondary
                                )
                            }
                        }
                    }
                }

                items(displayGroups, key = { it.groupKey }) { group ->
                    if (group.isSeaGroup) {
                        SeaCargoGroupCard(
                            group = group,
                            onRelease = { releaseDialogGroup = group },
                            onPayMpesa = { mpesaDialogPackage = group.leadPackage },
                            onCopyReminder = { reminderDialogPackage = group.leadPackage }
                        )
                    } else {
                        AirPackageCard(
                            pkg = group.leadPackage,
                            onRelease = { releaseDialogGroup = group },
                            onPayMpesa = { mpesaDialogPackage = group.leadPackage },
                            onCopyReminder = { reminderDialogPackage = group.leadPackage }
                        )
                    }
                }
            }
        }
    }

    // Release / Clear Cargo Dialog
    releaseDialogGroup?.let { group ->
        ReleaseCargoDialog(
            group = group,
            onDismiss = { releaseDialogGroup = null },
            onConfirmRelease = { collectorName, collectorPhone, paymentRef, paymentMethod ->
                scope.launch {
                    val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                    // Optimistically mark packages as paid/cleared
                    val groupIds = group.packagesInGroup.map { it.id }.toSet()
                    packages = packages.map {
                        if (it.id in groupIds) {
                            it.copy(
                                status = "cleared",
                                paid_at = now,
                                cleared_at = now,
                                collected_at = now,
                                payment_ref = paymentRef,
                                payment_method = paymentMethod
                            )
                        } else it
                    }

                    var allSuccess = true
                    for (pkg in group.packagesInGroup) {
                        val res = repository.updatePackageStatus(
                            packageId = pkg.id,
                            newStatus = "cleared",
                            paymentRef = paymentRef,
                            paymentMethod = paymentMethod,
                            collectorName = collectorName,
                            collectorPhone = collectorPhone
                        )
                        if (!res.isSuccess) allSuccess = false
                    }

                    if (allSuccess) {
                        Toast.makeText(
                            context,
                            "Released & Cleared: KES ${"%,.0f".format(group.totalCost)} accounted to Paid Revenue!",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(context, "Cargo status updated with offline synchronization.", Toast.LENGTH_SHORT).show()
                    }

                    loadData()
                    releaseDialogGroup = null
                }
            }
        )
    }

    // M-Pesa STK Push Dialog
    mpesaDialogPackage?.let { pkg ->
        MpesaStkPushDialog(
            pkg = pkg,
            repository = repository,
            onDismiss = { mpesaDialogPackage = null },
            onSuccess = { _ ->
                loadData()
            }
        )
    }

    // Copy Reminder Dialog
    reminderDialogPackage?.let { pkg ->
        ReminderSelectionDialog(
            pkg = pkg,
            onDismiss = { reminderDialogPackage = null },
            onCopy = { reminderText, lang ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("DEX Client Reminder ($lang)", reminderText))
                Toast.makeText(context, "Copied $lang reminder to clipboard!", Toast.LENGTH_SHORT).show()
                reminderDialogPackage = null
            }
        )
    }
}

/**
 * Standard Air Cargo Package Card.
 * Adheres strictly to:
 * - Only two status badges: Unpaid or Paid (using PackageStatusHelper)
 * - No tracking button
 * - Operational button: "Release / Clear"
 * - No package photos
 */
@Composable
fun AirPackageCard(
    pkg: CargoPackage,
    onRelease: () -> Unit,
    onPayMpesa: () -> Unit,
    onCopyReminder: () -> Unit
) {
    val context = LocalContext.current
    val isPaid = pkg.isPaid

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("package_card_${pkg.trackingNumber}"),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DexNavyBorder)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header: Tracking Number + Strict Status Badge (Unpaid / Paid)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.FlightTakeoff, contentDescription = null, tint = DexOrange, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = pkg.trackingNumber,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = DexOrangeLight
                    )
                }

                // Strictly two statuses: Unpaid or Paid
                UnifiedStatusBadge(isPaid = isPaid)
            }

            Spacer(Modifier.height(8.dp))

            // Consignee & Phone
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = pkg.consignee.ifBlank { "Unassigned Consignee" },
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = DexTextPrimary
                )

                pkg.phone?.let { phone ->
                    TextButton(
                        onClick = {
                            try {
                                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
                                context.startActivity(intent)
                            } catch (_: Throwable) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Phone", phone))
                                Toast.makeText(context, "Phone copied", Toast.LENGTH_SHORT).show()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Default.Phone, contentDescription = "Call", tint = DexCyan, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(phone, style = MaterialTheme.typography.labelMedium, color = DexCyan)
                    }
                }
            }

            // Goods description
            Text(
                text = pkg.effectiveDescription,
                style = MaterialTheme.typography.bodySmall,
                color = DexTextSecondary
            )

            Spacer(Modifier.height(10.dp))

            // Specs grid: Origin -> Destination, Category, Mode, Pieces, Weight, Cost
            Surface(
                color = DexNavySurfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${pkg.origin ?: "Guangzhou"} → ${pkg.effectiveDestination}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = DexTextPrimary
                        )
                        val catLabel = if (pkg.category.contains("special")) "Special Cargo · Air" else "General Cargo · Air"
                        Text(
                            text = catLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = DexCyan
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${pkg.pieces} pcs • ${pkg.weight ?: 0.0} kg",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextMuted
                        )
                        Text(
                            text = "KES ${"%,.0f".format(pkg.cost ?: 0.0)}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexOrange
                        )
                    }

                    if (!pkg.manifest_name.isNullOrBlank() || !pkg.sales_rep.isNullOrBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            pkg.manifest_name?.let {
                                Text(
                                    text = "Manifest: $it",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DexTextMuted
                                )
                            }
                            pkg.sales_rep?.let {
                                Text(
                                    text = "Rep: $it",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DexTextMuted
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Row UI: Operational button "Release / Clear" (replaces Track button), M-Pesa, Reminder
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isPaid) {
                    Button(
                        onClick = onRelease,
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DexOrange,
                            contentColor = DexNavyBackground
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Release / Clear", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                } else {
                    OutlinedButton(
                        onClick = onRelease,
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DexSuccess),
                        border = BorderStroke(1.dp, DexSuccess.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cleared / Paid", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }

                OutlinedButton(
                    onClick = onPayMpesa,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexSuccess),
                    border = BorderStroke(1.dp, DexSuccess.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("M-Pesa", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }

                OutlinedButton(
                    onClick = onCopyReminder,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reminder", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/**
 * Consolidated Sea Cargo Group Card.
 * Displays "X cargo lines" with expandable accordion showing warehouse receipt, pieces, CBM, and description.
 */
@Composable
fun SeaCargoGroupCard(
    group: PackageDisplayGroup,
    onRelease: () -> Unit,
    onPayMpesa: () -> Unit,
    onCopyReminder: () -> Unit
) {
    val context = LocalContext.current
    val lead = group.leadPackage
    var isExpanded by remember { mutableStateOf(false) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sea_cargo_card_${group.groupKey}"),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.5.dp, DexCyan.copy(alpha = 0.5f))
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Header: Sea Freight Icon + Consignment Title + Unified Status Badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.DirectionsBoat, contentDescription = null, tint = DexCyan, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            text = lead.consignee.ifBlank { "Sea Cargo Consignment" },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Text(
                            text = "Sea Cargo • ${group.childLines.size} cargo lines",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexCyan
                        )
                    }
                }

                UnifiedStatusBadge(isPaid = group.isPaid)
            }

            Spacer(Modifier.height(10.dp))

            // Specs Summary Box
            Surface(
                color = DexNavySurfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${lead.origin ?: "Guangzhou Port"} → ${lead.effectiveDestination}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = DexTextPrimary
                        )
                        Text(
                            text = lead.manifest_name ?: "Sea Manifest",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextMuted
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${group.totalPieces} pcs • ${group.totalWeight} kg • ${"%.3f".format(group.totalCbm)} CBM",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextMuted
                        )
                        Text(
                            text = "KES ${"%,.0f".format(group.totalCost)}",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexOrange
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Accordion toggle to view child cargo lines
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = DexCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isExpanded) "Hide ${group.childLines.size} cargo lines" else "View ${group.childLines.size} cargo lines (warehouse receipts)",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = DexCyan
                    )
                }

                lead.phone?.let { phone ->
                    TextButton(
                        onClick = {
                            try {
                                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
                                context.startActivity(intent)
                            } catch (_: Throwable) {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Phone", phone))
                                Toast.makeText(context, "Phone copied", Toast.LENGTH_SHORT).show()
                            }
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Icon(Icons.Default.Phone, contentDescription = "Call", tint = DexCyan, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(3.dp))
                        Text(phone, style = MaterialTheme.typography.labelSmall, color = DexCyan)
                    }
                }
            }

            // Expanded child cargo lines view
            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    group.childLines.forEachIndexed { idx, line ->
                        Surface(
                            color = DexNavySurface,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(0.5.dp, DexNavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "${idx + 1}. Receipt: ${line.warehouse_receipt ?: line.receipt_number ?: "Line"}",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        ),
                                        color = DexOrangeLight
                                    )
                                    Text(
                                        text = "${line.pcs?.toInt() ?: 1} pcs • ${line.cbm ?: 0.0} CBM",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DexCyan
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = line.item_description ?: "Sea goods",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DexTextSecondary
                                )
                                if (!line.container_position.isNullOrBlank()) {
                                    Text(
                                        text = "Container: ${line.container_position}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DexTextMuted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            // Action buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!group.isPaid) {
                    Button(
                        onClick = onRelease,
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DexOrange,
                            contentColor = DexNavyBackground
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Release / Clear", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                } else {
                    OutlinedButton(
                        onClick = onRelease,
                        modifier = Modifier.weight(1.2f),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DexSuccess),
                        border = BorderStroke(1.dp, DexSuccess.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Cleared / Paid", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                    }
                }

                OutlinedButton(
                    onClick = onPayMpesa,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexSuccess),
                    border = BorderStroke(1.dp, DexSuccess.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Payments, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("M-Pesa", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold))
                }

                OutlinedButton(
                    onClick = onCopyReminder,
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reminder", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/**
 * Unified Status Badge strictly displaying either "PAID" (green) or "UNPAID" (warning).
 */
@Composable
fun UnifiedStatusBadge(isPaid: Boolean) {
    if (isPaid) {
        Surface(
            color = DexSuccess.copy(alpha = 0.18f),
            shape = RoundedCornerShape(6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DexSuccess, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "PAID",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexSuccess
                )
            }
        }
    } else {
        Surface(
            color = DexWarning.copy(alpha = 0.18f),
            shape = RoundedCornerShape(6.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.Pending, contentDescription = null, tint = DexWarning, modifier = Modifier.size(12.dp))
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "UNPAID",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexWarning
                )
            }
        }
    }
}

/**
 * Operational Release / Clear Cargo Dialog.
 * Allows entering collector details and payment confirmation.
 */
@Composable
fun ReleaseCargoDialog(
    group: PackageDisplayGroup,
    onDismiss: () -> Unit,
    onConfirmRelease: (collectorName: String, collectorPhone: String, paymentRef: String, paymentMethod: String) -> Unit
) {
    val lead = group.leadPackage
    var collectorName by remember { mutableStateOf(lead.consignee) }
    var collectorPhone by remember { mutableStateOf(lead.phone ?: "") }
    var paymentRef by remember { mutableStateOf(lead.payment_ref ?: "") }
    var paymentMethod by remember { mutableStateOf(lead.payment_method ?: "M-Pesa") }

    val paymentMethods = listOf("M-Pesa", "Cash", "Bank Transfer", "Cheque")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    text = if (group.isSeaGroup) "Release Sea Consignment" else "Release Cargo Package",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = DexOrange
                )
                Text(
                    text = if (group.isSeaGroup) "${group.childLines.size} cargo lines • ${lead.consignee}" else lead.trackingNumber,
                    style = MaterialTheme.typography.bodySmall,
                    color = DexTextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Total amount due card
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Total Amount Due", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                            Text("KES ${"%,.0f".format(group.totalCost)}", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DexSuccess)
                        }
                        UnifiedStatusBadge(isPaid = group.isPaid)
                    }
                }

                // Collector Name
                OutlinedTextField(
                    value = collectorName,
                    onValueChange = { collectorName = it },
                    label = { Text("Collector / Client Name", color = DexTextSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Collector Phone
                OutlinedTextField(
                    value = collectorPhone,
                    onValueChange = { collectorPhone = it },
                    label = { Text("Collector Phone Number", color = DexTextSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Payment Method
                Text("Payment Method", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    paymentMethods.forEach { method ->
                        FilterChip(
                            selected = paymentMethod == method,
                            onClick = { paymentMethod = method },
                            label = { Text(method, style = MaterialTheme.typography.labelSmall) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = DexOrange,
                                selectedLabelColor = DexNavyBackground,
                                containerColor = DexNavyCard,
                                labelColor = DexTextSecondary
                            )
                        )
                    }
                }

                // Payment Reference / M-Pesa Code / Receipt
                OutlinedTextField(
                    value = paymentRef,
                    onValueChange = { paymentRef = it },
                    label = { Text("Payment Ref / Receipt # (e.g. QKH71290)", color = DexTextSecondary) },
                    placeholder = { Text("e.g. M-Pesa transaction code", color = DexTextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirmRelease(collectorName, collectorPhone, paymentRef, paymentMethod)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = DexSuccess,
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.CheckCircle, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Confirm Release & Mark Paid")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = DexTextSecondary)
            }
        },
        containerColor = DexNavySurface
    )
}

@Composable
fun ReminderSelectionDialog(
    pkg: CargoPackage,
    onDismiss: () -> Unit,
    onCopy: (String, String) -> Unit
) {
    val englishReminder = """
${pkg.trackingNumber} ${pkg.consignee}
Hello, the above freight has cleared customs and can be picked up today.
Pickup address: Kivi Milimani Hotel & apartment.
Milimani Road, Nairobi, Kenya
Contact person 1: Thomas 0790821517 (Chinese)
Contact person 2: John 0720329499 (Local)
    """.trimIndent()

    val chineseReminder = """
${pkg.trackingNumber} ${pkg.consignee}
您好，以上货物已完成清关，今天可以提货。
提货地址：Kivi Milimani Hotel & apartment。
Milimani Road, Nairobi, Kenya
联系人 1：Thomas 0790821517（中文）
联系人 2：John 0720329499（本地）
    """.trimIndent()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text("Copy Client Pickup Reminder", style = MaterialTheme.typography.titleMedium, color = DexOrange)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    "Choose reminder message language for ${pkg.consignee} (${pkg.trackingNumber}):",
                    style = MaterialTheme.typography.bodySmall,
                    color = DexTextSecondary
                )

                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("English Reminder Preview", style = MaterialTheme.typography.labelSmall, color = DexOrange)
                        Spacer(Modifier.height(4.dp))
                        Text(englishReminder, style = MaterialTheme.typography.bodySmall, color = DexTextPrimary)
                    }
                }

                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("中文提货通知预览 (Chinese)", style = MaterialTheme.typography.labelSmall, color = DexOrange)
                        Spacer(Modifier.height(4.dp))
                        Text(chineseReminder, style = MaterialTheme.typography.bodySmall, color = DexTextPrimary)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onCopy(englishReminder, "English") },
                colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground)
            ) {
                Text("Copy English")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = { onCopy(chineseReminder, "Chinese") },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrange)
            ) {
                Text("复制中文")
            }
        },
        containerColor = DexNavySurface
    )
}

@Composable
fun PackageCard(
    pkg: CargoPackage,
    onCopyReminder: () -> Unit = {},
    onUpdate: () -> Unit = {},
    onPayMpesa: () -> Unit = {}
) {
    AirPackageCard(
        pkg = pkg,
        onRelease = onUpdate,
        onPayMpesa = onPayMpesa,
        onCopyReminder = onCopyReminder
    )
}

@Composable
fun StatusBadge(status: String) {
    val isPaid = PackageStatusHelper.toDisplayStatus(status) == PackageStatusHelper.STATUS_PAID
    UnifiedStatusBadge(isPaid = isPaid)
}

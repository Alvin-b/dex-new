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
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DexRepository
import com.example.domain.CargoPackage
import com.example.domain.CargoPackageLine
import com.example.domain.PackageDetails
import com.example.domain.toPackageDetails
import com.example.domain.PackageStatusHelper
import com.example.domain.PaymentAllocation
import com.example.domain.PaymentNotification
import com.example.domain.UserRole
import com.example.domain.UserSession
import com.example.ui.theme.*
import com.example.util.ErrorFormatter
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

fun PackageDisplayGroup.toPackageDetails(): PackageDetails {
    val base = leadPackage.toPackageDetails(childLines)
    return base.copy(
        pcs = if (isSeaGroup) totalPieces else base.pcs,
        weight = if (isSeaGroup) totalWeight else base.weight,
        volumeCbm = if (isSeaGroup) totalCbm else base.volumeCbm,
        totalPriceKes = if (isSeaGroup) totalCost else base.totalPriceKes,
        status = if (isPaid) PackageStatusHelper.STATUS_PAID else PackageStatusHelper.STATUS_UNPAID,
        billingTotalCbm = if (isSeaGroup && totalCbm > 0) totalCbm else base.billingTotalCbm,
        manifestLines = childLines
    )
}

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
    var detailsDialogGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var releaseDialogGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var updateStatusDialogGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var isReleasingPackage by remember { mutableStateOf(false) }
    var reminderDialogPackage by remember { mutableStateOf<CargoPackage?>(null) }
    var mpesaDialogPackage by remember { mutableStateOf<CargoPackage?>(null) }
    var packageToDelete by remember { mutableStateOf<CargoPackage?>(null) }
    var isDeletingPackage by remember { mutableStateOf(false) }

    val isOfflineMode by repository.isOfflineMode.collectAsState()
    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
    }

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
                            onDetails = { detailsDialogGroup = group },
                            onCopyReminder = { reminderDialogPackage = group.leadPackage },
                            onRelease = { releaseDialogGroup = group },
                            onUpdate = { updateStatusDialogGroup = group },
                            onDelete = { packageToDelete = group.leadPackage }
                        )
                    } else {
                        AirPackageCard(
                            pkg = group.leadPackage,
                            onDetails = { detailsDialogGroup = group },
                            onCopyReminder = { reminderDialogPackage = group.leadPackage },
                            onRelease = { releaseDialogGroup = group },
                            onUpdate = { updateStatusDialogGroup = group },
                            onDelete = { packageToDelete = group.leadPackage }
                        )
                    }
                }
            }
        }
    }

    // Release / Mark Paid Cargo Dialog
    releaseDialogGroup?.let { group ->
        ReleaseCargoDialog(
            group = group,
            repository = repository,
            isSubmitting = isReleasingPackage,
            onDismiss = { if (!isReleasingPackage) releaseDialogGroup = null },
            onConfirmRelease = { clientName, paymentMethod, paymentRef, note, selectedNotificationId, amountToPay ->
                scope.launch {
                    isReleasingPackage = true
                    val result = if (!selectedNotificationId.isNullOrBlank()) {
                        val linkRes = repository.linkPayment(
                            notificationId = selectedNotificationId,
                            allocations = group.packagesInGroup.map { PaymentAllocation(package_id = it.id) }
                        )
                        if (linkRes.isSuccess) {
                            repository.updatePackageStatus(
                                packageId = group.leadPackage.id,
                                newStatus = "paid",
                                paymentRef = paymentRef.ifBlank { "LINKED-$selectedNotificationId" },
                                paymentMethod = paymentMethod.lowercase(),
                                collectorName = clientName,
                                cost = amountToPay
                            )
                        }
                        linkRes
                    } else {
                        repository.markPackagePaid(
                            packageId = group.leadPackage.id,
                            paymentMethod = paymentMethod.lowercase(),
                            paymentReference = paymentRef.ifBlank { "MANUAL-${System.currentTimeMillis()}" },
                            note = note,
                            childPackageIds = group.packagesInGroup.drop(1).map { it.id },
                            amount = amountToPay
                        )
                    }
                    isReleasingPackage = false

                    // Do NOT mark a package paid before the backend confirms success
                    if (result.isSuccess) {
                        val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                        val groupIds = group.packagesInGroup.map { it.id }.toSet()
                        packages = packages.map {
                            if (it.id in groupIds) {
                                it.copy(
                                    status = "paid",
                                    paid_at = now,
                                    cleared_at = now,
                                    collected_at = now,
                                    consignee = if (it.id == group.leadPackage.id && clientName.isNotBlank()) clientName else it.consignee,
                                    cost = if (it.id == group.leadPackage.id) amountToPay else it.cost,
                                    payment_ref = paymentRef,
                                    payment_method = paymentMethod
                                )
                            } else it
                        }

                        Toast.makeText(
                            context,
                            "Cargo Released: ${group.leadPackage.trackingNumber} marked Paid (KES ${"%,.0f".format(amountToPay)})",
                            Toast.LENGTH_LONG
                        ).show()
                        loadData()
                        releaseDialogGroup = null
                    } else {
                        val err = result.exceptionOrNull()?.message ?: "Error during cargo release"
                        val friendly = ErrorFormatter.formatMessage(err, "Failed to release package")
                        Toast.makeText(context, friendly, Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
    }

    // Quick Update Cargo Status Dialog
    updateStatusDialogGroup?.let { group ->
        UpdateCargoStatusDialog(
            group = group,
            onDismiss = { updateStatusDialogGroup = null },
            onConfirmUpdate = { newStatus, paymentRef, paymentMethod ->
                scope.launch {
                    var anyFailure = false
                    for (pkg in group.packagesInGroup) {
                        val res = repository.updatePackageStatus(
                            packageId = pkg.id,
                            newStatus = newStatus,
                            paymentRef = paymentRef,
                            paymentMethod = paymentMethod
                        )
                        if (!res.isSuccess) anyFailure = true
                    }
                    if (!anyFailure) {
                        Toast.makeText(context, "Status updated to ${PackageStatusHelper.toDisplayStatus(newStatus)}", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Status updated with local synchronization.", Toast.LENGTH_SHORT).show()
                    }
                    loadData()
                    updateStatusDialogGroup = null
                }
            }
        )
    }

    // Package Details Modal Bottom Sheet
    detailsDialogGroup?.let { group ->
        PackageDetailsSheet(
            packageId = group.leadPackage.id,
            initialPackage = group.leadPackage,
            initialGroup = group,
            session = session,
            repository = repository,
            onDismiss = { detailsDialogGroup = null },
            onRelease = if (!group.isPaid) {
                {
                    releaseDialogGroup = group
                    detailsDialogGroup = null
                }
            } else null,
            onUpdateStatus = {
                updateStatusDialogGroup = group
                detailsDialogGroup = null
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

    // Delete Package Confirmation Dialog
    packageToDelete?.let { pkg ->
        AlertDialog(
            onDismissRequest = { if (!isDeletingPackage) packageToDelete = null },
            containerColor = DexNavyCard,
            title = {
                Text(
                    text = "Delete Cargo Package",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to delete package ${pkg.trackingNumber} (${pkg.consignee}) from the database? It will be deleted from the backend and updated across all devices in real time.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DexTextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isDeletingPackage = true
                            val res = repository.deleteCargoPackage(pkg.id)
                            isDeletingPackage = false
                            packageToDelete = null
                            if (res.isSuccess) {
                                Toast.makeText(context, "Package ${pkg.trackingNumber} deleted successfully", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Error deleting package: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexError),
                    enabled = !isDeletingPackage
                ) {
                    if (isDeletingPackage) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                    } else {
                        Text("Delete")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { packageToDelete = null },
                    enabled = !isDeletingPackage
                ) {
                    Text("Cancel", color = DexTextSecondary)
                }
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
    onDetails: () -> Unit,
    onCopyReminder: () -> Unit,
    onRelease: () -> Unit,
    onUpdate: () -> Unit,
    onDelete: (() -> Unit)? = null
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

                // Strictly two statuses: Unpaid or Paid + optional delete
                Row(verticalAlignment = Alignment.CenterVertically) {
                    UnifiedStatusBadge(isPaid = isPaid)
                    if (onDelete != null) {
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("delete_pkg_btn_${pkg.id}")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Delete package",
                                tint = DexTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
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

            // Actions: [Details] [Copy reminder] [Release] [Update]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // [Details]
                OutlinedButton(
                    onClick = onDetails,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("details_button_${pkg.id}"),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrange),
                    border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Details", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }

                // [Copy reminder]
                OutlinedButton(
                    onClick = onCopyReminder,
                    modifier = Modifier
                        .weight(1.1f)
                        .testTag("copy_reminder_button_${pkg.id}"),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Copy reminder", style = MaterialTheme.typography.labelSmall)
                }

                // [Release] (ONLY on unpaid packages!)
                if (!isPaid) {
                    Button(
                        onClick = onRelease,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("release_button_${pkg.id}"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DexSuccess,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Release", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }

                // [Update]
                OutlinedButton(
                    onClick = onUpdate,
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("update_button_${pkg.id}"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (isPaid) DexSuccess else DexOrange
                    ),
                    border = BorderStroke(1.dp, (if (isPaid) DexSuccess else DexOrange).copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Update", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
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
    onDetails: () -> Unit,
    onCopyReminder: () -> Unit,
    onRelease: () -> Unit,
    onUpdate: () -> Unit,
    onDelete: (() -> Unit)? = null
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

                Row(verticalAlignment = Alignment.CenterVertically) {
                    UnifiedStatusBadge(isPaid = group.isPaid)
                    if (onDelete != null) {
                        Spacer(Modifier.width(4.dp))
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("delete_sea_group_${group.groupKey}")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Delete package",
                                tint = DexTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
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

            // Actions: [Details] [Copy reminder] [Release] [Update]
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // [Details]
                OutlinedButton(
                    onClick = onDetails,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("details_button_${group.groupKey}"),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrange),
                    border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Details", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                }

                // [Copy reminder]
                OutlinedButton(
                    onClick = onCopyReminder,
                    modifier = Modifier
                        .weight(1.1f)
                        .testTag("copy_reminder_button_${group.groupKey}"),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Copy reminder", style = MaterialTheme.typography.labelSmall)
                }

                // [Release] (ONLY on unpaid parent packages!)
                if (!group.isPaid) {
                    Button(
                        onClick = onRelease,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("release_button_${group.groupKey}"),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DexSuccess,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("Release", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }

                // [Update]
                OutlinedButton(
                    onClick = onUpdate,
                    modifier = Modifier
                        .weight(0.9f)
                        .testTag("update_button_${group.groupKey}"),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (group.isPaid) DexSuccess else DexOrange
                    ),
                    border = BorderStroke(1.dp, (if (group.isPaid) DexSuccess else DexOrange).copy(alpha = 0.6f)),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(3.dp))
                    Text("Update", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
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
 * Fulfills requirements:
 * - Client name
 * - Parent tracking number
 * - Number of child cargo lines for grouped Sea Cargo
 * - Package/category type
 * - Total amount due
 * - Currency, normally KES
 * - Payment method selector: Cash, M-Pesa, Bank transfer, Other
 * - Payment reference field (e.g., receipt or transaction ID)
 * - Optional payment note
 * - Optional "Attach payment evidence" action
 * - Confirm payment and release button
 * - Does NOT mark a package paid before backend confirms success
 */
@Composable
fun ReleaseCargoDialog(
    group: PackageDisplayGroup,
    repository: DexRepository,
    isSubmitting: Boolean = false,
    onDismiss: () -> Unit,
    onConfirmRelease: (
        clientName: String,
        paymentMethod: String,
        paymentRef: String,
        note: String?,
        selectedNotificationId: String?,
        amountToPay: Double
    ) -> Unit
) {
    val lead = group.leadPackage
    var clientName by remember { mutableStateOf(lead.consignee) }
    var paymentRef by remember { mutableStateOf(lead.payment_ref ?: "") }
    var paymentMethod by remember { mutableStateOf("M-Pesa") }
    var note by remember { mutableStateOf("") }
    var amountToPayText by remember {
        mutableStateOf(if (group.totalCost > 0) "%.0f".format(group.totalCost) else "0")
    }

    val paymentMethods = listOf("Cash", "M-Pesa", "Bank transfer", "Other")

    var unlinkedNotifications by remember { mutableStateOf<List<PaymentNotification>>(emptyList()) }
    var selectedNotificationId by remember { mutableStateOf<String?>(null) }
    var showEvidenceSelector by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            unlinkedNotifications = repository.getPaymentNotifications().filter { it.status != "LINKED" }
        } catch (_: Throwable) {}
    }

    val parsedAmount = amountToPayText.toDoubleOrNull() ?: group.totalCost
    val isAmountChanged = Math.abs(parsedAmount - group.totalCost) > 0.01

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        title = {
            Column {
                Text(
                    text = if (group.isSeaGroup) "Release Sea Consignment" else "Release Cargo Package",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = DexOrange
                )
                Text(
                    text = "Tracking: ${lead.trackingNumber}",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                    color = DexTextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Summary Card (Client, Tracking, Child lines, Type, Amount due, Currency)
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("System Rate Amount", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                                Text(
                                    text = "KES ${"%,.0f".format(group.totalCost)}",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                    color = if (isAmountChanged) DexTextMuted else DexSuccess
                                )
                            }
                            UnifiedStatusBadge(isPaid = group.isPaid)
                        }

                        Divider(color = DexNavyBorder.copy(alpha = 0.5f))

                        Text(
                            text = "Client: ${lead.consignee.ifBlank { "Unassigned" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextPrimary
                        )
                        Text(
                            text = "Mode: " + if (group.isSeaGroup) "Sea Cargo (Consolidated)" else (lead.mode.ifBlank { "Air Cargo" }),
                            style = MaterialTheme.typography.bodySmall,
                            color = DexCyan
                        )
                        if (group.isSeaGroup) {
                            Text(
                                text = "Consolidated Lines: ${group.childLines.size} cargo lines (${group.packagesInGroup.size} package items)",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                color = DexOrangeLight
                            )
                        }
                    }
                }

                // Editable Total Amount to be Paid
                Surface(
                    color = DexNavyInput,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (isAmountChanged) DexOrange else DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Total Amount to be Paid",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexTextPrimary
                            )
                            if (isAmountChanged) {
                                Surface(
                                    color = DexOrange.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = "EDITED",
                                        color = DexOrange,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = amountToPayText,
                            onValueChange = { amountToPayText = it },
                            label = { Text("Amount to be Paid (KES) *", color = DexOrange) },
                            prefix = { Text("KES ", color = DexSuccess, fontWeight = FontWeight.Bold) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = if (isAmountChanged) DexOrange else DexNavyBorder,
                                focusedTextColor = DexSuccess,
                                unfocusedTextColor = DexSuccess,
                                focusedContainerColor = DexNavySurface,
                                unfocusedContainerColor = DexNavySurface
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("release_edit_amount_input")
                        )

                        Text(
                            text = if (isAmountChanged) {
                                "Adjusted from KES ${"%,.0f".format(group.totalCost)}. This updated amount will be used in calculations across the whole system."
                            } else {
                                "You can edit this amount for negotiated discounts or warehouse fee adjustments."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isAmountChanged) DexOrangeLight else DexTextMuted
                        )
                    }
                }

                // Client / Collector Name
                OutlinedTextField(
                    value = clientName,
                    onValueChange = { clientName = it },
                    label = { Text("Client / Collector Name", color = DexTextSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Payment Method Selector: Cash, M-Pesa, Bank transfer, Other
                Text("Payment Method", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    paymentMethods.forEach { method ->
                        FilterChip(
                            selected = paymentMethod.equals(method, ignoreCase = true),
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

                // Payment Reference Field
                OutlinedTextField(
                    value = paymentRef,
                    onValueChange = { paymentRef = it },
                    label = { Text("Payment Reference (e.g. Receipt / M-Pesa / Ref)", color = DexTextSecondary) },
                    placeholder = { Text("e.g. QKH71290 or REC-1029", color = DexTextMuted) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Optional Payment Note
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Payment Note (optional)", color = DexTextSecondary) },
                    placeholder = { Text("e.g. Paid in cash at warehouse counter", color = DexTextMuted) },
                    singleLine = false,
                    maxLines = 2,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                // Optional Attach Payment Evidence action
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showEvidenceSelector = !showEvidenceSelector },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.AttachFile, contentDescription = null, tint = DexCyan, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (selectedNotificationId != null) "Payment Evidence Linked" else "Attach Payment Evidence (Optional)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selectedNotificationId != null) DexSuccess else DexTextPrimary
                                )
                            }
                            Icon(
                                if (showEvidenceSelector) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = DexTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        if (selectedNotificationId != null) {
                            Spacer(Modifier.height(4.dp))
                            val linked = unlinkedNotifications.find { it.id == selectedNotificationId }
                            Text(
                                text = "Selected: ${linked?.sender_phone ?: linked?.notification_number ?: "Evidence"} (KES ${linked?.amount ?: 0.0})",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexSuccess
                            )
                        }

                        if (showEvidenceSelector) {
                            Spacer(Modifier.height(8.dp))
                            if (unlinkedNotifications.isEmpty()) {
                                Text(
                                    text = "No unlinked payment notifications found. Enter manual payment reference above.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DexTextMuted
                                )
                            } else {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    TextButton(
                                        onClick = { selectedNotificationId = null; showEvidenceSelector = false },
                                        contentPadding = PaddingValues(0.dp)
                                    ) {
                                        Text("None (Direct Manual Payment)", style = MaterialTheme.typography.labelSmall, color = DexOrange)
                                    }
                                    unlinkedNotifications.take(5).forEach { notif ->
                                        Surface(
                                            color = if (selectedNotificationId == notif.id) DexOrange.copy(alpha = 0.2f) else DexNavySurface,
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, if (selectedNotificationId == notif.id) DexOrange else DexNavyBorder),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedNotificationId = notif.id
                                                    if (!notif.mpesa_receipt.isNullOrBlank()) {
                                                        paymentRef = notif.mpesa_receipt
                                                    }
                                                    showEvidenceSelector = false
                                                }
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = notif.sender_phone ?: notif.notification_number ?: "Unspecified Sender",
                                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                                        color = DexTextPrimary
                                                    )
                                                    Text(
                                                        text = "Ref: ${notif.mpesa_receipt ?: notif.notification_number ?: notif.id.take(8)}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = DexTextSecondary
                                                    )
                                                }
                                                Text(
                                                    text = "KES ${notif.amount ?: 0.0}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = DexSuccess
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val finalAmount = amountToPayText.toDoubleOrNull() ?: group.totalCost
            Button(
                onClick = {
                    onConfirmRelease(clientName, paymentMethod, paymentRef, note.ifBlank { null }, selectedNotificationId, finalAmount)
                },
                enabled = !isSubmitting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DexSuccess,
                    contentColor = Color.White
                ),
                modifier = Modifier.testTag("confirm_release_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Releasing...")
                } else {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Confirm & Release (KES ${"%,.0f".format(finalAmount)})")
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !isSubmitting
            ) {
                Text("Cancel", color = DexTextSecondary)
            }
        },
        containerColor = DexNavySurface
    )
}

/**
 * Quick Update Cargo Status Dialog.
 */
@Composable
fun UpdateCargoStatusDialog(
    group: PackageDisplayGroup,
    onDismiss: () -> Unit,
    onConfirmUpdate: (newStatus: String, paymentRef: String?, paymentMethod: String?) -> Unit
) {
    val lead = group.leadPackage
    var selectedStatus by remember { mutableStateOf(if (group.isPaid) PackageStatusHelper.STATUS_PAID else PackageStatusHelper.STATUS_UNPAID) }
    var paymentRef by remember { mutableStateOf(lead.payment_ref ?: "") }
    var paymentMethod by remember { mutableStateOf(lead.payment_method ?: "M-Pesa") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Update Cargo Status", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DexOrange)
                Text(lead.trackingNumber, style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Status", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(PackageStatusHelper.STATUS_UNPAID, PackageStatusHelper.STATUS_PAID).forEach { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = st },
                            label = { Text(st, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (st == PackageStatusHelper.STATUS_PAID) DexSuccess else DexWarning,
                                selectedLabelColor = Color.White,
                                containerColor = DexNavyCard,
                                labelColor = DexTextSecondary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                OutlinedTextField(
                    value = paymentRef,
                    onValueChange = { paymentRef = it },
                    label = { Text("Payment Ref / Receipt #", color = DexTextSecondary) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = DexOrange,
                        unfocusedBorderColor = DexNavyBorder,
                        focusedTextColor = DexTextPrimary,
                        unfocusedTextColor = DexTextPrimary
                    ),
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = paymentMethod,
                    onValueChange = { paymentMethod = it },
                    label = { Text("Payment Method", color = DexTextSecondary) },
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
                    val backendStatus = PackageStatusHelper.toBackendStatus(selectedStatus)
                    onConfirmUpdate(backendStatus, paymentRef.ifBlank { null }, paymentMethod.ifBlank { null })
                },
                colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground)
            ) {
                Text("Save Changes", fontWeight = FontWeight.Bold)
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
    onDetails: () -> Unit = {},
    onCopyReminder: () -> Unit = {},
    onRelease: () -> Unit = {},
    onUpdate: () -> Unit = {}
) {
    AirPackageCard(
        pkg = pkg,
        onDetails = onDetails,
        onCopyReminder = onCopyReminder,
        onRelease = onRelease,
        onUpdate = onUpdate
    )
}

@Composable
fun StatusBadge(status: String) {
    val isPaid = PackageStatusHelper.toDisplayStatus(status) == PackageStatusHelper.STATUS_PAID
    UnifiedStatusBadge(isPaid = isPaid)
}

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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.domain.belongsTo
import com.example.ui.components.DexSearchBar
import com.example.ui.components.LinkPackageToPaymentDialog
import com.example.ui.components.PickUnlinkedPaymentDialog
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
    val packagesInGroup: List<CargoPackage>,
    /** Normalized payment state (unpaid/part_paid/paid/invoice). */
    val paymentStatus: String = PackageStatusHelper.PAY_UNPAID,
    val isReleased: Boolean = false
) {
    /** Fully paid but not yet handed over: physical Release is available. */
    val canRelease: Boolean
        get() = paymentStatus == PackageStatusHelper.PAY_PAID && !isReleased

    val displayLabel: String
        get() = if (isReleased) PackageStatusHelper.STATUS_RELEASED
        else PackageStatusHelper.paymentLabel(paymentStatus)
}

fun PackageDisplayGroup.toPackageDetails(): PackageDetails {
    val base = leadPackage.toPackageDetails(childLines)
    return base.copy(
        pcs = if (isSeaGroup) totalPieces else base.pcs,
        weight = if (isSeaGroup) totalWeight else base.weight,
        volumeCbm = if (isSeaGroup) totalCbm else base.volumeCbm,
        totalPriceKes = if (isSeaGroup) totalCost else base.totalPriceKes,
        status = displayLabel,
        paymentStatus = paymentStatus,
        isReleased = isReleased,
        billingTotalCbm = if (isSeaGroup && totalCbm > 0) totalCbm else base.billingTotalCbm,
        manifestLines = childLines
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackagesScreen(
    session: UserSession,
    repository: DexRepository,
    onTrackPackage: (String) -> Unit = {},
    initialCategory: String = "all",
    permissionGrant: com.example.domain.PermissionGrant? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember(initialCategory) { mutableStateOf(initialCategory) }
    var isLoading by remember { mutableStateOf(false) }

    // Dialog states
    var detailsDialogGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var releaseDialogGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var linkPackageGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var isLinkingPayment by remember { mutableStateOf(false) }
    var showPickPaymentDialog by remember { mutableStateOf(false) }
    var selectedNotifForMultiLink by remember { mutableStateOf<PaymentNotification?>(null) }
    var updateStatusDialogGroup by remember { mutableStateOf<PackageDisplayGroup?>(null) }
    var isReleasingPackage by remember { mutableStateOf(false) }
    var reminderDialogPackage by remember { mutableStateOf<CargoPackage?>(null) }
    var mpesaDialogPackage by remember { mutableStateOf<CargoPackage?>(null) }
    var packageToDelete by remember { mutableStateOf<CargoPackage?>(null) }
    var isDeletingPackage by remember { mutableStateOf(false) }

    val isOfflineMode by repository.isOfflineMode.collectAsState()
    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()
    val realtimeNotifications by repository.paymentNotificationsFlow.collectAsStateWithLifecycle()

    // Desktop action gating: admins always allowed; with no grant yet, keep
    // the previous role-based behaviour until permissions resolve.
    val grant = permissionGrant
    fun canDo(actionId: String): Boolean =
        session.role == UserRole.ADMIN || grant == null || grant.canDo(actionId)
    val canLinkPayment = canDo("link_payment")
    val canReleaseAction = canDo("release")
    val canRemindAction = canDo("reminder")
    val canDeletePackage = session.role == UserRole.ADMIN || grant == null ||
        session.role == UserRole.LOGISTICS_MANAGER

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
    }

    fun loadData() {
        scope.launch {
            isLoading = true
            try {
                packages = repository.getPackages(forceOnline = true)
                repository.getPaymentNotifications()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadData()
    }

    val unlinkedNotifications = remember(realtimeNotifications) {
        realtimeNotifications.filter { !it.status.equals("LINKED", ignoreCase = true) }
    }

    // Role-specific scoping: sales reps only ever see their own packages
    // (commission owner first, legacy owner fields second). No fallback to
    // the full list — that leaked other reps' cargo on desktop parity.
    val roleScopedPackages = remember(packages, session) {
        if (session.role == UserRole.SALES_REP) {
            packages.filter { it.belongsTo(session.employeeId, session.name, session.email) }
        } else {
            packages
        }
    }

    val filteredRawPackages = remember(roleScopedPackages, searchQuery, selectedCategory) {
        roleScopedPackages.filter { pkg ->
            val cat = pkg.category.lowercase()
            val mode = pkg.mode.lowercase()
            val isSea = cat == "sea" || mode.contains("sea") || pkg.isSeaGroup

            val categoryMatch = when (selectedCategory) {
                "all" -> true
                "air" -> !isSea
                "general_air" -> !isSea && (cat.contains("general") || mode.contains("air")) && !cat.contains("special")
                "special_air" -> !isSea && cat.contains("special")
                "sea" -> isSea
                "unpaid" -> pkg.paymentStatus == PackageStatusHelper.PAY_UNPAID && !pkg.isReleased
                "part_paid" -> pkg.paymentStatus == PackageStatusHelper.PAY_PART_PAID && !pkg.isReleased
                "invoice" -> pkg.paymentStatus == PackageStatusHelper.PAY_INVOICE && !pkg.isReleased
                "paid" -> pkg.paymentStatus == PackageStatusHelper.PAY_PAID && !pkg.isReleased
                "ready_release" -> pkg.canBeCollected
                "released" -> pkg.isReleased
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
                packagesInGroup = listOf(pkg),
                paymentStatus = pkg.paymentStatus,
                isReleased = pkg.isReleased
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
            val groupPaymentStatus = when {
                groupPkgs.all { it.paymentStatus == PackageStatusHelper.PAY_PAID || it.isReleased } ->
                    PackageStatusHelper.PAY_PAID
                groupPkgs.any { it.paymentStatus == PackageStatusHelper.PAY_PAID || it.paymentStatus == PackageStatusHelper.PAY_PART_PAID } ->
                    PackageStatusHelper.PAY_PART_PAID
                groupPkgs.all { it.paymentStatus == PackageStatusHelper.PAY_INVOICE } ->
                    PackageStatusHelper.PAY_INVOICE
                else -> PackageStatusHelper.PAY_UNPAID
            }
            val groupReleased = groupPkgs.all { it.isReleased }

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
                packagesInGroup = groupPkgs,
                paymentStatus = groupPaymentStatus,
                isReleased = groupReleased
            )
        }

        airPackages + seaGroups
    }

    val paidCount = remember(roleScopedPackages) { roleScopedPackages.count { it.isPaid } }
    val unpaidCount = remember(roleScopedPackages) { roleScopedPackages.count { !it.isPaid } }
    val totalPaidRevenue = remember(roleScopedPackages) { roleScopedPackages.filter { it.isPaid }.sumOf { it.cost ?: 0.0 } }
    val totalUnpaidPending = remember(roleScopedPackages) { roleScopedPackages.filter { !it.isPaid }.sumOf { it.cost ?: 0.0 } }

    val unpaidGroups = remember(displayGroups) { displayGroups.filter { !it.isPaid } }
    val paidGroups = remember(displayGroups) { displayGroups.filter { it.isPaid } }

    Scaffold(
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DexNavyBackground)
                    .padding(top = 8.dp, bottom = 4.dp)
            ) {
                // Title + Link Payment + Refresh (clean single row, exact horizontal alignment)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = if (session.role == UserRole.SALES_REP) "My Cargo" else "Packages",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(if (isOfflineMode) DexWarning else DexSuccess, CircleShape)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (canLinkPayment) {
                            FilledTonalButton(
                                onClick = { showPickPaymentDialog = true },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = if (unlinkedNotifications.isNotEmpty()) DexOrangePill else DexNavySurface,
                                    contentColor = if (unlinkedNotifications.isNotEmpty()) DexOrangeLight else DexTextSecondary
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .heightIn(min = 36.dp)
                                    .testTag("packages_link_payment_banner_button")
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = if (unlinkedNotifications.isNotEmpty()) "Link (${unlinkedNotifications.size})" else "Link",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }

                        IconButton(
                            onClick = { loadData() },
                            modifier = Modifier.testTag("refresh_packages_button")
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = DexOrange,
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh packages", tint = DexTextSecondary)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // Search bar (symmetric 16.dp margins)
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    DexSearchBar(
                        query = searchQuery,
                        onQueryChange = { searchQuery = it },
                        placeholder = "Search tracking #, client, phone...",
                        inputTestTag = "packages_search_input"
                    )
                }

                Spacer(Modifier.height(8.dp))

                // Uniform FilterChip strip (proper M3 sizing and 48.dp touch targets)
                val filterOptions = listOf(
                    "all" to "All (${roleScopedPackages.size})",
                    "unpaid" to "Unpaid ($unpaidCount)",
                    "part_paid" to "Part paid",
                    "invoice" to "Invoice",
                    "paid" to "Paid ($paidCount)",
                    "ready_release" to "Ready to release",
                    "released" to "Released",
                    "air" to "Air",
                    "sea" to "Sea"
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    filterOptions.forEach { (key, label) ->
                        val isSelected = selectedCategory == key
                        FilterChip(
                            selected = isSelected,
                            onClick = { selectedCategory = key },
                            label = {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    maxLines = 1
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = isSelected,
                                borderColor = DexNavyBorder,
                                selectedBorderColor = DexOrange
                            ),
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = DexNavyCard,
                                labelColor = DexTextSecondary,
                                selectedContainerColor = DexOrange,
                                selectedLabelColor = DexNavyBackground
                            )
                        )
                    }
                }
            }
        },
        containerColor = DexNavyBackground
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (displayGroups.isEmpty() && !isLoading) {
                item {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        color = DexNavyCard,
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DexNavyBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 36.dp, horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.Inventory2, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(44.dp))
                            Spacer(Modifier.height(12.dp))
                            Text("No packages found", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold), color = DexTextPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text("Try clearing your search or changing filters", style = MaterialTheme.typography.bodySmall, color = DexTextMuted)
                            Spacer(Modifier.height(16.dp))
                            FilledTonalButton(
                                onClick = {
                                    searchQuery = ""
                                    selectedCategory = "all"
                                    loadData()
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = DexOrangePill, contentColor = DexOrangeLight),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Reset filters", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else if (selectedCategory == "all") {
                // Grouped sections: Unpaid first (action needed), then Paid (history)
                if (unpaidGroups.isNotEmpty()) {
                    item(key = "header_unpaid") {
                        PackageSectionHeader(
                            title = "Unpaid",
                            count = unpaidGroups.size,
                            subtitle = "KES ${"%,.0f".format(totalUnpaidPending)} due",
                            accent = DexWarning
                        )
                    }
                    items(unpaidGroups, key = { it.groupKey }) { group ->
                        PackageGroupItem(
                            group = group,
                            onDetails = { detailsDialogGroup = group },
                            onCopyReminder = if (canRemindAction) { { reminderDialogPackage = group.leadPackage } } else { {} },
                            onLinkPayment = if (canLinkPayment) { { linkPackageGroup = group } } else { {} },
                            onRelease = { releaseDialogGroup = group },
                            onPayMpesa = if (canLinkPayment) { { mpesaDialogPackage = group.leadPackage } } else null,
                            onUpdate = { updateStatusDialogGroup = group },
                            onDelete = if (canDeletePackage) { { packageToDelete = group.leadPackage } } else null
                        )
                    }
                }

                if (paidGroups.isNotEmpty()) {
                    item(key = "header_paid") {
                        PackageSectionHeader(
                            title = "Paid",
                            count = paidGroups.size,
                            subtitle = "KES ${"%,.0f".format(totalPaidRevenue)}",
                            accent = DexSuccess,
                            modifier = Modifier.padding(top = if (unpaidGroups.isNotEmpty()) 10.dp else 0.dp)
                        )
                    }
                    items(paidGroups, key = { it.groupKey }) { group ->
                        PackageGroupItem(
                            group = group,
                            onDetails = { detailsDialogGroup = group },
                            onCopyReminder = if (canRemindAction) { { reminderDialogPackage = group.leadPackage } } else { {} },
                            onLinkPayment = if (canLinkPayment && !group.isPaid) { { linkPackageGroup = group } } else { {} },
                            onRelease = { releaseDialogGroup = group },
                            onPayMpesa = null,
                            onUpdate = { updateStatusDialogGroup = group },
                            onDelete = if (canDeletePackage) { { packageToDelete = group.leadPackage } } else null
                        )
                    }
                }
            } else {
                // Filtered view: single clean count line
                item(key = "header_filtered") {
                    Text(
                        text = "${displayGroups.size} shipment${if (displayGroups.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = DexTextMuted,
                        modifier = Modifier.padding(top = 4.dp, bottom = 2.dp, start = 2.dp)
                    )
                }
                items(displayGroups, key = { it.groupKey }) { group ->
                    PackageGroupItem(
                        group = group,
                        onDetails = { detailsDialogGroup = group },
                        onCopyReminder = if (canRemindAction) { { reminderDialogPackage = group.leadPackage } } else { {} },
                        onLinkPayment = if (canLinkPayment && !group.isPaid) { { linkPackageGroup = group } } else { {} },
                        onRelease = { releaseDialogGroup = group },
                        onPayMpesa = if (canLinkPayment && !group.isPaid) { { mpesaDialogPackage = group.leadPackage } } else null,
                        onUpdate = { updateStatusDialogGroup = group },
                        onDelete = if (canDeletePackage) { { packageToDelete = group.leadPackage } } else null
                    )
                }
            }
        }
    }

    // Pick unlinked payment receipt first -> opens MultiSelectLinkDialog
    if (showPickPaymentDialog) {
        PickUnlinkedPaymentDialog(
            unlinkedNotifications = unlinkedNotifications,
            onDismiss = { showPickPaymentDialog = false },
            onSelectNotification = { notif ->
                showPickPaymentDialog = false
                selectedNotifForMultiLink = notif
            }
        )
    }

    // Multi-select packages for a chosen payment notification
    selectedNotifForMultiLink?.let { notif ->
        MultiSelectLinkDialog(
            notif = notif,
            allPackages = packages,
            onDismiss = { selectedNotifForMultiLink = null },
            onConfirm = { allocations ->
                scope.launch {
                    val res = repository.linkPayment(notif.id, allocations)
                    selectedNotifForMultiLink = null
                    if (res.isSuccess) {
                        Toast.makeText(
                            context,
                            "Payment linked across ${allocations.size} package(s)!",
                            Toast.LENGTH_LONG
                        ).show()
                        loadData()
                    } else {
                        Toast.makeText(context, "Payment linked with offline cache.", Toast.LENGTH_SHORT).show()
                        loadData()
                    }
                }
            }
        )
    }

    // Direct Link Payment Dialog for a specific package or sea group
    linkPackageGroup?.let { group ->
        LinkPackageToPaymentDialog(
            group = group,
            repository = repository,
            isSubmitting = isLinkingPayment,
            onDismiss = { if (!isLinkingPayment) linkPackageGroup = null },
            onConfirmLink = { notif, allocations ->
                scope.launch {
                    isLinkingPayment = true
                    val res = repository.linkPayment(notif.id, allocations)
                    isLinkingPayment = false
                    if (res.isSuccess) {
                        val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                        val groupIds = group.packagesInGroup.map { it.id }.toSet()
                        packages = packages.map {
                            if (it.id in groupIds) {
                                it.copy(
                                    payment_status = "paid",
                                    paid_at = now,
                                    payment_ref = notif.mpesa_receipt ?: notif.notification_number ?: notif.id,
                                    payment_method = "PAYMENT_EVIDENCE"
                                )
                            } else it
                        }
                        Toast.makeText(
                            context,
                            "Linked ${group.leadPackage.trackingNumber} to ${notif.notification_number ?: "Payment Receipt"}!",
                            Toast.LENGTH_LONG
                        ).show()
                        linkPackageGroup = null
                        loadData()
                    } else {
                        val err = res.exceptionOrNull()?.message ?: "Failed to link payment"
                        Toast.makeText(context, ErrorFormatter.formatMessage(err, "Link Payment Failed"), Toast.LENGTH_LONG).show()
                    }
                }
            }
        )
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
                    // Already fully paid: this is the physical handover only.
                    // Payment state is not touched (desktop releaseCargo).
                    if (group.canRelease) {
                        var releaseOk = true
                        for (pkg in group.packagesInGroup) {
                            val r = repository.releaseCargo(pkg.id)
                            if (r.isFailure) releaseOk = false
                        }
                        isReleasingPackage = false
                        if (releaseOk) {
                            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                            val groupIds = group.packagesInGroup.map { it.id }.toSet()
                            packages = packages.map {
                                if (it.id in groupIds) {
                                    it.copy(
                                        collected_at = now,
                                        status = "collected",
                                        consignee = if (it.id == group.leadPackage.id && clientName.isNotBlank()) clientName else it.consignee
                                    )
                                } else it
                            }
                            Toast.makeText(
                                context,
                                "Cargo released: ${group.leadPackage.trackingNumber} handed over to ${clientName.ifBlank { group.leadPackage.consignee }}",
                                Toast.LENGTH_LONG
                            ).show()
                            loadData()
                            releaseDialogGroup = null
                        } else {
                            Toast.makeText(context, "Release failed. Please retry.", Toast.LENGTH_LONG).show()
                        }
                        return@launch
                    }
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

                    if (result.isSuccess) {
                        val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                        val groupIds = group.packagesInGroup.map { it.id }.toSet()
                        packages = packages.map {
                            if (it.id in groupIds) {
                                it.copy(
                                    payment_status = "paid",
                                    paid_at = now,
                                    consignee = if (it.id == group.leadPackage.id && clientName.isNotBlank()) clientName else it.consignee,
                                    cost = if (it.id == group.leadPackage.id) amountToPay else it.cost,
                                    payment_ref = paymentRef,
                                    payment_method = paymentMethod
                                )
                            } else it
                        }

                        Toast.makeText(
                            context,
                            "Marked paid: ${group.leadPackage.trackingNumber} (KES ${"%,.0f".format(amountToPay)}). Use Release when the cargo is handed over.",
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
            onReleaseCargo = if (canReleaseAction) {
                {
                    updateStatusDialogGroup = null
                    releaseDialogGroup = group
                }
            } else null,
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
            onRelease = if (!group.isReleased && canReleaseAction) {
                {
                    releaseDialogGroup = group
                    detailsDialogGroup = null
                }
            } else null,
            onLinkPayment = if (!group.isPaid && canLinkPayment) {
                {
                    linkPackageGroup = group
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

@Composable
private fun PackageSectionHeader(
    title: String,
    count: Int,
    subtitle: String,
    accent: Color,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .background(accent, CircleShape)
            )
            Text(
                text = "$title ($count)",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = DexTextPrimary
            )
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = DexTextMuted
        )
    }
}

@Composable
private fun PackageGroupItem(
    group: PackageDisplayGroup,
    onDetails: () -> Unit,
    onCopyReminder: () -> Unit,
    onLinkPayment: () -> Unit,
    onRelease: () -> Unit,
    onPayMpesa: (() -> Unit)?,
    onUpdate: () -> Unit,
    onDelete: (() -> Unit)?
) {
    if (group.isSeaGroup) {
        SeaCargoGroupCard(
            group = group,
            onDetails = onDetails,
            onCopyReminder = onCopyReminder,
            onLinkPayment = onLinkPayment,
            onRelease = onRelease,
            onPayMpesa = onPayMpesa,
            onUpdate = onUpdate,
            onDelete = onDelete
        )
    } else {
        AirPackageCard(
            pkg = group.leadPackage,
            onDetails = onDetails,
            onCopyReminder = onCopyReminder,
            onLinkPayment = onLinkPayment,
            onRelease = onRelease,
            onPayMpesa = onPayMpesa,
            onUpdate = onUpdate,
            onDelete = onDelete
        )
    }
}

@Composable
private fun PackageStatusLabel(label: String) {
    val color = when (label) {
        PackageStatusHelper.STATUS_PAID -> DexSuccess
        PackageStatusHelper.STATUS_PART_PAID -> DexGold
        PackageStatusHelper.STATUS_INVOICE -> DexPurple
        PackageStatusHelper.STATUS_RELEASED -> DexCyan
        else -> DexWarning
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(color, CircleShape)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = color
        )
    }
}

/**
 * Clean, quiet Air Cargo card with strict 2-column alignment.
 * Paid cards show zero bottom button bar; tap card to view details.
 */
@Composable
fun AirPackageCard(
    pkg: CargoPackage,
    onDetails: () -> Unit,
    onCopyReminder: () -> Unit,
    onLinkPayment: () -> Unit = {},
    onRelease: () -> Unit,
    onPayMpesa: (() -> Unit)? = null,
    onUpdate: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val isPaid = pkg.isPaid
    val showActions = !pkg.isReleased
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onDetails() }
            .testTag("package_card_${pkg.trackingNumber}"),
        color = DexNavyCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DexNavyBorder.copy(alpha = if (isPaid) 0.55f else 0.9f))
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = if (showActions) 4.dp else 14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(DexOrange.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.FlightTakeoff,
                        contentDescription = "Air Freight",
                        tint = DexOrange,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = pkg.consignee.ifBlank { pkg.trackingNumber },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = DexTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "${pkg.trackingNumber}  •  ${pkg.pieces} pcs  •  ${pkg.weight ?: 0.0} kg",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = DexTextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "KES ${"%,.0f".format(pkg.cost ?: 0.0)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = DexTextPrimary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(2.dp))
                    PackageStatusLabel(label = pkg.displayStatus)
                }

                if (isPaid) {
                    PackageOverflowMenu(
                        expanded = menuExpanded,
                        onExpandChange = { menuExpanded = it },
                        phone = pkg.phone,
                        onDetails = onDetails,
                        onPayMpesa = null,
                        onCopyReminder = onCopyReminder,
                        onUpdate = onUpdate,
                        onDelete = onDelete,
                        context = context,
                        tagSuffix = pkg.id
                    )
                } else {
                    Spacer(Modifier.width(10.dp))
                }
            }

            if (showActions) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(
                    color = DexNavyBorder.copy(alpha = 0.5f),
                    modifier = Modifier.padding(end = 10.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!pkg.isPaid) {
                            TextButton(
                                onClick = onLinkPayment,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("link_payment_button_${pkg.id}")
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = DexOrange, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Link Payment", color = DexOrange, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }

                            TextButton(
                                onClick = onRelease,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("release_button_${pkg.id}")
                            ) {
                                Text("Mark Paid", color = DexSuccess, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                            }
                        } else if (pkg.canBeCollected) {
                            // Paid but not handed over yet: physical release.
                            TextButton(
                                onClick = onRelease,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("release_button_${pkg.id}")
                            ) {
                                Icon(Icons.Default.AssignmentTurnedIn, contentDescription = null, tint = DexSuccess, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Release", color = DexSuccess, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }

                    PackageOverflowMenu(
                        expanded = menuExpanded,
                        onExpandChange = { menuExpanded = it },
                        phone = pkg.phone,
                        onDetails = onDetails,
                        onPayMpesa = if (!pkg.isPaid) onPayMpesa else null,
                        onCopyReminder = onCopyReminder,
                        onUpdate = onUpdate,
                        onDelete = onDelete,
                        context = context,
                        tagSuffix = pkg.id
                    )
                }
            }
        }
    }
}

/**
 * Clean, quiet Consolidated Sea Cargo card matching AirPackageCard alignment.
 */
@Composable
fun SeaCargoGroupCard(
    group: PackageDisplayGroup,
    onDetails: () -> Unit,
    onCopyReminder: () -> Unit,
    onLinkPayment: () -> Unit = {},
    onRelease: () -> Unit,
    onPayMpesa: (() -> Unit)? = null,
    onUpdate: () -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val lead = group.leadPackage
    var isExpanded by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onDetails() }
            .testTag("sea_cargo_card_${group.groupKey}"),
        color = DexNavyCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, if (group.isPaid) DexNavyBorder.copy(alpha = 0.55f) else DexCyan.copy(alpha = 0.35f))
    ) {
        Column(modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = if (group.isPaid && !isExpanded) 12.dp else 4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(DexCyan.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.DirectionsBoat,
                        contentDescription = "Sea Freight",
                        tint = DexCyan,
                        modifier = Modifier.size(19.dp)
                    )
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = lead.consignee.ifBlank { "Sea Cargo Consignment" },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = DexTextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = "Sea • ${group.childLines.size} lines • ${"%.2f".format(group.totalCbm)} CBM",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "KES ${"%,.0f".format(group.totalCost)}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = DexTextPrimary,
                        maxLines = 1
                    )
                    Spacer(Modifier.height(2.dp))
                    PackageStatusLabel(label = group.displayLabel)
                }

                if (group.isPaid) {
                    PackageOverflowMenu(
                        expanded = menuExpanded,
                        onExpandChange = { menuExpanded = it },
                        phone = lead.phone,
                        onDetails = onDetails,
                        onPayMpesa = null,
                        onCopyReminder = onCopyReminder,
                        onUpdate = onUpdate,
                        onDelete = onDelete,
                        context = context,
                        tagSuffix = group.groupKey
                    )
                } else {
                    Spacer(Modifier.width(10.dp))
                }
            }

            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp, end = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    group.childLines.forEachIndexed { idx, line ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(DexNavySurface, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${idx + 1}. ${line.warehouse_receipt ?: line.receipt_number ?: "Line"}",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    ),
                                    color = DexOrangeLight
                                )
                                Text(
                                    text = line.item_description ?: "Sea goods",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DexTextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "${line.pcs?.toInt() ?: 1} pcs • ${line.cbm ?: 0.0} CBM",
                                style = MaterialTheme.typography.labelSmall,
                                color = DexTextMuted
                            )
                        }
                    }
                }
            }

            if (!group.isReleased) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(
                    color = DexNavyBorder.copy(alpha = 0.5f),
                    modifier = Modifier.padding(end = 10.dp)
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!group.isPaid) {
                            TextButton(
                                onClick = onLinkPayment,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("link_payment_button_${group.groupKey}")
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, tint = DexOrange, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Link Payment", color = DexOrange, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }

                            TextButton(
                                onClick = onRelease,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("release_button_${group.groupKey}")
                            ) {
                                Text("Mark Paid", color = DexSuccess, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                            }
                        } else if (group.canRelease) {
                            TextButton(
                                onClick = onRelease,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("release_button_${group.groupKey}")
                            ) {
                                Icon(Icons.Default.AssignmentTurnedIn, contentDescription = null, tint = DexSuccess, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Release", color = DexSuccess, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        TextButton(
                            onClick = { isExpanded = !isExpanded },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = "Toggle lines",
                                tint = DexCyan,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    PackageOverflowMenu(
                        expanded = menuExpanded,
                        onExpandChange = { menuExpanded = it },
                        phone = lead.phone,
                        onDetails = onDetails,
                        onPayMpesa = if (!group.isPaid) onPayMpesa else null,
                        onCopyReminder = onCopyReminder,
                        onUpdate = onUpdate,
                        onDelete = onDelete,
                        context = context,
                        tagSuffix = group.groupKey
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { isExpanded = !isExpanded }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = DexCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (isExpanded) "Hide lines" else "View ${group.childLines.size} lines",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = DexCyan
                    )
                }
            }
        }
    }
}

@Composable
private fun PackageOverflowMenu(
    expanded: Boolean,
    onExpandChange: (Boolean) -> Unit,
    phone: String?,
    onDetails: () -> Unit,
    onPayMpesa: (() -> Unit)?,
    onCopyReminder: () -> Unit,
    onUpdate: () -> Unit,
    onDelete: (() -> Unit)?,
    context: Context,
    tagSuffix: String
) {
    Box {
        IconButton(
            onClick = { onExpandChange(true) },
            modifier = Modifier.testTag("more_actions_button_$tagSuffix")
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "More actions",
                tint = DexTextMuted
            )
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandChange(false) },
            containerColor = DexNavySurface
        ) {
            DropdownMenuItem(
                text = { Text("View details", color = DexTextPrimary) },
                leadingIcon = { Icon(Icons.Default.Visibility, contentDescription = null, tint = DexOrangeLight, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onExpandChange(false)
                    onDetails()
                }
            )
            if (onPayMpesa != null) {
                DropdownMenuItem(
                    text = { Text("Pay with M-Pesa", color = DexSuccess) },
                    leadingIcon = { Icon(Icons.Default.Payments, contentDescription = null, tint = DexSuccess, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onExpandChange(false)
                        onPayMpesa()
                    }
                )
            }
            if (!phone.isNullOrBlank()) {
                DropdownMenuItem(
                    text = { Text("Call $phone", color = DexTextPrimary) },
                    leadingIcon = { Icon(Icons.Default.Phone, contentDescription = null, tint = DexCyan, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onExpandChange(false)
                        try {
                            val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
                            context.startActivity(intent)
                        } catch (_: Throwable) {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            clipboard.setPrimaryClip(ClipData.newPlainText("Phone", phone))
                            Toast.makeText(context, "Phone copied", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
            DropdownMenuItem(
                text = { Text("Copy reminder", color = DexTextPrimary) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null, tint = DexCyan, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onExpandChange(false)
                    onCopyReminder()
                }
            )
            DropdownMenuItem(
                text = { Text("Update status", color = DexTextPrimary) },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null, tint = DexOrangeLight, modifier = Modifier.size(18.dp)) },
                onClick = {
                    onExpandChange(false)
                    onUpdate()
                }
            )
            if (onDelete != null) {
                HorizontalDivider(color = DexNavyBorder)
                DropdownMenuItem(
                    text = { Text("Delete package", color = DexError) },
                    leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = DexError, modifier = Modifier.size(18.dp)) },
                    onClick = {
                        onExpandChange(false)
                        onDelete()
                    }
                )
            }
        }
    }
}

@Composable
private fun MetricPill(
    text: String,
    tint: Color = DexTextMuted
) {
    Surface(
        color = DexNavyInput,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(0.5.dp, DexNavyBorder)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium, fontSize = 10.sp),
            color = tint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
        )
    }
}

/**
 * Unified status badge for the desktop payment states: Paid, Part paid,
 * Invoice, Released, otherwise Unpaid.
 */
@Composable
fun UnifiedStatusBadge(label: String) {
    val (color, icon) = when (label) {
        PackageStatusHelper.STATUS_PAID -> DexSuccess to Icons.Default.CheckCircle
        PackageStatusHelper.STATUS_PART_PAID -> DexGold to Icons.Default.Pending
        PackageStatusHelper.STATUS_INVOICE -> DexPurple to Icons.Default.Description
        PackageStatusHelper.STATUS_RELEASED -> DexCyan to Icons.Default.AssignmentTurnedIn
        else -> DexWarning to Icons.Default.Pending
    }
    Surface(
        color = color.copy(alpha = 0.18f),
        shape = RoundedCornerShape(6.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(12.dp))
            Spacer(Modifier.width(4.dp))
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = color
            )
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
    val handoverOnly = group.canRelease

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
                    text = when {
                        handoverOnly -> "Release Cargo (Handover)"
                        group.isSeaGroup -> "Mark Paid — Sea Consignment"
                        else -> "Mark Paid — Cargo Package"
                    },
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
                            UnifiedStatusBadge(label = group.displayLabel)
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

                if (handoverOnly) {
                    Text(
                        text = "This cargo is already fully paid. Releasing only records the physical handover to the client — payment details are not changed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DexTextSecondary
                    )
                }

                // Editable Total Amount to be Paid
                if (!handoverOnly) {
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
                if (!handoverOnly) {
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
                    Text(if (handoverOnly) "Confirm Handover" else "Mark Paid (KES ${"%,.0f".format(finalAmount)})")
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
    onConfirmUpdate: (newStatus: String, paymentRef: String?, paymentMethod: String?) -> Unit,
    onReleaseCargo: (() -> Unit)? = null
) {
    val lead = group.leadPackage
    var selectedStatus by remember { mutableStateOf(group.displayLabel) }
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
                    listOf(
                        PackageStatusHelper.STATUS_UNPAID,
                        PackageStatusHelper.STATUS_PART_PAID,
                        PackageStatusHelper.STATUS_PAID,
                        PackageStatusHelper.STATUS_INVOICE
                    ).forEach { st ->
                        FilterChip(
                            selected = selectedStatus == st,
                            onClick = { selectedStatus = st },
                            label = { Text(st, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = when (st) {
                                    PackageStatusHelper.STATUS_PAID -> DexSuccess
                                    PackageStatusHelper.STATUS_PART_PAID -> DexGold
                                    PackageStatusHelper.STATUS_INVOICE -> DexPurple
                                    else -> DexWarning
                                },
                                selectedLabelColor = Color.White,
                                containerColor = DexNavyCard,
                                labelColor = DexTextSecondary
                            ),
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    text = "Payment status only. Physical release is a separate action, available once the cargo is fully paid.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DexTextMuted
                )
                if (group.canRelease && onReleaseCargo != null) {
                    OutlinedButton(
                        onClick = onReleaseCargo,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DexSuccess)
                    ) {
                        Icon(Icons.Default.AssignmentTurnedIn, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Release cargo (handover)", fontWeight = FontWeight.Bold)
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
    onLinkPayment: () -> Unit = {},
    onRelease: () -> Unit = {},
    onUpdate: () -> Unit = {}
) {
    AirPackageCard(
        pkg = pkg,
        onDetails = onDetails,
        onCopyReminder = onCopyReminder,
        onLinkPayment = onLinkPayment,
        onRelease = onRelease,
        onUpdate = onUpdate
    )
}

@Composable
fun StatusBadge(status: String) {
    UnifiedStatusBadge(label = PackageStatusHelper.toDisplayStatus(status))
}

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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.data.DexRepository
import com.example.domain.*
import com.example.ui.components.AppErrorBanner
import com.example.ui.components.AppErrorState
import com.example.ui.components.BrandedInvoiceBuilderDialog
import com.example.ui.theme.*
import com.example.util.ErrorFormatter
import com.example.util.InvoiceStore
import kotlinx.coroutines.launch

/**
 * Reusable Package Details Sheet.
 * Displays detailed information received from the secured DEX backend.
 * Never fabricates values or converts currencies.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PackageDetailsSheet(
    packageId: String,
    initialPackage: CargoPackage? = null,
    initialGroup: PackageDisplayGroup? = null,
    session: UserSession,
    repository: DexRepository,
    onDismiss: () -> Unit,
    onRelease: (() -> Unit)? = null,
    onLinkPayment: (() -> Unit)? = null,
    onUpdateStatus: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = DexNavyBackground,
        contentColor = Color.White,
        dragHandle = {
            BottomSheetDefaults.DragHandle(color = DexNavyBorder)
        },
        modifier = Modifier.testTag("package_details_sheet")
    ) {
        PackageDetailsScreen(
            packageId = packageId,
            initialPackage = initialPackage,
            initialGroup = initialGroup,
            session = session,
            repository = repository,
            onClose = onDismiss,
            onRelease = onRelease,
            onLinkPayment = onLinkPayment,
            onUpdateStatus = onUpdateStatus
        )
    }
}

/**
 * Main Package Details composable screen / content.
 */
@Composable
fun PackageDetailsScreen(
    packageId: String,
    initialPackage: CargoPackage? = null,
    initialGroup: PackageDisplayGroup? = null,
    session: UserSession,
    repository: DexRepository,
    onClose: () -> Unit = {},
    onRelease: (() -> Unit)? = null,
    onLinkPayment: (() -> Unit)? = null,
    onUpdateStatus: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var details by remember {
        mutableStateOf<PackageDetails?>(
            initialGroup?.toPackageDetails() ?: initialPackage?.toPackageDetails()
        )
    }
    var isLoading by remember { mutableStateOf(details == null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var selectedEvidenceId by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var isDeleting by remember { mutableStateOf(false) }
    var showInvoiceBuilder by remember { mutableStateOf(false) }

    fun loadDetails() {
        scope.launch {
            isLoading = true
            errorMessage = null
            val result = repository.getPackageDetails(packageId)
            if (result.isSuccess) {
                val fetched = result.getOrNull()
                if (fetched != null) {
                    // If initialGroup has aggregated sea group data, merge it
                    if (initialGroup != null && initialGroup.isSeaGroup) {
                        details = initialGroup.toPackageDetails().copy(
                            paymentReference = fetched.paymentReference ?: initialGroup.leadPackage.payment_ref,
                            paymentMethod = fetched.paymentMethod ?: initialGroup.leadPackage.payment_method,
                            paidAt = fetched.paidAt ?: initialGroup.leadPackage.paid_at,
                            paymentNotificationId = fetched.paymentNotificationId
                        )
                    } else {
                        details = fetched
                    }
                }
            } else {
                val err = result.exceptionOrNull()?.message ?: "Failed to load package details"
                if (err.contains("deleted", ignoreCase = true)) {
                    details = null
                    errorMessage = "This cargo package has been deleted in the backend."
                } else if (details == null) {
                    errorMessage = err
                }
            }
            isLoading = false
        }
    }

    LaunchedEffect(packageId) {
        loadDetails()
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .fillMaxHeight(0.92f)
            .background(DexNavyBackground)
            .testTag("package_details_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp)
        ) {
            // Header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Package Details",
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                    Text(
                        text = details?.trackingNumber ?: packageId,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        ),
                        color = DexCyan
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { showDeleteConfirm = true },
                        modifier = Modifier.testTag("delete_cargo_package_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete cargo package",
                            tint = DexError.copy(alpha = 0.85f)
                        )
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier.testTag("close_details_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close details",
                            tint = DexTextSecondary
                        )
                    }
                }
            }

            if (showDeleteConfirm) {
                AlertDialog(
                    onDismissRequest = { if (!isDeleting) showDeleteConfirm = false },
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
                            text = "Are you sure you want to delete package ${details?.trackingNumber ?: packageId} from the database? This action syncs across all devices.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DexTextSecondary
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                scope.launch {
                                    isDeleting = true
                                    val res = repository.deleteCargoPackage(packageId)
                                    isDeleting = false
                                    showDeleteConfirm = false
                                    if (res.isSuccess) {
                                        Toast.makeText(context, "Cargo package deleted", Toast.LENGTH_SHORT).show()
                                        onClose()
                                    } else {
                                        Toast.makeText(context, "Error: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = DexError),
                            enabled = !isDeleting
                        ) {
                            if (isDeleting) {
                                CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                            } else {
                                Text("Delete")
                            }
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = { showDeleteConfirm = false },
                            enabled = !isDeleting
                        ) {
                            Text("Cancel", color = DexTextSecondary)
                        }
                    }
                )
            }

            HorizontalDivider(color = DexNavyBorder)

            // Content Area
            if (isLoading && details == null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = DexOrange, modifier = Modifier.size(36.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Loading package details...",
                            style = MaterialTheme.typography.bodyMedium,
                            color = DexTextSecondary
                        )
                    }
                }
            } else if (errorMessage != null && details == null) {
                AppErrorState(
                    rawErrorMessage = errorMessage,
                    defaultTitle = "Unable to Load Cargo Details",
                    onRetry = { loadDetails() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                )
            } else {
                details?.let { data ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        // SECTION A: PACKAGE SUMMARY
                        PackageSummarySection(
                            details = data,
                            onCopyTracking = {
                                val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cb.setPrimaryClip(ClipData.newPlainText("Tracking", data.trackingNumber.orEmpty()))
                                Toast.makeText(context, "Tracking number copied", Toast.LENGTH_SHORT).show()
                            },
                            onCallPhone = { phone ->
                                try {
                                    val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone"))
                                    context.startActivity(intent)
                                } catch (_: Throwable) {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText("Phone", phone))
                                    Toast.makeText(context, "Phone copied", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )

                        // SECTION B: COMMERCIAL DETAILS
                        CommercialDetailsSection(details = data)

                        // SECTION C: GROUPED SEA CARGO LINES (when applicable)
                        val isSea = data.cargoCategory?.contains("sea", ignoreCase = true) == true ||
                                data.freightType?.contains("sea", ignoreCase = true) == true ||
                                data.manifestLines.isNotEmpty()
                        if (isSea) {
                            GroupedSeaCargoLinesSection(details = data)
                        }

                        // SECTION D: PAYMENT INFORMATION
                        PaymentInformationSection(
                            details = data,
                            session = session,
                            onViewEvidence = { notifId ->
                                selectedEvidenceId = notifId
                            },
                            onLinkPayment = if (data.paymentStatus != PackageStatusHelper.PAY_PAID && !data.isReleased && onLinkPayment != null) {
                                {
                                    onClose()
                                    onLinkPayment()
                                }
                            } else null
                        )

                        Spacer(Modifier.height(8.dp))

                        // Generate Branded Invoice button (available for any package)
                        OutlinedButton(
                            onClick = { showInvoiceBuilder = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("details_generate_invoice_button"),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                            border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.65f)),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Generate Branded Invoice",
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                        Spacer(Modifier.height(8.dp))

                        // Operational Footer Action (Link Payment, Release & Update Status)
                        val isPaid = data.paymentStatus == PackageStatusHelper.PAY_PAID || data.isReleased
                        val canRelease = data.paymentStatus == PackageStatusHelper.PAY_PAID && !data.isReleased
                        if (!isPaid && onLinkPayment != null) {
                            OutlinedButton(
                                onClick = {
                                    onClose()
                                    onLinkPayment()
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("details_link_payment_button"),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrange),
                                border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.7f)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(vertical = 12.dp)
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Link to Payment Notification",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                        if (session.role != UserRole.FINANCE_MANAGER) {
                            if (onRelease != null && (canRelease || !isPaid)) {
                                Button(
                                    onClick = {
                                        onClose()
                                        onRelease()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("details_release_action_button"),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DexSuccess,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(vertical = 12.dp)
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (canRelease) "Release Cargo (Handover)" else "Mark Paid & Release",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                            if (onUpdateStatus != null) {
                                OutlinedButton(
                                    onClick = {
                                        onClose()
                                        onUpdateStatus()
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("details_update_action_button"),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = if (isPaid) DexSuccess else DexOrange
                                    ),
                                    border = BorderStroke(1.dp, (if (isPaid) DexSuccess else DexOrange).copy(alpha = 0.6f)),
                                    shape = RoundedCornerShape(10.dp),
                                    contentPadding = PaddingValues(vertical = 12.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Update Cargo Status",
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Payment Evidence Modal Dialog (using backend signed URL strictly)
    selectedEvidenceId?.let { notifId ->
        PaymentEvidenceViewDialog(
            notificationId = notifId,
            repository = repository,
            onDismiss = { selectedEvidenceId = null }
        )
    }

    if (showInvoiceBuilder) {
        val draftPackage = remember(details, initialPackage, initialGroup) {
            val d = details
            initialPackage?.copy(
                cost = d?.totalPriceKes ?: d?.billingAmount ?: initialPackage.cost,
                status = d?.status ?: initialPackage.status,
                payment_ref = d?.paymentReference ?: initialPackage.payment_ref,
                payment_method = d?.paymentMethod ?: initialPackage.payment_method,
                consignee = d?.consignee ?: initialPackage.consignee,
                phone = d?.phone ?: initialPackage.phone
            ) ?: initialGroup?.leadPackage ?: CargoPackage(
                id = d?.id ?: packageId,
                tracking_number = d?.trackingNumber ?: packageId,
                consignee = d?.consignee.orEmpty(),
                phone = d?.phone,
                origin = d?.origin,
                dest = d?.destination,
                descriptionField = d?.description,
                mode = d?.freightType ?: "Air Freight",
                pcs = d?.pcs ?: 1,
                weight = d?.weight ?: 0.0,
                volume_cbm = d?.volumeCbm ?: 0.0,
                cost = d?.totalPriceKes ?: d?.billingAmount ?: 0.0,
                status = d?.status ?: "unpaid",
                payment_ref = d?.paymentReference,
                payment_method = d?.paymentMethod
            )
        }
        val draft = remember(draftPackage) {
            InvoiceStore.createDraftFromPackage(context, draftPackage)
        }
        BrandedInvoiceBuilderDialog(
            initialInvoice = draft,
            onDismiss = { showInvoiceBuilder = false }
        )
    }
}

/**
 * Section A: Package Summary
 */
@Composable
private fun PackageSummarySection(
    details: PackageDetails,
    onCopyTracking: () -> Unit,
    onCallPhone: (String) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("section_package_summary"),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DexNavyBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "A. Package Summary",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexOrangeLight
                )
                // Status Badge
                StatusPill(status = details.status ?: "Unpaid")
            }

            Spacer(Modifier.height(10.dp))

            // Tracking Number Row with Copy
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DexNavySurface, RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Tracking / Package Number",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexTextMuted
                    )
                    Text(
                        text = details.trackingNumber ?: "Not provided",
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = Color.White
                    )
                }
                IconButton(onClick = onCopyTracking, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = "Copy tracking number",
                        tint = DexCyan,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            DetailRow(label = "Client / Consignee", value = details.consignee ?: "Not provided")

            // Phone with dial option if present
            if (!details.phone.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Client Phone",
                        style = MaterialTheme.typography.bodySmall,
                        color = DexTextSecondary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { onCallPhone(details.phone) }
                    ) {
                        Icon(Icons.Default.Phone, contentDescription = null, tint = DexCyan, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = details.phone,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                            color = DexCyan
                        )
                    }
                }
            } else {
                DetailRow(label = "Client Phone", value = "Not provided")
            }

            DetailRow(label = "Cargo Category", value = details.cargoCategory ?: "General Air Cargo")
            DetailRow(
                label = "Route / Freight Type",
                value = "${details.origin ?: "Guangzhou"} → ${details.destination ?: "Nairobi"} • ${details.freightType ?: "Air Freight"}"
            )
            DetailRow(
                label = "Date Registered / Imported",
                value = details.registeredAt?.replace("T", " ")?.substringBefore(".") ?: "Not provided"
            )
            DetailRow(
                label = "Manifest / Source Metadata",
                value = details.manifestName ?: "Not provided"
            )
        }
    }
}

/**
 * Section B: Commercial Details
 * Displays all currencies separately. Never converts or combines RMB, USD, and KES.
 */
@Composable
private fun CommercialDetailsSection(details: PackageDetails) {
    val isSea = details.cargoCategory?.contains("sea", ignoreCase = true) == true ||
            details.freightType?.contains("sea", ignoreCase = true) == true

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("section_commercial_details"),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DexNavyBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "B. Commercial Details",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexCyan
                )
                Text(
                    text = if (isSea) "Sea Cargo Billing" else "Air Cargo Commercials",
                    style = MaterialTheme.typography.labelSmall,
                    color = DexTextMuted
                )
            }

            Spacer(Modifier.height(10.dp))

            if (!isSea) {
                // Air Cargo Commercial Details
                DetailRow(label = "Express Number", value = details.trackingNumber ?: "Not provided")
                DetailRow(label = "Contact / Client", value = details.consignee ?: "Not provided")
                DetailRow(label = "Pieces", value = details.pcs?.toString() ?: "Not provided")
                DetailRow(
                    label = "Chargeable Weight",
                    value = if (details.weight != null && details.weight > 0) "${details.weight} kg" else "Not provided"
                )
                DetailRow(
                    label = "Unit Price in USD",
                    value = if (details.unitPriceUsd != null) "USD ${"%,.2f".format(details.unitPriceUsd)}" else "Not provided"
                )

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = DexNavyBorder.copy(alpha = 0.5f))
                Spacer(Modifier.height(6.dp))

                // Currencies displayed separately
                DetailRow(
                    label = "Total Price in RMB",
                    value = if (details.totalPriceRmb != null) "RMB ${"%,.2f".format(details.totalPriceRmb)}" else "Not provided",
                    highlightColor = DexOrangeLight
                )
                DetailRow(
                    label = "Total Price in USD",
                    value = if (details.totalPriceUsd != null) "USD ${"%,.2f".format(details.totalPriceUsd)}" else "Not provided",
                    highlightColor = DexCyan
                )
                DetailRow(
                    label = "Total Price in KES",
                    value = if (details.totalPriceKes != null) "KES ${"%,.0f".format(details.totalPriceKes)}" else "Not provided",
                    highlightColor = DexOrange
                )

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = DexNavyBorder.copy(alpha = 0.5f))
                Spacer(Modifier.height(6.dp))

                DetailRow(
                    label = "Payment Mode",
                    value = details.paymentMode ?: "Not provided"
                )
                DetailRow(
                    label = "Date and Signature",
                    value = details.dateAndSignature ?: "Not provided"
                )
            } else {
                // Sea Cargo Commercial Details
                val parsed = parseBillingFormula(details)

                DetailRow(
                    label = "Warehouse Receipt Number",
                    value = details.warehouseReceiptNumber ?: "Not provided"
                )
                DetailRow(label = "Client Name", value = details.consignee ?: "Not provided")
                DetailRow(label = "Pieces", value = details.pcs?.toString() ?: "Not provided")
                DetailRow(
                    label = "Weight",
                    value = if (details.weight != null && details.weight > 0) "${details.weight} kg" else "Not provided"
                )
                DetailRow(
                    label = "CBM",
                    value = if (parsed.totalCbm != null) "${"%.3f".format(parsed.totalCbm)} CBM" else "Not provided"
                )
                DetailRow(
                    label = "Container Position",
                    value = details.containerPosition ?: "Not provided"
                )

                Spacer(Modifier.height(6.dp))
                HorizontalDivider(color = DexNavyBorder.copy(alpha = 0.5f))
                Spacer(Modifier.height(6.dp))

                DetailRow(
                    label = "Billing Currency",
                    value = parsed.currency
                )
                DetailRow(
                    label = "Billing Rate",
                    value = if (parsed.rate != null) "${parsed.currency} ${"%,.0f".format(parsed.rate)} per CBM" else "Not provided"
                )
                DetailRow(
                    label = "Total CBM",
                    value = if (parsed.totalCbm != null) "%.3f".format(parsed.totalCbm) else "Not provided"
                )
                DetailRow(
                    label = "Total Charge",
                    value = if (parsed.totalCharge != null) "${parsed.currency} ${"%,.0f".format(parsed.totalCharge)}" else "Not provided",
                    highlightColor = DexOrange
                )

                // Billing formula formatted box
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = DexNavySurfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            text = "Billing Formula",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextMuted
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = parsed.displayFormula,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            ),
                            color = DexOrangeLight
                        )
                    }
                }
            }
        }
    }
}

/**
 * Section C: Grouped Sea Cargo Lines
 */
@Composable
private fun GroupedSeaCargoLinesSection(details: PackageDetails) {
    var isExpanded by remember { mutableStateOf(true) }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("section_grouped_sea_cargo"),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DexNavyBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "C. Cargo Items",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = DexCyan
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = DexNavySurfaceVariant,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = "${details.manifestLines.size} child lines",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexCyan,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }

                Icon(
                    imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = DexCyan
                )
            }

            Spacer(Modifier.height(10.dp))

            // Aggregated Summary Row
            Surface(
                color = DexNavySurface,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column {
                        Text(text = "Total Pieces", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Text(
                            text = "${details.pcs ?: 1} pcs",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                    Column {
                        Text(text = "Total Weight", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Text(
                            text = "${details.weight ?: 0.0} kg",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                    }
                    Column {
                        Text(text = "Total CBM", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Text(
                            text = "${"%.3f".format(details.volumeCbm ?: 0.0)} CBM",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = DexCyan
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(text = "Total Price", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                        Text(
                            text = "KES ${"%,.0f".format(details.totalPriceKes ?: 0.0)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                            color = DexOrange
                        )
                    }
                }
            }

            // Consignment rule explanation
            Spacer(Modifier.height(8.dp))
            Surface(
                color = DexNavyBackground.copy(alpha = 0.6f),
                shape = RoundedCornerShape(6.dp),
                border = BorderStroke(0.5.dp, DexNavyBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = DexTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Group Consignment Rule: Treated as one payable parent package. Child lines cannot be paid or released individually.",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexTextSecondary
                    )
                }
            }

            // Expandable List of Child Lines
            AnimatedVisibility(visible = isExpanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (details.manifestLines.isEmpty()) {
                        Text(
                            text = "No individual child manifest lines attached.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextMuted,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                    } else {
                        details.manifestLines.forEachIndexed { index, line ->
                            ChildManifestLineCard(index = index + 1, line = line)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Individual Child Manifest Line Item
 */
@Composable
private fun ChildManifestLineCard(index: Int, line: ManifestCargoLine) {
    var showRawValues by remember { mutableStateOf(false) }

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
                    text = "$index. Receipt: ${line.displayReceipt}",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = DexOrangeLight
                )
                Text(
                    text = "${line.displayPcs} pcs • ${line.displayWeight} kg • ${line.displayCbm} CBM",
                    style = MaterialTheme.typography.labelSmall,
                    color = DexCyan
                )
            }

            Spacer(Modifier.height(4.dp))
            Text(
                text = line.displayDescription,
                style = MaterialTheme.typography.bodySmall,
                color = DexTextPrimary
            )

            if (line.displayPosition != "Not provided") {
                Text(
                    text = "Position: ${line.displayPosition}",
                    style = MaterialTheme.typography.labelSmall,
                    color = DexTextMuted
                )
            }

            // If raw source values exist, allow inspecting them
            if (line.sourceValues.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .clickable { showRawValues = !showRawValues }
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (showRawValues) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = DexTextMuted,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (showRawValues) "Hide original manifest values" else "View original manifest values",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexTextMuted
                    )
                }

                AnimatedVisibility(visible = showRawValues) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(DexNavyBackground, RoundedCornerShape(4.dp))
                            .padding(8.dp)
                    ) {
                        line.sourceValues.forEach { (k, v) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(text = k, style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                                Text(text = v, style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Section D: Payment Information
 */
@Composable
private fun PaymentInformationSection(
    details: PackageDetails,
    session: UserSession,
    onViewEvidence: (String) -> Unit,
    onLinkPayment: (() -> Unit)? = null
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("section_payment_information"),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DexNavyBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "D. Payment Information",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexOrangeLight
                )
                StatusPill(status = details.status ?: "Unpaid")
            }

            Spacer(Modifier.height(10.dp))

            DetailRow(
                label = "Payment Status",
                value = details.status ?: "Unpaid",
                highlightColor = if (details.status == PackageStatusHelper.STATUS_PAID) DexSuccess else DexWarning
            )
            DetailRow(
                label = "Payment Reference",
                value = details.paymentReference ?: "Not provided"
            )
            DetailRow(
                label = "Payment Method",
                value = details.paymentMethod ?: "Not provided"
            )
            DetailRow(
                label = "Date Paid / Cleared",
                value = details.paidAt?.replace("T", " ")?.substringBefore(".") ?: "Not provided"
            )

            Spacer(Modifier.height(6.dp))
            HorizontalDivider(color = DexNavyBorder.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))

            // Linked Payment Evidence
            Text(
                text = "Linked Payment Evidence",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                color = DexTextSecondary
            )
            Spacer(Modifier.height(4.dp))

            if (!details.paymentNotificationId.isNullOrBlank()) {
                Surface(
                    color = DexNavySurface,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.ReceiptLong,
                                    contentDescription = null,
                                    tint = DexCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Evidence #${details.paymentNotificationId}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    color = Color.White
                                )
                            }

                            Button(
                                onClick = { onViewEvidence(details.paymentNotificationId) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DexCyan,
                                    contentColor = DexNavyBackground
                                ),
                                shape = RoundedCornerShape(6.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("view_payment_evidence_button")
                            ) {
                                Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "View Evidence",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                )
                            }
                        }
                    }
                }
            } else {
                Text(
                    text = "No payment evidence attached yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DexTextMuted
                )
                if (onLinkPayment != null) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = onLinkPayment,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrange),
                        border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Link Payment Notification", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}

/**
 * Dialog for viewing payment evidence.
 * Strictly uses backend signed URL from GET /api/public/payment-evidence?id=<id>.
 * Does not show fake images.
 */
@Composable
private fun PaymentEvidenceViewDialog(
    notificationId: String,
    repository: DexRepository,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var evidenceData by remember { mutableStateOf<PaymentEvidenceResponse?>(null) }

    fun loadEvidence() {
        scope.launch {
            isLoading = true
            errorMessage = null
            val res = repository.getPaymentEvidence(notificationId)
            if (res.isSuccess) {
                evidenceData = res.getOrNull()
            } else {
                errorMessage = res.exceptionOrNull()?.message ?: "Failed to load payment evidence"
            }
            isLoading = false
        }
    }

    LaunchedEffect(notificationId) {
        loadEvidence()
    }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp)
                .testTag("payment_evidence_dialog"),
            colors = CardDefaults.cardColors(containerColor = DexNavySurface),
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, DexNavyBorder)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                // Dialog Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Payment Evidence",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = Color.White
                        )
                        Text(
                            text = "Verified Record • $notificationId",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexCyan
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = DexTextSecondary)
                    }
                }

                Spacer(Modifier.height(12.dp))

                if (isLoading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = DexCyan)
                    }
                } else if (errorMessage != null) {
                    AppErrorBanner(
                        rawErrorMessage = errorMessage,
                        defaultTitle = "Unable to Load Evidence",
                        onRetry = { loadEvidence() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp)
                    )
                } else {
                    val data = evidenceData
                    val imageUrl = data?.resolvedUrl
                    val hasText = !data?.resolvedTextContent.isNullOrBlank()

                    if (!imageUrl.isNullOrBlank()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 180.dp, max = 320.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(DexNavyBackground)
                        ) {
                            AsyncImage(
                                model = imageUrl,
                                contentDescription = "Payment Receipt Evidence",
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else if (!hasText) {
                        Surface(
                            color = DexNavyBackground,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Default.ImageNotSupported, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(32.dp))
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "No evidence attached to this payment notification.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DexTextMuted
                                )
                            }
                        }
                    }

                    if (hasText) {
                        if (!imageUrl.isNullOrBlank()) Spacer(Modifier.height(10.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Sms,
                                contentDescription = null,
                                tint = DexOrange,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Text / SMS Evidence",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexOrangeLight
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Surface(
                            color = DexNavyBackground,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, DexNavyBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = data?.resolvedTextContent.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextPrimary,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Reusable detail key-value row.
 */
@Composable
private fun DetailRow(
    label: String,
    value: String,
    highlightColor: Color? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = DexTextSecondary,
            modifier = Modifier.weight(1.1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall.copy(
                fontWeight = if (highlightColor != null) FontWeight.Bold else FontWeight.Normal
            ),
            color = highlightColor ?: Color.White,
            modifier = Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.End
        )
    }
}

/**
 * Status Pill badge (Paid / Part paid / Invoice / Released / Unpaid)
 */
@Composable
private fun StatusPill(status: String) {
    val label = when {
        status.equals(PackageStatusHelper.STATUS_RELEASED, ignoreCase = true) ||
            status.equals("collected", ignoreCase = true) -> PackageStatusHelper.STATUS_RELEASED
        status.equals(PackageStatusHelper.STATUS_PAID, ignoreCase = true) ||
            status.equals("cleared", ignoreCase = true) -> PackageStatusHelper.STATUS_PAID
        status.equals(PackageStatusHelper.STATUS_PART_PAID, ignoreCase = true) -> PackageStatusHelper.STATUS_PART_PAID
        status.equals(PackageStatusHelper.STATUS_INVOICE, ignoreCase = true) -> PackageStatusHelper.STATUS_INVOICE
        else -> PackageStatusHelper.STATUS_UNPAID
    }
    val base = when (label) {
        PackageStatusHelper.STATUS_PAID -> DexSuccess
        PackageStatusHelper.STATUS_PART_PAID -> DexGold
        PackageStatusHelper.STATUS_INVOICE -> DexPurple
        PackageStatusHelper.STATUS_RELEASED -> DexCyan
        else -> DexWarning
    }
    val bgColor = base.copy(alpha = 0.15f)
    val textColor = base
    val dotColor = base

    Surface(
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.3f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .background(dotColor, CircleShape)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = textColor
            )
        }
    }
}

/**
 * Helper data class for parsed billing formula
 */
data class ParsedBillingFormula(
    val totalCbm: Double?,
    val rate: Double?,
    val currency: String,
    val totalCharge: Double?,
    val displayFormula: String
)

/**
 * Parses and formats Sea Cargo billing formula from backend.
 * E.g. "9.493 * 70000 = 664510 KES" or "9.493*70000=664510KES"
 */
fun parseBillingFormula(details: PackageDetails): ParsedBillingFormula {
    val formula = details.billingFormula?.trim()
    val currency = details.billingCurrency ?: if (formula?.contains("USD", ignoreCase = true) == true) "USD" else "KES"

    var cbm = details.billingTotalCbm ?: details.volumeCbm
    var rate = details.billingRate
    var totalCharge = details.billingAmount ?: details.totalPriceKes

    if (!formula.isNullOrBlank()) {
        try {
            // E.g. 9.493 * 70000 = 664510 KES
            if (formula.contains("*") && formula.contains("=")) {
                val left = formula.substringBefore("*").trim()
                val mid = formula.substringAfter("*").substringBefore("=").trim()
                val right = formula.substringAfter("=").trim()

                if (cbm == null || cbm == 0.0) {
                    cbm = left.toDoubleOrNull()
                }
                if (rate == null || rate == 0.0) {
                    rate = mid.replace(Regex("[^0-9.]"), "").toDoubleOrNull()
                }
                if (totalCharge == null || totalCharge == 0.0) {
                    totalCharge = right.replace(Regex("[^0-9.]"), "").toDoubleOrNull()
                }
            }
        } catch (_: Throwable) {}
    }

    val displayFormula = if (cbm != null && rate != null && totalCharge != null) {
        "${"%.3f".format(cbm)} × ${"%,.0f".format(rate)} = ${"%,.0f".format(totalCharge)} $currency"
    } else if (!formula.isNullOrBlank()) {
        formula
    } else {
        "Not provided"
    }

    return ParsedBillingFormula(
        totalCbm = cbm,
        rate = rate,
        currency = currency,
        totalCharge = totalCharge,
        displayFormula = displayFormula
    )
}

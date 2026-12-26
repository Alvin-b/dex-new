package com.example.ui.components

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.CargoPackage
import com.example.ui.theme.*
import com.example.util.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrandedInvoiceBuilderDialog(
    initialInvoice: DexInvoiceData? = null,
    availablePackages: List<CargoPackage> = emptyList(),
    onDismiss: () -> Unit,
    onSaved: (SavedInvoiceRecord) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var branding by remember { mutableStateOf(initialInvoice?.branding ?: InvoiceStore.loadBranding(context)) }
    var invoiceNumber by remember { mutableStateOf(initialInvoice?.invoiceNumber ?: InvoiceStore.nextInvoiceNumber(context)) }
    var issueDate by remember { mutableStateOf(initialInvoice?.issueDate ?: InvoiceStore.formatDate(Date())) }
    var dueDate by remember {
        mutableStateOf(
            initialInvoice?.dueDate ?: InvoiceStore.formatDate(
                Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 7) }.time
            )
        )
    }
    var customerName by remember { mutableStateOf(initialInvoice?.customerName ?: "") }
    var customerPhone by remember { mutableStateOf(initialInvoice?.customerPhone ?: "") }
    var customerAddress by remember { mutableStateOf(initialInvoice?.customerAddress ?: "") }
    var trackingNumber by remember { mutableStateOf(initialInvoice?.trackingNumber ?: "") }
    var route by remember { mutableStateOf(initialInvoice?.route ?: "") }
    var paymentMethod by remember { mutableStateOf(initialInvoice?.paymentMethod ?: "") }
    var paymentReference by remember { mutableStateOf(initialInvoice?.paymentReference ?: "") }
    var isPaid by remember { mutableStateOf(initialInvoice?.isPaid ?: false) }
    var lineItems by remember {
        mutableStateOf(
            initialInvoice?.items?.takeIf { it.isNotEmpty() } ?: listOf(
                InvoiceLineItem(description = "Air Freight Cargo Handling", quantity = "1", unitPrice = "")
            )
        )
    }
    var discountInput by remember {
        mutableStateOf(
            if ((initialInvoice?.discountAmount ?: 0.0) > 0.0) initialInvoice?.discountAmount.toString() else ""
        )
    }
    var includeTax by remember { mutableStateOf((initialInvoice?.taxPercent ?: 0.0) > 0.0) }
    var taxLabel by remember { mutableStateOf(initialInvoice?.taxLabel?.ifBlank { "VAT" } ?: "VAT") }
    var taxPercentInput by remember {
        mutableStateOf(
            if ((initialInvoice?.taxPercent ?: 0.0) > 0.0) initialInvoice?.taxPercent.toString() else "16"
        )
    }
    var notes by remember { mutableStateOf(initialInvoice?.notes ?: branding.defaultNotes) }

    var showPreview by remember { mutableStateOf(false) }
    var showBrandingDialog by remember { mutableStateOf(false) }
    var showPackagePicker by remember { mutableStateOf(false) }
    var isGenerating by remember { mutableStateOf(false) }

    fun currentInvoice(): DexInvoiceData = DexInvoiceData(
        invoiceNumber = invoiceNumber.trim().ifBlank { InvoiceStore.nextInvoiceNumber(context) },
        issueDate = issueDate.trim().ifBlank { InvoiceStore.formatDate(Date()) },
        dueDate = dueDate.trim(),
        customerName = customerName.trim(),
        customerPhone = customerPhone.trim(),
        customerAddress = customerAddress.trim(),
        trackingNumber = trackingNumber.trim(),
        route = route.trim(),
        paymentMethod = paymentMethod.trim(),
        paymentReference = paymentReference.trim(),
        isPaid = isPaid,
        items = lineItems,
        discountAmount = discountInput.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
        taxLabel = if (includeTax) taxLabel.trim().ifBlank { "Tax" } else "",
        taxPercent = if (includeTax) (taxPercentInput.toDoubleOrNull()?.coerceIn(0.0, 100.0) ?: 0.0) else 0.0,
        notes = notes.trim(),
        branding = branding
    )

    fun importFromPackage(pkg: CargoPackage) {
        val draft = InvoiceStore.createDraftFromPackage(context, pkg)
        customerName = draft.customerName
        customerPhone = draft.customerPhone
        trackingNumber = draft.trackingNumber
        route = draft.route
        paymentMethod = draft.paymentMethod
        paymentReference = draft.paymentReference
        isPaid = draft.isPaid
        lineItems = draft.items
        showPackagePicker = false
    }

    fun generatePdf(shareImmediately: Boolean) {
        val data = currentInvoice()
        if (data.customerName.isBlank()) {
            Toast.makeText(context, "Enter a customer name before generating", Toast.LENGTH_SHORT).show()
            return
        }
        if (data.items.all { it.description.isBlank() || it.lineTotal <= 0.0 }) {
            Toast.makeText(context, "Add at least one item with a valid price", Toast.LENGTH_SHORT).show()
            return
        }
        scope.launch {
            isGenerating = true
            val res = withContext(Dispatchers.IO) {
                DexInvoicePdfGenerator.generateAndSave(context, data)
            }
            isGenerating = false
            res.onSuccess { record ->
                onSaved(record)
                Toast.makeText(context, "Saved ${record.invoiceNumber}.pdf", Toast.LENGTH_SHORT).show()
                if (shareImmediately) {
                    DexInvoicePdfGenerator.sharePdf(context, record)
                } else {
                    DexInvoicePdfGenerator.openPdf(context, record)
                }
            }.onFailure { err ->
                Toast.makeText(context, "PDF error: ${err.localizedMessage ?: "failed"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                "Branded Invoice",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexTextPrimary
                            )
                            Text(
                                branding.companyName,
                                style = MaterialTheme.typography.labelSmall,
                                color = DexOrange
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("close_invoice_builder")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Close invoice builder", tint = DexTextPrimary)
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showBrandingDialog = true },
                            modifier = Modifier.testTag("invoice_branding_settings_button")
                        ) {
                            Icon(Icons.Default.Storefront, contentDescription = "Company branding settings", tint = DexOrange)
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = DexNavyBackground)
                )
            },
            bottomBar = {
                Surface(
                    color = DexNavySurface,
                    tonalElevation = 4.dp,
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                ) {
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        val previewTotal = currentInvoice().grandTotal
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Total Due", style = MaterialTheme.typography.bodySmall, color = DexTextSecondary)
                            Text(
                                DexInvoicePdfGenerator.formatKes(previewTotal),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexOrange
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = { generatePdf(shareImmediately = false) },
                                enabled = !isGenerating,
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                                border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.6f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).height(48.dp).testTag("save_open_invoice_pdf")
                            ) {
                                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Save PDF", fontWeight = FontWeight.SemiBold)
                            }
                            Button(
                                onClick = { generatePdf(shareImmediately = true) },
                                enabled = !isGenerating,
                                colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1.3f).height(48.dp).testTag("share_invoice_pdf")
                            ) {
                                if (isGenerating) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        color = DexNavyBackground,
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Generate & Share", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            },
            containerColor = DexNavyBackground
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp)
            ) {
                // Edit / Live Preview Switcher
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = DexNavySurface,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth().padding(4.dp)) {
                        listOf(false to "Edit Invoice", true to "Live Preview").forEach { (isPrev, label) ->
                            val selected = showPreview == isPrev
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) DexOrange else Color.Transparent)
                                    .clickable { showPreview = isPrev }
                                    .padding(vertical = 10.dp)
                                    .testTag(if (isPrev) "invoice_preview_tab" else "invoice_edit_tab"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (selected) DexNavyBackground else DexTextSecondary
                                )
                            }
                        }
                    }
                }

                if (showPreview) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp)
                    ) {
                        BrandedInvoicePreviewCard(invoice = currentInvoice())
                        Spacer(Modifier.height(16.dp))
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        if (availablePackages.isNotEmpty()) {
                            OutlinedButton(
                                onClick = { showPackagePicker = true },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                                border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.55f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("import_package_button")
                            ) {
                                Icon(Icons.Default.Inventory2, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Fill from Existing Package", fontWeight = FontWeight.SemiBold)
                            }
                        }

                        // Invoice Meta Card
                        SectionCard(title = "Invoice Details") {
                            OutlinedTextField(
                                value = invoiceNumber,
                                onValueChange = { invoiceNumber = it },
                                label = { Text("Invoice Number") },
                                singleLine = true,
                                colors = invoiceFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("invoice_number_input")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = issueDate,
                                    onValueChange = { issueDate = it },
                                    label = { Text("Issue Date") },
                                    singleLine = true,
                                    colors = invoiceFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = dueDate,
                                    onValueChange = { dueDate = it },
                                    label = { Text("Due Date") },
                                    singleLine = true,
                                    colors = invoiceFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                FilterChip(
                                    selected = !isPaid,
                                    onClick = { isPaid = false },
                                    label = { Text("Unpaid") },
                                    leadingIcon = if (!isPaid) {
                                        { Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DexWarning.copy(alpha = 0.22f),
                                        selectedLabelColor = DexWarning
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = isPaid,
                                    onClick = { isPaid = true },
                                    label = { Text("Paid") },
                                    leadingIcon = if (isPaid) {
                                        { Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DexSuccess.copy(alpha = 0.22f),
                                        selectedLabelColor = DexSuccess
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Bill To & Shipment Card
                        SectionCard(title = "Bill To & Shipment") {
                            OutlinedTextField(
                                value = customerName,
                                onValueChange = { customerName = it },
                                label = { Text("Customer / Consignee Name *") },
                                singleLine = true,
                                colors = invoiceFieldColors(),
                                modifier = Modifier.fillMaxWidth().testTag("invoice_customer_name_input")
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = customerPhone,
                                    onValueChange = { customerPhone = it },
                                    label = { Text("Phone") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    colors = invoiceFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = trackingNumber,
                                    onValueChange = { trackingNumber = it },
                                    label = { Text("Tracking #") },
                                    singleLine = true,
                                    colors = invoiceFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            OutlinedTextField(
                                value = customerAddress,
                                onValueChange = { customerAddress = it },
                                label = { Text("Customer Address (optional)") },
                                singleLine = true,
                                colors = invoiceFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = route,
                                    onValueChange = { route = it },
                                    label = { Text("Route (e.g. HKG → NBO)") },
                                    singleLine = true,
                                    colors = invoiceFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = paymentReference,
                                    onValueChange = { paymentReference = it },
                                    label = { Text("Payment Ref") },
                                    singleLine = true,
                                    colors = invoiceFieldColors(),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Line Items Card
                        SectionCard(
                            title = "Line Items",
                            trailingAction = {
                                TextButton(
                                    onClick = { lineItems = lineItems + InvoiceLineItem() },
                                    modifier = Modifier.testTag("add_invoice_line_button")
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, tint = DexOrange, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Add Item", color = DexOrange, fontWeight = FontWeight.Bold)
                                }
                            }
                        ) {
                            lineItems.forEachIndexed { idx, item ->
                                Surface(
                                    color = DexNavyCard,
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(1.dp, DexNavyBorder),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text("Item #${idx + 1}", style = MaterialTheme.typography.labelSmall, color = DexCyan)
                                            if (lineItems.size > 1) {
                                                IconButton(
                                                    onClick = { lineItems = lineItems.filterNot { it.id == item.id } }
                                                ) {
                                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove item", tint = DexError, modifier = Modifier.size(20.dp))
                                                }
                                            }
                                        }
                                        OutlinedTextField(
                                            value = item.description,
                                            onValueChange = { v ->
                                                lineItems = lineItems.map { if (it.id == item.id) it.copy(description = v) else it }
                                            },
                                            label = { Text("Description") },
                                            maxLines = 3,
                                            colors = invoiceFieldColors(),
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            OutlinedTextField(
                                                value = item.quantity,
                                                onValueChange = { v ->
                                                    lineItems = lineItems.map { if (it.id == item.id) it.copy(quantity = v) else it }
                                                },
                                                label = { Text("Qty") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                colors = invoiceFieldColors(),
                                                modifier = Modifier.weight(0.7f)
                                            )
                                            OutlinedTextField(
                                                value = item.unitPrice,
                                                onValueChange = { v ->
                                                    lineItems = lineItems.map { if (it.id == item.id) it.copy(unitPrice = v) else it }
                                                },
                                                label = { Text("Unit Rate (KES)") },
                                                singleLine = true,
                                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                                colors = invoiceFieldColors(),
                                                modifier = Modifier.weight(1.3f)
                                            )
                                        }
                                        Text(
                                            text = "Line Total: ${DexInvoicePdfGenerator.formatKes(item.lineTotal)}",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = DexSuccess,
                                            textAlign = TextAlign.End,
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                            }
                        }

                        // Adjustments & Notes Card
                        SectionCard(title = "Adjustments & Notes") {
                            OutlinedTextField(
                                value = discountInput,
                                onValueChange = { discountInput = it },
                                label = { Text("Discount (KES, optional)") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                colors = invoiceFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Add Tax / Handling Fee", style = MaterialTheme.typography.bodyMedium, color = DexTextPrimary)
                                Switch(
                                    checked = includeTax,
                                    onCheckedChange = { includeTax = it },
                                    colors = SwitchDefaults.colors(checkedTrackColor = DexOrange)
                                )
                            }
                            if (includeTax) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = taxLabel,
                                        onValueChange = { taxLabel = it },
                                        label = { Text("Label") },
                                        singleLine = true,
                                        colors = invoiceFieldColors(),
                                        modifier = Modifier.weight(1.2f)
                                    )
                                    OutlinedTextField(
                                        value = taxPercentInput,
                                        onValueChange = { taxPercentInput = it },
                                        label = { Text("Rate (%)") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                        colors = invoiceFieldColors(),
                                        modifier = Modifier.weight(0.8f)
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = notes,
                                onValueChange = { notes = it },
                                label = { Text("Notes / Terms") },
                                maxLines = 4,
                                colors = invoiceFieldColors(),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }
    }

    if (showBrandingDialog) {
        InvoiceBrandingDialog(
            initial = branding,
            onDismiss = { showBrandingDialog = false },
            onSave = { updated ->
                branding = updated
                InvoiceStore.saveBranding(context, updated)
                if (notes.isBlank() || notes == initialInvoice?.branding?.defaultNotes) {
                    notes = updated.defaultNotes
                }
                showBrandingDialog = false
                Toast.makeText(context, "Branding details saved", Toast.LENGTH_SHORT).show()
            }
        )
    }

    if (showPackagePicker) {
        AlertDialog(
            onDismissRequest = { showPackagePicker = false },
            containerColor = DexNavySurface,
            title = { Text("Select Package", color = DexOrange, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(
                    modifier = Modifier.heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(availablePackages.take(40), key = { it.id }) { pkg ->
                        Surface(
                            color = DexNavyCard,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, DexNavyBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { importFromPackage(pkg) }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        pkg.trackingNumber,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        ),
                                        color = DexCyan,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        pkg.consignee.ifBlank { "Unnamed consignee" },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DexTextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    DexInvoicePdfGenerator.formatKes(pkg.cost ?: 0.0),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = if (pkg.isPaid) DexSuccess else DexOrange
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPackagePicker = false }) {
                    Text("Close", color = DexTextSecondary)
                }
            }
        )
    }
}

@Composable
fun InvoiceBrandingDialog(
    initial: InvoiceBrandingConfig,
    onDismiss: () -> Unit,
    onSave: (InvoiceBrandingConfig) -> Unit
) {
    var companyName by remember { mutableStateOf(initial.companyName) }
    var tagline by remember { mutableStateOf(initial.tagline) }
    var phone by remember { mutableStateOf(initial.phone) }
    var email by remember { mutableStateOf(initial.email) }
    var address by remember { mutableStateOf(initial.address) }
    var website by remember { mutableStateOf(initial.website) }
    var paymentInstructions by remember { mutableStateOf(initial.paymentInstructions) }
    var defaultNotes by remember { mutableStateOf(initial.defaultNotes) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DexNavySurface,
        title = {
            Text("Company Branding & Payment Info", color = DexOrange, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Saved details appear automatically on every branded invoice PDF.",
                    style = MaterialTheme.typography.bodySmall,
                    color = DexTextSecondary
                )
                OutlinedTextField(value = companyName, onValueChange = { companyName = it }, label = { Text("Company Name") }, singleLine = true, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = tagline, onValueChange = { tagline = it }, label = { Text("Tagline") }, singleLine = true, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = phone, onValueChange = { phone = it }, label = { Text("Business Phone") }, placeholder = { Text("e.g. +254 7XX XXX XXX") }, singleLine = true, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Billing Email") }, placeholder = { Text("e.g. billing@dexcargo.com") }, singleLine = true, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = address, onValueChange = { address = it }, label = { Text("Office Address") }, placeholder = { Text("Street, Building, City") }, singleLine = true, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = website, onValueChange = { website = it }, label = { Text("Website") }, singleLine = true, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = paymentInstructions, onValueChange = { paymentInstructions = it }, label = { Text("Payment Instructions (M-Pesa / Bank)") }, placeholder = { Text("e.g. M-Pesa Paybill XXXXXX, Account: Invoice #") }, maxLines = 4, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(value = defaultNotes, onValueChange = { defaultNotes = it }, label = { Text("Default Footer Notes") }, maxLines = 3, colors = invoiceFieldColors(), modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(
                        InvoiceBrandingConfig(
                            companyName = companyName.trim().ifBlank { "DEX Logistics" },
                            tagline = tagline.trim(),
                            phone = phone.trim(),
                            email = email.trim(),
                            address = address.trim(),
                            website = website.trim(),
                            paymentInstructions = paymentInstructions.trim(),
                            defaultNotes = defaultNotes.trim()
                        )
                    )
                },
                colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground)
            ) {
                Text("Save Branding", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = DexTextSecondary)
            }
        }
    )
}

@Composable
fun BrandedInvoicePreviewCard(invoice: DexInvoiceData) {
    Surface(
        color = Color.White,
        shape = RoundedCornerShape(12.dp),
        shadowElevation = 6.dp,
        modifier = Modifier.fillMaxWidth().testTag("branded_invoice_preview_card")
    ) {
        Column {
            // Navy branded header
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF09101A))
                    .padding(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        DexLogisticsBrandLogo(size = 44.dp, showCardContainer = true)
                        Column {
                            Text(
                                invoice.branding.companyName.ifBlank { "DEX Logistics" },
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp
                            )
                            if (invoice.branding.tagline.isNotBlank()) {
                                Text(
                                    invoice.branding.tagline,
                                    color = DexOrange,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Column(horizontalAlignment = Alignment.End) {
                        Text("INVOICE", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                        Text(invoice.invoiceNumber, color = Color(0xFFCBD5E1), fontSize = 10.sp)
                        Text("Date: ${invoice.issueDate}", color = Color(0xFF94A3B8), fontSize = 9.sp)
                        Spacer(Modifier.height(4.dp))
                        Surface(
                            color = if (invoice.isPaid) Color(0xFFDCFCE7) else Color(0xFFFEF3C7),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                if (invoice.isPaid) "PAID" else "UNPAID",
                                color = if (invoice.isPaid) Color(0xFF166534) else Color(0xFF92400E),
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                val contacts = listOf(
                    invoice.branding.address,
                    invoice.branding.phone,
                    invoice.branding.email,
                    invoice.branding.website
                ).filter { it.isNotBlank() }
                if (contacts.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        contacts.joinToString(" • "),
                        color = Color(0xFFCBD5E1),
                        fontSize = 9.sp
                    )
                }
            }

            // Orange brand stripe
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(DexOrange)
            )

            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Bill To & Shipment Box
                Surface(
                    color = Color(0xFFF8FAFC),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("BILL TO", color = Color(0xFF1D58D8), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            Text(invoice.customerName.ifBlank { "Customer Name" }, color = Color(0xFF0F172A), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            if (invoice.customerPhone.isNotBlank()) {
                                Text(invoice.customerPhone, color = Color(0xFF475569), fontSize = 10.sp)
                            }
                            if (invoice.customerAddress.isNotBlank()) {
                                Text(invoice.customerAddress, color = Color(0xFF475569), fontSize = 10.sp)
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("SHIPMENT", color = DexOrange, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            if (invoice.trackingNumber.isNotBlank()) {
                                Text("Tracking: ${invoice.trackingNumber}", color = Color(0xFF0F172A), fontSize = 10.sp)
                            }
                            if (invoice.route.isNotBlank()) {
                                Text("Route: ${invoice.route}", color = Color(0xFF475569), fontSize = 10.sp)
                            }
                            if (invoice.paymentReference.isNotBlank()) {
                                Text("Ref: ${invoice.paymentReference}", color = Color(0xFF475569), fontSize = 10.sp)
                            }
                            if (invoice.dueDate.isNotBlank()) {
                                Text("Due: ${invoice.dueDate}", color = Color(0xFF475569), fontSize = 10.sp)
                            }
                        }
                    }
                }

                // Items Table Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF09101A), RoundedCornerShape(4.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("DESCRIPTION", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(2.2f))
                    Text("QTY", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(0.5f))
                    Text("AMOUNT", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
                }

                invoice.items.forEachIndexed { i, item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (i % 2 == 1) Color(0xFFF1F5F9) else Color.White)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Text(
                            item.description.ifBlank { "Logistics Service" },
                            color = Color(0xFF0F172A),
                            fontSize = 10.sp,
                            modifier = Modifier.weight(2.2f)
                        )
                        Text(
                            if (item.qtyValue % 1.0 == 0.0) item.qtyValue.toInt().toString() else "%.2f".format(item.qtyValue),
                            color = Color(0xFF475569),
                            fontSize = 10.sp,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(0.5f)
                        )
                        Text(
                            DexInvoicePdfGenerator.formatKes(item.lineTotal),
                            color = Color(0xFF0F172A),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.End,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    HorizontalDivider(color = Color(0xFFE2E8F0))
                }

                // Totals
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Subtotal: ${DexInvoicePdfGenerator.formatKes(invoice.subtotal)}", color = Color(0xFF475569), fontSize = 11.sp)
                    if (invoice.clampedDiscount > 0.0) {
                        Text("Discount: -${DexInvoicePdfGenerator.formatKes(invoice.clampedDiscount)}", color = Color(0xFFDC2626), fontSize = 11.sp)
                    }
                    if (invoice.taxPercent > 0.0) {
                        Text(
                            "${invoice.taxLabel.ifBlank { "Tax" }} (${invoice.taxPercent}%): ${DexInvoicePdfGenerator.formatKes(invoice.taxAmount)}",
                            color = Color(0xFF475569),
                            fontSize = 11.sp
                        )
                    }
                    Surface(
                        color = Color(0xFF09101A),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("TOTAL DUE", color = DexOrange, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text(
                                DexInvoicePdfGenerator.formatKes(invoice.grandTotal),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                }

                if (invoice.branding.paymentInstructions.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("PAYMENT INSTRUCTIONS", color = Color(0xFF1D58D8), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(invoice.branding.paymentInstructions, color = Color(0xFF475569), fontSize = 10.sp)
                    }
                }

                if (invoice.notes.isNotBlank()) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("NOTES & TERMS", color = Color(0xFF0F172A), fontSize = 9.sp, fontWeight = FontWeight.Bold)
                        Text(invoice.notes, color = Color(0xFF475569), fontSize = 10.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    trailingAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = DexNavySurface),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DexNavyBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexOrange
                )
                trailingAction?.invoke()
            }
            content()
        }
    }
}

@Composable
private fun invoiceFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = DexOrange,
    unfocusedBorderColor = DexNavyBorder,
    focusedTextColor = DexTextPrimary,
    unfocusedTextColor = DexTextPrimary,
    focusedContainerColor = DexNavyInput,
    unfocusedContainerColor = DexNavyInput
)

package com.example.ui

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent
import coil.request.ImageRequest
import com.example.data.DexRepository
import com.example.domain.*
import com.example.ui.components.AppErrorBanner
import com.example.ui.components.DexSearchBar
import com.example.ui.theme.*
import com.example.util.ErrorFormatter
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PaymentEvidenceScreen(
    session: UserSession,
    repository: DexRepository
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeTab by remember { mutableStateOf(0) } // 0: PENDING INBOX, 1: AUDIT LEDGER
    var evidenceType by remember { mutableStateOf("IMAGE") } // IMAGE vs SMS
    var evidenceSearchQuery by remember { mutableStateOf("") }

    val realtimeNotifications by repository.paymentNotificationsFlow.collectAsStateWithLifecycle()
    val realtimePackages by repository.packagesFlow.collectAsStateWithLifecycle()

    var notifications by remember { mutableStateOf<List<PaymentNotification>>(emptyList()) }
    var packages by remember { mutableStateOf<List<CargoPackage>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    LaunchedEffect(realtimeNotifications) {
        notifications = realtimeNotifications
    }

    LaunchedEffect(realtimePackages) {
        packages = realtimePackages
    }

    // Upload state
    var showUploadComposer by remember { mutableStateOf(false) }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var selectedImageBytes by remember { mutableStateOf<ByteArray?>(null) }
    var textContent by remember { mutableStateOf("") }
    var isUploading by remember { mutableStateOf(false) }
    var uploadErrorMessage by remember { mutableStateOf<String?>(null) }

    // Multi-select link dialog state
    var notificationToLink by remember { mutableStateOf<PaymentNotification?>(null) }
    var justUploadedNotification by remember { mutableStateOf<PaymentNotification?>(null) }
    var notificationToDelete by remember { mutableStateOf<PaymentNotification?>(null) }
    var isDeletingNotif by remember { mutableStateOf(false) }

    // Zoom image dialog state
    var enlargedImageUrl by remember { mutableStateOf<String?>(null) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        selectedImageUri = uri
        if (uri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    selectedImageBytes = stream.readBytes()
                }
            } catch (_: Throwable) {
                selectedImageBytes = null
            }
        } else {
            selectedImageBytes = null
        }
    }

    fun loadData() {
        scope.launch {
            isLoading = true
            try {
                notifications = repository.getPaymentNotifications()
                packages = repository.getPackages(forceOnline = true)
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(Unit) {
        loadData()
    }

    fun submitEvidence() {
        if (evidenceType == "IMAGE" && selectedImageUri == null && selectedImageBytes == null) {
            Toast.makeText(context, "Please select an evidence image or screenshot", Toast.LENGTH_SHORT).show()
            return
        }
        if (evidenceType == "SMS" && textContent.isBlank()) {
            Toast.makeText(context, "Please enter SMS or reference text note", Toast.LENGTH_SHORT).show()
            return
        }

        scope.launch {
            isUploading = true
            try {
                val bytes: ByteArray? = selectedImageBytes ?: selectedImageUri?.let { uri ->
                    try {
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    } catch (_: Throwable) { null }
                }
                val result = repository.uploadPaymentEvidence(
                    fileBytes = bytes,
                    fileName = selectedImageUri?.lastPathSegment,
                    textContent = textContent.ifBlank { null },
                    uploadedBy = session.name,
                    imageUri = selectedImageUri
                )
                if (result.isSuccess) {
                    val created = result.getOrNull()
                    if (created != null) {
                        notifications = listOf(created) + notifications.filter { it.id != created.id }
                        justUploadedNotification = created
                    }
                    Toast.makeText(context, "Payment evidence saved! Tap Link Packages.", Toast.LENGTH_SHORT).show()
                    selectedImageUri = null
                    selectedImageBytes = null
                    textContent = ""
                    uploadErrorMessage = null
                    showUploadComposer = false
                    loadData()
                } else {
                    val err = result.exceptionOrNull()?.localizedMessage ?: "Please try again"
                    val friendly = ErrorFormatter.format(err, defaultTitle = "Evidence Upload Failed")
                    uploadErrorMessage = friendly.message
                    Toast.makeText(context, friendly.message, Toast.LENGTH_SHORT).show()
                    loadData()
                }
            } finally {
                isUploading = false
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Payments",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = DexTextPrimary
                    )
                },
                actions = {
                    IconButton(onClick = { loadData() }) {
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
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showUploadComposer = !showUploadComposer },
                containerColor = DexOrange,
                contentColor = DexNavyBackground,
                icon = {
                    Icon(
                        if (showUploadComposer) Icons.Default.Close else Icons.Default.Add,
                        contentDescription = null
                    )
                },
                text = {
                    Text(
                        if (showUploadComposer) "Close" else "Upload",
                        fontWeight = FontWeight.Bold
                    )
                },
                modifier = Modifier.testTag("toggle_upload_evidence_fab")
            )
        },
        containerColor = DexNavyBackground
    ) { innerPadding ->
        val pendingList = remember(notifications) {
            notifications.filter { !it.status.equals("LINKED", ignoreCase = true) }
        }
        val auditList = remember(notifications) {
            notifications.filter { it.status.equals("LINKED", ignoreCase = true) }
        }
        val tabNotifications = if (activeTab == 0) pendingList else auditList
        val displayedNotifications = remember(tabNotifications, evidenceSearchQuery) {
            if (evidenceSearchQuery.isBlank()) {
                tabNotifications
            } else {
                val q = evidenceSearchQuery.trim().lowercase()
                tabNotifications.filter { notif ->
                    listOfNotNull(
                        notif.notification_number,
                        notif.mpesa_receipt,
                        notif.sender_phone,
                        notif.uploaded_by,
                        notif.text_content,
                        notif.note,
                        notif.amount?.toInt()?.toString()
                    ).any { it.lowercase().contains(q) } ||
                    notif.linked_packages?.any { it.lowercase().contains(q) } == true
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 92.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // CLEAN SEGMENTED TABS (Pending vs Linked)
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DexNavyCard, RoundedCornerShape(12.dp))
                        .padding(4.dp)
                ) {
                    val tabs = listOf(
                        0 to "Pending (${pendingList.size})",
                        1 to "Linked (${auditList.size})"
                    )
                    tabs.forEach { (idx, label) ->
                        val selected = activeTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(9.dp))
                                .background(if (selected) DexOrangePill else Color.Transparent)
                                .clickable { activeTab = idx }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = if (selected) DexOrangeLight else DexTextSecondary
                            )
                        }
                    }
                }
            }

            // SEARCH BAR RIGHT UNDER TABS
            item {
                DexSearchBar(
                    query = evidenceSearchQuery,
                    onQueryChange = { evidenceSearchQuery = it },
                    placeholder = "Search receipt #, M-Pesa ref, phone...",
                    inputTestTag = "payment_evidence_search_input"
                )
            }

            // Upload error banner
            uploadErrorMessage?.let { err ->
                item {
                    AppErrorBanner(
                        rawErrorMessage = err,
                        defaultTitle = "Evidence Upload Failed",
                        onDismiss = { uploadErrorMessage = null },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // JUST UPLOADED PROCEED BANNER
            if (justUploadedNotification != null) {
                item {
                    Surface(
                        color = DexOrange.copy(alpha = 0.15f),
                        border = BorderStroke(1.5.dp, DexOrange),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "✓ Evidence Uploaded Successfully!",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = DexOrangeLight
                                )
                                Text(
                                    text = "${justUploadedNotification?.notification_number} is ready. Proceed to link packages.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DexTextPrimary
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    notificationToLink = justUploadedNotification
                                    justUploadedNotification = null
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DexOrange,
                                    contentColor = DexNavyBackground
                                ),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Link Packages", fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // COLLAPSIBLE UPLOAD PAYMENT EVIDENCE CARD
            if (showUploadComposer) item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "UPLOAD PAYMENT EVIDENCE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexOrange
                            )

                            if (com.example.BuildConfig.DEBUG) {
                                // Sample receipt generator only in debug builds
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            val randomRef = "QKH" + (1000000..9999999).random()
                                            val sampleText = "M-PESA Ref: $randomRef Confirmed. KES 18,500 sent to DEX CARGO SERVICES (247247) on 15/09/2026. Consignee: ${session.name}."
                                            textContent = sampleText
                                            val tempDir = File(context.filesDir, "payment_evidence").apply { mkdirs() }
                                            val tempFile = File(tempDir, "temp_sample.jpg")
                                            com.example.util.ReceiptGenerator.generateReceiptScreenshot(
                                                notificationId = "PREVIEW",
                                                amount = 18500.0,
                                                mpesaRef = randomRef,
                                                senderPhone = "+254 700 123 456",
                                                uploadedBy = session.name,
                                                textContent = sampleText,
                                                outputFile = tempFile
                                            )
                                            if (tempFile.exists()) {
                                                selectedImageBytes = tempFile.readBytes()
                                                selectedImageUri = Uri.fromFile(tempFile)
                                            }
                                            Toast.makeText(context, "Sample receipt attached (DEBUG mode)", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, tint = DexOrangeLight, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Debug Sample Receipt", style = MaterialTheme.typography.labelSmall, color = DexOrangeLight)
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Segmented control: Image vs SMS/Notes
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = { evidenceType = "IMAGE" },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (evidenceType == "IMAGE") DexOrange else DexNavyCard,
                                    contentColor = if (evidenceType == "IMAGE") DexNavyBackground else DexTextSecondary
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Receipt Image", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                            }

                            Button(
                                onClick = {
                                    evidenceType = "SMS"
                                    selectedImageUri = null
                                    selectedImageBytes = null
                                },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (evidenceType == "SMS") DexOrange else DexNavyCard,
                                    contentColor = if (evidenceType == "SMS") DexNavyBackground else DexTextSecondary
                                ),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.Sms, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("SMS / Text", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        if (evidenceType == "IMAGE") {
                            Text(
                                text = "RECEIPT SCREENSHOT / IMAGE",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexTextSecondary
                            )
                        Spacer(Modifier.height(6.dp))

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    photoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                            shape = RoundedCornerShape(8.dp),
                            color = DexNavyInput,
                            border = BorderStroke(1.dp, if (selectedImageUri != null || selectedImageBytes != null) DexOrange else DexNavyBorder)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (selectedImageUri != null || selectedImageBytes != null) Icons.Default.CheckCircle else Icons.Default.AddPhotoAlternate,
                                        contentDescription = null,
                                        tint = if (selectedImageUri != null || selectedImageBytes != null) DexSuccess else DexOrange,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = if (selectedImageUri != null || selectedImageBytes != null) "✓ Receipt Screenshot Attached" else "Select receipt screenshot (Gallery / Files)...",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (selectedImageUri != null || selectedImageBytes != null) DexTextPrimary else DexTextSecondary
                                    )
                                }
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null, tint = DexTextSecondary)
                            }
                        }

                        // Screenshot preview
                        val previewModel: Any? = selectedImageBytes ?: selectedImageUri
                        if (previewModel != null) {
                            Spacer(Modifier.height(8.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DexNavySurfaceVariant)
                                    .border(1.dp, DexOrange.copy(alpha = 0.5f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                SubcomposeAsyncImage(
                                    model = ImageRequest.Builder(context)
                                        .data(previewModel)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = "Selected Receipt",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    val state = painter.state
                                    if (state is AsyncImagePainter.State.Loading) {
                                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                            CircularProgressIndicator(color = DexOrange, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                                        }
                                    } else {
                                        SubcomposeAsyncImageContent()
                                    }
                                }

                                // Clear attachment button
                                IconButton(
                                    onClick = {
                                        selectedImageUri = null
                                        selectedImageBytes = null
                                    },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(28.dp)
                                            .background(DexNavyBackground.copy(alpha = 0.85f), CircleShape),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }

                            Spacer(Modifier.height(14.dp))
                        }

                        Text(
                            text = if (evidenceType == "SMS") "PAYMENT SMS / TEXT EVIDENCE" else "OPTIONAL REFERENCE / MEMO",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexTextSecondary
                        )
                        Spacer(Modifier.height(6.dp))

                        OutlinedTextField(
                            value = textContent,
                            onValueChange = { textContent = it },
                            placeholder = { Text("e.g. QKH71920 Confirmed. KES 18,500 sent to DEX CARGO SERVICES on 15/09/2026...", style = MaterialTheme.typography.bodySmall) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = DexNavyInput,
                                unfocusedContainerColor = DexNavyInput,
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = DexTextPrimary,
                                unfocusedTextColor = DexTextPrimary
                            ),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(85.dp)
                        )

                        Spacer(Modifier.height(14.dp))

                        Button(
                            onClick = { submitEvidence() },
                            enabled = !isUploading,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DexOrange,
                                contentColor = DexNavyBackground
                            ),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            if (isUploading) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), color = DexNavyBackground, strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Upload to Verification Queue", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
            }

            // LIST OF NOTIFICATION CARDS
            if (displayedNotifications.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(48.dp))
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = if (activeTab == 0) "No pending payment notifications in inbox" else "No payment audit history recorded yet",
                                style = MaterialTheme.typography.titleSmall,
                                color = DexTextSecondary
                            )
                            Text(
                                text = "Upload receipts or M-Pesa statements above to notify operations",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextMuted
                            )
                        }
                    }
                }
            }

            items(displayedNotifications, key = { it.id }) { notif ->
                // Find all packages linked to this notification
                val linkedPkgs = remember(packages, notif) {
                    val notifId = notif.id.lowercase()
                    val notifNum = notif.notification_number?.lowercase().orEmpty()
                    packages.filter { pkg ->
                        val inIds = notif.linked_package_ids?.contains(pkg.id) == true
                        val inPkgs = notif.linked_packages?.any { it.contains(pkg.trackingNumber, ignoreCase = true) } == true
                        val refMatch = pkg.payment_ref?.lowercase()?.let { it == notifId || (notifNum.isNotBlank() && it == notifNum) } == true
                        inIds || inPkgs || refMatch
                    }
                }

                PaymentNotificationCard(
                    notif = notif,
                    linkedPackages = linkedPkgs,
                    repository = repository,
                    onLinkPayment = { notificationToLink = notif },
                    onImageClick = { url -> enlargedImageUrl = url },
                    onDelete = { notificationToDelete = notif }
                )
            }
        }
    }

    // MULTI-SELECT LINKING DIALOG
    notificationToLink?.let { notif ->
        MultiSelectLinkDialog(
            notif = notif,
            allPackages = packages,
            onDismiss = { notificationToLink = null },
            onConfirm = { allocations ->
                scope.launch {
                    val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                    val res = repository.linkPayment(
                        notificationId = notif.id,
                        allocations = allocations
                    )
                    if (res.isSuccess) {
                        val allocatedPkgIds = allocations.map { it.package_id }.toSet()
                        val totalAmt = allocations.sumOf { it.amount ?: 0.0 }
                        // Optimistically update state
                        packages = packages.map {
                            if (it.id in allocatedPkgIds) {
                                it.copy(status = "cleared", paid_at = now, cleared_at = now)
                            } else it
                        }
                        notifications = notifications.map {
                            if (it.id == notif.id) it.copy(status = "LINKED") else it
                        }
                        Toast.makeText(
                            context,
                            "KES ${"%,.0f".format(totalAmt)} accounted across ${allocations.size} package(s)! Marked as Paid Cargo.",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        Toast.makeText(context, "Payment linked with offline cache.", Toast.LENGTH_SHORT).show()
                    }
                    notificationToLink = null
                    loadData()
                    // After success, refresh packages, revenue summary, commissions, and payment evidence
                    repository.getPackages(forceOnline = true)
                    repository.getRevenueSummary()
                    repository.getCommissions()
                    repository.getPaymentNotifications()
                }
            }
        )
    }

    // DELETE NOTIFICATION DIALOG
    notificationToDelete?.let { notif ->
        AlertDialog(
            onDismissRequest = { if (!isDeletingNotif) notificationToDelete = null },
            containerColor = DexNavyCard,
            title = {
                Text(
                    text = "Delete Payment Evidence",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            },
            text = {
                Text(
                    text = "Are you sure you want to delete payment notification ${notif.notification_number ?: notif.id}? This will remove it from the backend and from all devices in real time.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DexTextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            isDeletingNotif = true
                            val res = repository.deletePaymentNotification(notif.id)
                            isDeletingNotif = false
                            notificationToDelete = null
                            if (res.isSuccess) {
                                Toast.makeText(context, "Payment evidence deleted", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Delete failed: ${res.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexError),
                    enabled = !isDeletingNotif
                ) {
                    if (isDeletingNotif) {
                        CircularProgressIndicator(color = Color.White, modifier = Modifier.size(16.dp))
                    } else {
                        Text("Delete")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { notificationToDelete = null },
                    enabled = !isDeletingNotif
                ) {
                    Text("Cancel", color = DexTextSecondary)
                }
            }
        )
    }

    // ENLARGED IMAGE DIALOG
    enlargedImageUrl?.let { url ->
        Dialog(onDismissRequest = { enlargedImageUrl = null }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = DexNavyBackground,
                border = BorderStroke(1.dp, DexOrange),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Payment Evidence Receipt", style = MaterialTheme.typography.titleMedium, color = DexOrange)
                        IconButton(onClick = { enlargedImageUrl = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Close", tint = DexTextSecondary)
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    val modalModel: Any = remember(url) {
                        val bytes = repository.getEvidenceImageBytes(url)
                        if (bytes != null && bytes.isNotEmpty()) {
                            bytes
                        } else if (url.startsWith("file://")) {
                            val f = File(url.removePrefix("file://"))
                            if (f.exists()) f else url
                        } else if (url.startsWith("/")) {
                            val f = File(url)
                            if (f.exists()) f else url
                        } else url
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(420.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(DexNavySurfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        SubcomposeAsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(modalModel)
                                .crossfade(true)
                                .build(),
                            contentDescription = "Full Receipt",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        ) {
                            val state = painter.state
                            if (state is AsyncImagePainter.State.Loading) {
                                CircularProgressIndicator(color = DexOrange, strokeWidth = 2.dp, modifier = Modifier.size(32.dp))
                            } else if (state is AsyncImagePainter.State.Error) {
                                val notifMatch = notifications.find { it.id == url || it.image_url == url }
                                if (notifMatch != null && !notifMatch.text_content.isNullOrBlank()) {
                                    Text(
                                        text = notifMatch.text_content,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = DexTextPrimary,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                } else {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(16.dp)) {
                                        Icon(Icons.Default.ImageNotSupported, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(48.dp))
                                        Spacer(Modifier.height(8.dp))
                                        Text("Unable to load receipt image", style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = DexTextMuted)
                                    }
                                }
                            } else {
                                SubcomposeAsyncImageContent(
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Payment Notification Card.
 * Adheres strictly to:
 * - Direct signed backend URL loading via AsyncImage
 * - Styled fallback icon/placeholder if missing or failed (never fake vouchers)
 * - Linked package chips prominently displayed on card
 */
@Composable
fun PaymentNotificationCard(
    notif: PaymentNotification,
    linkedPackages: List<CargoPackage>,
    repository: DexRepository,
    onLinkPayment: () -> Unit,
    onImageClick: (String) -> Unit,
    onDelete: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isLinked = notif.status.equals("LINKED", ignoreCase = true)
    var resolvedUrl by remember(notif.id, notif.image_url) {
        mutableStateOf(repository.resolveEvidenceImageUrl(notif.image_url))
    }
    var isFetchingUrl by remember(notif.id) { mutableStateOf(false) }

    LaunchedEffect(notif.id, notif.image_url) {
        if (resolvedUrl == null && (notif.has_image == true || notif.displayHasImage)) {
            isFetchingUrl = true
            resolvedUrl = repository.getEvidenceUrlForNotification(notif.id, notif.image_url)
            isFetchingUrl = false
        }
    }

    val reloadUrl: () -> Unit = {
        scope.launch {
            val freshRes = repository.getPaymentEvidence(notif.id)
            if (freshRes.isSuccess) {
                resolvedUrl = freshRes.getOrNull()?.resolvedUrl
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (isLinked) DexSuccess.copy(alpha = 0.4f) else DexNavyBorder)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            // Header: Notification ID + Status Pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Receipt, contentDescription = null, tint = DexOrange, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = notif.notification_number ?: notif.id,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = DexOrange
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = if (isLinked) DexSuccess.copy(alpha = 0.2f) else DexWarning.copy(alpha = 0.2f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = notif.status.uppercase(),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (isLinked) DexSuccess else DexWarning,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    if (onDelete != null) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("delete_notif_btn_${notif.id}")
                        ) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Delete payment evidence",
                                tint = DexTextMuted,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            val textBody = notif.text_content?.takeIf { it.isNotBlank() } ?: notif.note?.takeIf { it.isNotBlank() }
            val hasText = textBody != null
            val localBytes = remember(notif.id) { repository.getEvidenceImageBytes(notif.id) }
            val cardImageModel: Any? = localBytes ?: resolvedUrl
            val hasImageToShow = cardImageModel != null &&
                (notif.has_image == true || notif.displayHasImage || localBytes != null)
            var imageLoadFailed by remember(notif.id, cardImageModel) { mutableStateOf(false) }

            // Only render image preview when an image actually exists and hasn't failed to load.
            // Text-only evidence must NOT show "No image attached".
            if (hasImageToShow && cardImageModel != null && !imageLoadFailed) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(175.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DexNavySurfaceVariant)
                        .border(1.dp, DexNavyBorder, RoundedCornerShape(8.dp))
                        .clickable { onImageClick(resolvedUrl ?: notif.id) },
                    contentAlignment = Alignment.Center
                ) {
                    SubcomposeAsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(cardImageModel)
                            .crossfade(true)
                            .build(),
                        contentDescription = "Payment Proof Receipt Screenshot",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        val state = painter.state
                        when (state) {
                            is AsyncImagePainter.State.Loading -> {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = DexOrange, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
                                }
                            }
                            is AsyncImagePainter.State.Error -> {
                                LaunchedEffect(state) {
                                    imageLoadFailed = true
                                    reloadUrl()
                                }
                            }
                            else -> {
                                SubcomposeAsyncImageContent(
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Fit
                                )
                            }
                        }
                    }

                    // Zoom indicator overlay
                    Surface(
                        color = DexNavyBackground.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(topStart = 8.dp),
                        modifier = Modifier.align(Alignment.BottomEnd)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Icon(
                                Icons.Default.ZoomIn,
                                contentDescription = "Zoom Receipt",
                                tint = DexOrange,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("Tap to Zoom", style = MaterialTheme.typography.labelSmall, color = Color.White)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            } else if (isFetchingUrl) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = DexOrange, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.height(8.dp))
            } else if (!hasText) {
                NoImageAttachedCard(notif = notif)
                Spacer(Modifier.height(10.dp))
            }

            // UPLOADED TEXT / SMS EVIDENCE CONTAINER (High visibility)
            if (textBody != null) {
                Surface(
                    color = DexNavySurfaceVariant,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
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
                                    Icons.Default.Sms,
                                    contentDescription = null,
                                    tint = DexOrange,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "UPLOADED PAYMENT TEXT / SMS",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = DexOrangeLight
                                )
                            }

                            // Copy button
                            IconButton(
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                    val clip = android.content.ClipData.newPlainText("Payment Text", textBody)
                                    clipboard.setPrimaryClip(clip)
                                    Toast.makeText(context, "Payment text copied", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Icon(
                                    Icons.Default.ContentCopy,
                                    contentDescription = "Copy Text",
                                    tint = DexTextMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = textBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextPrimary
                        )

                        // Reference & amount badges if available
                        if (notif.amount != null || notif.mpesa_receipt != null) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (notif.amount != null) {
                                    Surface(
                                        color = DexSuccess.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "KES ${"%,.0f".format(notif.amount)}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = DexSuccess,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                if (notif.mpesa_receipt != null) {
                                    Surface(
                                        color = DexOrange.copy(alpha = 0.15f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = "Ref: ${notif.mpesa_receipt}",
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            ),
                                            color = DexOrangeLight,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // LINKED PACKAGE CHIPS (Prominently displayed on card)
            if (linkedPackages.isNotEmpty()) {
                Text(
                    text = "Linked Packages (${linkedPackages.size}):",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = DexSuccess
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    linkedPackages.forEach { pkg ->
                        Surface(
                            color = DexSuccess.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp),
                            border = BorderStroke(0.5.dp, DexSuccess.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = DexSuccess, modifier = Modifier.size(12.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "${pkg.trackingNumber} (${pkg.consignee})",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = DexSuccess
                                )
                                pkg.cost?.let { c ->
                                    Text(
                                        text = " • KES ${"%,.0f".format(c)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DexTextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            // Footer info & Link button (Shows PROCEED)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val showImageBadge = hasImageToShow && !imageLoadFailed
                val typeLabel = when {
                    showImageBadge && hasText -> "Image + Text"
                    showImageBadge -> "Receipt Image"
                    hasText -> "Text / SMS"
                    else -> notif.evidence_type?.replace("_", " ") ?: "Evidence"
                }
                Text(
                    text = "By ${notif.uploaded_by ?: "Staff"} • $typeLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = DexTextMuted
                )

                if (!isLinked) {
                    Button(
                        onClick = onLinkPayment,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DexOrange,
                            contentColor = DexNavyBackground
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.testTag("link_to_packages_button_${notif.id}")
                    ) {
                        Icon(
                            Icons.Default.Link,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Link to Packages",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.3.sp
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun NoImageAttachedCard(notif: PaymentNotification) {
    Surface(
        color = DexNavySurfaceVariant,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, DexNavyBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                Icons.Default.ImageNotSupported,
                contentDescription = null,
                tint = DexTextMuted,
                modifier = Modifier.size(36.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "No image attached",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = DexTextSecondary
            )
            if (!notif.note.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = notif.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = DexOrangeLight
                )
            }
            if (notif.amount != null || !notif.mpesa_receipt.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    notif.amount?.let { amt ->
                        Text(
                            text = "KES ${"%,.0f".format(amt)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexSuccess
                        )
                    }
                    if (!notif.mpesa_receipt.isNullOrBlank()) {
                        Text(
                            text = "Ref: ${notif.mpesa_receipt}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = DexTextMuted
                        )
                    }
                }
            }
        }
    }
}

/**
 * Multi-Select Linking Dialog with Search and Clear styling.
 */
@Composable
fun MultiSelectLinkDialog(
    notif: PaymentNotification,
    allPackages: List<CargoPackage>,
    onDismiss: () -> Unit,
    onConfirm: (List<PaymentAllocation>) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    // Map of selected package ID -> allocated amount
    var selectedAllocations by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }

    val unlinkedPackages = remember(allPackages) {
        allPackages.filter { !it.isClearedOrBeyond && !it.isPaid }
    }

    val filteredPackages = remember(unlinkedPackages, searchQuery) {
        if (searchQuery.isBlank()) {
            unlinkedPackages
        } else {
            val q = searchQuery.trim().lowercase()
            unlinkedPackages.filter {
                it.trackingNumber.lowercase().contains(q) ||
                it.consignee.lowercase().contains(q) ||
                (it.phone ?: "").lowercase().contains(q) ||
                it.effectiveDescription.lowercase().contains(q)
            }
        }
    }

    val totalAllocated = selectedAllocations.values.sum()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Link Evidence to Package(s)", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DexOrange)
                Text(
                    text = "Notification: ${notif.notification_number ?: notif.id}",
                    style = MaterialTheme.typography.bodySmall,
                    color = DexTextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Sleek search bar with clear button
                DexSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search tracking #, consignee, phone...",
                    inputTestTag = "multi_link_search_input"
                )

                // Allocation summary row
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${selectedAllocations.size} package(s) selected",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text(
                            text = "Total: KES ${"%,.0f".format(totalAllocated)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexSuccess
                        )
                    }
                }

                if (selectedAllocations.isNotEmpty()) {
                    TextButton(
                        onClick = { selectedAllocations = emptyMap() },
                        modifier = Modifier.align(Alignment.End),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                    ) {
                        Text("Clear Selection", style = MaterialTheme.typography.labelSmall, color = DexError)
                    }
                }

                // Scrollable list of selectable packages
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (filteredPackages.isEmpty()) {
                        item {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(20.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("No matching pending packages found.", color = DexTextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else {
                        items(filteredPackages, key = { it.id }) { pkg ->
                            val isSelected = selectedAllocations.containsKey(pkg.id)
                            val pkgCost = pkg.cost ?: 0.0

                            Surface(
                                color = if (isSelected) DexNavySurfaceVariant else DexNavySurface,
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, if (isSelected) DexOrange else DexNavyBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        val next = selectedAllocations.toMutableMap()
                                        if (isSelected) {
                                            next.remove(pkg.id)
                                        } else {
                                            next[pkg.id] = pkgCost
                                        }
                                        selectedAllocations = next
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            val next = selectedAllocations.toMutableMap()
                                            if (checked) {
                                                next[pkg.id] = pkgCost
                                            } else {
                                                next.remove(pkg.id)
                                            }
                                            selectedAllocations = next
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = DexOrange,
                                            checkmarkColor = DexNavyBackground
                                        )
                                    )

                                    Spacer(Modifier.width(4.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = pkg.trackingNumber,
                                            style = MaterialTheme.typography.bodySmall.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            ),
                                            color = DexOrangeLight
                                        )
                                        Text(
                                            text = pkg.consignee,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexTextPrimary
                                        )
                                        Text(
                                            text = pkg.effectiveDescription,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexTextMuted
                                        )
                                    }

                                    Text(
                                        text = "KES ${"%,.0f".format(pkgCost)}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = DexSuccess
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val allocations = selectedAllocations.map { (pkgId, amt) ->
                        PaymentAllocation(package_id = pkgId, amount = amt)
                    }
                    onConfirm(allocations)
                },
                enabled = selectedAllocations.isNotEmpty(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = DexSuccess,
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Proceed & Confirm Link (${selectedAllocations.size})", fontWeight = FontWeight.Bold)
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
fun MetricBox(
    title: String,
    count: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = DexNavySurface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, DexNavyBorder),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = DexTextSecondary)
            Spacer(Modifier.height(4.dp))
            Text(count, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold), color = accentColor)
        }
    }
}


package com.example.ui

import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.DexRepository
import com.example.domain.ManifestImportResponse
import com.example.domain.ManifestPackagePreview
import com.example.domain.ManifestRow
import com.example.domain.UserSession
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManifestScreen(
    session: UserSession,
    repository: DexRepository,
    onNavigateToPackages: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // "Manifest upload is available to every active DEX employee role:
    // admin, sales representative, sales manager, logistics manager, and finance manager."
    val hasPermission = session.role.canImportManifest

    var selectedCategory by remember { mutableStateOf("general") }
    var selectedFileUri by remember { mutableStateOf<Uri?>(null) }
    var selectedFileName by remember { mutableStateOf<String?>(null) }
    var cachedFileBytes by remember { mutableStateOf<ByteArray?>(null) }
    var previewResult by remember { mutableStateOf<ManifestImportResponse?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var isCommitted by remember { mutableStateOf(false) }
    var showCommitDialog by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Tab state for Preview tables: 0 = Ready, 1 = Duplicates, 2 = Invalid
    var activePreviewTab by remember { mutableStateOf(0) }

    fun processFile(fileBytes: ByteArray, fileName: String, commit: Boolean) {
        scope.launch {
            isProcessing = true
            errorMessage = null
            try {
                val res = repository.importManifest(fileBytes, fileName, selectedCategory, commit)
                if (res.isSuccess) {
                    val body = res.getOrNull()!!
                    previewResult = body
                    if (commit) {
                        isCommitted = true
                        // Automatically refresh package list / cache
                        repository.getPackages(forceOnline = true)
                        Toast.makeText(context, "Successfully committed ${body.effectiveReadyRows} packages to database!", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, "Preview extracted ${body.effectiveTotalRows} rows (${body.effectiveReadyRows} ready)", Toast.LENGTH_SHORT).show()
                    }
                } else {
                    val err = res.exceptionOrNull()?.message ?: "Import failed"
                    errorMessage = err
                    Toast.makeText(context, "Manifest import error: $err", Toast.LENGTH_LONG).show()
                }
            } finally {
                isProcessing = false
            }
        }
    }

    // Helper to resolve file name from Uri
    fun queryFileName(uri: Uri): String {
        var name = uri.lastPathSegment ?: "manifest.xlsx"
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (nameIndex != -1 && cursor.moveToFirst()) {
                name = cursor.getString(nameIndex)
            }
        }
        return name
    }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            val fileName = queryFileName(uri)
            // File format validation: Block any non-.xlsx upload attempt immediately with a clear user message
            if (!fileName.endsWith(".xlsx", ignoreCase = true)) {
                errorMessage = "Invalid file format: Only Excel (.xlsx) files are supported. Please choose an .xlsx spreadsheet."
                Toast.makeText(context, errorMessage, Toast.LENGTH_LONG).show()
                return@rememberLauncherForActivityResult
            }

            errorMessage = null
            selectedFileUri = uri
            selectedFileName = fileName
            isCommitted = false
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: ByteArray(0)
            cachedFileBytes = bytes
            processFile(bytes, fileName, commit = false)
        }
    }

    if (!hasPermission) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(DexNavyBackground)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Lock, contentDescription = null, tint = DexError, modifier = Modifier.size(54.dp))
                Spacer(Modifier.height(16.dp))
                Text("Restricted Access", style = MaterialTheme.typography.titleLarge, color = DexTextPrimary)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Manifest ingestion is restricted to authorized DEX personnel.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = DexTextSecondary
                )
            }
        }
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, tint = DexOrange, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Import Manifest", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        }
                        Text("Ingest & Validate Consignment Spreadsheets (.xlsx)", style = MaterialTheme.typography.labelSmall, color = DexOrange)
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Error banner if any
            errorMessage?.let { err ->
                item {
                    Surface(
                        color = DexError.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, DexError),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = DexError)
                            Spacer(Modifier.width(8.dp))
                            Text(err, color = DexError, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            // Step 1: Category Selection
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DexNavyBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "1. Cargo Category",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexOrange
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Select freight ingestion category for spreadsheet parsing:",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextSecondary
                        )
                        Spacer(Modifier.height(10.dp))

                        // Supported cargo categories: General Cargo · Air, Special Cargo · Air, Sea Cargo
                        val categories = listOf(
                            "general" to "General Cargo · Air",
                            "special" to "Special Cargo · Air",
                            "sea" to "Sea Cargo"
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            categories.forEach { (catKey, catLabel) ->
                                FilterChip(
                                    selected = selectedCategory == catKey,
                                    onClick = {
                                        selectedCategory = catKey
                                        // If file already selected, re-preview under new category
                                        cachedFileBytes?.let { bytes ->
                                            selectedFileName?.let { name ->
                                                processFile(bytes, name, commit = false)
                                            }
                                        }
                                    },
                                    label = { Text(catLabel, style = MaterialTheme.typography.labelSmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DexOrange,
                                        selectedLabelColor = DexNavyBackground,
                                        containerColor = DexNavyCard,
                                        labelColor = DexTextSecondary
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // Step 2: Upload Action (.xlsx files only)
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DexNavyBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "2. Select Excel Spreadsheet (.xlsx)",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexOrange
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Only Microsoft Excel (.xlsx) spreadsheets are accepted. Automatic column mapping parses client name, tracking number, pieces, weight, CBM, and rate.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextSecondary
                        )

                        Spacer(Modifier.height(12.dp))

                        Button(
                            onClick = {
                                // Request xlsx / spreadsheet
                                filePicker.launch("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("pick_manifest_file_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DexOrange,
                                contentColor = DexNavyBackground
                            ),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Choose .XLSX Manifest File", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                        }

                        if (selectedFileName != null) {
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                color = DexNavyCard,
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = DexCyan, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = selectedFileName ?: "",
                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                                        color = DexCyan
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Step 3: Two-stage Summary & Preview
            previewResult?.let { result ->
                val readyRows = result.effectiveReadyRows
                val duplicateRows = result.effectiveDuplicateRows
                val invalidRows = result.effectiveInvalidRows
                val totalRows = result.effectiveTotalRows

                // Summary Cards
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, DexNavyBorder)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "3. Manifest Preview Summary",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = DexOrange
                                )

                                Surface(
                                    color = if (isCommitted) DexSuccess.copy(alpha = 0.2f) else DexWarning.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (isCommitted) "COMMITTED TO DATABASE" else "PREVIEW STAGE",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (isCommitted) DexSuccess else DexWarning,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.height(12.dp))

                            // 4 Metrics: Total rows, Ready to import, Duplicates / conflicts, Invalid rows
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MetricCard(
                                    label = "Total Rows",
                                    count = totalRows,
                                    color = Color.White,
                                    modifier = Modifier.weight(1f)
                                )
                                MetricCard(
                                    label = "Ready to Import",
                                    count = readyRows,
                                    color = DexSuccess,
                                    modifier = Modifier.weight(1f)
                                )
                                MetricCard(
                                    label = "Duplicates",
                                    count = duplicateRows,
                                    color = DexWarning,
                                    modifier = Modifier.weight(1f)
                                )
                                MetricCard(
                                    label = "Invalid Rows",
                                    count = invalidRows,
                                    color = DexError,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            Spacer(Modifier.height(16.dp))

                            // Commit action or View in Packages button
                            if (!isCommitted) {
                                Button(
                                    onClick = { showCommitDialog = true },
                                    enabled = !isProcessing && readyRows > 0,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DexSuccess,
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .testTag("commit_manifest_button")
                                ) {
                                    if (isProcessing) {
                                        CircularProgressIndicator(modifier = Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Ingesting $readyRows packages...")
                                    } else {
                                        Icon(Icons.Default.CloudUpload, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Commit $readyRows Ready Packages", fontWeight = FontWeight.Bold)
                                    }
                                }
                            } else {
                                Button(
                                    onClick = onNavigateToPackages,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DexOrange,
                                        contentColor = DexNavyBackground
                                    ),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Icon(Icons.Default.List, contentDescription = null)
                                    Spacer(Modifier.width(8.dp))
                                    Text("View in Packages", fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.width(8.dp))
                                    Icon(Icons.Default.ArrowForward, contentDescription = null)
                                }
                            }
                        }
                    }
                }

                // Tabbed Lists for Ready, Duplicates, Invalid
                item {
                    TabRow(
                        selectedTabIndex = activePreviewTab,
                        containerColor = DexNavySurface,
                        contentColor = DexOrange
                    ) {
                        Tab(
                            selected = activePreviewTab == 0,
                            onClick = { activePreviewTab = 0 },
                            text = { Text("Ready ($readyRows)", fontWeight = FontWeight.Bold) }
                        )
                        Tab(
                            selected = activePreviewTab == 1,
                            onClick = { activePreviewTab = 1 },
                            text = { Text("Duplicates ($duplicateRows)", fontWeight = FontWeight.Bold) }
                        )
                        Tab(
                            selected = activePreviewTab == 2,
                            onClick = { activePreviewTab = 2 },
                            text = { Text("Invalid ($invalidRows)", fontWeight = FontWeight.Bold) }
                        )
                    }
                }

                // Render items corresponding to the active preview tab
                val previewList = when (activePreviewTab) {
                    0 -> {
                        if (result.ready.isNotEmpty()) {
                            result.ready
                        } else {
                            result.rows.map { row ->
                                ManifestPackagePreview(
                                    tracking_number = row.trackingNumber,
                                    consignee = row.customerName,
                                    pcs = row.pieces?.toDouble(),
                                    weight = row.weight,
                                    volume_cbm = row.cbm,
                                    cost = row.price,
                                    item_description = row.description
                                )
                            }
                        }
                    }
                    1 -> result.duplicates
                    2 -> result.invalid
                    else -> emptyList()
                }

                if (previewList.isEmpty()) {
                    item {
                        Surface(
                            color = DexNavyCard,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = when (activePreviewTab) {
                                        0 -> "No ready rows to display."
                                        1 -> "No duplicates found in spreadsheet."
                                        else -> "No invalid rows found. All entries parsed cleanly!"
                                    },
                                    color = DexTextMuted,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }
                } else {
                    items(previewList) { item ->
                        ManifestPreviewItemCard(
                            item = item,
                            statusTab = activePreviewTab
                        )
                    }
                }
            }
        }
    }

    // Confirmation Dialog before Committing
    if (showCommitDialog) {
        val readyCount = previewResult?.effectiveReadyRows ?: 0
        val categoryTitle = when (selectedCategory) {
            "special" -> "Special Cargo · Air"
            "sea" -> "Sea Cargo"
            else -> "General Cargo · Air"
        }

        AlertDialog(
            onDismissRequest = { showCommitDialog = false },
            title = {
                Text("Confirm Manifest Commit", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = DexOrange)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "You are about to ingest and commit $readyCount validated packages into the active operational database under category: $categoryTitle.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DexTextPrimary
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "File: ${selectedFileName ?: "manifest.xlsx"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexCyan
                    )
                    Text(
                        "All packages will be imported with operational status UNPAID, ready for customs clearance and revenue accounting.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DexTextSecondary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showCommitDialog = false
                        cachedFileBytes?.let { bytes ->
                            selectedFileName?.let { name ->
                                processFile(bytes, name, commit = true)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DexSuccess,
                        contentColor = Color.White
                    )
                ) {
                    Text("Confirm & Ingest")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCommitDialog = false }) {
                    Text("Cancel", color = DexTextSecondary)
                }
            },
            containerColor = DexNavySurface
        )
    }
}

@Composable
fun MetricCard(
    label: String,
    count: Int,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        color = color.copy(alpha = 0.12f),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(0.5.dp, color.copy(alpha = 0.3f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(text = "$count", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = color)
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = DexTextSecondary, fontSize = 9.sp)
        }
    }
}

@Composable
fun ManifestPreviewItemCard(
    item: ManifestPackagePreview,
    statusTab: Int
) {
    val borderColor = when (statusTab) {
        0 -> DexSuccess.copy(alpha = 0.4f)
        1 -> DexWarning.copy(alpha = 0.4f)
        else -> DexError.copy(alpha = 0.4f)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = DexNavySurface),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(0.8.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.tracking_number.ifBlank { item.id.ifBlank { "Line item" } },
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = DexOrangeLight
                )

                item.cost?.let { cost ->
                    Text(
                        text = "KES ${"%,.0f".format(cost)}",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                        color = DexSuccess
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.consignee.ifBlank { "Unspecified client" },
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = DexTextPrimary
                )
                Text(
                    text = "${item.pcs?.toInt() ?: 1} pcs • ${item.weight ?: 0.0} kg • ${item.volume_cbm ?: 0.0} CBM",
                    style = MaterialTheme.typography.labelSmall,
                    color = DexTextMuted
                )
            }

            if (!item.item_description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = item.item_description,
                    style = MaterialTheme.typography.labelSmall,
                    color = DexTextSecondary
                )
            }

            if (!item.issue.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Surface(
                    color = DexError.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(4.dp)
                ) {
                    Text(
                        text = "Issue: ${item.issue}",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexError,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

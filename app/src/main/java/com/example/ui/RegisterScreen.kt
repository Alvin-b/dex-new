package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.data.DexRepository
import com.example.domain.CargoPackage
import com.example.domain.UserSession
import com.example.ui.components.CameraXScannerDialog
import com.example.ui.theme.*
import com.example.util.ErrorFormatter
import com.example.util.PackageStickerOcrEngine
import com.example.util.StickerOcrResult
import kotlinx.coroutines.launch
import java.util.UUID

enum class RegisterMode {
    ADVANCED_OCR,
    MANUAL_FORM
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RegisterScreen(
    session: UserSession,
    repository: DexRepository,
    onNavigateBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var mode by remember { mutableStateOf(RegisterMode.ADVANCED_OCR) }

    // Form inputs for package registration
    var trackingNumber by remember { mutableStateOf("") }
    var consigneeName by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var cargoCategory by remember { mutableStateOf("general") }
    var freightMode by remember { mutableStateOf("Air Freight") }
    var pieces by remember { mutableStateOf("1") }
    var weightKg by remember { mutableStateOf("") }
    var cbm by remember { mutableStateOf("") }
    var costKes by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var originHub by remember { mutableStateOf("Hong Kong (HKG)") }
    var destinationCity by remember { mutableStateOf("Nairobi (NBO)") }
    var isSubmitting by remember { mutableStateOf(false) }

    // OCR Scanning State
    var isOcrProcessing by remember { mutableStateOf(false) }
    var showCameraScanner by remember { mutableStateOf(false) }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var ocrResult by remember { mutableStateOf<StickerOcrResult?>(null) }
    var ocrErrorMessage by remember { mutableStateOf<String?>(null) }
    var showRawText by remember { mutableStateOf(false) }
    var registeredSuccessPackage by remember { mutableStateOf<CargoPackage?>(null) }
    var hasExtractedDetails by remember { mutableStateOf(false) }

    // Helper to reset form for next registration
    fun resetForm() {
        trackingNumber = ""
        consigneeName = ""
        phone = ""
        weightKg = ""
        cbm = ""
        pieces = "1"
        costKes = ""
        description = ""
        originHub = "Hong Kong (HKG)"
        destinationCity = "Nairobi (NBO)"
        freightMode = "Air Freight"
        cargoCategory = "general"
        ocrResult = null
        ocrErrorMessage = null
        showRawText = false
        showCameraScanner = false
        selectedImageUri = null
        registeredSuccessPackage = null
        hasExtractedDetails = false
    }

    // Apply only truly extracted OCR fields; show honest feedback when unreadable
    fun onStickerExtracted(result: StickerOcrResult) {
        ocrResult = result
        registeredSuccessPackage = null
        showRawText = false

        if (!result.errorMessage.isNullOrBlank()) {
            hasExtractedDetails = false
            ocrErrorMessage = result.errorMessage
            Toast.makeText(context, result.errorMessage, Toast.LENGTH_LONG).show()
            return
        }

        if (result.rawText.isBlank()) {
            hasExtractedDetails = false
            ocrErrorMessage = "No readable text found. Move closer with good lighting or try Gallery / Manual Entry."
            Toast.makeText(context, ocrErrorMessage, Toast.LENGTH_LONG).show()
            return
        }

        if (result.detectedFieldsCount == 0) {
            hasExtractedDetails = false
            ocrErrorMessage = "Text was read, but no sticker fields matched. Tap 'View detected text' below or enter manually."
            Toast.makeText(context, ocrErrorMessage, Toast.LENGTH_LONG).show()
            return
        }

        ocrErrorMessage = null
        hasExtractedDetails = true

        result.trackingNumber?.let { trackingNumber = it }
        result.consigneeName?.let { consigneeName = it }
        result.phone?.let { phone = it }
        result.weightKg?.let { weightKg = it.toString() }
        result.cbm?.let { cbm = it.toString() }
        result.pieces?.let { pieces = it.toString() }
        result.estimatedCostKes?.let { costKes = it.toInt().toString() }
        result.description?.let { description = it }
        originHub = result.origin
        destinationCity = result.destination
        freightMode = result.freightMode
        cargoCategory = if (result.freightMode.contains("Sea", ignoreCase = true)) "sea" else "general"

        val engineName = if (result.isGeminiPowered) "AI Vision" else "On-device OCR"
        Toast.makeText(
            context,
            "Extracted ${result.detectedFieldsCount} field(s) via $engineName. Review & tap Register.",
            Toast.LENGTH_LONG
        ).show()
    }

    // Function to submit package registration
    fun submitPackageRegistration() {
        if (trackingNumber.isBlank()) {
            Toast.makeText(context, "Please enter or verify the Tracking Number", Toast.LENGTH_SHORT).show()
            return
        }
        if (consigneeName.isBlank()) {
            Toast.makeText(context, "Please enter or verify the Consignee Name", Toast.LENGTH_SHORT).show()
            return
        }

        scope.launch {
            isSubmitting = true
            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
            val parsedWeight = weightKg.toDoubleOrNull() ?: 1.0
            val parsedCbm = cbm.toDoubleOrNull() ?: 0.02
            val parsedPcs = pieces.toIntOrNull() ?: 1
            val parsedCost = costKes.toDoubleOrNull() ?: (if (freightMode.contains("Air", ignoreCase = true)) (parsedWeight * 1100.0).coerceAtLeast(1500.0) else (parsedCbm * 45000.0).coerceAtLeast(1500.0))

            val pkg = CargoPackage(
                id = UUID.randomUUID().toString(),
                tracking_number = trackingNumber.trim().uppercase(),
                consignee = consigneeName.trim(),
                phone = phone.trim().ifBlank { "+254 700 000 000" },
                origin = originHub,
                dest = destinationCity,
                descriptionField = description.ifBlank { "General Cargo" },
                cargo_category = cargoCategory,
                pcs = parsedPcs,
                weight = parsedWeight,
                volume_cbm = parsedCbm,
                cost = parsedCost,
                status = "registered",
                registered_at = now,
                sales_rep = session.name,
                mode = freightMode
            )

            val saveResult = repository.createCargoPackage(pkg)
            registeredSuccessPackage = pkg
            isSubmitting = false

            if (saveResult.isSuccess) {
                Toast.makeText(context, "Package ${pkg.trackingNumber} registered successfully!", Toast.LENGTH_LONG).show()
            } else {
                val rawErr = saveResult.exceptionOrNull()?.message ?: "Cached offline"
                val friendly = ErrorFormatter.formatMessage(rawErr, "Saved to local cargo database")
                Toast.makeText(context, friendly, Toast.LENGTH_LONG).show()
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            showCameraScanner = true
        } else {
            Toast.makeText(context, "Camera permission needed to scan package stickers", Toast.LENGTH_SHORT).show()
        }
    }

    val openCamera = {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            showCameraScanner = true
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    // Gallery Photo Picker Launcher
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedImageUri = uri
            ocrErrorMessage = null
            scope.launch {
                isOcrProcessing = true
                val res = PackageStickerOcrEngine.processImage(context, uri)
                isOcrProcessing = false
                onStickerExtracted(res)
            }
        }
    }

    // Viewfinder laser scan animation
    val infiniteTransition = rememberInfiniteTransition(label = "laser")
    val laserProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "laser_y"
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Register Package",
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text(
                            text = if (mode == RegisterMode.ADVANCED_OCR) "Sticker OCR & Edit Flow" else "Manual Cargo Registration",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexOrange
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            Icons.AutoMirrored.Default.ArrowBack,
                            contentDescription = "Back",
                            tint = DexTextPrimary
                        )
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
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Mode Switcher Tabs (Advanced OCR vs Manual)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                shape = RoundedCornerShape(20.dp),
                color = DexNavySurface
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp)
                ) {
                    // Advanced OCR Tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (mode == RegisterMode.ADVANCED_OCR) DexOrange else Color.Transparent)
                            .clickable { mode = RegisterMode.ADVANCED_OCR }
                            .padding(vertical = 10.dp)
                            .testTag("tab_ocr_mode"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.DocumentScanner,
                                contentDescription = null,
                                tint = if (mode == RegisterMode.ADVANCED_OCR) DexNavyBackground else DexTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Camera OCR",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (mode == RegisterMode.ADVANCED_OCR) DexNavyBackground else DexTextSecondary
                                )
                            )
                        }
                    }

                    // Manual Form Tab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (mode == RegisterMode.MANUAL_FORM) DexOrange else Color.Transparent)
                            .clickable { mode = RegisterMode.MANUAL_FORM }
                            .padding(vertical = 10.dp)
                            .testTag("tab_manual_mode"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.EditNote,
                                contentDescription = null,
                                tint = if (mode == RegisterMode.MANUAL_FORM) DexNavyBackground else DexTextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Manual Entry",
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    color = if (mode == RegisterMode.MANUAL_FORM) DexNavyBackground else DexTextSecondary
                                )
                            )
                        }
                    }
                }
            }

            // Scrollable Content
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Success Confirmation Banner if recently registered
                registeredSuccessPackage?.let { regPkg ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF063726)),
                        border = BorderStroke(1.5.dp, DexSuccess),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("registration_success_card")
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DexSuccess, modifier = Modifier.size(24.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Package Registered!",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = Color(0xFF6EE7B7)
                                    )
                                }
                                Surface(
                                    color = DexSuccess.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = "LIVE SYNCED",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = DexSuccess,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Tracking #: ${regPkg.trackingNumber}",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White
                            )
                            Text(
                                text = "Consignee: ${regPkg.consignee} • ${regPkg.phone ?: "Phone linked"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFD1FAE5)
                            )
                            Text(
                                text = "${regPkg.origin ?: "HKG"} ➔ ${regPkg.effectiveDestination} | ${regPkg.weight ?: 1.0} KG | KES ${"%,.0f".format(regPkg.cost ?: 0.0)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexCyan
                            )

                            Spacer(Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = { resetForm() },
                                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Register Another Package", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                if (mode == RegisterMode.ADVANCED_OCR) {
                    // CAMERA VIEW & CAPTURE SECTION
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, DexNavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Viewfinder box
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(200.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color(0xFF0C141F))
                                    .border(1.dp, DexNavyBorder, RoundedCornerShape(14.dp))
                                    .clickable { openCamera() },
                                contentAlignment = Alignment.Center
                            ) {
                                if (selectedImageUri != null) {
                                    AsyncImage(
                                        model = selectedImageUri,
                                        contentDescription = "Scanned sticker",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    // Scanner Laser & Framing Guide
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val bracketSize = 28.dp.toPx()
                                        val stroke = 3.dp.toPx()
                                        val paddingPx = 18.dp.toPx()
                                        val orangeColor = Color(0xFFF97316)

                                        // Top Left
                                        drawLine(orangeColor, Offset(paddingPx, paddingPx), Offset(paddingPx + bracketSize, paddingPx), stroke)
                                        drawLine(orangeColor, Offset(paddingPx, paddingPx), Offset(paddingPx, paddingPx + bracketSize), stroke)

                                        // Top Right
                                        drawLine(orangeColor, Offset(size.width - paddingPx, paddingPx), Offset(size.width - paddingPx - bracketSize, paddingPx), stroke)
                                        drawLine(orangeColor, Offset(size.width - paddingPx, paddingPx), Offset(size.width - paddingPx, paddingPx + bracketSize), stroke)

                                        // Bottom Left
                                        drawLine(orangeColor, Offset(paddingPx, size.height - paddingPx), Offset(paddingPx + bracketSize, size.height - paddingPx), stroke)
                                        drawLine(orangeColor, Offset(paddingPx, size.height - paddingPx), Offset(paddingPx, size.height - paddingPx - bracketSize), stroke)

                                        // Bottom Right
                                        drawLine(orangeColor, Offset(size.width - paddingPx, size.height - paddingPx), Offset(size.width - paddingPx - bracketSize, size.height - paddingPx), stroke)
                                        drawLine(orangeColor, Offset(size.width - paddingPx, size.height - paddingPx), Offset(size.width - paddingPx, size.height - paddingPx - bracketSize), stroke)

                                        // Laser line animation
                                        val laserY = paddingPx + (size.height - paddingPx * 2) * laserProgress
                                        drawLine(
                                            color = orangeColor,
                                            start = Offset(paddingPx + 6.dp.toPx(), laserY),
                                            end = Offset(size.width - paddingPx - 6.dp.toPx(), laserY),
                                            strokeWidth = 2.5f
                                        )
                                    }

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(16.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.PhotoCamera,
                                            contentDescription = null,
                                            tint = DexOrange,
                                            modifier = Modifier.size(42.dp)
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            text = "Take Picture of Package Sticker",
                                            color = DexTextPrimary,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            textAlign = TextAlign.Center
                                        )
                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = "Extracts tracking #, consignee, phone, weight & route",
                                            color = DexTextMuted,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontSize = 11.sp,
                                            textAlign = TextAlign.Center
                                        )
                                    }
                                }

                                // OCR Loading Overlay
                                if (isOcrProcessing) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(Color(0xEE000000)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            CircularProgressIndicator(color = DexOrange, strokeWidth = 3.dp)
                                            Spacer(Modifier.height(10.dp))
                                            Text(
                                                text = "Reading sticker text...",
                                                color = Color.White,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                            )
                                            Text(
                                                text = "Extracting tracking #, customer, weight & route",
                                                color = DexTextMuted,
                                                fontSize = 12.sp
                                            )
                                        }
                                    }
                                }
                            }

                            // Capture Buttons (Take Picture & Gallery only)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { openCamera() },
                                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .height(48.dp)
                                        .testTag("open_camera_button"),
                                    enabled = !isOcrProcessing && !isSubmitting
                                ) {
                                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = if (selectedImageUri != null) "Scan Again" else "Open Camera",
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                OutlinedButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    enabled = !isOcrProcessing && !isSubmitting,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.6f)),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("open_gallery_button")
                                ) {
                                    Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Gallery", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }

                    // Honest OCR Error / Unmatched Notice
                    ocrErrorMessage?.let { errMsg ->
                        Surface(
                            color = DexError.copy(alpha = 0.12f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, DexError.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Default.WarningAmber, contentDescription = null, tint = DexError, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = errMsg,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DexTextPrimary
                                    )
                                }
                                if (!ocrResult?.rawText.isNullOrBlank()) {
                                    TextButton(
                                        onClick = { showRawText = !showRawText },
                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                                    ) {
                                        Text(
                                            text = if (showRawText) "Hide detected text" else "View detected text",
                                            color = DexOrangeLight,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    if (showRawText) {
                                        Text(
                                            text = ocrResult?.rawText.orEmpty(),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DexTextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Status banner if OCR extracted
                    if (hasExtractedDetails) {
                        Surface(
                            color = Color(0xFF1E293B),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.6f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, tint = DexOrange, modifier = Modifier.size(20.dp))
                                        Column {
                                            Text(
                                                text = "Details Extracted & Ready to Edit",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = DexOrange
                                            )
                                            Text(
                                                text = "Review and edit any field below before registering.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = DexTextSecondary
                                            )
                                        }
                                    }
                                    if (!ocrResult?.rawText.isNullOrBlank()) {
                                        TextButton(
                                            onClick = { showRawText = !showRawText },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                        ) {
                                            Text(
                                                text = if (showRawText) "Hide" else "Raw",
                                                color = DexCyan,
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }
                                if (showRawText && !ocrResult?.rawText.isNullOrBlank()) {
                                    Text(
                                        text = ocrResult?.rawText.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = DexTextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                // EDITABLE PACKAGE DETAILS FORM (Used by both OCR review and Manual entry)
                Card(
                    colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (mode == RegisterMode.ADVANCED_OCR) "Package Details (Editable)" else "Package Details",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexOrange
                            )
                            if (hasExtractedDetails && mode == RegisterMode.ADVANCED_OCR) {
                                Surface(
                                    color = DexOrange.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = if (ocrResult?.isGeminiPowered == true) "AI VISION EXTRACTED" else "OCR EXTRACTED",
                                        color = DexOrange,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }

                        // Tracking Number / Barcode
                        OutlinedTextField(
                            value = trackingNumber,
                            onValueChange = { trackingNumber = it },
                            label = { Text("Tracking Number / Barcode *", color = DexOrange) },
                            placeholder = { Text("e.g. 1260707534987") },
                            trailingIcon = {
                                if (mode == RegisterMode.MANUAL_FORM && trackingNumber.isBlank()) {
                                    TextButton(onClick = {
                                        trackingNumber = "DEX-KE-" + (100000 + (Math.random() * 900000).toInt())
                                    }) {
                                        Text("Generate", color = DexOrange, fontSize = 11.sp)
                                    }
                                }
                            },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = DexNavyInput,
                                unfocusedContainerColor = DexNavyInput
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("package_tracking_input")
                        )

                        // Consignee & Phone
                        OutlinedTextField(
                            value = consigneeName,
                            onValueChange = { consigneeName = it },
                            label = { Text("Consignee / Customer Name *", color = DexTextPrimary) },
                            placeholder = { Text("e.g. Beatrice-Pheobe Wangui") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = DexNavyInput,
                                unfocusedContainerColor = DexNavyInput
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("package_consignee_input")
                        )

                        OutlinedTextField(
                            value = phone,
                            onValueChange = { phone = it },
                            label = { Text("Phone Number", color = DexTextPrimary) },
                            placeholder = { Text("+254 712 345 678") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = DexNavyInput,
                                unfocusedContainerColor = DexNavyInput
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("package_phone_input")
                        )

                        // Freight Mode Chips
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("Air Freight", "Sea Freight").forEach { m ->
                                FilterChip(
                                    selected = freightMode == m,
                                    onClick = {
                                        freightMode = m
                                        cargoCategory = if (m.contains("Sea")) "sea" else "general"
                                        // Auto re-estimate cost if empty or default
                                        val w = weightKg.toDoubleOrNull() ?: 1.0
                                        val v = cbm.toDoubleOrNull() ?: 0.02
                                        if (m.contains("Air")) {
                                            costKes = (w * 1100.0).coerceAtLeast(1500.0).toInt().toString()
                                        } else {
                                            costKes = (v * 45000.0).coerceAtLeast(1500.0).toInt().toString()
                                        }
                                    },
                                    label = { Text(m) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = DexOrange,
                                        selectedLabelColor = DexNavyBackground,
                                        containerColor = DexNavyInput,
                                        labelColor = DexTextSecondary
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        // Weight & Volume
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = weightKg,
                                onValueChange = {
                                    weightKg = it
                                    val w = it.toDoubleOrNull() ?: 0.0
                                    if (freightMode.contains("Air", ignoreCase = true) && w > 0) {
                                        costKes = (w * 1100.0).coerceAtLeast(1500.0).toInt().toString()
                                    }
                                },
                                label = { Text("Weight (KG)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DexOrange,
                                    unfocusedBorderColor = DexNavyBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = DexNavyInput,
                                    unfocusedContainerColor = DexNavyInput
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("package_weight_input")
                            )

                            OutlinedTextField(
                                value = cbm,
                                onValueChange = {
                                    cbm = it
                                    val v = it.toDoubleOrNull() ?: 0.0
                                    if (freightMode.contains("Sea", ignoreCase = true) && v > 0) {
                                        costKes = (v * 45000.0).coerceAtLeast(1500.0).toInt().toString()
                                    }
                                },
                                label = { Text("Volume (CBM)") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DexOrange,
                                    unfocusedBorderColor = DexNavyBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = DexNavyInput,
                                    unfocusedContainerColor = DexNavyInput
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("package_cbm_input")
                            )
                        }

                        // Pieces & Total Cost (editable)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = pieces,
                                onValueChange = { pieces = it },
                                label = { Text("Pieces / Cartons") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DexOrange,
                                    unfocusedBorderColor = DexNavyBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = DexNavyInput,
                                    unfocusedContainerColor = DexNavyInput
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(0.8f)
                            )

                            OutlinedTextField(
                                value = costKes,
                                onValueChange = { costKes = it },
                                label = { Text("Total Cost (KES) *", color = DexSuccess) },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DexSuccess,
                                    unfocusedBorderColor = DexNavyBorder,
                                    focusedTextColor = DexSuccess,
                                    unfocusedTextColor = DexSuccess,
                                    focusedContainerColor = DexNavyInput,
                                    unfocusedContainerColor = DexNavyInput
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1.2f)
                                    .testTag("package_cost_input")
                            )
                        }

                        // Origin & Destination
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = originHub,
                                onValueChange = { originHub = it },
                                label = { Text("Origin") },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DexOrange,
                                    unfocusedBorderColor = DexNavyBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = DexNavyInput,
                                    unfocusedContainerColor = DexNavyInput
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            )

                            OutlinedTextField(
                                value = destinationCity,
                                onValueChange = { destinationCity = it },
                                label = { Text("Destination") },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DexOrange,
                                    unfocusedBorderColor = DexNavyBorder,
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedContainerColor = DexNavyInput,
                                    unfocusedContainerColor = DexNavyInput
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        // Description of Goods
                        OutlinedTextField(
                            value = description,
                            onValueChange = { description = it },
                            label = { Text("Cargo Description / Contents") },
                            placeholder = { Text("e.g. Phone Accessories & Gadgets") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = DexOrange,
                                unfocusedBorderColor = DexNavyBorder,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedContainerColor = DexNavyInput,
                                unfocusedContainerColor = DexNavyInput
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(Modifier.height(4.dp))

                        // SUBMIT REGISTER BUTTON
                        Button(
                            onClick = { submitPackageRegistration() },
                            enabled = !isSubmitting && trackingNumber.isNotBlank() && consigneeName.isNotBlank(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DexOrange,
                                contentColor = DexNavyBackground
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("register_package_button")
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(
                                    color = DexNavyBackground,
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Registering Package...", fontWeight = FontWeight.Bold)
                            } else {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DexNavyBackground)
                                Spacer(Modifier.width(8.dp))
                                val costDisplay = costKes.toDoubleOrNull()?.let { " (KES ${"%,.0f".format(it)})" } ?: ""
                                Text(
                                    text = "Register Package$costDisplay",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCameraScanner) {
        CameraXScannerDialog(
            onImageCaptured = { uri ->
                showCameraScanner = false
                selectedImageUri = uri
                ocrErrorMessage = null
                scope.launch {
                    isOcrProcessing = true
                    val res = PackageStickerOcrEngine.processImage(context, uri)
                    isOcrProcessing = false
                    onStickerExtracted(res)
                }
            },
            onOpenGallery = {
                photoPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            },
            onDismiss = { showCameraScanner = false }
        )
    }
}

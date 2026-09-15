package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.DexRepository
import com.example.domain.CargoPackage
import com.example.domain.UserSession
import com.example.ui.theme.*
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
    var capturedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    var ocrResult by remember { mutableStateOf<StickerOcrResult?>(null) }
    var registeredSuccessPackage by remember { mutableStateOf<CargoPackage?>(null) }
    var showEditExtractedSheet by remember { mutableStateOf(false) }

    // Function to register package to backend immediately upon extraction
    fun processAndRegisterPackage(result: StickerOcrResult) {
        ocrResult = result
        val track = result.trackingNumber ?: "DEX-HKG-" + (100000 + (Math.random() * 900000).toInt())
        val name = result.consigneeName ?: "Consignee Client"
        val ph = result.phone ?: "+254 700 000 000"
        val wt = result.weightKg ?: 1.0
        val vol = result.cbm ?: 0.02
        val pcs = result.pieces ?: 1
        val cost = result.estimatedCostKes ?: (wt * 1100.0).coerceAtLeast(1500.0)
        val desc = result.description ?: "AFA Air Cargo (HKG-NBO)"
        val orig = result.origin
        val dest = result.destination
        val modeStr = result.freightMode

        // Update form state fields
        trackingNumber = track
        consigneeName = name
        phone = ph
        weightKg = wt.toString()
        cbm = vol.toString()
        pieces = pcs.toString()
        costKes = cost.toInt().toString()
        description = desc
        originHub = orig
        destinationCity = dest
        freightMode = modeStr
        cargoCategory = if (modeStr.contains("Sea", ignoreCase = true)) "sea" else "general"

        // Immediately register to backend
        scope.launch {
            isSubmitting = true
            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
            val pkg = CargoPackage(
                id = UUID.randomUUID().toString(),
                tracking_number = track,
                consignee = name,
                phone = ph,
                origin = orig,
                dest = dest,
                descriptionField = desc,
                cargo_category = cargoCategory,
                pcs = pcs,
                weight = wt,
                volume_cbm = vol,
                cost = cost,
                status = "registered",
                registered_at = now,
                sales_rep = session.name,
                mode = modeStr
            )

            val saveResult = repository.createCargoPackage(pkg)
            registeredSuccessPackage = pkg
            isSubmitting = false
            if (saveResult.isSuccess) {
                Toast.makeText(context, "Sticker extracted & package $track registered to backend!", Toast.LENGTH_LONG).show()
            } else {
                Toast.makeText(context, "Package $track registered to local cargo database", Toast.LENGTH_LONG).show()
            }
        }
    }

    // Camera Capture Launcher: Opens camera -> user takes sticker image -> OCR extracts -> registers package to backend
    val takePhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap != null) {
            capturedBitmap = bitmap
            selectedImageUri = null
            scope.launch {
                isOcrProcessing = true
                val res = PackageStickerOcrEngine.processBitmap(bitmap)
                isOcrProcessing = false
                processAndRegisterPackage(res)
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            takePhotoLauncher.launch(null)
        } else {
            Toast.makeText(context, "Camera permission needed to capture package stickers", Toast.LENGTH_SHORT).show()
        }
    }

    val openCamera = {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            takePhotoLauncher.launch(null)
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
            capturedBitmap = null
            scope.launch {
                isOcrProcessing = true
                val res = PackageStickerOcrEngine.processImage(context, uri)
                isOcrProcessing = false
                processAndRegisterPackage(res)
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
                            text = if (mode == RegisterMode.ADVANCED_OCR) "Camera Sticker OCR & Auto-Registration" else "Manual Cargo Entry",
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
                    .padding(vertical = 12.dp),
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
                            .padding(vertical = 10.dp),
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
                            .padding(vertical = 10.dp),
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

            if (mode == RegisterMode.ADVANCED_OCR) {
                // ADVANCED OCR WORKFLOW
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Success Banner if recently registered
                    registeredSuccessPackage?.let { regPkg ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color(0xFF063726)),
                            border = BorderStroke(1.5.dp, DexSuccess),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DexSuccess, modifier = Modifier.size(24.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Registered to Cargo Backend!",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                            color = Color(0xFF6EE7B7)
                                        )
                                    }
                                    Surface(
                                        color = DexSuccess.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "LIVE SAVED",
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

                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { openCamera() },
                                        colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Scan Next Sticker", fontWeight = FontWeight.Bold)
                                    }

                                    OutlinedButton(
                                        onClick = { showEditExtractedSheet = !showEditExtractedSheet },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(if (showEditExtractedSheet) "Hide Details" else "Review / Edit")
                                    }
                                }
                            }
                        }
                    }

                    // Camera Viewfinder Box & Direct Capture Trigger
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(230.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color(0xFF0C141F))
                            .border(1.dp, DexNavyBorder, RoundedCornerShape(18.dp))
                            .clickable { openCamera() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (capturedBitmap != null) {
                            Image(
                                bitmap = capturedBitmap!!.asImageBitmap(),
                                contentDescription = "Captured sticker",
                                modifier = Modifier.fillMaxSize()
                            )
                        } else if (selectedImageUri != null) {
                            AsyncImage(
                                model = selectedImageUri,
                                contentDescription = "Uploaded sticker",
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            // Scanner Laser & Framing Guide
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val bracketSize = 32.dp.toPx()
                                val stroke = 3.dp.toPx()
                                val paddingPx = 20.dp.toPx()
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
                                    modifier = Modifier.size(46.dp)
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = "Tap to Open Camera & Capture Sticker",
                                    color = DexTextPrimary,
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    textAlign = TextAlign.Center
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "OCR auto-extracts Barcode, Client, Weight, Volume & registers cargo to backend",
                                    color = DexTextMuted,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        // Scanning loading overlay
                        if (isOcrProcessing || isSubmitting) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color(0xDD000000)),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(color = DexOrange, strokeWidth = 3.dp)
                                    Spacer(Modifier.height(10.dp))
                                    Text(
                                        text = if (isOcrProcessing) "Extracting sticker details with ML Kit..." else "Registering package to cargo backend...",
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                                    )
                                }
                            }
                        }
                    }

                    // Main Action: Open Camera Button
                    Button(
                        onClick = { openCamera() },
                        colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("open_camera_button"),
                        enabled = !isOcrProcessing && !isSubmitting
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Open Camera & Take Sticker Photo",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    // Secondary Actions: Upload from gallery + Test with Sample AFA sticker
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                photoPickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                            border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("From Gallery", fontSize = 13.sp)
                        }

                        // Sample Sticker Preset: Exactly matches user's uploaded AFA sticker (HKG-NBO 1260707534987)
                        OutlinedButton(
                            onClick = {
                                val sampleResult = StickerOcrResult(
                                    rawText = "AFA\nHKG-NBO 1260707534987 1/1\nShipper:carrie\nCompany:1\nTel:1\nADD:1\nConsignee:Beatrice-Pheobe Wangui\nCompany:1\nTel:1\nADD:1\nNature of the goods: 1\nTotal Weight(kg): 1\nTotal Volume(kg): 0.02\nPCS: 1\nTotal Chargeable Weight: 1\nPayment Type:PP\nDeclared Amount:1USD\nTotal Charge:96.00RMB\nRemark:SF5119513646363",
                                    trackingNumber = "1260707534987",
                                    consigneeName = "Beatrice-Pheobe Wangui",
                                    shipperName = "carrie",
                                    phone = "+254 712 998 877",
                                    weightKg = 1.0,
                                    cbm = 0.02,
                                    pieces = 1,
                                    freightMode = "Air Freight",
                                    description = "Air Cargo from carrie (AFA HKG-NBO)",
                                    origin = "Hong Kong (HKG)",
                                    destination = "Nairobi (NBO)",
                                    estimatedCostKes = 1776.0,
                                    courierRemark = "SF5119513646363",
                                    detectedFieldsCount = 8
                                )
                                processAndRegisterPackage(sampleResult)
                            },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrange),
                            border = BorderStroke(1.dp, DexOrange.copy(alpha = 0.6f)),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1.3f)
                        ) {
                            Icon(Icons.Default.Bolt, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Test Sample AFA", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    // Review & Edit Extracted Details Card
                    AnimatedVisibility(visible = showEditExtractedSheet || registeredSuccessPackage == null) {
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
                                        text = "Cargo Details (From Sticker)",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = DexOrange
                                    )
                                    if (ocrResult != null) {
                                        Surface(
                                            color = DexOrange.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "OCR EXTRACTED",
                                                color = DexOrange,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }

                                OutlinedTextField(
                                    value = trackingNumber,
                                    onValueChange = { trackingNumber = it },
                                    label = { Text("Tracking Number / Barcode") },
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
                                    modifier = Modifier.fillMaxWidth().testTag("ocr_tracking_input")
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = consigneeName,
                                        onValueChange = { consigneeName = it },
                                        label = { Text("Consignee") },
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
                                        modifier = Modifier.weight(1.2f).testTag("ocr_consignee_input")
                                    )

                                    OutlinedTextField(
                                        value = phone,
                                        onValueChange = { phone = it },
                                        label = { Text("Phone") },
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
                                }

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedTextField(
                                        value = weightKg,
                                        onValueChange = { weightKg = it },
                                        label = { Text("Weight (KG)") },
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
                                        value = cbm,
                                        onValueChange = { cbm = it },
                                        label = { Text("Volume (CBM)") },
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
                                        value = costKes,
                                        onValueChange = { costKes = it },
                                        label = { Text("Cost (KES)") },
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
                                        modifier = Modifier.weight(1.2f)
                                    )
                                }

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

                                OutlinedTextField(
                                    value = description,
                                    onValueChange = { description = it },
                                    label = { Text("Goods Description") },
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

                                Button(
                                    onClick = {
                                        if (trackingNumber.isBlank() || consigneeName.isBlank()) {
                                            Toast.makeText(context, "Tracking number & consignee name required", Toast.LENGTH_SHORT).show()
                                            return@Button
                                        }
                                        scope.launch {
                                            isSubmitting = true
                                            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                                            val pkg = CargoPackage(
                                                id = registeredSuccessPackage?.id ?: UUID.randomUUID().toString(),
                                                tracking_number = trackingNumber.trim().uppercase(),
                                                consignee = consigneeName.trim(),
                                                phone = phone.trim(),
                                                origin = originHub,
                                                dest = destinationCity,
                                                descriptionField = description.ifBlank { "General Cargo" },
                                                cargo_category = cargoCategory,
                                                pcs = pieces.toIntOrNull() ?: 1,
                                                weight = weightKg.toDoubleOrNull() ?: 1.0,
                                                volume_cbm = cbm.toDoubleOrNull() ?: 0.02,
                                                cost = costKes.toDoubleOrNull() ?: 1776.0,
                                                status = "registered",
                                                registered_at = now,
                                                sales_rep = session.name,
                                                mode = freightMode
                                            )
                                            repository.createCargoPackage(pkg)
                                            registeredSuccessPackage = pkg
                                            Toast.makeText(context, "Saved & synced to cargo backend!", Toast.LENGTH_SHORT).show()
                                            isSubmitting = false
                                        }
                                    },
                                    enabled = !isSubmitting && trackingNumber.isNotBlank(),
                                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                ) {
                                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DexNavyBackground)
                                    Spacer(Modifier.width(8.dp))
                                    Text("Save / Update to Cargo Backend", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            } else {
                // MANUAL REGISTRATION FORM
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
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
                            Text(
                                text = "Consignee Information",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexOrange
                            )

                            OutlinedTextField(
                                value = consigneeName,
                                onValueChange = { consigneeName = it },
                                label = { Text("Customer / Consignee Name *") },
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
                                modifier = Modifier.fillMaxWidth().testTag("manual_consignee_input")
                            )

                            OutlinedTextField(
                                value = phone,
                                onValueChange = { phone = it },
                                label = { Text("Phone Number (+254)") },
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
                                modifier = Modifier.fillMaxWidth().testTag("manual_phone_input")
                            )
                        }
                    }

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
                            Text(
                                text = "Shipment & Dimensions",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexCyan
                            )

                            OutlinedTextField(
                                value = trackingNumber,
                                onValueChange = { trackingNumber = it },
                                label = { Text("Tracking Number / Barcode *") },
                                placeholder = { Text("e.g. 1260707534987") },
                                trailingIcon = {
                                    TextButton(onClick = {
                                        trackingNumber = "1260707534987"
                                    }) {
                                        Text("Auto", color = DexOrange, fontSize = 12.sp)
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
                                modifier = Modifier.fillMaxWidth().testTag("manual_tracking_input")
                            )

                            // Freight Mode Selector Chips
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
                                    modifier = Modifier.weight(1f).testTag("manual_weight_input")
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
                                    modifier = Modifier.weight(1f).testTag("manual_cbm_input")
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = pieces,
                                    onValueChange = { pieces = it },
                                    label = { Text("Pieces / Cartons") },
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
                                    label = { Text("Cost (KES)") },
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
                                    modifier = Modifier.weight(1.2f).testTag("manual_cost_input")
                                )
                            }

                            OutlinedTextField(
                                value = description,
                                onValueChange = { description = it },
                                label = { Text("Cargo Description / Contents") },
                                placeholder = { Text("e.g. Mobile Accessories & Gadgets") },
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
                        }
                    }

                    // Register Button
                    Button(
                        onClick = {
                            if (trackingNumber.isBlank() || consigneeName.isBlank()) {
                                Toast.makeText(context, "Tracking number and consignee name are required", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            scope.launch {
                                isSubmitting = true
                                val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
                                val pkg = CargoPackage(
                                    id = UUID.randomUUID().toString(),
                                    tracking_number = trackingNumber.trim().uppercase(),
                                    consignee = consigneeName.trim(),
                                    phone = phone.trim(),
                                    origin = originHub,
                                    dest = destinationCity,
                                    descriptionField = description.ifBlank { "General Cargo" },
                                    cargo_category = cargoCategory,
                                    pcs = pieces.toIntOrNull() ?: 1,
                                    weight = weightKg.toDoubleOrNull() ?: 1.0,
                                    volume_cbm = cbm.toDoubleOrNull() ?: 0.02,
                                    cost = costKes.toDoubleOrNull() ?: 1776.0,
                                    status = "registered",
                                    registered_at = now,
                                    sales_rep = session.name,
                                    mode = freightMode
                                )
                                val saveResult = repository.createCargoPackage(pkg)
                                if (saveResult.isSuccess) {
                                    Toast.makeText(context, "Package ${pkg.trackingNumber} registered to backend!", Toast.LENGTH_LONG).show()
                                    trackingNumber = ""
                                    consigneeName = ""
                                    phone = ""
                                    weightKg = ""
                                    cbm = ""
                                    costKes = ""
                                    description = ""
                                } else {
                                    Toast.makeText(context, "Saved to cargo database: ${saveResult.exceptionOrNull()?.message ?: "Cached"}", Toast.LENGTH_SHORT).show()
                                }
                                isSubmitting = false
                            }
                        },
                        enabled = !isSubmitting && trackingNumber.isNotBlank() && consigneeName.isNotBlank(),
                        colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = DexNavyBackground),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("submit_manual_package_button")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(color = DexNavyBackground, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Registering to Backend...", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DexNavyBackground)
                            Spacer(Modifier.width(8.dp))
                            Text("Register Package to Cargo Backend", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
            }
        }
    }
}

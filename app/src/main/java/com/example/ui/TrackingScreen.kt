package com.example.ui

import android.content.Intent
import android.net.Uri
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.DexRepository
import com.example.data.InboundWatchPackage
import com.example.domain.TrackingResponse
import com.example.ui.components.AppErrorBanner
import com.example.ui.theme.*
import com.example.util.ErrorFormatter
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackingScreen(
    repository: DexRepository,
    initialTrackingNumber: String = ""
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var trackingNumber by remember { mutableStateOf(initialTrackingNumber) }
    var trackingResult by remember { mutableStateOf<TrackingResponse?>(null) }
    var trackingError by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    // In-app carrier telematics webview state
    var activeWebViewUrl by remember { mutableStateOf<String?>(null) }
    var activeWebViewTitle by remember { mutableStateOf("") }

    // Inbound Watchlist state (pre-arrivals in China)
    var inboundWatchlist by remember { mutableStateOf<List<InboundWatchPackage>>(emptyList()) }
    var showAddToWatchlistDialog by remember { mutableStateOf(false) }
    var watchClientName by remember { mutableStateOf("") }
    var watchNote by remember { mutableStateOf("") }
    var watchCarrier by remember { mutableStateOf("SF Express (顺丰)") }
    var watchDestinationHub by remember { mutableStateOf("Guangzhou Baiyun Hub") }

    fun refreshWatchlist() {
        scope.launch {
            try {
                inboundWatchlist = repository.getInboundWatchlist()
            } catch (_: Throwable) {}
        }
    }

    LaunchedEffect(Unit) {
        refreshWatchlist()
    }

    fun runTrack(num: String) {
        if (num.isBlank()) return
        scope.launch {
            isLoading = true
            trackingError = null
            try {
                trackingResult = repository.track(num.trim())
            } catch (e: Throwable) {
                val err = e.message ?: "Tracking request failed"
                val friendly = ErrorFormatter.format(err, defaultTitle = "Unable to Track Package")
                trackingError = friendly.message
                Toast.makeText(context, friendly.message, Toast.LENGTH_SHORT).show()
            } finally {
                isLoading = false
            }
        }
    }

    LaunchedEffect(initialTrackingNumber) {
        if (initialTrackingNumber.isNotBlank()) {
            trackingNumber = initialTrackingNumber
            runTrack(initialTrackingNumber)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.FlightTakeoff, contentDescription = null, tint = DexOrange, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Inbound China Tracking",
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                color = DexTextPrimary
                            )
                        }
                        Text(
                            text = "中国进港追踪 • Pre-Arrival China Couriers & Transit to Kenya",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexOrange
                        )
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
            // Explanatory Banner clarifying warehouse vs inbound tracking
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavySurfaceVariant.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.3f))
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = DexCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Inbound & Pre-Arrival Tracker",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexCyan
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = "Use this tab to track packages dispatched by Chinese suppliers or clients to our warehouse in China (Guangzhou, Yiwu, Shenzhen) or on flights to Kenya before arrival. Once a package is physically received in Nairobi, it is checked in under the Packages tab.",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextSecondary,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }

            // Search Input Box
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = DexNavySurface),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, DexNavyBorder)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            text = "Track Inbound China Shipment",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text(
                            text = "Enter Chinese courier tracking # (SF Express, Cainiao, ZTO, YTO, EMS) or Air Waybill",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextMuted
                        )

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = trackingNumber,
                                onValueChange = { trackingNumber = it },
                                placeholder = { Text("e.g. SF5119513646363, LP005829104829...", color = DexTextMuted, fontSize = 13.sp) },
                                singleLine = true,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = DexOrange,
                                    unfocusedBorderColor = DexNavyBorder,
                                    focusedTextColor = DexTextPrimary,
                                    unfocusedTextColor = DexTextPrimary,
                                    focusedContainerColor = DexNavyBackground,
                                    unfocusedContainerColor = DexNavyBackground
                                ),
                                shape = RoundedCornerShape(10.dp),
                                trailingIcon = {
                                    if (trackingNumber.isNotEmpty()) {
                                        IconButton(onClick = { trackingNumber = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear", tint = DexTextMuted)
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("tracking_input")
                            )

                            Button(
                                onClick = { runTrack(trackingNumber) },
                                enabled = !isLoading && trackingNumber.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = DexOrange,
                                    contentColor = DexNavyBackground
                                ),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .height(54.dp)
                                    .testTag("track_button")
                            ) {
                                if (isLoading) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), color = DexNavyBackground, strokeWidth = 2.dp)
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = "Track")
                                    Spacer(Modifier.width(4.dp))
                                    Text("Track", fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        // Quick Sample tracker chips
                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Examples:", style = MaterialTheme.typography.labelSmall, color = DexTextMuted)
                            val samples = listOf(
                                "SF5119513646363" to "SF Express (顺丰)",
                                "LP005829104829" to "Cainiao (菜鸟)",
                                "782910482918" to "ZTO (中通)",
                                "1260707534987" to "AFA Flight (HKG-NBO)"
                            )
                            samples.forEach { (demoNum, demoLabel) ->
                                SuggestionChip(
                                    onClick = {
                                        trackingNumber = demoNum
                                        runTrack(demoNum)
                                    },
                                    label = { Text(demoLabel, style = MaterialTheme.typography.labelSmall) },
                                    colors = SuggestionChipDefaults.suggestionChipColors(
                                        containerColor = DexNavySurfaceVariant,
                                        labelColor = DexTextSecondary
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // Tracking Error Banner
            trackingError?.let { err ->
                item {
                    AppErrorBanner(
                        rawErrorMessage = err,
                        defaultTitle = "Unable to Track Package",
                        onDismiss = { trackingError = null },
                        onRetry = { runTrack(trackingNumber) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            // Results View
            val result = trackingResult
            if (result != null) {
                // CASE 1: PACKAGE ALREADY IN KENYA WAREHOUSE INVENTORY
                if (result.alreadyInKenyaSystem) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(2.dp, DexOrange)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = DexSuccess,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Package Already Arrived at Kenya Warehouse",
                                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                        color = DexOrangeLight
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = result.systemNotice
                                        ?: "This package has already completed its transit from China and is registered in our Nairobi warehouse inventory. You do not need to track it — it has already arrived and is ready for payment or collection.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = DexTextPrimary,
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp
                                )

                                Spacer(Modifier.height(12.dp))

                                Surface(
                                    color = DexNavySurface,
                                    shape = RoundedCornerShape(8.dp),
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
                                            Text("Consignee: ${result.consignee ?: "Registered Client"}", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                            Text("Weight: ${result.weightKg ?: 0.0} kg • Mode: ${result.mode ?: "Air"}", color = DexTextMuted, fontSize = 11.sp)
                                        }
                                        Surface(
                                            color = if (result.isPaid) DexSuccess.copy(alpha = 0.2f) else DexWarning.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = if (result.isPaid) "PAID" else "UNPAID",
                                                color = if (result.isPaid) DexSuccess else DexWarning,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 11.sp,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // CASE 2: INBOUND CHINA SHIPMENT (NOT YET IN KENYA WAREHOUSE) - CORE USE CASE
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.5.dp, DexCyan)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.FlightTakeoff, contentDescription = null, tint = DexCyan, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "🇨🇳 Inbound China Shipment",
                                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                                color = DexCyan
                                            )
                                        }
                                        Text(
                                            text = "Not yet in Kenya warehouse • En route to China Hub / Nairobi",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexTextMuted
                                        )
                                    }

                                    Surface(
                                        color = DexCyan.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(8.dp)
                                    ) {
                                        Text(
                                            text = result.latestStatus ?: "IN TRANSIT",
                                            color = DexCyan,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        )
                                    }
                                }

                                Spacer(Modifier.height(10.dp))

                                Text(
                                    text = result.systemNotice ?: "Tracking live whereabouts from Chinese vendor dispatch to our China consolidation warehouse.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DexTextPrimary,
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp
                                )

                                Spacer(Modifier.height(12.dp))

                                // Pin to Inbound Watchlist action button
                                Button(
                                    onClick = {
                                        watchClientName = ""
                                        watchNote = ""
                                        watchCarrier = result.chinaCarrierEn ?: "SF Express"
                                        watchDestinationHub = result.originWarehouse ?: "Guangzhou Baiyun Hub"
                                        showAddToWatchlistDialog = true
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DexOrange,
                                        contentColor = DexNavyBackground
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Pin to Inbound China Watchlist", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // 2. ROUTE & STEPPER OVERVIEW CARD
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, DexNavyBorder)
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            // Tracking Number + Carrier Name
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.QrCode, contentDescription = null, tint = DexOrange, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = result.trackingNumber,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            ),
                                            color = DexOrangeLight
                                        )
                                    }
                                    val carrierEn = result.chinaCarrierEn ?: "China Courier"
                                    val carrierZh = result.chinaCarrierZh?.let { " • $it" }.orEmpty()
                                    Text(
                                        text = "$carrierEn$carrierZh",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = DexCyan
                                    )
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            // Route Banner: China Origin Hub ➔ Kenya Destination
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = DexNavySurface
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "CHINA ORIGIN / HUB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexTextMuted,
                                            fontSize = 9.sp
                                        )
                                        Text(
                                            text = result.originWarehouse ?: "Guangzhou Hub",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White
                                        )
                                    }

                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(
                                            Icons.Default.FlightTakeoff,
                                            contentDescription = null,
                                            tint = DexOrange,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Text(
                                            text = result.flightDetails ?: "Consolidated Cargo",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexOrangeLight,
                                            fontSize = 10.sp
                                        )
                                    }

                                    Column(horizontalAlignment = Alignment.End) {
                                        Text(
                                            text = "KENYA HUB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexTextMuted,
                                            fontSize = 9.sp
                                        )
                                        Text(
                                            text = result.destinationCity ?: "Nairobi (NBO)",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = Color.White
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(14.dp))

                            // 5-STAGE VISUAL INBOUND PROGRESS STEPPER
                            Text(
                                text = "Inbound China ➔ Kenya Progress",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexTextPrimary
                            )
                            Spacer(Modifier.height(8.dp))

                            val steps = listOf(
                                1 to "Dispatched\n(国内揽收)",
                                2 to "Transit\n(国内转运)",
                                3 to "China Hub\n(已到中国仓)",
                                4 to "En Route\n(空运/海运)",
                                5 to "Arrived\n(肯尼亚到货)"
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                steps.forEach { (stepNum, stepLabel) ->
                                    val isCompleted = stepNum <= result.progressStep
                                    val isCurrent = stepNum == result.progressStep

                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    when {
                                                        isCurrent -> DexOrange
                                                        isCompleted -> DexSuccess
                                                        else -> DexNavySurfaceVariant
                                                    }
                                                )
                                                .border(
                                                    width = if (isCurrent) 2.dp else 0.dp,
                                                    color = if (isCurrent) Color.White else Color.Transparent,
                                                    shape = CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (isCompleted && !isCurrent) {
                                                Icon(
                                                    Icons.Default.Check,
                                                    contentDescription = null,
                                                    tint = DexNavyBackground,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            } else {
                                                Text(
                                                    text = "$stepNum",
                                                    color = if (isCurrent) DexNavyBackground else DexTextMuted,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }

                                        Spacer(Modifier.height(4.dp))
                                        Text(
                                            text = stepLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isCurrent) DexOrangeLight else if (isCompleted) DexTextPrimary else DexTextMuted,
                                            fontSize = 9.sp,
                                            textAlign = TextAlign.Center,
                                            lineHeight = 12.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. EXTERNAL CARRIER FALLBACK BUTTONS
                item {
                    val seventeenTrackUrl: String = result.manual_lookup?.get("17track")
                        ?: "https://t.17track.net/en#nums=${result.trackingNumber}"
                    val parcelsAppUrl: String = result.manual_lookup?.get("parcelsapp")
                        ?: "https://parcelsapp.com/en/tracking/${result.trackingNumber}"

                    fun openExternalUrl(url: String) {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                            context.startActivity(intent)
                        } catch (e: Throwable) {
                            Toast.makeText(context, "Could not open browser: ${e.message}", Toast.LENGTH_SHORT).show()
                        }
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DexNavyBorder)
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.OpenInBrowser, contentDescription = null, tint = DexCyan, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Carrier Tracking Fallbacks",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                    color = DexCyan
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Open global telemetry lookups in your external browser or Chrome Custom Tab:",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextMuted,
                                fontSize = 11.sp
                            )
                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // 17TRACK Fallback
                                Button(
                                    onClick = { openExternalUrl(seventeenTrackUrl) },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DexOrange,
                                        contentColor = DexNavyBackground
                                    ),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open 17TRACK", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }

                                // ParcelsApp Fallback
                                OutlinedButton(
                                    onClick = { openExternalUrl(parcelsAppUrl) },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                                    border = BorderStroke(1.dp, DexCyan.copy(alpha = 0.6f)),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.LocalShipping, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open ParcelsApp", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // 4. MILESTONE TIMELINE TITLE
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Milestone Tracking Events",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text(
                            text = "${result.events.size} checkpoints",
                            style = MaterialTheme.typography.bodySmall,
                            color = DexTextMuted
                        )
                    }
                }

                // 5. TIMELINE EVENTS LIST
                if (result.events.isEmpty()) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "No scan events logged yet. Check live carrier telematics via SF Express or 17TRACK above.",
                                    color = DexTextMuted,
                                    textAlign = TextAlign.Center,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }
                } else {
                    items(result.events) { event ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.5.dp, DexNavyBorder.copy(alpha = 0.5f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 4.dp)
                                        .size(12.dp)
                                        .clip(CircleShape)
                                        .background(DexOrange)
                                )

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = event.status,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = DexTextPrimary
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(Icons.Default.LocationOn, contentDescription = null, tint = DexOrangeLight, modifier = Modifier.size(12.dp))
                                        Text(
                                            text = event.location ?: "China Transit Hub",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = DexTextSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        text = "Time: ${event.time ?: "Real-time"} • Source: ${event.source}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DexTextMuted,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 6. INBOUND CHINA WATCHLIST (Pending Warehouse Arrival)
            item {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "📋 Inbound China Watchlist",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = DexTextPrimary
                        )
                        Text(
                            text = "${inboundWatchlist.size} packages pending arrival at Kenya warehouse",
                            style = MaterialTheme.typography.labelSmall,
                            color = DexTextMuted
                        )
                    }

                    OutlinedButton(
                        onClick = {
                            watchClientName = ""
                            watchNote = ""
                            watchCarrier = "SF Express (顺丰)"
                            watchDestinationHub = "Guangzhou Baiyun Hub"
                            showAddToWatchlistDialog = true
                        },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = DexOrange),
                        border = ButtonDefaults.outlinedButtonBorder.copy(
                            brush = androidx.compose.ui.graphics.SolidColor(DexOrange.copy(alpha = 0.7f))
                        ),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("+ Add Pre-Alert", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (inboundWatchlist.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = DexNavyCard),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DexNavyBorder)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.LocalShipping, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(36.dp))
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "No Inbound China Packages Saved",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = DexTextPrimary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "When clients or suppliers send a package to our China warehouse, add the courier tracking number here to monitor it until it arrives in Kenya.",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextSecondary,
                                textAlign = TextAlign.Center,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                }
            } else {
                items(inboundWatchlist, key = { it.trackingNumber }) { item ->
                    Card(
                        modifier = Modifier.fillMaxWidth(),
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
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.QrCode, contentDescription = null, tint = DexOrange, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = item.trackingNumber,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        ),
                                        color = DexOrangeLight
                                    )
                                }

                                Surface(
                                    color = DexCyan.copy(alpha = 0.2f),
                                    shape = RoundedCornerShape(6.dp)
                                ) {
                                    Text(
                                        text = item.statusStage,
                                        color = DexCyan,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                                    )
                                }
                            }

                            Spacer(Modifier.height(6.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${item.carrierName} • ${item.destinationHub}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DexTextMuted
                                )
                            }

                            if (item.clientName.isNotBlank() || item.note.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = listOf(item.clientName.ifBlank { null }, item.note.ifBlank { null })
                                        .filterNotNull()
                                        .joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DexTextPrimary,
                                    fontSize = 12.sp
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Track Now button
                                Button(
                                    onClick = {
                                        trackingNumber = item.trackingNumber
                                        runTrack(item.trackingNumber)
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DexOrange,
                                        contentColor = DexNavyBackground
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Navigation, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Track Live", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }

                                // Advance Stage button
                                OutlinedButton(
                                    onClick = {
                                        val nextStage = when (item.progressStep) {
                                            1 -> "Transit to China Hub" to 2
                                            2 -> "At DEX China Warehouse" to 3
                                            3 -> "En Route to Kenya" to 4
                                            4 -> "Arrived in Kenya (Scan to Register)" to 5
                                            else -> "In Transit" to 2
                                        }
                                        scope.launch {
                                            repository.updateInboundStage(item.trackingNumber, nextStage.first, nextStage.second)
                                            refreshWatchlist()
                                        }
                                    },
                                    modifier = Modifier.weight(1.1f),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = DexCyan),
                                    border = ButtonDefaults.outlinedButtonBorder.copy(
                                        brush = androidx.compose.ui.graphics.SolidColor(DexCyan.copy(alpha = 0.5f))
                                    ),
                                    shape = RoundedCornerShape(8.dp),
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp)
                                ) {
                                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Update Stage", fontSize = 11.sp)
                                }

                                // Remove from watchlist
                                IconButton(
                                    onClick = {
                                        scope.launch {
                                            repository.removeFromInboundWatchlist(item.trackingNumber)
                                            refreshWatchlist()
                                        }
                                    },
                                    modifier = Modifier.size(36.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Remove", tint = DexTextMuted)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Dialog: Add to Inbound Watchlist
    if (showAddToWatchlistDialog) {
        var newTrackNum by remember { mutableStateOf(trackingNumber) }

        AlertDialog(
            onDismissRequest = { showAddToWatchlistDialog = false },
            title = {
                Text(
                    text = "Add to Inbound China Watchlist",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = DexTextPrimary
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Save this package to monitor its transit from the supplier in China to our warehouse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = DexTextMuted
                    )

                    OutlinedTextField(
                        value = newTrackNum,
                        onValueChange = { newTrackNum = it },
                        label = { Text("China Courier Tracking #") },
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
                        value = watchClientName,
                        onValueChange = { watchClientName = it },
                        label = { Text("Client Name / Consignee") },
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
                        value = watchNote,
                        onValueChange = { watchNote = it },
                        label = { Text("Item Note (e.g. 3 cartons shoes from 1688)") },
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
                        value = watchCarrier,
                        onValueChange = { watchCarrier = it },
                        label = { Text("Courier (SF Express, Cainiao, ZTO, etc.)") },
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
                        if (newTrackNum.isNotBlank()) {
                            scope.launch {
                                repository.addToInboundWatchlist(
                                    InboundWatchPackage(
                                        trackingNumber = newTrackNum.trim(),
                                        carrierName = watchCarrier.trim().ifBlank { "SF Express" },
                                        clientName = watchClientName.trim(),
                                        note = watchNote.trim(),
                                        destinationHub = watchDestinationHub,
                                        statusStage = "In Transit to China Hub",
                                        progressStep = 2
                                    )
                                )
                                refreshWatchlist()
                                showAddToWatchlistDialog = false
                                Toast.makeText(context, "Added to Inbound Watchlist", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = DexOrange,
                        contentColor = DexNavyBackground
                    )
                ) {
                    Text("Save to Watchlist", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddToWatchlistDialog = false }) {
                    Text("Cancel", color = DexTextMuted)
                }
            },
            containerColor = DexNavyCard
        )
    }

    // In-App Carrier Telematics Browser Modal (Never leaves the app)
    if (activeWebViewUrl != null) {
        Dialog(
            onDismissRequest = { activeWebViewUrl = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(activeWebViewTitle, style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = Color.White)
                                Text("In-App Telematics • ${activeWebViewUrl?.take(40)}...", style = MaterialTheme.typography.labelSmall, color = DexOrangeLight, maxLines = 1)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = { activeWebViewUrl = null }) {
                                Icon(Icons.Default.Close, contentDescription = "Close", tint = Color.White)
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = DexNavySurface,
                            titleContentColor = Color.White
                        )
                    )
                },
                containerColor = DexNavyBackground
            ) { dialogPadding ->
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            webViewClient = WebViewClient()
                            loadUrl(activeWebViewUrl!!)
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(dialogPadding)
                )
            }
        }
    }
}

package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.CargoPackage
import com.example.domain.UserRole
import com.example.domain.belongsTo
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Overstayed packages — desktop parity (followUp 'overstayed').
 * Live rows only: paid/cleared packages count as released and are excluded,
 * but physical Release stays available from Packages for paid-but-not-
 * collected cargo. Days waiting are measured from registration/import.
 */
@Composable
fun OverstayedScreen(
    packages: List<CargoPackage>,
    employees: List<com.example.domain.Employee>,
    sessionName: String,
    sessionEmail: String,
    sessionEmployeeId: String,
    sessionRole: UserRole,
    canRemind: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember {
        context.getSharedPreferences("dex_prefs", Context.MODE_PRIVATE)
    }
    var minDays by remember { mutableIntStateOf(prefs.getInt("dex_stay_days", 14)) }
    var query by remember { mutableStateOf("") }
    var remindFor by remember { mutableStateOf<CargoPackage?>(null) }

    val scoped = remember(packages, sessionRole, sessionEmployeeId, sessionName, sessionEmail) {
        if (sessionRole == UserRole.SALES_REP) {
            packages.filter { it.belongsTo(sessionEmployeeId, sessionName, sessionEmail) }
        } else {
            packages
        }
    }
    val waiting = remember(scoped, minDays, query) {
        scoped
            .filter { !it.countsAsReleased }
            .filter { it.daysWaiting >= minDays }
            .filter { pkg ->
                val q = query.trim().lowercase()
                q.isEmpty() || pkg.consignee.lowercase().contains(q) ||
                    pkg.tracking_number.lowercase().contains(q) ||
                    (pkg.phone ?: "").lowercase().contains(q)
            }
            .sortedByDescending { it.daysWaiting }
    }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFFF6F8FB))) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Text("‹", fontSize = 28.sp, color = Color(0xFF0F2B46))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("Overstayed packages", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F2B46))
                Text("Cargo still waiting in the warehouse", fontSize = 12.sp, color = Color(0xFF6B7A90))
            }
            Icon(Icons.Default.AccessTime, contentDescription = null, tint = Color(0xFF0E7C86))
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(7, 14, 30).forEach { days ->
                val selected = minDays == days
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (selected) Color(0xFF0F2B46) else Color.White)
                        .border(1.dp, if (selected) Color(0xFF0F2B46) else Color(0xFFD8E2EE), RoundedCornerShape(50))
                        .clickable {
                            minDays = days
                            prefs.edit().putInt("dex_stay_days", days).apply()
                        }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        "$days+ days",
                        color = if (selected) Color.White else Color(0xFF0F2B46),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = { Text("Search client, tracking, phone") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            shape = RoundedCornerShape(14.dp),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                unfocusedContainerColor = Color.White,
                focusedContainerColor = Color.White
            )
        )

        Text(
            "${waiting.size} package${if (waiting.size == 1) "" else "s"} waiting $minDays+ days",
            modifier = Modifier.padding(horizontal = 16.dp),
            fontSize = 13.sp,
            color = Color(0xFF6B7A90)
        )

        if (waiting.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.AccessTime, contentDescription = null, tint = Color(0xFF0E7C86), modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Nothing overstayed", fontWeight = FontWeight.Bold, color = Color(0xFF0F2B46))
                    Text(
                        "No unpaid packages have been waiting $minDays+ days.",
                        fontSize = 13.sp,
                        color = Color(0xFF6B7A90)
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(waiting, key = { it.id }) { pkg ->
                    val owner = employees.firstOrNull { emp ->
                        emp.id == pkg.commission_employee_id ||
                            emp.name.equals(pkg.followOwnerRef, ignoreCase = true) ||
                            emp.email.equals(pkg.followOwnerRef, ignoreCase = true)
                    }?.name ?: pkg.followOwnerRef
                    OverstayedRow(
                        pkg = pkg,
                        ownerName = owner,
                        canRemind = canRemind,
                        onRemind = { remindFor = pkg }
                    )
                }
            }
        }
    }

    remindFor?.let { pkg ->
        RemindDialog(pkg = pkg, onDismiss = { remindFor = null })
    }
}

@Composable
private fun OverstayedRow(pkg: CargoPackage, ownerName: String?, canRemind: Boolean, onRemind: () -> Unit) {
    val dateText = remember(pkg.waitingSince) {
        val ms = com.example.domain.PackageStatusHelper.parseIsoMs(pkg.waitingSince)
        if (ms != null) {
            SimpleDateFormat("dd MMM yyyy", Locale.ENGLISH).format(java.util.Date(ms))
        } else "No date"
    }
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier.size(44.dp).clip(CircleShape).background(Color(0xFFE8F4F5)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.AccessTime, contentDescription = null, tint = Color(0xFF0E7C86))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    pkg.consignee.ifBlank { "Unassigned client" },
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    color = Color(0xFF0F2B46),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(pkg.trackingNumber, fontSize = 12.sp, color = Color(0xFF6B7A90))
                Spacer(Modifier.height(4.dp))
                Text(
                    "Since $dateText · ${pkg.daysWaiting} day${if (pkg.daysWaiting == 1) "" else "s"} here" +
                        (ownerName?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    fontSize = 12.sp,
                    color = Color(0xFF0E7C86),
                    fontWeight = FontWeight.SemiBold
                )
                if (!pkg.phone.isNullOrBlank()) {
                    Text(pkg.phone!!, fontSize = 12.sp, color = Color(0xFF6B7A90))
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                PaymentBadge(pkg.displayStatus)
                if (canRemind) {
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onRemind, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Remind", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun PaymentBadge(label: String) {
    val bg = when (label) {
        "Paid" -> Color(0xFF157347)
        "Part paid" -> Color(0xFFB7791F)
        "Invoice" -> Color(0xFF5B5BD6)
        "Released" -> Color(0xFF0F2B46)
        else -> Color(0xFFC0392B)
    }
    Box(
        modifier = Modifier.clip(RoundedCornerShape(50)).background(bg).padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(label, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun RemindDialog(pkg: CargoPackage, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var lang by remember { mutableStateOf("en") }
    val name = pkg.consignee.ifBlank { "there" }
    val tracking = pkg.trackingNumber
    val message = if (lang == "zh") {
        "您好 $name，您的货物（运单号 $tracking）已到仓 ${pkg.daysWaiting} 天，尚未付款。请尽快付款以便提货。谢谢！"
    } else {
        "Hello $name, your cargo ($tracking) has been waiting ${pkg.daysWaiting} day(s) and is not yet paid. Please complete payment so it can be released. Thank you!"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Remind client") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("en" to "English", "zh" to "中文").forEach { (code, label) ->
                        FilterChip(
                            selected = lang == code,
                            onClick = { lang = code },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(message, fontSize = 14.sp)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(message))
                }) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy")
                }
                val digits = (pkg.phone ?: "").filter { it.isDigit() }
                if (digits.isNotBlank()) {
                    TextButton(onClick = {
                        val phone = if (digits.startsWith("0") && digits.length == 10) "254${digits.drop(1)}" else digits
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$phone?text=${Uri.encode(message)}"))
                        context.startActivity(intent)
                    }) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("WhatsApp")
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

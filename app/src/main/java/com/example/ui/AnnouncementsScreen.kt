package com.example.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.Announcement
import com.example.domain.UserRole
import kotlinx.coroutines.launch

private val ANNOUNCE_TARGETS = listOf(
    "all" to "All employees",
    "sales_rep" to "Sales representatives",
    "sales_manager" to "Sales managers",
    "logistics_manager" to "Logistics managers",
    "admin" to "Administrators"
)

/**
 * Announcements — desktop parity (broadcasts). Sends go to
 * public.broadcast_messages with an explicit BC-<timestamp>-<random> id,
 * the same format the fixed desktop app uses.
 */
@Composable
fun AnnouncementsScreen(
    broadcasts: List<Announcement>,
    role: UserRole,
    canAnnounce: Boolean,
    senderName: String,
    onBack: () -> Unit,
    onSend: (message: String, target: String) -> Unit,
    isSending: Boolean = false,
    sendError: String? = null
) {
    var message by remember { mutableStateOf("") }
    var target by remember { mutableStateOf("all") }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(sendError) {
        sendError?.let { scope.launch { snackbar.showSnackbar(it) } }
    }

    val visible = remember(broadcasts, role) {
        broadcasts.filter { it.target == "all" || it.target == role.roleKey || role == UserRole.ADMIN }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = Color(0xFFF6F8FB)
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Text("‹", fontSize = 28.sp, color = Color(0xFF0F2B46))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Announcements", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F2B46))
                    Text("Company broadcasts", fontSize = 12.sp, color = Color(0xFF6B7A90))
                }
                Icon(Icons.Default.Campaign, contentDescription = null, tint = Color(0xFF0E7C86))
            }

            if (canAnnounce) {
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Send announcement", fontWeight = FontWeight.Bold, color = Color(0xFF0F2B46))
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Write your announcement…") },
                            shape = RoundedCornerShape(12.dp),
                            minLines = 2,
                            maxLines = 4
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ANNOUNCE_TARGETS.take(3).forEach { (value, label) ->
                                FilterChip(
                                    selected = target == value,
                                    onClick = { target = value },
                                    label = { Text(label, fontSize = 11.sp) }
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ANNOUNCE_TARGETS.drop(3).forEach { (value, label) ->
                                FilterChip(
                                    selected = target == value,
                                    onClick = { target = value },
                                    label = { Text(label, fontSize = 11.sp) }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = {
                                val text = message.trim()
                                if (text.isNotEmpty()) {
                                    onSend(text, target)
                                    message = ""
                                }
                            },
                            enabled = message.isNotBlank() && !isSending,
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0F2B46))
                        ) {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (isSending) "Sending…" else "Send announcement")
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }

            if (visible.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.Campaign, contentDescription = null, tint = Color(0xFF0E7C86), modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(10.dp))
                        Text("No announcements yet", fontWeight = FontWeight.Bold, color = Color(0xFF0F2B46))
                        Text("Broadcasts sent to your team will appear here.", fontSize = 13.sp, color = Color(0xFF6B7A90))
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 16.dp)
                ) {
                    items(visible, key = { it.id }) { item ->
                        Card(
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Text(item.message, fontSize = 15.sp, color = Color(0xFF0F2B46))
                                Spacer(Modifier.height(6.dp))
                                val meta = listOfNotNull(
                                    item.sender?.takeIf { it.isNotBlank() },
                                    ANNOUNCE_TARGETS.firstOrNull { it.first == item.target }?.second ?: item.target,
                                    item.createdAt?.take(10)
                                ).joinToString(" · ")
                                Text(meta, fontSize = 12.sp, color = Color(0xFF6B7A90))
                            }
                        }
                    }
                }
            }
        }
    }
}

package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.DexRepository
import com.example.domain.PaymentAllocation
import com.example.domain.PaymentNotification
import com.example.ui.PackageDisplayGroup
import com.example.ui.theme.*

/**
 * Dialog allowing users to directly link a Cargo Package (or Sea Consignment)
 * to an unlinked Payment Notification / Receipt.
 */
@Composable
fun LinkPackageToPaymentDialog(
    group: PackageDisplayGroup,
    repository: DexRepository,
    isSubmitting: Boolean = false,
    onDismiss: () -> Unit,
    onConfirmLink: (notification: PaymentNotification, allocations: List<PaymentAllocation>) -> Unit
) {
    val lead = group.leadPackage
    val realtimeNotifications by repository.paymentNotificationsFlow.collectAsStateWithLifecycle()
    var notifications by remember { mutableStateOf(realtimeNotifications) }
    var isLoading by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedNotifId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(realtimeNotifications) {
        notifications = realtimeNotifications
    }

    LaunchedEffect(Unit) {
        isLoading = true
        try {
            notifications = repository.getPaymentNotifications()
        } finally {
            isLoading = false
        }
    }

    val unlinkedNotifications = remember(notifications) {
        notifications.filter { !it.status.equals("LINKED", ignoreCase = true) }
    }

    val filteredNotifications = remember(unlinkedNotifications, searchQuery) {
        if (searchQuery.isBlank()) {
            unlinkedNotifications
        } else {
            val q = searchQuery.trim().lowercase()
            unlinkedNotifications.filter { notif ->
                listOfNotNull(
                    notif.notification_number,
                    notif.mpesa_receipt,
                    notif.sender_phone,
                    notif.uploaded_by,
                    notif.text_content,
                    notif.note,
                    notif.amount?.toInt()?.toString()
                ).any { it.lowercase().contains(q) }
            }
        }
    }

    val selectedNotif = remember(unlinkedNotifications, selectedNotifId) {
        unlinkedNotifications.find { it.id == selectedNotifId }
    }

    AlertDialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        containerColor = DexNavySurface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(DexOrange.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = null,
                        tint = DexOrange,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Column {
                    Text(
                        text = "Link Package to Payment",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = DexTextPrimary
                    )
                    Text(
                        text = "${lead.trackingNumber} • ${lead.consignee.ifBlank { "Consignee" }}",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexCyan,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Package Summary Pill
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DexNavyBorder),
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
                                text = if (group.isSeaGroup) {
                                    "Sea Group (${group.packagesInGroup.size} packages)"
                                } else {
                                    "Package Amount Due"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = DexTextMuted
                            )
                            Text(
                                text = "KES ${"%,.0f".format(group.totalCost)}",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexOrangeLight
                            )
                        }
                        Surface(
                            color = DexWarning.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "UNPAID",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexWarning,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Search bar for payment notifications
                DexSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search M-Pesa ref, phone, PN #, amount...",
                    inputTestTag = "link_payment_search_input"
                )

                Text(
                    text = "Select a pending payment notification (${filteredNotifications.size})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = DexTextSecondary
                )

                if (isLoading && unlinkedNotifications.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = DexOrange, modifier = Modifier.size(28.dp))
                    }
                } else if (filteredNotifications.isEmpty()) {
                    Surface(
                        color = DexNavyCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DexNavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.ReceiptLong,
                                contentDescription = null,
                                tint = DexTextMuted,
                                modifier = Modifier.size(32.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = if (unlinkedNotifications.isEmpty()) {
                                    "No unlinked payment receipts in queue"
                                } else {
                                    "No payment receipts match \"$searchQuery\""
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = DexTextSecondary
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Upload M-Pesa receipts or SMS notes in the Payments tab to link them here.",
                                style = MaterialTheme.typography.labelSmall,
                                color = DexTextMuted
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 260.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filteredNotifications, key = { it.id }) { notif ->
                            val isSelected = selectedNotifId == notif.id
                            Surface(
                                color = if (isSelected) DexOrange.copy(alpha = 0.14f) else DexNavyCard,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) DexOrange else DexNavyBorder
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { selectedNotifId = notif.id }
                                    .testTag("select_payment_notif_${notif.id}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { selectedNotifId = notif.id },
                                        colors = RadioButtonDefaults.colors(
                                            selectedColor = DexOrange,
                                            unselectedColor = DexTextMuted
                                        )
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = notif.notification_number ?: "PN-${notif.id.take(6)}",
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontFamily = FontFamily.Monospace
                                                ),
                                                color = DexOrangeLight
                                            )
                                            notif.amount?.let { amt ->
                                                Text(
                                                    text = "KES ${"%,.0f".format(amt)}",
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = DexSuccess
                                                )
                                            }
                                        }
                                        if (!notif.mpesa_receipt.isNullOrBlank() || !notif.sender_phone.isNullOrBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = listOfNotNull(
                                                    notif.mpesa_receipt?.let { "Ref: $it" },
                                                    notif.sender_phone
                                                ).joinToString(" • "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = DexCyan,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        if (!notif.text_content.isNullOrBlank()) {
                                            Spacer(Modifier.height(2.dp))
                                            Text(
                                                text = notif.text_content,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = DexTextSecondary,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                fontSize = 11.sp
                                            )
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
            Button(
                onClick = {
                    val notif = selectedNotif ?: return@Button
                    val allocations = group.packagesInGroup.map { pkg ->
                        PaymentAllocation(
                            package_id = pkg.id,
                            amount = pkg.cost
                        )
                    }
                    onConfirmLink(notif, allocations)
                },
                enabled = selectedNotif != null && !isSubmitting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = DexSuccess,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_link_package_payment_button")
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    Spacer(Modifier.width(6.dp))
                    Text("Linking...")
                } else {
                    Icon(Icons.Default.Link, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Link Payment", fontWeight = FontWeight.Bold)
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
        }
    )
}

/**
 * Dialog shown from the PackagesScreen top banner when the user wants to pick
 * an unlinked payment receipt first and then allocate multiple packages to it.
 */
@Composable
fun PickUnlinkedPaymentDialog(
    unlinkedNotifications: List<PaymentNotification>,
    onDismiss: () -> Unit,
    onSelectNotification: (PaymentNotification) -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(unlinkedNotifications, searchQuery) {
        if (searchQuery.isBlank()) {
            unlinkedNotifications
        } else {
            val q = searchQuery.trim().lowercase()
            unlinkedNotifications.filter { notif ->
                listOfNotNull(
                    notif.notification_number,
                    notif.mpesa_receipt,
                    notif.sender_phone,
                    notif.uploaded_by,
                    notif.text_content,
                    notif.amount?.toInt()?.toString()
                ).any { it.lowercase().contains(q) }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = DexNavySurface,
        title = {
            Column {
                Text(
                    text = "Select Payment Receipt to Link",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = DexOrange
                )
                Text(
                    text = "Choose an unlinked payment to assign one or more cargo packages",
                    style = MaterialTheme.typography.labelSmall,
                    color = DexTextSecondary
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DexSearchBar(
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    placeholder = "Search receipt #, M-Pesa ref, phone...",
                    inputTestTag = "pick_payment_search_input"
                )

                if (filtered.isEmpty()) {
                    Surface(
                        color = DexNavyCard,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DexNavyBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(Icons.Default.ReceiptLong, contentDescription = null, tint = DexTextMuted, modifier = Modifier.size(32.dp))
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "No unlinked payment notifications found",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextSecondary
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 280.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(filtered, key = { it.id }) { notif ->
                            Surface(
                                color = DexNavyCard,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, DexNavyBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onSelectNotification(notif) }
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
                                            text = notif.notification_number ?: "PN-${notif.id.take(6)}",
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace
                                            ),
                                            color = DexOrangeLight
                                        )
                                        Text(
                                            text = listOfNotNull(
                                                notif.mpesa_receipt?.let { "Ref: $it" },
                                                notif.sender_phone ?: notif.uploaded_by
                                            ).joinToString(" • ").ifBlank { "Payment Receipt" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexCyan,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (!notif.text_content.isNullOrBlank()) {
                                            Text(
                                                text = notif.text_content,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = DexTextMuted,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Column(horizontalAlignment = Alignment.End) {
                                        notif.amount?.let { amt ->
                                            Text(
                                                text = "KES ${"%,.0f".format(amt)}",
                                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                color = DexSuccess
                                            )
                                        }
                                        Text(
                                            text = "Select →",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = DexOrange
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = DexTextSecondary)
            }
        }
    )
}

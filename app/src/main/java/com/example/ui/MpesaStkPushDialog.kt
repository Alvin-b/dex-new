package com.example.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.DexRepository
import com.example.domain.CargoPackage
import com.example.domain.MpesaPaymentResult
import com.example.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun MpesaStkPushDialog(
    pkg: CargoPackage,
    repository: DexRepository,
    onDismiss: () -> Unit,
    onSuccess: (receipt: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var phoneInput by remember {
        val initialPhone = pkg.phone.orEmpty().trim().replace(" ", "").replace("-", "")
        mutableStateOf(initialPhone.ifBlank { "07" })
    }

    val defaultCost = (pkg.cost ?: 0.0).toInt().coerceAtLeast(1)
    var amountInput by remember { mutableStateOf(defaultCost.toString()) }
    var descriptionInput by remember { mutableStateOf("Air freight") }

    var isProcessing by remember { mutableStateOf(false) }
    var currentStatusText by remember { mutableStateOf<String?>(null) }
    var paymentOutcome by remember { mutableStateOf<MpesaPaymentResult?>(null) }

    AlertDialog(
        onDismissRequest = {
            if (!isProcessing) onDismiss()
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .background(DexSuccess.copy(alpha = 0.2f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Payments,
                        contentDescription = null,
                        tint = DexSuccess,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        "Daraja M-Pesa STK Push",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = DexSuccess
                    )
                    Text(
                        "Instant Mobile Checkout Prompt",
                        style = MaterialTheme.typography.labelSmall,
                        color = DexTextSecondary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Tracking number banner
                Surface(
                    color = DexNavyCard,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                "Cargo Consignee",
                                style = MaterialTheme.typography.labelSmall,
                                color = DexTextMuted
                            )
                            Text(
                                pkg.consignee.ifBlank { "Direct Client" },
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                color = DexTextPrimary
                            )
                        }

                        Surface(
                            color = DexOrange.copy(alpha = 0.15f),
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = pkg.trackingNumber,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = DexOrange,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (paymentOutcome == null) {
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it },
                        label = { Text("M-Pesa Phone Number *") },
                        placeholder = { Text("0712345678 or 254712345678") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        enabled = !isProcessing,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DexSuccess,
                            unfocusedBorderColor = DexNavyBorder,
                            focusedTextColor = DexTextPrimary,
                            unfocusedTextColor = DexTextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mpesa_phone_input")
                    )

                    OutlinedTextField(
                        value = amountInput,
                        onValueChange = { amountInput = it },
                        label = { Text("Amount in KES *") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        enabled = !isProcessing,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DexSuccess,
                            unfocusedBorderColor = DexNavyBorder,
                            focusedTextColor = DexTextPrimary,
                            unfocusedTextColor = DexTextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mpesa_amount_input")
                    )

                    OutlinedTextField(
                        value = descriptionInput,
                        onValueChange = { descriptionInput = it },
                        label = { Text("Payment Description") },
                        singleLine = true,
                        enabled = !isProcessing,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = DexSuccess,
                            unfocusedBorderColor = DexNavyBorder,
                            focusedTextColor = DexTextPrimary,
                            unfocusedTextColor = DexTextPrimary
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("mpesa_desc_input")
                    )
                }

                // Live status display during STK prompt
                if (isProcessing) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DexNavySurfaceVariant),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = DexSuccess,
                                strokeWidth = 2.5.dp
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = currentStatusText ?: "Processing STK push...",
                                style = MaterialTheme.typography.bodySmall,
                                color = DexTextPrimary
                            )
                        }
                    }
                }

                // Outcome display
                paymentOutcome?.let { outcome ->
                    when (outcome) {
                        is MpesaPaymentResult.Success -> {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = DexSuccess.copy(alpha = 0.15f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = DexSuccess)
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            "Payment Confirmed!",
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                            color = DexSuccess
                                        )
                                    }
                                    Text(
                                        "M-Pesa Receipt: ${outcome.receipt}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = DexTextPrimary
                                    )
                                    Text(
                                        "Payment has been allocated to ${pkg.trackingNumber} and verified in Supabase.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DexTextSecondary
                                    )
                                }
                            }
                        }
                        is MpesaPaymentResult.Failed -> {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = DexError.copy(alpha = 0.15f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = DexError)
                                    Spacer(Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            "Payment Unsuccessful",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                            color = DexError
                                        )
                                        Text(
                                            outcome.reason,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = DexTextPrimary
                                        )
                                    }
                                }
                            }
                        }
                        is MpesaPaymentResult.Timeout -> {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = DexWarning.copy(alpha = 0.15f)),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.HourglassEmpty, contentDescription = null, tint = DexWarning)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "Payment verification timed out. If PIN was entered, the payment notification will be automatically allocated once confirmed by Safaricom.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = DexTextPrimary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (paymentOutcome is MpesaPaymentResult.Success) {
                Button(
                    onClick = {
                        val receipt = (paymentOutcome as MpesaPaymentResult.Success).receipt
                        onSuccess(receipt)
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexSuccess, contentColor = Color.White)
                ) {
                    Text("Done")
                }
            } else {
                val amtInt = amountInput.toIntOrNull() ?: 0
                val canSubmit = !isProcessing && phoneInput.isNotBlank() && amtInt > 0

                Button(
                    onClick = {
                        scope.launch {
                            isProcessing = true
                            paymentOutcome = null
                            currentStatusText = "Initiating Daraja STK Push..."

                            val result = repository.payWithMpesa(
                                phone = phoneInput.trim(),
                                amountKes = amtInt,
                                trackingNumber = pkg.trackingNumber,
                                description = descriptionInput.trim().ifBlank { "Air freight" },
                                onProgress = { step ->
                                    currentStatusText = step
                                }
                            )

                            isProcessing = false
                            paymentOutcome = result

                            if (result is MpesaPaymentResult.Success) {
                                Toast.makeText(
                                    context,
                                    "M-Pesa STK received! Receipt: ${result.receipt}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = DexSuccess, contentColor = Color.White),
                    enabled = canSubmit,
                    modifier = Modifier.testTag("send_stk_push_button")
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = Color.White)
                    } else {
                        Text(if (paymentOutcome != null) "Retry STK Push" else "Send STK Prompt")
                    }
                }
            }
        },
        dismissButton = {
            if (!isProcessing) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = DexTextSecondary)
                }
            }
        },
        containerColor = DexNavySurface
    )
}

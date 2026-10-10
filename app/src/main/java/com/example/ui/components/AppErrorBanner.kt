package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.DexNavySurface
import com.example.ui.theme.DexOrange
import com.example.util.ErrorFormatter
import com.example.util.UserFriendlyError

/**
 * Modern, accessible Material 3 Error Banner for displaying errors clearly,
 * replacing raw technical JSON/stack dumps with human-readable titles,
 * helpful descriptions, and actionable controls.
 */
@Composable
fun AppErrorBanner(
    error: UserFriendlyError?,
    modifier: Modifier = Modifier,
    onDismiss: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null
) {
    AnimatedVisibility(
        visible = error != null,
        enter = fadeIn() + slideInVertically { -it / 2 },
        exit = fadeOut() + slideOutVertically { -it / 2 }
    ) {
        if (error == null) return@AnimatedVisibility

        val errorBg = Color(0xFF221216)
        val errorBorder = Color(0xFFEF4444).copy(alpha = 0.45f)
        val iconBg = Color(0xFFEF4444).copy(alpha = 0.16f)
        val iconColor = Color(0xFFF87171)
        val titleColor = Color(0xFFFCA5A5)
        val textColor = Color(0xFFF3F4F6)

        Surface(
            modifier = modifier
                .fillMaxWidth()
                .testTag("app_error_banner"),
            color = errorBg,
            border = BorderStroke(1.dp, errorBorder),
            shape = RoundedCornerShape(14.dp),
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Icon Badge
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(iconBg),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (error.isNetworkRelated) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                        contentDescription = "Error icon",
                        tint = iconColor,
                        modifier = Modifier.size(20.dp)
                    )
                }

                // Error Title & Friendly Message
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = error.title,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        ),
                        color = titleColor
                    )
                    Text(
                        text = error.message,
                        style = MaterialTheme.typography.bodySmall.copy(
                            lineHeight = 18.sp,
                            fontSize = 12.5.sp
                        ),
                        color = textColor
                    )

                    // Optional inline retry button
                    if (onRetry != null) {
                        Spacer(Modifier.height(6.dp))
                        TextButton(
                            onClick = onRetry,
                            colors = ButtonDefaults.textButtonColors(
                                contentColor = Color(0xFF67E8F9)
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("error_retry_button")
                        ) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Try Again", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Optional Dismiss Button
                if (onDismiss != null) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("error_dismiss_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss error",
                            tint = Color(0xFF94A3B8),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Convenient overload accepting a raw error string (automatically parses & formats it).
 */
@Composable
fun AppErrorBanner(
    rawErrorMessage: String?,
    modifier: Modifier = Modifier,
    defaultTitle: String = "Action Failed",
    onDismiss: (() -> Unit)? = null,
    onRetry: (() -> Unit)? = null
) {
    if (rawErrorMessage.isNullOrBlank()) return

    val formatted = ErrorFormatter.format(rawErrorMessage, defaultTitle = defaultTitle)
    AppErrorBanner(
        error = formatted,
        modifier = modifier,
        onDismiss = onDismiss,
        onRetry = onRetry
    )
}

/**
 * Full-screen or centered card error state with Retry action.
 * Ideal for PackageDetails, Manifest, or Staff screens when data loading fails.
 */
@Composable
fun AppErrorState(
    rawErrorMessage: String?,
    modifier: Modifier = Modifier,
    defaultTitle: String = "Unable to Load Data",
    onRetry: () -> Unit
) {
    val error = ErrorFormatter.format(rawErrorMessage, defaultTitle = defaultTitle)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 440.dp)
                .testTag("app_error_state_card"),
            color = DexNavySurface,
            border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.35f)),
            shape = RoundedCornerShape(18.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFEF4444).copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (error.isNetworkRelated) Icons.Default.WifiOff else Icons.Default.ErrorOutline,
                        contentDescription = null,
                        tint = Color(0xFFF87171),
                        modifier = Modifier.size(32.dp)
                    )
                }

                Text(
                    text = error.title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = error.message,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 20.sp),
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center
                )

                Spacer(Modifier.height(4.dp))

                Button(
                    onClick = onRetry,
                    colors = ButtonDefaults.buttonColors(containerColor = DexOrange, contentColor = Color(0xFF09101A)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("app_error_state_retry")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Retry", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

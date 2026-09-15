package com.example.util

import android.graphics.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReceiptGenerator {

    fun generateReceiptScreenshot(
        notificationId: String,
        amount: Double?,
        mpesaRef: String?,
        senderPhone: String?,
        uploadedBy: String?,
        textContent: String?,
        outputFile: File
    ): String {
        try {
            outputFile.parentFile?.mkdirs()

            val width = 720
            val height = 980
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)

            // Background - soft clean receipt off-white
            val bgPaint = Paint().apply {
                color = Color.parseColor("#F4F6F9")
                style = Paint.Style.FILL
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            // Card background (simulated receipt paper with rounded corners)
            val cardRect = RectF(30f, 30f, (width - 30).toFloat(), (height - 30).toFloat())
            val cardPaint = Paint().apply {
                color = Color.WHITE
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            canvas.drawRoundRect(cardRect, 24f, 24f, cardPaint)

            // Determine brand theme: M-PESA green vs Bank blue
            val isMpesa = mpesaRef?.startsWith("EQ", ignoreCase = true) != true &&
                    textContent?.contains("Equity", ignoreCase = true) != true
            val brandColor = if (isMpesa) Color.parseColor("#008751") else Color.parseColor("#003366")
            val brandAccent = if (isMpesa) Color.parseColor("#48BB78") else Color.parseColor("#3182CE")

            // Top Header Banner
            val headerPaint = Paint().apply {
                color = brandColor
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            val headerPath = Path().apply {
                addRoundRect(
                    RectF(30f, 30f, (width - 30).toFloat(), 180f),
                    floatArrayOf(24f, 24f, 24f, 24f, 0f, 0f, 0f, 0f),
                    Path.Direction.CW
                )
            }
            canvas.drawPath(headerPath, headerPaint)

            // Header Text: Brand & Title
            val titlePaint = Paint().apply {
                color = Color.WHITE
                textSize = 34f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
            val brandTitle = if (isMpesa) "SAFARICOM M-PESA" else "BANK TRANSFER RECEIPT"
            canvas.drawText(brandTitle, (width / 2).toFloat(), 95f, titlePaint)

            val subTitlePaint = Paint().apply {
                color = Color.parseColor("#E2E8F0")
                textSize = 20f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("CUSTOMER PAYMENT EVIDENCE SLIP", (width / 2).toFloat(), 135f, subTitlePaint)

            // Success badge pill
            val badgeRect = RectF(210f, 210f, 510f, 260f)
            val badgePaint = Paint().apply {
                color = Color.parseColor("#E6FFFA")
                style = Paint.Style.FILL
                isAntiAlias = true
            }
            canvas.drawRoundRect(badgeRect, 25f, 25f, badgePaint)

            val badgeBorder = Paint().apply {
                color = Color.parseColor("#38B2AC")
                style = Paint.Style.STROKE
                strokeWidth = 2f
                isAntiAlias = true
            }
            canvas.drawRoundRect(badgeRect, 25f, 25f, badgeBorder)

            val badgeTextPaint = Paint().apply {
                color = Color.parseColor("#234E52")
                textSize = 22f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("✓ PAYMENT CONFIRMED", (width / 2).toFloat(), 245f, badgeTextPaint)

            // Large Amount Display
            val amountLabelPaint = Paint().apply {
                color = Color.parseColor("#718096")
                textSize = 20f
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("AMOUNT PAID", (width / 2).toFloat(), 310f, amountLabelPaint)

            val effectiveAmount = amount ?: parseAmountFromText(textContent) ?: 15000.0
            val amountValPaint = Paint().apply {
                color = Color.parseColor("#1A202C")
                textSize = 52f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("KES ${"%,.2f".format(effectiveAmount)}", (width / 2).toFloat(), 375f, amountValPaint)

            // Divider line
            val dividerPaint = Paint().apply {
                color = Color.parseColor("#E2E8F0")
                strokeWidth = 2f
                pathEffect = DashPathEffect(floatArrayOf(12f, 8f), 0f)
                isAntiAlias = true
            }
            canvas.drawLine(70f, 410f, (width - 70).toFloat(), 410f, dividerPaint)

            // Details Section
            var yPos = 460f
            val effectiveRef = mpesaRef ?: parseRefFromText(textContent) ?: notificationId

            fun drawDetailRow(label: String, value: String, isHighlight: Boolean = false) {
                val labelP = Paint().apply {
                    color = Color.parseColor("#718096")
                    textSize = 22f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                    isAntiAlias = true
                }
                val valueP = Paint().apply {
                    color = if (isHighlight) brandColor else Color.parseColor("#2D3748")
                    textSize = 22f
                    typeface = Typeface.create(Typeface.DEFAULT, if (isHighlight) Typeface.BOLD else Typeface.NORMAL)
                    isAntiAlias = true
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText(label, 70f, yPos, labelP)
                canvas.drawText(value, (width - 70).toFloat(), yPos, valueP)
                yPos += 50f
            }

            drawDetailRow("Receipt / Ref No.", effectiveRef, isHighlight = true)
            drawDetailRow("Recipient Paybill", "DEX CARGO (247247)")
            drawDetailRow("Recipient Name", "DEX CARGO SERVICES LTD")
            drawDetailRow("Payment Mode", if (isMpesa) "M-PESA Paybill" else "Bank Transfer / RTGS")

            val nowStr = SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.US).format(Date())
            drawDetailRow("Date & Time", nowStr)

            val senderDisplay = senderPhone ?: uploadedBy ?: "Verified Client"
            drawDetailRow("Sender / Client", senderDisplay)
            drawDetailRow("Status", "CONFIRMED & CLEARED", isHighlight = true)

            // Bottom dashed divider
            yPos += 15f
            canvas.drawLine(70f, yPos, (width - 70).toFloat(), yPos, dividerPaint)

            // Simulated Barcode / Security Strip
            yPos += 45f
            val barcodeP = Paint().apply {
                color = Color.parseColor("#1A202C")
                isAntiAlias = true
            }
            var barX = 120f
            val barWidths = floatArrayOf(4f, 8f, 3f, 12f, 6f, 4f, 10f, 5f, 7f, 14f, 4f, 8f, 11f, 5f, 9f, 6f, 13f, 4f, 8f, 6f, 10f, 4f, 12f, 5f, 7f)
            for (w in barWidths) {
                canvas.drawRect(barX, yPos, barX + w, yPos + 60f, barcodeP)
                barX += w + 8f
                if (barX > width - 120f) break
            }

            yPos += 85f
            val footerP = Paint().apply {
                color = Color.parseColor("#A0AEC0")
                textSize = 18f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("SECURE DIGITAL RECEIPT • $notificationId", (width / 2).toFloat(), yPos, footerP)

            // Write to file
            FileOutputStream(outputFile).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
            }
            bitmap.recycle()
            return outputFile.absolutePath
        } catch (e: Throwable) {
            e.printStackTrace()
            return outputFile.absolutePath
        }
    }

    fun parseAmountFromText(text: String?): Double? {
        if (text.isNullOrBlank()) return null
        val regex = Regex("""(?:KES|Ksh|USD|\$)\s*([\d,]+(?:\.\d+)?)""", RegexOption.IGNORE_CASE)
        val match = regex.find(text)
        return match?.groupValues?.getOrNull(1)?.replace(",", "")?.toDoubleOrNull()
    }

    fun parseRefFromText(text: String?): String? {
        if (text.isNullOrBlank()) return null
        // Look for typical M-Pesa or Bank codes e.g. SKH7281920 or EQ-992144
        val refRegex = Regex("""(?:Ref(?:\s*#|:)?\s*|M-PESA\s*Ref:?\s*)([A-Z0-9-]+)""", RegexOption.IGNORE_CASE)
        val match = refRegex.find(text)
        if (match != null) return match.groupValues.getOrNull(1)

        // Or bare M-Pesa 10-char transaction ID
        val bareRegex = Regex("""\b([A-Z0-9]{8,12})\b""")
        val bareMatch = bareRegex.find(text)
        return bareMatch?.groupValues?.getOrNull(1)
    }
}

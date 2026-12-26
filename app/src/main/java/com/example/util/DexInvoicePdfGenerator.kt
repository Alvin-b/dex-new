package com.example.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.R
import com.example.domain.CargoPackage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

data class InvoiceBrandingConfig(
    val companyName: String = "DEX Logistics",
    val tagline: String = "Air & Sea Freight Logistics",
    val phone: String = "",
    val email: String = "",
    val address: String = "",
    val website: String = "",
    val paymentInstructions: String = "",
    val defaultNotes: String = "Thank you for shipping with DEX Logistics."
)

data class InvoiceLineItem(
    val id: String = UUID.randomUUID().toString(),
    val description: String = "",
    val quantity: String = "1",
    val unitPrice: String = ""
) {
    val qtyValue: Double get() = quantity.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val unitPriceValue: Double get() = unitPrice.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val lineTotal: Double get() = qtyValue * unitPriceValue
}

data class DexInvoiceData(
    val invoiceNumber: String,
    val issueDate: String,
    val dueDate: String,
    val customerName: String,
    val customerPhone: String = "",
    val customerAddress: String = "",
    val trackingNumber: String = "",
    val route: String = "",
    val paymentMethod: String = "",
    val paymentReference: String = "",
    val isPaid: Boolean = false,
    val items: List<InvoiceLineItem>,
    val discountAmount: Double = 0.0,
    val taxLabel: String = "",
    val taxPercent: Double = 0.0,
    val notes: String = "",
    val branding: InvoiceBrandingConfig = InvoiceBrandingConfig()
) {
    val subtotal: Double get() = items.sumOf { it.lineTotal }
    val clampedDiscount: Double get() = discountAmount.coerceIn(0.0, subtotal)
    val taxableBase: Double get() = (subtotal - clampedDiscount).coerceAtLeast(0.0)
    val taxAmount: Double get() = if (taxPercent > 0.0) taxableBase * (taxPercent / 100.0) else 0.0
    val grandTotal: Double get() = (taxableBase + taxAmount).coerceAtLeast(0.0)
}

data class SavedInvoiceRecord(
    val id: String,
    val invoiceNumber: String,
    val customerName: String,
    val trackingNumber: String,
    val totalAmount: Double,
    val isPaid: Boolean,
    val issueDate: String,
    val fileName: String,
    val createdAtMs: Long
)

object InvoiceStore {
    private const val PREFS_NAME = "dex_invoice_prefs"
    private const val KEY_BRANDING = "branding_config"
    private const val KEY_HISTORY = "saved_invoices"
    private const val KEY_SEQUENCE = "invoice_seq"

    fun nextInvoiceNumber(context: Context): String {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val seq = prefs.getInt(KEY_SEQUENCE, 1001)
        val ym = SimpleDateFormat("yyMM", Locale.US).format(Date())
        return "DEX-$ym-$seq"
    }

    fun consumeNextInvoiceSequence(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val seq = prefs.getInt(KEY_SEQUENCE, 1001)
        prefs.edit().putInt(KEY_SEQUENCE, seq + 1).apply()
    }

    fun loadBranding(context: Context): InvoiceBrandingConfig {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_BRANDING, null) ?: return InvoiceBrandingConfig()
        return try {
            val obj = JSONObject(raw)
            InvoiceBrandingConfig(
                companyName = obj.optString("companyName", "DEX Logistics").ifBlank { "DEX Logistics" },
                tagline = obj.optString("tagline", "Air & Sea Freight Logistics"),
                phone = obj.optString("phone", ""),
                email = obj.optString("email", ""),
                address = obj.optString("address", ""),
                website = obj.optString("website", ""),
                paymentInstructions = obj.optString("paymentInstructions", ""),
                defaultNotes = obj.optString("defaultNotes", "Thank you for shipping with DEX Logistics.")
            )
        } catch (_: Throwable) {
            InvoiceBrandingConfig()
        }
    }

    fun saveBranding(context: Context, config: InvoiceBrandingConfig) {
        val obj = JSONObject().apply {
            put("companyName", config.companyName.trim().ifBlank { "DEX Logistics" })
            put("tagline", config.tagline.trim())
            put("phone", config.phone.trim())
            put("email", config.email.trim())
            put("address", config.address.trim())
            put("website", config.website.trim())
            put("paymentInstructions", config.paymentInstructions.trim())
            put("defaultNotes", config.defaultNotes.trim())
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BRANDING, obj.toString())
            .apply()
    }

    fun loadHistory(context: Context): List<SavedInvoiceRecord> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<SavedInvoiceRecord>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val fileName = obj.optString("fileName", "")
                if (fileName.isBlank()) continue
                val file = File(invoiceDir(context), fileName)
                if (!file.exists()) continue
                list.add(
                    SavedInvoiceRecord(
                        id = obj.optString("id", UUID.randomUUID().toString()),
                        invoiceNumber = obj.optString("invoiceNumber", ""),
                        customerName = obj.optString("customerName", ""),
                        trackingNumber = obj.optString("trackingNumber", ""),
                        totalAmount = obj.optDouble("totalAmount", 0.0),
                        isPaid = obj.optBoolean("isPaid", false),
                        issueDate = obj.optString("issueDate", ""),
                        fileName = fileName,
                        createdAtMs = obj.optLong("createdAtMs", 0L)
                    )
                )
            }
            list.sortedByDescending { it.createdAtMs }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    fun saveRecord(context: Context, record: SavedInvoiceRecord) {
        val current = loadHistory(context).toMutableList()
        current.removeAll { it.fileName == record.fileName }
        current.add(0, record)
        persistHistory(context, current.take(50))
    }

    fun deleteRecord(context: Context, record: SavedInvoiceRecord) {
        try {
            File(invoiceDir(context), record.fileName).delete()
        } catch (_: Throwable) {}
        val updated = loadHistory(context).filterNot { it.id == record.id }
        persistHistory(context, updated)
    }

    private fun persistHistory(context: Context, records: List<SavedInvoiceRecord>) {
        val arr = JSONArray()
        records.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("invoiceNumber", r.invoiceNumber)
                    put("customerName", r.customerName)
                    put("trackingNumber", r.trackingNumber)
                    put("totalAmount", r.totalAmount)
                    put("isPaid", r.isPaid)
                    put("issueDate", r.issueDate)
                    put("fileName", r.fileName)
                    put("createdAtMs", r.createdAtMs)
                }
            )
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_HISTORY, arr.toString())
            .apply()
    }

    fun invoiceDir(context: Context): File =
        File(context.filesDir, "invoices").apply { mkdirs() }

    fun uriForFile(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun createDraftFromPackage(context: Context, pkg: CargoPackage): DexInvoiceData {
        val branding = loadBranding(context)
        val today = formatDate(Date())
        val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 7) }
        val due = formatDate(cal.time)
        val route = listOfNotNull(
            pkg.origin?.takeIf { it.isNotBlank() },
            pkg.effectiveDestination.takeIf { it.isNotBlank() }
        ).joinToString(" → ")

        val specParts = mutableListOf<String>()
        specParts.add(pkg.mode)
        if ((pkg.weight ?: 0.0) > 0.0) specParts.add("${"%.2f".format(Locale.US, pkg.weight)} kg")
        if (pkg.cbm > 0.0) specParts.add("${"%.3f".format(Locale.US, pkg.cbm)} CBM")
        if (pkg.pieces > 0) specParts.add("${pkg.pieces} pcs")
        val lineDesc = buildString {
            append(pkg.effectiveDescription)
            if (pkg.trackingNumber.isNotBlank()) append(" (Tracking: ${pkg.trackingNumber})")
            if (specParts.isNotEmpty()) append("\n${specParts.joinToString(" • ")}")
        }

        val amount = pkg.cost ?: pkg.effectiveBillingAmount ?: 0.0
        return DexInvoiceData(
            invoiceNumber = nextInvoiceNumber(context),
            issueDate = today,
            dueDate = due,
            customerName = pkg.consignee,
            customerPhone = pkg.phone.orEmpty(),
            trackingNumber = pkg.trackingNumber,
            route = route,
            paymentMethod = pkg.payment_method.orEmpty(),
            paymentReference = pkg.payment_ref.orEmpty(),
            isPaid = pkg.isPaid,
            items = listOf(
                InvoiceLineItem(
                    description = lineDesc,
                    quantity = "1",
                    unitPrice = if (amount > 0.0) "%.2f".format(Locale.US, amount).trimEnd('0').trimEnd('.') else ""
                )
            ),
            notes = branding.defaultNotes,
            branding = branding
        )
    }

    fun formatDate(date: Date): String =
        SimpleDateFormat("dd MMM yyyy", Locale.US).format(date)
}

object DexInvoicePdfGenerator {
    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 36f
    private const val CONTENT_WIDTH = PAGE_WIDTH - MARGIN * 2

    private val COLOR_NAVY = Color.parseColor("#09101A")
    private val COLOR_ROYAL_BLUE = Color.parseColor("#1D58D8")
    private val COLOR_ORANGE = Color.parseColor("#F97316")
    private val COLOR_SURFACE = Color.parseColor("#F8FAFC")
    private val COLOR_ALT_ROW = Color.parseColor("#F1F5F9")
    private val COLOR_BORDER = Color.parseColor("#CBD5E1")
    private val COLOR_TEXT_DARK = Color.parseColor("#0F172A")
    private val COLOR_TEXT_MUTED = Color.parseColor("#475569")
    private val COLOR_SUCCESS_BG = Color.parseColor("#DCFCE7")
    private val COLOR_SUCCESS_TEXT = Color.parseColor("#166534")
    private val COLOR_UNPAID_BG = Color.parseColor("#FEF3C7")
    private val COLOR_UNPAID_TEXT = Color.parseColor("#92400E")

    fun formatKes(amount: Double): String {
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
            maximumFractionDigits = 2
        }
        return "KES ${formatter.format(amount)}"
    }

    fun generateAndSave(context: Context, invoice: DexInvoiceData): Result<SavedInvoiceRecord> {
        return try {
            val doc = PdfDocument()
            val logoBitmap = loadRoundedLogo(context)

            var pageNumber = 1
            var pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
            var page = doc.startPage(pageInfo)
            var canvas = page.canvas

            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            var y = drawHeader(canvas, paint, invoice, logoBitmap)
            y = drawClientAndShipmentBox(canvas, paint, invoice, y)
            y = drawTableHeader(canvas, paint, y)

            val descColX = MARGIN + 10f
            val descColWidth = 270
            val qtyRightX = MARGIN + 335f
            val rateRightX = MARGIN + 425f
            val totalRightX = PAGE_WIDTH - MARGIN - 10f

            val descTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = COLOR_TEXT_DARK
                textSize = 9.5f
                typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
            }

            invoice.items.forEachIndexed { index, item ->
                val layout = StaticLayout.Builder
                    .obtain(item.description.ifBlank { "Logistics Service" }, 0, item.description.ifBlank { "Logistics Service" }.length, descTextPaint, descColWidth)
                    .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                    .setLineSpacing(2f, 1f)
                    .build()
                val rowHeight = maxOf(28f, layout.height + 16f)

                if (y + rowHeight > PAGE_HEIGHT - 165f) {
                    drawFooter(canvas, paint, invoice, pageNumber)
                    doc.finishPage(page)
                    pageNumber += 1
                    pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                    page = doc.startPage(pageInfo)
                    canvas = page.canvas
                    y = MARGIN
                    y = drawTableHeader(canvas, paint, y)
                }

                if (index % 2 == 1) {
                    paint.color = COLOR_ALT_ROW
                    paint.style = Paint.Style.FILL
                    canvas.drawRect(MARGIN, y, PAGE_WIDTH - MARGIN, y + rowHeight, paint)
                }

                // Description (wrapped)
                canvas.save()
                canvas.translate(descColX, y + 8f)
                layout.draw(canvas)
                canvas.restore()

                val textBaseline = y + 18f
                paint.color = COLOR_TEXT_DARK
                paint.textSize = 9.5f
                paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
                paint.textAlign = Paint.Align.RIGHT

                val qtyLabel = if (item.qtyValue % 1.0 == 0.0) item.qtyValue.toInt().toString() else "%.2f".format(Locale.US, item.qtyValue)
                canvas.drawText(qtyLabel, qtyRightX, textBaseline, paint)
                canvas.drawText(formatNumberOnly(item.unitPriceValue), rateRightX, textBaseline, paint)

                paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
                canvas.drawText(formatNumberOnly(item.lineTotal), totalRightX, textBaseline, paint)

                paint.textAlign = Paint.Align.LEFT
                y += rowHeight

                // Bottom row hairline
                paint.color = COLOR_BORDER
                paint.strokeWidth = 0.6f
                canvas.drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, paint)
            }

            // Ensure room for totals & payment block
            val neededSpace = 210f
            if (y + neededSpace > PAGE_HEIGHT - 44f) {
                drawFooter(canvas, paint, invoice, pageNumber)
                doc.finishPage(page)
                pageNumber += 1
                pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
                page = doc.startPage(pageInfo)
                canvas = page.canvas
                y = MARGIN + 12f
            }

            y = drawTotalsSection(canvas, paint, invoice, y + 14f)
            drawNotesAndPayment(canvas, paint, invoice, y + 12f)
            drawFooter(canvas, paint, invoice, pageNumber)

            doc.finishPage(page)

            val safeNo = invoice.invoiceNumber.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "INV" }
            val fileName = "DEX_Invoice_${safeNo}_${System.currentTimeMillis()}.pdf"
            val outputFile = File(InvoiceStore.invoiceDir(context), fileName)
            FileOutputStream(outputFile).use { fos ->
                doc.writeTo(fos)
            }
            doc.close()
            logoBitmap?.recycle()

            val record = SavedInvoiceRecord(
                id = UUID.randomUUID().toString(),
                invoiceNumber = invoice.invoiceNumber,
                customerName = invoice.customerName,
                trackingNumber = invoice.trackingNumber,
                totalAmount = invoice.grandTotal,
                isPaid = invoice.isPaid,
                issueDate = invoice.issueDate,
                fileName = fileName,
                createdAtMs = System.currentTimeMillis()
            )
            InvoiceStore.saveRecord(context, record)
            InvoiceStore.consumeNextInvoiceSequence(context)
            Result.success(record)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    private fun loadRoundedLogo(context: Context): Bitmap? {
        return try {
            val raw = BitmapFactory.decodeResource(context.resources, R.drawable.dex_logistics_logo_1789298386051)
                ?: return null
            Bitmap.createScaledBitmap(raw, 128, 128, true).also {
                if (it !== raw) raw.recycle()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun drawHeader(
        canvas: Canvas,
        paint: Paint,
        invoice: DexInvoiceData,
        logo: Bitmap?
    ): Float {
        val headerHeight = 132f
        paint.style = Paint.Style.FILL
        paint.color = COLOR_NAVY
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), headerHeight, paint)

        // Orange brand accent bar
        paint.color = COLOR_ORANGE
        canvas.drawRect(0f, headerHeight, PAGE_WIDTH.toFloat(), headerHeight + 5f, paint)

        var textStartX = MARGIN
        if (logo != null) {
            val logoRect = RectF(MARGIN, 24f, MARGIN + 60f, 84f)
            val path = android.graphics.Path().apply {
                addRoundRect(logoRect, 10f, 10f, android.graphics.Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(path)
            canvas.drawBitmap(logo, null, logoRect, paint)
            canvas.restore()
            textStartX = MARGIN + 72f
        }

        // Brand name
        paint.color = Color.WHITE
        paint.textSize = 18f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText(invoice.branding.companyName.ifBlank { "DEX Logistics" }, textStartX, 46f, paint)

        if (invoice.branding.tagline.isNotBlank()) {
            paint.color = COLOR_ORANGE
            paint.textSize = 9.5f
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText(invoice.branding.tagline, textStartX, 61f, paint)
        }

        val contactParts = listOf(
            invoice.branding.address,
            invoice.branding.phone,
            invoice.branding.email,
            invoice.branding.website
        ).filter { it.isNotBlank() }

        paint.color = Color.parseColor("#CBD5E1")
        paint.textSize = 8.2f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        var contactY = 99f
        contactParts.chunked(2).take(2).forEach { line ->
            canvas.drawText(line.joinToString("  •  "), MARGIN, contactY, paint)
            contactY += 12f
        }

        // Right-aligned INVOICE title & metadata
        paint.textAlign = Paint.Align.RIGHT
        paint.color = Color.WHITE
        paint.textSize = 24f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("INVOICE", PAGE_WIDTH - MARGIN, 46f, paint)

        paint.textSize = 9.5f
        paint.color = Color.parseColor("#E2E8F0")
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        canvas.drawText("No: ${invoice.invoiceNumber}", PAGE_WIDTH - MARGIN, 64f, paint)
        canvas.drawText("Date: ${invoice.issueDate}", PAGE_WIDTH - MARGIN, 78f, paint)
        if (invoice.dueDate.isNotBlank()) {
            canvas.drawText("Due: ${invoice.dueDate}", PAGE_WIDTH - MARGIN, 92f, paint)
        }

        // Status pill badge
        val badgeText = if (invoice.isPaid) "PAID" else "UNPAID"
        val badgeBg = if (invoice.isPaid) COLOR_SUCCESS_BG else COLOR_UNPAID_BG
        val badgeFg = if (invoice.isPaid) COLOR_SUCCESS_TEXT else COLOR_UNPAID_TEXT
        val badgeW = 64f
        val badgeH = 18f
        val badgeRect = RectF(PAGE_WIDTH - MARGIN - badgeW, 102f, PAGE_WIDTH - MARGIN, 102f + badgeH)
        paint.color = badgeBg
        canvas.drawRoundRect(badgeRect, 9f, 9f, paint)
        paint.color = badgeFg
        paint.textSize = 8.5f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        paint.textAlign = Paint.Align.CENTER
        canvas.drawText(badgeText, badgeRect.centerX(), badgeRect.centerY() + 3f, paint)
        paint.textAlign = Paint.Align.LEFT

        return headerHeight + 22f
    }

    private fun drawClientAndShipmentBox(
        canvas: Canvas,
        paint: Paint,
        invoice: DexInvoiceData,
        topY: Float
    ): Float {
        val boxHeight = 82f
        val boxRect = RectF(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + boxHeight)
        paint.style = Paint.Style.FILL
        paint.color = COLOR_SURFACE
        canvas.drawRoundRect(boxRect, 8f, 8f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 0.8f
        paint.color = COLOR_BORDER
        canvas.drawRoundRect(boxRect, 8f, 8f, paint)
        paint.style = Paint.Style.FILL

        val leftX = MARGIN + 14f
        val midX = MARGIN + CONTENT_WIDTH * 0.52f

        // Bill To
        paint.color = COLOR_ROYAL_BLUE
        paint.textSize = 8f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("BILL TO", leftX, topY + 18f, paint)

        paint.color = COLOR_TEXT_DARK
        paint.textSize = 11.5f
        canvas.drawText(invoice.customerName.ifBlank { "Valued Customer" }, leftX, topY + 34f, paint)

        paint.color = COLOR_TEXT_MUTED
        paint.textSize = 8.8f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        var billY = topY + 49f
        if (invoice.customerPhone.isNotBlank()) {
            canvas.drawText("Phone: ${invoice.customerPhone}", leftX, billY, paint)
            billY += 13f
        }
        if (invoice.customerAddress.isNotBlank()) {
            canvas.drawText(invoice.customerAddress.take(44), leftX, billY, paint)
        }

        // Shipment / Payment Details
        paint.color = COLOR_ORANGE
        paint.textSize = 8f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        canvas.drawText("SHIPMENT DETAILS", midX, topY + 18f, paint)

        paint.color = COLOR_TEXT_DARK
        paint.textSize = 8.8f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        var shipY = topY + 34f
        if (invoice.trackingNumber.isNotBlank()) {
            canvas.drawText("Tracking #: ${invoice.trackingNumber}", midX, shipY, paint)
            shipY += 13f
        }
        if (invoice.route.isNotBlank()) {
            canvas.drawText("Route: ${invoice.route}", midX, shipY, paint)
            shipY += 13f
        }
        if (invoice.paymentReference.isNotBlank()) {
            canvas.drawText("Payment Ref: ${invoice.paymentReference}", midX, shipY, paint)
        } else if (invoice.paymentMethod.isNotBlank()) {
            canvas.drawText("Payment: ${invoice.paymentMethod}", midX, shipY, paint)
        } else if (invoice.trackingNumber.isBlank() && invoice.route.isBlank()) {
            canvas.drawText("Currency: Kenyan Shilling (KES)", midX, shipY, paint)
        }

        return topY + boxHeight + 18f
    }

    private fun drawTableHeader(canvas: Canvas, paint: Paint, topY: Float): Float {
        val h = 26f
        paint.style = Paint.Style.FILL
        paint.color = COLOR_NAVY
        canvas.drawRoundRect(RectF(MARGIN, topY, PAGE_WIDTH - MARGIN, topY + h), 4f, 4f, paint)

        paint.color = Color.WHITE
        paint.textSize = 8.2f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText("DESCRIPTION", MARGIN + 10f, topY + 16.5f, paint)

        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("QTY", MARGIN + 335f, topY + 16.5f, paint)
        canvas.drawText("RATE (KES)", MARGIN + 425f, topY + 16.5f, paint)
        canvas.drawText("AMOUNT (KES)", PAGE_WIDTH - MARGIN - 10f, topY + 16.5f, paint)
        paint.textAlign = Paint.Align.LEFT

        return topY + h
    }

    private fun drawTotalsSection(
        canvas: Canvas,
        paint: Paint,
        invoice: DexInvoiceData,
        topY: Float
    ): Float {
        val boxX = PAGE_WIDTH - MARGIN - 220f
        val valueX = PAGE_WIDTH - MARGIN - 10f
        var y = topY

        paint.textSize = 9.5f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)

        fun drawRow(label: String, value: String, valueColor: Int = COLOR_TEXT_DARK, bold: Boolean = false) {
            paint.color = COLOR_TEXT_MUTED
            paint.textAlign = Paint.Align.LEFT
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
            canvas.drawText(label, boxX + 8f, y, paint)

            paint.color = valueColor
            paint.textAlign = Paint.Align.RIGHT
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText(value, valueX, y, paint)
            y += 17f
        }

        drawRow("Subtotal", formatKes(invoice.subtotal))
        if (invoice.clampedDiscount > 0.0) {
            drawRow("Discount", "- ${formatKes(invoice.clampedDiscount)}", Color.parseColor("#DC2626"))
        }
        if (invoice.taxPercent > 0.0) {
            val label = invoice.taxLabel.ifBlank { "Tax" } + " (${trimPercent(invoice.taxPercent)}%)"
            drawRow(label, formatKes(invoice.taxAmount))
        }

        // Grand Total pill
        val totalRect = RectF(boxX, y - 4f, PAGE_WIDTH - MARGIN, y + 28f)
        paint.style = Paint.Style.FILL
        paint.color = COLOR_NAVY
        canvas.drawRoundRect(totalRect, 6f, 6f, paint)

        paint.color = COLOR_ORANGE
        paint.textSize = 10f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        paint.textAlign = Paint.Align.LEFT
        canvas.drawText("TOTAL DUE", boxX + 10f, y + 16f, paint)

        paint.color = Color.WHITE
        paint.textSize = 12.5f
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText(formatKes(invoice.grandTotal), valueX, y + 16.5f, paint)
        paint.textAlign = Paint.Align.LEFT

        return y + 40f
    }

    private fun drawNotesAndPayment(
        canvas: Canvas,
        paint: Paint,
        invoice: DexInvoiceData,
        topY: Float
    ) {
        var y = topY
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = COLOR_TEXT_MUTED
            textSize = 8.6f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

        if (invoice.branding.paymentInstructions.isNotBlank()) {
            paint.color = COLOR_ROYAL_BLUE
            paint.textSize = 8.5f
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText("PAYMENT INSTRUCTIONS", MARGIN, y, paint)
            y += 6f

            val layout = StaticLayout.Builder
                .obtain(invoice.branding.paymentInstructions, 0, invoice.branding.paymentInstructions.length, textPaint, CONTENT_WIDTH.toInt())
                .setLineSpacing(2f, 1f)
                .build()
            canvas.save()
            canvas.translate(MARGIN, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + 14f
        }

        if (invoice.notes.isNotBlank()) {
            paint.color = COLOR_TEXT_DARK
            paint.textSize = 8.5f
            paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            canvas.drawText("NOTES & TERMS", MARGIN, y, paint)
            y += 6f

            val layout = StaticLayout.Builder
                .obtain(invoice.notes, 0, invoice.notes.length, textPaint, CONTENT_WIDTH.toInt())
                .setLineSpacing(2f, 1f)
                .build()
            canvas.save()
            canvas.translate(MARGIN, y)
            layout.draw(canvas)
            canvas.restore()
        }
    }

    private fun drawFooter(
        canvas: Canvas,
        paint: Paint,
        invoice: DexInvoiceData,
        pageNumber: Int
    ) {
        val footerY = PAGE_HEIGHT - 30f
        paint.color = COLOR_ORANGE
        paint.strokeWidth = 1.2f
        canvas.drawLine(MARGIN, footerY - 14f, PAGE_WIDTH - MARGIN, footerY - 14f, paint)

        paint.color = COLOR_TEXT_MUTED
        paint.textSize = 8f
        paint.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        paint.textAlign = Paint.Align.LEFT
        val brand = invoice.branding.companyName.ifBlank { "DEX Logistics" }
        canvas.drawText("Generated by $brand • ${invoice.invoiceNumber}", MARGIN, footerY, paint)

        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("Page $pageNumber", PAGE_WIDTH - MARGIN, footerY, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun formatNumberOnly(amount: Double): String {
        val formatter = NumberFormat.getNumberInstance(Locale.US).apply {
            minimumFractionDigits = if (amount % 1.0 == 0.0) 0 else 2
            maximumFractionDigits = 2
        }
        return formatter.format(amount)
    }

    private fun trimPercent(p: Double): String =
        if (p % 1.0 == 0.0) p.toInt().toString() else "%.1f".format(Locale.US, p)

    fun sharePdf(context: Context, record: SavedInvoiceRecord) {
        try {
            val file = File(InvoiceStore.invoiceDir(context), record.fileName)
            if (!file.exists()) {
                Toast.makeText(context, "Invoice file not found", Toast.LENGTH_SHORT).show()
                return
            }
            val uri = InvoiceStore.uriForFile(context, file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Invoice ${record.invoiceNumber} — DEX Logistics")
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Please find attached invoice ${record.invoiceNumber} (${formatKes(record.totalAmount)}) from DEX Logistics."
                )
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Branded Invoice PDF"))
        } catch (e: Throwable) {
            Toast.makeText(context, "Unable to share PDF: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
        }
    }

    fun openPdf(context: Context, record: SavedInvoiceRecord) {
        try {
            val file = File(InvoiceStore.invoiceDir(context), record.fileName)
            if (!file.exists()) {
                Toast.makeText(context, "Invoice file not found", Toast.LENGTH_SHORT).show()
                return
            }
            val uri = InvoiceStore.uriForFile(context, file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Open Invoice PDF"))
        } catch (_: Throwable) {
            Toast.makeText(context, "No PDF viewer installed. Use Share PDF instead.", Toast.LENGTH_LONG).show()
        }
    }
}

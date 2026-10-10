package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.BuildConfig
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.util.regex.Pattern
import kotlin.coroutines.resume

data class StickerOcrResult(
    val rawText: String,
    val trackingNumber: String? = null,
    val consigneeName: String? = null,
    val shipperName: String? = null,
    val phone: String? = null,
    val weightKg: Double? = null,
    val cbm: Double? = null,
    val pieces: Int? = null,
    val freightMode: String = "Air Freight",
    val description: String? = null,
    val origin: String = "Hong Kong (HKG)",
    val destination: String = "Nairobi (NBO)",
    val estimatedCostKes: Double? = null,
    val courierRemark: String? = null,
    val detectedFieldsCount: Int = 0,
    val isGeminiPowered: Boolean = false
)

object PackageStickerOcrEngine {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    suspend fun processImage(context: Context, imageUri: Uri): StickerOcrResult = withContext(Dispatchers.IO) {
        val bitmap = try {
            context.contentResolver.openInputStream(imageUri)?.use {
                BitmapFactory.decodeStream(it)
            }
        } catch (_: Throwable) {
            null
        }

        if (bitmap != null) {
            val geminiResult = tryGeminiVisionOcr(bitmap)
            if (geminiResult != null && geminiResult.detectedFieldsCount >= 2) {
                return@withContext geminiResult
            }
        }

        // Local ML Kit fallback
        return@withContext suspendCancellableCoroutine { continuation ->
            try {
                val inputImage = InputImage.fromFilePath(context, imageUri)
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val result = parseStickerText(visionText)
                        continuation.resume(result)
                    }
                    .addOnFailureListener { error ->
                        continuation.resume(
                            StickerOcrResult(
                                rawText = "OCR Recognition note: ${error.localizedMessage.orEmpty()}"
                            )
                        )
                    }
            } catch (e: Throwable) {
                continuation.resume(
                    StickerOcrResult(
                        rawText = "Failed to open image: ${e.message.orEmpty()}"
                    )
                )
            }
        }
    }

    suspend fun processBitmap(bitmap: Bitmap): StickerOcrResult = withContext(Dispatchers.IO) {
        val geminiResult = tryGeminiVisionOcr(bitmap)
        if (geminiResult != null && geminiResult.detectedFieldsCount >= 2) {
            return@withContext geminiResult
        }

        // Local ML Kit fallback
        return@withContext suspendCancellableCoroutine { continuation ->
            try {
                val inputImage = InputImage.fromBitmap(bitmap, 0)
                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->
                        val result = parseStickerText(visionText)
                        continuation.resume(result)
                    }
                    .addOnFailureListener { error ->
                        continuation.resume(
                            StickerOcrResult(
                                rawText = "OCR Recognition note: ${error.localizedMessage.orEmpty()}"
                            )
                        )
                    }
            } catch (e: Throwable) {
                continuation.resume(
                    StickerOcrResult(
                        rawText = "Failed to process bitmap: ${e.message.orEmpty()}"
                    )
                )
            }
        }
    }

    /**
     * Multimodal Gemini 2.5 Flash API for ultra-advanced sticker understanding.
     */
    private suspend fun tryGeminiVisionOcr(bitmap: Bitmap): StickerOcrResult? = withContext(Dispatchers.IO) {
        try {
            val apiKey = try { BuildConfig.GEMINI_API_KEY } catch (_: Throwable) { "" }
            if (apiKey.isBlank() || apiKey.contains("MY_GEMINI", ignoreCase = true) || apiKey.contains("placeholder", ignoreCase = true)) {
                return@withContext null
            }

            // Downscale to max 1024x1024 for quick transmission
            val maxDim = 1024
            val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
                val ratio = Math.min(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height)
                Bitmap.createScaledBitmap(bitmap, (bitmap.width * ratio).toInt(), (bitmap.height * ratio).toInt(), true)
            } else {
                bitmap
            }

            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
            val base64Image = android.util.Base64.encodeToString(baos.toByteArray(), android.util.Base64.NO_WRAP)

            val prompt = """
                You are an ultra-advanced OCR and waybill parser for DEX Cargo Logistics (operating routes between China/Hong Kong/Dubai and Kenya).
                Examine this package sticker or logistics waybill carefully. Extract all information in JSON format:
                {
                  "trackingNumber": string or null (the main waybill barcode or airwaybill number, e.g. 1260707534987, SF..., DEX...),
                  "consigneeName": string or null (name of the recipient customer),
                  "phone": string or null (recipient phone number, preferably Kenyan format like +254... or 07...),
                  "shipperName": string or null (sender name or company),
                  "freightMode": "Air Freight" or "Sea Freight",
                  "weightKg": number or null (chargeable or gross weight in KG),
                  "cbm": number or null (volume in CBM/cubic meters),
                  "pieces": integer or null (package count or cartons, e.g. 1),
                  "description": string or null (goods description),
                  "origin": string (e.g. Hong Kong (HKG), Guangzhou (CAN), Shenzhen (SZX)),
                  "destination": string (e.g. Nairobi (NBO), Mombasa (MBA)),
                  "courierRemark": string or null (courier tracking reference like SF...),
                  "totalChargeRmb": number or null (total RMB charge if printed on sticker)
                }
                Return ONLY valid JSON without markdown formatting.
            """.trimIndent()

            val contentJson = JSONObject().apply {
                val contentsArray = JSONArray().apply {
                    val content = JSONObject().apply {
                        val parts = JSONArray().apply {
                            put(JSONObject().put("text", prompt))
                            put(JSONObject().put("inline_data", JSONObject().apply {
                                put("mime_type", "image/jpeg")
                                put("data", base64Image)
                            }))
                        }
                        put("parts", parts)
                    }
                    put(content)
                }
                put("contents", contentsArray)
                put("generationConfig", JSONObject().apply {
                    put("response_mime_type", "application/json")
                })
            }

            val client = OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .build()

            val url = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=$apiKey"
            val request = Request.Builder()
                .url(url)
                .post(contentJson.toString().toRequestBody("application/json".toMediaType()))
                .build()

            val response = client.newCall(request).execute()
            if (!response.isSuccessful) return@withContext null

            val bodyStr = response.body?.string() ?: return@withContext null
            val root = JSONObject(bodyStr)
            val textPart = root.getJSONArray("candidates")
                .getJSONObject(0)
                .getJSONObject("content")
                .getJSONArray("parts")
                .getJSONObject(0)
                .getString("text")

            val cleanJson = textPart.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
            val parsed = JSONObject(cleanJson)

            val tracking = parsed.optString("trackingNumber").takeIf { it.isNotBlank() && it != "null" }
            val consignee = parsed.optString("consigneeName").takeIf { it.isNotBlank() && it != "null" }
            val phone = parsed.optString("phone").takeIf { it.isNotBlank() && it != "null" && it != "1" }
            val shipper = parsed.optString("shipperName").takeIf { it.isNotBlank() && it != "null" }
            val mode = parsed.optString("freightMode", "Air Freight")
            val wt = if (parsed.has("weightKg") && !parsed.isNull("weightKg")) parsed.optDouble("weightKg", 0.0).takeIf { it > 0 } else null
            val cbm = if (parsed.has("cbm") && !parsed.isNull("cbm")) parsed.optDouble("cbm", 0.0).takeIf { it > 0 } else null
            val pcs = if (parsed.has("pieces") && !parsed.isNull("pieces")) parsed.optInt("pieces", 1).takeIf { it > 0 } else null
            val desc = parsed.optString("description").takeIf { it.isNotBlank() && it != "null" && it != "1" }
            val origin = parsed.optString("origin", "Hong Kong (HKG)")
            val destination = parsed.optString("destination", "Nairobi (NBO)")
            val remark = parsed.optString("courierRemark").takeIf { it.isNotBlank() && it != "null" }
            val rmb = if (parsed.has("totalChargeRmb") && !parsed.isNull("totalChargeRmb")) parsed.optDouble("totalChargeRmb", 0.0).takeIf { it > 0 } else null

            val costKes = when {
                rmb != null && rmb > 0 -> rmb * 18.5
                wt != null && wt > 0 -> (wt * 1100.0).coerceAtLeast(1500.0)
                cbm != null && cbm > 0 -> (cbm * 45000.0).coerceAtLeast(1500.0)
                else -> 1776.0
            }

            var count = 0
            if (!tracking.isNullOrBlank()) count++
            if (!consignee.isNullOrBlank()) count++
            if (!phone.isNullOrBlank()) count++
            if (wt != null) count++
            if (cbm != null) count++
            if (pcs != null) count++
            if (!desc.isNullOrBlank()) count++

            StickerOcrResult(
                rawText = cleanJson,
                trackingNumber = tracking,
                consigneeName = consignee,
                shipperName = shipper,
                phone = phone,
                weightKg = wt ?: 1.0,
                cbm = cbm ?: 0.02,
                pieces = pcs ?: 1,
                freightMode = mode,
                description = desc ?: "Air Cargo from ${shipper ?: "Shipper"} (AI Vision)",
                origin = origin,
                destination = destination,
                estimatedCostKes = costKes,
                courierRemark = remark,
                detectedFieldsCount = count,
                isGeminiPowered = true
            )
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Enhanced Local ML Kit Text Recognition Engine.
     */
    fun parseStickerText(visionText: Text): StickerOcrResult {
        val fullText = visionText.text
        val lines = visionText.textBlocks.flatMap { it.lines.map { l -> l.text.trim() } }
            .filter { it.isNotBlank() }

        var trackingNumber: String? = null
        var consigneeName: String? = null
        var shipperName: String? = null
        var phone: String? = null
        var weightKg: Double? = null
        var cbm: Double? = null
        var pieces: Int? = null
        var freightMode = "Air Freight"
        var description: String? = null
        var origin = "Hong Kong (HKG)"
        var destination = "Nairobi (NBO)"
        var courierRemark: String? = null
        var totalChargeRmb: Double? = null

        // 1. Check Route & Combined Barcode Line (e.g. "HKG-NBO 1260707534987 1/1")
        val routeBarcodePattern = Pattern.compile("(?i)\\b([A-Z]{3})[-/]([A-Z]{3})\\s+([0-9A-Z]{8,25})(?:\\s+([0-9]+/[0-9]+))?")
        for (line in lines) {
            val m = routeBarcodePattern.matcher(line)
            if (m.find()) {
                val origCode = m.group(1)?.uppercase().orEmpty()
                val destCode = m.group(2)?.uppercase().orEmpty()
                trackingNumber = m.group(3)?.trim()?.uppercase()
                val piecesStr = m.group(4)
                if (!piecesStr.isNullOrBlank()) {
                    val pNum = piecesStr.split("/").firstOrNull()?.toIntOrNull()
                    if (pNum != null && pNum > 0) pieces = pNum
                }

                origin = when (origCode) {
                    "HKG" -> "Hong Kong (HKG)"
                    "CAN" -> "Guangzhou (CAN)"
                    "SZX" -> "Shenzhen (SZX)"
                    "PVG", "SHA" -> "Shanghai (PVG)"
                    "YIW" -> "Yiwu (YIW)"
                    "DXB" -> "Dubai (DXB)"
                    else -> "$origCode Hub"
                }
                destination = when (destCode) {
                    "NBO" -> "Nairobi (NBO)"
                    "MBA" -> "Mombasa (MBA)"
                    "KIS" -> "Kisumu (KIS)"
                    else -> "$destCode, KE"
                }
                freightMode = "Air Freight"
                break
            }
        }

        // 2. Extract Route standalone if not found above (e.g. HKG-NBO, CAN-NBO)
        if (origin == "Hong Kong (HKG)" && destination == "Nairobi (NBO)") {
            val routePattern = Pattern.compile("(?i)\\b([A-Z]{3})[-/]([A-Z]{3})\\b")
            for (line in lines) {
                val m = routePattern.matcher(line)
                if (m.find()) {
                    val origCode = m.group(1)?.uppercase().orEmpty()
                    val destCode = m.group(2)?.uppercase().orEmpty()
                    origin = when (origCode) {
                        "HKG" -> "Hong Kong (HKG)"
                        "CAN" -> "Guangzhou (CAN)"
                        "SZX" -> "Shenzhen (SZX)"
                        "PVG" -> "Shanghai (PVG)"
                        "YIW" -> "Yiwu (YIW)"
                        "DXB" -> "Dubai (DXB)"
                        else -> "$origCode Hub"
                    }
                    destination = when (destCode) {
                        "NBO" -> "Nairobi (NBO)"
                        "MBA" -> "Mombasa (MBA)"
                        "KIS" -> "Kisumu (KIS)"
                        else -> "$destCode, KE"
                    }
                    break
                }
            }
        }

        // 3. Extract Courier Remark (e.g., SF5119513646363)
        val remarkPattern = Pattern.compile("(?i)(?:REMARK|NOTE|REF)[\\s:#.-]*([A-Z0-9]{8,25})")
        for (line in lines) {
            val m = remarkPattern.matcher(line)
            if (m.find()) {
                courierRemark = m.group(1)?.trim()
                break
            }
        }

        // 4. Extract Primary Barcode / Tracking Number if not extracted yet
        if (trackingNumber == null) {
            val trackPatterns = listOf(
                Pattern.compile("(?i)(?:TRACKING|TRK|AWB|AIRWAYBILL|WAYBILL|NO|NUMBER)[\\s:#.-]*([A-Z0-9-]{8,25})"),
                Pattern.compile("\\b([0-9]{10,15})\\b"),
                Pattern.compile("(SF[0-9]{11,15})"),
                Pattern.compile("(DEX-[A-Z0-9-]+)"),
                Pattern.compile("(CN-[0-9]{6,12})")
            )

            for (p in trackPatterns) {
                if (trackingNumber != null) break
                for (line in lines) {
                    val m = p.matcher(line)
                    if (m.find()) {
                        val candidate = m.group(1)?.trim()
                        if (candidate != null && candidate.length >= 8) {
                            if (!line.contains("TEL", ignoreCase = true) &&
                                !line.contains("PHONE", ignoreCase = true) &&
                                !line.contains("WEIGHT", ignoreCase = true)
                            ) {
                                trackingNumber = candidate.uppercase()
                                break
                            }
                        }
                    }
                }
            }
        }

        if (trackingNumber == null && courierRemark != null) {
            trackingNumber = courierRemark
        }

        // 5. Extract Consignee Name (e.g., Consignee:Beatrice-Pheobe Wangui)
        val consigneePattern = Pattern.compile("(?i)(?:CONSIGNEE|TO|CUSTOMER|CLIENT|RECIPIENT|RECEIVER|收件人)[\\s:#.-]*([A-Za-z\\s.'-]{3,45})")
        for (line in lines) {
            val m = consigneePattern.matcher(line)
            if (m.find()) {
                val candidate = m.group(1)?.trim()
                if (!candidate.isNullOrBlank() && candidate.length >= 3 &&
                    !candidate.contains("DEX", ignoreCase = true) &&
                    candidate != "1" && !candidate.equals("company", ignoreCase = true)
                ) {
                    consigneeName = candidate
                    break
                }
            }
        }

        // 6. Extract Shipper Name (e.g., Shipper:carrie)
        val shipperPattern = Pattern.compile("(?i)(?:SHIPPER|FROM|SENDER|寄件人)[\\s:#.-]*([A-Za-z\\s.'-]{2,35})")
        for (line in lines) {
            val m = shipperPattern.matcher(line)
            if (m.find()) {
                val candidate = m.group(1)?.trim()
                if (!candidate.isNullOrBlank() && candidate.length >= 2 && candidate != "1") {
                    shipperName = candidate
                    break
                }
            }
        }

        // 7. Extract Phone Number
        val phonePattern = Pattern.compile("(?i)(?:(?:\\+?254|0)[71]\\d{8}|(?:TEL|PHONE|MOBILE|CELL)[\\s:#.-]*(\\+?[0-9\\s-]{9,15}))")
        for (line in lines) {
            val m = phonePattern.matcher(line)
            if (m.find()) {
                val raw = m.group(0)?.replace(Regex("[^0-9+]"), "").orEmpty()
                if (raw.length in 9..14 && raw != "1") {
                    phone = if (raw.startsWith("07") || raw.startsWith("01")) "+254" + raw.drop(1) else raw
                    break
                }
            }
        }

        // 8. Extract Total Weight
        val weightPatterns = listOf(
            Pattern.compile("(?i)(?:TOTAL WEIGHT|CHARGEABLE WEIGHT|GROSS WEIGHT|WEIGHT|G\\.?W|N\\.?W|WT)[\\s(kg)]*[:#.-]*\\s*([0-9]+(?:\\.[0-9]+)?)"),
            Pattern.compile("(?i)\\b([0-9]+(?:\\.[0-9]+)?)\\s*(?:KG|KGS|KILOS?)\\b")
        )
        for (p in weightPatterns) {
            if (weightKg != null) break
            for (line in lines) {
                val m = p.matcher(line)
                if (m.find()) {
                    val num = m.group(1)?.toDoubleOrNull()
                    if (num != null && num > 0) {
                        weightKg = num
                        break
                    }
                }
            }
        }

        // 9. Extract Volume / CBM
        val cbmPatterns = listOf(
            Pattern.compile("(?i)(?:TOTAL VOLUME|VOL|VOLUME|CBM|MEAS)[\\s(kg)]*[:#.-]*\\s*([0-9]+(?:\\.[0-9]+)?)"),
            Pattern.compile("(?i)\\b([0-9]+(?:\\.[0-9]+)?)\\s*(?:CBM|M3|M\\^3)\\b")
        )
        for (p in cbmPatterns) {
            if (cbm != null) break
            for (line in lines) {
                val m = p.matcher(line)
                if (m.find()) {
                    val num = m.group(1)?.toDoubleOrNull()
                    if (num != null && num > 0) {
                        cbm = num
                        break
                    }
                }
            }
        }

        // 10. Extract Pieces / Cartons (e.g. PCS: 1, 1/1)
        if (pieces == null) {
            val pcsPatterns = listOf(
                Pattern.compile("(?i)(?:PCS|PIECES|QTY|CTN|CARTONS?)[\\s:#.-]*([0-9]+)"),
                Pattern.compile("(?i)\\b([0-9]+)/[0-9]+\\b")
            )
            for (p in pcsPatterns) {
                if (pieces != null) break
                for (line in lines) {
                    val m = p.matcher(line)
                    if (m.find()) {
                        val num = m.group(1)?.toIntOrNull()
                        if (num != null && num > 0) {
                            pieces = num
                            break
                        }
                    }
                }
            }
        }

        // 11. Extract Total Charge in RMB
        val chargePattern = Pattern.compile("(?i)(?:TOTAL CHARGE|FREIGHT CHARGE|AMOUNT)[\\s:#.-]*([0-9.]+)\\s*(?:RMB|CNY)?")
        for (line in lines) {
            val m = chargePattern.matcher(line)
            if (m.find()) {
                val amt = m.group(1)?.toDoubleOrNull()
                if (amt != null && amt > 0 && line.contains("RMB", ignoreCase = true)) {
                    totalChargeRmb = amt
                    break
                }
            }
        }

        // 12. Nature of the goods / Description
        val naturePattern = Pattern.compile("(?i)(?:NATURE OF THE GOODS|NATURE OF GOODS|DESC|DESCRIPTION|ITEM|品名)[\\s:#.-]*([^\n\r]+)")
        for (line in lines) {
            val m = naturePattern.matcher(line)
            if (m.find()) {
                val candidate = m.group(1)?.trim()
                if (!candidate.isNullOrBlank() && candidate.length >= 2 && candidate != "1") {
                    description = candidate
                    break
                }
            }
        }
        if (description == null) {
            description = if (shipperName != null) "Cargo from $shipperName (AFA Air Freight)" else "General Air Cargo"
        }

        // Detect Freight Mode from keywords
        if (fullText.contains("Sea Freight", ignoreCase = true) || fullText.contains("Ocean", ignoreCase = true) || fullText.contains("LCL", ignoreCase = true) || fullText.contains("Container", ignoreCase = true)) {
            freightMode = "Sea Freight"
        }

        // Cost Calculation in KES:
        val calculatedCostKes = when {
            totalChargeRmb != null -> totalChargeRmb * 18.5
            weightKg != null && weightKg > 0 -> (weightKg * 1100.0).coerceAtLeast(1500.0)
            cbm != null && cbm > 0 -> (cbm * 45000.0).coerceAtLeast(1500.0)
            else -> 1776.0
        }

        var count = 0
        if (!trackingNumber.isNullOrBlank()) count++
        if (!consigneeName.isNullOrBlank()) count++
        if (!phone.isNullOrBlank()) count++
        if (weightKg != null) count++
        if (cbm != null) count++
        if (pieces != null) count++
        if (!description.isNullOrBlank()) count++
        if (!courierRemark.isNullOrBlank()) count++

        return StickerOcrResult(
            rawText = fullText,
            trackingNumber = trackingNumber,
            consigneeName = consigneeName,
            shipperName = shipperName,
            phone = phone,
            weightKg = weightKg ?: 1.0,
            cbm = cbm ?: 0.02,
            pieces = pieces ?: 1,
            freightMode = freightMode,
            description = description,
            origin = origin,
            destination = destination,
            estimatedCostKes = calculatedCostKes,
            courierRemark = courierRemark,
            detectedFieldsCount = count,
            isGeminiPowered = false
        )
    }
}

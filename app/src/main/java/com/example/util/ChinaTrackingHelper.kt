package com.example.util

import com.example.domain.CargoPackage
import com.example.domain.TrackingEvent
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class ChinaCarrierInfo(
    val code: String,
    val nameEn: String,
    val nameZh: String,
    val domesticType: String,
    val defaultOriginHub: String,
    val directTrackingUrl: String,
    val directCarrierName: String
)

data class ChinaTrackingTimeline(
    val carrier: ChinaCarrierInfo,
    val originCity: String,
    val destinationCity: String,
    val currentStep: Int, // 1 to 5
    val stepTitle: String,
    val statusBadge: String,
    val events: List<TrackingEvent>,
    val flightDetails: String? = null,
    val estimatedArrival: String? = null,
    val alreadyInKenyaSystem: Boolean = false,
    val systemNotice: String? = null
)

object ChinaTrackingHelper {

    private fun encode(value: String): String = try {
        URLEncoder.encode(value.trim(), StandardCharsets.UTF_8.name())
    } catch (_: Throwable) {
        value.trim()
    }

    fun detectChinaCarrier(input: String): ChinaCarrierInfo {
        val raw = input.trim()
        val num = raw.uppercase()
        val encoded = encode(raw)

        return when {
            num.startsWith("SF") -> {
                ChinaCarrierInfo(
                    code = "SF",
                    nameEn = "SF Express",
                    nameZh = "顺丰速运",
                    domesticType = "China Domestic & International Express",
                    defaultOriginHub = "Shenzhen / Guangzhou Hub",
                    directTrackingUrl = "https://www.sf-international.com/en/support/querySupport/waybill#search/$encoded",
                    directCarrierName = "SF Express"
                )
            }
            num.startsWith("LP") || num.startsWith("CN") || num.contains("CAINIAO") -> {
                ChinaCarrierInfo(
                    code = "CAINIAO",
                    nameEn = "Cainiao Global",
                    nameZh = "菜鸟国际物流",
                    domesticType = "Alibaba Cross-Border Logistics",
                    defaultOriginHub = "Yiwu / Hangzhou Hub",
                    directTrackingUrl = "https://global.cainiao.com/newDetail.html?mailNoList=$encoded",
                    directCarrierName = "Cainiao Global"
                )
            }
            num.startsWith("78") || num.startsWith("73") || num.startsWith("75") || num.startsWith("ZTO") -> {
                ChinaCarrierInfo(
                    code = "ZTO",
                    nameEn = "ZTO Express",
                    nameZh = "中通快递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Guangzhou Baiyun Hub",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=$encoded",
                    directCarrierName = "Kuaidi100 / ZTO"
                )
            }
            num.startsWith("YT") || num.startsWith("80") || num.startsWith("88") || num.startsWith("YTO") -> {
                ChinaCarrierInfo(
                    code = "YTO",
                    nameEn = "YTO Express",
                    nameZh = "圆通速递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Shanghai / Yiwu Hub",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=$encoded",
                    directCarrierName = "Kuaidi100 / YTO"
                )
            }
            num.startsWith("77") || num.startsWith("STO") -> {
                ChinaCarrierInfo(
                    code = "STO",
                    nameEn = "STO Express",
                    nameZh = "申通快递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Hangzhou Hub",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=$encoded",
                    directCarrierName = "Kuaidi100 / STO"
                )
            }
            num.startsWith("43") || num.startsWith("31") || num.startsWith("12") || num.startsWith("YD") -> {
                ChinaCarrierInfo(
                    code = "YUNDA",
                    nameEn = "Yunda Express",
                    nameZh = "韵达速递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Guangdong Transit Hub",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=$encoded",
                    directCarrierName = "Kuaidi100 / Yunda"
                )
            }
            num.startsWith("JT") || num.startsWith("66") -> {
                ChinaCarrierInfo(
                    code = "JT",
                    nameEn = "J&T Express",
                    nameZh = "极兔速递",
                    domesticType = "China & International Express",
                    defaultOriginHub = "Guangzhou South Hub",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=$encoded",
                    directCarrierName = "Kuaidi100 / J&T"
                )
            }
            num.startsWith("EA") || num.startsWith("CP") || num.startsWith("RR") || num.endsWith("CN") -> {
                ChinaCarrierInfo(
                    code = "EMS",
                    nameEn = "China Post / EMS",
                    nameZh = "中国邮政速递",
                    domesticType = "China Postal Cross-Border",
                    defaultOriginHub = "Guangzhou / Beijing Exchange",
                    directTrackingUrl = "https://t.17track.net/en#nums=$encoded",
                    directCarrierName = "17TRACK / EMS"
                )
            }
            num.startsWith("JD") -> {
                ChinaCarrierInfo(
                    code = "JD",
                    nameEn = "JD Logistics",
                    nameZh = "京东物流",
                    domesticType = "JD Express Logistics",
                    defaultOriginHub = "Guangzhou Hub",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=$encoded",
                    directCarrierName = "Kuaidi100 / JD"
                )
            }
            num.startsWith("DEX") || num.startsWith("DX-") || num.startsWith("AFA") || num.length == 13 -> {
                ChinaCarrierInfo(
                    code = "DEX_CHINA",
                    nameEn = "DEX China Freight",
                    nameZh = "DEX 中国专线",
                    domesticType = "China–Kenya Freight Line",
                    defaultOriginHub = "Guangzhou / HKG Hub",
                    directTrackingUrl = "https://t.17track.net/en#nums=$encoded",
                    directCarrierName = "17TRACK"
                )
            }
            else -> {
                ChinaCarrierInfo(
                    code = "INTERNATIONAL",
                    nameEn = "Global Multi-Carrier",
                    nameZh = "综合跨国货运",
                    domesticType = "Cross-Border Cargo",
                    defaultOriginHub = "Origin Hub",
                    directTrackingUrl = "https://t.17track.net/en#nums=$encoded",
                    directCarrierName = "17TRACK"
                )
            }
        }
    }

    fun defaultManualLookups(trackingNumber: String): Map<String, String> {
        val encoded = encode(trackingNumber)
        return mapOf(
            "17track" to "https://t.17track.net/en#nums=$encoded",
            "parcelsapp" to "https://parcelsapp.com/en/tracking/$encoded"
        )
    }

    /**
     * Builds tracking info strictly from real DEX database records.
     * Never invents fake carrier scan events or hardcoded flight/vessel numbers.
     */
    fun buildChinaTimeline(
        trackingNumber: String,
        localPkg: CargoPackage?
    ): ChinaTrackingTimeline {
        val carrier = detectChinaCarrier(trackingNumber)
        val origin = localPkg?.origin?.takeIf { it.isNotBlank() } ?: carrier.defaultOriginHub
        val destination = localPkg?.effectiveDestination ?: "Nairobi, KE"

        if (localPkg != null) {
            val events = mutableListOf<TrackingEvent>()
            val statusLower = localPkg.status.lowercase().trim()
            val isCollected = statusLower in listOf("collected", "released")
            val isCleared = isCollected || localPkg.isPaid

            if (!localPkg.collected_at.isNullOrBlank()) {
                events.add(
                    TrackingEvent(
                        time = localPkg.collected_at,
                        status = "Collected / released to ${localPkg.consignee.ifBlank { "consignee" }}",
                        location = destination,
                        source = "DEX Warehouse"
                    )
                )
            }
            if (!localPkg.paid_at.isNullOrBlank()) {
                val refPart = localPkg.payment_ref?.takeIf { it.isNotBlank() }?.let { " (Ref: $it)" }.orEmpty()
                events.add(
                    TrackingEvent(
                        time = localPkg.paid_at,
                        status = "Payment verified$refPart",
                        location = destination,
                        source = "DEX Finance"
                    )
                )
            } else if (!localPkg.cleared_at.isNullOrBlank()) {
                events.add(
                    TrackingEvent(
                        time = localPkg.cleared_at,
                        status = "Cleared for release",
                        location = destination,
                        source = "DEX Operations"
                    )
                )
            }
            if (!localPkg.registered_at.isNullOrBlank()) {
                val weightText = localPkg.weight?.takeIf { it > 0 }?.let { " ($it kg)" }.orEmpty()
                events.add(
                    TrackingEvent(
                        time = localPkg.registered_at,
                        status = "Registered in DEX warehouse for ${localPkg.consignee.ifBlank { "client" }}$weightText",
                        location = destination,
                        source = "DEX Warehouse"
                    )
                )
            } else if (!localPkg.imported_at.isNullOrBlank()) {
                events.add(
                    TrackingEvent(
                        time = localPkg.imported_at,
                        status = "Imported into DEX cargo manifest",
                        location = destination,
                        source = "DEX Operations"
                    )
                )
            }

            val currentStep = when {
                isCollected -> 5
                isCleared -> 5
                else -> 5
            }
            val statusBadge = when {
                isCollected -> "RELEASED"
                localPkg.isPaid -> "PAID"
                else -> "AT WAREHOUSE"
            }
            val notice = if (localPkg.isPaid) {
                "This package is in DEX warehouse inventory and marked Paid."
            } else {
                "This package is registered in DEX warehouse inventory and awaiting payment/release."
            }

            return ChinaTrackingTimeline(
                carrier = carrier,
                originCity = origin,
                destinationCity = destination,
                currentStep = currentStep,
                stepTitle = if (localPkg.isPaid) "Paid at Kenya Warehouse" else "Arrived at Kenya Warehouse",
                statusBadge = statusBadge,
                events = events,
                flightDetails = localPkg.mode.ifBlank { null },
                alreadyInKenyaSystem = true,
                systemNotice = notice
            )
        }

        // Not found in DEX warehouse yet — do NOT fabricate fake scan events.
        return ChinaTrackingTimeline(
            carrier = carrier,
            originCity = origin,
            destinationCity = destination,
            currentStep = 1,
            stepTitle = "Not Yet in DEX Warehouse",
            statusBadge = "INBOUND / UNREGISTERED",
            events = emptyList(),
            flightDetails = null,
            alreadyInKenyaSystem = false,
            systemNotice = "This tracking number is not yet registered in the DEX warehouse. Use the live carrier trackers below to view courier scans."
        )
    }
}


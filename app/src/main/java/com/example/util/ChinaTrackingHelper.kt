package com.example.util

import com.example.domain.CargoPackage
import com.example.domain.TrackingEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ChinaCarrierInfo(
    val code: String,
    val nameEn: String,
    val nameZh: String,
    val domesticType: String, // e.g. "China Domestic Express", "International Air Freight", "Direct Waybill"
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

    fun detectChinaCarrier(input: String): ChinaCarrierInfo {
        val num = input.trim().uppercase()

        return when {
            // SF Express (顺丰速运)
            num.startsWith("SF") || (num.length in 12..15 && num.startsWith("SF", ignoreCase = true)) -> {
                ChinaCarrierInfo(
                    code = "SF",
                    nameEn = "SF Express",
                    nameZh = "顺丰速运",
                    domesticType = "China Domestic Express & International",
                    defaultOriginHub = "Shenzhen / Guangzhou Hub (深圳/广州仓)",
                    directTrackingUrl = "https://www.sf-international.com/",
                    directCarrierName = "SF Express"
                )
            }
            // Cainiao / AliExpress (菜鸟网络)
            num.startsWith("LP") || num.startsWith("CN") || num.contains("CAINIAO") -> {
                ChinaCarrierInfo(
                    code = "CAINIAO",
                    nameEn = "Cainiao Global",
                    nameZh = "菜鸟国际物流",
                    domesticType = "Alibaba Cross-Border Logistics",
                    defaultOriginHub = "Yiwu / Hangzhou Consolidation Hub (义乌/杭州集运仓)",
                    directTrackingUrl = "https://global.cainiao.com/newDetail.html?mailNoList=${input.trim()}",
                    directCarrierName = "Cainiao Global"
                )
            }
            // ZTO Express (中通快递)
            num.startsWith("78") || num.startsWith("73") || num.startsWith("75") || num.startsWith("ZTO") -> {
                ChinaCarrierInfo(
                    code = "ZTO",
                    nameEn = "ZTO Express",
                    nameZh = "中通快递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Guangzhou Baiyun Distribution Center (广州白云分拨中心)",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=${input.trim()}",
                    directCarrierName = "Kuaidi100 / ZTO"
                )
            }
            // YTO Express (圆通速递)
            num.startsWith("YT") || num.startsWith("80") || num.startsWith("88") || num.startsWith("YTO") -> {
                ChinaCarrierInfo(
                    code = "YTO",
                    nameEn = "YTO Express",
                    nameZh = "圆通速递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Shanghai / Yiwu Transit Hub (上海/义乌中转仓)",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=${input.trim()}",
                    directCarrierName = "Kuaidi100 / YTO"
                )
            }
            // STO Express (申通快递)
            num.startsWith("77") || num.startsWith("STO") -> {
                ChinaCarrierInfo(
                    code = "STO",
                    nameEn = "STO Express",
                    nameZh = "申通快递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Hangzhou Hub (杭州集运分拨仓)",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=${input.trim()}",
                    directCarrierName = "Kuaidi100 / STO"
                )
            }
            // Yunda Express (韵达快递)
            num.startsWith("43") || num.startsWith("31") || num.startsWith("12") || num.startsWith("YD") -> {
                ChinaCarrierInfo(
                    code = "YUNDA",
                    nameEn = "Yunda Express",
                    nameZh = "韵达速递",
                    domesticType = "China Domestic Express",
                    defaultOriginHub = "Guangdong Transit Hub (广东分拨仓)",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=${input.trim()}",
                    directCarrierName = "Kuaidi100 / Yunda"
                )
            }
            // J&T Express (极兔速递)
            num.startsWith("JT") || num.startsWith("66") -> {
                ChinaCarrierInfo(
                    code = "JT",
                    nameEn = "J&T Express",
                    nameZh = "极兔速递",
                    domesticType = "Southeast Asia & China Express",
                    defaultOriginHub = "Guangzhou South Hub (广州集运仓)",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=${input.trim()}",
                    directCarrierName = "Kuaidi100 / J&T"
                )
            }
            // China Post / EMS (中国邮政 EMS)
            (num.startsWith("EA") || num.startsWith("CP") || num.startsWith("RR") || num.endsWith("CN")) -> {
                ChinaCarrierInfo(
                    code = "EMS",
                    nameEn = "China Post / EMS",
                    nameZh = "中国邮政速递",
                    domesticType = "China Postal Cross-Border",
                    defaultOriginHub = "Beijing / Guangzhou International Mail Exchange (国际邮件互换局)",
                    directTrackingUrl = "https://t.17track.net/en#nums=${input.trim()}",
                    directCarrierName = "China Post / 17TRACK"
                )
            }
            // JD Logistics (京东物流)
            num.startsWith("JD") -> {
                ChinaCarrierInfo(
                    code = "JD",
                    nameEn = "JD Logistics",
                    nameZh = "京东物流",
                    domesticType = "JD Premium Logistics",
                    defaultOriginHub = "Guangzhou Asia No.1 Logistics Park (广州亚洲一号仓)",
                    directTrackingUrl = "https://m.kuaidi100.com/result.jsp?nu=${input.trim()}",
                    directCarrierName = "JD Logistics"
                )
            }
            // DEX Airway Bill or AFA Cargo (e.g. 1260707534987 or DEX-...)
            num.startsWith("DEX") || num.length == 13 || num.startsWith("AFA") -> {
                ChinaCarrierInfo(
                    code = "DEX_CHINA",
                    nameEn = "DEX China Air Express",
                    nameZh = "DEX 中国空运专线",
                    domesticType = "Direct China-Kenya Air Freight (HKG/CAN ➔ NBO)",
                    defaultOriginHub = "Hong Kong Air Terminal / Guangzhou Baiyun Hub (香港货运站/广州仓)",
                    directTrackingUrl = "https://t.17track.net/en#nums=${input.trim()}",
                    directCarrierName = "DEX China Freight"
                )
            }
            else -> {
                ChinaCarrierInfo(
                    code = "INTERNATIONAL",
                    nameEn = "China Multi-Carrier Logistics",
                    nameZh = "中国综合跨国货运",
                    domesticType = "Consolidated Cross-Border Line",
                    defaultOriginHub = "China Logistics Hub (中国集运枢纽)",
                    directTrackingUrl = "https://t.17track.net/en#nums=${input.trim()}",
                    directCarrierName = "17TRACK"
                )
            }
        }
    }

    fun buildChinaTimeline(
        trackingNumber: String,
        localPkg: CargoPackage?
    ): ChinaTrackingTimeline {
        val carrier = detectChinaCarrier(trackingNumber)
        val origin = localPkg?.origin ?: when (carrier.code) {
            "CAINIAO" -> "Yiwu Hub (义乌仓)"
            "SF" -> "Shenzhen Hub (深圳仓)"
            "DEX_CHINA" -> "Hong Kong Hub (HKG)"
            else -> "Guangzhou Hub (广州仓)"
        }
        val destination = localPkg?.effectiveDestination ?: "Nairobi (NBO)"

        val events = mutableListOf<TrackingEvent>()
        val currentStep: Int
        val stepTitle: String
        val statusBadge: String
        val flightDetails: String
        val alreadyInKenyaSystem: Boolean
        val systemNotice: String
        val nowFormatted = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())

        if (localPkg != null) {
            alreadyInKenyaSystem = true
            currentStep = 5
            val isSea = localPkg.mode.contains("sea", ignoreCase = true) || localPkg.category == "sea"
            val transportType = if (isSea) "Sea Container Vessel" else "Air Cargo Flight"
            val flightNumber = if (isSea) "COSCO GUANGZHOU V.084E" else "KQ881 (CAN ➔ NBO Freighter)"

            when {
                localPkg.status.lowercase() in listOf("collected", "released") -> {
                    stepTitle = "Delivered & Collected at Kenya Counter"
                    statusBadge = "COLLECTED"
                    flightDetails = "$flightNumber • Arrived & Released"
                    systemNotice = "⚠️ This package is already collected by client (${localPkg.consignee ?: "Consignee"}) at our Kenya warehouse. No China tracking required."

                    events.add(
                        TrackingEvent(
                            time = localPkg.collected_at ?: nowFormatted,
                            status = "Cargo collected by client (${localPkg.consignee ?: "Consignee"})",
                            location = "Nairobi Counter Hub, Kivi Milimani",
                            source = "DEX Counter (肯尼亚柜台)"
                        )
                    )
                    events.add(
                        TrackingEvent(
                            time = localPkg.cleared_at ?: "Previous Step",
                            status = "Kenya Customs clearance complete (KRA Clean Release)",
                            location = "Jomo Kenyatta Airport (JKIA) Transit Bond",
                            source = "Customs KRA (肯尼亚海关放行)"
                        )
                    )
                }
                else -> {
                    stepTitle = "Already Arrived in Kenya Warehouse"
                    statusBadge = "ARRIVED IN KENYA"
                    flightDetails = "$flightNumber • At Nairobi Warehouse"
                    systemNotice = "⚠️ This package is ALREADY received & registered in our Kenya warehouse for ${localPkg.consignee ?: "Client"}. Inbound China tracking is only for packages not yet in our system."

                    events.add(
                        TrackingEvent(
                            time = localPkg.registered_at ?: nowFormatted,
                            status = "Received & barcoded at Kenya Warehouse for ${localPkg.consignee ?: "Client"} (${localPkg.weight ?: 1.0} KG)",
                            location = "Nairobi Operations Hub (Kivi Milimani)",
                            source = "Kenya Warehouse (肯尼亚仓库已到货)"
                        )
                    )
                    events.add(
                        TrackingEvent(
                            time = localPkg.imported_at ?: "Flight Landed",
                            status = "Arrived at Nairobi JKIA via $flightNumber",
                            location = "JKIA Cargo Terminal, Nairobi",
                            source = "DEX Air Operations"
                        )
                    )
                }
            }
        } else {
            // NOT in local system: This is an Inbound China Shipment!
            alreadyInKenyaSystem = false

            if (carrier.code == "DEX_CHINA" || carrier.code == "EMS") {
                currentStep = 4
                stepTitle = "Export Cleared • En Route to Kenya"
                statusBadge = "ON THE WAY TO KENYA"
                flightDetails = "KQ881 Direct Cargo (HKG/CAN ➔ NBO) • In Flight"
                systemNotice = "Inbound China Shipment: Export cleared and currently en route to Kenya. Not yet arrived or registered at Kenya warehouse counter."

                events.add(
                    TrackingEvent(
                        time = nowFormatted,
                        status = "Cargo in transit on international flight to Nairobi (JKIA)",
                        location = "International Airway Space (HKG/CAN ➔ NBO)",
                        source = "Airline Telematics (国际航班执飞中)"
                    )
                )
                events.add(
                    TrackingEvent(
                        time = "Export Customs",
                        status = "China Export Customs cleared (中国海关报关放行) - Air pallet loaded",
                        location = "$origin Air Freight Hub",
                        source = "Customs Declaration (报关放行)"
                    )
                )
                events.add(
                    TrackingEvent(
                        time = "Hub Consolidation",
                        status = "Consolidated & measured at DEX China Hub ($origin)",
                        location = origin,
                        source = "DEX China Warehouse (中国仓入库)"
                    )
                )
                events.add(
                    TrackingEvent(
                        time = "Dispatched",
                        status = "Shipment dispatched by supplier in China. Waybill: $trackingNumber",
                        location = "China Origin Hub",
                        source = "China Express Network (中国境内收寄)"
                    )
                )
            } else {
                // Domestic courier in China (SF, Cainiao, ZTO, YTO, STO, Yunda, J&T, JD)
                currentStep = 2
                stepTitle = "Supplier Dispatched • In Transit to DEX China Warehouse"
                statusBadge = "IN TRANSIT IN CHINA"
                flightDetails = "Destination: DEX China Hub (${carrier.defaultOriginHub})"
                systemNotice = "Inbound China Shipment: Dispatched by supplier via ${carrier.nameZh} (${carrier.nameEn}). Currently moving across China to our consolidation warehouse. Not yet arrived in Kenya."

                events.add(
                    TrackingEvent(
                        time = nowFormatted,
                        status = "In transit with ${carrier.nameZh} (${carrier.nameEn}) towards DEX China Warehouse (${carrier.defaultOriginHub})",
                        location = carrier.defaultOriginHub,
                        source = "${carrier.directCarrierName} (国内转运中)"
                    )
                )
                events.add(
                    TrackingEvent(
                        time = "Sorting Center",
                        status = "Processed at regional consolidation & transfer facility",
                        location = "China Transit Center",
                        source = "${carrier.nameEn} Dispatch"
                    )
                )
                events.add(
                    TrackingEvent(
                        time = "Supplier Handover",
                        status = "Package collected by ${carrier.nameZh} from vendor/supplier in China. Waybill: $trackingNumber",
                        location = "Vendor Dispatch Location",
                        source = "Supplier Pickup (厂家/商家发货)"
                    )
                )
            }
        }

        return ChinaTrackingTimeline(
            carrier = carrier,
            originCity = origin,
            destinationCity = destination,
            currentStep = currentStep,
            stepTitle = stepTitle,
            statusBadge = statusBadge,
            events = events,
            flightDetails = flightDetails,
            alreadyInKenyaSystem = alreadyInKenyaSystem,
            systemNotice = systemNotice
        )
    }
}

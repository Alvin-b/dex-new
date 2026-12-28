package com.example.domain

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

object PackageStatusHelper {
    const val STATUS_UNPAID = "Unpaid"
    const val STATUS_PAID = "Paid"
    const val STATUS_PART_PAID = "Part paid"
    const val STATUS_INVOICE = "Invoice"
    const val STATUS_RELEASED = "Released"

    const val PAY_UNPAID = "unpaid"
    const val PAY_PART_PAID = "part_paid"
    const val PAY_PAID = "paid"
    const val PAY_INVOICE = "invoice"

    private val paidStatuses = setOf("paid", "cleared", "collected", "released")
    private val releasedStatuses = setOf("collected", "released")

    /** Mirrors desktop packagePaymentStatus(): a stored payment_status wins. */
    fun normalizePaymentStatus(raw: String?): String? {
        val s = raw?.lowercase()?.trim()?.replace(" ", "_")?.replace("-", "_") ?: return null
        return if (s in setOf(PAY_UNPAID, PAY_PART_PAID, PAY_PAID, PAY_INVOICE)) s else null
    }

    fun paymentStatusOf(paymentStatus: String?, status: String?, paidAt: String?): String {
        normalizePaymentStatus(paymentStatus)?.let { return it }
        val legacy = status?.lowercase()?.trim() ?: ""
        if (!paidAt.isNullOrBlank() || legacy in paidStatuses) return PAY_PAID
        return PAY_UNPAID
    }

    /** Mirrors desktop packageIsReleased(): collected_at or collected/released status. */
    fun isReleasedOf(status: String?, collectedAt: String?): Boolean =
        !collectedAt.isNullOrBlank() || (status?.lowercase()?.trim() in releasedStatuses)

    /**
     * Mirrors the desktop roadmap rule: paid/cleared packages count as released
     * for dashboard metrics and Overstayed exclusion. Physical handover is
     * separate (see isReleasedOf / canBeCollected).
     */
    fun countsAsReleasedOf(
        paymentStatus: String?,
        status: String?,
        paidAt: String?,
        clearedAt: String?,
        collectedAt: String?
    ): Boolean {
        if (paymentStatusOf(paymentStatus, status, paidAt) == PAY_PAID) return true
        if (isReleasedOf(status, collectedAt)) return true
        if (status?.lowercase()?.trim() in paidStatuses) return true
        return !clearedAt.isNullOrBlank()
    }

    fun waitingSinceOf(
        registeredAt: String?,
        importedAt: String?,
        arrivedAt: String?,
        createdAt: String?,
        clearedAt: String?
    ): String? = listOfNotNull(registeredAt, importedAt, arrivedAt, createdAt, clearedAt)
        .firstOrNull { it.isNotBlank() }

    fun daysWaitingSince(iso: String?, nowMs: Long = System.currentTimeMillis()): Int {
        val t = parseIsoMs(iso) ?: return 0
        return maxOf(0L, (nowMs - t) / 86_400_000L).toInt()
    }

    fun parseIsoMs(iso: String?): Long? {
        val value = iso?.trim().takeIf { !it.isNullOrBlank() } ?: return null
        val utc = java.util.TimeZone.getTimeZone("UTC")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd"
        )
        for (pattern in patterns) {
            try {
                val fmt = java.text.SimpleDateFormat(pattern, java.util.Locale.US)
                fmt.timeZone = utc
                fmt.isLenient = false
                return fmt.parse(value)?.time
            } catch (_: Throwable) {
            }
        }
        return null
    }

    fun paymentLabel(paymentStatus: String): String = when (paymentStatus) {
        PAY_PART_PAID -> STATUS_PART_PAID
        PAY_PAID -> STATUS_PAID
        PAY_INVOICE -> STATUS_INVOICE
        else -> STATUS_UNPAID
    }

    /** Legacy string-only mapping kept for call sites that only have a status. */
    fun toDisplayStatus(rawStatus: String?): String {
        val s = rawStatus?.lowercase()?.trim() ?: ""
        return when (s) {
            "cleared", "collected", "released", "paid" -> STATUS_PAID
            else -> STATUS_UNPAID
        }
    }

    fun toBackendStatus(displayStatus: String): String = when (displayStatus.lowercase().trim()) {
        "paid" -> PAY_PAID
        "part paid", "part_paid" -> PAY_PART_PAID
        "invoice" -> PAY_INVOICE
        else -> PAY_UNPAID
    }
}

@JsonClass(generateAdapter = true)
data class UserSession(
    val id: String,
    val name: String,
    val email: String,
    val role: UserRole,
    val accessToken: String,
    val refreshToken: String? = null,
    /** employees.id for this user (permission + package-ownership lookups). */
    val employeeId: String = ""
)

@JsonClass(generateAdapter = true)
data class CargoPackage(
    @Json(name = "id") val id: String,
    @Json(name = "tracking_number") val tracking_number: String = "",
    @Json(name = "consignee") val consignee: String = "",
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "origin") val origin: String? = null,
    @Json(name = "dest") val dest: String? = null,
    @Json(name = "destination") val destinationField: String? = null,
    @Json(name = "descr") val descr: String? = null,
    @Json(name = "description") val descriptionField: String? = null,
    @Json(name = "mode") val mode: String = "Air Freight",
    @Json(name = "cargo_category") val cargo_category: String? = "general",
    @Json(name = "pcs") val pcs: Int? = 1,
    @Json(name = "weight") val weight: Double? = 0.0,
    @Json(name = "volume_cbm") val volume_cbm: Double? = 0.0,
    @Json(name = "cost") val cost: Double? = 0.0,
    @Json(name = "sales_rep") val sales_rep: String? = null,
    @Json(name = "status") val status: String = "registered",
    @Json(name = "registered_at") val registered_at: String? = null,
    @Json(name = "imported_at") val imported_at: String? = null,
    @Json(name = "paid_at") val paid_at: String? = null,
    @Json(name = "cleared_at") val cleared_at: String? = null,
    @Json(name = "collected_at") val collected_at: String? = null,
    @Json(name = "payment_method") val payment_method: String? = null,
    @Json(name = "payment_ref") val payment_ref: String? = null,
    @Json(name = "manifest_id") val manifest_id: String? = null,
    @Json(name = "manifest_name") val manifest_name: String? = null,
    @Json(name = "warehouse_receipt") val warehouse_receipt: String? = null,
    @Json(name = "warehouse_receipt_number") val warehouse_receipt_number: String? = null,
    @Json(name = "unit_price_usd") val unit_price_usd: Double? = null,
    @Json(name = "total_price_rmb") val total_price_rmb: Double? = null,
    @Json(name = "total_price_usd") val total_price_usd: Double? = null,
    @Json(name = "total_price_kes") val total_price_kes: Double? = null,
    @Json(name = "payment_mode") val payment_mode: String? = null,
    @Json(name = "billing_formula") val billing_formula: String? = null,
    @Json(name = "billing_amount") val billing_amount: Double? = null,
    @Json(name = "billing_currency") val billing_currency: String? = null,
    @Json(name = "billing_rate") val billing_rate: Double? = null,
    @Json(name = "billing_total_cbm") val billing_total_cbm: Double? = null,
    @Json(name = "item_description") val item_description: String? = null,
    @Json(name = "container_position") val container_position: String? = null,
    @Json(name = "date_and_signature") val date_and_signature: String? = null,
    @Json(name = "manifest_data") val manifest_data: Map<String, Any?>? = null,
    @Json(name = "cargo_lines") val cargo_lines: List<ManifestCargoLine>? = null,
    @Json(name = "payment_status") val payment_status: String? = null,
    @Json(name = "commission_employee_id") val commission_employee_id: String? = null,
    @Json(name = "location") val location: String? = null,
    @Json(name = "warehouse_location") val warehouse_location: String? = null,
    @Json(name = "assigned_to") val assigned_to: String? = null,
    @Json(name = "registered_by") val registered_by: String? = null,
    @Json(name = "arrived_at") val arrived_at: String? = null,
    @Json(name = "created_at") val created_at: String? = null,
    @Json(name = "updated_at") val updated_at: String? = null,
    @Json(name = "chargeable_weight") val chargeable_weight: Double? = null
) {
    val effectiveWarehouseReceipt: String?
        get() = warehouse_receipt ?: warehouse_receipt_number ?: (manifest_data?.get("warehouse_receipt_number") as? String)

    val effectiveBillingFormula: String?
        get() = billing_formula ?: (manifest_data?.get("billing_formula") as? String)

    val effectiveBillingAmount: Double?
        get() = billing_amount ?: (manifest_data?.get("billing_amount") as? Number)?.toDouble()

    val effectiveBillingCurrency: String?
        get() = billing_currency ?: (manifest_data?.get("billing_currency") as? String)

    val effectiveBillingRate: Double?
        get() = billing_rate ?: (manifest_data?.get("billing_rate") as? Number)?.toDouble()

    val effectiveBillingTotalCbm: Double?
        get() = billing_total_cbm ?: (manifest_data?.get("billing_total_cbm") as? Number)?.toDouble()

    val effectiveContainerPosition: String?
        get() = container_position ?: (manifest_data?.get("container_position") as? String)

    val effectiveDateAndSignature: String?
        get() = date_and_signature ?: (manifest_data?.get("date_and_signature") as? String)

    val effectiveCargoLines: List<ManifestCargoLine>
        get() {
            if (!cargo_lines.isNullOrEmpty()) return cargo_lines
            val linesRaw = manifest_data?.get("line_items") as? List<*>
            if (!linesRaw.isNullOrEmpty()) {
                return linesRaw.mapNotNull { item ->
                    val map = item as? Map<*, *> ?: return@mapNotNull null
                    ManifestCargoLine(
                        warehouse_receipt = map["warehouse_receipt"] as? String ?: map["warehouse_receipt_number"] as? String,
                        warehouseReceiptNumberField = map["warehouse_receipt_number"] as? String,
                        receipt_number = map["receipt_number"] as? String,
                        descriptionField = map["description"] as? String,
                        item_description = map["item_description"] as? String,
                        pcs = (map["pcs"] as? Number)?.toDouble(),
                        weight = (map["weight"] as? Number)?.toDouble(),
                        cbm = (map["cbm"] as? Number)?.toDouble() ?: (map["volume_cbm"] as? Number)?.toDouble(),
                        volume_cbm = (map["volume_cbm"] as? Number)?.toDouble(),
                        container_position = map["container_position"] as? String,
                        source_values = (map["source_values"] as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value.toString() }
                    )
                }
            }
            return emptyList()
        }

    val child_packages: List<ManifestCargoLine>?
        get() = if (effectiveCargoLines.isNotEmpty()) effectiveCargoLines else null

    val trackingNumber: String
        get() = tracking_number.ifEmpty { id }

    val effectiveDestination: String
        get() = dest ?: destinationField ?: "Nairobi, KE"

    val effectiveDescription: String
        get() = descriptionField ?: descr ?: item_description ?: "General Cargo"

    val category: String
        get() = (cargo_category ?: "general").lowercase()

    val pieces: Int
        get() = pcs ?: 1

    val cbm: Double
        get() = volume_cbm ?: 0.0

    val displayStatus: String
        get() = if (isReleased) PackageStatusHelper.STATUS_RELEASED
        else PackageStatusHelper.paymentLabel(paymentStatus)

    /** Normalized payment state: unpaid / part_paid / paid / invoice. */
    val paymentStatus: String
        get() = PackageStatusHelper.paymentStatusOf(payment_status, status, paid_at)

    /** Physically handed over: collected_at set, or status collected/released. */
    val isReleased: Boolean
        get() = PackageStatusHelper.isReleasedOf(status, collected_at)

    /** Desktop isPaidPackage: fully paid, or already handed over. */
    val isPaid: Boolean
        get() = paymentStatus == PackageStatusHelper.PAY_PAID || isReleased

    /** Paid/cleared counts as released for dashboard metrics and Overstayed exclusion. */
    val countsAsReleased: Boolean
        get() = PackageStatusHelper.countsAsReleasedOf(payment_status, status, paid_at, cleared_at, collected_at)

    /** Kept for dashboard/finance call sites: now means countsAsReleased. */
    val isClearedOrBeyond: Boolean
        get() = countsAsReleased

    /** Ready for physical handover: fully paid but not yet collected. */
    val canBeCollected: Boolean
        get() = paymentStatus == PackageStatusHelper.PAY_PAID && !isReleased

    val effectiveLocation: String?
        get() = location?.takeIf { it.isNotBlank() } ?: warehouse_location?.takeIf { it.isNotBlank() }

    val waitingSince: String?
        get() = PackageStatusHelper.waitingSinceOf(registered_at, imported_at, arrived_at, created_at, cleared_at)

    val daysWaiting: Int
        get() = PackageStatusHelper.daysWaitingSince(waitingSince)

    /** Employee accountable for follow-up (desktop followOwner order). */
    val followOwnerRef: String?
        get() = commission_employee_id?.takeIf { it.isNotBlank() }
            ?: sales_rep?.takeIf { it.isNotBlank() }
            ?: assigned_to?.takeIf { it.isNotBlank() }
            ?: registered_by?.takeIf { it.isNotBlank() }

    val salesRep: String?
        get() = sales_rep

    val cargoLinesCount: Int
        get() = cargo_lines?.size ?: 0

    val isSeaGroup: Boolean
        get() = (category == "sea" || mode.contains("sea", ignoreCase = true)) && !cargo_lines.isNullOrEmpty()
}

@JsonClass(generateAdapter = true)
data class TrackingEvent(
    @Json(name = "time") val time: String? = null,
    @Json(name = "status") val status: String = "",
    @Json(name = "location") val location: String? = null,
    @Json(name = "source") val source: String = "DEX Hub"
)

@JsonClass(generateAdapter = true)
data class TrackingResponse(
    @Json(name = "trackingNumber") val trackingNumber: String = "",
    @Json(name = "foundInSystem") val foundInSystem: Boolean = false,
    @Json(name = "found_in_dex") val found_in_dex: Boolean? = null,
    @Json(name = "latestStatus") val latestStatus: String? = null,
    @Json(name = "events") val events: List<TrackingEvent> = emptyList(),
    @Json(name = "provider") val provider: String? = null,
    @Json(name = "externalCarrier") val externalCarrier: String? = null,
    @Json(name = "internalTimeline") val internalTimeline: List<TrackingEvent> = emptyList(),
    @Json(name = "externalTimeline") val externalTimeline: List<TrackingEvent> = emptyList(),
    @Json(name = "chinaCarrierEn") val chinaCarrierEn: String? = null,
    @Json(name = "chinaCarrierZh") val chinaCarrierZh: String? = null,
    @Json(name = "originWarehouse") val originWarehouse: String? = null,
    @Json(name = "destinationCity") val destinationCity: String? = null,
    @Json(name = "consignee") val consignee: String? = null,
    @Json(name = "weightKg") val weightKg: Double? = null,
    @Json(name = "volumeCbm") val volumeCbm: Double? = null,
    @Json(name = "pieces") val pieces: Int? = null,
    @Json(name = "mode") val mode: String? = null,
    @Json(name = "costKes") val costKes: Double? = null,
    @Json(name = "isPaid") val isPaid: Boolean = false,
    @Json(name = "flightDetails") val flightDetails: String? = null,
    @Json(name = "progressStep") val progressStep: Int = 1,
    @Json(name = "stepTitle") val stepTitle: String? = null,
    @Json(name = "directCarrierUrl") val directCarrierUrl: String? = null,
    @Json(name = "alreadyInKenyaSystem") val alreadyInKenyaSystem: Boolean = false,
    @Json(name = "systemNotice") val systemNotice: String? = null,
    @Json(name = "manual_lookup") val manual_lookup: Map<String, String>? = null
) {
    val isFoundInDex: Boolean
        get() = found_in_dex == true || foundInSystem || alreadyInKenyaSystem
}

@JsonClass(generateAdapter = true)
data class PaymentNotification(
    @Json(name = "id") val id: String = "",
    @Json(name = "notification_number") val notification_number: String? = null,
    @Json(name = "evidence_type") val evidence_type: String? = "IMAGE_AND_TEXT",
    @Json(name = "image_url") val image_url: String? = null,
    @Json(name = "text_content") val text_content: String? = null,
    @Json(name = "uploaded_by") val uploaded_by: String? = null,
    @Json(name = "uploaded_at") val uploaded_at: String? = null,
    @Json(name = "status") val status: String = "PENDING",
    @Json(name = "mpesa_receipt") val mpesa_receipt: String? = null,
    @Json(name = "result_code") val result_code: String? = null,
    @Json(name = "result_desc") val result_desc: String? = null,
    @Json(name = "amount") val amount: Double? = null,
    @Json(name = "sender_phone") val sender_phone: String? = null,
    @Json(name = "note") val note: String? = null,
    @Json(name = "evidence_kind") val evidence_kind: String? = null,
    @Json(name = "has_image") val has_image: Boolean? = null,
    @Json(name = "linked_package_ids") val linked_package_ids: List<String>? = null,
    @Json(name = "linked_packages") val linked_packages: List<String>? = null
) {
    val displayHasImage: Boolean
        get() = has_image == true || !image_url.isNullOrBlank()
}

@JsonClass(generateAdapter = true)
data class PaymentEvidenceDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "notification_number") val notification_number: String? = null,
    @Json(name = "has_image") val has_image: Boolean = false,
    @Json(name = "has_text") val has_text: Boolean = false,
    @Json(name = "evidence_url") val evidence_url: String? = null,
    @Json(name = "note") val note: String? = null,
    @Json(name = "evidence_kind") val evidence_kind: String? = null,
    @Json(name = "text_content") val text_content: String? = null,
    @Json(name = "status") val status: String? = null
)

@JsonClass(generateAdapter = true)
data class PaymentEvidenceEnvelope(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "notification") val notification: PaymentEvidenceDto? = null,
    @Json(name = "evidence") val evidence: PaymentEvidenceDto? = null,
    @Json(name = "id") val id: String? = null,
    @Json(name = "evidence_url") val evidence_url: String? = null,
    @Json(name = "text_content") val text_content: String? = null,
    @Json(name = "status") val status: String? = null
) {
    val resolvedUrl: String?
        get() = evidence?.evidence_url ?: notification?.evidence_url ?: evidence_url

    val hasImage: Boolean
        get() = evidence?.has_image == true || notification?.has_image == true || !resolvedUrl.isNullOrBlank()

    val resolvedNote: String?
        get() = evidence?.note ?: notification?.note

    val resolvedTextContent: String?
        get() = evidence?.text_content ?: notification?.text_content ?: text_content

    val resolvedKind: String?
        get() = evidence?.evidence_kind ?: notification?.evidence_kind
}

typealias PaymentEvidenceResponse = PaymentEvidenceEnvelope

@JsonClass(generateAdapter = true)
data class PaymentAllocation(
    @Json(name = "package_id") val package_id: String,
    @Json(name = "amount") val amount: Double? = null
)

@JsonClass(generateAdapter = true)
data class LinkPaymentRequest(
    @Json(name = "payment_notification_id") val payment_notification_id: String,
    @Json(name = "allocations") val allocations: List<PaymentAllocation>
)

@JsonClass(generateAdapter = true)
data class MarkPaidRequest(
    @Json(name = "payment_method") val payment_method: String = "cash",
    @Json(name = "payment_reference") val payment_reference: String? = null,
    @Json(name = "note") val note: String? = null,
    @Json(name = "amount") val amount: Double? = null
)

@JsonClass(generateAdapter = true)
data class Commission(
    @Json(name = "id") val id: String,
    @Json(name = "package_id") val package_id: String? = null,
    @Json(name = "tracking_number") val tracking_number: String? = null,
    @Json(name = "employee_id") val employee_id: String? = null,
    @Json(name = "employee_name") val employee_name: String? = null,
    @Json(name = "role") val role: String? = null,
    @Json(name = "amount") val amount: Double? = 0.0,
    @Json(name = "status") val status: String? = "PENDING",
    @Json(name = "created_at") val created_at: String? = null
)

@JsonClass(generateAdapter = true)
data class RevenueSummary(
    @Json(name = "this_month_packages") val thisMonthPackages: Int = 0,
    @Json(name = "this_month_cleared") val thisMonthCleared: Int = 0,
    @Json(name = "pending_payments") val pendingPayments: Int = 0,
    @Json(name = "total_revenue") val totalRevenue: Double = 0.0,
    @Json(name = "cleared_released_value") val clearedReleasedValue: Double = 0.0,
    @Json(name = "outstanding_value") val outstandingValue: Double = 0.0,
    @Json(name = "active_staff") val activeStaff: Int = 0,
    @Json(name = "employee_commissions") val employeeCommissions: List<EmployeeCommissionSummary> = emptyList()
)

@JsonClass(generateAdapter = true)
data class EmployeeCommissionSummary(
    @Json(name = "employee_name") val employeeName: String = "",
    @Json(name = "role") val role: String = "",
    @Json(name = "amount") val amount: Double = 0.0,
    @Json(name = "count") val count: Int = 0
)

@JsonClass(generateAdapter = true)
data class ManifestCargoLine(
    @Json(name = "warehouse_receipt") val warehouse_receipt: String? = null,
    @Json(name = "warehouse_receipt_number") val warehouseReceiptNumberField: String? = null,
    @Json(name = "receipt_number") val receipt_number: String? = null,
    @Json(name = "description") val descriptionField: String? = null,
    @Json(name = "item_description") val item_description: String? = null,
    @Json(name = "pcs") val pcs: Double? = null,
    @Json(name = "weight") val weight: Double? = null,
    @Json(name = "cbm") val cbm: Double? = null,
    @Json(name = "volume_cbm") val volume_cbm: Double? = null,
    @Json(name = "container_position") val container_position: String? = null,
    @Json(name = "source_values") val source_values: Map<String, String>? = null,
    @Json(name = "sourceValues") val sourceValuesField: Map<String, String>? = null
) {
    val warehouseReceiptNumber: String? get() = warehouse_receipt ?: warehouseReceiptNumberField ?: receipt_number
    val description: String? get() = descriptionField ?: item_description
    val volumeCbm: Double? get() = cbm ?: volume_cbm
    val sourceValues: Map<String, String> get() = sourceValuesField ?: source_values ?: emptyMap()

    val displayReceipt: String get() = warehouseReceiptNumber ?: "Not provided"
    val displayPcs: Int get() = pcs?.toInt() ?: 1
    val displayWeight: Double get() = weight ?: 0.0
    val displayCbm: Double get() = volumeCbm ?: 0.0
    val displayDescription: String get() = description ?: "Not provided"
    val displayPosition: String get() = container_position ?: "Not provided"
}

typealias CargoPackageLine = ManifestCargoLine

@JsonClass(generateAdapter = true)
data class PackageDetails(
    val id: String,
    val trackingNumber: String?,
    val consignee: String?,
    val phone: String?,
    val cargoCategory: String?,
    val freightType: String?,
    val status: String?,
    val pcs: Int?,
    val weight: Double?,
    val volumeCbm: Double?,
    val unitPriceUsd: Double?,
    val totalPriceRmb: Double?,
    val totalPriceUsd: Double?,
    val totalPriceKes: Double?,
    val warehouseReceiptNumber: String?,
    val containerPosition: String?,
    val billingFormula: String?,
    val billingAmount: Double?,
    val billingCurrency: String?,
    val billingRate: Double?,
    val billingTotalCbm: Double?,
    val manifestLines: List<ManifestCargoLine> = emptyList(),
    val paymentReference: String? = null,
    val paymentMethod: String? = null,
    val paidAt: String? = null,
    val registeredAt: String? = null,
    val manifestName: String? = null,
    val origin: String? = null,
    val destination: String? = null,
    val description: String? = null,
    val salesRep: String? = null,
    val paymentMode: String? = null,
    val dateAndSignature: String? = null,
    val paymentNotificationId: String? = null,
    /** Normalized payment state (unpaid/part_paid/paid/invoice). */
    val paymentStatus: String = PackageStatusHelper.PAY_UNPAID,
    /** Physically handed over (collected_at set). */
    val isReleased: Boolean = false
)




@JsonClass(generateAdapter = true)
data class Employee(
    @Json(name = "id") val id: String = "",
    @Json(name = "user_id") val userId: String? = null,
    @Json(name = "employee_code") val employeeCode: String = "",
    @Json(name = "full_name") val fullName: String = "",
    @Json(name = "email") val email: String? = null,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "role") val role: String = "",
    @Json(name = "commission_percentage") val commissionPercentage: Double = 0.0,
    @Json(name = "is_active") val isActive: Boolean = true,
    @Json(name = "created_at") val createdAt: String? = null
) {
    val name: String get() = fullName.ifBlank { email ?: employeeCode.ifBlank { "Staff" } }
    val displayCode: String get() = employeeCode.ifBlank { "EMP" }
}

@JsonClass(generateAdapter = true)
data class EmployeeListResponse(
    @Json(name = "employees") val employees: List<Employee> = emptyList()
)

@JsonClass(generateAdapter = true)
data class EmployeeResponse(
    @Json(name = "employee") val employee: Employee? = null
)

@JsonClass(generateAdapter = true)
data class CreateEmployeeRequest(
    @Json(name = "full_name") val fullName: String,
    @Json(name = "email") val email: String,
    @Json(name = "password") val password: String,
    @Json(name = "phone") val phone: String? = null,
    @Json(name = "role") val role: String,
    @Json(name = "commission_percentage") val commissionPercentage: Double = 0.0
)

@JsonClass(generateAdapter = true)
data class SetActiveRequest(
    @Json(name = "employee_id") val employeeId: String,
    @Json(name = "is_active") val isActive: Boolean
)

@JsonClass(generateAdapter = true)
data class DeleteEmployeeRequest(
    @Json(name = "employee_id") val employeeId: String
)

@JsonClass(generateAdapter = true)
data class DeleteEmployeeResponse(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "deleted") val deleted: Map<String, Any?>? = null
)

@JsonClass(generateAdapter = true)
data class ApiErrorBody(
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null,
    @Json(name = "msg") val msg: String? = null,
    @Json(name = "error_description") val error_description: String? = null,
    @Json(name = "error_code") val error_code: String? = null,
    @Json(name = "hint") val hint: String? = null,
    @Json(name = "details") val details: String? = null
)

@JsonClass(generateAdapter = true)
data class StkPushRequest(
    @Json(name = "phone") val phone: String,
    @Json(name = "amount") val amount: Int,
    @Json(name = "tracking_number") val tracking_number: String,
    @Json(name = "description") val description: String? = null
)

@JsonClass(generateAdapter = true)
data class StkPushResponse(
    @Json(name = "ok") val ok: Boolean = false,
    @Json(name = "notification_id") val notification_id: String = "",
    @Json(name = "notification_number") val notification_number: String = "",
    @Json(name = "checkout_request_id") val checkout_request_id: String? = null,
    @Json(name = "merchant_request_id") val merchant_request_id: String? = null,
    @Json(name = "customer_message") val customer_message: String? = null
)

sealed class MpesaPaymentResult {
    data class Success(val receipt: String, val notificationId: String) : MpesaPaymentResult()
    data class Failed(val reason: String) : MpesaPaymentResult()
    data class Timeout(val notificationId: String) : MpesaPaymentResult()
}

@JsonClass(generateAdapter = true)
data class Announcement(
    @Json(name = "id") val id: String = "",
    @Json(name = "message") val message: String = "",
    @Json(name = "target") val target: String = "all",
    @Json(name = "sender") val sender: String? = null,
    @Json(name = "timestamp") val timestamp: String? = null,
    @Json(name = "created_at") val createdAt: String? = null
) {
    /** Legacy aliases kept for any existing call sites. */
    val body: String get() = message
    val targetRole: String get() = target
}

fun CargoPackage.toPackageDetails(childLinesOverride: List<ManifestCargoLine>? = null): PackageDetails {
    val lines = childLinesOverride ?: effectiveCargoLines
    return PackageDetails(
        id = id,
        trackingNumber = tracking_number.ifBlank { id },
        consignee = consignee.ifBlank { null },
        phone = phone,
        cargoCategory = when (category) {
            "special_air" -> "Special Air Cargo"
            "sea" -> "Sea Cargo"
            else -> if (mode.contains("sea", ignoreCase = true)) "Sea Cargo" else "General Air Cargo"
        },
        freightType = mode,
        status = displayStatus,
        pcs = pieces,
        weight = weight,
        volumeCbm = volume_cbm ?: cbm,
        unitPriceUsd = unit_price_usd,
        totalPriceRmb = total_price_rmb,
        totalPriceUsd = total_price_usd,
        totalPriceKes = total_price_kes ?: cost,
        warehouseReceiptNumber = effectiveWarehouseReceipt,
        containerPosition = effectiveContainerPosition,
        billingFormula = effectiveBillingFormula,
        billingAmount = effectiveBillingAmount,
        billingCurrency = effectiveBillingCurrency,
        billingRate = effectiveBillingRate,
        billingTotalCbm = effectiveBillingTotalCbm ?: if (volume_cbm != null && volume_cbm > 0) volume_cbm else cbm,
        manifestLines = lines,
        paymentReference = payment_ref,
        paymentMethod = payment_method,
        paidAt = paid_at,
        registeredAt = registered_at ?: imported_at,
        manifestName = manifest_name,
        origin = origin,
        destination = effectiveDestination,
        description = effectiveDescription,
        salesRep = sales_rep,
        paymentMode = payment_mode,
        dateAndSignature = effectiveDateAndSignature,
        paymentNotificationId = null,
        paymentStatus = paymentStatus,
        isReleased = isReleased
    )
}

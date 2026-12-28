package com.example.data

import android.content.Context
import androidx.room.*
import com.example.domain.CargoPackage
import com.example.domain.PaymentNotification
import kotlinx.coroutines.flow.Flow
import java.io.File

@Entity(tableName = "cached_cargo_packages")
data class CachedCargoPackage(
    @PrimaryKey val id: String,
    val tracking_number: String = "",
    val consignee: String = "",
    val phone: String? = null,
    val origin: String? = null,
    val dest: String? = null,
    val destinationField: String? = null,
    val descr: String? = null,
    val descriptionField: String? = null,
    val mode: String = "Air Freight",
    val cargo_category: String? = "general",
    val pcs: Int? = 1,
    val weight: Double? = 0.0,
    val volume_cbm: Double? = 0.0,
    val cost: Double? = 0.0,
    val sales_rep: String? = null,
    val status: String = "registered",
    val registered_at: String? = null,
    val imported_at: String? = null,
    val paid_at: String? = null,
    val cleared_at: String? = null,
    val collected_at: String? = null,
    val payment_method: String? = null,
    val payment_ref: String? = null,
    val manifest_id: String? = null,
    val manifest_name: String? = null,
    val warehouse_receipt: String? = null,
    val unit_price_usd: Double? = null,
    val total_price_rmb: Double? = null,
    val total_price_usd: Double? = null,
    val total_price_kes: Double? = null,
    val payment_mode: String? = null,
    val billing_formula: String? = null,
    val billing_amount: Double? = null,
    val billing_currency: String? = null,
    val billing_rate: Double? = null,
    val item_description: String? = null,
    val container_position: String? = null,
    val payment_status: String? = null,
    val commission_employee_id: String? = null,
    val location: String? = null,
    val warehouse_location: String? = null,
    val assigned_to: String? = null,
    val registered_by: String? = null,
    val arrived_at: String? = null,
    val created_at: String? = null,
    val updated_at: String? = null,
    val chargeable_weight: Double? = null,
    val cached_at: Long = System.currentTimeMillis()
) {
    val isClearedOrBeyond: Boolean
        get() = com.example.domain.PackageStatusHelper.countsAsReleasedOf(
            payment_status, status, paid_at, cleared_at, collected_at
        )

    fun toDomain(): CargoPackage = CargoPackage(
        id = id,
        tracking_number = tracking_number,
        consignee = consignee,
        phone = phone,
        origin = origin,
        dest = dest,
        destinationField = destinationField,
        descr = descr,
        descriptionField = descriptionField,
        mode = mode,
        cargo_category = cargo_category,
        pcs = pcs,
        weight = weight,
        volume_cbm = volume_cbm,
        cost = cost,
        sales_rep = sales_rep,
        status = status,
        registered_at = registered_at,
        imported_at = imported_at,
        paid_at = paid_at,
        cleared_at = cleared_at,
        collected_at = collected_at,
        payment_method = payment_method,
        payment_ref = payment_ref,
        manifest_id = manifest_id,
        manifest_name = manifest_name,
        warehouse_receipt = warehouse_receipt,
        unit_price_usd = unit_price_usd,
        total_price_rmb = total_price_rmb,
        total_price_usd = total_price_usd,
        total_price_kes = total_price_kes,
        payment_mode = payment_mode,
        billing_formula = billing_formula,
        billing_amount = billing_amount,
        billing_currency = billing_currency,
        billing_rate = billing_rate,
        item_description = item_description,
        container_position = container_position,
        payment_status = payment_status,
        commission_employee_id = commission_employee_id,
        location = location,
        warehouse_location = warehouse_location,
        assigned_to = assigned_to,
        registered_by = registered_by,
        arrived_at = arrived_at,
        created_at = created_at,
        updated_at = updated_at,
        chargeable_weight = chargeable_weight
    )

    companion object {
        fun fromDomain(pkg: CargoPackage): CachedCargoPackage = CachedCargoPackage(
            id = pkg.id,
            tracking_number = pkg.tracking_number,
            consignee = pkg.consignee,
            phone = pkg.phone,
            origin = pkg.origin,
            dest = pkg.dest,
            destinationField = pkg.destinationField,
            descr = pkg.descr,
            descriptionField = pkg.descriptionField,
            mode = pkg.mode,
            cargo_category = pkg.cargo_category,
            pcs = pkg.pcs,
            weight = pkg.weight,
            volume_cbm = pkg.volume_cbm,
            cost = pkg.cost,
            sales_rep = pkg.sales_rep,
            status = pkg.status,
            registered_at = pkg.registered_at,
            imported_at = pkg.imported_at,
            paid_at = pkg.paid_at,
            cleared_at = pkg.cleared_at,
            collected_at = pkg.collected_at,
            payment_method = pkg.payment_method,
            payment_ref = pkg.payment_ref,
            manifest_id = pkg.manifest_id,
            manifest_name = pkg.manifest_name,
            warehouse_receipt = pkg.warehouse_receipt,
            unit_price_usd = pkg.unit_price_usd,
            total_price_rmb = pkg.total_price_rmb,
            total_price_usd = pkg.total_price_usd,
            total_price_kes = pkg.total_price_kes,
            payment_mode = pkg.payment_mode,
            billing_formula = pkg.billing_formula,
            billing_amount = pkg.billing_amount,
            billing_currency = pkg.billing_currency,
            billing_rate = pkg.billing_rate,
            item_description = pkg.item_description,
            container_position = pkg.container_position,
            payment_status = pkg.payment_status,
            commission_employee_id = pkg.commission_employee_id,
            location = pkg.location,
            warehouse_location = pkg.warehouse_location,
            assigned_to = pkg.assigned_to,
            registered_by = pkg.registered_by,
            arrived_at = pkg.arrived_at,
            created_at = pkg.created_at,
            updated_at = pkg.updated_at,
            chargeable_weight = pkg.chargeable_weight,
            cached_at = System.currentTimeMillis()
        )
    }
}

@Dao
interface CargoPackageDao {

    @Query("SELECT * FROM cached_cargo_packages ORDER BY registered_at DESC")
    fun getAllPackagesFlow(): Flow<List<CachedCargoPackage>>

    @Query("SELECT * FROM cached_cargo_packages ORDER BY registered_at DESC")
    suspend fun getAllPackages(): List<CachedCargoPackage>

    @Query("SELECT * FROM cached_cargo_packages WHERE id = :id LIMIT 1")
    suspend fun getPackageById(id: String): CachedCargoPackage?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPackages(packages: List<CachedCargoPackage>)

    @Query("DELETE FROM cached_cargo_packages")
    suspend fun clearAll()

    @Query("DELETE FROM cached_cargo_packages WHERE id = :id")
    suspend fun deletePackageById(id: String)

    @Transaction
    suspend fun replaceWithSupabasePackages(packages: List<CachedCargoPackage>) {
        if (packages.isEmpty()) {
            clearAll()
            return
        }
        val existing = getAllPackages().associateBy { it.id }
        val protectedStatuses = setOf("cleared", "collected", "released", "paid")
        val protectedPayments = setOf("paid", "part_paid", "invoice")

        val merged = packages.map { newPkg ->
            val prev = existing[newPkg.id]
            val prevProtected = prev != null && (
                prev.status.lowercase() in protectedStatuses ||
                    prev.payment_status?.lowercase() in protectedPayments ||
                    !prev.collected_at.isNullOrBlank() ||
                    !prev.cleared_at.isNullOrBlank()
                )
            val newProtected = newPkg.status.lowercase() in protectedStatuses ||
                newPkg.payment_status?.lowercase() in protectedPayments ||
                !newPkg.collected_at.isNullOrBlank() ||
                !newPkg.cleared_at.isNullOrBlank()
            if (prev != null && prevProtected && !newProtected) {
                newPkg.copy(
                    status = prev.status,
                    payment_status = prev.payment_status,
                    cost = prev.cost ?: newPkg.cost,
                    paid_at = prev.paid_at ?: newPkg.paid_at,
                    cleared_at = prev.cleared_at ?: newPkg.cleared_at,
                    collected_at = prev.collected_at ?: newPkg.collected_at,
                    payment_method = prev.payment_method ?: newPkg.payment_method,
                    payment_ref = prev.payment_ref ?: newPkg.payment_ref
                )
            } else if (prev != null && prev.status.lowercase() in protectedStatuses && prev.cost != null && prev.cost > 0) {
                newPkg.copy(cost = prev.cost)
            } else {
                newPkg
            }
        }
        clearAll()
        if (merged.isNotEmpty()) {
            insertPackages(merged)
        }
    }

    @Query("UPDATE cached_cargo_packages SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE cached_cargo_packages SET status = :status, paid_at = :paidAt, cleared_at = :clearedAt WHERE id = :id")
    suspend fun updateStatusAndPayment(id: String, status: String, paidAt: String?, clearedAt: String?)

    @Query("UPDATE cached_cargo_packages SET cost = :cost WHERE id = :id")
    suspend fun updateCost(id: String, cost: Double)

    @Query("UPDATE cached_cargo_packages SET status = :status, paid_at = :paidAt, cleared_at = :clearedAt, cost = :cost WHERE id = :id")
    suspend fun updateStatusPaymentAndCost(id: String, status: String, paidAt: String?, clearedAt: String?, cost: Double)

    /**
     * Payment/release lifecycle update used by the parity status transitions.
     * Nullable fields are written as-is; callers pass the current values for
     * anything that must not change.
     */
    @Query(
        "UPDATE cached_cargo_packages SET status = :status, payment_status = :paymentStatus, " +
            "paid_at = :paidAt, cleared_at = :clearedAt, collected_at = :collectedAt, " +
            "payment_method = :paymentMethod, payment_ref = :paymentRef, cost = :cost WHERE id = :id"
    )
    suspend fun updateLifecycle(
        id: String,
        status: String,
        paymentStatus: String?,
        paidAt: String?,
        clearedAt: String?,
        collectedAt: String?,
        paymentMethod: String?,
        paymentRef: String?,
        cost: Double?
    )
}

@Entity(tableName = "inbound_watch_packages")
data class InboundWatchPackage(
    @PrimaryKey val trackingNumber: String,
    val carrierName: String = "SF Express",
    val clientName: String = "",
    val note: String = "",
    val destinationHub: String = "Guangzhou Baiyun Hub",
    val statusStage: String = "In Transit to China Hub",
    val progressStep: Int = 2,
    val addedAt: Long = System.currentTimeMillis()
)

@Dao
interface InboundWatchDao {
    @Query("SELECT * FROM inbound_watch_packages ORDER BY addedAt DESC")
    suspend fun getAllWatchPackages(): List<InboundWatchPackage>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertWatchPackage(pkg: InboundWatchPackage)

    @Query("DELETE FROM inbound_watch_packages WHERE trackingNumber = :trackingNumber")
    suspend fun deleteWatchPackage(trackingNumber: String)

    @Query("UPDATE inbound_watch_packages SET statusStage = :stage, progressStep = :step WHERE trackingNumber = :trackingNumber")
    suspend fun updateStage(trackingNumber: String, stage: String, step: Int)
}

@Entity(tableName = "cached_payment_notifications")
data class CachedPaymentNotification(
    @PrimaryKey val id: String,
    val notification_number: String?,
    val evidence_type: String?,
    val image_url: String?,
    val local_image_path: String?,
    val text_content: String?,
    val uploaded_by: String?,
    val uploaded_at: String?,
    val status: String = "PENDING",
    val mpesa_receipt: String? = null,
    val amount: Double? = null,
    val sender_phone: String? = null,
    val note: String? = null,
    val evidence_kind: String? = null,
    val has_image: Boolean? = null,
    val linked_package_ids: String? = null,
    val linked_packages: String? = null,
    val cached_at: Long = System.currentTimeMillis()
) {
    fun toDomain(): PaymentNotification {
        val validLocal = local_image_path?.takeIf { File(it).exists() }
        val resolvedImage = validLocal ?: image_url
        return PaymentNotification(
            id = id,
            notification_number = notification_number ?: id,
            evidence_type = evidence_type,
            image_url = resolvedImage,
            text_content = text_content,
            uploaded_by = uploaded_by,
            uploaded_at = uploaded_at,
            status = status,
            mpesa_receipt = mpesa_receipt,
            amount = amount,
            sender_phone = sender_phone,
            note = note,
            evidence_kind = evidence_kind,
            has_image = has_image ?: (!resolvedImage.isNullOrBlank()),
            linked_package_ids = linked_package_ids?.split(",")?.filter { it.isNotBlank() },
            linked_packages = linked_packages?.split(",")?.filter { it.isNotBlank() }
        )
    }

    companion object {
        fun fromDomain(p: PaymentNotification, localPath: String? = null): CachedPaymentNotification {
            val validLocal = localPath ?: if (p.image_url?.startsWith("/") == true || p.image_url?.startsWith("file://") == true) {
                p.image_url.removePrefix("file://")
            } else null

            return CachedPaymentNotification(
                id = p.id,
                notification_number = p.notification_number ?: p.id,
                evidence_type = p.evidence_type,
                image_url = p.image_url,
                local_image_path = validLocal,
                text_content = p.text_content,
                uploaded_by = p.uploaded_by,
                uploaded_at = p.uploaded_at,
                status = p.status,
                mpesa_receipt = p.mpesa_receipt,
                amount = p.amount,
                sender_phone = p.sender_phone,
                note = p.note,
                evidence_kind = p.evidence_kind,
                has_image = p.has_image ?: (!p.image_url.isNullOrBlank()),
                linked_package_ids = p.linked_package_ids?.joinToString(","),
                linked_packages = p.linked_packages?.joinToString(",")
            )
        }
    }
}

@Dao
interface PaymentNotificationDao {
    @Query("SELECT * FROM cached_payment_notifications ORDER BY uploaded_at DESC")
    suspend fun getAllNotifications(): List<CachedPaymentNotification>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotifications(notifications: List<CachedPaymentNotification>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertNotification(notification: CachedPaymentNotification)

    @Query("UPDATE cached_payment_notifications SET status = :status WHERE id = :id")
    suspend fun updateStatus(id: String, status: String)

    @Query("UPDATE cached_payment_notifications SET status = :status, linked_package_ids = :linkedIds, linked_packages = :linkedPackages WHERE id = :id")
    suspend fun updateLinked(id: String, status: String, linkedIds: String, linkedPackages: String)

    @Query("DELETE FROM cached_payment_notifications")
    suspend fun deleteAllNotifications()

    @Query("DELETE FROM cached_payment_notifications WHERE id = :id")
    suspend fun deleteNotificationById(id: String)

    @Transaction
    suspend fun replaceWithSupabaseNotifications(notifications: List<CachedPaymentNotification>) {
        deleteAllNotifications()
        if (notifications.isNotEmpty()) {
            insertNotifications(notifications)
        }
    }
}

@Database(
    entities = [CachedCargoPackage::class, InboundWatchPackage::class, CachedPaymentNotification::class],
    version = 5,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cargoPackageDao(): CargoPackageDao
    abstract fun inboundWatchDao(): InboundWatchDao
    abstract fun paymentNotificationDao(): PaymentNotificationDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dex_cargo.db"
                ).fallbackToDestructiveMigration().build().also { INSTANCE = it }
            }
        }
    }
}

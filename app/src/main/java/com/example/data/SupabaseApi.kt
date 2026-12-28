package com.example.data

import com.example.domain.CargoPackage
import com.example.domain.Commission
import com.example.domain.PaymentNotification
import com.example.domain.Announcement
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

@JsonClass(generateAdapter = true)
data class SupabaseAuthRequest(
    @Json(name = "email") val email: String,
    @Json(name = "password") val password: String
)

@JsonClass(generateAdapter = true)
data class SupabaseRefreshRequest(
    @Json(name = "refresh_token") val refresh_token: String
)

@JsonClass(generateAdapter = true)
data class SupabaseUserMetadata(
    @Json(name = "full_name") val fullName: String? = null,
    @Json(name = "name") val name: String? = null
)

@JsonClass(generateAdapter = true)
data class SupabaseUser(
    @Json(name = "id") val id: String,
    @Json(name = "email") val email: String? = null,
    @Json(name = "user_metadata") val userMetadata: SupabaseUserMetadata? = null
)

@JsonClass(generateAdapter = true)
data class SupabaseAuthResponse(
    @Json(name = "access_token") val accessToken: String,
    @Json(name = "token_type") val tokenType: String = "bearer",
    @Json(name = "expires_in") val expiresIn: Long = 3600,
    @Json(name = "refresh_token") val refreshToken: String? = null,
    @Json(name = "user") val user: SupabaseUser
)

@JsonClass(generateAdapter = true)
data class UserRoleRow(
    @Json(name = "role") val role: String
)

@JsonClass(generateAdapter = true)
data class EmployeeRow(
    @Json(name = "id") val id: String? = null,
    @Json(name = "full_name") val fullName: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "role") val role: String? = null
)

interface SupabaseApi {

    @POST("auth/v1/token")
    suspend fun login(
        @Query("grant_type") grantType: String = "password",
        @Body request: SupabaseAuthRequest
    ): Response<SupabaseAuthResponse>

    @POST("auth/v1/token")
    suspend fun refreshToken(
        @Query("grant_type") grantType: String = "refresh_token",
        @Body request: SupabaseRefreshRequest
    ): Response<SupabaseAuthResponse>

    @GET("rest/v1/user_roles")
    suspend fun getUserRole(
        @Query("user_id") userIdFilter: String, // e.g. "eq.<id>"
        @Query("select") select: String = "role"
    ): Response<List<UserRoleRow>>

    @GET("rest/v1/employees")
    suspend fun getEmployees(
        @Query("user_id") userIdFilter: String? = null,
        @Query("select") select: String = "*"
    ): Response<List<EmployeeRow>>

    @POST("rest/v1/cargo_packages")
    suspend fun createCargoPackage(
        @Header("Prefer") prefer: String = "return=representation",
        @Body body: Map<String, @JvmSuppressWildcards Any?>
    ): Response<List<CargoPackage>>

    @GET("rest/v1/cargo_packages")
    suspend fun getCargoPackages(
        @Query("select") select: String = "*",
        @Query("order") order: String = "registered_at.desc",
        @Query("limit") limit: Int = 500
    ): Response<List<CargoPackage>>

    @GET("rest/v1/cargo_packages")
    suspend fun getCargoPackageById(
        @Query("id") idFilter: String, // e.g. "eq.<id>"
        @Query("select") select: String = "*"
    ): Response<List<CargoPackage>>

    @GET("rest/v1/cargo_packages")
    suspend fun searchCargoPackagesByTracking(
        @Query("tracking_number") trackingFilter: String, // e.g. "ilike.*ABC*"
        @Query("select") select: String = "*",
        @Query("limit") limit: Int = 20
    ): Response<List<CargoPackage>>

    @PATCH("rest/v1/cargo_packages")
    suspend fun updateCargoPackage(
        @Query("id") idFilter: String, // e.g. "eq.<id>"
        @Header("Prefer") prefer: String = "return=representation",
        @Body updates: Map<String, @JvmSuppressWildcards Any?>
    ): Response<List<CargoPackage>>

    @DELETE("rest/v1/cargo_packages")
    suspend fun deleteCargoPackage(
        @Query("id") idFilter: String // e.g. "eq.<id>"
    ): Response<Unit>

    @POST("rest/v1/payment_notifications")
    suspend fun createPaymentNotification(
        @Header("Prefer") prefer: String = "return=representation",
        @Body body: Map<String, @JvmSuppressWildcards Any?>
    ): Response<List<PaymentNotification>>

    @PATCH("rest/v1/payment_notifications")
    suspend fun updatePaymentNotification(
        @Query("id") idFilter: String, // e.g. "eq.<id>"
        @Header("Prefer") prefer: String = "return=representation",
        @Body updates: Map<String, @JvmSuppressWildcards Any?>
    ): Response<List<PaymentNotification>>

    @DELETE("rest/v1/payment_notifications")
    suspend fun deletePaymentNotification(
        @Query("id") idFilter: String // e.g. "eq.<id>"
    ): Response<Unit>

    @GET("rest/v1/payment_notifications")
    suspend fun getPaymentNotifications(
        @Query("select") select: String = "*",
        @Query("order") order: String = "uploaded_at.desc",
        @Query("limit") limit: Int = 100
    ): Response<List<PaymentNotification>>

    @GET("rest/v1/payment_notifications")
    suspend fun getPaymentNotificationById(
        @Query("id") idFilter: String, // e.g. "eq.PN-..."
        @Query("select") select: String = "id,status,mpesa_receipt,result_code,result_desc,amount,sender_phone"
    ): Response<List<PaymentNotification>>

    @GET("rest/v1/commissions")
    suspend fun getCommissions(
        @Query("select") select: String = "*",
        @Query("order") order: String = "created_at.desc"
    ): Response<List<Commission>>

    @POST("storage/v1/object/proofs/{fileName}")
    suspend fun uploadStorageProof(
        @Path("fileName") fileName: String,
        @Body fileBody: RequestBody
    ): Response<ResponseBody>

    // --- Staff permissions (public.staff_permissions) ---
    // Response is parsed as raw maps so the jsonb permissions column can be
    // converted with PermissionCatalog.fromStored (allow-list + legacy denial).

    @GET("rest/v1/staff_permissions")
    suspend fun getStaffPermissions(
        @Query("employee_id") employeeIdFilter: String, // e.g. "eq.<id>"
        @Query("select") select: String = "*"
    ): Response<List<Map<String, @JvmSuppressWildcards Any?>>>

    @POST("rest/v1/staff_permissions")
    suspend fun upsertStaffPermissions(
        @Query("on_conflict") onConflict: String = "employee_id",
        @Header("Prefer") prefer: String = "resolution=merge-duplicates,return=representation",
        @Body body: Map<String, @JvmSuppressWildcards Any?>
    ): Response<List<Map<String, @JvmSuppressWildcards Any?>>>

    // --- Announcements (public.broadcast_messages) ---

    @GET("rest/v1/broadcast_messages")
    suspend fun getBroadcastMessages(
        @Query("select") select: String = "*",
        @Query("order") order: String = "created_at.desc",
        @Query("limit") limit: Int = 100
    ): Response<List<Announcement>>

    @POST("rest/v1/broadcast_messages")
    suspend fun createBroadcastMessage(
        @Header("Prefer") prefer: String = "return=representation",
        @Body body: Map<String, @JvmSuppressWildcards Any?>
    ): Response<List<Announcement>>
}

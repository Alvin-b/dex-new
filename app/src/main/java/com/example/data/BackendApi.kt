package com.example.data

import com.example.domain.*
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.*

interface BackendApi {

    @GET("api/public/track")
    suspend fun trackPackage(
        @Query("number") trackingNumber: String
    ): Response<TrackingResponse>

    @Multipart
    @POST("api/public/import-manifest")
    suspend fun importManifest(
        @Header("Authorization") bearer: String? = null,
        @Part file: MultipartBody.Part,
        @Part("category") category: RequestBody,
        @Part("commit") commit: RequestBody
    ): Response<ManifestImportResponse>

    @GET("api/public/payment-evidence")
    suspend fun getPaymentEvidence(
        @Header("Authorization") bearer: String? = null,
        @Query("id") id: String
    ): Response<PaymentEvidenceResponse>

    @POST("api/public/link-payment")
    suspend fun linkPayment(
        @Header("Authorization") bearer: String? = null,
        @Body request: LinkPaymentRequest
    ): Response<ResponseBody>

    @POST("api/public/packages/{packageId}/mark-paid")
    suspend fun markPackagePaid(
        @Header("Authorization") bearer: String? = null,
        @Path("packageId") packageId: String,
        @Body request: MarkPaidRequest
    ): Response<ResponseBody>

    @GET("api/public/revenue-summary")
    suspend fun getRevenueSummary(
        @Header("Authorization") bearer: String? = null
    ): Response<RevenueSummary>

    @GET("api/public/admin/employees")
    suspend fun listEmployees(
        @Header("Authorization") bearer: String? = null
    ): Response<EmployeeListResponse>

    @POST("api/public/admin/employees")
    suspend fun createEmployee(
        @Header("Authorization") bearer: String? = null,
        @Body request: CreateEmployeeRequest
    ): Response<EmployeeResponse>

    @PATCH("api/public/admin/employees")
    suspend fun setEmployeeActive(
        @Header("Authorization") bearer: String? = null,
        @Body request: SetActiveRequest
    ): Response<ResponseBody>

    @POST("api/public/admin/delete-user")
    suspend fun deleteEmployee(
        @Header("Authorization") bearer: String? = null,
        @Body request: DeleteEmployeeRequest
    ): Response<DeleteEmployeeResponse>

    @POST("api/mpesa-stk-push")
    suspend fun stkPush(
        @Header("Authorization") bearer: String? = null,
        @Body request: StkPushRequest
    ): Response<StkPushResponse>

    @GET("api/public/finance/etims-settings")
    suspend fun getEtimsSettings(
        @Header("Authorization") bearer: String? = null
    ): Response<EtimsSettings>

    @PUT("api/public/finance/etims-settings")
    suspend fun updateEtimsSettings(
        @Header("Authorization") bearer: String? = null,
        @Body settings: EtimsSettings
    ): Response<EtimsSettings>

    @POST("api/public/finance/submit-etims")
    suspend fun submitEtims(
        @Header("Authorization") bearer: String? = null,
        @Body request: EtimsSubmitRequest
    ): Response<EtimsSubmitResponse>
}

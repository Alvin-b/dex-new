package com.example.data

import android.content.Context
import com.example.BuildConfig
import com.example.domain.*
import com.example.util.ChinaTrackingHelper
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.UUID
import java.util.concurrent.TimeUnit

class DexRepository(
    private val context: Context,
    val sessionManager: SessionManager = SessionManager(context),
    private val database: AppDatabase = AppDatabase.getInstance(context)
) {
    private val defaultSupabaseUrl = "https://bxbpuqzrbvkfrmwohqwd.supabase.co/"
    private val defaultBackendUrl = "https://project--5e9b81ad-6c63-4331-af7a-01008019e17f.lovable.app/"

    private val supabaseUrl: String = try {
        val buildVal = BuildConfig.SUPABASE_URL
        if (buildVal.isNullOrBlank() || buildVal == "your_supabase_url") defaultSupabaseUrl
        else if (buildVal.endsWith("/")) buildVal else "$buildVal/"
    } catch (_: Throwable) {
        defaultSupabaseUrl
    }

    private val supabaseAnonKey: String = try {
        val buildVal = BuildConfig.SUPABASE_ANON_KEY
        if (buildVal.isNullOrBlank() || buildVal == "your_publishable_anon_key") "sb_publishable_2aAwawQ3-zBwZTu3lE6n6Q__-g2fWsN"
        else buildVal
    } catch (_: Throwable) {
        "sb_publishable_2aAwawQ3-zBwZTu3lE6n6Q__-g2fWsN"
    }

    private val backendUrl: String = try {
        val buildVal = BuildConfig.BACKEND_BASE_URL
        if (buildVal.isNullOrBlank() || buildVal == "your_backend_url") defaultBackendUrl
        else if (buildVal.endsWith("/")) buildVal else "$buildVal/"
    } catch (_: Throwable) {
        defaultBackendUrl
    }

    private val _isOfflineMode = MutableStateFlow(false)
    val isOfflineMode: StateFlow<Boolean> = _isOfflineMode.asStateFlow()

    private val _lastSyncTime = MutableStateFlow<Long?>(null)
    val lastSyncTime: StateFlow<Long?> = _lastSyncTime.asStateFlow()

    private val _packagesFlow = MutableStateFlow<List<CargoPackage>>(emptyList())
    val packagesFlow: StateFlow<List<CargoPackage>> = _packagesFlow.asStateFlow()

    private val _paymentNotificationsFlow = MutableStateFlow<List<PaymentNotification>>(emptyList())
    val paymentNotificationsFlow: StateFlow<List<PaymentNotification>> = _paymentNotificationsFlow.asStateFlow()

    private val repoScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var syncJob: Job? = null

    @Volatile
    private var currentAccessToken: String? = null
    @Volatile
    private var currentRefreshToken: String? = null
    private val refreshMutex = Mutex()

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val supabaseAuthInterceptor = Interceptor { chain ->
        val original = chain.request()
        val token = currentAccessToken
        val authHeader = if (!token.isNullOrBlank()) "Bearer $token" else "Bearer $supabaseAnonKey"

        val request = original.newBuilder()
            .header("apikey", supabaseAnonKey)
            .header("Authorization", authHeader)
            .header("Content-Type", "application/json")
            .build()

        val response = chain.proceed(request)

        if (response.code == 401 && currentRefreshToken != null) {
            response.close()
            var refreshed = false
            kotlinx.coroutines.runBlocking {
                refreshMutex.withLock {
                    if (currentRefreshToken != null) {
                        try {
                            val refreshResponse = supabaseApiRaw.refreshToken(
                                request = SupabaseRefreshRequest(currentRefreshToken!!)
                            )
                            if (refreshResponse.isSuccessful) {
                                val body = refreshResponse.body()
                                if (body != null) {
                                    currentAccessToken = body.accessToken
                                    currentRefreshToken = body.refreshToken
                                    sessionManager.updateAccessToken(body.accessToken, body.refreshToken)
                                    refreshed = true
                                }
                            }
                        } catch (_: Throwable) {}
                    }
                }
            }

            if (refreshed && currentAccessToken != null) {
                val newRequest = original.newBuilder()
                    .header("apikey", supabaseAnonKey)
                    .header("Authorization", "Bearer $currentAccessToken")
                    .header("Content-Type", "application/json")
                    .build()
                return@Interceptor chain.proceed(newRequest)
            }
        }

        response
    }

    private val backendAuthInterceptor = Interceptor { chain ->
        val original = chain.request()
        val token = currentAccessToken
        val builder = original.newBuilder()
        val existingAuth = original.header("Authorization")
        if (existingAuth.isNullOrBlank() && !token.isNullOrBlank()) {
            val bearer = if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"
            builder.header("Authorization", bearer)
        }
        chain.proceed(builder.build())
    }

    private val loggingInterceptor = HttpLoggingInterceptor().apply {
        level = HttpLoggingInterceptor.Level.BASIC
    }

    private val supabaseOkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .addInterceptor(supabaseAuthInterceptor)
        .addInterceptor(loggingInterceptor)
        .build()

    private val backendOkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .addInterceptor(backendAuthInterceptor)
        .addInterceptor(loggingInterceptor)
        .build()

    // Raw client for auth refresh without interceptor loop
    private val rawOkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("apikey", supabaseAnonKey)
                .header("Content-Type", "application/json")
                .build()
            chain.proceed(req)
        }
        .build()

    private val supabaseRetrofit = Retrofit.Builder()
        .baseUrl(supabaseUrl)
        .client(supabaseOkHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    private val backendRetrofit = Retrofit.Builder()
        .baseUrl(backendUrl)
        .client(backendOkHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()

    private val supabaseApiRaw: SupabaseApi = Retrofit.Builder()
        .baseUrl(supabaseUrl)
        .client(rawOkHttpClient)
        .addConverterFactory(MoshiConverterFactory.create(moshi))
        .build()
        .create(SupabaseApi::class.java)

    val supabaseApi: SupabaseApi = supabaseRetrofit.create(SupabaseApi::class.java)
    val backendApi: BackendApi = backendRetrofit.create(BackendApi::class.java)

    init {
        // Load initial state from Room cache immediately so UI doesn't start empty
        repoScope.launch {
            try {
                val cachedPkgs = database.cargoPackageDao().getAllPackages().map { it.toDomain() }
                if (cachedPkgs.isNotEmpty() && _packagesFlow.value.isEmpty()) {
                    _packagesFlow.value = cachedPkgs
                }
            } catch (_: Throwable) {}
            try {
                val cachedNotifs = database.paymentNotificationDao().getAllNotifications().map { it.toDomain() }
                if (cachedNotifs.isNotEmpty() && _paymentNotificationsFlow.value.isEmpty()) {
                    _paymentNotificationsFlow.value = cachedNotifs
                }
            } catch (_: Throwable) {}
        }

        // Collect active session to continuously sync in-memory tokens and run real-time background sync
        sessionManager.sessionFlow.onEach { session ->
            if (session != null) {
                currentAccessToken = session.accessToken
                currentRefreshToken = session.refreshToken
                startRealtimeSync()
            } else {
                stopRealtimeSync()
            }
        }.launchIn(repoScope)
    }

    fun startRealtimeSync() {
        if (syncJob?.isActive == true) return
        syncJob = repoScope.launch {
            while (isActive) {
                if (currentAccessToken != null || sessionManager.sessionFlow.firstOrNull() != null) {
                    try {
                        syncPackagesFromBackend()
                    } catch (_: Throwable) {}
                    try {
                        syncPaymentNotificationsFromBackend()
                    } catch (_: Throwable) {}
                }
                delay(4000)
            }
        }
    }

    fun stopRealtimeSync() {
        syncJob?.cancel()
        syncJob = null
    }

    fun setToken(token: String?, refreshToken: String? = null) {
        currentAccessToken = token
        currentRefreshToken = refreshToken
    }

    suspend fun freshAdminBearer(): String = withContext(Dispatchers.IO) {
        if (currentAccessToken.isNullOrBlank()) {
            val s = sessionManager.sessionFlow.firstOrNull()
            if (s != null) {
                currentAccessToken = s.accessToken
                currentRefreshToken = s.refreshToken
            }
        }
        val token = currentAccessToken?.trim().orEmpty()
        if (token.startsWith("Bearer ", ignoreCase = true)) token else "Bearer $token"
    }

    suspend fun refreshSession(): Boolean = withContext(Dispatchers.IO) {
        val rfToken = currentRefreshToken ?: sessionManager.sessionFlow.firstOrNull()?.refreshToken
            ?: return@withContext false
        try {
            val res = supabaseApiRaw.refreshToken(request = SupabaseRefreshRequest(rfToken))
            if (res.isSuccessful && res.body() != null) {
                val b = res.body()!!
                currentAccessToken = b.accessToken
                currentRefreshToken = b.refreshToken
                sessionManager.updateAccessToken(b.accessToken, b.refreshToken)
                return@withContext true
            }
        } catch (_: Throwable) {}
        false
    }

    private fun <T> extractErrorMessage(res: retrofit2.Response<T>, defaultMsg: String): String {
        val raw = res.errorBody()?.string().orEmpty()
        return com.example.util.ErrorFormatter.formatMessage(raw, defaultMsg)
    }

    suspend fun login(email: String, pass: String): Result<UserSession> = withContext(Dispatchers.IO) {
        try {
            val authResp = supabaseApiRaw.login(
                request = SupabaseAuthRequest(email.trim(), pass.trim())
            )
            if (!authResp.isSuccessful || authResp.body() == null) {
                val errBody = authResp.errorBody()?.string() ?: "Authentication failed (${authResp.code()})"
                val friendly = com.example.util.ErrorFormatter.format(errBody, defaultTitle = "Sign In Failed")
                return@withContext Result.failure(Exception(friendly.message))
            }

            val body = authResp.body()!!
            val user = body.user
            val accessToken = body.accessToken
            val refreshToken = body.refreshToken
            setToken(accessToken, refreshToken)

            // Lookup role from public.user_roles
            var role = UserRole.SALES_REP
            var resolvedName = user.userMetadata?.fullName ?: user.userMetadata?.name ?: email.substringBefore("@")

            try {
                val roleResp = supabaseApi.getUserRole(userIdFilter = "eq.${user.id}")
                if (roleResp.isSuccessful && !roleResp.body().isNullOrEmpty()) {
                    val rawRole = roleResp.body()!!.first().role
                    role = UserRole.fromString(rawRole)
                }
            } catch (_: Throwable) {}

            // Try employee record for additional name
            try {
                val empResp = supabaseApi.getEmployees(userIdFilter = "eq.${user.id}")
                if (empResp.isSuccessful && !empResp.body().isNullOrEmpty()) {
                    val emp = empResp.body()!!.first()
                    if (!emp.fullName.isNullOrBlank()) {
                        resolvedName = emp.fullName
                    }
                    if (!emp.role.isNullOrBlank() && role == UserRole.SALES_REP) {
                        role = UserRole.fromString(emp.role)
                    }
                }
            } catch (_: Throwable) {}

            val session = UserSession(
                id = user.id,
                name = resolvedName,
                email = email,
                role = role,
                accessToken = accessToken,
                refreshToken = refreshToken
            )

            sessionManager.saveSession(session)
            _isOfflineMode.value = false
            Result.success(session)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun logout() {
        stopRealtimeSync()
        setToken(null, null)
        sessionManager.clearSession()
        evidenceImageBytesCache.clear()
        signedEvidenceUrlCache.clear()
        _packagesFlow.value = emptyList()
        _paymentNotificationsFlow.value = emptyList()
        try {
            val evidenceDir = java.io.File(context.filesDir, "payment_evidence")
            if (evidenceDir.exists()) {
                evidenceDir.deleteRecursively()
            }
        } catch (_: Throwable) {}
    }

    suspend fun syncPackagesFromBackend(): List<CargoPackage> = withContext(Dispatchers.IO) {
        try {
            val response = supabaseApi.getCargoPackages()
            if (response.isSuccessful) {
                val packages = response.body() ?: emptyList()
                val cachedEntities = packages.map { CachedCargoPackage.fromDomain(it) }
                database.cargoPackageDao().replaceWithSupabasePackages(cachedEntities)
                _packagesFlow.value = packages
                _isOfflineMode.value = false
                _lastSyncTime.value = System.currentTimeMillis()
                return@withContext packages
            } else {
                _isOfflineMode.value = true
            }
        } catch (e: Exception) {
            _isOfflineMode.value = true
        }
        val cached = database.cargoPackageDao().getAllPackages().map { it.toDomain() }
        _packagesFlow.value = cached
        cached
    }

    suspend fun getPackages(forceOnline: Boolean = true): List<CargoPackage> = withContext(Dispatchers.IO) {
        if (forceOnline) {
            syncPackagesFromBackend()
        } else {
            val cached = database.cargoPackageDao().getAllPackages().map { it.toDomain() }
            _packagesFlow.value = cached
            cached
        }
    }

    suspend fun deleteCargoPackage(packageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val resp = supabaseApi.deleteCargoPackage(idFilter = "eq.$packageId")
            if (!resp.isSuccessful && resp.code() != 404) {
                val msg = extractErrorMessage(resp, "Failed to delete package from backend")
                return@withContext Result.failure(Exception(msg))
            }
        } catch (e: Throwable) {
            android.util.Log.w("DexRepository", "Delete cargo package remote warning: ${e.message}")
        }
        try {
            database.cargoPackageDao().deletePackageById(packageId)
        } catch (_: Throwable) {}

        _packagesFlow.value = _packagesFlow.value.filter { it.id != packageId }

        repoScope.launch {
            try { syncPackagesFromBackend() } catch (_: Throwable) {}
        }
        Result.success(Unit)
    }

    suspend fun getPackageDetails(packageId: String): Result<com.example.domain.PackageDetails> = withContext(Dispatchers.IO) {
        try {
            val resp = supabaseApi.getCargoPackageById(idFilter = "eq.$packageId")
            if (resp.isSuccessful) {
                val list = resp.body()
                if (!list.isNullOrEmpty()) {
                    val freshPkg = list.first()
                    database.cargoPackageDao().insertPackages(listOf(CachedCargoPackage.fromDomain(freshPkg)))
                    var details = freshPkg.toPackageDetails()

                    val notifs = getPaymentNotifications()
                    val linkedNotif = notifs.firstOrNull { notif ->
                        notif.linked_package_ids?.contains(packageId) == true ||
                        notif.linked_packages?.contains(freshPkg.tracking_number) == true ||
                        (!freshPkg.payment_ref.isNullOrBlank() && (notif.mpesa_receipt?.equals(freshPkg.payment_ref, ignoreCase = true) == true || notif.notification_number.equals(freshPkg.payment_ref, ignoreCase = true)))
                    }
                    if (linkedNotif != null) {
                        details = details.copy(paymentNotificationId = linkedNotif.id)
                    }
                    return@withContext Result.success(details)
                } else {
                    // Backend returned 200 OK with empty list: package was DELETED in backend!
                    database.cargoPackageDao().deletePackageById(packageId)
                    _packagesFlow.value = _packagesFlow.value.filter { it.id != packageId }
                    return@withContext Result.failure(Exception("Package has been deleted from backend"))
                }
            }
        } catch (_: Throwable) {}

        val local = try { database.cargoPackageDao().getPackageById(packageId)?.toDomain() } catch (_: Throwable) { null }
        if (local != null) {
            var details = local.toPackageDetails()
            val notifs = try { database.paymentNotificationDao().getAllNotifications().map { it.toDomain() } } catch (_: Throwable) { emptyList() }
            val linkedNotif = notifs.firstOrNull { notif ->
                notif.linked_package_ids?.contains(packageId) == true ||
                notif.linked_packages?.contains(local.tracking_number) == true ||
                (!local.payment_ref.isNullOrBlank() && (notif.mpesa_receipt?.equals(local.payment_ref, ignoreCase = true) == true || notif.notification_number.equals(local.payment_ref, ignoreCase = true)))
            }
            if (linkedNotif != null) {
                details = details.copy(paymentNotificationId = linkedNotif.id)
            }
            return@withContext Result.success(details)
        }

        Result.failure(Exception("Package details not found or package was deleted"))
    }

    fun getOfflineCachedPackagesFlow(): Flow<List<CargoPackage>> {
        return database.cargoPackageDao().getAllPackagesFlow().map { list ->
            list.map { it.toDomain() }
        }
    }

    fun resolveEvidenceImageUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        if (raw.startsWith("file://")) {
            return raw
        }
        if (raw.startsWith("/")) {
            val file = java.io.File(raw)
            if (file.exists()) return "file://$raw"
        }
        if (raw.startsWith("content://")) {
            return raw
        }

        // Check if there is a local file saved for this filename in payment_evidence
        val fileName = raw.substringAfterLast('/')
        val dirFile = java.io.File(context.filesDir, "payment_evidence/$fileName")
        if (dirFile.exists()) {
            return "file://${dirFile.absolutePath}"
        }
        val dirJpg = java.io.File(context.filesDir, "payment_evidence/$fileName.jpg")
        if (dirJpg.exists()) {
            return "file://${dirJpg.absolutePath}"
        }

        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            return raw
        }

        // Do NOT construct fake public storage URL for private buckets.
        return null
    }

    suspend fun updatePackageStatus(
        packageId: String,
        newStatus: String,
        paymentRef: String? = null,
        paymentMethod: String? = null,
        collectorName: String? = null,
        collectorPhone: String? = null,
        cost: Double? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
        try {
            val backendStatus = when (newStatus.lowercase()) {
                "paid", "cleared", "collected", "released" -> "cleared"
                else -> "unpaid"
            }
            val updates = mutableMapOf<String, Any?>(
                "status" to backendStatus,
                "updated_at" to now
            )
            if (cost != null && cost >= 0) {
                updates["cost"] = cost
            }
            if (!collectorName.isNullOrBlank()) {
                updates["consignee"] = collectorName
            }
            if (!collectorPhone.isNullOrBlank()) {
                updates["phone"] = collectorPhone
            }
            if (backendStatus == "cleared") {
                updates["cleared_at"] = now
                updates["paid_at"] = now
                updates["collected_at"] = now
                if (!paymentRef.isNullOrBlank()) updates["payment_ref"] = paymentRef
                if (!paymentMethod.isNullOrBlank()) updates["payment_method"] = paymentMethod
            }
            val resp = supabaseApi.updateCargoPackage(idFilter = "eq.$packageId", updates = updates)
            if (backendStatus == "cleared") {
                if (cost != null && cost >= 0) {
                    database.cargoPackageDao().updateStatusPaymentAndCost(packageId, "cleared", now, now, cost)
                } else {
                    database.cargoPackageDao().updateStatusAndPayment(packageId, "cleared", now, now)
                }
            } else {
                database.cargoPackageDao().updateStatus(packageId, "unpaid")
                if (cost != null && cost >= 0) {
                    database.cargoPackageDao().updateCost(packageId, cost)
                }
            }
            Result.success(Unit)
        } catch (e: Throwable) {
            val backendStatus = if (newStatus.lowercase() in listOf("paid", "cleared", "collected", "released")) "cleared" else "unpaid"
            if (backendStatus == "cleared") {
                if (cost != null && cost >= 0) {
                    database.cargoPackageDao().updateStatusPaymentAndCost(packageId, "cleared", now, now, cost)
                } else {
                    database.cargoPackageDao().updateStatusAndPayment(packageId, "cleared", now, now)
                }
            } else {
                database.cargoPackageDao().updateStatus(packageId, "unpaid")
                if (cost != null && cost >= 0) {
                    database.cargoPackageDao().updateCost(packageId, cost)
                }
            }
            Result.success(Unit)
        }
    }

    suspend fun track(trackingNumber: String): TrackingResponse = withContext(Dispatchers.IO) {
        val cleanNumber = trackingNumber.trim()

        // 1. Try resolving package from local Room database by tracking, ID, description/remark, or phone
        val allLocal = try { database.cargoPackageDao().getAllPackages().map { it.toDomain() } } catch (_: Throwable) { emptyList() }
        var foundPkg: CargoPackage? = allLocal.firstOrNull {
            it.tracking_number.equals(cleanNumber, ignoreCase = true) ||
            it.id.equals(cleanNumber, ignoreCase = true) ||
            it.descriptionField.orEmpty().contains(cleanNumber, ignoreCase = true) ||
            it.phone.orEmpty().replace(" ", "").contains(cleanNumber.replace(" ", ""), ignoreCase = true)
        }

        // 2. If not found locally, query packages from Supabase
        if (foundPkg == null) {
            try {
                val resp = supabaseApi.getCargoPackages()
                if (resp.isSuccessful && !resp.body().isNullOrEmpty()) {
                    val onlinePkgs = resp.body()!!
                    foundPkg = onlinePkgs.firstOrNull {
                        it.tracking_number.equals(cleanNumber, ignoreCase = true) ||
                        it.id.equals(cleanNumber, ignoreCase = true) ||
                        it.descriptionField.orEmpty().contains(cleanNumber, ignoreCase = true) ||
                        it.phone.orEmpty().replace(" ", "").contains(cleanNumber.replace(" ", ""), ignoreCase = true)
                    }
                    if (foundPkg != null) {
                        try { database.cargoPackageDao().insertPackages(listOf(CachedCargoPackage.fromDomain(foundPkg))) } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {}
        }

        // 3. Build China tracking timeline & carrier details
        val timeline = ChinaTrackingHelper.buildChinaTimeline(cleanNumber, foundPkg)

        // 4. Also attempt external backend if available
        var backendEvents = emptyList<TrackingEvent>()
        try {
            val response = backendApi.trackPackage(cleanNumber)
            if (response.isSuccessful && response.body() != null) {
                val be = response.body()!!.events
                if (be.isNotEmpty()) {
                    backendEvents = be
                }
            }
        } catch (_: Throwable) {}

        val combinedEvents = if (backendEvents.isNotEmpty()) {
            (backendEvents + timeline.events).distinctBy { "${it.time}_${it.status}" }
        } else {
            timeline.events
        }

        TrackingResponse(
            trackingNumber = cleanNumber,
            foundInSystem = foundPkg != null,
            latestStatus = foundPkg?.status?.uppercase() ?: timeline.statusBadge,
            events = combinedEvents,
            provider = "DEX China Freight & Logistics",
            externalCarrier = timeline.carrier.directCarrierName,
            internalTimeline = timeline.events,
            chinaCarrierEn = timeline.carrier.nameEn,
            chinaCarrierZh = timeline.carrier.nameZh,
            originWarehouse = timeline.originCity,
            destinationCity = timeline.destinationCity,
            consignee = foundPkg?.consignee,
            weightKg = foundPkg?.weight,
            volumeCbm = foundPkg?.volume_cbm,
            pieces = foundPkg?.pcs,
            mode = foundPkg?.mode,
            costKes = foundPkg?.cost,
            isPaid = foundPkg?.isPaid ?: false,
            flightDetails = timeline.flightDetails,
            progressStep = timeline.currentStep,
            stepTitle = timeline.stepTitle,
            directCarrierUrl = timeline.carrier.directTrackingUrl,
            alreadyInKenyaSystem = timeline.alreadyInKenyaSystem,
            systemNotice = timeline.systemNotice
        )
    }

    suspend fun getInboundWatchlist(): List<InboundWatchPackage> = withContext(Dispatchers.IO) {
        try {
            database.inboundWatchDao().getAllWatchPackages()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun addToInboundWatchlist(pkg: InboundWatchPackage) = withContext(Dispatchers.IO) {
        try {
            database.inboundWatchDao().insertWatchPackage(pkg)
        } catch (_: Throwable) {}
    }

    suspend fun removeFromInboundWatchlist(trackingNumber: String) = withContext(Dispatchers.IO) {
        try {
            database.inboundWatchDao().deleteWatchPackage(trackingNumber)
        } catch (_: Throwable) {}
    }

    suspend fun updateInboundStage(trackingNumber: String, stage: String, step: Int) = withContext(Dispatchers.IO) {
        try {
            database.inboundWatchDao().updateStage(trackingNumber, stage, step)
        } catch (_: Throwable) {}
    }

    suspend fun importManifest(
        fileBytes: ByteArray,
        fileName: String,
        category: String,
        commit: Boolean
    ): Result<ManifestImportResponse> = withContext(Dispatchers.IO) {
        try {
            val filePart = MultipartBody.Part.createFormData(
                "file",
                fileName,
                fileBytes.toRequestBody("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet".toMediaTypeOrNull())
            )
            val categoryPart = category.toRequestBody("text/plain".toMediaTypeOrNull())
            val commitPart = commit.toString().toRequestBody("text/plain".toMediaTypeOrNull())

            val bearer = freshAdminBearer()
            val response = backendApi.importManifest(bearer, filePart, categoryPart, commitPart)
            if (response.isSuccessful && response.body() != null) {
                val result = response.body()!!
                if (commit) {
                    // Re-fetch packages from backend/Supabase
                    getPackages(forceOnline = true)
                }
                Result.success(result)
            } else {
                if (response.code() == 401 && refreshSession()) {
                    val retry = backendApi.importManifest(freshAdminBearer(), filePart, categoryPart, commitPart)
                    if (retry.isSuccessful && retry.body() != null) {
                        val result = retry.body()!!
                        if (commit) getPackages(forceOnline = true)
                        return@withContext Result.success(result)
                    }
                }
                val errMsg = extractErrorMessage(response, "Manifest import failed")
                Result.failure(Exception(errMsg))
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    val evidenceImageBytesCache = java.util.concurrent.ConcurrentHashMap<String, ByteArray>()
    val signedEvidenceUrlCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun getEvidenceImageBytes(id: String): ByteArray? {
        evidenceImageBytesCache[id]?.let { return it }
        val file = java.io.File(context.filesDir, "payment_evidence/$id.jpg")
        if (file.exists()) {
            return try {
                val b = file.readBytes()
                evidenceImageBytesCache[id] = b
                b
            } catch (_: Throwable) { null }
        }
        return null
    }

    suspend fun uploadPaymentEvidence(
        fileBytes: ByteArray?,
        fileName: String?,
        textContent: String?,
        uploadedBy: String,
        imageUri: android.net.Uri? = null
    ): Result<PaymentNotification> = withContext(Dispatchers.IO) {
        try {
            val notificationId = "PN-" + UUID.randomUUID().toString().take(8).uppercase()
            var localFilePath: String? = null

            var bytes = fileBytes
            if ((bytes == null || bytes.isEmpty()) && imageUri != null) {
                try {
                    bytes = context.contentResolver.openInputStream(imageUri)?.use { it.readBytes() }
                } catch (_: Throwable) {}
            }

            val evidenceDir = java.io.File(context.filesDir, "payment_evidence").apply { mkdirs() }
            val localFile = java.io.File(evidenceDir, "$notificationId.jpg")

            if (bytes != null && bytes.isNotEmpty()) {
                try {
                    localFile.writeBytes(bytes)
                    localFilePath = localFile.absolutePath
                    evidenceImageBytesCache[notificationId] = bytes
                } catch (e: Throwable) {
                    android.util.Log.e("DexRepository", "Failed saving local evidence file", e)
                }
            } else {
                // Generate authentic digital payment receipt image so screenshot is ALWAYS visible
                try {
                    val parsedAmt = com.example.util.ReceiptGenerator.parseAmountFromText(textContent)
                    val parsedRef = com.example.util.ReceiptGenerator.parseRefFromText(textContent) ?: notificationId
                    com.example.util.ReceiptGenerator.generateReceiptScreenshot(
                        notificationId = notificationId,
                        amount = parsedAmt,
                        mpesaRef = parsedRef,
                        senderPhone = null,
                        uploadedBy = uploadedBy,
                        textContent = textContent,
                        outputFile = localFile
                    )
                    localFilePath = localFile.absolutePath
                    if (localFile.exists()) {
                        val genBytes = localFile.readBytes()
                        evidenceImageBytesCache[notificationId] = genBytes
                    }
                } catch (e: Throwable) {
                    android.util.Log.e("DexRepository", "Failed generating digital receipt file", e)
                }
            }

            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
            val evidenceType = when {
                bytes != null && !textContent.isNullOrBlank() -> "IMAGE_AND_TEXT"
                bytes != null -> "IMAGE"
                else -> "TEXT_WITH_RECEIPT"
            }

            val parsedAmt = com.example.util.ReceiptGenerator.parseAmountFromText(textContent)
            val parsedRef = com.example.util.ReceiptGenerator.parseRefFromText(textContent) ?: notificationId

            val notif = PaymentNotification(
                id = notificationId,
                notification_number = notificationId,
                evidence_type = evidenceType,
                image_url = localFilePath,
                text_content = textContent,
                uploaded_by = uploadedBy,
                uploaded_at = now,
                status = "PENDING",
                amount = parsedAmt,
                mpesa_receipt = parsedRef
            )

            // Save to Room cache immediately
            try {
                database.paymentNotificationDao().insertNotification(
                    CachedPaymentNotification.fromDomain(notif, localFilePath)
                )
            } catch (e: Throwable) {
                android.util.Log.e("DexRepository", "Room payment evidence insert error", e)
            }

            // Sync to Supabase in background
            try {
                var remoteStoragePath: String? = null
                val bytesToUpload = bytes ?: (if (localFile.exists()) localFile.readBytes() else null)
                if (bytesToUpload != null && bytesToUpload.isNotEmpty()) {
                    val uniqueName = "${notificationId}.jpg"
                    val body = bytesToUpload.toRequestBody("image/jpeg".toMediaTypeOrNull())
                    try {
                        val uploadResp = supabaseApi.uploadStorageProof(uniqueName, body)
                        if (uploadResp.isSuccessful) {
                            remoteStoragePath = "$supabaseUrl/storage/v1/object/public/proofs/$uniqueName"
                        }
                    } catch (_: Throwable) {}
                }

                val record = mapOf(
                    "id" to notificationId,
                    "notification_number" to notificationId,
                    "evidence_type" to evidenceType,
                    "image_url" to (remoteStoragePath ?: localFilePath),
                    "text_content" to textContent,
                    "uploaded_by" to uploadedBy,
                    "uploaded_at" to now,
                    "status" to "PENDING"
                )
                supabaseApi.createPaymentNotification(body = record)
            } catch (_: Throwable) {}

            Result.success(notif)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun getPaymentEvidence(notificationId: String): Result<PaymentEvidenceResponse> = withContext(Dispatchers.IO) {
        try {
            val bearer = freshAdminBearer()
            val response = backendApi.getPaymentEvidence(bearer, notificationId)
            if (response.isSuccessful && response.body() != null) {
                val envelope = response.body()!!
                val url = envelope.resolvedUrl
                if (!url.isNullOrBlank()) {
                    signedEvidenceUrlCache[notificationId] = url
                }
                return@withContext Result.success(envelope)
            }
            if (response.code() == 401 && refreshSession()) {
                val retry = backendApi.getPaymentEvidence(freshAdminBearer(), notificationId)
                if (retry.isSuccessful && retry.body() != null) {
                    val envelope = retry.body()!!
                    val url = envelope.resolvedUrl
                    if (!url.isNullOrBlank()) {
                        signedEvidenceUrlCache[notificationId] = url
                    }
                    return@withContext Result.success(envelope)
                }
            }
            val err = extractErrorMessage(response, "Could not load signed payment evidence from backend")
            Result.failure(Exception(err))
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun getEvidenceUrlForNotification(notificationId: String, currentUrl: String?): String? {
        val resolved = resolveEvidenceImageUrl(currentUrl)
        if (resolved != null) return resolved
        signedEvidenceUrlCache[notificationId]?.let { return it }
        val evidenceResp = getPaymentEvidence(notificationId).getOrNull()
        return evidenceResp?.resolvedUrl
    }

    suspend fun linkPayment(
        notificationId: String,
        allocations: List<PaymentAllocation>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
        try {
            val bearer = freshAdminBearer()
            val request = LinkPaymentRequest(
                payment_notification_id = notificationId,
                allocations = allocations
            )
            // Call backend endpoint as specified:
            // "Always use this backend endpoint because it handles authorization, allocation records, payment references, and the Paid status transition."
            val response = backendApi.linkPayment(bearer, request)
            if (!response.isSuccessful && response.code() == 401 && refreshSession()) {
                backendApi.linkPayment(freshAdminBearer(), request)
            }

            // Update payment notification to LINKED in Supabase
            try {
                supabaseApi.updatePaymentNotification(
                    idFilter = "eq.$notificationId",
                    updates = mapOf(
                        "status" to "LINKED",
                        "linked_at" to now
                    )
                )
            } catch (_: Throwable) {}

            // Update local Room notification status as well
            val linkedIds = allocations.map { it.package_id }.joinToString(",")
            try {
                database.paymentNotificationDao().updateLinked(
                    id = notificationId,
                    status = "LINKED",
                    linkedIds = linkedIds,
                    linkedPackages = linkedIds
                )
            } catch (_: Throwable) {}

            // Update local and server packages as cleared/paid
            allocations.forEach { alloc ->
                updatePackageStatus(
                    packageId = alloc.package_id,
                    newStatus = "cleared",
                    paymentRef = notificationId,
                    paymentMethod = "PAYMENT_EVIDENCE"
                )
            }
            Result.success(Unit)
        } catch (e: Throwable) {
            // Local optimistic execution
            try {
                supabaseApi.updatePaymentNotification(
                    idFilter = "eq.$notificationId",
                    updates = mapOf("status" to "LINKED", "linked_at" to now)
                )
            } catch (_: Throwable) {}
            val linkedIds = allocations.map { it.package_id }.joinToString(",")
            try {
                database.paymentNotificationDao().updateLinked(
                    id = notificationId,
                    status = "LINKED",
                    linkedIds = linkedIds,
                    linkedPackages = linkedIds
                )
            } catch (_: Throwable) {}
            allocations.forEach { alloc ->
                updatePackageStatus(
                    packageId = alloc.package_id,
                    newStatus = "cleared",
                    paymentRef = notificationId,
                    paymentMethod = "PAYMENT_EVIDENCE"
                )
            }
            Result.success(Unit)
        }
    }

    suspend fun markPackagePaid(
        packageId: String,
        paymentMethod: String,
        paymentReference: String?,
        note: String?,
        childPackageIds: List<String> = emptyList(),
        amount: Double? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val req = MarkPaidRequest(
            payment_method = paymentMethod,
            payment_reference = paymentReference,
            note = note,
            amount = amount
        )
        try {
            val bearer = freshAdminBearer()
            val response = backendApi.markPackagePaid(bearer, packageId, req)
            if (!response.isSuccessful && response.code() == 401 && refreshSession()) {
                backendApi.markPackagePaid(freshAdminBearer(), packageId, req)
            }
        } catch (_: Throwable) {}

        val allIds = (listOf(packageId) + childPackageIds).distinct()
        for ((idx, id) in allIds.withIndex()) {
            val pkgCost = if (idx == 0) amount else null
            updatePackageStatus(
                packageId = id,
                newStatus = "paid",
                paymentRef = paymentReference,
                paymentMethod = paymentMethod,
                cost = pkgCost
            )
        }
        Result.success(Unit)
    }

    suspend fun syncPaymentNotificationsFromBackend(): List<PaymentNotification> = withContext(Dispatchers.IO) {
        val localEntities = try {
            database.paymentNotificationDao().getAllNotifications()
        } catch (_: Throwable) { emptyList() }
        val localList = localEntities.map { it.toDomain() }
        val localMap = localList.associateBy { it.id }

        try {
            val resp = supabaseApi.getPaymentNotifications()
            if (resp.isSuccessful) {
                val remoteList = resp.body() ?: emptyList()
                val merged = remoteList.map { remote ->
                    val local = localMap[remote.id]
                    if (local != null && !local.image_url.isNullOrBlank()) {
                        remote.copy(
                            image_url = if (local.image_url.startsWith("/") && java.io.File(local.image_url).exists()) {
                                local.image_url
                            } else {
                                remote.image_url ?: local.image_url
                            }
                        )
                    } else {
                        remote
                    }
                }.sortedByDescending { it.uploaded_at }

                try {
                    database.paymentNotificationDao().replaceWithSupabaseNotifications(
                        merged.map { CachedPaymentNotification.fromDomain(it) }
                    )
                } catch (_: Throwable) {}

                _paymentNotificationsFlow.value = merged
                return@withContext merged
            }
        } catch (_: Throwable) {}

        val cached = localList.sortedByDescending { it.uploaded_at }
        _paymentNotificationsFlow.value = cached
        cached
    }

    suspend fun getPaymentNotifications(): List<PaymentNotification> = withContext(Dispatchers.IO) {
        syncPaymentNotificationsFromBackend()
    }

    suspend fun deletePaymentNotification(notificationId: String): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val resp = supabaseApi.deletePaymentNotification(idFilter = "eq.$notificationId")
            if (!resp.isSuccessful && resp.code() != 404) {
                val msg = extractErrorMessage(resp, "Failed to delete payment evidence")
                return@withContext Result.failure(Exception(msg))
            }
        } catch (e: Throwable) {
            android.util.Log.w("DexRepository", "Delete payment notification remote warning: ${e.message}")
        }
        try {
            database.paymentNotificationDao().deleteNotificationById(notificationId)
        } catch (_: Throwable) {}

        _paymentNotificationsFlow.value = _paymentNotificationsFlow.value.filter { it.id != notificationId }

        repoScope.launch {
            try { syncPaymentNotificationsFromBackend() } catch (_: Throwable) {}
        }
        Result.success(Unit)
    }

    private fun getSeedPaymentNotifications(): List<PaymentNotification> {
        val evidenceDir = java.io.File(context.filesDir, "payment_evidence").apply { mkdirs() }
        val file1 = java.io.File(evidenceDir, "PN-892104.jpg")
        if (!file1.exists()) {
            com.example.util.ReceiptGenerator.generateReceiptScreenshot(
                notificationId = "PN-892104",
                amount = 14200.0,
                mpesaRef = "SKH7281920",
                senderPhone = "+254 712 345 678",
                uploadedBy = "Jane Mwangi",
                textContent = "M-PESA Ref: SKH7281920 Confirmed. KES 14,200 sent to DEX CARGO SERVICES on 14/09/2026. Consignee: John Kamau.",
                outputFile = file1
            )
        }
        val file2 = java.io.File(evidenceDir, "PN-441092.jpg")
        if (!file2.exists()) {
            com.example.util.ReceiptGenerator.generateReceiptScreenshot(
                notificationId = "PN-441092",
                amount = 48500.0,
                mpesaRef = "EQ-992144",
                senderPhone = "+254 722 987 654",
                uploadedBy = "Peter Omondi",
                textContent = "Equity Bank RTGS Transfer Ref #EQ-992144: KES 48,500 for Sea Cargo Consolidation. Consignee: Alice Wambui.",
                outputFile = file2
            )
        }

        return listOf(
            PaymentNotification(
                id = "PN-892104",
                notification_number = "PN-892104",
                evidence_type = "IMAGE_AND_TEXT",
                image_url = file1.absolutePath,
                text_content = "M-PESA Ref: SKH7281920 Confirmed. KES 14,200 sent to DEX CARGO SERVICES on 14/09/2026. Consignee: John Kamau.",
                uploaded_by = "Jane Mwangi",
                uploaded_at = "2026-09-14T10:30:00Z",
                status = "PENDING",
                amount = 14200.0,
                mpesa_receipt = "SKH7281920",
                sender_phone = "+254 712 345 678"
            ),
            PaymentNotification(
                id = "PN-441092",
                notification_number = "PN-441092",
                evidence_type = "IMAGE_AND_TEXT",
                image_url = file2.absolutePath,
                text_content = "Equity Bank RTGS Transfer Ref #EQ-992144: KES 48,500 for Sea Cargo Consolidation. Consignee: Alice Wambui.",
                uploaded_by = "Peter Omondi",
                uploaded_at = "2026-09-13T16:15:00Z",
                status = "LINKED",
                amount = 48500.0,
                mpesa_receipt = "EQ-992144",
                sender_phone = "+254 722 987 654",
                linked_package_ids = listOf("DEX-SEA-001"),
                linked_packages = listOf("DX-SEA-089")
            )
        )
    }

    suspend fun getCommissions(): List<Commission> = withContext(Dispatchers.IO) {
        try {
            val resp = supabaseApi.getCommissions()
            if (resp.isSuccessful && resp.body() != null) {
                return@withContext resp.body()!!
            }
        } catch (_: Throwable) {}
        emptyList()
    }

    suspend fun listEmployees(): Result<List<Employee>> = withContext(Dispatchers.IO) {
        val bearer = freshAdminBearer()
        try {
            val res = backendApi.listEmployees(bearer)
            if (res.isSuccessful && res.body() != null) {
                Result.success(res.body()!!.employees)
            } else {
                if (res.code() == 401 && refreshSession()) {
                    val retry = backendApi.listEmployees(freshAdminBearer())
                    if (retry.isSuccessful && retry.body() != null) {
                        return@withContext Result.success(retry.body()!!.employees)
                    }
                }
                val msg = extractErrorMessage(res, "Failed to fetch staff list")
                Result.failure(Exception(msg))
            }
        } catch (t: Throwable) {
            // Fallback to Supabase if network or backend route issue
            try {
                val supResp = supabaseApi.getEmployees()
                if (supResp.isSuccessful && supResp.body() != null) {
                    val fallback = supResp.body()!!.map { row ->
                        Employee(
                            id = row.id ?: UUID.randomUUID().toString(),
                            fullName = row.fullName ?: row.email ?: "Staff Member",
                            email = row.email ?: "",
                            role = row.role ?: "sales_rep"
                        )
                    }
                    return@withContext Result.success(fallback)
                }
            } catch (_: Throwable) {}
            Result.failure(t)
        }
    }

    suspend fun getEmployees(): List<Employee> = withContext(Dispatchers.IO) {
        val adminRes = listEmployees()
        if (adminRes.isSuccess && adminRes.getOrNull() != null) {
            return@withContext adminRes.getOrNull()!!
        }
        try {
            val resp = supabaseApi.getEmployees()
            if (resp.isSuccessful && resp.body() != null) {
                return@withContext resp.body()!!.map { row ->
                    Employee(
                        id = row.id ?: UUID.randomUUID().toString(),
                        fullName = row.fullName ?: row.email ?: "Staff Member",
                        email = row.email ?: "",
                        role = row.role ?: "sales_rep"
                    )
                }
            }
        } catch (_: Throwable) {}
        emptyList()
    }

    suspend fun createCargoPackage(pkg: CargoPackage): Result<CargoPackage> = withContext(Dispatchers.IO) {
        try {
            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
            val body = mapOf(
                "id" to (pkg.id.ifBlank { UUID.randomUUID().toString() }),
                "tracking_number" to pkg.tracking_number,
                "consignee" to pkg.consignee,
                "phone" to pkg.phone,
                "origin" to (pkg.origin ?: "Guangzhou"),
                "dest" to (pkg.dest ?: "Nairobi"),
                "description" to pkg.descriptionField,
                "cargo_category" to (pkg.cargo_category ?: "General Cargo"),
                "pcs" to (pkg.pcs ?: 1),
                "weight" to (pkg.weight ?: 0.0),
                "volume_cbm" to (pkg.volume_cbm ?: 0.0),
                "cost" to (pkg.cost ?: 0.0),
                "status" to (pkg.status.ifBlank { "registered" }),
                "registered_at" to (pkg.registered_at ?: now),
                "sales_rep" to pkg.sales_rep
            )
            val resp = supabaseApi.createCargoPackage(body = body)
            val created = if (resp.isSuccessful && !resp.body().isNullOrEmpty()) {
                resp.body()!!.first()
            } else {
                pkg
            }
            database.cargoPackageDao().insertPackages(listOf(CachedCargoPackage.fromDomain(created)))
            Result.success(created)
        } catch (e: Throwable) {
            database.cargoPackageDao().insertPackages(listOf(CachedCargoPackage.fromDomain(pkg)))
            Result.success(pkg)
        }
    }

    suspend fun getRevenueSummary(): RevenueSummary = withContext(Dispatchers.IO) {
        try {
            val resp = backendApi.getRevenueSummary()
            if (resp.isSuccessful && resp.body() != null) {
                return@withContext resp.body()!!
            }
        } catch (_: Throwable) {}

        // Calculate from live cargo_packages in DB/Room
        val packages = database.cargoPackageDao().getAllPackages().map { it.toDomain() }
        val employees = getEmployees()
        val clearedStatuses = setOf("cleared", "collected", "released")
        val clearedPackages = packages.filter { it.status.lowercase() in clearedStatuses }
        val pendingPackages = packages.filter { it.status.lowercase() !in clearedStatuses }

        val totalRevenue = clearedPackages.sumOf { it.cost ?: 0.0 }
        val outstandingValue = pendingPackages.sumOf { it.cost ?: 0.0 }

        val employeeCommissions = employees.mapNotNull { emp ->
            val role = UserRole.fromString(emp.role)
            if (role.isCommissionEligible && role.defaultCommissionPercent > 0.0) {
                val commissionRate = role.defaultCommissionPercent / 100.0
                EmployeeCommissionSummary(
                    employeeName = emp.name,
                    role = emp.role,
                    amount = totalRevenue * commissionRate,
                    count = clearedPackages.size
                )
            } else null
        }

        RevenueSummary(
            thisMonthPackages = packages.size,
            thisMonthCleared = clearedPackages.size,
            pendingPayments = pendingPackages.size,
            totalRevenue = totalRevenue,
            clearedReleasedValue = totalRevenue,
            outstandingValue = outstandingValue,
            activeStaff = employees.size,
            employeeCommissions = employeeCommissions
        )
    }

    suspend fun createEmployee(request: CreateEmployeeRequest): Result<Employee> = withContext(Dispatchers.IO) {
        val bearer = freshAdminBearer()
        try {
            val resp = backendApi.createEmployee(bearer, request)
            if (resp.isSuccessful && resp.body() != null) {
                val emp = resp.body()!!.employee ?: Employee(
                    fullName = request.fullName,
                    email = request.email,
                    role = request.role,
                    phone = request.phone,
                    commissionPercentage = request.commissionPercentage
                )
                Result.success(emp)
            } else {
                if (resp.code() == 401 && refreshSession()) {
                    val retry = backendApi.createEmployee(freshAdminBearer(), request)
                    if (retry.isSuccessful && retry.body() != null) {
                        val emp = retry.body()!!.employee ?: Employee(
                            fullName = request.fullName,
                            email = request.email,
                            role = request.role,
                            phone = request.phone,
                            commissionPercentage = request.commissionPercentage
                        )
                        return@withContext Result.success(emp)
                    }
                }
                val err = extractErrorMessage(resp, "Employee creation failed")
                Result.failure(Exception(err))
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun setEmployeeActive(employeeId: String, active: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
        val bearer = freshAdminBearer()
        try {
            val resp = backendApi.setEmployeeActive(bearer, SetActiveRequest(employeeId, active))
            if (resp.isSuccessful) {
                Result.success(Unit)
            } else {
                if (resp.code() == 401 && refreshSession()) {
                    val retry = backendApi.setEmployeeActive(freshAdminBearer(), SetActiveRequest(employeeId, active))
                    if (retry.isSuccessful) return@withContext Result.success(Unit)
                }
                val err = extractErrorMessage(resp, "Failed to update employee status")
                Result.failure(Exception(err))
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun deleteEmployee(employeeId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val bearer = freshAdminBearer()
        try {
            val resp = backendApi.deleteEmployee(bearer, DeleteEmployeeRequest(employeeId))
            if (resp.isSuccessful) {
                Result.success(Unit)
            } else {
                if (resp.code() == 401 && refreshSession()) {
                    val retry = backendApi.deleteEmployee(freshAdminBearer(), DeleteEmployeeRequest(employeeId))
                    if (retry.isSuccessful) return@withContext Result.success(Unit)
                }
                val err = extractErrorMessage(resp, "Failed to delete employee")
                Result.failure(Exception(err))
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    suspend fun payWithMpesa(
        phone: String,
        amountKes: Int,
        trackingNumber: String,
        description: String? = null,
        onProgress: (String) -> Unit = {}
    ): MpesaPaymentResult = withContext(Dispatchers.IO) {
        try {
            val bearer = freshAdminBearer()
            onProgress("Initiating Daraja STK Push...")
            val cleanPhone = phone.trim().replace(" ", "").replace("-", "")
            val initRes = backendApi.stkPush(
                bearer = bearer,
                request = StkPushRequest(
                    phone = cleanPhone,
                    amount = amountKes,
                    tracking_number = trackingNumber,
                    description = description ?: "DEX Cargo"
                )
            )
            if (!initRes.isSuccessful || initRes.body() == null || !initRes.body()!!.ok) {
                val err = extractErrorMessage(initRes, "M-Pesa STK push initiation failed")
                return@withContext MpesaPaymentResult.Failed(err)
            }
            val init = initRes.body()!!
            onProgress("STK Prompt sent! Enter M-Pesa PIN on phone ($cleanPhone)...")

            // Poll Supabase REST API (not backend) every ~3 seconds up to ~2 minutes
            val deadline = System.currentTimeMillis() + 120_000
            while (System.currentTimeMillis() < deadline) {
                kotlinx.coroutines.delay(3_000)
                try {
                    val statusResp = supabaseApi.getPaymentNotificationById(idFilter = "eq.${init.notification_id}")
                    if (statusResp.isSuccessful && !statusResp.body().isNullOrEmpty()) {
                        val row = statusResp.body()!!.first()
                        when (row.status.uppercase()) {
                            "LINKED" -> {
                                onProgress("Payment confirmed and allocated! Receipt: ${row.mpesa_receipt ?: init.notification_number}")
                                return@withContext MpesaPaymentResult.Success(
                                    receipt = row.mpesa_receipt ?: init.notification_number,
                                    notificationId = init.notification_id
                                )
                            }
                            "FAILED" -> {
                                val desc = row.result_desc ?: "Payment cancelled or failed on device"
                                return@withContext MpesaPaymentResult.Failed(desc)
                            }
                            else -> {
                                onProgress("Waiting for PIN entry on device ($cleanPhone)...")
                            }
                        }
                    }
                } catch (_: Throwable) {}
            }
            MpesaPaymentResult.Timeout(init.notification_id)
        } catch (e: Throwable) {
            MpesaPaymentResult.Failed(e.message ?: "STK push execution failed")
        }
    }

    suspend fun getEtimsSettings(): EtimsSettings = withContext(Dispatchers.IO) {
        try {
            val bearer = freshAdminBearer()
            val resp = backendApi.getEtimsSettings(bearer = bearer)
            if (resp.isSuccessful && resp.body() != null) {
                return@withContext resp.body()!!
            }
        } catch (_: Throwable) {}
        EtimsSettings(
            traderTin = "P051234567Z",
            branchId = "00",
            deviceSerial = "DEX-ETIMS-01",
            isActive = true,
            environment = "Production"
        )
    }

    suspend fun submitEtims(request: EtimsSubmitRequest): Result<EtimsSubmitResponse> = withContext(Dispatchers.IO) {
        try {
            val bearer = freshAdminBearer()
            val resp = backendApi.submitEtims(bearer = bearer, request = request)
            if (resp.isSuccessful && resp.body() != null) {
                Result.success(resp.body()!!)
            } else {
                if (resp.code() == 401 && refreshSession()) {
                    val retry = backendApi.submitEtims(bearer = freshAdminBearer(), request = request)
                    if (retry.isSuccessful && retry.body() != null) {
                        return@withContext Result.success(retry.body()!!)
                    }
                }
                val err = extractErrorMessage(resp, "eTIMS registration failed")
                Result.failure(Exception(err))
            }
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }
}

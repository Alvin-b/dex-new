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
            var employeeId = ""
            try {
                val empResp = supabaseApi.getEmployees(userIdFilter = "eq.${user.id}")
                if (empResp.isSuccessful && !empResp.body().isNullOrEmpty()) {
                    val emp = empResp.body()!!.first()
                    employeeId = emp.id.orEmpty()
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
                refreshToken = refreshToken,
                employeeId = employeeId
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
            val file = java.io.File(raw.removePrefix("file://"))
            return if (file.exists()) raw else null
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
            // Desktop parity: payment state, customs clearance and physical
            // handover are separate. "paid"/"part_paid"/"unpaid"/"invoice"
            // set payment_status only; "cleared" stamps cleared_at only;
            // "collected"/"released" hand the cargo over (collected_at).
            val existing = try {
                database.cargoPackageDao().getPackageById(packageId)?.toDomain()
            } catch (_: Throwable) { null }
            val key = newStatus.lowercase().trim()

            val updates = mutableMapOf<String, Any?>("updated_at" to now)
            var nextStatus = existing?.status ?: "registered"
            var nextPaymentStatus = existing?.payment_status
            var nextPaidAt = existing?.paid_at
            var nextClearedAt = existing?.cleared_at
            var nextCollectedAt = existing?.collected_at
            var nextPaymentMethod = existing?.payment_method
            var nextPaymentRef = existing?.payment_ref
            var nextCost = existing?.cost

            when (key) {
                "paid", "part_paid", "part paid", "unpaid", "invoice" -> {
                    val pay = when (key) {
                        "part paid" -> "part_paid"
                        else -> key
                    }
                    updates["payment_status"] = pay
                    nextPaymentStatus = pay
                    if (pay == "paid") {
                        updates["paid_at"] = now
                        nextPaidAt = now
                    }
                    if (!paymentRef.isNullOrBlank()) {
                        updates["payment_ref"] = paymentRef
                        nextPaymentRef = paymentRef
                    }
                    if (!paymentMethod.isNullOrBlank()) {
                        updates["payment_method"] = paymentMethod
                        nextPaymentMethod = paymentMethod
                    }
                }
                "cleared" -> {
                    updates["cleared_at"] = now
                    nextClearedAt = now
                    if (!paymentRef.isNullOrBlank()) {
                        updates["payment_ref"] = paymentRef
                        nextPaymentRef = paymentRef
                    }
                    if (!paymentMethod.isNullOrBlank()) {
                        updates["payment_method"] = paymentMethod
                        nextPaymentMethod = paymentMethod
                    }
                }
                "collected", "released" -> {
                    // Physical release goes through the backend when possible;
                    // it only stamps collected_at and never touches payment.
                    var backendOk = false
                    try {
                        val bearer = freshAdminBearer()
                        var resp = backendApi.releasePackage(bearer, packageId)
                        if (!resp.isSuccessful && resp.code() == 401 && refreshSession()) {
                            resp = backendApi.releasePackage(freshAdminBearer(), packageId)
                        }
                        backendOk = resp.isSuccessful
                    } catch (_: Throwable) {}
                    if (!backendOk) {
                        updates["collected_at"] = now
                        updates["status"] = "collected"
                    }
                    nextCollectedAt = now
                    nextStatus = "collected"
                    if (!paymentRef.isNullOrBlank()) {
                        updates["payment_ref"] = paymentRef
                        nextPaymentRef = paymentRef
                    }
                    if (!paymentMethod.isNullOrBlank()) {
                        updates["payment_method"] = paymentMethod
                        nextPaymentMethod = paymentMethod
                    }
                }
                else -> {
                    updates["status"] = newStatus
                    nextStatus = newStatus
                }
            }
            if (cost != null && cost >= 0) {
                updates["cost"] = cost
                nextCost = cost
            }
            if (!collectorName.isNullOrBlank()) {
                updates["consignee"] = collectorName
            }
            if (!collectorPhone.isNullOrBlank()) {
                updates["phone"] = collectorPhone
            }
            try {
                supabaseApi.updateCargoPackage(idFilter = "eq.$packageId", updates = updates)
            } catch (_: Throwable) {}
            try {
                database.cargoPackageDao().updateLifecycle(
                    id = packageId,
                    status = nextStatus,
                    paymentStatus = nextPaymentStatus,
                    paidAt = nextPaidAt,
                    clearedAt = nextClearedAt,
                    collectedAt = nextCollectedAt,
                    paymentMethod = nextPaymentMethod,
                    paymentRef = nextPaymentRef,
                    cost = nextCost
                )
            } catch (_: Throwable) {}
            Result.success(Unit)
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Physical cargo handover. Requires the package to be fully paid and not
     * already released (desktop releaseCargo). Calls the backend release
     * endpoint; falls back to stamping collected_at directly.
     */
    suspend fun releaseCargo(packageId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val existing = try {
            database.cargoPackageDao().getPackageById(packageId)?.toDomain()
        } catch (_: Throwable) { null }
        if (existing != null && !existing.canBeCollected) {
            return@withContext Result.failure(
                IllegalStateException("Package is not ready for release (fully paid and not yet collected required).")
            )
        }
        updatePackageStatus(packageId = packageId, newStatus = "collected")
    }

    suspend fun track(trackingNumber: String): TrackingResponse = withContext(Dispatchers.IO) {
        val cleanNumber = trackingNumber.trim()
        val normalizedQuery = cleanNumber.replace(" ", "")

        fun matchesPackage(pkg: CargoPackage): Boolean {
            return pkg.tracking_number.equals(cleanNumber, ignoreCase = true) ||
                pkg.id.equals(cleanNumber, ignoreCase = true) ||
                pkg.effectiveWarehouseReceipt.orEmpty().equals(cleanNumber, ignoreCase = true) ||
                pkg.tracking_number.contains(cleanNumber, ignoreCase = true) ||
                pkg.descriptionField.orEmpty().contains(cleanNumber, ignoreCase = true) ||
                pkg.phone.orEmpty().replace(" ", "").let { it.isNotBlank() && normalizedQuery.length >= 6 && it.contains(normalizedQuery, ignoreCase = true) }
        }

        // 1. Try targeted lookup directly in Supabase first so packages beyond the cached 500 are found
        var foundPkg: CargoPackage? = null
        try {
            val targetedResp = supabaseApi.searchCargoPackagesByTracking(
                trackingFilter = "ilike.*$cleanNumber*"
            )
            if (targetedResp.isSuccessful && !targetedResp.body().isNullOrEmpty()) {
                val matches = targetedResp.body()!!
                foundPkg = matches.firstOrNull { it.tracking_number.equals(cleanNumber, ignoreCase = true) }
                    ?: matches.firstOrNull()
                if (foundPkg != null) {
                    try { database.cargoPackageDao().insertPackages(listOf(CachedCargoPackage.fromDomain(foundPkg))) } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}

        // 2. Fallback to local Room cache (matches tracking #, id, receipt, description, or phone)
        if (foundPkg == null) {
            val allLocal = try { database.cargoPackageDao().getAllPackages().map { it.toDomain() } } catch (_: Throwable) { emptyList() }
            foundPkg = allLocal.firstOrNull { it.tracking_number.equals(cleanNumber, ignoreCase = true) || it.id.equals(cleanNumber, ignoreCase = true) }
                ?: allLocal.firstOrNull { matchesPackage(it) }
        }

        // 3. Broader Supabase fallback if still not found locally
        if (foundPkg == null) {
            try {
                val resp = supabaseApi.getCargoPackages()
                if (resp.isSuccessful && !resp.body().isNullOrEmpty()) {
                    val onlinePkgs = resp.body()!!
                    foundPkg = onlinePkgs.firstOrNull { it.tracking_number.equals(cleanNumber, ignoreCase = true) || it.id.equals(cleanNumber, ignoreCase = true) }
                        ?: onlinePkgs.firstOrNull { matchesPackage(it) }
                    if (foundPkg != null) {
                        try { database.cargoPackageDao().insertPackages(listOf(CachedCargoPackage.fromDomain(foundPkg))) } catch (_: Throwable) {}
                    }
                }
            } catch (_: Throwable) {}
        }

        // 4. Build honest DEX record timeline (zero fabricated events or flight numbers)
        val dexTimeline = ChinaTrackingHelper.buildChinaTimeline(cleanNumber, foundPkg)
        val defaultLookups = ChinaTrackingHelper.defaultManualLookups(cleanNumber)

        // 5. Query live backend tracking endpoint with bearer auth + 401 refresh retry
        var backendBody: TrackingResponse? = null
        var backendNotice: String? = null
        try {
            var response = backendApi.trackPackage(freshAdminBearer(), cleanNumber)
            if (!response.isSuccessful && response.code() == 401 && refreshSession()) {
                response = backendApi.trackPackage(freshAdminBearer(), cleanNumber)
            }
            if (response.isSuccessful && response.body() != null) {
                backendBody = response.body()
            } else {
                backendNotice = when (response.code()) {
                    401, 403 -> "Live carrier API is currently unavailable (auth rejected). Use the carrier trackers below."
                    404 -> "No live carrier scans returned for this tracking number. Try the carrier trackers below."
                    else -> "Live carrier tracking temporarily unavailable (HTTP ${response.code()}). Try the carrier trackers below."
                }
            }
        } catch (_: Throwable) {
            backendNotice = "Could not reach live carrier tracking service. Check your connection or use the carrier trackers below."
        }

        val backendEvents = buildList {
            backendBody?.events?.let { addAll(it) }
            backendBody?.externalTimeline?.let { addAll(it) }
            backendBody?.internalTimeline?.let { addAll(it) }
        }
        val combinedEvents = (backendEvents + dexTimeline.events)
            .filter { it.status.isNotBlank() }
            .distinctBy { "${it.time.orEmpty()}_${it.status}" }

        val mergedManualLookup = defaultLookups + (backendBody?.manual_lookup ?: emptyMap())
        val isFoundInDex = foundPkg != null || backendBody?.isFoundInDex == true
        val resolvedNotice = backendBody?.systemNotice?.takeIf { it.isNotBlank() }
            ?: if (foundPkg != null) dexTimeline.systemNotice else (backendNotice ?: dexTimeline.systemNotice)

        TrackingResponse(
            trackingNumber = backendBody?.trackingNumber?.takeIf { it.isNotBlank() } ?: cleanNumber,
            foundInSystem = isFoundInDex,
            found_in_dex = backendBody?.found_in_dex ?: (foundPkg != null),
            latestStatus = backendBody?.latestStatus?.takeIf { it.isNotBlank() }
                ?: if (foundPkg != null) dexTimeline.statusBadge else if (backendEvents.isNotEmpty()) backendEvents.first().status else "EXTERNAL LOOKUP",
            events = combinedEvents,
            provider = backendBody?.provider ?: if (backendBody != null) "DEX Live Tracking" else "DEX Warehouse",
            externalCarrier = backendBody?.externalCarrier ?: dexTimeline.carrier.directCarrierName,
            internalTimeline = backendBody?.internalTimeline?.takeIf { it.isNotEmpty() } ?: dexTimeline.events,
            externalTimeline = backendBody?.externalTimeline ?: emptyList(),
            chinaCarrierEn = backendBody?.chinaCarrierEn ?: dexTimeline.carrier.nameEn,
            chinaCarrierZh = backendBody?.chinaCarrierZh ?: dexTimeline.carrier.nameZh,
            originWarehouse = backendBody?.originWarehouse ?: dexTimeline.originCity,
            destinationCity = backendBody?.destinationCity ?: dexTimeline.destinationCity,
            consignee = backendBody?.consignee ?: foundPkg?.consignee,
            weightKg = backendBody?.weightKg ?: foundPkg?.weight,
            volumeCbm = backendBody?.volumeCbm ?: foundPkg?.volume_cbm,
            pieces = backendBody?.pieces ?: foundPkg?.pcs,
            mode = backendBody?.mode ?: foundPkg?.mode,
            costKes = backendBody?.costKes ?: foundPkg?.cost,
            isPaid = foundPkg?.isPaid ?: backendBody?.isPaid ?: false,
            flightDetails = backendBody?.flightDetails ?: dexTimeline.flightDetails,
            progressStep = when {
                backendBody?.progressStep != null && backendBody.progressStep > 1 -> backendBody.progressStep
                foundPkg != null -> dexTimeline.currentStep
                backendEvents.isNotEmpty() -> 2
                else -> 1
            },
            stepTitle = backendBody?.stepTitle ?: dexTimeline.stepTitle,
            directCarrierUrl = backendBody?.directCarrierUrl?.takeIf { it.isNotBlank() } ?: dexTimeline.carrier.directTrackingUrl,
            alreadyInKenyaSystem = backendBody?.alreadyInKenyaSystem == true || foundPkg != null,
            systemNotice = resolvedNotice,
            manual_lookup = mergedManualLookup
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

            val hasImageBytes = bytes != null && bytes.isNotEmpty()
            if (hasImageBytes) {
                try {
                    localFile.writeBytes(bytes!!)
                    localFilePath = localFile.absolutePath
                    evidenceImageBytesCache[notificationId] = bytes
                } catch (e: Throwable) {
                    android.util.Log.e("DexRepository", "Failed saving local evidence file", e)
                }
            }

            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US).format(java.util.Date())
            val evidenceType = when {
                hasImageBytes && !textContent.isNullOrBlank() -> "IMAGE_AND_TEXT"
                hasImageBytes -> "IMAGE"
                else -> "TEXT"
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
                mpesa_receipt = parsedRef,
                has_image = hasImageBytes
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

            // Linked evidence marks the packages Paid (payment only; physical
            // release stays a separate action, as on desktop).
            allocations.forEach { alloc ->
                updatePackageStatus(
                    packageId = alloc.package_id,
                    newStatus = "paid",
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
                    newStatus = "paid",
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
                "sales_rep" to pkg.sales_rep,
                "payment_status" to pkg.payment_status,
                "commission_employee_id" to pkg.commission_employee_id,
                "location" to pkg.location,
                "warehouse_location" to pkg.warehouse_location,
                "assigned_to" to pkg.assigned_to,
                "registered_by" to pkg.registered_by,
                "chargeable_weight" to pkg.chargeable_weight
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
        // Desktop roadmap rule: paid/cleared counts as released for metrics.
        val clearedPackages = packages.filter { it.countsAsReleased }
        val pendingPackages = packages.filter { !it.countsAsReleased }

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

    // ------------------------------------------------------------------
    // Staff permissions (public.staff_permissions) — desktop parity.
    // Fail-soft: any error returns the role defaults so an unapplied
    // migration or missing table never locks staff out.
    // ------------------------------------------------------------------

    suspend fun getPermissionsForEmployee(employeeId: String): PermissionGrant? =
        withContext(Dispatchers.IO) {
            if (employeeId.isBlank()) return@withContext null
            try {
                val resp = supabaseApi.getStaffPermissions(employeeIdFilter = "eq.$employeeId")
                if (resp.isSuccessful) {
                    val row = resp.body()?.firstOrNull()
                    val perms = row?.get("permissions") as? Map<*, *>
                    val normalized = perms?.entries?.associate { it.key.toString() to it.value }
                    return@withContext PermissionCatalog.fromStored(normalized)
                }
            } catch (_: Throwable) {}
            null
        }

    suspend fun savePermissionsForEmployee(
        employeeId: String,
        grant: PermissionGrant
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val now = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
                .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                .format(java.util.Date())
            val body = mapOf<String, Any?>(
                "employee_id" to employeeId,
                "permissions" to PermissionCatalog.toStored(grant),
                "updated_at" to now
            )
            val resp = supabaseApi.upsertStaffPermissions(body = body)
            if (resp.isSuccessful) Result.success(Unit)
            else Result.failure(IllegalStateException("Save failed (${resp.code()})"))
        } catch (e: Throwable) {
            Result.failure(e)
        }
    }

    /**
     * Resolve the signed-in user's effective grant: employees lookup by
     * user_id, then staff_permissions. Admins always get full access.
     * Result is cached in SessionManager (desktop dexAccess/dexPerm).
     */
    suspend fun resolveMyPermissions(session: UserSession): PermissionGrant =
        withContext(Dispatchers.IO) {
            if (session.role == UserRole.ADMIN) {
                return@withContext PermissionGrant(PermissionCatalog.SCREEN_IDS, PermissionCatalog.ACTION_IDS)
            }
            var employeeId = session.employeeId
            if (employeeId.isBlank()) {
                try {
                    val empResp = supabaseApi.getEmployees(userIdFilter = "eq.${session.id}")
                    if (empResp.isSuccessful && !empResp.body().isNullOrEmpty()) {
                        employeeId = empResp.body()!!.first().id.orEmpty()
                        if (employeeId.isNotBlank()) {
                            sessionManager.saveSession(session.copy(employeeId = employeeId))
                        }
                    }
                } catch (_: Throwable) {}
            }
            val grant = getPermissionsForEmployee(employeeId)
                ?: PermissionCatalog.defaultsFor(session.role.roleKey)
            try { sessionManager.savePermissions(grant) } catch (_: Throwable) {}
            grant
        }

    // ------------------------------------------------------------------
    // Announcements (public.broadcast_messages) — desktop parity.
    // ------------------------------------------------------------------

    suspend fun getBroadcasts(): List<Announcement> = withContext(Dispatchers.IO) {
        try {
            val resp = supabaseApi.getBroadcastMessages()
            if (resp.isSuccessful) resp.body().orEmpty() else emptyList()
        } catch (_: Throwable) {
            emptyList()
        }
    }

    suspend fun sendBroadcast(message: String, target: String, sender: String): Result<Announcement> =
        withContext(Dispatchers.IO) {
            try {
                val trimmed = message.trim()
                require(trimmed.isNotEmpty()) { "Message is empty" }
                val nowMs = System.currentTimeMillis()
                val ts = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", java.util.Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                    .format(java.util.Date(nowMs))
                val id = "BC-$nowMs-" + (100000000000L + (Math.random() * 900000000000L).toLong()).toString()
                val body = mapOf<String, Any?>(
                    "id" to id,
                    "message" to trimmed,
                    "target" to target.ifBlank { "all" },
                    "sender" to sender.ifBlank { "Admin" },
                    "timestamp" to ts,
                    "created_at" to ts
                )
                val resp = supabaseApi.createBroadcastMessage(body = body)
                val created = resp.body()?.firstOrNull()
                if (resp.isSuccessful && created != null) {
                    Result.success(created)
                } else {
                    Result.failure(IllegalStateException("Send failed (${resp.code()})"))
                }
            } catch (e: Throwable) {
                Result.failure(e)
            }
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
}

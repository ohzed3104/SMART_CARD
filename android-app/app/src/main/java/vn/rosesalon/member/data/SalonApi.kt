package vn.rosesalon.member.data

import android.content.Context
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

class SessionStore(context: Context) {
    private val prefs = context.getSharedPreferences("rose_salon_member_prefs", Context.MODE_PRIVATE)
    private val gson = Gson()

    fun loadBaseUrl(): String = prefs.getString("base_url", "http://10.0.2.2:8081") ?: "http://10.0.2.2:8081"

    fun saveBaseUrl(url: String) {
        prefs.edit().putString("base_url", url.trim().trimEnd('/')).apply()
    }

    fun loadSession(): CustomerSession? {
        val raw = prefs.getString("session_json", null) ?: return null
        return runCatching { gson.fromJson(raw, CustomerSession::class.java) }.getOrNull()
    }

    fun saveSession(session: CustomerSession?) {
        if (session == null) {
            prefs.edit().remove("session_json").apply()
        } else {
            prefs.edit().putString("session_json", gson.toJson(session)).apply()
        }
    }
}

class SalonApi(initialBaseUrl: String = "http://10.0.2.2:8081") {
    @Volatile
    var baseUrl: String = initialBaseUrl.trimEnd('/')

    @Volatile
    var token: String? = null

    private val gson = Gson()
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun login(phone: String, password: String): CustomerSession =
        post("/api/customer/login", mapOf("phone" to phone, "password" to password), CustomerSession::class.java)

    suspend fun register(phone: String, password: String, fullName: String, branchCode: String = "RS01"): CustomerSession =
        post(
            "/api/customer/register",
            mapOf("phone" to phone, "password" to password, "fullName" to fullName, "branchCode" to branchCode),
            CustomerSession::class.java
        )

    suspend fun dashboard(): CustomerDashboard =
        get("/api/customer/dashboard", CustomerDashboard::class.java)

    suspend fun createBooking(
        serviceIds: List<Int>,
        stylist: String,
        branchCode: String,
        appointmentTime: String,
        note: String
    ): BookingRecord = post(
        "/api/customer/bookings",
        mapOf(
            "serviceIds" to serviceIds,
            "stylist" to stylist,
            "branchCode" to branchCode,
            "appointmentTime" to appointmentTime,
            "note" to note
        ),
        BookingRecord::class.java
    )

    suspend fun cancelBooking(bookingId: String): BookingRecord =
        post("/api/customer/bookings/cancel", mapOf("bookingId" to bookingId), BookingRecord::class.java)

    suspend fun createSepayOrder(amount: Int): SepayOrder =
        post("/api/customer/sepay/create", mapOf("amount" to amount), SepayOrder::class.java)

    suspend fun checkSepayStatus(orderCode: String): SepayStatusResponse =
        get("/api/customer/sepay/status?orderCode=$orderCode", SepayStatusResponse::class.java)

    suspend fun reportCardLost(): CardState =
        post("/api/customer/report-lost", emptyMap<String, Any>(), CardState::class.java)

    suspend fun changePin(oldPin: String, newPin: String): CardState =
        post("/api/customer/change-pin", mapOf("oldPin" to oldPin, "newPin" to newPin), CardState::class.java)

    suspend fun uploadPhoto(dataUrl: String): CardState =
        post("/api/customer/photo", mapOf("dataUrl" to dataUrl), CardState::class.java)

    suspend fun logout() {
        runCatching { post("/api/auth/logout", emptyMap<String, Any>(), Map::class.java) }
        token = null
    }

    fun photoUrl(cardId: String, version: Int = 0): String = "$baseUrl/api/card/photo?cardId=$cardId&v=$version"

    private suspend fun <T> get(path: String, clazz: Class<T>): T = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(baseUrl + path).get()
        token?.let { builder.header("X-Session-Token", it) }
        execute(builder.build(), clazz)
    }

    private suspend fun <T> post(path: String, body: Any, clazz: Class<T>): T = withContext(Dispatchers.IO) {
        val payload = gson.toJson(body).toRequestBody(jsonType)
        val builder = Request.Builder().url(baseUrl + path).post(payload)
        token?.let { builder.header("X-Session-Token", it) }
        execute(builder.build(), clazz)
    }

    private fun <T> execute(request: Request, clazz: Class<T>): T {
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw IOException("Không kết nối được tới máy chủ Salon ($baseUrl)")
        }
        response.use { res ->
            val text = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val err = runCatching { gson.fromJson(text, ApiErrorBody::class.java)?.error }.getOrNull()
                throw IOException(err ?: "Lỗi máy chủ (HTTP ${res.code})")
            }
            return gson.fromJson(text, clazz)
        }
    }
}

package com.example.doglens.ui.premium

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.doglens.R
import com.example.doglens.data.remote.premiumApiBaseUrl
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

enum class PremiumPlan(val id: String, val title: Int) {
    MONTH("month", R.string.premium_monthly),
    YEAR("year", R.string.premium_yearly)
}

data class PremiumPrice(val amount: Int, val days: Int)
data class RecognitionLimits(val free: Int, val month: Int, val year: Int, val windowHours: Int)

data class PremiumWebCheckout(val url: Uri, val form: String?)

data class PremiumQrCheckout(
    val orderId: String,
    val bankName: String,
    val bankAccount: String,
    val recipient: String,
    val content: String,
    val amount: Int,
    val imageBase64: String
)

data class PremiumCheckoutState(
    val plan: PremiumPlan = PremiumPlan.YEAR,
    val prices: Map<PremiumPlan, PremiumPrice> = emptyMap(),
    val recognitionLimits: RecognitionLimits? = null,
    val pendingPrice: PremiumPrice? = null,
    val gatewayAvailable: Boolean = true,
    val loading: Boolean = false,
    val status: String = "none",
    val premiumUntil: Long = 0,
    val premiumActive: Boolean = false,
    val currentPlan: PremiumPlan? = null,
    val availablePlans: Set<PremiumPlan> = emptySet(),
    val resumeWeb: PremiumWebCheckout? = null,
    val openWeb: PremiumWebCheckout? = null,
    val resumeQr: PremiumQrCheckout? = null,
    val openQr: PremiumQrCheckout? = null,
    val error: String? = null
) {
    fun displayPrice(plan: PremiumPlan): PremiumPrice? =
        pendingPrice?.takeIf { this.plan == plan } ?: prices[plan]

    fun canResume(plan: PremiumPlan): Boolean =
        plan == this.plan && plan in availablePlans && (resumeWeb != null || resumeQr != null)

    fun canStart(plan: PremiumPlan): Boolean =
        !loading && gatewayAvailable && plan in availablePlans && prices.containsKey(plan) &&
            status != "pending" && status != "review" && (status != "preparing" || plan == this.plan)
}

class PremiumViewModel(private val saved: SavedStateHandle) : ViewModel() {
    private val mutableState = MutableStateFlow(
        PremiumCheckoutState(plan = saved.get<PremiumPlan>("plan") ?: PremiumPlan.YEAR)
    )
    val state = mutableState.asStateFlow()
    private val auth = FirebaseAuth.getInstance()

    fun resumeCheckout(plan: PremiumPlan) {
        val current = state.value
        val uid = auth.currentUser?.uid
        if (uid == null || saved.get<String>("uid") != uid) {
            refresh()
        } else if (!current.loading && current.gatewayAvailable && current.canResume(plan)) {
            mutableState.value = current.copy(openWeb = current.resumeWeb, openQr = current.resumeQr, error = null)
        }
    }

    fun checkout(plan: PremiumPlan, confirmedPrice: PremiumPrice) {
        val current = state.value
        if (!current.canStart(plan) || current.prices[plan] != confirmedPrice) return

        runRequest {
            if (saved.get<PremiumPlan>("plan") != plan) saved.remove<String>("requestId")
            saved["plan"] = plan
            val requestId = saved.get<String>("requestId") ?: UUID.randomUUID().toString()
            saved["requestId"] = requestId
            val result = api("/checkout", JSONObject()
                .put("plan", plan.id)
                .put("expectedAmount", confirmedPrice.amount)
                .put("expectedDays", confirmedPrice.days)
                .put("requestId", requestId))
            val orderId = result.getString("orderId")
            val qr = readQr(result, orderId)
            val web = if (qr == null) checkNotNull(readWebCheckout(result)) else null
            saved["orderId"] = orderId
            mutableState.value = state.value.copy(
                status = "pending", plan = plan, pendingPrice = confirmedPrice,
                resumeWeb = web, openWeb = web, resumeQr = qr, openQr = qr
            )
        }
    }

    fun refresh() = runRequest {
        val orderId = saved.get<String>("orderId")
        val result = try {
            api(if (orderId == null) "/status" else "/status?orderId=$orderId")
        } catch (error: PaymentError) {
            if (orderId == null || error.code != "404") throw error
            saved.remove<String>("orderId")
            api("/status")
        }
        val status = result.getString("status")
        val pendingPlan = PremiumPlan.entries.firstOrNull {
            (status == "pending" || status == "preparing") && it.id == result.optString("plan")
        }
        val plans = result.optJSONObject("plans")
        val currentPlan = PremiumPlan.entries.find { it.id == result.optString("currentPlan") }
        val available = result.optJSONArray("availablePlans")
        val limits = result.optJSONObject("recognitionLimits")?.let { quota ->
            RecognitionLimits(quota.getInt("free"), quota.getInt("month"), quota.getInt("year"), quota.getInt("windowHours"))
        }
        val availablePlans = PremiumPlan.entries.filterTo(mutableSetOf()) { plan ->
            if (available == null) !result.optBoolean("premiumActive")
            else (0 until available.length()).any { available.optString(it) == plan.id }
        }
        val prices = buildMap {
            PremiumPlan.entries.forEach { plan -> readPrice(plans?.optJSONObject(plan.id))?.let { put(plan, it) } }
        }
        check(prices.size == PremiumPlan.entries.size) { "Incomplete Premium plans" }
        if (pendingPlan != null) saved["plan"] = pendingPlan
        val returnedOrderId = result.optString("orderId").takeIf { !result.isNull("orderId") }
        saved["orderId"] = returnedOrderId
        if (status == "preparing") saved["requestId"] = result.getString("requestId")
        if (status == "paid" || status == "failed" || status == "expired" || status == "review") {
            saved.remove<String>("requestId")
        }
        mutableState.value = state.value.copy(
            status = status,
            plan = pendingPlan ?: state.value.plan.takeIf { it in availablePlans }
                ?: availablePlans.firstOrNull() ?: currentPlan ?: state.value.plan,
            prices = prices,
            recognitionLimits = limits,
            pendingPrice = readPrice(result.optJSONObject("pendingPrice")),
            gatewayAvailable = result.optBoolean("gatewayAvailable", true),
            premiumUntil = result.optLong("premiumUntil"),
            premiumActive = result.optBoolean("premiumActive"),
            currentPlan = currentPlan,
            availablePlans = availablePlans,
            resumeWeb = readWebCheckout(result),
            resumeQr = returnedOrderId?.let { readQr(result, it) }
        )
    }

    private fun readPrice(json: JSONObject?): PremiumPrice? {
        val amount = json?.optInt("amount") ?: return null
        val days = json.optInt("days")
        return if (amount > 0 && days > 0) PremiumPrice(amount, days) else null
    }

    private fun readQr(result: JSONObject, orderId: String): PremiumQrCheckout? {
        val qr = result.optJSONObject("qr") ?: return null
        val image = qr.getString("imageBase64")
        require(image.length in 1..65_536)
        return PremiumQrCheckout(
            orderId, qr.getString("bankName"), qr.getString("bankAccount"), qr.getString("recipient"),
            qr.getString("content"), qr.getInt("amount"), image
        )
    }

    fun consumeCheckout() {
        mutableState.value = state.value.copy(openWeb = null, openQr = null)
    }

    private fun runRequest(action: suspend () -> Unit): Job? {
        if (state.value.loading) return null
        val uid = auth.currentUser?.uid
        if (uid == null) {
            mutableState.value = PremiumCheckoutState(plan = state.value.plan, error = "Vui lòng đăng nhập để thanh toán.")
            return null
        }
        if (saved.get<String>("uid") != uid) {
            saved["uid"] = uid
            saved.remove<String>("orderId")
            saved.remove<String>("requestId")
        }
        mutableState.value = state.value.copy(loading = true, error = null)
        return viewModelScope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val errorCode = (error as? PaymentError)?.code
                if (errorCode == "ORDER_PENDING" || errorCode == "ORDER_CLOSED") {
                    saved.remove<String>("orderId")
                    saved.remove<String>("requestId")
                }
                val message = when (errorCode) {
                    "PRICE_CHANGED" -> "Giá hoặc thời hạn gói đã thay đổi. Vuốt xuống để tải lại."
                    "PLAN_NOT_AVAILABLE" -> "Gói này không còn khả dụng cho tài khoản của bạn. Vuốt xuống để cập nhật."
                    "GATEWAY_NOT_CONFIGURED" -> "Cổng thanh toán thử chưa được cấu hình."
                    "PROFILE_REQUIRED" -> "Hồ sơ chưa được đồng bộ. Hãy đăng nhập lại."
                    "401" -> "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại."
                    "ORDER_PENDING" -> "Bạn có giao dịch đang chờ. Vuốt xuống để cập nhật."
                    "ORDER_CLOSED" -> "Đơn đã được xử lý hoặc hết hạn. Vuốt xuống để cập nhật."
                    else -> "Chưa kết nối được dịch vụ thanh toán. Vui lòng thử lại."
                }
                val current = state.value
                mutableState.value = current.copy(
                    error = message,
                    prices = if (errorCode == "PRICE_CHANGED") emptyMap() else current.prices
                )
            } finally {
                mutableState.value = state.value.copy(loading = false)
            }
        }
    }

    private suspend fun api(path: String, payload: JSONObject? = null): JSONObject {
        val user = auth.currentUser ?: throw PaymentError("401")
        val baseUrl = premiumApiBaseUrl()
        val token = user.getIdToken(false).await().token ?: throw PaymentError("401")
        return withContext(Dispatchers.IO) {
            val connection = URL("$baseUrl$path")
                .openConnection() as HttpURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 10_000
                connection.readTimeout = 12_000
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Accept", "application/json")
                if (payload != null) {
                    connection.requestMethod = "POST"
                    connection.doOutput = true
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
                }
                val code = connection.responseCode
                if (code !in 200..299) {
                    val body = connection.errorStream?.bufferedReader()?.use { it.readText() }
                    val error = runCatching { JSONObject(body.orEmpty()).optString("error") }.getOrNull()
                    throw PaymentError(error?.takeIf(String::isNotBlank) ?: code.toString())
                }
                JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun readWebCheckout(result: JSONObject): PremiumWebCheckout? {
        if (result.isNull("paymentUrl")) return null
        val url = Uri.parse(result.getString("paymentUrl"))
        val form = if (result.isNull("paymentForm")) null else result.getString("paymentForm")
        require(isValidPaymentCheckout(url, form))
        return PremiumWebCheckout(url, form)
    }

    private class PaymentError(val code: String) : Exception()
}

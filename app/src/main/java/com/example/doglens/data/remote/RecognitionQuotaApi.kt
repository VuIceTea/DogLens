package com.example.doglens.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

internal class RecognitionLimitException(val tier: String, val limit: Int, val resetAt: Long) : Exception()

internal fun HttpURLConnection.readRecognitionLimit(): RecognitionLimitException {
    val response = JSONObject(checkNotNull(errorStream).bufferedReader().use { it.readText() })
    val quota = response.optJSONObject("detail") ?: response
    return RecognitionLimitException(quota.getString("tier"), quota.getInt("limit"), quota.getLong("resetAt"))
}

internal suspend fun consumeRecognitionQuota(token: String) = withContext(Dispatchers.IO) {
    val connection = URL("${premiumApiBaseUrl()}/recognition-quota").openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.connectTimeout = 6_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Authorization", "Bearer $token")
        connection.setRequestProperty("Accept", "application/json")
        when (connection.responseCode) {
            200 -> Unit
            429 -> throw connection.readRecognitionLimit()
            401 -> error("Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.")
            409 -> error("Hồ sơ tài khoản chưa sẵn sàng. Vui lòng đăng nhập lại.")
            else -> error("Chưa kiểm tra được lượt nhận diện. Vui lòng thử lại.")
        }
    } finally {
        connection.disconnect()
    }
}

package com.example.doglens.data.remote

import com.example.doglens.BuildConfig
import com.google.firebase.FirebaseApp
import java.net.URI

internal fun premiumApiBaseUrl(): String {
    val baseUrl = BuildConfig.DOG_PREMIUM_API_URL.trim().ifEmpty {
        val project = checkNotNull(FirebaseApp.getInstance().options.projectId)
        "https://asia-southeast1-$project.cloudfunctions.net/premiumPayments"
    }.trimEnd('/')
    val endpoint = URI(baseUrl)
    require(endpoint.scheme == "https" && endpoint.host != null && endpoint.userInfo == null &&
        endpoint.rawQuery == null && endpoint.rawFragment == null)
    return baseUrl
}

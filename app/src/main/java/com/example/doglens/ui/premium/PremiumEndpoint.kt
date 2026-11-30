package com.example.doglens.ui.premium

import android.net.Uri

internal fun isSandboxPaymentOrigin(uri: Uri): Boolean =
    uri.scheme == "https" && uri.encodedAuthority == "sandbox.vnpayment.vn"

internal fun isSandboxCheckout(uri: Uri): Boolean =
    isSandboxPaymentOrigin(uri) && uri.encodedPath == "/paymentv2/vpcpay.html"

internal fun isSePaySandboxOrigin(uri: Uri): Boolean =
    uri.scheme == "https" && uri.encodedAuthority == "pay-sandbox.sepay.vn"

internal fun isSePaySandboxCheckout(uri: Uri): Boolean =
    isSePaySandboxOrigin(uri) && uri.encodedPath == "/v1/checkout/init" &&
        uri.encodedQuery == null && uri.encodedFragment == null

internal fun isValidPaymentCheckout(uri: Uri, form: String?): Boolean =
    if (form == null) isSandboxCheckout(uri)
    else isSePaySandboxCheckout(uri) && form.length in 1..8192 && form.isNotBlank()

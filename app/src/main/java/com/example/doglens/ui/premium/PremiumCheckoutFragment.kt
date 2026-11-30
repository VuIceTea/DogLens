package com.example.doglens.ui.premium

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import androidx.annotation.StringRes
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import com.example.doglens.R
import com.example.doglens.data.remote.premiumApiBaseUrl

class PremiumCheckoutFragment : Fragment(R.layout.fragment_premium_checkout) {
    private var webView: WebView? = null
    private var isReturning = false

    @SuppressLint("SetJavaScriptEnabled")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val checkout = view.findViewById<WebView>(R.id.premiumCheckoutWeb)
        val progress = view.findViewById<View>(R.id.premiumCheckoutProgress)
        val error = view.findViewById<TextView>(R.id.premiumCheckoutError)
        webView = checkout
        isReturning = false
        view.findViewById<View>(R.id.btnClosePremiumCheckout).setOnClickListener { returnToPremium() }

        fun showError(@StringRes reason: Int) {
            progress.isVisible = false
            checkout.isVisible = false
            error.setText(reason)
            error.isVisible = true
        }

        val startUrl = Uri.parse(arguments?.getString(ARG_URL).orEmpty())
        val form = arguments?.getString(ARG_FORM)
        val returnUrl = runCatching { Uri.parse("${premiumApiBaseUrl()}/return") }.getOrNull()
        if (!isValidPaymentCheckout(startUrl, form) || returnUrl == null) {
            showError(R.string.premium_checkout_unavailable)
            return
        }
        checkout.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setSupportMultipleWindows(false)
            javaScriptCanOpenWindowsAutomatically = false
        }
        checkout.webViewClient = object : WebViewClient() {
            private fun handleNavigation(uri: Uri): Boolean {
                if (uri.scheme == returnUrl.scheme && uri.encodedAuthority == returnUrl.encodedAuthority &&
                    uri.encodedPath == returnUrl.encodedPath) {
                    returnToPremium()
                    return true
                }
                val allowed = if (form == null) isSandboxPaymentOrigin(uri) else isSePaySandboxOrigin(uri)
                if (allowed) return false
                showError(R.string.premium_checkout_unsupported_url)
                return true
            }

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                request.isForMainFrame && handleNavigation(request.url)

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (handleNavigation(Uri.parse(url))) {
                    view.stopLoading()
                } else if (!error.isVisible) {
                    progress.isVisible = true
                }
            }

            override fun onPageFinished(view: WebView, url: String) {
                progress.isVisible = false
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, failure: WebResourceError) {
                if (request.isForMainFrame && !isReturning) showError(R.string.premium_checkout_unavailable)
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame && !isReturning) showError(R.string.premium_checkout_unavailable)
            }
        }
        if (savedInstanceState?.getBundle(WEB_STATE)?.let(checkout::restoreState) == null) {
            if (form == null) {
                checkout.loadUrl(startUrl.toString())
            } else {
                checkout.postUrl(startUrl.toString(), form.toByteArray(Charsets.UTF_8))
            }
        }
    }

    private fun returnToPremium() {
        if (isReturning || !isAdded || parentFragmentManager.isStateSaved) return
        isReturning = true
        parentFragmentManager.popBackStack()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView?.let { checkout ->
            outState.putBundle(WEB_STATE, Bundle().also { checkout.saveState(it) })
        }
    }

    override fun onDestroyView() {
        webView?.let { checkout ->
            checkout.stopLoading()
            checkout.webViewClient = WebViewClient()
            (checkout.parent as? android.view.ViewGroup)?.removeView(checkout)
            checkout.destroy()
        }
        webView = null
        super.onDestroyView()
    }

    companion object {
        private const val ARG_URL = "checkoutUrl"
        private const val ARG_FORM = "checkoutForm"
        private const val WEB_STATE = "checkoutWebState"

        fun newInstance(checkout: PremiumWebCheckout) = PremiumCheckoutFragment().apply {
            arguments = bundleOf(ARG_URL to checkout.url.toString(), ARG_FORM to checkout.form)
        }
    }
}

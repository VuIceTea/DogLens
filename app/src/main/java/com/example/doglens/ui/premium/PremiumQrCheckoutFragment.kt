package com.example.doglens.ui.premium

import android.graphics.BitmapFactory
import android.os.Bundle
import android.util.Base64
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.os.bundleOf
import androidx.fragment.app.Fragment
import com.example.doglens.R
import java.text.NumberFormat
import java.util.Locale

class PremiumQrCheckoutFragment : Fragment(R.layout.fragment_premium_qr_checkout) {
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        fun backToPremium() { parentFragmentManager.popBackStack() }
        view.findViewById<View>(R.id.btnQrCheckoutBack).setOnClickListener { backToPremium() }
        view.findViewById<View>(R.id.btnCheckQrOrder).setOnClickListener { backToPremium() }

        val args = requireArguments()
        val image = runCatching { Base64.decode(args.getString("qrImage"), Base64.DEFAULT) }.getOrNull()
        val bitmap = image?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }
        val details = view.findViewById<TextView>(R.id.tvQrOrderDetails)
        if (bitmap == null) {
            details.setText(R.string.premium_checkout_unavailable)
            return
        }
        view.findViewById<ImageView>(R.id.imgPremiumQrCode).setImageBitmap(bitmap)
        val amount = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("vi-VN")).format(args.getInt("amount"))
        details.text = getString(
            R.string.premium_qr_details,
            args.getString("bankName"), args.getString("recipient"), args.getString("bankAccount"),
            amount, args.getString("content"), args.getString("orderId")
        )
    }

    companion object {
        fun newInstance(qr: PremiumQrCheckout) = PremiumQrCheckoutFragment().apply {
            arguments = bundleOf(
                "qrImage" to qr.imageBase64, "bankName" to qr.bankName,
                "recipient" to qr.recipient, "bankAccount" to qr.bankAccount,
                "amount" to qr.amount, "content" to qr.content, "orderId" to qr.orderId
            )
        }
    }
}

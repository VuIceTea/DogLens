package com.example.doglens.ui.premium

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.doglens.MainActivity
import com.example.doglens.R
import com.example.doglens.utils.wrapForPullRefresh
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun formatPremiumExpiry(timestamp: Long): String =
    SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN")).format(Date(timestamp))

class PremiumFragment : Fragment(R.layout.fragment_premium) {
    private val viewModel: PremiumViewModel by viewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val monthly = view.findViewById<View>(R.id.premiumPlanMonthly)
        val yearly = view.findViewById<View>(R.id.premiumPlanYearly)
        val monthlyPrice = view.findViewById<TextView>(R.id.premiumPriceMonthly)
        val yearlyPrice = view.findViewById<TextView>(R.id.premiumPriceYearly)
        val monthlyCheckout = view.findViewById<TextView>(R.id.btnPremiumCheckoutMonthly)
        val yearlyCheckout = view.findViewById<TextView>(R.id.btnPremiumCheckoutYearly)
        val currentCard = view.findViewById<View>(R.id.premiumCurrentCard)
        val currentTitle = view.findViewById<TextView>(R.id.premiumCurrentPlan)
        val currentExpiry = view.findViewById<TextView>(R.id.premiumCurrentExpiry)
        val heading = view.findViewById<TextView>(R.id.premiumPlansHeading)
        val monthlyBenefits = view.findViewById<TextView>(R.id.premiumBenefitsMonthly)
        val yearlyBenefits = view.findViewById<TextView>(R.id.premiumBenefitsYearly)
        val monthlyUpfront = view.findViewById<View>(R.id.premiumMonthlyUpfront)
        val yearlySavings = view.findViewById<TextView>(R.id.premiumYearlySavings)
        val upgradeBenefit = view.findViewById<View>(R.id.premiumUpgradeBenefit)
        val freeQuota = view.findViewById<TextView>(R.id.premiumFreeQuota)
        val monthlyQuota = view.findViewById<TextView>(R.id.premiumMonthlyQuota)
        val yearlyQuota = view.findViewById<TextView>(R.id.premiumYearlyQuota)
        val pullRefresh = view.findViewById<View>(R.id.premiumScroll).wrapForPullRefresh()
        pullRefresh.setOnRefreshListener { viewModel.refresh() }
        val status = view.findViewById<TextView>(R.id.tvPremiumStatus)
        val skeleton = view.findViewById<View>(R.id.premiumSkeleton)
        val retry = view.findViewById<View>(R.id.btnPremiumRetry)
        retry.setOnClickListener { viewModel.refresh() }
        val pulse = ObjectAnimator.ofFloat(skeleton, View.ALPHA, 1f, 0.62f).apply {
            duration = 780L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
        }
        viewLifecycleOwner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                pulse.cancel()
                skeleton.alpha = 1f
            }
        })
        view.findViewById<View>(R.id.btnPremiumBack).setOnClickListener { parentFragmentManager.popBackStack() }
        monthlyCheckout.setOnClickListener { openCheckout(PremiumPlan.MONTH) }
        yearlyCheckout.setOnClickListener { openCheckout(PremiumPlan.YEAR) }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { state ->
                    if (!state.loading) pullRefresh.isRefreshing = false
                    val hasPlans = state.prices.size == PremiumPlan.entries.size
                    val showSkeleton = !hasPlans && (state.loading || state.error == null)
                    skeleton.isVisible = showSkeleton
                    if (showSkeleton && !pulse.isStarted) pulse.start()
                    if (!showSkeleton) pulse.cancel()
                    retry.isVisible = !hasPlans && !showSkeleton
                    if (!hasPlans) {
                        heading.isVisible = false
                        currentCard.isVisible = false
                        freeQuota.isVisible = false
                        monthly.isVisible = false
                        yearly.isVisible = false
                        status.text = state.error
                        status.isVisible = retry.isVisible
                        return@collect
                    }
                    monthly.isVisible = !state.premiumActive || state.currentPlan == PremiumPlan.MONTH
                    yearly.isVisible = !state.premiumActive || state.currentPlan == PremiumPlan.YEAR ||
                        PremiumPlan.YEAR in state.availablePlans
                    heading.isVisible = monthly.isVisible || yearly.isVisible
                    heading.setText(if (state.premiumActive) R.string.premium_plan_benefits else R.string.premium_plans)
                    val limits = state.recognitionLimits
                    freeQuota.isVisible = limits != null && !state.premiumActive
                    monthlyQuota.isVisible = limits != null
                    yearlyQuota.isVisible = limits != null
                    if (limits != null) {
                        freeQuota.text = getString(R.string.premium_free_quota, limits.free)
                        monthlyQuota.text = getString(R.string.premium_paid_quota, limits.month, limits.windowHours)
                        yearlyQuota.text = getString(R.string.premium_paid_quota, limits.year, limits.windowHours)
                    }
                    monthly.isSelected = state.currentPlan == PremiumPlan.MONTH
                    yearly.isSelected = state.currentPlan == PremiumPlan.YEAR
                    bindPrice(state.displayPrice(PremiumPlan.MONTH), monthlyPrice, monthlyBenefits)
                    bindPrice(state.displayPrice(PremiumPlan.YEAR), yearlyPrice, yearlyBenefits)
                    val month = state.prices[PremiumPlan.MONTH]
                    val year = state.prices[PremiumPlan.YEAR]
                    if (month != null && year != null) {
                        monthlyUpfront.isVisible = month.amount < year.amount
                        val savings = 1 - (year.amount.toDouble() / year.days) / (month.amount.toDouble() / month.days)
                        yearlySavings.isVisible = savings >= 0.01
                        val discount = NumberFormat.getPercentInstance(Locale.forLanguageTag("vi-VN")).format(savings)
                        yearlySavings.text = getString(R.string.premium_yearly_savings, discount)
                    } else {
                        monthlyUpfront.isVisible = false
                        yearlySavings.isVisible = false
                    }
                    upgradeBenefit.isVisible = state.currentPlan == PremiumPlan.MONTH
                    currentCard.isVisible = state.premiumActive
                    currentTitle.setText(state.currentPlan?.title ?: R.string.premium_title)
                    currentExpiry.isVisible = state.premiumUntil > 0
                    if (currentExpiry.isVisible) {
                        currentExpiry.text = getString(R.string.premium_active_until, formatPremiumExpiry(state.premiumUntil))
                    }
                    bindAction(monthlyCheckout, PremiumPlan.MONTH, state)
                    bindAction(yearlyCheckout, PremiumPlan.YEAR, state)
                    status.text = statusMessage(state)
                    status.isVisible = !status.text.isNullOrEmpty()
                    val checkoutScreen = state.openQr?.let { PremiumQrCheckoutFragment.newInstance(it) }
                        ?: state.openWeb?.let { PremiumCheckoutFragment.newInstance(it) }
                    checkoutScreen?.let {
                        viewModel.consumeCheckout()
                        (requireActivity() as MainActivity).openScreen(
                            it,
                            R.color.explore_background
                        )
                    }
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.refresh()?.join()
                repeat(4) {
                    if (viewModel.state.value.status != "pending") return@repeatOnLifecycle
                    delay(3_000)
                    viewModel.refresh()?.join()
                }
            }
        }
    }

    private fun bindAction(button: TextView, plan: PremiumPlan, state: PremiumCheckoutState) {
        val canResume = state.canResume(plan)
        button.isVisible = !state.premiumActive || plan in state.availablePlans
        button.isEnabled = state.canStart(plan) || (canResume && !state.loading && state.gatewayAvailable)
        button.setText(when {
            canResume -> R.string.premium_checkout_continue
            state.premiumActive && plan == PremiumPlan.YEAR -> R.string.premium_upgrade_action
            plan == PremiumPlan.MONTH -> R.string.premium_buy_month
            else -> R.string.premium_buy_year
        })
    }

    private fun openCheckout(plan: PremiumPlan) {
        val state = viewModel.state.value
        if (state.canResume(plan)) {
            viewModel.resumeCheckout(plan)
            return
        }
        if (!state.canStart(plan)) return
        val price = state.prices.getValue(plan)
        val action = if (state.premiumActive) R.string.premium_upgrade_action else R.string.premium_checkout
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.premium_confirm)
            .setMessage(getString(R.string.premium_confirm_detail, getString(plan.title), planPrice(price)))
            .setNegativeButton(R.string.premium_cancel, null)
            .setPositiveButton(action) { _, _ -> viewModel.checkout(plan, price) }
            .show()
    }

    private fun planPrice(price: PremiumPrice?): String {
        if (price == null) return getString(R.string.premium_price_unavailable)
        val amount = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("vi-VN")).format(price.amount)
        return getString(R.string.premium_price_period, amount, price.days)
    }

    private fun bindPrice(price: PremiumPrice?, label: TextView, benefit: TextView) {
        label.text = planPrice(price)
        benefit.isVisible = price != null
        if (price != null) benefit.text = getString(R.string.premium_access_days, price.days)
    }

    private fun statusMessage(state: PremiumCheckoutState): String? =
        when {
            state.loading -> getString(R.string.premium_loading)
            state.error != null -> state.error
            !state.gatewayAvailable -> getString(R.string.premium_test_gateway_unavailable)
            else -> when (state.status) {
                "pending" -> R.string.premium_status_pending
                "preparing" -> R.string.premium_status_preparing
                "failed" -> R.string.premium_status_failed
                "expired" -> R.string.premium_status_expired
                "review" -> R.string.premium_status_review
                else -> null
            }?.let { getString(it) }
        }
}

package com.example.doglens.utils

import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.example.doglens.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

internal fun View.wrapForPullRefresh(): SwipeRefreshLayout {
    val container = parent as ViewGroup
    val position = container.indexOfChild(this)
    val params = layoutParams
    container.removeViewAt(position)
    return SwipeRefreshLayout(context).apply {
        container.addView(this, position, params)
        addView(this@wrapForPullRefresh, ViewGroup.LayoutParams(-1, -1))
        setColorSchemeResources(R.color.identify_blue)
    }
}

internal fun Fragment.bindPullRefresh(refresh: SwipeRefreshLayout, reload: suspend () -> Unit) {
    refresh.setColorSchemeResources(R.color.identify_blue)
    refresh.setOnRefreshListener {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                if (withTimeoutOrNull(10_000) { reload(); true } != true) {
                    Toast.makeText(refresh.context, "Tải dữ liệu quá lâu. Vui lòng thử lại.", Toast.LENGTH_SHORT).show()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(refresh.context, "Không thể làm mới dữ liệu.", Toast.LENGTH_SHORT).show()
            } finally {
                refresh.isRefreshing = false
            }
        }
    }
}

package com.example.doglens.ui.dog

import android.graphics.Canvas
import android.graphics.Paint
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ReplacementSpan
import android.view.View
import android.widget.TextView
import androidx.core.view.doOnLayout
import com.example.doglens.R
import com.example.doglens.data.model.Dog
import com.example.doglens.utils.catalogMedian
import kotlin.math.floor

internal fun bindBreedDescription(description: TextView, dog: Dog) {
    val summary = (dog.summary ?: dog.description).replace(" trong danh mục FCI", "").trim()
    val details = buildList {
        dog.weightStandard?.let { add("Cân nặng tham khảo: $it.") }
        dog.heightStandard?.let { add("Chiều cao tham khảo: $it.") }
        dog.lifespanMedianYears?.let { add("Tuổi thọ ghi nhận: ${catalogMedian(it, "năm")}.") }
        dog.coatColors?.let { add("Bộ lông: ${it.trimEnd('.')}.") }
    }.joinToString(" ")
    val full = dog.longDescription?.takeIf { it.isNotBlank() }
        ?: listOf(dog.description.ifBlank { summary }.replace(" trong danh mục FCI", "").trim(), details)
            .filter(String::isNotBlank).joinToString("\n\n")

    val preview = summary.ifBlank { full }
    description.text = preview
    description.breakStrategy = Layout.BREAK_STRATEGY_SIMPLE
    description.hyphenationFrequency = Layout.HYPHENATION_FREQUENCY_NONE
    description.movementMethod = null
    description.maxLines = Int.MAX_VALUE
    description.doOnLayout {
        val width = description.width - description.totalPaddingLeft - description.totalPaddingRight
        if (width <= 0 || preview.isBlank()) return@doOnLayout
        val measured = description.measureLines(preview, width)
        if (measured.lineCount <= 4 && preview == full) return@doOnLayout
        val more = description.context.getString(R.string.breed_read_more).replace(' ', '\u00A0')
        val less = description.context.getString(R.string.breed_read_less).replace(' ', '\u00A0')
        val color = description.context.getColor(R.color.identify_blue)
        var excerpt = if (measured.lineCount > 4) preview.take(measured.getLineEnd(3)).trimEnd() else preview
        var prefix = ""
        var gap = 0
        while (excerpt.isNotBlank()) {
            prefix = if (excerpt == preview) excerpt else "${excerpt.trimEnd('.', '…')}…"
            val candidate = description.measureLines("$prefix\u00A0$more", width)
            val lastLine = candidate.lineCount - 1
            if (lastLine < 4 && candidate.getLineForOffset(prefix.lastIndex) == lastLine) {
                gap = floor(width - candidate.getLineWidth(lastLine) - 1).toInt().coerceAtLeast(0)
                break
            }
            excerpt = excerpt.dropLast(1).trimEnd()
            prefix = excerpt
        }

        fun render(expanded: Boolean) {
            description.text = SpannableStringBuilder(if (expanded) full else prefix).apply {
                if (isNotEmpty()) append(if (expanded) " " else "\u00A0")
                if (!expanded && gap > 0) {
                    val spacer = length
                    append('\u00A0')
                    setSpan(InlineSpace(gap), spacer, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                }
                val start = length
                append(if (expanded) less else more)
                setSpan(object : ClickableSpan() {
                    override fun onClick(widget: View) = render(!expanded)
                    override fun updateDrawState(ds: TextPaint) {
                        ds.color = color
                        ds.isUnderlineText = false
                    }
                }, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        description.movementMethod = LinkMovementMethod.getInstance()
        render(false)
    }
}

private fun TextView.measureLines(text: String, width: Int): StaticLayout =
    StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
        .setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE)
        .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE)
        .build()

private class InlineSpace(private val width: Int) : ReplacementSpan() {
    override fun getSize(paint: Paint, text: CharSequence, start: Int, end: Int, fm: Paint.FontMetricsInt?) = width
    override fun draw(
        canvas: Canvas, text: CharSequence, start: Int, end: Int, x: Float, top: Int, y: Int, bottom: Int, paint: Paint
    ) = Unit
}

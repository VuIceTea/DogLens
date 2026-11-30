package com.example.doglens.ui.article

import android.view.View
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.example.doglens.MainActivity
import com.example.doglens.R
import com.example.doglens.data.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal fun Fragment.bindRelatedArticles(section: View, breedId: String) {
    section.tag = breedId
    viewLifecycleOwner.lifecycleScope.launch {
        val rows = try {
            coroutineScope {
                val repository = AppContainer.articleRepository
                val categories = async { repository.getCategories().associateBy { it.id } }
                val articles = repository.getArticlesByIds(
                    listOf("breed_$breedId", "care_coat", "puppy_food", "basic_training")
                )
                val byId = categories.await()
                articles.mapNotNull { article -> byId[article.categoryId]?.let { ViewedArticleRow(article, it) } }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return@launch
        }
        if (section.tag != breedId) return@launch
        val list = section.findViewById<LinearLayout>(R.id.relatedArticlesRow)
        val scroll = section.findViewById<HorizontalScrollView>(R.id.relatedArticlesScroll)
        scroll.scrollTo(0, 0)
        renderArticleCoverRow(list, rows)
        section.visibility = if (rows.isEmpty()) View.GONE else View.VISIBLE
    }
}

internal fun Fragment.renderArticleCoverRow(list: LinearLayout, rows: List<ViewedArticleRow>) {
    list.removeAllViews()
    rows.forEachIndexed { index, row ->
        val card = layoutInflater.inflate(R.layout.item_article_cover, list, false)
        card.bindArticleCard(row)
        card.setOnClickListener {
            (requireActivity() as MainActivity).openScreen(
                ArticleDetailFragment.newInstance(row.article.id), R.color.explore_background
            )
        }
        list.addView(card, articleCoverRowParams(index < rows.lastIndex))
    }
}

internal fun Fragment.articleCoverRowParams(spaced: Boolean): LinearLayout.LayoutParams {
    val density = resources.displayMetrics.density
    val width = (minOf(252f, resources.configuration.screenWidthDp * 0.72f) * density).roundToInt()
    return LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.MATCH_PARENT).apply {
        if (spaced) marginEnd = (12 * density).roundToInt()
    }
}

package com.example.doglens.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.doglens.data.AppContainer
import com.example.doglens.data.model.Dog
import com.example.doglens.ui.article.ViewedArticleRow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface PopularDogsState {
    data object Loading : PopularDogsState
    data object Error : PopularDogsState
    data class Content(val dogs: List<Dog>) : PopularDogsState
}

sealed interface HomeNewsState {
    data object Loading : HomeNewsState
    data object Error : HomeNewsState
    data class Content(val rows: List<ViewedArticleRow>) : HomeNewsState
}

class HomeViewModel : ViewModel() {
    private val _popularDogs = MutableStateFlow<PopularDogsState>(PopularDogsState.Loading)
    val popularDogs = _popularDogs.asStateFlow()
    private var loadJob: Job? = null
    private val _news = MutableStateFlow<HomeNewsState>(HomeNewsState.Loading)
    val news = _news.asStateFlow()
    private var newsJob: Job? = null

    init {
        loadPopularDogs()
        refreshNews()
    }

    fun retryPopularDogs() {
        if (_popularDogs.value == PopularDogsState.Error) loadPopularDogs()
    }

    fun refreshPopularDogs(): Job = loadPopularDogs(refresh = true)

    fun refreshNews(): Job {
        newsJob?.takeIf { it.isActive }?.let { return it }
        if (_news.value !is HomeNewsState.Content) _news.value = HomeNewsState.Loading
        return viewModelScope.launch {
            try {
                val rows = withTimeoutOrNull(8_000) { withContext(Dispatchers.IO) {
                    val repository = AppContainer.articleRepository
                    val categories = repository.getCategories().filterNot { it.id == "breeds" }.associateBy { it.id }
                    repository.getArticlesByCategories(categories.keys).take(8).mapNotNull { article ->
                        categories[article.categoryId]?.let { ViewedArticleRow(article, it) }
                    }
                } } ?: error("Không thể tải tin tức")
                _news.value = HomeNewsState.Content(rows)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (_news.value !is HomeNewsState.Content) _news.value = HomeNewsState.Error
            }
        }.also { newsJob = it }
    }

    private fun loadPopularDogs(refresh: Boolean = false): Job {
        loadJob?.takeIf { it.isActive }?.let { return it }
        if (!refresh || _popularDogs.value !is PopularDogsState.Content) _popularDogs.value = PopularDogsState.Loading
        return viewModelScope.launch {
            try {
                val dogs = withTimeoutOrNull(8_000) { withContext(Dispatchers.IO) {
                    // First access initializes Firestore and its auth provider.
                    AppContainer.dogRepository.getPopularDogs()
                        .map { it.copy(backgroundColorHex = "#E3E2E2") }
                } } ?: error("Không thể tải giống chó phổ biến")
                _popularDogs.value = PopularDogsState.Content(dogs)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _popularDogs.value = PopularDogsState.Error
            }
        }.also { loadJob = it }
    }
}

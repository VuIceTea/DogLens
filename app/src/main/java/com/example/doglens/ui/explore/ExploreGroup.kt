package com.example.doglens.ui.explore

import com.example.doglens.data.model.Dog
import com.example.doglens.data.repository.ExploreRepository

internal enum class ExploreSection(val title: String) {
    CATEGORIES("Danh mục"),
    TOPICS("Chủ đề nổi bật"),
    USE_CASES("Theo nhóm công dụng")
}

internal data class ExploreGroup(
    val id: String,
    val title: String,
    val description: String,
    val imageUrl: String?,
    val imageRes: Int?,
    val dogIds: List<String>,
    val size: String? = null
) {
    fun contains(dog: Dog): Boolean = if (size != null) dog.sizeCategoryId == size else dog.id in dogIds
}

internal suspend fun ExploreRepository.getGroups(section: ExploreSection): List<ExploreGroup> = when (section) {
    ExploreSection.CATEGORIES -> getCategories().map { category ->
        ExploreGroup(
            category.id, category.name, category.description, category.imageUrl, category.localImageRes,
            category.exploreDogIds, when (category.id) {
                "large_dog" -> "large"
                "medium_dog" -> "medium"
                "small_dog" -> "small"
                else -> null
            }
        )
    }
    ExploreSection.TOPICS -> getFeaturedTopics().map {
        ExploreGroup(it.id, it.title, it.description, it.imageUrl, it.localImageRes, it.dogIds)
    }
    ExploreSection.USE_CASES -> getDogUseCases().map {
        ExploreGroup(it.id, it.name, it.description, it.imageUrl, it.localImageRes, it.dogIds)
    }
}

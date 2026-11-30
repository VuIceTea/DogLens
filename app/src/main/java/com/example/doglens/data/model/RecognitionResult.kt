package com.example.doglens.data.model

data class RecognitionResult(
    val id: String,
    val userId: String,
    val dogId: String,
    val confidence: Int,
    val imageUrl: String,
    val recognizedAt: String,
    val candidates: List<BreedCandidate> = emptyList()
) {
    val isBreedPreview: Boolean get() = confidence == UNSCORED_BREED_PREVIEW
}

internal const val UNSCORED_BREED_PREVIEW = -1

data class BreedCandidate(val dogId: String, val confidence: Int)

package com.example.doglens.data.local

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.example.doglens.BuildConfig
import com.example.doglens.data.repository.RecognitionFailedException
import com.example.doglens.data.model.BreedCandidate
import com.example.doglens.data.model.UNSCORED_BREED_PREVIEW
import org.json.JSONArray
import org.json.JSONObject
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal class LocalDogRecognition(context: Context) {
    private val assets = context.applicationContext.assets
    private val environment by lazy { OrtEnvironment.getEnvironment() }
    private val detector by lazy { loadModel("yolox_s.onnx") }
    private val fallbackDetector by lazy { loadModel("yolox_m.onnx") }
    private val classifier by lazy { loadModel(metadata.getString("model")) }
    val hasNativePreview by lazy {
        BuildConfig.DEBUG && assets.list("recognition").orEmpty().contains("native-breed-heads.json")
    }
    private val nativeEncoder by lazy { loadModel("native-breed-encoder.onnx") }
    private val nativeHeads by lazy {
        val heads = JSONArray(assets.open("recognition/native-breed-heads.json").bufferedReader().use { it.readText() })
        List(heads.length()) { index ->
            val head = heads.getJSONObject(index)
            val weights = head.getJSONArray("weights")
            NativeHead(
                head.getString("dogId"), DoubleArray(weights.length()) { weights.getDouble(it) },
                head.getDouble("bias"), head.getDouble("threshold")
            )
        }
    }
    private val mastiffMetadata by lazy {
        JSONObject(assets.open("recognition/mastiff-specialist.json").bufferedReader().use { it.readText() })
    }
    private val mastiffClassifier by lazy { loadModel(mastiffMetadata.getString("model")) }
    private val dachshundVision by lazy { loadModel("clip-dachshund-vision.onnx") }
    private val dachshundHead by lazy {
        JSONObject(assets.open("recognition/dachshund-head.json").bufferedReader().use { it.readText() })
    }
    private val dachshundWeights by lazy {
        val weights = dachshundHead.getJSONArray("weights")
        DoubleArray(weights.length()) { weights.getDouble(it) }
    }
    private val metadata by lazy {
        JSONObject(assets.open("recognition/model-metadata.json").bufferedReader().use { it.readText() })
    }
    private val temperature by lazy { metadata.getJSONObject("calibration").getDouble("temperature") }
    private val breedIds by lazy {
        val catalog = JSONArray(assets.open("recognition/breed-catalog.json").bufferedReader().use { it.readText() })
        List(catalog.length()) { catalog.optJSONObject(it)?.getString("id") }
    }

    fun recognize(photo: Bitmap, onProgress: (Int) -> Unit): List<BreedCandidate> {
        val bounds = detectDog(photo) ?: throw RecognitionFailedException()
        onProgress(60)
        val pixels = classificationCrop(photo, bounds)
        if (hasNativePreview) {
            recognizeNativeBreed(pixels, classificationCrop(photo, bounds, contextScale = 1f))
                ?.let { return listOf(it) }
        }
        recognizeDachshund(pixels)?.let { return listOf(BreedCandidate(it.first, it.second)) }
        val scores = breedScores(pixels)
        val best = scores.indices.maxBy { scores[it] }
        if (breedIds[best] == null) throw RecognitionFailedException(dogDetected = true)
        if (hasBreedMatch(scores, best)) return rankedCandidates(scores)

        // Recheck the same dog with less background before giving up on a candidate.
        if (scores[best] >= 0.35 && breedMargin(scores, best) >= 0.15) {
            val tightScores = breedScores(classificationCrop(photo, bounds, contextScale = 1f))
            if (tightScores.indices.maxBy { tightScores[it] } == best &&
                tightScores[best] >= 0.80 && hasBreedMatch(tightScores, best)
            ) {
                val combined = DoubleArray(scores.size) { (scores[it] + tightScores[it]) / 2 }
                if (hasBreedMatch(combined, best)) return rankedCandidates(combined)
            }
        }
        confirmTibetanMastiff(photo, bounds, pixels, scores)?.let { return listOf(it) }
        throw RecognitionFailedException(dogDetected = true)
    }

    private fun confirmTibetanMastiff(
        photo: Bitmap, bounds: RectF, pixels: IntArray, generalScores: DoubleArray
    ): BreedCandidate? {
        val dogId = "tibetan_mastiff"
        val candidates = generalScores.indices.sortedByDescending { generalScores[it] }.take(2)
        if (candidates.none { breedIds[it] == dogId && generalScores[it] >= 0.12 }) return null

        val labels = mastiffMetadata.getJSONArray("labels")
        val index = (0 until labels.length()).first { labels.getString(it) == dogId }
        val calibration = mastiffMetadata.getDouble("temperature")
        val regular = breedScores(pixels, mastiffClassifier, calibration, labels.length())[index]
        if (regular < 0.90) return null
        val tight = classificationCrop(photo, bounds, contextScale = 1f)
        val close = breedScores(tight, mastiffClassifier, calibration, labels.length())[index]
        if (close < 0.90) return null
        return BreedCandidate(dogId, confidencePercent(minOf(regular, close)))
    }

    private fun rankedCandidates(scores: DoubleArray): List<BreedCandidate> = scores.indices
        .sortedByDescending { scores[it] }
        .mapNotNull { index -> breedIds[index]?.let { BreedCandidate(it, confidencePercent(scores[index])) } }
        .distinctBy { it.dogId }
        .take(3)

    private fun breedScores(
        pixels: IntArray,
        model: OrtSession = classifier,
        calibration: Double = temperature,
        labelCount: Int = breedIds.size
    ): DoubleArray {
        val logits = runImageModel(
            model, pixels, floatArrayOf(0.485f, 0.456f, 0.406f), floatArrayOf(0.229f, 0.224f, 0.225f)
        )
        check(logits.size == labelCount && logits.all { it.isFinite() }) {
            "Không đọc được kết quả mô hình nhận diện."
        }

        val peak = logits.max().toDouble()
        val weights = DoubleArray(logits.size) { exp((logits[it] - peak) / calibration) }
        val total = weights.sum()
        return DoubleArray(weights.size) { weights[it] / total }
    }

    private fun breedMargin(scores: DoubleArray, best: Int): Double =
        scores[best] - scores.indices.filter { it != best }.maxOf { scores[it] }

    private fun hasBreedMatch(scores: DoubleArray, best: Int): Boolean =
        scores[best] >= 0.65 && breedMargin(scores, best) >= 0.15

    private fun confidencePercent(score: Double): Int = (score * 100).roundToInt().coerceAtMost(99)

    private fun detectDog(photo: Bitmap): RectF? {
        val full = RectF(0f, 0f, photo.width.toFloat(), photo.height.toFloat())
        findDog(photo, full, detector)?.let { return it }

        // Match the backend's close-up passes. Each window still requires a dog detection.
        val landscape = photo.width >= photo.height
        val width = (photo.width * if (landscape) 0.55f else 0.8f).roundToInt()
        val height = (photo.height * if (landscape) 0.8f else 0.55f).roundToInt()
        if (minOf(width, height) < 24) return null

        for (position in floatArrayOf(0.55f, 0.45f)) {
            val left = (photo.width * (if (landscape) position else 0.4f) - width / 2f).roundToInt()
            val top = (photo.height * (if (landscape) 0.4f else position) - height / 2f).roundToInt()
            val window = RectF(left.toFloat(), top.toFloat(), (left + width).toFloat(), (top + height).toFloat())
            findDog(photo, window, detector)?.let { return it }
        }
        return findDog(photo, full, fallbackDetector)
            ?: findDog(photo, full, fallbackDetector, contentSize = 512)
    }

    private fun findDog(photo: Bitmap, window: RectF, model: OrtSession, contentSize: Int = 640): RectF? {
        val size = 640
        val ratio = contentSize / maxOf(window.width(), window.height())
        val width = (window.width() * ratio).toInt().coerceIn(1, size)
        val height = (window.height() * ratio).toInt().coerceIn(1, size)
        val pixels = modelPixels(photo, window, size, width, height)
        val plane = pixels.size
        val bgr = FloatArray(plane * 3)
        pixels.forEachIndexed { index, pixel ->
            bgr[index] = (pixel and 255).toFloat()
            bgr[index + plane] = (pixel shr 8 and 255).toFloat()
            bgr[index + 2 * plane] = (pixel shr 16 and 255).toFloat()
        }

        return OnnxTensor.createTensor(
            environment, FloatBuffer.wrap(bgr), longArrayOf(1, 3, size.toLong(), size.toLong())
        ).use { tensor ->
            model.run(mapOf(model.inputNames.single() to tensor)).use { output ->
                @Suppress("UNCHECKED_CAST")
                val predictions = (output[0].value as Array<Array<FloatArray>>)[0]
                decodeDogBox(predictions, window, width, height, size)
            }
        }
    }

    private fun decodeDogBox(
        predictions: Array<FloatArray>,
        window: RectF,
        scaledWidth: Int,
        scaledHeight: Int,
        size: Int
    ): RectF? {
        val dogClass = 5 + 16 // First five values are the box and objectness. COCO class 16 is dog.
        val scaleX = window.width() / scaledWidth
        val scaleY = window.height() / scaledHeight
        var bestScore = 0.45f
        var bestBox: RectF? = null
        var index = 0
        for (stride in intArrayOf(8, 16, 32)) {
            val gridSize = size / stride
            repeat(gridSize * gridSize) { cell ->
                val row = predictions[index++]
                val score = row[4] * row[dogClass]
                if (!score.isFinite() || score < bestScore) return@repeat
                if ((5 until row.size).maxByOrNull { row[it] } != dogClass) return@repeat

                val cx = (row[0] + cell % gridSize) * stride
                val cy = (row[1] + cell / gridSize) * stride
                val halfWidth = exp(row[2]) * stride / 2
                val halfHeight = exp(row[3]) * stride / 2
                val left = ((cx - halfWidth) * scaleX + window.left).coerceIn(window.left, window.right)
                val top = ((cy - halfHeight) * scaleY + window.top).coerceIn(window.top, window.bottom)
                val right = ((cx + halfWidth) * scaleX + window.left).coerceIn(window.left, window.right)
                val bottom = ((cy + halfHeight) * scaleY + window.top).coerceIn(window.top, window.bottom)
                if (right - left >= 24 && bottom - top >= 24) {
                    bestBox = RectF(left, top, right, bottom)
                    bestScore = score
                }
            }
        }
        return bestBox
    }

    private fun classificationCrop(photo: Bitmap, bounds: RectF, contextScale: Float = 1.18f): IntArray {
        val size = 224
        val side = maxOf(bounds.width(), bounds.height()) * contextScale
        val left = bounds.centerX() - side / 2
        val top = bounds.centerY() - side / 2
        return modelPixels(photo, RectF(left, top, left + side, top + side), size, size, size)
    }

    private fun recognizeDachshund(pixels: IntArray): Pair<String, Int>? {
        val embedding = runImageModel(
            dachshundVision, pixels,
            floatArrayOf(0.48145466f, 0.4578275f, 0.40821073f),
            floatArrayOf(0.26862954f, 0.26130258f, 0.27577711f)
        )
        check(embedding.size == dachshundWeights.size && embedding.all { it.isFinite() })
        val norm = sqrt(embedding.sumOf { it.toDouble() * it })
        if (norm <= 0) return null
        val score = embedding.indices.sumOf { embedding[it] * dachshundWeights[it] } / norm
        if (score < dachshundHead.getDouble("minimumScore")) return null
        val logOdds = score * dachshundHead.getDouble("calibrationScale") +
            dachshundHead.getDouble("calibrationBias")
        return dachshundHead.getString("dogId") to
            (100.0 / (1 + exp(-logOdds))).roundToInt().coerceAtMost(99)
    }

    private data class NativeHead(
        val dogId: String, val weights: DoubleArray, val bias: Double, val threshold: Double
    ) {
        fun score(embedding: FloatArray): Double {
            check(embedding.size == weights.size)
            val norm = sqrt(embedding.sumOf { it.toDouble() * it })
            check(norm.isFinite() && norm > 0)
            return embedding.indices.sumOf { embedding[it] * weights[it] } / norm + bias
        }
    }

    private fun recognizeNativeBreed(regular: IntArray, tight: IntArray): BreedCandidate? {
        val mean = floatArrayOf(0.485f, 0.456f, 0.406f)
        val std = floatArrayOf(0.229f, 0.224f, 0.225f)
        val regularEmbedding = runImageModel(nativeEncoder, regular, mean, std, useFirstToken = true)
        val tightEmbedding = runImageModel(nativeEncoder, tight, mean, std, useFirstToken = true)
        return nativeHeads.mapNotNull { head ->
            val score = minOf(head.score(regularEmbedding), head.score(tightEmbedding))
            if (score >= head.threshold) head.dogId to (score - head.threshold) else null
        }.maxByOrNull { it.second }?.let { BreedCandidate(it.first, UNSCORED_BREED_PREVIEW) }
    }

    private fun runImageModel(
        model: OrtSession, pixels: IntArray, mean: FloatArray, std: FloatArray, useFirstToken: Boolean = false
    ): FloatArray {
        val plane = pixels.size
        val values = FloatArray(plane * 3)
        pixels.forEachIndexed { index, pixel ->
            values[index] = (((pixel shr 16 and 255) / 255f) - mean[0]) / std[0]
            values[plane + index] = (((pixel shr 8 and 255) / 255f) - mean[1]) / std[1]
            values[plane * 2 + index] = (((pixel and 255) / 255f) - mean[2]) / std[2]
        }
        return OnnxTensor.createTensor(
            environment, FloatBuffer.wrap(values), longArrayOf(1, 3, 224, 224)
        ).use { tensor ->
            model.run(mapOf(model.inputNames.single() to tensor)).use { output ->
                @Suppress("UNCHECKED_CAST")
                if (useFirstToken) (output[0].value as Array<Array<FloatArray>>)[0][0]
                else (output[0].value as Array<FloatArray>)[0]
            }
        }
    }

    private fun modelPixels(photo: Bitmap, window: RectF, size: Int, width: Int, height: Int): IntArray {
        val input = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        return try {
            input.eraseColor(Color.rgb(114, 114, 114))
            val scaleX = width / window.width()
            val scaleY = height / window.height()
            Canvas(input).apply {
                clipRect(0, 0, width, height)
                scale(scaleX, scaleY)
                translate(-window.left, -window.top)
                drawBitmap(photo, null, RectF(0f, 0f, photo.width.toFloat(), photo.height.toFloat()),
                    Paint(Paint.FILTER_BITMAP_FLAG))
            }
            IntArray(size * size).also { input.getPixels(it, 0, size, 0, 0, size, size) }
        } finally {
            input.recycle()
        }
    }

    private fun loadModel(name: String): OrtSession {
        val model = assets.openFd("recognition/$name").use { asset ->
            asset.createInputStream().use { stream ->
                stream.channel.map(FileChannel.MapMode.READ_ONLY, asset.startOffset, asset.length)
            }
        }
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(2)
            environment.createSession(model, options)
        }
    }
}

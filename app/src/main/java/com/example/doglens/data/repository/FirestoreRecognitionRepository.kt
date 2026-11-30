package com.example.doglens.data.repository

import android.content.Context
import android.net.Uri
import com.example.doglens.R
import com.example.doglens.data.model.Dog
import com.example.doglens.data.model.BreedCandidate
import com.example.doglens.data.model.RecognitionResult
import com.example.doglens.data.model.UNSCORED_BREED_PREVIEW
import com.example.doglens.data.local.LocalDogRecognition
import com.example.doglens.data.local.decodeDogPhoto
import com.example.doglens.data.local.encodeRecognitionJpeg
import com.example.doglens.data.remote.DogRecognitionApi
import com.example.doglens.data.remote.consumeRecognitionQuota
import com.example.doglens.utils.TimeUtils
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Source
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

internal class FirestoreRecognitionRepository(
    private val dogs: DogRepository,
    private val account: FirestoreAccountData = FirestoreAccountData(),
    private val api: DogRecognitionApi = DogRecognitionApi(),
    private val context: Context = FirebaseApp.getInstance().applicationContext,
    private val auth: FirebaseAuth = FirebaseAuth.getInstance()
) : RecognitionRepository {
    private val localRecognition by lazy { LocalDogRecognition(context) }
    @Volatile private var latestBreedPreview: RecognitionResult? = null

    override suspend fun recognize(imageUri: Uri, onProgress: (Int) -> Unit): RecognitionResult {
        val user = auth.currentUser ?: error("Vui lòng đăng nhập để nhận diện và lưu kết quả.")
        val history = account.requireCollection("recognitions")
        val record = history.document()
        onProgress(10)
        val photo = withContext(Dispatchers.IO) { decodeDogPhoto(context, imageUri) }
        val prediction: List<BreedCandidate>
        val bytes: ByteArray
        try {
            onProgress(38)
            val token = user.getIdToken(false).await().token ?: error("Phiên đăng nhập đã hết hạn.")
            if (api.isConfigured && !localRecognition.hasNativePreview) {
                bytes = withContext(Dispatchers.IO) { photo.encodeRecognitionJpeg() }
                prediction = api.recognize(bytes, "image/jpeg", token)
            } else {
                consumeRecognitionQuota(token)
                prediction = withContext(Dispatchers.Default) {
                    localRecognition.recognize(photo, onProgress)
                }
                bytes = withContext(Dispatchers.IO) { photo.encodeRecognitionJpeg() }
            }
        } finally {
            photo.recycle()
        }
        val (dogId, confidence) = prediction.first()
        val dog = dogs.getDogById(dogId) ?: error("Giống chó này chưa có trong danh mục.")
        check(auth.currentUser?.uid == user.uid) { "Phiên đăng nhập đã thay đổi." }
        onProgress(80)
        if (confidence == UNSCORED_BREED_PREVIEW) {
            return RecognitionResult(
                record.id, user.uid, dogId, confidence, imageUri.toString(), TimeUtils.nowIso()
            ).also {
                latestBreedPreview = it
                onProgress(100)
            }
        }
        val image = photoFile(user.uid, record.id)
        withContext(Dispatchers.IO) {
            image.parentFile?.mkdirs()
            image.writeBytes(bytes)
            if (prediction.size > 1) {
                val candidates = JSONArray()
                prediction.drop(1).forEach {
                    candidates.put(JSONObject().put("dogId", it.dogId).put("confidence", it.confidence))
                }
                runCatching { candidatesFile(user.uid, record.id).writeText(candidates.toString()) }
            }
        }

        val notification = checkNotNull(history.parent).collection("notifications").document(record.id)
        account.db.batch()
            .set(record, mapOf("dogId" to dogId, "confidence" to confidence, "createdAt" to FieldValue.serverTimestamp()))
            .set(notification, mapOf(
                "type" to "RECOGNITION",
                "title" to "Đã nhận diện thành công",
                "message" to "${dog.name} · $confidence% độ tin cậy",
                "createdAt" to FieldValue.serverTimestamp(),
                "isRead" to false
            )).commit().await()
        onProgress(100)
        return RecognitionResult(record.id, user.uid, dogId, confidence, Uri.fromFile(image).toString(),
            TimeUtils.nowIso(), prediction.drop(1))
    }

    override suspend fun getHistory(): List<RecognitionResult> {
        val history = account.collection("recognitions") ?: return emptyList()
        val snapshot = withTimeoutOrNull(3_000) { history.get().await() } ?: history.get(Source.CACHE).await()
        val documents = snapshot.documents
        if (documents.isEmpty()) return emptyList()
        val byId = dogs.getDogs().associateBy { it.id }
        return documents.map { it.toResult(byId[it.string("dogId")]) }
    }

    override suspend fun getById(id: String): RecognitionResult? {
        if (id.isBlank()) return null
        latestBreedPreview?.takeIf { it.id == id && it.userId == auth.currentUser?.uid }?.let { return it }
        val history = account.collection("recognitions") ?: return null
        val record = history.document(id).get().await()
        if (!record.exists()) return null
        val dog = dogs.getDogById(record.string("dogId"))
        return withContext(Dispatchers.IO) {
            val result = record.toResult(dog)
            result.copy(candidates = readCandidates(result.userId, result.id))
        }
    }

    override suspend fun getPreviews(ids: Set<String>): Map<String, RecognitionResult> {
        val history = account.collection("recognitions") ?: return emptyMap()
        if (ids.isEmpty()) return emptyMap()
        val uid = checkNotNull(history.parent).id
        val records = ids.chunked(30).flatMap { group ->
            val query = history.whereIn(FieldPath.documentId(), group)
            (withTimeoutOrNull(3_000) { query.get().await() } ?: query.get(Source.CACHE).await()).documents
        }
        val catalog = if (withContext(Dispatchers.IO) { records.any { !photoFile(uid, it.id).isFile } }) {
            try {
                withTimeoutOrNull(3_000) { dogs.getDogs().associateBy { it.id } }.orEmpty()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyMap()
            }
        } else emptyMap()
        return withContext(Dispatchers.IO) {
            records.associate { record -> record.id to record.toResult(catalog[record.string("dogId")]) }
        }
    }

    override suspend fun delete(id: String) {
        val history = account.requireCollection("recognitions")
        history.document(id).delete().await()
        withContext(Dispatchers.IO) { deleteLocalResult(checkNotNull(history.parent).id, id) }
    }

    override suspend fun clearHistory() {
        val history = account.requireCollection("recognitions")
        val uid = checkNotNull(history.parent).id
        while (true) {
            val documents = history.limit(400).get(com.google.firebase.firestore.Source.SERVER).await().documents
            if (documents.isEmpty()) break
            val batch = account.db.batch()
            documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            withContext(Dispatchers.IO) { documents.forEach { deleteLocalResult(uid, it.id) } }
        }
    }

    private fun DocumentSnapshot.toResult(dog: Dog?): RecognitionResult {
        val uid = checkNotNull(reference.parent.parent).id
        val photo = photoFile(uid, id)
        val breedId = string("dogId")
        val bundledPhoto = if (photo.isFile) 0 else
            context.resources.getIdentifier("breed_photo_$breedId", "drawable", context.packageName)
        val image = when {
            photo.isFile -> Uri.fromFile(photo).toString()
            bundledPhoto != 0 -> "android.resource://${context.packageName}/$bundledPhoto"
            !dog?.imageUrl.isNullOrBlank() -> dog?.imageUrl.orEmpty()
            dog?.localImageRes != null && dog.localImageRes != R.drawable.ic_detail_paw ->
                "android.resource://${context.packageName}/${dog.localImageRes}"
            else -> ""
        }
        val storedTime = get("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
        val recordedAt = when (storedTime) {
            is com.google.firebase.Timestamp -> storedTime.toDate().time
            is String -> TimeUtils.parseIso(storedTime)
            else -> null
        }?.takeIf { it > 0 }
            ?: photo.lastModified().takeIf { it > 0 }
        return RecognitionResult(id, uid, breedId, int("confidence") ?: 0, image,
            recordedAt?.let(TimeUtils::toIso).orEmpty())
    }

    private fun photoFile(uid: String, id: String): File {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,100}"))) { "Mã ảnh không hợp lệ." }
        return File(context.noBackupFilesDir, "recognitions/$uid/$id")
    }

    private fun candidatesFile(uid: String, id: String): File {
        val photo = photoFile(uid, id)
        return photo.resolveSibling("${photo.name}.candidates.json")
    }

    private fun readCandidates(uid: String, id: String): List<BreedCandidate> = runCatching {
        val file = candidatesFile(uid, id)
        if (!file.isFile) return emptyList()
        val stored = JSONArray(file.readText())
        (0 until minOf(stored.length(), 2)).map { index ->
            val candidate = stored.getJSONObject(index)
            BreedCandidate(candidate.getString("dogId"), candidate.getInt("confidence"))
        }
    }.getOrDefault(emptyList())

    private fun deleteLocalResult(uid: String, id: String) {
        photoFile(uid, id).delete()
        candidatesFile(uid, id).delete()
    }

}

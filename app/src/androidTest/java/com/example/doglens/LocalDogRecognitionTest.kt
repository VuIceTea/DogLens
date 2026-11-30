package com.example.doglens

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.example.doglens.data.local.LocalDogRecognition
import com.example.doglens.data.local.decodeDogPhoto
import com.example.doglens.data.model.UNSCORED_BREED_PREVIEW
import com.example.doglens.data.repository.RecognitionFailedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.InputStream

class LocalDogRecognitionTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val recognition = LocalDogRecognition(context)

    @Test
    fun recognizesGoldenRetrieverFromImageUri() {
        context.resources.openRawResource(R.drawable.img_golden_retriever).use { photo ->
            assertBreed(photo, ".png", "golden_retriever")
        }
    }

    @Test
    fun recognizesLabradorFromOutdoorPhoto() {
        val fixtures = InstrumentationRegistry.getInstrumentation().context.assets
        fixtures.open("labrador_on_beach.jpg").use { photo ->
            assertBreed(photo, ".jpg", "labrador_retriever", fromContentProvider = true)
        }
    }

    @Test
    fun retriesWithLessBackgroundForAffenpinscher() {
        context.resources.openRawResource(R.drawable.breed_photo_affenpinscher).use { photo ->
            assertBreed(photo, ".jpg", "affenpinscher")
        }
    }

    @Test
    fun preservesDachshundRecognitionWithNativePreview() {
        assumeTrue(recognition.hasNativePreview)
        context.resources.openRawResource(R.drawable.breed_photo_dachshund).use { photo ->
            assertBreed(photo, ".jpg", "dachshund")
        }
    }

    @Test
    fun recognizesNativeBreedPreviewFromImageUri() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        val filename = args.getString("nativePreviewPhoto").orEmpty()
        val expected = args.getString("nativePreviewBreed")
        assumeTrue(filename.matches(Regex("[a-zA-Z0-9_-]+\\.jpg")) && expected != null)
        assertTrue(recognition.hasNativePreview)
        instrumentation.uiAutomation.executeShellCommand("cat /data/local/tmp/$filename").let { descriptor ->
            ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { photo ->
                assertBreed(photo, ".jpg", checkNotNull(expected), nativePreview = true)
            }
        }
    }

    private fun assertBreed(
        input: InputStream,
        suffix: String,
        expectedDogId: String,
        fromContentProvider: Boolean = false,
        nativePreview: Boolean = false
    ) {
        val images = File(context.cacheDir, "images").apply { mkdirs() }
        val image = File.createTempFile("doglens-test-", suffix, images)
        try {
            image.outputStream().use { output -> input.copyTo(output) }
            val uri = if (fromContentProvider) {
                FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", image)
            } else {
                Uri.fromFile(image)
            }
            val photo = decodeDogPhoto(context, uri)
            try {
                val candidates = recognition.recognize(photo) {}
                val (dogId, confidence) = candidates.first()
                assertEquals(expectedDogId, dogId)
                if (nativePreview) assertEquals(UNSCORED_BREED_PREVIEW, confidence)
                else assertTrue(confidence in 65..99)
                if (fromContentProvider) {
                    assertEquals(3, candidates.size)
                    assertEquals(3, candidates.map { it.dogId }.distinct().size)
                    val scores = candidates.map { it.confidence }
                    assertEquals(scores.sortedDescending(), scores)
                }
            } finally {
                photo.recycle()
            }
        } finally {
            image.delete()
        }
    }

    @Test
    fun rejectsImageWithNoDog() {
        val photo = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
        photo.eraseColor(Color.GRAY)
        try {
            assertThrows(RecognitionFailedException::class.java) { recognition.recognize(photo) {} }
        } finally {
            photo.recycle()
        }
    }
}

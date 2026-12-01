import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.google.gms.google-services")
}

android {
    namespace = "com.example.doglens"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.doglens"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
        val recognitionUrl = providers.gradleProperty("DOG_RECOGNITION_API_URL").orElse("").get()
        val escapedUrl = recognitionUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "DOG_RECOGNITION_API_URL", "\"$escapedUrl\"")

        val localPremiumUrl = providers.fileContents(rootProject.layout.projectDirectory.file("local.properties"))
            .asText.map { contents ->
                Properties().apply { load(contents.reader()) }.getProperty("DOG_PREMIUM_API_URL", "")
            }
        val premiumUrl = providers.gradleProperty("DOG_PREMIUM_API_URL").orElse(localPremiumUrl).orElse("").get()
        val escapedPremiumUrl = premiumUrl.replace("\\", "\\\\").replace("\"", "\\\"")
        buildConfigField("String", "DOG_PREMIUM_API_URL", "\"$escapedPremiumUrl\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }
    androidResources { noCompress += "onnx" }
    providers.gradleProperty("DOG_NATIVE_PREVIEW_ASSETS").orNull?.let { previewAssets ->
        sourceSets.getByName("debug").assets.srcDir(previewAssets)
    }

    buildTypes {
        release {
            optimization {
                enable = true
                packageScope = setOf("androidx.**", "kotlin.**", "kotlinx.**")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)
    implementation(libs.material)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    // Firebase BoM
    implementation(platform("com.google.firebase:firebase-bom:34.9.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")

    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    implementation("com.github.bumptech.glide:glide:4.16.0")

    implementation("com.facebook.android:facebook-login:19.0.0")

    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.23.2")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.0.0")

    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
}

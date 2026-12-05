plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.aria.recipes"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "com.aria.recipes"
        minSdk = 29
        targetSdk = 36
        versionCode = 19
        versionName = "2.8"
        // The OCR engine is ~11 MB per CPU type: modern phones + the x86_64 emulator only.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    // Ground-truth cases (photos, pages, expected.json) live in the git-ignored e2e/ folder; see tools/e2e.sh.
    sourceSets["androidTest"].assets.srcDir("../e2e")

    buildTypes {
        release {
            // R8 makes Compose noticeably smoother; signed with the debug key for sideloading.
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.getByName("debug")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)
    implementation(libs.mlkit.text.recognition)
    testImplementation(libs.junit)
    testImplementation("org.json:json:20240303") // android.jar's org.json is a stub on the JVM
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}

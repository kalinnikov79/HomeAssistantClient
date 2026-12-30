plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "ru.kalinnikov.homeassistantclient"
    compileSdk = 35

    defaultConfig {
        applicationId = "ru.kalinnikov.homeassistantclient"
        minSdk = 28
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }
}

// Имена APK на выходе:
//   debug   -> app/build/outputs/apk/debug/HAClient-Debug.apk
//   release -> app/build/outputs/apk/release/HAClient.apk (без подписи, если не задан signingConfig)
androidComponents {
    onVariants { variant ->
        val apkName = when (variant.buildType) {
            "debug" -> "HAClient-Debug.apk"
            "release" -> "HAClient.apk"
            else -> "HAClient-${variant.buildType}.apk"
        }
        variant.outputs.forEach { output ->
            output.outputFileName.set(apkName)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.moshi.kotlin)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.core)
    debugImplementation(libs.androidx.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

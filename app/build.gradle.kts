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
//   release -> app/build/outputs/apk/release/HAClient.apk (без подписи, пока не задан signingConfig)
// AGP 8.7 не даёт задать outputFileName через Variant API (Unresolved reference), поэтому
// файл переименовывается после сборки стандартным File API.
val apkOutputRoot = layout.buildDirectory.dir("outputs/apk")

tasks.matching { it.name == "assembleDebug" || it.name == "assembleRelease" }.configureEach {
    doLast {
        val buildType = if (this.name == "assembleDebug") "debug" else "release"
        val apkDir = apkOutputRoot.get().dir(buildType).asFile
        val targetName = if (buildType == "debug") "HAClient-Debug.apk" else "HAClient.apk"
        val source = listOf("app-$buildType.apk", "app-$buildType-unsigned.apk")
            .map { File(apkDir, it) }
            .firstOrNull { it.exists() }
        if (source != null) {
            val target = File(apkDir, targetName)
            if (target.exists()) target.delete()
            source.renameTo(target)
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.moshi.kotlin)
    implementation(libs.androidx.work.runtime.ktx)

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

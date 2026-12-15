plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "top.jianpushibie.wishplanet"
    compileSdk = 35
    defaultConfig {
        applicationId = "top.jianpushibie.wishplanet"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "0.16.0-dev"
        resValue("string", "app_name", "心愿乐园")
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".review"
            versionNameSuffix = "-review"
            resValue("string", "app_name", "心愿乐园·只读预览")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}

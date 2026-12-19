plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.barroute.app"
    compileSdk = 35
    defaultConfig {
        minSdk = 26
        applicationId = "com.barroute.app"
        targetSdk = 35
        versionCode = 5
        versionName = "1.3.2"
    }
    val crimsonKeystore: String? = System.getenv("CRIMSON_KEYSTORE")?.takeIf { it.isNotBlank() }
    signingConfigs {
        if (crimsonKeystore != null) {
            create("release") {
                storeFile = file(crimsonKeystore)
                storePassword = System.getenv("CRIMSON_STORE_PASS")
                keyAlias = System.getenv("CRIMSON_KEY_ALIAS")?.takeIf { it.isNotBlank() } ?: "crimson"
                keyPassword = System.getenv("CRIMSON_KEY_PASS")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (crimsonKeystore != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":core-engine"))
    implementation(project(":core-network"))
    implementation(project(":core-data"))
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.okhttp)
    implementation(libs.androidx.core.ktx)
    implementation("com.google.zxing:core:3.5.3")
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.hilt.android)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.palette)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    implementation(libs.compose.foundation)
    implementation(libs.coil.compose)
    implementation(libs.hilt.navigation.compose)
    implementation(libs.room.ktx)
    testImplementation(libs.junit)
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.kotlinx.coroutines.test)
    ksp(libs.hilt.compiler)
    implementation(platform(libs.compose.bom))
    debugImplementation(libs.compose.ui.tooling)
}


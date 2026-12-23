plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.meiloon.mlcontrolcore_aos"
    compileSdk = 36

    buildFeatures {
        viewBinding = true
        buildConfig = true
        compose = true
    }

    defaultConfig {
        applicationId = "com.meiloon.mlcontrolcore_aos"
        minSdk = 26
        targetSdk = 36
        versionCode = 57
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            buildConfigField("boolean", "SHOW_LOG", "false")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            buildConfigField( "boolean", "SHOW_LOG", "true")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    // ----------------------------------------------------
    // SDK 核心 (Local AAR / JAR)
    // ----------------------------------------------------
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.jar", "*.aar"))))

    // ====================================================
    // 1. 共用 Dependencies (Both App & SDK Use)
    // ====================================================
    // AndroidX & Lifecycle 基礎架構
    implementation(libs.bundles.basic)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.fragment.ktx)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.bundles.lifecycle)
    implementation(libs.bundles.androidx)
    implementation(libs.core.splashscreen)

    // BLE 藍牙
    implementation(libs.rxandroidble)

    // RxJava & 協程 & AutoDispose
    implementation(libs.bundles.rxjava)
    implementation(libs.kotlinx.coroutines.rx3)
    implementation(libs.bundles.autodispose)

    // HTTP 網路 (Retrofit / OkHttp / Gson)
    implementation(libs.bundles.retrofit)

    // 系統權限 & 事件總線
    implementation(libs.permissionx)
    implementation(libs.eventbus)

    // 頁面導航
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)

    // ====================================================
    // 2. SDK 專用 Dependencies (SDK Specific)
    // ====================================================
    // Room 資料庫
    implementation(libs.bundles.room)
    annotationProcessor(libs.androidx.room.compiler)

    // MQTT 物聯網通訊
    implementation(libs.bundles.mqtt)

    // Firebase
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.firestore)

    // 圖片載入 & 介面樣式工具 (SDK layout dialog_progress.xml 所需)
    implementation(libs.avloadingindicatorview)
    implementation(libs.bundles.glide)
    implementation(libs.bundles.immersionbar)
    implementation(libs.bundles.calligraphy3)

    // App 更新 & Log
    implementation(libs.bundles.update)
    implementation(libs.logger)

    // ====================================================
    // 3. App 專用 Dependencies (App Specific)
    // ====================================================
    // Jetpack Compose (App 畫面)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    // App 特定 UI 視覺元件
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.gridlayout)

    // Debug & Test (App 專用)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}

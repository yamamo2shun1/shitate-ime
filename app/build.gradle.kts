plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 変換エンジンの辞書とモデル (tools/fetch_engine_assets.ps1 で取得)。APK に無圧縮で入れ、端末ではそのまま使う
val engineAssets = rootProject.file("engine-assets")

android {
    namespace = "app.shitate.ime"
    compileSdk = 36
    // shunti IME の Android 版と同じ NDK
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "app.shitate.ime"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
        ndk {
            // 実機 (arm64) とエミュレータ (x86_64)
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
        externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static")
            }
        }
    }

    buildTypes {
        // 行列計算が -O0 だと数倍遅いので、debug でもエンジンは最適化する (CMakeLists.txt 側で -O3)
        release {
            isMinifyEnabled = false
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 辞書とモデルは圧縮しない (AAsset_getBuffer でコピーせずに使うため)
    androidResources {
        noCompress += listOf("bin")
    }

    sourceSets["main"].assets.srcDir(engineAssets)

    // 設定の画面でバージョン (BuildConfig.VERSION_NAME) を出す
    buildFeatures {
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    // 単体テストだけ (APK には入らない)
    testImplementation("junit:junit:4.13.2")
}

// 辞書とモデルが無いままビルドしたときに気付けるようにする (ビルドは止めない)
val checkEngineAssets by tasks.registering {
    doLast {
        val missing = listOf("kkc_lex.bin", "kkc_model.bin").filter { !File(engineAssets, it).exists() }
        if (missing.isNotEmpty()) {
            logger.warn("警告: engine-assets/ に $missing がありません。tools/fetch_engine_assets.ps1 を実行してください (無いと変換エンジンを開けません)")
        }
    }
}
tasks.named("preBuild") { dependsOn(checkEngineAssets) }

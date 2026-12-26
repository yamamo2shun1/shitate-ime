import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 変換エンジンの辞書とモデル (tools/fetch_engine_assets.ps1 で取得)。APK に無圧縮で入れ、端末ではそのまま使う
val engineAssets = rootProject.file("engine-assets")

// リリース用の署名 (アップロード鍵)。リポジトリの直下の keystore.properties から読む (Git には入れない。docs/release.md)
//   storeFile=鍵ストアのパス  storePassword=…  keyAlias=…  keyPassword=…
val keystoreFile = rootProject.file("keystore.properties")
val keystore: Properties? = keystoreFile.takeIf { it.isFile }?.let { f -> Properties().apply { f.inputStream().use { load(it) } } }

android {
    namespace = "app.shitate.ime"
    compileSdk = 36
    // shunti IME の Android 版と同じ NDK
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "app.shitate.ime"
        minSdk = 31
        targetSdk = 36
        versionCode = 45
        versionName = "1.0.3"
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

    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = keystore.getProperty("storeFile")?.let { rootProject.file(it) }
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        // 行列計算が -O0 だと数倍遅いので、debug でもエンジンは最適化する (CMakeLists.txt 側で -O3)
        release {
            isMinifyEnabled = false
            // keystore.properties が無ければ署名しない (下の checkReleaseSigning で、リリース版を作るときに止める)
            signingConfig = signingConfigs.findByName("release")
            // Google Play にネイティブのシンボル (関数名の表) を渡し、クラッシュの報告で関数名を見られるようにする
            ndk {
                debugSymbolLevel = "SYMBOL_TABLE"
            }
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

    // 単体テストでは android.util.Log などを何もしないものにする (EngineWorker がログを出すため)
    testOptions {
        unitTests.isReturnDefaultValues = true
    }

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

// リリース版 (AAB / APK) を作るときに、署名の設定と辞書・モデルがそろっているかを確かめる (無ければ止める)
val checkReleaseSigning by tasks.registering {
    val hasKeystore = keystore != null
    val storeFile = keystore?.getProperty("storeFile")?.let { rootProject.file(it) }
    val missingKeys = listOf("storeFile", "storePassword", "keyAlias", "keyPassword").filter { keystore?.getProperty(it).isNullOrEmpty() }
    val assetsMissing = listOf("kkc_lex.bin", "kkc_model.bin").filter { !File(engineAssets, it).exists() }
    doLast {
        if (!hasKeystore) throw GradleException("リリース版の署名の設定がありません。keystore.properties を作ってください (docs/release.md)")
        if (missingKeys.isNotEmpty()) throw GradleException("keystore.properties に $missingKeys がありません (docs/release.md)")
        if (storeFile == null || !storeFile.isFile) throw GradleException("鍵ストア $storeFile がありません (keystore.properties の storeFile)")
        if (assetsMissing.isNotEmpty()) throw GradleException("engine-assets/ に $assetsMissing がありません。tools/fetch_engine_assets.ps1 を実行してください")
    }
}
tasks.matching { it.name == "bundleRelease" || it.name == "assembleRelease" }.configureEach { dependsOn(checkReleaseSigning) }
tasks.matching { it.name == "preReleaseBuild" }.configureEach { mustRunAfter(checkReleaseSigning) }

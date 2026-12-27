import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// Ключ подписи лежит вне репозитория, путь к его настройкам — signing=… в local.properties. Нет ключа (или -PnoKey) — обычная сборка в build/, выпуск без подписи
val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
val signing = Properties().apply {
    val f = File(local.getProperty("signing", "-"))
    if (f.exists() && findProperty("noKey") == null) f.inputStream().use { load(it) }
}

// Сборка — вне Documents: папка синхронизируется с iCloud, и он подкладывает в build копии «… 2.dex»
// («Type … is defined multiple times»)
if (signing.isNotEmpty()) layout.buildDirectory.set(File(System.getProperty("user.home"), "Library/Caches/${findProperty("outDir") ?: "HubmePlayerBuild"}/app"))

android {
    namespace = "com.hubme.player"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.hubme.player"
        minSdk = 26 // Android 8; ниже — нет каналов уведомлений и «картинки в картинке»
        targetSdk = 35
        // -PverCode=21 — собрать «следующую» версию, чтобы проверить обновление
        versionCode = (findProperty("verCode") as String?)?.toInt() ?: 28
        // где лежит update.json с последней версией (data/Updates.kt)
        buildConfigField("String", "UPDATE_URL", "\"https://github.com/addone-app/addone/releases/latest/download/update.json\"")
        buildConfigField("String", "HOME_URL", "\"https://github.com/addone-app/addone\"")
        versionName = (findProperty("verName") as String?) ?: "1.27"
        // Телефонам — только arm64: Python для yt-dlp под один процессор, APK вдвое меньше.
        // -Pabi=arm64-v8a,armeabi-v7a — файл для телевизоров и приставок: Android TV часто 32-битный
        ndk { abiFilters += ((findProperty("abi") as String?) ?: "arm64-v8a").split(",") }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            if (signing.isNotEmpty()) {
                storeFile = File(signing.getProperty("storeFile"))
                storePassword = signing.getProperty("storePassword")
                keyAlias = signing.getProperty("keyAlias")
                keyPassword = signing.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signing.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    packaging {
        // youtubedl-android запускает Python из папки нативных библиотек — они должны лежать распакованными
        jniLibs { useLegacyPackaging = true; keepDebugSymbols += setOf("**/libpython.zip.so", "**/libpython.so", "**/libqjs.so") }
        resources { excludes += setOf("META-INF/*.kotlin_module", "META-INF/LICENSE*", "META-INF/NOTICE*", "DebugProbesKt.bin") }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }
}

dependencies {
    val media3 = "1.8.0"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-session:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")
    implementation("androidx.media3:media3-database:$media3")
    // Chromecast: CastPlayer + Google Cast, поиск устройств — MediaRouter
    implementation("androidx.media3:media3-cast:$media3")
    implementation("androidx.mediarouter:mediarouter:1.7.0")

    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-process:2.9.4")
    implementation("androidx.window:window:1.4.0")
    implementation("androidx.webkit:webkit:1.14.0")
    // фоновые задачи: уведомления о новых роликах, умные загрузки
    implementation("androidx.work:work-runtime-ktx:2.10.1")

    implementation("com.composables:icons-lucide-android:1.1.0")
    implementation("io.coil-kt.coil3:coil-compose:3.3.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.3.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // yt-dlp на Android: Python + yt-dlp + QuickJS (Unlicense / MIT / GPL-совместимо для личного использования)
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")

    testImplementation("junit:junit:4.13.2")
}

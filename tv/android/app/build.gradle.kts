import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// The release key stays outside the repository. keystore.properties (ignored)
// names storeFile, storePassword, keyAlias and keyPassword.
val keystore = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

// -Papi22=true (scripts/build-android-tv.sh --api22) builds the Android 5.1 package
// for legacy TVs & projectors: its own application id (com.versa.tv.legacy), build
// directory and Go core, and the last AndroidX/Media3/Coil releases supporting API 22.
val api22 = providers.gradleProperty("api22").map(String::toBoolean).getOrElse(false)
val includeX86_64 = providers.gradleProperty("includeX86_64").map(String::toBoolean).getOrElse(false)
if (api22) {
    layout.buildDirectory.set(layout.projectDirectory.dir("build/api22"))
}

val versaVersion = providers.gradleProperty("versaVersion")
    .orElse(providers.environmentVariable("VERSA_VERSION"))
    .getOrElse("1.3.0")
    .removePrefix("v")

val parsedVersion = Regex("^(\\d+)\\.(\\d+)\\.(\\d+)").find(versaVersion)
    ?: error("invalid versaVersion: $versaVersion (want X.Y.Z)")
val (verMajor, verMinor, verPatch) = parsedVersion.destructured

android {
    namespace = "com.versa.tv"
    // AndroidX dependencies require a newer compile SDK than targetSdk 35.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.versa.tv"
        minSdk = if (api22) 22 else 23
        if (api22) applicationIdSuffix = ".legacy"
        targetSdk = 35
        versionCode = verMajor.toInt() * 10000 + verMinor.toInt() * 100 + verPatch.toInt()
        versionName = "$verMajor.$verMinor.$verPatch-versatv" + if (api22) "-api22" else ""
        resourceConfigurations += listOf("zh", "en")
        if (!api22) {
            ndk {
                abiFilters += if (includeX86_64) {
                    listOf("arm64-v8a", "armeabi-v7a", "x86_64")
                } else {
                    listOf("arm64-v8a", "armeabi-v7a")
                }
            }
        }
    }

    splits {
        abi {
            if (api22) {
                // Android 5.1 (API 22) legacy TVs & projectors are overwhelmingly 32-bit ARM.
                isEnable = true
                reset()
                include("armeabi-v7a")
                isUniversalApk = false
            } else {
                // Standard build ships one universal (arm64-v8a + armeabi-v7a) APK so TV/projector
                // owners never have to guess 32-bit vs 64-bit OS on 64-bit SoCs.
                isEnable = false
            }
        }
    }

    signingConfigs {
        // Fixed deterministic debug keystore so every CI and local build shares the exact same
        // signing certificate and supports seamless in-app OTA overwrite updates on TV/projectors.
        getByName("debug") {
            val fixedKs = file("versa-debug.keystore")
            if (fixedKs.exists()) {
                storeFile = fixedKs
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (keystore.isNotEmpty()) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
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

    if (api22) {
        sourceSets.named("main") {
            jniLibs.setSrcDirs(listOf("build/api22-jni"))
        }
    }

    packaging {
        // Compress libversa_tv_core.so inside the APK (~55MB universal -> ~23MB), matching mobile/android.
        jniLibs.useLegacyPackaging = true
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*",
                "/META-INF/*.version",
                "/DebugProbesKt.bin",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    val composeBom = if (api22) "2025.11.00" else "2026.09.00"
    val tvMaterial = if (api22) "1.0.1" else "1.1.0"
    val activity = if (api22) "1.11.0" else "1.13.0"
    val lifecycle = if (api22) "2.9.4" else "2.10.0"
    val media3 = if (api22) "1.8.0" else "1.11.1"
    val coil = if (api22) "3.4.0" else "3.6.3"

    implementation(platform("androidx.compose:compose-bom:$composeBom"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.tv:tv-material:$tvMaterial")
    implementation("androidx.activity:activity-compose:$activity")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:$lifecycle")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:$lifecycle")

    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("io.coil-kt.coil3:coil-compose:$coil")
    implementation("io.coil-kt.coil3:coil-network-okhttp:$coil")
    implementation("com.google.zxing:core:3.5.4")

    testImplementation("junit:junit:4.13.2")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
}

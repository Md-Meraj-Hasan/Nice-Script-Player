plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.chaquo.python")
}

android {
    namespace = "com.meraj.nicescriptplayer"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.meraj.nicescriptplayer"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.3.0"

        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    sourceSets.getByName("main").assets.srcDir(
        rootProject.file("vendor/piper-kotlin/third-party/espeak-ng/build")
    )
}

chaquopy {
    defaultConfig {
        version = "3.11"
        pip {
            install("-r", "../requirements-android.txt")
        }
    }
    sourceSets {
        getByName("main") {
            srcDir("../python")
        }
    }
}

dependencies {
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.7")
    // Explicit runtime dependency required by FFmpegKit 8.1.7.
    implementation("com.arthenica:smart-exception-java:0.2.1")
    implementation("dev.ihorshevchuk.piper:piper-engine")
    implementation("dev.ihorshevchuk.piper:piper-utils")
}

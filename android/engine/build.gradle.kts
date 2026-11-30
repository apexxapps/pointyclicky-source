// :engine: ScummVM behind one Kotlin object (API.md). Twin: ScummVMKit/ (iOS).
// The native side is ScummVMKit's own: the archive tools/build-scummvmkit-android.sh
// builds (ScummVMKit/lib/android), the bridge's portable core and readers
// (ScummVMKit/bridge), and the JNI shell here (src/main/cpp), linked by CMake into
// libscummvm.so, the name ScummVM's Java side loads. Never copied: one source.
plugins {
    id("com.android.library")
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "app.apexx.pointyclicky.engine"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "29.0.14206865"        // r28+: 16 KB pages (Play's rule for Android 15+)

    defaultConfig {
        minSdk = 31
        ndk { abiFilters += "arm64-v8a" }   // Twin: Settled (26 Nov 2026)
        externalNativeBuild { cmake { arguments += listOf("-DANDROID_STL=c++_static") } }
        consumerProguardFiles("consumer-rules.pro")
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    sourceSets["main"].assets.directories.add(layout.buildDirectory.dir("generated/engineData").get().asFile.path)
}

// The engine's data (ScummVMKit/data: sky.cpt, kyra.dat, grim-mouse.lab, the 3D
// shaders...) as assets under scummvm/, unpacked into the app's storage at first use
// (EngineData.kt): the iOS app's bundle root, shared, never copied into android/.
val engineData = tasks.register<Sync>("engineData") {
    from(file("../../ScummVMKit/data"))
    from(file("../../ScummVMKit/lib/android")) { include("gamepad.svg") }   // the backend asks for it, even hidden
    into(layout.buildDirectory.dir("generated/engineData/scummvm"))
}
tasks.named("preBuild") { dependsOn(engineData) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.kotlinx.coroutines.android)
}

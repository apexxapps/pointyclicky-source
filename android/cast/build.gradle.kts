// :cast: casting's wire, shared by the TV receiver (:tv) and, later, the phone's side (:app).
// Twin: PointyClickyTV/Cast/CastProtocol.swift and CastPairing.swift (the files the iOS phone,
// the tvOS receiver and the Mac stand-in share). No engine, no Google library, no screen: plain
// Kotlin and the platform's crypto, so its JUnit cases run on the Mac's JVM against the iOS
// code's own vectors (tools/tv/vectors/cast-vectors.json, CastVectorsTest).
plugins {
    id("com.android.library")
}

android {
    namespace = "app.apexx.pointyclicky.cast"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        // The TV's floor (DECISIONS.md, 31 Dec 2026: Fire TV and older Android TVs); the phone's is 31.
        minSdk = 28
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint { error += "NewApi" }
}

dependencies {
    testImplementation(libs.junit)
    testImplementation(libs.json)
}

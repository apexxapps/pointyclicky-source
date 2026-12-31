import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// One version for both apps: the iOS project's MARKETING_VERSION (project.yml). The build
// number comes from CI (GitHub Actions on the same v tag), 1 locally.
val marketingVersion: String = rootProject.file("../project.yml").readLines()
    .first { it.trim().startsWith("MARKETING_VERSION:") }.substringAfter(":").trim().trim('"')

android {
    namespace = "app.apexx.pointyclicky"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "29.0.14206865"        // r28+: 16 KB pages (Play's rule for Android 15+)

    defaultConfig {
        applicationId = "app.apexx.pointyclicky"   // the iOS bundle id (Twin: Settled)
        minSdk = 31                                // Android 12 (Twin: Settled)
        //noinspection OldTargetApi
        targetSdk = 36
        versionName = marketingVersion
        versionCode = (System.getenv("BUILD_NUMBER") ?: "1").toInt()
        // Native code ships for arm64-v8a only (Twin: Settled, 26 Nov 2026).
        ndk { abiFilters += "arm64-v8a" }
        // The Cloud project Play Integrity asks under (Play Console › App integrity: the studio's
        // apexx-apps, linked 27 Nov 2026). Not secret: a project number, not a key.
        buildConfigField("long", "PLAY_CLOUD_PROJECT", (System.getenv("PLAY_CLOUD_PROJECT") ?: "521558896458") + "L")
    }

    // The studio's upload key (Play App Signing holds the app key), as every app's: never in the
    // repo, never printed. Without it a release build is unsigned.
    val upload = File(System.getProperty("user.home"), ".config/apexxapps/android-upload.properties")
    signingConfigs {
        if (upload.exists()) create("upload") {
            val p = Properties().apply { upload.inputStream().use { s -> this.load(s) } }
            storeFile = file(p.getProperty("storeFile")); storePassword = p.getProperty("storePassword")
            keyAlias = p.getProperty("keyAlias"); keyPassword = p.getProperty("keyPassword")
        }
    }

    buildTypes {
        release {
            signingConfigs.findByName("upload")?.let { signingConfig = it }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // The installer decoders (PointyClicky/Vendor), the iOS app's own C (Twin: shared, not ported).
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.6" } }
    // Unit tests run the pure rules on the Mac's JVM: Android's Log answers nothing there.
    testOptions { unitTests.isReturnDefaultValues = true }
    // `:app:lintRelease` is part of every Twin check (twin.json's builds) and must pass.
    lint {
        // An API newer than minSdk called unguarded crashes on Android 12: always an error
        // (InputStream.readNBytes, API 33, reached the first release candidate, 28 Nov 2026).
        error += "NewApi"
        // False positives: it can't see `withContext(Dispatchers.IO)`, so a save's picture
        // (Bitmap.compress, a worker-thread call, made on IO in PlaySession.write) reads as
        // called from the screen's thread at PlayView's three quicksave sites.
        disable += "ThreadConstraint"
    }
    sourceSets["main"].assets.directories.add(layout.buildDirectory.dir("generated/iosResources").get().asFile.path)
}

// The iOS app's own art, fonts, sounds, themes and readmes are the Android app's assets too:
// shared, never copied into android/ (one source, PointyClicky/Resources). Only the folders
// the app reads come across (not the asset catalogue, which is Xcode's).
val iosResources by tasks.registering(Sync::class) {
    val res = rootProject.file("../PointyClicky/Resources")
    from(res) { include("Art/**", "Fonts/*.ttf", "Sounds/**", "Themes/**", "Games/**", "Licences.txt") }
    into(layout.buildDirectory.dir("generated/iosResources"))
}

// The UX lint's twin (tools/uxlint.sh): the pixel style law over the Kotlin, before every build.
val uxlint by tasks.registering(Exec::class) {
    workingDir = rootProject.projectDir
    commandLine("tools/uxlint.sh")
}

tasks.named("preBuild") { dependsOn(iosResources, uxlint) }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    debugImplementation(libs.compose.ui.tooling)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.browser)   // GOG's provider sign-in (Google) in a Custom Tab (GOGFlow.kt)
    // The engine (android/engine, API.md). PointyClicky+ on Play Billing, Play's review prompt and
    // Play Integrity live in :store, a process of their own reached only by IPC (Store.kt): never a
    // Google Play library here, so the app's code can't import one (DECISIONS.md, 30 Nov 2026).
    implementation(project(":engine"))
    implementation(project(":cast"))      // PointyClicky Television's wire (TVCast)
    implementation(project(":store"))
    testImplementation(libs.junit)
    testImplementation(libs.json)
}

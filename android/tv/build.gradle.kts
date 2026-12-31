import java.util.Properties

// :tv: PointyClicky Television's receiver for Android TV, Google TV and Fire TV. Twin: PointyClickyTV/
// (iOS is the source of truth): a screen for the phone's game, its attract mode while nobody casts.
// The same applicationId as the phone's app, in the same Play listing, published as its own form
// factor (android/DECISIONS.md, 31 Dec 2026): it requires the leanback feature, the phone's build
// requires telephony, so no device is offered both.
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// One version for every app: the iOS project's MARKETING_VERSION (project.yml).
val marketingVersion: String = rootProject.file("../project.yml").readLines()
    .first { it.trim().startsWith("MARKETING_VERSION:") }.substringAfter(":").trim().trim('"')

android {
    namespace = "app.apexx.pointyclicky.tv"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "app.apexx.pointyclicky"   // the phone app's: one listing (DECISIONS.md, 31 Dec 2026)
        // Android 9: Fire OS 7, Fire OS 8 (Android 11) and the Android TVs still on 9-11 (DECISIONS.md, 31 Dec 2026).
        minSdk = 28
        //noinspection OldTargetApi
        targetSdk = 36
        versionName = marketingVersion
        // Play wants every bundle's code unique across the listing's form factors: the TV's are the
        // phone's build number plus a billion, so the two never meet.
        versionCode = 1_000_000_000 + (System.getenv("BUILD_NUMBER") ?: "1").toInt()
    }

    // The studio's upload key, as the phone's (never in the repo, never printed).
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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests.isReturnDefaultValues = true }
    lint {
        // An API newer than minSdk called unguarded crashes on an older TV: always an error.
        error += "NewApi"
    }
    sourceSets["main"].assets.directories.add(layout.buildDirectory.dir("generated/tvResources").get().asFile.path)
    sourceSets["main"].res.directories.add(layout.buildDirectory.dir("generated/tvIcon").get().asFile.path)
}

// The tvOS app's own art, clips and chime, and the app's two faces: shared, never copied into
// android/ (one source). The clips (PointyClickyTV/Resources/Clips, ~7 MB) are in git since 1.10.1:
// Xcode Cloud's tvOS build had none while they were kept out (31 Dec 2026).
val tvResources by tasks.registering(Sync::class) {
    val root = rootProject.file("..")
    from(File(root, "PointyClickyTV/Resources/Attract")) { into("Attract") }
    from(File(root, "PointyClickyTV/Resources/Clips")) { include("*.pcclip"); into("Clips") }
    from(File(root, "PointyClicky/Resources/Fonts")) { include("PressStart2P-Regular.ttf", "Tiny5-Variable.ttf"); into("Fonts") }
    into(layout.buildDirectory.dir("generated/tvResources"))
}

// The launcher's icon is the phone app's (android/tools/icon.py writes it): its mark, its themed
// mark and the ink behind them, never a second copy in the repo.
val tvIcon by tasks.registering(Sync::class) {
    val app = rootProject.file("app/src/main/res")
    from(File(app, "drawable")) { include("ic_launcher_mark.xml", "ic_launcher_mono.xml"); into("drawable") }
    from(File(app, "mipmap-anydpi")) { include("ic_launcher.xml"); into("mipmap-anydpi") }
    into(layout.buildDirectory.dir("generated/tvIcon"))
}

// A store build never goes without its attract clips (the loop would be the covers alone).
val clipsThere by tasks.registering {
    val clips = rootProject.file("../PointyClickyTV/Resources/Clips")
    doLast {
        val n = clips.listFiles { f -> f.name.endsWith(".pcclip") }?.size ?: 0
        if (n < 3) throw GradleException("PointyClickyTV/Resources/Clips has $n of the 3 clips: copy them from ~/Developer/pointyclicky-build/tv-clips/")
    }
}

// The UX lint (android/tools/uxlint.sh) covers this module too.
val uxlint by tasks.registering(Exec::class) {
    workingDir = rootProject.projectDir
    commandLine("tools/uxlint.sh")
}

tasks.named("preBuild") { dependsOn(tvResources, tvIcon, uxlint) }
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(clipsThere) }

dependencies {
    implementation(project(":cast"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.kotlinx.coroutines.android)
    testImplementation(libs.junit)
    testImplementation(libs.json)      // the pairings are kept as JSON (Android's org.json is a stub on the JVM)
}

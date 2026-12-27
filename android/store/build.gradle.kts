// :store: Google Play's own libraries (Billing, In-App Review, In-App Updates, Integrity), and the only code that
// calls them, in a process of their own (`:store`) that never loads ScummVM. No iOS twin: StoreKit,
// the review prompt and App Attest are the OS's on iOS. Why, and the rules: android/DECISIONS.md
// (30 Nov 2026, "Google's libraries in a process of their own") and Twin's Settled list.
//
// The app (the GPL program: our UI and the engine) depends on this module only to put its
// service and activity in the APK. Google's libraries are `implementation` here, so they are not
// on the app's compile classpath: the app's code can't import them. Everything but StoreWire is
// `internal`: the app can't call the code that uses them either. It speaks to the store only by
// Android IPC (StoreWire: Messenger messages of plain Bundles), and names its components by string.
plugins {
    id("com.android.library")
}

android {
    namespace = "app.apexx.pointyclicky.store"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        minSdk = 31
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.billing.ktx)
    implementation(libs.play.review.ktx)
    implementation(libs.play.app.update)
    implementation(libs.play.integrity)
}

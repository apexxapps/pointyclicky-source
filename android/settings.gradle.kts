// PointyClicky for Android: ported from the iOS app by Twin (apexxapps/tools/twin/README.md).
// Never edited by hand to change behaviour: iOS is the source of truth (android/PORTED_FROM).
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "PointyClicky"
include(":app")
// The engine (ScummVM and the bridge's JNI shell, android/engine/, its API in API.md), and its
// own bare test screen (a dev tool, never shipped).
include(":engine")
include(":engine:testapp")
// Google Play's libraries (Billing, In-App Review, Integrity) in a process of their own, never the
// engine's (android/store, android/DECISIONS.md 30 Nov 2026).
include(":store")

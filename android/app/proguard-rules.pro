# The engine's JNI shell calls back into Kotlin by name: keep what it names (android/engine).
-keep class app.apexx.pointyclicky.play.** { native <methods>; }

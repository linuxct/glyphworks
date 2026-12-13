plugins {
    id("com.android.application") version "9.4.1" apply false
    // Both compiler plugins use the same Kotlin version in settings.gradle.kts.
    id("org.jetbrains.kotlin.plugin.compose") apply false
    id("org.jetbrains.kotlin.plugin.serialization") apply false
}

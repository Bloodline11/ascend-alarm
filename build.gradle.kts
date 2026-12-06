// Root build file. AGP 9 compiles Kotlin itself (built-in Kotlin); the Kotlin Android plugin is
// declared here only to pin the Kotlin Gradle plugin version that AGP and the compose/serialization
// compiler plugins use.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.android) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

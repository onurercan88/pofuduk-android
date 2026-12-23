/**
 * LiteRT (Google, Apache 2.0) behind one small Java class. A module of its own, without Kotlin: LiteRT is built with a newer
 * Kotlin than the app's compiler can read, and Java does not look at that. The app never sees LiteRT's classes.
 */
plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "com.pofuduk.voice"
    compileSdk = 36

    defaultConfig {
        minSdk = 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Its lifecycle dependency serves only a class we do not use (ModelProvider).
    implementation(libs.litert) { exclude(group = "androidx.lifecycle") }
}

/*
 * Jeeves on Wear OS: a companion that only talks to the Jeeves phone app (the agent runs there).
 * Ported from AllFather's watch app (MIT, kaishi00 + JusticeFist): licenses/ALLFATHER-LICENSE.txt.
 *
 * The Wearable Data Layer only connects a watch app and a phone app with the SAME applicationId and
 * the SAME signing key, so this module mirrors :app's applicationId, its debug suffix and its release
 * signing (hermes.local.properties). Build and install both from the same machine.
 */
import java.util.Properties

plugins {
    // AGP 9 has built-in Kotlin support: no kotlin-android plugin.
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val localProps = Properties().apply {
    val f = rootProject.file("hermes.local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.jeeves.wear"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.jeeves.app" // must equal :app's applicationId
        minSdk = 30                      // Wear OS 3
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        val storeFile = localProps.getProperty("hermes.signing.storeFile")
        if (!storeFile.isNullOrBlank()) create("release") {
            // :app resolves a relative path against app/, so do the same here.
            this.storeFile = File(storeFile).let { if (it.isAbsolute) it else rootProject.file("app").resolve(storeFile) }
            storePassword = localProps.getProperty("hermes.signing.storePassword")
            keyAlias = localProps.getProperty("hermes.signing.keyAlias")
            keyPassword = localProps.getProperty("hermes.signing.keyPassword")
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug" // pairs with :app's debug build (com.jeeves.app.debug)
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.wear.compose.material)
    implementation(libs.wear.compose.foundation)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.wear.tiles)
    implementation(libs.wear.protolayout)
    implementation(libs.wear.protolayout.material)
    implementation(libs.wear.complications.data.source.ktx)
    implementation(libs.wear.input)
    implementation(libs.guava.android)

    testImplementation(libs.junit)
}

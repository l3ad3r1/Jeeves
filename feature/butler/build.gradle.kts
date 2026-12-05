/*
 * :feature:butler — Sassy Butler as an Android library module.
 *
 * The namespace deliberately matches the standalone app's package
 * (com.sassybutler.alarm) so sources moved across keep their package declarations
 * and their R class does not collide with :app.
 *
 * Butler is now 100% Jetpack Compose (migrated from viewBinding).
 *
 * AGP 9 supplies Kotlin support built-in; do NOT apply org.jetbrains.kotlin.android.
 *
 * The ~120 MB of ONNX TTS models live at src/main/assets/tts/ and are gitignored,
 * mirroring the standalone repo. The build needs them present; see .gitignore.
 *
 * `androidResources { noCompress }` and `packaging { jniLibs { pickFirsts } }` are NOT
 * set here: both are packaging concerns applied when the APK is built, so they live in
 * :app/build.gradle.kts. A library's assets are merged into the app before packaging.
 */

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.sassybutler.alarm"
    compileSdk = 36

    defaultConfig {
        minSdk = 29   // merged floor: highest of Hermes 29 / Jotter 24 / Butler 26
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    // Lint gate: findings that already existed are recorded in lint-baseline.xml, so CI fails only
    // on new errors. Regenerate with `./gradlew <module>:updateLintBaseline` after fixing old ones.
    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
        checkReleaseBuilds = false
    }

    buildFeatures {
        compose = true
    }
}

kotlin {
    compilerOptions {
        // Carried over from Octo Jotter's build: its annotated constructor properties
        // rely on the pre-2.2 default annotation target.
        freeCompilerArgs.add("-Xannotation-default-target=param-property")
    }
}

dependencies {
    // Jeeves-only synchronous settings and optional feature contracts.
    implementation(project(":core:jeeves-settings"))
    implementation(platform(libs.androidx.compose.bom))
    implementation(project(":core:jeeves-theme"))
    
    // --- Jetpack Compose ---
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.activity.compose)

    // --- Hilt (contributes ButlerModule to the host's single object graph) ---
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    // AlarmForegroundService extends LifecycleService.
    implementation(libs.androidx.lifecycle.service)

    implementation(libs.kotlinx.coroutines.android)

    // On-device TTS inference (Kokoro/KittenTTS ONNX models in src/main/assets/tts).
    implementation(libs.onnxruntime.android)

    // WorkManager
    implementation(libs.androidx.work.runtime.ktx)

    // Kotlin Serialization
    implementation(libs.kotlinx.serialization.json)

    // --- Testing ---
    testImplementation(libs.junit)
    testImplementation(libs.mockk)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
}

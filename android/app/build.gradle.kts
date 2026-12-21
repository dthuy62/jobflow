import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room3)
    alias(libs.plugins.detekt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.google.services)
    alias(libs.plugins.roborazzi)
}

// Each machine picks its server in local.properties, e.g. `devApiBaseUrl=http://10.0.2.2:4010` for the contract's mock.
// Without it, dev reaches the local backend from the emulator. Cleartext is allowed only to 10.0.2.2 and localhost, so a
// phone uses `adb reverse tcp:8080 tcp:8080` with `http://localhost:8080`.
val devApiBaseUrl: String =
    providers
        .fileContents(rootProject.layout.projectDirectory.file("local.properties"))
        .asText
        .map { text ->
            Properties().apply { load(text.reader()) }.getProperty("devApiBaseUrl")?.takeIf(String::isNotBlank)
        }.orElse("http://10.0.2.2:8080")
        .get()

android {
    namespace = "me.dthuy.jobflow"
    compileSdk = 37

    defaultConfig {
        applicationId = "me.dthuy.jobflow"
        minSdk = 26
        targetSdk = 37
        versionCode = providers.gradleProperty("versionCode").map(String::toInt).orElse(1).get()
        versionName = "0.1.0"
        testInstrumentationRunner = "me.dthuy.jobflow.HiltTestRunner"
    }

    flavorDimensions += "environment"

    productFlavors {
        create("dev") {
            dimension = "environment"
            applicationIdSuffix = ".dev"
        }
        create("prod") {
            dimension = "environment"
            // No production endpoint yet; .invalid never resolves, so a prod build reaches nothing by accident.
            buildConfigField("String", "API_BASE_URL", "\"https://api.jobflow.invalid\"")
        }
    }

    // Outside productFlavors, which the mobile-app-config plugin rewrites from android-app-config.json.
    productFlavors.getByName("dev") {
        buildConfigField("String", "API_BASE_URL", "\"$devApiBaseUrl\"")
    }

    // Signing values only come from the environment (CI or a developer shell); without them release stays unsigned.
    val keystorePath = providers.environmentVariable("ANDROID_KEYSTORE_FILE").orNull
    signingConfigs {
        // Shared debug key (decoded from debug.keystore.base64) keeps debug installs updatable across machines.
        create("debugConfig") {
            storeFile = file("$rootDir/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (keystorePath != null) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("ANDROID_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("ANDROID_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfigs.findByName("release")?.let { signingConfig = it }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        // Robolectric needs merged resources to render Compose UI tests and screenshots on the JVM.
        unitTests.isIncludeAndroidResources = true
    }
}

// Tests read these files, so editing them must rerun the unit tests instead of reusing an up-to-date result.
tasks.withType<Test>().configureEach {
    inputs.files(
        rootProject.fileTree("docs"),
        rootProject.fileTree(".claude/skills"),
        rootProject.files("README.md", "AGENTS.md"),
    ).withPropertyName("docsInputs").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.files(rootProject.fileTree("../contracts")).withPropertyName("contractInputs")
        .withPathSensitivity(PathSensitivity.RELATIVE)
}

roborazzi {
    // Baselines are committed next to the tests; `recordRoborazziDevDebug` rewrites them, `verifyRoborazziDevDebug` checks.
    outputDir.set(file("src/test/screenshots"))
}

room3 {
    schemaDirectory("$projectDir/schemas")
}

detekt {
    config.setFrom("$rootDir/config/detekt/detekt.yml")
    buildUponDefaultConfig = true
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.kyant.backdrop)
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.material3.adaptive.navigation3)
    implementation(libs.androidx.browser)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.collections.immutable)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.hilt.android)
    implementation(libs.hilt.navigation.compose)
    ksp(libs.hilt.compiler)

    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.auth)
    implementation(libs.firebase.installations)
    implementation(libs.firebase.messaging)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    implementation(libs.androidx.datastore.preferences)

    implementation(libs.androidx.room3.runtime)
    ksp(libs.androidx.room3.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.timber)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.konsist)
    // The JVM build of SQLite, so DAO tests run real SQL without a device.
    testImplementation(libs.androidx.sqlite.bundled.jvm)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.hilt.android.testing)
    kspAndroidTest(libs.hilt.compiler)
}

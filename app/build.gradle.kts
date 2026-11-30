plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.hilt.android)
}

val restoreFaultLab = providers.gradleProperty("restoreFaultLab").orNull == "true"

android {
    namespace = "com.erthi.amanah"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.erthi.amanah"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "1.0.0"

        buildConfigField("boolean", "RESTORE_FAULT_LAB", "false")
        buildConfigField("boolean", "DIRECT_DRIVE_ENABLED", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        vectorDrawables {
            useSupportLibrary = true
        }

    }

    val ciKeystorePath = System.getenv("DEBUG_KEYSTORE_FILE")
    val requireStableDebugSigning = System.getenv("REQUIRE_STABLE_DEBUG_SIGNING") == "true"
    require(!requireStableDebugSigning || !ciKeystorePath.isNullOrBlank()) {
        "Stable debug signing requires DEBUG_KEYSTORE_FILE"
    }
    val ciKeystoreFile = ciKeystorePath?.let { file(it) }

    signingConfigs {
        if (ciKeystoreFile != null) {
            require(ciKeystoreFile.isFile) { "Stable debug keystore is missing" }
            create("ciDebug") {
                storeFile = ciKeystoreFile
                storePassword = requireNotNull(System.getenv("DEBUG_STORE_PASSWORD")?.takeIf { it.isNotBlank() })
                keyAlias = requireNotNull(System.getenv("DEBUG_KEY_ALIAS")?.takeIf { it.isNotBlank() })
                keyPassword = requireNotNull(System.getenv("DEBUG_KEY_PASSWORD")?.takeIf { it.isNotBlank() })
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            buildConfigField("boolean", "RESTORE_FAULT_LAB", restoreFaultLab.toString())
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            if (ciKeystoreFile != null) {
                signingConfig = signingConfigs.getByName("ciDebug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Version 5 is a privately built upgrade fixture, signed by the existing CI Debug signer.
providers.gradleProperty("installedUpgradeFixture").orNull?.let { fixture ->
    require(fixture == "true") { "Unknown installed-upgrade fixture" }
    androidComponents {
        onVariants(selector().withBuildType("debug")) { variant ->
            variant.outputs.forEach { it.versionCode.set(5) }
        }
    }
}

kapt {
    correctErrorTypes = true
    arguments {
        arg("room.schemaLocation", "$projectDir/schemas")
        arg("room.incremental", "true")
    }
}

if (providers.gradleProperty("installedUpgradeTest").orNull == "true") {
    android.sourceSets.getByName("androidTest").java.srcDir("src/androidUpgradeTest/java")
}

if (restoreFaultLab) {
    android.sourceSets.getByName("androidTest").apply {
        java.srcDir("src/androidRestoreLab/java")
        manifest.srcFile("src/androidRestoreLab/AndroidManifest.xml")
    }
}

dependencies {
    constraints {
        implementation(libs.guava) {
            because("Use the patched Android runtime variant for CVE-2026-102554")
        }
    }
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.splashscreen)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)

    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.hilt.work)
    kapt(libs.androidx.hilt.compiler)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    kapt(libs.room.compiler)

    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.biometric)
    implementation(libs.androidx.security.crypto)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.documentfile)
    implementation(libs.coil.compose)
    implementation(libs.coil.svg)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.ui.text.google.fonts)
    implementation(libs.google.signin)

    // CameraX
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.camerax.video)
    // Media3 / ExoPlayer
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.ui)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.room.testing)
    testImplementation(libs.json.test)
    androidTestImplementation(libs.room.testing)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.work.testing)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
}

apply(from = rootProject.file("gradle/dependency-evidence.gradle.kts"))

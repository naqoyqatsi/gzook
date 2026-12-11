plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.gzook.child"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.gzook.child"
        minSdk = 28
        targetSdk = 36
        // `./live deploy childapp` numbers the releases.
        versionCode = providers.gradleProperty("gzook.versionCode").orNull?.toInt() ?: 1
        versionName = "1.0.${versionCode!! - 1}"
    }

    signingConfigs {
        providers.environmentVariable("GZOOK_KEYSTORE").orNull?.let { keystore ->
            create("release") {
                storeFile = file(keystore)
                storePassword = providers.environmentVariable("GZOOK_KEYSTORE_PASSWORD").get()
                keyAlias = "gzook"
                keyPassword = storePassword
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            // Phones are ARM. Debug builds keep the x86 WebRTC libraries for the emulator.
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(17)
}

// The tests check the app against the contract, so a change there runs them again.
tasks.withType<Test>().configureEach {
    val contract = rootProject.file("../contract/api.json")
    inputs.file(contract)
    systemProperty("gzook.contract", contract.path)
}

dependencies {
    implementation(project(":design"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.zxing.core)
    implementation(libs.webrtc)

    testImplementation(libs.junit)
}

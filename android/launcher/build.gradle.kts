plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.gzook.launcher"
    compileSdk = 36

    defaultConfig {
        applicationId = "org.gzook.launcher"
        minSdk = 28
        targetSdk = 36
        // `./live deploy launcherapp` numbers the releases.
        versionCode = providers.gradleProperty("gzook.versionCode").orNull?.toInt() ?: 1
        versionName = "1.0.${versionCode!! - 1}"
    }

    // gzook installs the launcher only if it is signed with gzook's own key.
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
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(project(":design"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.browser)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}

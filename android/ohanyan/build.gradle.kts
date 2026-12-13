plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "org.gzook.ohanyan"
    compileSdk = 36

    defaultConfig {
        minSdk = 28
        targetSdk = 36
        // `./live deploy ohanyanapp` and `ohanyanparentapp` number the releases.
        versionCode = providers.gradleProperty("gzook.versionCode").orNull?.toInt() ?: 1
        versionName = "1.0.${versionCode!! - 1}"

        // Base URL of the school portal API, with its language segment.
        buildConfigField("String", "API_BASE_URL", "\"https://ohanyan.schoolm.store/api/am/\"")
    }

    // Two apps from one code base: the student's, signed in to their own account,
    // and the parent's, with several students. BuildConfig.STUDENT tells them apart.
    flavorDimensions += "audience"
    productFlavors {
        create("student") {
            dimension = "audience"
            applicationId = "org.gzook.ohanyan"
            buildConfigField("boolean", "STUDENT", "true")
        }
        create("parent") {
            dimension = "audience"
            applicationId = "org.gzook.ohanyan.parent"
            buildConfigField("boolean", "STUDENT", "false")
        }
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
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.retrofit)
    implementation(libs.retrofit.serialization)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
}

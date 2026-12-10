plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "dev.honktun.clarity"
    // material3 1.5 (Compose BOM 2026.12.00) needs compileSdk 37.1.
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.honktun.clarity"
        minSdk = 31
        targetSdk = 37
        versionCode = 11
        versionName = "0.3.8"
        // Pure Kotlin app; only drop the other ABIs of androidx's small native helper.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // CI has no release key: sign with the runner's auto-generated debug keystore.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
    }

    // assets/honk_tun.zip (the bundled module, added by CI) is already deflated: store it as-is.
    androidResources {
        noCompress += "zip"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    // 配置订阅的后台定时拉取
    implementation("androidx.work:work-runtime-ktx:2.11.2")
    // ConfigOverride (覆写) unit tests, run on the JVM in CI
    testImplementation("junit:junit:4.13.2")
}

plugins {
    id("com.android.application")
}

android {
    namespace = "com.startupguard"
    compileSdk = 34

    // AGP 8 默认关闭 BuildConfig 生成；GuardLog 需要 LOG_ENABLED。
    buildFeatures {
        buildConfig = true
    }

    signingConfigs {
        create("guard") {
            storeFile = rootProject.file("keystore/startupguard.p12")
            storePassword = "startupguard"
            keyAlias = "startupguard"
            keyPassword = "startupguard"
            storeType = "PKCS12"
        }
    }

    defaultConfig {
        applicationId = "com.startupguard"
        minSdk = 24
        targetSdk = 34
        versionCode = 12
        versionName = "0.8.0-hardening"
        // 默认关闭详细日志；debug 构建在下方覆盖为 true。
        buildConfigField("boolean", "LOG_ENABLED", "false")
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("guard")
            buildConfigField("boolean", "LOG_ENABLED", "true")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("guard")
            buildConfigField("boolean", "LOG_ENABLED", "false")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    compileOnly("de.robv.android.xposed:api:82")
}

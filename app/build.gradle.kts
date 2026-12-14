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
        // libxposed API 102 要求 minSdk 26（legacy API 82 时是 24）。
        minSdk = 26
        targetSdk = 34
        versionCode = 17
        versionName = "1.0.0-sysprobe2"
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

    packaging {
        resources {
            // 必须把 libxposed 入口清单合进 APK，否则框架找不到入口类。
            merges += "META-INF/xposed/*"
        }
    }
}

dependencies {
    // 现代 API（OkHttp 式 Hooker 链）；API_102 下不得再调用 legacy de.robv.android.xposed。
    compileOnly("io.github.libxposed:api:102.0.0")
}

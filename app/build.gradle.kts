plugins {
    id("com.android.application")
}

android {
    namespace = "com.startupguard"
    compileSdk = 34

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
        versionCode = 4
        versionName = "0.4.0-aggressive"
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("guard")
        }
        getByName("release") {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("guard")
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

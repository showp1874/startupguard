plugins {
    id("com.android.application")
}

android {
    namespace = "com.startupguard"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.startupguard"
        minSdk = 24
        targetSdk = 34
        versionCode = 2
        versionName = "0.2.0-aggressive"
    }

    buildTypes {
        getByName("debug") {
            isMinifyEnabled = false
        }
        getByName("release") {
            isMinifyEnabled = false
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

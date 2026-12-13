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
        versionCode = 1
        versionName = "0.1.0-test"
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

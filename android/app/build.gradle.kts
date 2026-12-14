plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val buildNumber = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()

android {
    namespace = "com.anavmarinova.pip"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.anavmarinova.pip"
        minSdk = 30
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
    }

    // Personal app: a fixed key so every new build installs as an update over the last one.
    signingConfigs {
        create("pip") {
            storeFile = file("pip.keystore")
            storePassword = "kasetka123"
            keyAlias = "kasetka"
            keyPassword = "kasetka123"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("pip")
        }
        debug { signingConfig = signingConfigs.getByName("pip") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
}

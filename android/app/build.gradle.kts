plugins {
    id("com.android.application")
}

android {
    namespace = "org.retrolauncher"
    compileSdk = 37

    defaultConfig {
        applicationId = "org.retrolauncher"
        minSdk = 26
        targetSdk = 36
        versionCode = 6
        versionName = "0.2.4"
    }

    // Two editions of the same app with the same id and key, so one installs over the other and keeps the set-up.
    flavorDimensions += "edition"
    productFlavors {
        create("light") {
            dimension = "edition"
            versionNameSuffix = " Light"
        }
        create("full") { dimension = "edition" }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // No Google-only metadata block in the APK: keeps builds reproducible.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}

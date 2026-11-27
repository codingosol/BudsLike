plugins {
    id("com.android.application")
}

android {
    namespace = "app.budslike"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.budslike"
        minSdk = 31
        targetSdk = 36
        versionCode = 4
        versionName = "1.1.0-cookie"
        manifestPlaceholders["appLabel"] = "BudsLike"
    }

    buildTypes {
        debug {
            // Installs next to the release app instead of replacing it.
            applicationIdSuffix = ".dev"
            manifestPlaceholders["appLabel"] = "BudsLike Dev"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the debug key so that updates install over earlier builds, which were
            // signed the same way.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

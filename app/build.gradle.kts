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
        versionCode = 3
        versionName = "1.0.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the debug key on purpose: the Google OAuth client for this app is
            // registered with that key's SHA-1, and a different key would break sign-in.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // Google account authorization (AuthorizationClient) for the YouTube Data API.
    implementation("com.google.android.gms:play-services-auth:22.0.0")
}

plugins {
    id("com.android.application")
}

android {
    namespace = "com.dummytemplate.placeholder"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.dummytemplate.placeholder"
        minSdk = 21
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "dev.glass.widgets"
    compileSdk = 36

    defaultConfig {
        applicationId = "dev.glass.widgets"
        minSdk = 31
        targetSdk = 35
        versionCode = 5
        versionName = "1.4"
    }
    signingConfigs {
        // A fixed key committed with the project so every build installs over the last one.
        create("shared") {
            storeFile = file("../signing/glass.keystore")
            storePassword = "glasswidgets"
            keyAlias = "glass"
            keyPassword = "glasswidgets"
        }
    }
    buildTypes {
        debug { signingConfig = signingConfigs.getByName("shared") }
        release {
            signingConfig = signingConfigs.getByName("shared")
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true   // Robolectric renders the real layouts and fonts
            all {
                it.systemProperty("glass.shots", layout.buildDirectory.dir("shots").get().asFile.path)
                it.maxParallelForks = 2
            }
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16")
}

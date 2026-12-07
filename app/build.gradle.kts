import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}

android {
    namespace = "com.chanukah.light30"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.chanukah.light30"
        minSdk = 26
        targetSdk = 34
        // Bump BOTH of these for every new release you publish.
        versionCode = 9
        versionName = "1.3.3-beta"

        val updateFolder = (project.findProperty("updateFolder") as String?) ?: ""
        buildConfigField("String", "UPDATE_FOLDER", "\"$updateFolder\"")
        val logUrl = (project.findProperty("logUrl") as String?) ?: ""
        buildConfigField("String", "LOG_URL", "\"$logUrl\"")
    }

    signingConfigs {
        create("release") {
            if (keystoreProps.isNotEmpty()) {
                storeFile = rootProject.file(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
}

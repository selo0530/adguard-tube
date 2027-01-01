import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

val signingProps = Properties().apply {
    val candidates = listOf(
        rootProject.file("keystore.properties"),
        file("${System.getProperty("user.home")}/.adguard-tube-signing/keystore.properties")
    )
    candidates.firstOrNull { it.isFile }?.inputStream()?.use { load(it) }
}

val releaseStorePath: String? =
    System.getenv("SIGNING_KEYSTORE_PATH") ?: signingProps.getProperty("storeFile")
val releaseStorePassword: String? =
    System.getenv("SIGNING_STORE_PASSWORD") ?: signingProps.getProperty("storePassword")
val releaseKeyAlias: String? =
    System.getenv("SIGNING_KEY_ALIAS") ?: signingProps.getProperty("keyAlias")
val releaseKeyPassword: String? =
    System.getenv("SIGNING_KEY_PASSWORD") ?: signingProps.getProperty("keyPassword")

val hasReleaseSigning = !releaseStorePath.isNullOrBlank() &&
    file(releaseStorePath).isFile &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

android {
    namespace = "com.adguardtube.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.adguardtube.app"
        minSdk = 24
        targetSdk = 35
        versionCode = 5
        versionName = "1.2.0"

        buildConfigField("String", "GITHUB_REPO", "\"selo0530/adguard-tube\"")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (hasReleaseSigning) {
                signingConfigs.getByName("release")
            } else if (System.getenv("CI") == "true" &&
                gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) }
            ) {
                throw GradleException(
                    "Release signing credentials are required in CI! Configure SIGNING_KEYSTORE_PATH, " +
                        "SIGNING_STORE_PASSWORD, SIGNING_KEY_ALIAS, and SIGNING_KEY_PASSWORD."
                )
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    implementation("androidx.webkit:webkit:1.12.1")

    testImplementation("junit:junit:4.13.2")
}

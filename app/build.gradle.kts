plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The Cast console assigns this public ID. Blank uses Google's web-only receiver.
val castAppId = providers.gradleProperty("cmediaCastAppId").orNull.orEmpty().trim().uppercase()
require(castAppId.isEmpty() || castAppId.matches(Regex("[0-9A-F]{8}"))) {
    "cmediaCastAppId must be an eight-digit hexadecimal Cast application ID"
}

android {
    namespace = "com.cattailsw.mediaplayer"
    buildToolsVersion = "37.0.0"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "com.cattailsw.mediaplayer"
        minSdk = 28
        targetSdk = 37
        manifestPlaceholders["castConnectEnabled"] = castAppId.isNotEmpty() && castAppId != "CC1AD845"
        buildConfigField("String", "CAST_APP_ID", "\"$castAppId\"")
        versionCode = 4
        versionName = "0.2.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

dependencies {
    implementation(libs.androidx.core)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.mediarouter)
    implementation(libs.media3.session)
    implementation(libs.cast.sender)
    implementation(libs.cast.tv)
    implementation(libs.androidx.activity)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.hls)
    implementation(libs.media3.ui)
    implementation(libs.media3.effect)
    implementation(libs.media3.datasource)
    implementation(libs.okhttp)
    implementation(libs.smbj)

    testImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.ext)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.compose.test)
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)
}

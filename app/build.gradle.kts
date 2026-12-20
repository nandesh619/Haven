plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    buildFeatures {
        buildConfig = true
    }
    namespace = "dev.haven.app"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.haven.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 6
        versionName = "0.5.0"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("com.frostwire:jlibtorrent-android:2.1.3.4@aar")
    testImplementation("junit:junit:4.13.2")
}

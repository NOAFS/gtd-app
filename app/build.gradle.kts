plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "gtd.app"
    compileSdk = 37
    defaultConfig {
        // Provisional: the final id comes with the final name, and installs as a different app.
        applicationId = "gtd.app.prototipo"
        minSdk = 29
        targetSdk = 36
        versionCode = 1
        versionName = "prototipo 1"
    }
    buildTypes {
        release { signingConfig = signingConfigs.getByName("debug") }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(libs.activity.compose)
}

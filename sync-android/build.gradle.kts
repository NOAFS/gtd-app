plugins { alias(libs.plugins.android.library) }

// What synchronisation needs from Android: the background, and somewhere safe for the key.
android {
    namespace = "gtd.sync.android"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 29
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":sync"))
    implementation(libs.work)
    implementation(libs.conscrypt.android)
    androidTestImplementation(libs.android.test.runner)
    androidTestImplementation(libs.android.test.junit)
    androidTestImplementation(kotlin("test"))
    androidTestImplementation(libs.okhttp)
}

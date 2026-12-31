plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "gtd.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // Never change it once published: Android would take it for another app.
        applicationId = "io.github.noafs.urdimbre"
        minSdk = 29
        // From 37 on, whoever has the server at home needs ACCESS_LOCAL_NETWORK, or Android 17 cuts the
        // connection as if there were none. It has to be asked for only if the address of the server
        // is a local one. With 36 it comes with INTERNET, and Android says not to ask for it.
        targetSdk = 36
        versionCode = 42
        versionName = "0.3.39"
        // Phones and the computers that imitate them. 32-bit Intel phones no longer exist.
        // With -Pabi=arm64-v8a, an app for one kind only, which takes up a quarter less.
        ndk { abiFilters += providers.gradleProperty("abi").orNull?.split(',') ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
        manifestPlaceholders["linkScheme"] = "urdimbre"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("debug")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // The app for trying things: the same as release, installed beside it. See docs/trial.md.
        create("trial") {
            initWith(getByName("release"))
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
            manifestPlaceholders["linkScheme"] = "urdimbre-debug"
            matchingFallbacks += "release"
        }
    }
    // The libraries bring their few texts in eighty languages. These are the ones of the app, and
    // those of the phones on which it is in Spanish. See AppLanguage.
    androidResources { localeFilters += listOf("en", "es", "ca", "gl", "eu") }
    // A list of dependencies encrypted for Google, which F-Droid does not accept.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    // They come already stripped. Doing it again would give another file where there is an NDK.
    packaging {
        jniLibs { keepDebugSymbols += "**/*.so" }
        // Only for reflection, for debuggers and for certificates that are not used. The licences stay.
        resources { excludes += listOf("**/*.kotlin_builtins", "DebugProbesKt.bin", "org/bouncycastle/x509/*.properties", "META-INF/*.version") }
    }
    // The game that connects in the tests, both without a phone and on a virtual one.
    for (tests in listOf("test", "androidTest")) sourceSets.getByName(tests).java.directories += "src/shared-test/java"
    testOptions { unitTests { isIncludeAndroidResources = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":ui"))
    implementation(project(":sync-android"))
    implementation(project(":nextcloud-tasks"))
    implementation(libs.activity.compose)
    implementation(libs.sqlite.bundled)
    implementation(libs.glance)
    testImplementation(libs.robolectric)
    testImplementation(libs.android.test.junit)
    androidTestImplementation(libs.android.test.runner)
    androidTestImplementation(libs.android.test.junit)
    androidTestImplementation(libs.android.test.compose)
    androidTestImplementation(libs.android.test.espresso)
}

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.android.kmp.library)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.compose)
}

// Screens shared by every platform. The jvm target exists to test them without a phone.
kotlin {
    android {
        namespace = "gtd.ui"
        compileSdk { version = release(37) { minorApiLevel = 2 } }
        minSdk = 29
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
    sourceSets {
        commonMain.dependencies {
            api(project(":data"))
            api(project(":sync"))
            api(libs.compose.foundation)
            api(libs.compose.material3)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.compose.ui.test)
            implementation(libs.sqlite.bundled)
        }
    }
}

// ./gradlew :ui:jvmTest --tests '*AtRandom*' -Pseed=7 -Ptouches=2000
tasks.withType<Test>().configureEach {
    // The screens take most of the time of all the tests. One core is left for the rest.
    maxParallelForks = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 3)
    for (name in listOf("seed", "touches")) providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
}

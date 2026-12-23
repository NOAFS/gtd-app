import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
}

// The database. Whoever opens it brings the SQLite driver of its platform.
kotlin {
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
    sourceSets {
        commonMain.dependencies {
            api(project(":core"))
            api(libs.sqlite)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.sqlite.bundled)
        }
    }
}

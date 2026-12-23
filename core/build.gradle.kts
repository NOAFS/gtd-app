import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// Pure rules, with no Android code, so they can also serve iPhone, web and MCP.
kotlin {
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
    sourceSets {
        commonMain.dependencies {
            api(libs.datetime)
            api(libs.serialization.json)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

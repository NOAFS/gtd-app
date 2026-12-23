import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// Encrypted synchronisation through a WebDAV folder. The protocol is common code; only the age
// format and the network are specific to the JVM, which is what Android uses.
kotlin {
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
    sourceSets {
        commonMain.dependencies { api(project(":core")) }
        jvmMain.dependencies {
            implementation(libs.kage)
            implementation(libs.okhttp)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

tasks.withType<Test>().configureEach {
    // -Plives=5000 for a long run of the random test.
    listOf("lives", "explain").forEach { name -> findProperty(name)?.let { systemProperty(name, it) } }
}

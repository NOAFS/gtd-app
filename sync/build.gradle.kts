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
        jvmTest.dependencies {
            implementation(project(":data"))
            implementation(libs.sqlite.bundled)
        }
    }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "256m" // What Android gives an app, so that memory problems show up here.
    // For a long random test, -Plives=5000. For the others, see RealServerTest.
    listOf("lives", "explain", "webdav", "login").forEach { name -> findProperty(name)?.let { systemProperty(name, it) } }
}

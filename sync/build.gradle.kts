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
            // Its library for HKDF is replaced by the one of Bouncy Castle. See HKDF.kt.
            implementation(project.dependencies.create(libs.kage.get()).apply { (this as ExternalModuleDependency).exclude("at.favre.lib", "hkdf") })
            implementation(libs.bouncycastle)
            implementation(libs.okhttp)
            // Each program brings the one of its system, which has a part that is not Java.
            compileOnly(libs.conscrypt.desktop)
        }
        commonTest.dependencies { implementation(kotlin("test")) }
        jvmTest.dependencies {
            implementation(project(":data"))
            implementation(libs.sqlite.bundled)
            implementation(libs.conscrypt.desktop)
        }
    }
}

tasks.withType<Test>().configureEach {
    maxHeapSize = "256m" // What Android gives an app, so that memory problems show up here.
    // For a long random test, -Plives=5000. For the others, see RealServerTest.
    listOf("lives", "explain", "webdav", "login").forEach { name -> findProperty(name)?.let { systemProperty(name, it) } }
}

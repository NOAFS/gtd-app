import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

// Optional: shows simple tasks in Nextcloud Tasks, through CalDAV and without encryption.
kotlin {
    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
    sourceSets {
        jvmMain.dependencies {
            api(project(":data"))
            api(project(":sync"))
            implementation(libs.okhttp)
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation(libs.sqlite.bundled)
            implementation(libs.conscrypt.desktop)
        }
    }
}

tasks.withType<Test>().configureEach {
    // -Pnextcloud=url,user,password, only for a server made for testing. See RealNextcloudTest.
    findProperty("nextcloud")?.let { systemProperty("nextcloud", it) }
}

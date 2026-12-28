import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}

// For the computer, and to be used once: takes the amounts of the versions until 0.3.24 to what is noted when
// doing something. No app needs it. Delete this module when nobody has data from before. See docs/converter.md.
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java { targetCompatibility = JavaVersion.VERSION_17 }

application {
    mainClass = "gtd.converter.MainKt"
    applicationName = "urdimbre-converter"
    applicationDefaultJvmArgs = listOf("-Xshare:auto", "-XX:TieredStopAtLevel=1", "--enable-native-access=ALL-UNNAMED")
}

dependencies {
    // Only for the certificates of the system.
    implementation(project(":computer"))
    implementation(libs.conscrypt.desktop)
    implementation(libs.serialization.json)
    implementation(libs.sqlite.bundled)
    testImplementation(kotlin("test"))
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

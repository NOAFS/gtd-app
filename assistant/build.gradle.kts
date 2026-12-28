import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

// Optional, for the computer: lets an assistant read the synchronised data and suggest changes.
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java { targetCompatibility = JavaVersion.VERSION_17 }

application {
    mainClass = "gtd.assistant.MainKt"
    applicationName = "urdimbre-assistant"
    applicationDefaultJvmArgs = listOf("-Xshare:auto", "-XX:TieredStopAtLevel=1", "--enable-native-access=ALL-UNNAMED")
}

dependencies {
    implementation(project(":computer"))
    implementation(libs.conscrypt.desktop)
    implementation(libs.serialization.json)
    testImplementation(kotlin("test"))
    // What the versions before the encryption used, to make data like theirs.
    testImplementation(libs.sqlite.bundled)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // Leaves an example connected in this folder, for tools/assistant-test.sh.
    findProperty("example")?.let { systemProperty("example", it) }
}

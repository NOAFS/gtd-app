import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.compose)
    application
}

// The app in a window, for Windows and Linux: the same rules, screens and synchronisation.
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    implementation(project(":ui"))
    implementation(project(":nextcloud-tasks"))
    implementation(libs.sqlite.encrypted)
    implementation(libs.bouncycastle)
    implementation(libs.jna.platform)
    implementation(libs.conscrypt.desktop)
    testImplementation(kotlin("test"))
    // What the versions before the encryption used, to make data like theirs.
    testImplementation(libs.sqlite.bundled)
}

application {
    mainClass = "gtd.desktop.MainKt"
    applicationName = "gtd"
}

val appVersion = Regex("versionName = \"(.+)\"").find(rootProject.file("app/build.gradle.kts").readText())!!.groupValues[1]
tasks.processResources {
    inputs.property("version", appVersion)
    from(rootProject.file("app/src/main/assets/licenses")) { into("licenses") }
    filesMatching("version.txt") { expand("version" to appVersion) }
    from("icon/icon.png")
}

// The jars of each system, so that both programs can be put together on one computer. Compose brings
// the drawing library of every system at once, and only one is needed. See tools/desktop-package.sh.
for ((name, skiko) in listOf("Linux" to libs.skiko.linux, "Windows" to libs.skiko.windows)) {
    val native = configurations.detachedConfiguration(dependencies.create(skiko.get())).apply { isTransitive = false }
    val common = configurations.runtimeClasspath.get().incoming.artifacts
    val version = skiko.get().version
    // SQLite brings the library of every system inside. The others are not needed.
    val ownFolder = "org/sqlite/native/$name/x86_64/"
    val sqlite = tasks.register<Jar>("sqlite$name") {
        val whole = provider { common.artifacts.single { it.file.name.startsWith("sqlite-jdbc-") }.file }
        inputs.files(common.artifactFiles)
        archiveBaseName = "sqlite-jdbc-${name.lowercase()}"
        isPreserveFileTimestamps = false
        isReproducibleFileOrder = true
        from(zipTree(whole)) { exclude { !it.isDirectory && it.path.startsWith("org/sqlite/native/") && !it.path.startsWith(ownFolder) } }
        includeEmptyDirs = false
    }
    tasks.register<Sync>("jars$name") {
        from(tasks.jar, native, sqlite)
        // Two libraries can have files with the same name, so each one takes its number.
        val wanted = provider { common.artifacts.filter { "skiko-awt-runtime" !in it.file.name && !it.file.name.startsWith("sqlite-jdbc-") }.map { it.file } }
        inputs.files(common.artifactFiles)
        wanted.get().forEachIndexed { i, file -> from(file) { rename { "%02d-%s".format(i, it) } } }
        into(layout.buildDirectory.dir("jars-${name.lowercase()}"))
        doLast { check(common.artifacts.any { "skiko-awt-$version.jar" == it.file.name }) { "Compose asks for another version of Skiko" } }
    }
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    // -Pnextcloud=url,user,password, only for a server made for testing. See SharedWithPhoneTest.
    findProperty("nextcloud")?.let { systemProperty("nextcloud", it) }
}

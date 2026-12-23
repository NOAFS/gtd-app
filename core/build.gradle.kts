plugins { kotlin("multiplatform") version "2.5.0" }

// Pure rules, with no Android code, so they can also serve iPhone, web and MCP.
kotlin {
    jvmToolchain(21)
    jvm()
    sourceSets {
        commonMain.dependencies { api("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0") }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

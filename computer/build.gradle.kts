import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins { alias(libs.plugins.kotlin.jvm) }

// What the program for the computer and the assistant share: where they keep things, encrypted, and the key.
kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
java { targetCompatibility = JavaVersion.VERSION_17 }

dependencies {
    api(project(":data"))
    api(project(":sync"))
    implementation(libs.serialization.json)
    implementation(libs.sqlite.encrypted)
    implementation(libs.bouncycastle)
    implementation(libs.jna.platform)
}

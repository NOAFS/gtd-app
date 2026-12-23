pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        google { mavenContent { includeGroupAndSubgroups("androidx"); includeGroupAndSubgroups("com.android") } }
    }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google { mavenContent { includeGroupAndSubgroups("androidx"); includeGroupAndSubgroups("com.android") } }
    }
}
rootProject.name = "gtd-app"
include(":core")

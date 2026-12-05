rootProject.name = "voimakiikari-server"

// The dataset registry lives outside server/ so the Android app can include it too.
include(":registry")
project(":registry").projectDir = file("../shared/registry")

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

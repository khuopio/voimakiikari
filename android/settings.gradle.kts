pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "voimakiikari-android"

include(":app")

// The dataset registry shared with the cache server.
include(":registry")
project(":registry").projectDir = file("../shared/registry")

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
rootProject.name = "Ghost-Music"
include(":app")
include(":core:audio")
include(":core:camera")
include(":core:handtracking")
include(":core:settings")
include(":instruments:piano")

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

rootProject.name = "PromoManagementSystem"

include(
    ":app",
    ":core-parser",
    ":core-ai",
    ":core-storage",
    ":core-bg",
    ":ad-api",
    ":ad-noop",
    ":ad-tapsell-plus",
    ":ad-adivery",
    ":ad-ir-waterfall",
    ":ad-admob"
)

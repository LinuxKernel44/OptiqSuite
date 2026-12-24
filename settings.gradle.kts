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

rootProject.name = "OptiqSuite"

include(":backdrop", ":shared:ui", ":shared:common", ":shared:ai", ":shared:update", ":OptiqCamera", ":OptiqEditor")
project(":backdrop").projectDir = file("third_party/AndroidLiquidGlass/backdrop")

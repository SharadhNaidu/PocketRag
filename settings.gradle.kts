pluginManagement {
    val objectboxRepoUrl = providers.gradleProperty("objectboxRepoUrl").orNull
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
        if (!objectboxRepoUrl.isNullOrBlank()) {
            maven { url = uri(objectboxRepoUrl) }
        }
    }
    resolutionStrategy {
        eachPlugin {
            if (requested.id.id == "io.objectbox") {
                useModule("io.objectbox:objectbox-gradle-plugin:${requested.version}")
            }
        }
    }
}
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.10.0"
}

dependencyResolutionManagement {
    val objectboxRepoUrl = providers.gradleProperty("objectboxRepoUrl").orNull
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        if (!objectboxRepoUrl.isNullOrBlank()) {
            maven { url = uri(objectboxRepoUrl) }
        }
    }
}

rootProject.name = "PocketRAG"

include(":app")
include(":core:ai")

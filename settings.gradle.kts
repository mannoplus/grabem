pluginManagement {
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
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "Grabem"

include(":app")
include(":core:common")
include(":core:domain")
include(":core:designsystem")
include(":core:data")
include(":core:extractor")
include(":core:media")
include(":feature:grab")
include(":feature:browser")
include(":feature:queue")
include(":feature:vault")
include(":feature:settings")

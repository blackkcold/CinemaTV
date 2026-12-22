pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "CinemaTV"
include(":app", ":backdrop", ":ui-core", ":ui-tv", ":ui-mobile", ":ui-render-backdrop")

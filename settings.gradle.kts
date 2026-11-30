pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "NiceScriptPlayer"
include(":app")


includeBuild("vendor/piper-kotlin") {
    dependencySubstitution {
        substitute(module("dev.ihorshevchuk.piper:piper-engine")).using(project(":piper-engine"))
        substitute(module("dev.ihorshevchuk.piper:piper-utils")).using(project(":piper-utils"))
        substitute(module("dev.ihorshevchuk.piper:piper-player")).using(project(":piper-player"))
    }
}

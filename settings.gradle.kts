pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("third_party/maven"); content { includeGroup("io.github.yinvoke") } }
        google(); mavenCentral()
        maven("https://jitpack.io") { content { includeGroup("com.github.pedroSG94.RootEncoder") } }
    }
}
rootProject.name = "PeerIcheFree"
include(":translation-core", ":app", ":diagnostics")
if (providers.gradleProperty("foxletSource").orNull == "true") include(":foxlet-source")

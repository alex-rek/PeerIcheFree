pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        maven { url = uri("third_party/maven"); content { includeGroup("io.github.yinvoke") } }
        google(); mavenCentral()
    }
}
rootProject.name = "PeerIcheFree"
include(":translation-core", ":app")
if (providers.gradleProperty("foxletSource").orNull == "true") include(":foxlet-source")

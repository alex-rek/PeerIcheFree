// Upgrade AGP built-in Kotlin to read the pinned Foxlet 2.4 metadata.
buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") }
}
plugins {
    id("com.android.application") version "9.5.1" apply false
    id("com.android.library") version "9.5.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.15" apply false
}

val verifyRuntime by tasks.registering(Exec::class) {
    val args = mutableListOf(providers.gradleProperty("python").orElse("python").get(), rootProject.file("tools/verify_runtime.py").absolutePath)
    if (providers.gradleProperty("foxletSource").orNull == "true") args += "--source"
    commandLine(args)
}
subprojects { tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(rootProject.tasks.named("verifyRuntime")) } }

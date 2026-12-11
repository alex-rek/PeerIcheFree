plugins { id("com.android.library") }
val upstream = rootProject.file("third_party/foxlet")
android {
    namespace = "io.github.yinvoker.foxlet"
    compileSdk = 36
    ndkVersion = "29.0.13113456"
    defaultConfig {
        minSdk = 28
        consumerProguardFiles(upstream.resolve("foxlet/consumer-rules.pro"))
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake {
            arguments += listOf("-DCOMPILE_TESTS=OFF", "-DANDROID_STL=c++_shared", "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON", "-DBUILD_ARCH=armv8-a", "-DCMAKE_BUILD_TYPE=Release")
            targets += "foxlet"
        } }
    }
    sourceSets.getByName("main") {
        java.srcDir(upstream.resolve("foxlet/src/main/kotlin"))
        resources.srcDir(upstream.resolve("foxlet/src/main/resources"))
        resources.srcDir(layout.buildDirectory.dir("generated/notices"))
    }
    externalNativeBuild { cmake { path = upstream.resolve("CMakeLists.txt"); version = "3.31.6" } }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
val notices by tasks.registering(Exec::class) {
    environment("PYTHONUTF8", "1")
    workingDir(upstream)
    commandLine(providers.gradleProperty("python").orElse("python").get(), upstream.resolve("tools/distribution/package_notices.py"),
        "--resources", layout.buildDirectory.dir("generated/notices").get().asFile)
}
tasks.named("preBuild") { dependsOn(notices) }
dependencies { implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2") }

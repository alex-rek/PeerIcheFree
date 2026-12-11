plugins { id("com.android.application") }
android {
    namespace = "com.arcticfoxapps.peerichefree"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.arcticfoxapps.peerichefree"
        minSdk = 28; targetSdk = 36; versionCode = 2; versionName = "0.1.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildFeatures { buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildTypes { release { isMinifyEnabled = false } }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":translation-core"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
}

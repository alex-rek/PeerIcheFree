plugins { id("com.android.library") }
android {
    namespace = "com.arcticfoxapps.peerichefree.translation"
    compileSdk = 36
    defaultConfig { minSdk = 28; consumerProguardFiles("consumer-rules.pro") }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    if (providers.gradleProperty("foxletSource").orNull == "true") implementation(project(":foxlet-source"))
    else implementation("io.github.yinvoke:foxlet-translate:0.5.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
}

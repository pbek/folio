plugins {
    id("com.android.application") version "9.5.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
}

val narratorDir = layout.buildDirectory.dir("narrator")
val folioVersionCode = providers.gradleProperty("folioVersionCode").map(String::toInt).orElse(1)
val folioVersionName = providers.gradleProperty("folioVersionName").orElse("0.1")
val folioScreenshots = providers.gradleProperty("folioScreenshots").map(String::toBoolean).orElse(false)
val fetchNarrator = tasks.register<Exec>("fetchNarrator") {
    val script = rootProject.layout.projectDirectory.file("scripts/fetch-narrator")
    inputs.file(script)
    outputs.dir(narratorDir)
    commandLine("bash", script.asFile, narratorDir.get().asFile)
}

android {
    namespace = "app.folio.reader"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "app.folio.reader"
        minSdk = 28
        targetSdk = 36
        versionCode = folioVersionCode.get()
        versionName = folioVersionName.get()
        manifestPlaceholders["appLabel"] = "Folio"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk.abiFilters += listOf("arm64-v8a", "x86_64")
    }
    buildTypes {
        debug {
            if (folioScreenshots.get()) {
                applicationIdSuffix = ".screenshots"
            } else {
                applicationIdSuffix = ".dev"
                manifestPlaceholders["appLabel"] = "Folio Dev"
            }
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].assets.directories.add(narratorDir.get().dir("assets").asFile.path)
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

kotlin { jvmToolchain(17) }
tasks.named("preBuild") { dependsOn(fetchNarrator) }

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.readium.kotlin-toolkit:readium-streamer:3.2.0")
    implementation("org.jsoup:jsoup:1.19.1")
    implementation(files(narratorDir.map { it.file("sherpa-onnx-1.13.8.aar") }).builtBy(fetchNarrator))
    if (folioScreenshots.get()) {
        // AndroidX Test's bitmap capture needs 1.2.0; AGP aligns it with the app runtime.
        debugRuntimeOnly("androidx.concurrent:concurrent-futures-ktx:1.2.0")
    }
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestUtil("androidx.test.services:test-services:1.6.0@apk")
}

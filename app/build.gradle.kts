plugins {
    id("com.android.application") version "9.5.3"
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
}

val narratorDir = layout.buildDirectory.dir("narrator")
val folioVersionCode = providers.gradleProperty("folioVersionCode").map(String::toInt).orElse(1)
val folioVersionName = providers.gradleProperty("folioVersionName").orElse("0.1")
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
        ndk.abiFilters += listOf("arm64-v8a", "x86_64")
    }
    buildTypes {
        debug { applicationIdSuffix = ".dev" }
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
    implementation("org.readium.kotlin-toolkit:readium-streamer:3.2.0")
    implementation("org.jsoup:jsoup:1.19.1")
    implementation(files(narratorDir.map { it.file("sherpa-onnx-1.13.8.aar") }).builtBy(fetchNarrator))
    testImplementation("junit:junit:4.13.2")
}

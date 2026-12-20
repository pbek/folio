import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0"
}

val narratorDir = layout.buildDirectory.dir("narrator")
val versionProperties = Properties().apply {
    rootProject.file("version.properties").inputStream().use(::load)
}
val releaseVersionCode = requireNotNull(versionProperties.getProperty("VERSION_CODE")).toInt()
val releaseVersionName = requireNotNull(versionProperties.getProperty("VERSION_NAME"))
val folioVersionCode = providers.gradleProperty("folioVersionCode").map(String::toInt)
    .orElse(releaseVersionCode)
val folioVersionName = providers.gradleProperty("folioVersionName").orElse(releaseVersionName)
val releaseKeystorePath = providers.environmentVariable("FOLIO_KEYSTORE_PATH").orNull
val folioScreenshots = providers.gradleProperty("folioScreenshots").map(String::toBoolean).orElse(false)
val fetchNarrator = tasks.register<Exec>("fetchNarrator") {
    val projectDir = rootProject.layout.projectDirectory
    val script = projectDir.file("scripts/fetch-narrator")
    inputs.files(
        script,
        projectDir.file("LICENSE"),
        projectDir.file("NOTICE"),
        projectDir.file("third-party/sherpa-onnx/LICENSE"),
    )
    outputs.dir(narratorDir)
    commandLine("bash", script.asFile, narratorDir.get().asFile)
}

android {
    namespace = "app.folio.reader"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = providers.gradleProperty("folioNdkVersion").get()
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
    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                val password = providers.environmentVariable("FOLIO_KEY_PASSWORD").get()
                storeFile = file(releaseKeystorePath)
                storeType = "PKCS12"
                storePassword = password
                keyAlias = "folio-continuous"
                keyPassword = password
            }
        }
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
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures { compose = true }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    sourceSets["main"].assets.directories.add(narratorDir.get().dir("assets").asFile.path)
    packaging.resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
}

kotlin { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }
tasks.named("preBuild") { dependsOn(fetchNarrator) }

dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.fragment:fragment-ktx:1.8.9")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.media3:media3-exoplayer:1.10.0")
    implementation("androidx.media3:media3-session:1.10.0")
    implementation("androidx.work:work-runtime:2.12.0")
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("org.readium.kotlin-toolkit:readium-streamer:3.2.0")
    implementation("org.readium.kotlin-toolkit:readium-navigator:3.2.0")
    implementation("org.jsoup:jsoup:1.19.1")
    implementation(project(":sherpa"))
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

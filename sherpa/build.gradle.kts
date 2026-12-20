import javax.inject.Inject
import org.gradle.process.ExecOperations
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.library")
}

val sherpaSource = rootProject.layout.projectDirectory.dir("third-party/sherpa-onnx")
val onnxRuntime = configurations.create("onnxRuntime") {
    isCanBeConsumed = false
    isTransitive = false
}

android {
    namespace = "com.k2fsa.sherpa.onnx"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = providers.gradleProperty("folioNdkVersion").get()
    defaultConfig {
        minSdk = 28
        consumerProguardFiles("consumer-rules.pro")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin { compilerOptions.jvmTarget.set(JvmTarget.JVM_17) }

dependencies {
    onnxRuntime("com.microsoft.onnxruntime:onnxruntime-android:1.28.0@aar")
}

val ndk = androidComponents.sdkComponents.ndkDirectory
val cacheSherpa = providers.gradleProperty("folioCacheSherpa").map(String::toBoolean).orElse(false)
val buildSherpa = tasks.register<BuildSherpa>("buildSherpa") {
    script.set(rootProject.layout.projectDirectory.file("scripts/build-sherpa"))
    sourceDirectory.set(sherpaSource)
    sources.from(fileTree(sherpaSource) { include("CMakeLists.txt", "cmake/**", "sherpa-onnx/**") })
    ndkDirectory.set(ndk)
    ndkProperties.set(ndk.map { it.file("source.properties") })
    runtimeAar.set(layout.file(onnxRuntime.elements.map { it.single().asFile }))
    kotlinDirectory.set(layout.buildDirectory.dir("sherpa/kotlin"))
    jniDirectory.set(layout.buildDirectory.dir("sherpa/jniLibs"))
    // The release shell pins the native toolchain through these inputs.
    inputs.files(rootProject.files("devenv.nix", "devenv.yaml", "devenv.lock"))
        .withPathSensitivity(PathSensitivity.RELATIVE)
    if (cacheSherpa.get()) {
        outputs.cacheIf { true }
    }
}

androidComponents.onVariants { variant ->
    variant.sources.kotlin?.addGeneratedSourceDirectory(buildSherpa, BuildSherpa::kotlinDirectory)
    variant.sources.jniLibs?.addGeneratedSourceDirectory(buildSherpa, BuildSherpa::jniDirectory)
}

abstract class BuildSherpa @Inject constructor(private val execOperations: ExecOperations) : DefaultTask() {
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val script: RegularFileProperty
    @get:Internal abstract val sourceDirectory: DirectoryProperty
    @get:InputFiles @get:PathSensitive(PathSensitivity.RELATIVE) abstract val sources: ConfigurableFileCollection
    @get:Internal abstract val ndkDirectory: DirectoryProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val ndkProperties: RegularFileProperty
    @get:InputFile @get:PathSensitive(PathSensitivity.NONE) abstract val runtimeAar: RegularFileProperty
    @get:OutputDirectory abstract val kotlinDirectory: DirectoryProperty
    @get:OutputDirectory abstract val jniDirectory: DirectoryProperty

    @TaskAction
    fun build() {
        execOperations.exec {
            commandLine(
                "bash", script.get().asFile, sourceDirectory.get().asFile,
                kotlinDirectory.get().asFile, jniDirectory.get().asFile, ndkDirectory.get().asFile,
                runtimeAar.get().asFile,
            )
        }
    }
}

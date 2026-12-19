import java.util.Properties
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}

/** Jacob makes this file and the keystore himself. Both stay out of Git. */
val signing = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use(::load) }
}

// The kinds of processors that can run the app. Phones have arm64-v8a, the emulator
// of a PC has x86_64. To try a release on the emulator: gradlew assembleRelease -Pabis=x86_64
val releaseAbis: List<String> = providers.gradleProperty("abis").getOrElse("arm64-v8a").split(",")
val debugAbis = listOf("arm64-v8a", "x86_64")

android {
    namespace = "dev.wifivc.app"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    ndkVersion = "28.0.12433566"

    defaultConfig {
        applicationId = "dev.wifivc.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    androidResources {
        localeFilters += listOf("en", "ko")
    }

    signingConfigs {
        signing?.let {
            create("release") {
                storeFile = rootProject.file(it.getProperty("storeFile"))
                storePassword = it.getProperty("storePassword")
                keyAlias = it.getProperty("keyAlias")
                keyPassword = it.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            ndk { abiFilters += debugAbis }
        }
        release {
            // Other phones refuse to install it, which is better than a crash at the start.
            ndk { abiFilters += releaseAbis }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.systemProperty("robolectric.graphicsMode", "NATIVE") }
    }

    lint {
        warningsAsErrors = true
        // Newer versions need SDK 37. See gradle/libs.versions.toml.
        disable += listOf("GradleDependency", "AndroidGradlePluginVersion", "NewerVersionAvailable", "OldTargetApi")
        // The app is one APK file with both languages inside, never a bundle.
        disable += "AppBundleLocaleChanges"
        // Nobody rides with a laptop.
        disable += "ChromeOsAbiSupport"
        error += listOf("HardcodedText", "MissingTranslation", "ExtraTranslation")
    }
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core)
    implementation(libs.androidx.datastore)
    implementation(libs.androidx.hilt.viewmodel)
    implementation(libs.androidx.lifecycle.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.tooling.preview)
    implementation(libs.coroutines.android)
    implementation(libs.hilt.android)
    implementation(libs.serialization.json)
    implementation(libs.zxing)
    implementation(libs.jna) { artifact { type = "aar" } }
    ksp(libs.hilt.compiler)

    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.test.manifest)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.androidx.test.junit)
    testImplementation(libs.compose.test.junit4)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
}

// The voice engine: the web page goes into the Rust library, the library goes
// into the app, and the Kotlin side is generated from the library.

val repository: Directory = rootProject.layout.projectDirectory.dir("..")
val cargoHome: String = System.getenv("CARGO_HOME") ?: "${System.getProperty("user.home")}/.cargo"

abstract class BuildPage @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Internal
    abstract val folder: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        val npm = if (System.getProperty("os.name").startsWith("Windows")) "npm.cmd" else "npm"
        val modules = folder.dir("node_modules").get().asFile
        if (!modules.exists()) npm(npm, "ci")
        npm(npm, "run", "build")
    }

    private fun npm(vararg command: String) {
        exec.exec {
            workingDir = folder.get().asFile
            commandLine(*command)
        }
    }
}

abstract class BuildEngine @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val sources: ConfigurableFileCollection

    @get:Input
    abstract val abis: ListProperty<String>

    @get:Input
    abstract val minSdk: Property<Int>

    @get:Internal
    abstract val folder: DirectoryProperty

    @get:Internal
    abstract val sdk: DirectoryProperty

    @get:Internal
    abstract val ndk: DirectoryProperty

    @get:Internal
    abstract val cargo: Property<String>

    @get:OutputDirectory
    abstract val libraries: DirectoryProperty

    @TaskAction
    fun run() {
        val tools = sdk.dir("cmake/3.31.6/bin").get().asFile.path
        val targets = abis.get().flatMap { listOf("-t", it) }
        val platform = listOf("--platform", minSdk.get().toString(), "-o", libraries.get().asFile.path)
        exec.exec {
            workingDir = folder.get().asFile
            environment("ANDROID_NDK_HOME", ndk.get().asFile.path)
            environment("CMAKE_GENERATOR", "Ninja")
            environment("PATH", tools + File.pathSeparator + System.getenv("PATH"))
            commandLine(listOf(cargo.get(), "ndk") + targets + platform + listOf("build", "-p", "wifivc-core", "--lib", "--release"))
        }
    }
}

abstract class GenerateBindings @Inject constructor(private val exec: ExecOperations) : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val libraries: DirectoryProperty

    @get:Internal
    abstract val folder: DirectoryProperty

    @get:Internal
    abstract val cargo: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun run() {
        output.get().asFile.deleteRecursively()
        exec.exec {
            workingDir = folder.get().asFile
            commandLine(
                cargo.get(), "run", "-q", "-p", "wifivc-bindgen", "--",
                "generate", "--language", "kotlin", "--no-format", "--out-dir", output.get().asFile.path,
                libraries.get().asFileTree.matching { include("*/libwifivc.so") }.first().path,
            )
        }
    }
}

val buildPage by tasks.registering(BuildPage::class) {
    val web = repository.dir("web")
    folder = web
    sources.from(web.dir("src"), web.dir("public"), web.file("index.html"), web.file("package-lock.json"), web.file("vite.config.ts"))
    output = web.dir("dist")
}

androidComponents {
    onVariants { variant ->
        val name = variant.name.replaceFirstChar(Char::uppercase)
        val build = tasks.register<BuildEngine>("buildEngine$name") {
            dependsOn(buildPage)
            folder = repository.dir("engine")
            sources.from(
                repository.dir("engine").asFileTree.matching { exclude("target/**", "**/tests/**", "**/examples/**") },
                buildPage.map { it.output },
            )
            abis = if (variant.buildType == "release") releaseAbis else debugAbis
            minSdk = variant.minSdk.apiLevel
            sdk = sdkComponents.sdkDirectory
            ndk = sdkComponents.ndkDirectory
            cargo = "$cargoHome/bin/cargo"
        }
        val generate = tasks.register<GenerateBindings>("generateBindings$name") {
            libraries = build.flatMap { it.libraries }
            folder = repository.dir("engine")
            cargo = "$cargoHome/bin/cargo"
        }
        variant.sources.jniLibs?.addGeneratedSourceDirectory(build, BuildEngine::libraries)
        variant.sources.kotlin?.addGeneratedSourceDirectory(generate, GenerateBindings::output)
    }
}

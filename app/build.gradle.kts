import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "xtr.keymapper"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "xtr.keymapper"
        minSdk = 25
        targetSdk = 34
        versionCode = 28
        versionName = "3.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        androidResources {
            ignoreAssetsPattern = ""
        }
    }

    signingConfigs {
        create("release") {
            keyAlias = keystoreProperties["keyAlias"] as String
            keyPassword = keystoreProperties["keyPassword"] as String
            storeFile = file(keystoreProperties["storeFile"] as String)
            storePassword = keystoreProperties["storePassword"] as String
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
        getByName("debug") {
            applicationIdSuffix = ".debug"
            externalNativeBuild.ndkBuild.arguments += "XTMAPPER_WAYLAND_CAPTURE_DIAGNOSTICS=1"
            resValue("string", "app_name", "XtMapper(Debug)")
        }
    }

    externalNativeBuild {
        ndkBuild {
            path = file("Android.mk")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
        isCoreLibraryDesugaringEnabled = true
    }

    buildFeatures {
        viewBinding = true
        aidl = true
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        screenshotTests.create("screenshotTest") {
            engineVersion = "0.0.1-alpha16"
            targetVariants.add("debug")
            dependencies {
                implementation(libs.androidx.compose.ui.tooling)
                implementation("com.android.tools.screenshot:screenshot-validation-api:0.0.1-alpha16")
            }
        }
    }

    packaging {
        jniLibs.useLegacyPackaging = true
    }

    ndkVersion = "30.0.16248370"

    dependenciesInfo {
        // Disables dependency metadata when building APKs.
        includeInApk = false
        // Disables dependency metadata when building Android App Bundles.
        includeInBundle = false
    }
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.material3.window.size.class1)
    implementation(libs.constraintlayout)
    implementation(libs.coordinatorlayout)
    implementation(libs.material)
    implementation(libs.androidx.webkit)
    implementation(libs.libsu.core)
    implementation(libs.service)
    implementation(libs.api)
    implementation(libs.shizuku.provider)
    implementation(libs.hiddenapibypass)

    implementation(platform(libs.androidx.compose.bom))

    // Optional - Integration with activities
    implementation(libs.androidx.activity.compose)

    // Material Design 3
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material.icons.extended.android)

    // Navigation 3 & Serialization
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.serialization.json)

    // Android Studio Preview support
    implementation(libs.androidx.compose.ui.tooling.preview)
    debugImplementation(libs.androidx.compose.ui.tooling)

    compileOnly(project(path = ":app:hidden-api"))
    implementation(project(path = ":compound-desktop"))
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.junit)
    androidTestImplementation(libs.androidx.test.runner)
}


abstract class GenerateInputLabels : Exec() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val scriptFile: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputHeader: RegularFileProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val inputEventCodesHeader: RegularFileProperty

    @get:Internal
    abstract val pythonExecutable: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    override fun exec() {
        commandLine(
            pythonExecutable.get().asFile,
            scriptFile.get().asFile,
            inputHeader.get().asFile,
            inputEventCodesHeader.get().asFile,
            "--kotlin",
            outputDirectory.get().asFile,
        )
        super.exec()
    }
}

val inputNdk = androidComponents.sdkComponents.ndkDirectory
val inputToolchain = inputNdk.map { ndk ->
    File(ndk.asFile, "toolchains/llvm/prebuilt").listFiles()
        ?.find { it.isDirectory }
        ?: throw GradleException("NDK prebuilt toolchain not found in " + ndk.asFile)
}

val generatedInput = layout.buildDirectory.dir("generated/source/inputLabels")

val generateInputLabels = tasks.register<GenerateInputLabels>("generateInputLabels") {
    description = "Generate input header labels"
    scriptFile.set(layout.projectDirectory.file("src/main/cpp/generate-input.h-labels.py"))
    inputHeader.set(layout.file(inputToolchain.map { File(it, "sysroot/usr/include/linux/input.h") }))
    inputEventCodesHeader.set(layout.file(inputToolchain.map { File(it, "sysroot/usr/include/linux/input-event-codes.h") }))
    pythonExecutable.set(layout.file(inputToolchain.map { toolchain ->
        File(toolchain, "python3/bin/python3").takeIf { it.exists() }
            ?: File(toolchain, "python3/python.exe")
    }))
    outputDirectory.set(generatedInput)
}

androidComponents.onVariants { variant ->
    variant.sources.kotlin!!.addGeneratedSourceDirectory(
        generateInputLabels,
        GenerateInputLabels::outputDirectory,
    )
}
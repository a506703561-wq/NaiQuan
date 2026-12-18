plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.naiquan"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.naiquan.github"
        minSdk = 35
        targetSdk = 35
        versionCode = 39
        versionName = "1.8.2"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    androidResources { noCompress += listOf("glb","wav","ogg") }
    buildFeatures {
        compose = true
    }
}

dependencies {
    implementation(files("libs/openxr_loader_for_android-1.1.65.aar"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose-android:2.10.0")
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    debugImplementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    // Offline builds can use the two identical testing libraries in the Gradle 8.13 distribution.
    val junitHome = gradle.gradleHomeDir?.resolve("lib")
    val bundled = listOf("junit-4.13.2.jar", "hamcrest-core-1.3.jar").mapNotNull { junitHome?.resolve(it) }
    if (gradle.startParameter.isOffline && bundled.size == 2 && bundled.all { it.isFile }) {
        testImplementation(files(bundled))
    } else {
        testImplementation(libs.junit)
    }
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

// Shipping the arm64 binary keeps offline APK builds available without installing
// an NDK. Source edits on a Windows development machine rebuild it before packaging.
val mirrorNative = tasks.register<Exec>("assembleMirrorNative") {
    val script = rootProject.file("tools/build_mirror_xr.ps1")
    val output = file("src/main/jniLibs/arm64-v8a/libnaimirror.so")
    inputs.files(fileTree("src/main/cpp"), script, file("libs/openxr_loader_for_android-1.1.65.aar"))
    outputs.file(output)
    onlyIf { System.getProperty("os.name").startsWith("Windows") || !output.isFile }
    workingDir(rootProject.projectDir)
    commandLine("powershell.exe", "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "RemoteSigned", "-File", script)
}
tasks.named("preBuild") { dependsOn(mirrorNative) }

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}


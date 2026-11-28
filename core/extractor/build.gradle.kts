import java.io.File

plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.chaquopy)
}

fun resolvePython313(): String {
    val prop = providers.gradleProperty("grabem.buildPython").orNull
    if (!prop.isNullOrBlank() && File(prop).canExecute()) return prop

    val home = System.getProperty("user.home")
    val uvDir = File("$home/.local/share/uv/python")
    if (uvDir.isDirectory) {
        val candidate = uvDir.listFiles()
            ?.filter { it.isDirectory && it.name.startsWith("cpython-3.13") }
            ?.sortedByDescending { it.name }
            ?.map { File(it, "bin/python3.13") }
            ?.firstOrNull { it.canExecute() }
        if (candidate != null) return candidate.absolutePath
    }
    return "python3.13"
}

android {
    namespace = "com.grabem.core.extractor"
    compileSdk = 35
    ndkVersion = "27.1.12297006"

    defaultConfig {
        minSdk = 24
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

chaquopy {
    defaultConfig {
        version = "3.13"
        buildPython(resolvePython313())
        pip {
            install("yt-dlp")
            install("gallery-dl")
            install("requests")
        }
    }
}

dependencies {
    implementation(project(":core:common"))
    implementation(project(":core:domain"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

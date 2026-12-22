plugins {
    alias(libs.plugins.android.library)
}

android {
    namespace = "io.github.linuxkernel44.optiq.ai"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    ndkVersion = "29.0.14206865"

    defaultConfig {
        minSdk = 31
        externalNativeBuild {
            // Inference at -O0 would be unusable, so even debug builds optimize it.
            cmake { arguments += "-DCMAKE_BUILD_TYPE=Release" }
        }
    }

    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    buildTypes {
        debug {
            // x86_64 for the emulator.
            ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        }
        release {
            ndk { abiFilters += "arm64-v8a" }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    api(project(":shared:common"))
    implementation(libs.androidx.core.ktx)
    testImplementation(libs.junit)
}

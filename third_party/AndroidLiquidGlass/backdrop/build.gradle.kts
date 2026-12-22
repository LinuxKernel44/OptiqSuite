// Optiq Suite build of the vendored library: Android target only. See ../UPSTREAM.md.
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.multiplatform.library)
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.kotlin.compose)
}

kotlin {
    android {
        namespace = "com.kyant.backdrop"
        minSdk = 31
        compileSdk {
            version = release(37) { minorApiLevel = 2 }
        }
        compilerOptions { jvmTarget = JvmTarget.JVM_17 }
    }
    sourceSets {
        commonMain.dependencies {
            implementation(project.dependencies.platform(libs.compose.bom))
            implementation(libs.compose.foundation)
            implementation(libs.compose.ui)
            implementation(libs.compose.ui.graphics)
            implementation(libs.kyant.shapes)
            implementation(libs.jetbrains.annotations)
        }
    }
}

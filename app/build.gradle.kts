import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val protocolSecrets = Properties().apply {
    val file = rootProject.file("secrets.properties")
    if (file.isFile) file.inputStream().use { load(it) }
}

fun protocolConstant(name: String, expectedBytes: Int? = null): String {
    val value = protocolSecrets.getProperty(name)
    require(!value.isNullOrEmpty()) {
        "Missing $name in root secrets.properties. See secrets.properties.example."
    }
    require(expectedBytes == null || value.toByteArray(Charsets.UTF_8).size == expectedBytes) {
        "Invalid byte length for $name in secrets.properties."
    }
    return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}

android {
    namespace = "io.github.nixo2.growattbletools"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "io.github.nixo2.growattbletools"
        minSdk = 31
        targetSdk = 37
        versionCode = 43
        versionName = "0.9.9"

        buildConfigField("String", "GROWATT_AES_KEY", protocolConstant("GROWATT_AES_KEY", 16))
        buildConfigField("String", "GROWATT_AES_IV", protocolConstant("GROWATT_AES_IV", 16))
        buildConfigField("String", "GROWATT_HANDSHAKE_KEY", protocolConstant("GROWATT_HANDSHAKE_KEY"))

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true

            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
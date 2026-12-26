plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.piloto"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.piloto"
        minSdk = 30
        targetSdk = 34
        versionCode = 6
        versionName = "0.6"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }
    buildFeatures { buildConfig = true }
    signingConfigs {
        create("release") {
            val store = System.getenv("PILOTO_KEYSTORE")
            if (store != null) {
                storeFile = file(store)
                storePassword = System.getenv("PILOTO_KEYSTORE_PASS")
                keyAlias = "piloto"
                keyPassword = System.getenv("PILOTO_KEYSTORE_PASS")
            }
        }
    }
    buildTypes {
        debug {
            ndk { abiFilters += "x86_64" }
            // Solo para pruebas: servidor simulado en la máquina que ejecuta el emulador.
            buildConfigField("String", "API_BASE", "\"http://10.0.2.2:8099\"")
            buildConfigField("String", "GITHUB_API", "\"http://10.0.2.2:8098\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "API_BASE", "\"https://api.anthropic.com\"")
            buildConfigField("String", "GITHUB_API", "\"https://api.github.com\"")
            if (System.getenv("PILOTO_KEYSTORE") != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    packaging {
        // Solo se usa la interfaz de Kotlin. Comprimidas, las bibliotecas dejan el APK en la mitad.
        jniLibs { excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so"); useLegacyPackaging = true }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    implementation("k2-fsa:sherpa-onnx:2.0.4@aar")
    implementation("org.apache.commons:commons-compress:1.28.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20250517")
}

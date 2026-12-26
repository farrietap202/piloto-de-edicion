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
        versionCode = 2
        versionName = "0.2"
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
            // Solo para pruebas: servidor simulado en la máquina que ejecuta el emulador.
            buildConfigField("String", "API_BASE", "\"http://10.0.2.2:8099\"")
        }
        release {
            isMinifyEnabled = false
            buildConfigField("String", "API_BASE", "\"https://api.anthropic.com\"")
            if (System.getenv("PILOTO_KEYSTORE") != null) signingConfig = signingConfigs.getByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
kotlin { jvmToolchain(21); compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

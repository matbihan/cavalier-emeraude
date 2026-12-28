import java.net.URI
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

/** Réglage de compilation : `-Pnom=valeur`, `gradle.properties` ou `local.properties` (non versionné). */
fun setting(name: String, default: String): String {
    val local = rootProject.file("local.properties").takeIf { it.exists() }?.let { file ->
        Properties().apply { file.inputStream().use { load(it) } }.getProperty(name)
    }
    return (findProperty(name) as String?) ?: local ?: default
}

// Aucun secret ici : l'adresse du serveur et l'identifiant client OAuth sont des valeurs publiques.
val apiBaseUrl = setting("chessarena.apiBaseUrl", "https://chessarena.matthieu-lebihan.fr")
val googleClientId = setting("chessarena.googleClientId", "")
val sourceUrl = setting("chessarena.sourceUrl", "")

android {
    namespace = "fr.matthieu_lebihan.echecs.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.matthieu_lebihan.echecs"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Stockfish n'est compilé que pour arm64 (téléphones actuels et émulateurs Apple Silicon).
        ndk { abiFilters += "arm64-v8a" }

        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
        buildConfigField("String", "SOURCE_URL", "\"$sourceUrl\"")
        // Schéma de retour OAuth de Google : identifiant client inversé (sans effet tant qu'il est vide).
        manifestPlaceholders["googleRedirectScheme"] =
            if (googleClientId.isEmpty()) "fr.matthieu_lebihan.echecs.oauth-inactif"
            else "com.googleusercontent.apps." + googleClientId.removeSuffix(".apps.googleusercontent.com")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
        }
        release {
            // Publication : aucune clé de signature n'est créée ni référencée ici (voir android/README.md).
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "META-INF/INDEX.LIST")
        jniLibs.useLegacyPackaging = false
    }
}

kotlin { jvmToolchain(17) }

dependencies {
    implementation(project(":common"))
    implementation(project(":feature:play"))
    implementation(project(":feature:online"))
    implementation(project(":feature:learn"))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

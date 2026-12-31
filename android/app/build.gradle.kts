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
// Projet Firebase des notifications distantes (valeurs publiques d'un google-services.json). Si l'une est vide,
// Firebase n'est pas initialisé : le projet se compile et tourne sans projet Firebase.
val firebaseProjectId = setting("chessarena.firebaseProjectId", "")
val firebaseAppId = setting("chessarena.firebaseAppId", "")
val firebaseApiKey = setting("chessarena.firebaseApiKey", "")
val firebaseSenderId = setting("chessarena.firebaseSenderId", "")

// Signature de publication : lue dans android/keystore.properties (jamais versionné). Sans ce fichier,
// la variante release se compile quand même, mais n'est pas signée.
val keystoreProperties: Properties? = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
    Properties().apply { file.inputStream().use { load(it) } }
}

android {
    namespace = "fr.matthieu_lebihan.echecs.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.matthieu_lebihan.echecs"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Stockfish n'est compilé que pour arm64 (téléphones actuels et émulateurs Apple Silicon).
        ndk { abiFilters += "arm64-v8a" }

        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"$googleClientId\"")
        buildConfigField("String", "SOURCE_URL", "\"$sourceUrl\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"$firebaseProjectId\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"$firebaseAppId\"")
        buildConfigField("String", "FIREBASE_API_KEY", "\"$firebaseApiKey\"")
        buildConfigField("String", "FIREBASE_SENDER_ID", "\"$firebaseSenderId\"")
        // Schéma de retour OAuth de Google : identifiant client inversé (sans effet tant qu'il est vide).
        manifestPlaceholders["googleRedirectScheme"] =
            if (googleClientId.isEmpty()) "fr.matthieu_lebihan.echecs.oauth-inactif"
            else "com.googleusercontent.apps." + googleClientId.removeSuffix(".apps.googleusercontent.com")
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    signingConfigs {
        if (keystoreProperties != null) {
            create("release") {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ""
        }
        release {
            // Code et ressources réduits par R8. Signée seulement si android/keystore.properties existe.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release")
        }
        // Essai de la variante de publication : même code réduit que « release », mais signée avec la clé
        // de développement et autorisée à joindre un serveur local en HTTP (src/essai). Jamais publiée.
        create("essai") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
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

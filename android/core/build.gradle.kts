plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin { jvmToolchain(17) }

// Les 160 problèmes tactiques sont ceux du projet iOS : une seule source, pas de copie.
sourceSets {
    main {
        resources.srcDir(rootDir.resolve("../Packages/ChessCore/Sources/ChessCore/Resources"))
    }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

tasks.test {
    maxHeapSize = "1g"
    testLogging { events("failed") }
}

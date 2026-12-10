// Pure Kotlin logic with no Android dependencies, so it is fast to unit test.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    // Android ships org.json, so the app gets it from the phone; tests need a copy.
    compileOnly(libs.org.json)
    testImplementation(libs.org.json)
    testImplementation(libs.kotlin.test)
    testImplementation(libs.junit)
}

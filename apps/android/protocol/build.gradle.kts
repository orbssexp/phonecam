plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

// The shared protocol vectors live in docs/; tests read them from the classpath.
val copyVectors = tasks.register<Copy>("copyVectors") {
    from(rootProject.layout.projectDirectory.file("../../docs/android/protocol-vectors.json"))
    into(layout.buildDirectory.dir("generated/vectors"))
}

tasks.processTestResources {
    dependsOn(copyVectors)
    from(copyVectors)
}

tasks.test {
    useJUnitPlatform()
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(17)
}

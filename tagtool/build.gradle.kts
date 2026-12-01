import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    application
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // javax.smartcardio liegt nicht in java.se -> explizit hinzufügen
        freeCompilerArgs.add("-Xadd-modules=java.smartcardio")
    }
}
application {
    mainClass.set("app.nfcfocus.tagtool.MainKt")
    applicationName = "tagtool"
}
dependencies {
    implementation(project(":core"))
    testImplementation(libs.junit.api)
    testRuntimeOnly(libs.junit.launcher)
}
tasks.test { useJUnitPlatform() }

import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

/** Öffentlicher DEV-Key (dev-keys/DEV-ONLY.privkey). Release braucht nfcfocus.tagPublicKey. */
val devTagPublicKey = "F24A0A66BE526888EF32CDE5429E7D7C9631FF7965ADD06216F85C9F033646F7"
val releaseTagPublicKey: String? = providers.gradleProperty("nfcfocus.tagPublicKey").orNull
/** Upload-Schlüssel für Google Play – liegt NUR lokal (~/.gradle/gradle.properties), nie im Repo. */
val uploadStore: String? = providers.gradleProperty("nfcfocus.uploadStoreFile").orNull

android {
    namespace = "app.nfcfocus"
    // Aktuelle Compose-Bibliotheken verlangen Android-17-SDK (Minor 37.1+). Ziel-Android bleibt targetSdk.
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.nfcfocus"
        minSdk = 26
        targetSdk = 36
        versionCode = 12
        versionName = "0.2.2"
    }

    // customer = App für Kunden, admin = zusätzlich Tag-Writer mit Schlüssel-Tresor (nur für dich)
    flavorDimensions += "role"
    productFlavors {
        create("customer") { dimension = "role"; isDefault = true }
        create("admin") {
            dimension = "role"
            applicationIdSuffix = ".admin"
            versionNameSuffix = "-admin"
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    // Fester Debug-Schlüssel (nicht geheim): Test-APKs von jedem Rechner/CI lassen sich übereinander installieren
    signingConfigs {
        if (uploadStore != null) create("upload") {
            storeFile = file(uploadStore)
            storePassword = providers.gradleProperty("nfcfocus.uploadStorePassword").get()
            keyAlias = providers.gradleProperty("nfcfocus.uploadKeyAlias").getOrElse("upload")
            keyPassword = providers.gradleProperty("nfcfocus.uploadKeyPassword").get()
        }
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".debug"
            buildConfigField("String", "TAG_PUBLIC_KEY", "\"$devTagPublicKey\"")
        }
        release {
            if (uploadStore != null) signingConfig = signingConfigs.getByName("upload")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("String", "TAG_PUBLIC_KEY", "\"${releaseTagPublicKey ?: ""}\"")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Robolectric lädt android-all zur Laufzeit; Maven Central drosselt (429) -> Google-Mirror
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            it.systemProperty("robolectric.dependency.repo.id", "gcs-central")
            it.maxHeapSize = "2g"
        }
    }
    packaging { resources.excludes += setOf("META-INF/versions/9/OSGI-INF/MANIFEST.MF") }
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

// Release niemals mit DEV-Key oder ohne Key bauen
tasks.configureEach {
    if ((name.startsWith("assemble") || name.startsWith("bundle")) && name.endsWith("Release")) {
        doFirst {
            val k = releaseTagPublicKey
            require(!k.isNullOrBlank() && k.length == 64 && !k.equals(devTagPublicKey, true)) {
                "nfcfocus.tagPublicKey fehlt/ungültig – siehe dev-keys/README.md"
            }
        }
    }
}

// Unit-Tests laufen gegen den Debug-Build (DEV-Key)
tasks.matching { it.name.endsWith("ReleaseUnitTest") }.configureEach { enabled = false }

dependencies {
    implementation(project(":core"))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.coroutines.android)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons)
    implementation(libs.compose.tooling.preview)
    debugImplementation(libs.compose.tooling)
    debugImplementation(libs.compose.ui.test.manifest)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.test.ext)
    testImplementation(libs.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
}

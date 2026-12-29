import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// A new number here publishes a release once it is on main. CHANGELOG.md needs a section for it.
val appVersion = "0.1.0"

// The signing key is not part of the source. GitHub signs releases, see docs/build.md.
val signing = rootProject.file("signing/signing.properties").takeIf { it.exists() }
    ?.let { f -> Properties().apply { f.inputStream().use(::load) } }

android {
    namespace = "io.github.mki002.paritea"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "io.github.mki002.paritea"
        minSdk = 26
        targetSdk = 36
        // 0.1.0 went out as 1. From 0.1.1 on: 101, 0.2.0: 200, 1.0.0: 10000.
        versionCode = appVersion.split(".").map(String::toInt).let { (a, b, c) -> a * 10_000 + b * 100 + c }
        versionName = appVersion
    }
    if (signing != null) signingConfigs.create("release") {
        storeFile = rootProject.file("signing/unraid-app.jks")
        storePassword = signing.getProperty("storePassword")
        keyAlias = signing.getProperty("alias")
        keyPassword = signing.getProperty("storePassword")
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.findByName("release")
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging { resources.excludes += setOf("META-INF/{AL2.0,LGPL2.1}", "DebugProbesKt.bin") }
    testOptions { unitTests { isIncludeAndroidResources = true; isReturnDefaultValues = true } }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.11.1")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("com.squareup.okhttp3:mockwebserver3:5.5.1")
    testImplementation("com.squareup.okhttp3:okhttp-tls:5.5.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

tasks.withType<Test>().configureEach {
    // Address of the pretend server in mock/, for example http://127.0.0.1:4100
    systemProperty("mock", providers.gradleProperty("mock").getOrElse("http://127.0.0.1:4100"))
    systemProperty("mockOld", providers.gradleProperty("mockOld").getOrElse("http://127.0.0.1:4101"))
    systemProperty("tour", providers.gradleProperty("tour").getOrElse("no"))
    systemProperty("shots", layout.buildDirectory.dir("shots").get().asFile.path)
    providers.gradleProperty("robolectricRepo").orNull?.let { systemProperty("robolectric.dependency.repo.url", it) }
    testLogging { events("failed"); exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL }
    maxHeapSize = "3g"
}

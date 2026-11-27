plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

// Keep generated native/dex files out of cloud-synced Documents folders.
layout.buildDirectory.set(file(System.getenv("YOINK_TV_BUILD_DIR") ?: "${gradle.gradleUserHomeDir}/yoink-tv-build/${rootDir.absolutePath.hashCode()}"))

android {
    namespace = "app.yoink.tv"
    compileSdk = 36
    testBuildType = System.getenv("YOINK_TV_TEST_BUILD_TYPE") ?: "debug"
    defaultConfig {
        applicationId = "app.yoink.tv"
        minSdk = 28
        targetSdk = 34
        versionCode = 3
        versionName = "0.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += (System.getenv("YOINK_TV_ABIS")?.split(",") ?: listOf("armeabi-v7a", "arm64-v8a")) }
    }
    signingConfigs {
        create("release") {
            val keyPath = System.getenv("YOINK_TV_KEYSTORE")
            if (keyPath != null) {
                storeFile = file(keyPath)
                storePassword = System.getenv("YOINK_TV_STORE_PASSWORD")
                keyAlias = "yoink-tv"
                keyPassword = System.getenv("YOINK_TV_STORE_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("release") { signingConfig = signingConfigs.getByName("release"); isMinifyEnabled = false }
    }
    buildFeatures { buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    packaging { jniLibs { useLegacyPackaging = true }; resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/*.kotlin_module") }
}
dependencies {
    implementation("org.videolan.android:libvlc-all:3.7.8")
    implementation("org.libtorrent4j:libtorrent4j:2.1.0-39")
    runtimeOnly("org.libtorrent4j:libtorrent4j-android-arm:2.1.0-39")
    runtimeOnly("org.libtorrent4j:libtorrent4j-android-arm64:2.1.0-39")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("net.java.dev.jna:jna:5.17.0@aar")
    implementation("io.github.junkfood02.youtubedl-android:library:0.18.1")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

import java.io.File
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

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
        versionCode = 13
        versionName = "0.7.1"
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
    packaging { jniLibs { useLegacyPackaging = true; pickFirsts += "**/libc++_shared.so" }; resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/INDEX.LIST", "META-INF/*.kotlin_module") }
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
    implementation("com.google.zxing:core:3.5.3")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Verified upstream native receiver; source and rebuild instructions: AIRPLAY-SOURCE.md.
val airplayNative = layout.buildDirectory.dir("airplay-native")
val prepareAirplay by tasks.registering {
    inputs.property("replacement", System.getenv("YOINK_AIRPLAY_APK") ?: "upstream-v0.0.36")
    System.getenv("YOINK_AIRPLAY_APK")?.let { inputs.file(it) }
    outputs.dir(airplayNative)
    doLast {
        val replacement = System.getenv("YOINK_AIRPLAY_APK")
        val archive = replacement?.let(::File) ?: File(gradle.gradleUserHomeDir, "yoink-airplay-v0.0.36.apk")
        if (!archive.isFile) { check(replacement == null) { "YOINK_AIRPLAY_APK does not exist" }; URI("https://github.com/jqssun/android-airplay-server/releases/download/v0.0.36/app-release.apk").toURL().openStream().use { input -> archive.outputStream().use { input.copyTo(it) } } }
        val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).joinToString("") { "%02x".format(it) }
        check(replacement != null || digest == "b8c7c595ed93f91562feedce92c27800f08f9c84df424f6ac2045e82324cf2a4") { "AirPlay dependency checksum mismatch" }
        airplayNative.get().asFile.deleteRecursively()
        ZipFile(archive).use { zip ->
            zip.entries().asSequence().filter { it.name.matches(Regex("lib/(armeabi-v7a|arm64-v8a|x86_64)/(libairplay_native|libcrypto|liboboe|libc\\+\\+_shared)\\.so")) }.forEach { entry ->
                val out = airplayNative.get().file(entry.name.removePrefix("lib/")).asFile
                out.parentFile.mkdirs(); zip.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
            }
        }
    }
}
android.sourceSets.getByName("main").jniLibs.srcDir(airplayNative)
tasks.named("preBuild").configure { dependsOn(prepareAirplay) }

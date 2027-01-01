plugins { id("com.android.application") }

android {
    namespace = "com.logosforgestudios.vorix.rustlab"
    compileSdk = 37
    ndkVersion = "26.3.11579264"
    defaultConfig {
        applicationId = "com.logosforgestudios.vorix.rustlab"
        minSdk = 26
        targetSdk = 35
        versionCode = 13
        versionName = "0.6.0"
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64") }
    }
    sourceSets.getByName("main").jniLibs.srcDir(layout.buildDirectory.dir("rust-libs").get().asFile)
    // This is a side-by-side test application. Use the existing CI test key when available.
    signingConfigs.getByName("debug") {
        val ciKey = rootProject.file("debug.keystore")
        if (ciKey.isFile) storeFile = ciKey
    }
    buildTypes.getByName("release") {
        isMinifyEnabled = false
        signingConfig = signingConfigs.getByName("debug")
    }
    packaging { jniLibs.useLegacyPackaging = false }
}

val hostTests = tasks.register<Exec>("testRust") {
    commandLine("cargo", "test", "--locked", "--lib")
}

val nativeLibs = tasks.register<Exec>("buildRust") {
    inputs.files(fileTree("src") { include("**/*.rs") }, "Cargo.toml", "Cargo.lock", "tools/build.sh", "assets/labels.rle", fileTree("shaders"), fileTree("assets/spirv"))
    outputs.dir(layout.buildDirectory.dir("rust-libs"))
    commandLine("bash", "tools/build.sh", "26.3.11579264", layout.buildDirectory.dir("rust-libs").get().asFile)
}

tasks.matching { it.name == "testDebugUnitTest" || it.name == "preReleaseBuild" }.configureEach { dependsOn(hostTests) }
tasks.matching { it.name == "preReleaseBuild" || it.name.matches(Regex("merge(Debug|Release)JniLibFolders")) }.configureEach { dependsOn(nativeLibs) }

// The repository's existing workflow collects release APKs from this directory.
if (System.getenv("GITHUB_ACTIONS") == "true") {
    val collect = tasks.register<Copy>("collectRustApk") {
        from(layout.buildDirectory.dir("outputs/apk/release")) { include("*.apk") }
        into(rootProject.layout.projectDirectory.dir("app/build/outputs/apk/release"))
        rename { "VORIX-Rust.apk" }
        mustRunAfter(":app:assembleRelease")
    }
    tasks.matching { it.name == "assembleRelease" }.configureEach { finalizedBy(collect) }
}

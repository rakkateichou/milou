// Milou r: the fork's own build settings, applied by one line at the end of app/build.gradle.kts so the fork's hunks in
// upstream's build file stay small (the release CI rebases the fork onto upstream in every run). New dependencies go
// here with literal coordinates; gradle/libs.versions.toml is upstream's.
//
// A script plugin doesn't see the Android or KSP plugin classes (they live in the build script's class loader), so
// their extensions are configured through withGroovyBuilder.

// The app's name, strings.xml's app_name: the dev build is called "<it> dev", so renaming the app renames both.
val appName: String = providers.fileContents(layout.projectDirectory.file("src/main/res/values/strings.xml"))
    .asText.get()
    .let { Regex("""<string name="app_name">([^<]+)</string>""").find(it) }
    ?.groupValues?.get(1)
    ?: error("no app_name in src/main/res/values/strings.xml")

extensions.getByName("android").withGroovyBuilder {
    "buildFeatures" { setProperty("resValues", true) } // off by default since AGP 9
    "buildTypes" {
        "getByName"("debug") {
            // The dev build installs next to the release (com.santiifm.milou), with its own data and launcher entry.
            setProperty("applicationIdSuffix", ".dev")
            // Takes the place of strings.xml's app_name in debug builds only.
            "resValue"("string", "app_name", "$appName dev")
        }
    }
    // MigrationTestHelper reads the exported schemas from the assets. Robolectric only sees the app's own assets (the
    // unit tests have none of their own), so the debug build carries the schemas; the release doesn't.
    "sourceSets" {
        "getByName"("debug") {
            getProperty("assets").withGroovyBuilder { "srcDir"("schemas") }
        }
    }
    // The fork's own JNI (app/src/main/cpp): libstore3d, which gives back the native windows of the 3D screens'
    // SwapChains that Filament 1.75.1 keeps (store/stage3d/WindowSwapChain.kt). Pinned to an NDK that is installed, so
    // the build downloads none.
    setProperty("ndkVersion", "27.3.13750724")
    "externalNativeBuild" {
        "cmake" { setProperty("path", file("src/main/cpp/CMakeLists.txt")) }
    }
}

// Room writes each version's schema to schemas/<database class>/<version>.json when it compiles; the migration tests
// start from them. The debug assets are merged after that, so the tests see the schema of the code they test.
extensions.getByName("ksp").withGroovyBuilder {
    "arg"("room.schemaLocation", "$projectDir/schemas")
}
tasks.matching { it.name == "mergeDebugAssets" }.configureEach { mustRunAfter("kspDebugKotlin") }

dependencies {
    // Virtual time for the torrent session keeper's idle delay (the version of kotlinx-coroutines-core the app uses).
    // Above room-testing, so that other tracks' additions at the end of this block merge without a conflict.
    "testImplementation"("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")
    "testImplementation"("androidx.room:room-testing:2.8.4")

    // Retro Store's 3D objects (store/stage3d): Filament, and gltfio for its precompiled ubershader materials (so the
    // build needs no host material compiler). Pinned: 1.76.0 and later require compileSdk 37 and pull kotlin-stdlib
    // 2.4. Filament is native: JVM tests never load it (the kit's geometry, motion and camera maths are plain Kotlin).
    "implementation"("com.google.android.filament:filament-android:1.75.1")
    "implementation"("com.google.android.filament:gltfio-android:1.75.1")
}

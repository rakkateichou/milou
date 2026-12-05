// Milou r: the fork's own build settings, applied by one line at the end of app/build.gradle.kts so the fork's hunks in
// upstream's build file stay small (the release CI rebases the fork onto upstream in every run). New dependencies go
// here with literal coordinates; gradle/libs.versions.toml is upstream's.
//
// A script plugin doesn't see the Android or KSP plugin classes (they live in the build script's class loader), so
// their extensions are configured through withGroovyBuilder.

extensions.getByName("android").withGroovyBuilder {
    // MigrationTestHelper reads the exported schemas from the assets. Robolectric only sees the app's own assets (the
    // unit tests have none of their own), so the debug build carries the schemas; the release doesn't.
    "sourceSets" {
        "getByName"("debug") {
            getProperty("assets").withGroovyBuilder { "srcDir"("schemas") }
        }
    }
}

// Room writes each version's schema to schemas/<database class>/<version>.json when it compiles; the migration tests
// start from them. The debug assets are merged after that, so the tests see the schema of the code they test.
extensions.getByName("ksp").withGroovyBuilder {
    "arg"("room.schemaLocation", "$projectDir/schemas")
}
tasks.matching { it.name == "mergeDebugAssets" }.configureEach { mustRunAfter("kspDebugKotlin") }

dependencies {
    "testImplementation"("androidx.room:room-testing:2.8.4")
}

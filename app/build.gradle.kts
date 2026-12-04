plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    if (project.hasProperty("synthetic")) {
        useLibrary("android.test.runner", false)
        useLibrary("android.test.base", false)
    }
    namespace = "app.pure.cleaner"
    compileSdk = 35
    lint {
        lintConfig = file("lint.xml")
        abortOnError = true
    }
    defaultConfig {
        applicationId = "app.pure.cleaner.next"
        testInstrumentationRunner = "android.test.InstrumentationTestRunner"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "2.0.1"
        ndk { abiFilters += "arm64-v8a" }
    }
    buildTypes {
        create("synthetic") { initWith(getByName("debug")); matchingFallbacks += "debug" }
    }
    testBuildType = if (project.hasProperty("synthetic")) "synthetic" else "debug"
    sourceSets.getByName("main") {
        java.srcDir(rootProject.file("vendor/tdlib/java"))
        jniLibs.srcDir(rootProject.file("vendor/tdlib/libs"))
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
    testImplementation("junit:junit:4.13.2")
}
tasks.named("preBuild") {
    doFirst {
        require(rootProject.file("vendor/tdlib/java/org/drinkless/tdlib/TdApi.java").isFile) { "Run scripts/build-tdlib.sh first" }
        require(rootProject.file("vendor/tdlib/libs/arm64-v8a/libtdjni.so").isFile) { "Missing TDLib native library" }
    }
}

// Synthetic instrumentation never loads TDLib and is not distributed. Production ABI stays ARM64.
androidComponents.onVariants(androidComponents.selector().withBuildType("synthetic")) { variant ->
    variant.packaging.jniLibs.excludes.add("**/libtdjni.so")
}

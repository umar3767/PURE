plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "app.pure.cleaner"
    compileSdk = 35
    lint {
        lintConfig = file("lint.xml")
        abortOnError = true
    }
    defaultConfig {
        applicationId = "app.pure.cleaner"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "0.3.1-phase03"
        ndk { abiFilters += "arm64-v8a" }
    }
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

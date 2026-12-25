plugins {
    id("com.android.application") version "9.4.0"
}
android {
    namespace = "com.huakun.localdiagnostics"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.huakun.localdiagnostics"
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-alpha"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    // Legacy Xposed API is provided by LSPosed at runtime, never bundled in the APK.
    compileOnly("de.robv.android.xposed:api:82")
}

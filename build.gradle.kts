plugins {
    id("com.android.application") version "9.4.0"
}
android {
    namespace = "com.huakun.chatgpt.rootterminal"
    compileSdk = 37
    buildToolsVersion = "36.0.0"
    defaultConfig {
        applicationId = "com.huakun.chatgpt.rootterminal"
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
    compileOnly("de.robv.android.xposed:api:82")
}

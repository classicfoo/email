plugins { id("com.android.application") }
android {
    namespace = "com.classicfoo.email"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.classicfoo.email"
        minSdk = 29
        targetSdk = 35
        versionCode = 12
        versionName = "0.1.11"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation("com.google.android.gms:play-services-auth:21.4.0")
    implementation("org.jsoup:jsoup:1.24.1")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.5")
}

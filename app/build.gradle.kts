import java.util.Properties

plugins {
    id("com.android.application")
}

val localConfig = Properties().apply {
    val configFile = rootProject.file("local.properties")
    if (configFile.exists()) configFile.inputStream().use(::load)
}
val firebaseApiKey = localConfig.getProperty("FIREBASE_WEB_API_KEY", "")
    .replace("\\", "\\\\")
    .replace("\"", "\\\"")

android {
    namespace = "com.argogps.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.argogps.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"
        buildConfigField("String", "FIREBASE_WEB_API_KEY", "\"$firebaseApiKey\"")
        buildConfigField(
            "String",
            "FIREBASE_DATABASE_URL",
            "\"https://share-argo-gps-default-rtdb.asia-southeast1.firebasedatabase.app\""
        )
    }

    buildFeatures {
        buildConfig = true
    }
}

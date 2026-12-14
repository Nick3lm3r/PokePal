plugins { id("com.android.application") }

android {
    namespace = "com.example.stepraid.roothook"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.example.stepraid.roothook"
        minSdk = 36
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":gps-protocol"))
    compileOnly("de.robv.android.xposed:api:82")
}

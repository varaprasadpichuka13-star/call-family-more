import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val sideby = Properties().apply {
    val config = rootProject.file("sideby-public.properties")
    require(config.isFile) { "Copy sideby-public.properties.example to sideby-public.properties and set the publishable key." }
    config.inputStream().use { load(it) }
}
require(sideby.getProperty("SUPABASE_URL") == "https://cdvbjbgbmyrwdoasfcuz.supabase.co")
require(sideby.getProperty("SUPABASE_PUBLISHABLE_KEY").matches(Regex("sb_publishable_[A-Za-z0-9_-]+")))

android {
    namespace = "com.ammaclose.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.ammaclose.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        for (field in listOf("SUPABASE_URL", "SUPABASE_PUBLISHABLE_KEY")) {
            buildConfigField("String", field, "\"${sideby.getProperty(field)}\"")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.06.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.1")
    implementation("androidx.core:core-ktx:1.16.0")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
}


plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
}
android {
    namespace = "br.app.nyx"
    compileSdk = 37
    defaultConfig {
        applicationId = "br.app.nyx"
        minSdk = 26
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 5
        versionName = "1.3.1"
    }
    testOptions.unitTests.isIncludeAndroidResources = true
    sourceSets.getByName("test").kotlin.directories.add("src/androidTest/java")
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(platform(libs.bom))
    implementation(libs.material)
    implementation(libs.window)
    implementation(libs.icons)
    implementation(libs.activity)
    implementation(libs.fragment)
    implementation(libs.lifecycle)
    implementation(libs.viewmodel)
    implementation(libs.room)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.hilt)
    ksp(libs.hilt.compiler)
    implementation(libs.work)
    implementation(libs.bio)
    implementation(libs.camera)
    implementation(libs.camera.lifecycle)
    implementation(libs.camera.view)
    implementation(libs.barcode)
    implementation(libs.ocr)
    implementation(libs.geo)
    implementation(libs.tasks)
    androidTestImplementation(libs.android.runner)
    androidTestImplementation(libs.android.junit)
    testImplementation(libs.android.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.junit)
    testImplementation(platform(libs.bom))
    testImplementation(libs.compose.test)
    debugImplementation(libs.compose.testmanifest)
}

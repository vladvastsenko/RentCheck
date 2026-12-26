plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.kapt")
}
android {
    namespace = "fi.vladi.rentpdf"
    compileSdk = 36
    defaultConfig {
        applicationId = "fi.vladi.rentpdf"
        minSdk = 26
        targetSdk = 36
        versionCode = 17
        versionName = "0.5.3"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        release { buildConfigField("boolean", "DEVELOPER_PREMIUM", "false") }
        debug {
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("boolean", "DEVELOPER_PREMIUM", "true")
        }
    }
    sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/ocr-assets"))
    sourceSets.getByName("androidTest").assets.srcDirs("schemas","../docs/fixtures")
    bundle { language { enableSplit = false } }
    buildFeatures { compose = true; buildConfig = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
kapt { arguments { arg("room.schemaLocation", "$projectDir/schemas") } }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.9.4")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    kapt("androidx.room:room-compiler:2.8.4")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("com.google.zxing:core:3.5.4")
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
val blockPrototypeRelease by tasks.registering {
    doLast { error("Prototype only: production release is disabled until billing, privacy and release QA are complete.") }
}
tasks.matching { it.name == "preReleaseBuild" }.configureEach { dependsOn(blockPrototypeRelease) }

// The same pinned Tesseract model revision as MyNest; no runtime network dependency.
val prepareOcrModels by tasks.registering(Exec::class) {
    val output = layout.buildDirectory.dir("generated/ocr-assets")
    inputs.file(rootProject.file("scripts/prepare_ocr.py"))
    outputs.dir(output)
    commandLine("python3", rootProject.file("scripts/prepare_ocr.py"), output.get().asFile)
}
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(prepareOcrModels) }

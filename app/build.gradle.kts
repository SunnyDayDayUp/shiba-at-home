plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}

val parkSim = providers.gradleProperty("parkSim").orNull == "true"
val roomMR = providers.gradleProperty("roomMR").orNull?.toBooleanStrict() ?: !parkSim
require(!roomMR || !parkSim) { "Select one environment per build" }

android {
    sourceSets.getByName("main").assets.srcDir("src/park/assets")
    if (roomMR) {
        for (variant in listOf("debug", "release")) {
            sourceSets.getByName(variant).manifest.srcFile("src/room/AndroidManifest.xml")
        }
    }
    namespace = "com.example.virtualdogwalk.p4e7a91c2"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sunnydaydayup.shibaathome"
        if (parkSim) applicationIdSuffix = ".park"
        if (!roomMR && !parkSim) applicationIdSuffix = ".walk"
        buildConfigField("boolean", "ROOM_MR", roomMR.toString())
        buildConfigField("boolean", "PARK_SIM", parkSim.toString())
        manifestPlaceholders["dogTitle"] = if (roomMR) "小柴到家" else if (parkSim) "小柴公园" else "@string/app_name"
        manifestPlaceholders["dogStageStyle"] = if (parkSim) "3" else "1"
        minSdk = 35
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters.add("arm64-v8a") }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        buildConfig = true
        compose = true
    }
    androidResources {
        // Models are memory-mapped at runtime; keep them uncompressed in the APK.
        noCompress.add(".glb")
        if (!parkSim) ignoreAssetsPattern = if (roomMR) "park.glb" else "park.glb:ball.glb"
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(platform(libs.spatial.bom))
    implementation(libs.spatial.core)
    implementation(libs.spatial.ui.platform)
    implementation(libs.spatial.ui.foundation)
    implementation(libs.spatial.ui.design)
    implementation(libs.spatial.ui.sense)
    implementation(libs.spatial.ui.tracking)
    implementation(libs.androidx.ui.tooling)
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    debugImplementation(libs.androidx.ui.tooling.preview)
}

configurations.all {
    resolutionStrategy {
        exclude("androidx.compose.ui", "ui")
        exclude("androidx.compose.ui", "ui-graphics")
        exclude("androidx.compose.ui", "ui-text")
        exclude("androidx.compose.foundation", "foundation")
    }
}

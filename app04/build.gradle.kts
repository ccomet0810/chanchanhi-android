plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
}

android {
    namespace = "dev.ccomet.chanchanhi04"
    if (providers.gradleProperty("testPractice").orNull == "true") testBuildType = "practice"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.ccomet.chanchanhi"
        minSdk = 26
        targetSdk = 36
        versionCode = 79
        versionName = "0.4.75"
        buildConfigField("boolean", "COMPACT_GUIDANCE", "true")
        buildConfigField("boolean", "DIRECT_NAVIGATION", providers.gradleProperty("directNavigation").map(String::toBoolean).orElse(true).get().toString())
        buildConfigField("boolean", "COMPACT_FIRST_CLOUD", providers.gradleProperty("compactFirstCloud").map(String::toBoolean).orElse(true).get().toString())
        buildConfigField("boolean", "PAID_GUIDANCE", providers.gradleProperty("paidGuidance").map(String::toBoolean).orElse(false).get().toString())
        buildConfigField("boolean", "HYBRID_GUIDANCE", providers.gradleProperty("hybridGuidance").map(String::toBoolean).orElse(false).get().toString())
        buildConfigField("boolean", "RESEARCH_BUILD", "true")
        buildConfigField("boolean", "NAMED_PARTICIPANTS", "true")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["sortProbeEnabled"] = providers.gradleProperty("sortProbe").orElse("false").get()
    }
    buildTypes {
        create("practice") {
            initWith(getByName("debug"))
            applicationIdSuffix = ".practice"
            versionNameSuffix = "-practice"
            buildConfigField("boolean", "RESEARCH_BUILD", "false")
            buildConfigField("boolean", "NAMED_PARTICIPANTS", "false")
            matchingFallbacks += "debug"
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
    sourceSets.getByName("main").assets.srcDir("../research-protocol")
    sourceSets.getByName("test").resources.srcDir("../research-protocol")
    sourceSets.getByName("test").resources.srcDir("../research-console/test/fixtures")
    sourceSets.getByName("test").resources.srcDir("src/main/assets")
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}
dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("com.airbnb.android:lottie:6.7.1")
    // 휴대폰 로컬 개인정보 감지: 항목 추출(한국어 모델은 첫 사용 시 내려받음)과 한국어 OCR(앱에 포함)
    implementation("com.google.mlkit:entity-extraction:16.0.0-beta6")
    implementation("com.google.mlkit:text-recognition-korean:16.0.1")
    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("org.json:json:20250517")
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}

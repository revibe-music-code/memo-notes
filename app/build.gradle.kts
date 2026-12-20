import java.io.File
import java.util.Properties

// Recriado em 2026-12-20: o ZIP original não incluía este arquivo (o projeto não compilava).
// Dependências inferidas dos imports existentes + AdMob/UMP e assinatura de release opcional.
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val hasSigning = keystoreProps.getProperty("storeFile")?.isNotBlank() == true
val signingStorePath: String? = keystoreProps.getProperty("storeFile")?.let { p ->
    val f = File(p)
    if (f.isAbsolute) f.absolutePath else rootProject.file(p).absolutePath
}

val admobAppIdProp = providers.gradleProperty("ADMOB_APP_ID").orNull?.takeIf { it.isNotBlank() }
val admobBannerProp = providers.gradleProperty("ADMOB_BANNER_ID").orNull?.takeIf { it.isNotBlank() }
val admobBanner1Prop = providers.gradleProperty("ADMOB_BANNER_ID_1").orNull?.takeIf { it.isNotBlank() } ?: admobBannerProp
val admobBanner2Prop = providers.gradleProperty("ADMOB_BANNER_ID_2").orNull?.takeIf { it.isNotBlank() } ?: admobBannerProp
val admobRewardedProp = providers.gradleProperty("ADMOB_REWARDED_ID").orNull?.takeIf { it.isNotBlank() }
val githubOwnerProp = providers.gradleProperty("GITHUB_OWNER").orNull?.trim().orEmpty()
val githubRepoProp = providers.gradleProperty("GITHUB_REPO").orNull?.trim().orEmpty()

// IDs oficiais de teste do Google: usados SEMPRE no debug e como padrão até o dono informar os de produção.
val TEST_ADMOB_APP_ID = "ca-app-pub-3940256099942544~3347511713"
val TEST_ADMOB_BANNER_ID = "ca-app-pub-3940256099942544/6300978111"
val TEST_ADMOB_REWARDED_ID = "ca-app-pub-3940256099942544/5224354917"

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.hyo.memo"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.hyo.memo"
        minSdk = 26
        targetSdk = 35
        versionCode = 201
        versionName = "2.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ksp { arg("room.schemaLocation", "$projectDir/schemas") }
    }

    signingConfigs {
        create("release") {
            if (hasSigning) {
                storeFile = file(signingStorePath!!)
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            // Nunca usar IDs de produção em desenvolvimento/teste.
            manifestPlaceholders["ADMOB_APP_ID"] = TEST_ADMOB_APP_ID
            buildConfigField("String", "ADMOB_APP_ID", "\"$TEST_ADMOB_APP_ID\"")
            buildConfigField("String", "ADMOB_BANNER_ID_1", "\"$TEST_ADMOB_BANNER_ID\"")
            buildConfigField("String", "ADMOB_BANNER_ID_2", "\"$TEST_ADMOB_BANNER_ID\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"$TEST_ADMOB_REWARDED_ID\"")
        }
        release {
            manifestPlaceholders["ADMOB_APP_ID"] = admobAppIdProp ?: TEST_ADMOB_APP_ID
            buildConfigField("String", "ADMOB_APP_ID", "\"${admobAppIdProp ?: TEST_ADMOB_APP_ID}\"")
            buildConfigField("String", "ADMOB_BANNER_ID_1", "\"${admobBanner1Prop ?: TEST_ADMOB_BANNER_ID}\"")
            buildConfigField("String", "ADMOB_BANNER_ID_2", "\"${admobBanner2Prop ?: TEST_ADMOB_BANNER_ID}\"")
            buildConfigField("String", "ADMOB_REWARDED_ID", "\"${admobRewardedProp ?: TEST_ADMOB_REWARDED_ID}\"")
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
            // Shrink/minify desligado: não há proguard-rules no projeto original (Room/SQLCipher usam reflexão).
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        resources.excludes += setOf(
            "META-INF/*.version", "META-INF/INDEX.LIST", "META-INF/io.netty.versions.properties"
        )
    }
}

// Configuração de repositório (GitHub) centralizada em gradle.properties — vazia até o dono criar o repo.
android.defaultConfig.buildConfigField("String", "GITHUB_OWNER", "\"$githubOwnerProp\"")
android.defaultConfig.buildConfigField("String", "GITHUB_REPO", "\"$githubRepoProp\"")

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.09.02")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.fragment:fragment-ktx:1.8.3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.4")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    implementation("net.zetetic:sqlcipher-android:4.6.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    testImplementation("junit:junit:4.13.2")

    // ----- Publicidade (AdMob oficial + UMP p/ consentimento LGPD/GDPR) -----
    implementation("com.google.android.gms:play-services-ads:23.6.0")
    implementation("com.google.android.ump:user-messaging-platform:3.1.0")
}

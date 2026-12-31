plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

// App de celular do Bad Wolf TV (o app da TV fica em :app)
val buildNumber = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

android {
    namespace = "dev.guisousa.badwolf.mobile"
    compileSdk = 35

    defaultConfig {
        applicationId = "dev.guisousa.badwolf.mobile"
        minSdk = 23
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        val catalogUrl = (project.findProperty("CATALOG_URL") as? String)?.takeIf { it.isNotBlank() }
            ?: "https://badwolf.pages.dev/app/v2/"
        buildConfigField("String", "CATALOG_URL", "\"${if (catalogUrl.endsWith("/")) catalogUrl else "$catalogUrl/"}\"")
        // Chave do TMDB (segredo TMDB_KEY do GitHub, entra só na hora do build). Usada pelo app Beta (telas W4LLE).
        buildConfigField("String", "TMDB_KEY", "\"${System.getenv("TMDB_KEY").orEmpty()}\"")
        buildConfigField("boolean", "BETA", "false")
        manifestPlaceholders["appLabel"] = "Bad Wolf TV"
    }

    signingConfigs {
        create("release") {
            // mesma chave do app da TV
            storeFile = rootProject.file("keystore/release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD") ?: "minhatv123"
            keyAlias = "minhatv"
            keyPassword = System.getenv("KEYSTORE_PASSWORD") ?: "minhatv123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
        // App Beta: o redesenho no visual do W4LLE. Instala ao lado do app oficial (outro identificador) e sai
        // num arquivo separado, que a atualização automática do oficial não pega.
        create("beta") {
            initWith(getByName("release"))
            applicationIdSuffix = ".beta"
            versionNameSuffix = "-beta"
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "BETA", "true")
            manifestPlaceholders["appLabel"] = "Bad Wolf Beta"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    implementation(project(":core"))
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.webkit:webkit:1.12.1") // saber o minuto do filme nas fontes da web que não avisam

    val media3 = "1.5.1"
    implementation("androidx.media3:media3-exoplayer:$media3")
    implementation("androidx.media3:media3-exoplayer-hls:$media3")
    implementation("androidx.media3:media3-exoplayer-dash:$media3")
    implementation("androidx.media3:media3-ui:$media3")
    implementation("androidx.media3:media3-datasource-okhttp:$media3")

    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.okhttp3:okhttp-dnsoverhttps:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}

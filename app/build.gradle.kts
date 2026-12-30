import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
}

// İmza anahtarı ve şifresi bilerek depo dışında tutulur.
val keystorePropertiesFile = file(
    providers.gradleProperty("kozluKeystoreProperties").orNull
        ?: "${System.getProperty("user.home")}/keystores/kozlu-print-driver/keystore.properties"
)

android {
    namespace = "com.kozlu.printdriver"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.kozlu.printdriver"
        minSdk = 24
        targetSdk = 34
        versionCode = 9
        versionName = "0.11"
    }

    // Anahtarı olmayan bilgisayarda release APK imzasız üretilir.
    if (keystorePropertiesFile.exists()) {
        val keystore = Properties().apply {
            keystorePropertiesFile.inputStream().use { load(it) }
        }
        signingConfigs {
            create("release") {
                storeFile = keystorePropertiesFile.resolveSibling(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("storePassword")
            }
        }
        buildTypes {
            release {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    // Gainscha'nın yazıcıyla birlikte verdiği SDK (EscDemo 3.3.1 içindeki SDKLib.jar).
    implementation(files("libs/gprinter-sdk.jar"))
}

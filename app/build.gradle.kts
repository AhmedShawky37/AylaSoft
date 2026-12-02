plugins {
    id("com.android.application")
}

android {
    namespace = "com.aylasoft.hotspot"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.aylasoft.hotspot"
        minSdk = 23
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    // توقيع الإصدار: يعمل تلقائياً إذا وُجد ملف keystore عبر متغيرات البيئة (كما في GitHub Actions)
    val keystorePath: String? = System.getenv("KEYSTORE_FILE")
    if (keystorePath != null && file(keystorePath).exists()) {
        signingConfigs {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS")
                keyPassword = System.getenv("KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        abortOnError = false
    }
}

dependencies {
    // لا توجد مكتبات خارجية: التطبيق يستخدم WebView النظام فقط.
}

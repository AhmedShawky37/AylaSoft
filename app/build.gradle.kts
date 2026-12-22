plugins {
    id("com.android.application")
}

android {
    namespace = "com.aylasoft.hotspot"
    compileSdk = 34

    defaultConfig {
        // معرّف الحزمة ثابت لا يتغير أبداً حتى تقبل التحديثات فوق بعضها
        applicationId = "com.aylasoft.hotspot"
        minSdk = 23
        targetSdk = 34
        versionCode = 4
        versionName = "1.3"
    }

    buildFeatures {
        // مطلوب لاستخدام BuildConfig.VERSION_CODE في فحص التحديثات (AGP 8 يعطّله افتراضياً)
        buildConfig = true
    }

    // ——— توقيع الإصدار: من متغيرات البيئة فقط (تُمرَّر من GitHub Actions) ———
    // KEYSTORE_PATH: مسار مؤقت لملف المفتاح داخل بيئة البناء (لا يُرفع للريبو)
    // KEYSTORE_PASSWORD / KEY_ALIAS / KEY_PASSWORD: كلمات المرور والاسم المستعار
    val envKeystorePath = System.getenv("KEYSTORE_PATH")
    val envKeystorePassword = System.getenv("KEYSTORE_PASSWORD")
    val envKeyAlias = System.getenv("KEY_ALIAS")
    val envKeyPassword = System.getenv("KEY_PASSWORD")
    val releaseKeystore = envKeystorePath
        ?.takeIf { it.isNotBlank() }
        ?.let { file(it) }
        ?.takeIf { it.exists() }
    val hasReleaseSigning = releaseKeystore != null &&
        !envKeystorePassword.isNullOrBlank() &&
        !envKeyAlias.isNullOrBlank() &&
        !envKeyPassword.isNullOrBlank()

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = envKeystorePassword
                keyAlias = envKeyAlias
                keyPassword = envKeyPassword
                // minSdk = 23 (< 24): أندرويد 6/7 يتطلب توقيع V1 (JAR) وإلا رفض التثبيت
                enableV1Signing = true
                enableV2Signing = true
            }
        }
    }

    buildTypes {
        debug {
            // لا يُستخدم debug في النشر إطلاقاً؛ النشر يتم عبر release الموقّع بالمفتاح الثابت
            isMinifyEnabled = false
        }
        release {
            // نُبقي R8/ProGuard معطلاً حتى لا يتأثر كود WebView أو الجافاسكريبت
            isMinifyEnabled = false
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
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
    // لا توجد مكتبات خارجية: التطبيق يستخدم WebView النظام و JobScheduler/NetworkCallback فقط.
}

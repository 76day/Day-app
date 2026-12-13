plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.xexqq.diary"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.xexqq.dnevnik"
        minSdk = 26
        targetSdk = 34
        // versionCode растёт с каждой переданной версией: stage1 = 8, stage2a = 9, stage2b = 10, виджеты = 11, виджеты 2 = 12, модели = 13, ГДЗ = 14, текущая = 15, дальше 16 и так далее.
        // CI может поднять его выше через номер запуска, но никогда не опустит ниже базового.
        versionCode = maxOf(15, System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 0)
        versionName = "5.0"
        // Нативные библиотеки (Tesseract, MediaPipe) только под ARM: это почти все телефоны и планшеты,
        // а APK не раздувается лишними x86-копиями.
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    // Языковые модели Tesseract читаются из assets как есть: без сжатия
    androidResources {
        noCompress += listOf("traineddata")
    }

    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.09.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.documentfile:documentfile:1.0.1")

    // Чат: хранение ключа API в Android Keystore (EncryptedSharedPreferences)
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    // Чат: локальная модель на устройстве (MediaPipe LLM Inference, формат .task, например Gemma)
    implementation("com.google.mediapipe:tasks-genai:0.10.24")
    // Чат: текст из PDF-вложений
    implementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // OCR на устройстве с русским языком (ML Kit v2 кириллицу не поддерживает)
    implementation("com.github.adaptech-cz.Tesseract4Android:tesseract4android:4.7.0")
    // Виджеты рабочего стола (Jetpack Glance): тот же Compose-подход, что и в приложении
    implementation("androidx.glance:glance-appwidget:1.1.0")
    // Установка baseline profile при первом запуске: быстрее старт и меньше рывков на холодном приложении
    implementation("androidx.profileinstaller:profileinstaller:1.3.1")

    // Тесты чистой логики (расписание, импорт/экспорт, палитра). org.json нужен настоящий:
    // в android.jar для JVM-тестов только заглушки, которые бросают исключение.
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

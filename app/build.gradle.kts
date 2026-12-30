plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "kr.janggicoach.app"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "kr.janggicoach.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 10
        versionName = "2.2"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }

    buildTypes {
        release {
            // 실기기에서 확인하기 전까지는 코드 축소를 끄고, 테스트한 코드 그대로 넣는다.
            isMinifyEnabled = false
            // 직접 설치용. 스토어에 올리려면 별도 서명 키가 필요하다.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }
    // 엔진은 라이브러리가 아니라 실행 파일이므로 설치할 때 디스크에 풀려 있어야 한다.
    packaging { jniLibs { useLegacyPackaging = true } }
    androidResources { noCompress += "nnue" }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { unitTests.isIncludeAndroidResources = true }
}

// 화면 테스트는 PC에서 돌므로 엔진도 윈도우용을 쓴다.
tasks.withType<Test>().configureEach {
    systemProperty("engine.exe", rootProject.file(".dl/win/fairy.exe").absolutePath)
    systemProperty("engine.nnue", rootProject.file(".dl/nnue/janggi-85de3dae670a.nnue").absolutePath)
    systemProperty("shots", rootProject.file(".dl/shots").absolutePath)
    systemProperty("robolectric.graphicsMode", "NATIVE")
    systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
    systemProperty("robolectric.pixelCopyRenderMode", "hardware")
    maxHeapSize = "2g"
    // ViewModel 팩토리가 프로세스마다 앱 객체를 하나만 기억하므로, 테스트 클래스마다 프로세스를 따로 쓴다.
    setForkEvery(1)
    maxParallelForks = 3
    System.getenv("JANGGI_KEY_FILE")?.let { environment("JANGGI_KEY_FILE", it) }
    testLogging { showStandardStreams = true; events("failed", "skipped") }
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.05.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2025.05.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}

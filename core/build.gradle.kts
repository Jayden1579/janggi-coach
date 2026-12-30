plugins { id("org.jetbrains.kotlin.jvm") }

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }

dependencies {
    // 안드로이드에는 org.json이 내장되어 있으므로 앱에는 넣지 않는다.
    compileOnly("org.json:json:20240303")
    testImplementation("org.json:json:20240303")
    testImplementation("junit:junit:4.13.2")
}

tasks.test {
    // 엔진 대조 테스트는 서로 독립적이므로 클래스 단위로 나눠 동시에 돌린다.
    maxParallelForks = 3
    // 윈도우용 엔진과 신경망 위치. 없으면 엔진 대조 테스트는 건너뛴다.
    systemProperty("engine.exe", rootProject.file(".dl/win/fairy.exe").absolutePath)
    systemProperty("engine.nnue", rootProject.file(".dl/nnue/janggi-85de3dae670a.nnue").absolutePath)
    System.getenv("JANGGI_KEY_FILE")?.let { environment("JANGGI_KEY_FILE", it) }
    System.getenv("JANGGI_RANKS")?.let { environment("JANGGI_RANKS", it) }
    testLogging { showStandardStreams = true; events("failed", "skipped") }
}

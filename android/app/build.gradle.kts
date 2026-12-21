import java.io.File
import java.net.HttpURLConnection
import java.net.URI

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val localApiUrls: String = (project.findProperty("apiUrl") as String?)
    ?: "http://127.0.0.1:8000/,http://10.0.2.2:8000/"

android {
    namespace = "com.gizlisehir.app"
    // Compose ve Coil kütüphaneleri en az API 37.1 ile derlenmeyi istiyor
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.gizlisehir.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        // Yerel backend adresleri (virgülle). Uygulama sırayla dener ve çalışanı hatırlar (HostFallbackInterceptor):
        // 127.0.0.1 = adb reverse kuruluysa, 10.0.2.2 = emülatörün standart adresi. Böylece ikisinden biri
        // bozulsa da uygulama sunucuya ulaşır. Gerçek telefon için: ./gradlew ... -PapiUrl=http://<bilgisayar-ip>:8000/
        debug {
            buildConfigField("String", "API_URLS", "\"$localApiUrls\"")
        }
        release {
            // Yayın için gerçek HTTPS adresi buraya yazılmalı
            buildConfigField("String", "API_URLS", "\"https://api.gizlisehir.example/\"")
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        // Hızlı sürüm (emülatörde demo için): debug kapalı, R8 ile küçültülmüş ve optimize edilmiş,
        // ama yerel backend'e bağlanır. Android Studio → Build Variants → "demo".
        // Komut satırı: ./gradlew assembleDemo
        create("demo") {
            initWith(getByName("release"))
            buildConfigField("String", "API_URLS", "\"$localApiUrls\"")
            isMinifyEnabled = true
            isShrinkResources = true
            isDebuggable = false
            isDefault = true // Android Studio'da ▶ Run varsayılan olarak bu sürümü çalıştırır
            signingConfig = signingConfigs.getByName("debug") // yalnızca yerel kurulum için
            matchingFallbacks += listOf("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        abortOnError = false
        xmlReport = false
        htmlReport = true
    }
}

// Uygulama önce 127.0.0.1:8000'i dener. Bu adres ancak "adb reverse tcp:8000 tcp:8000" ile bilgisayara
// yönlendirilir ve emülatör her yeniden başladığında silinir. Kurulamazsa uygulama 10.0.2.2'ye geçer
// (HostFallbackInterceptor); bu görev yalnızca ilk yolu da hazır tutar.
//
// Android Studio'da ▶ Run: emülatör kapalıysa Studio onu açarken AYNI ANDA derlemeye başlar. Bu yüzden
// yönlendirme derlemenin sonunda kurulur ve emülatör çevrimiçi olana kadar beklenir (en fazla 2 dk).
// Komut satırında (test, lint) cihaz yoksa beklenmez; hiçbir durumda derlemeyi bozmaz.
abstract class AdbReverseTask : DefaultTask() {
    @get:Input abstract val adbPath: Property<String>
    @get:Input abstract val port: Property<Int>
    @get:Input abstract val waitForDevice: Property<Boolean>

    private fun adb(vararg args: String): String = try {
        val p = ProcessBuilder(adbPath.get(), *args).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out
    } catch (e: java.io.IOException) {
        ""
    }

    /** "adb devices" çıktısı: seri numarası -> durum (device / offline / unauthorized). */
    // adb'nin standart ANDROID_SERIAL değişkeni tanımlıysa yalnızca o cihaz (birden çok emülatör varken)
    private fun devices(): Map<String, String> = adb("devices").lines().drop(1)
        .mapNotNull { line -> line.split(Regex("\\s+")).takeIf { it.size >= 2 }?.let { it[0] to it[1] } }
        .filter { (serial, _) -> System.getenv("ANDROID_SERIAL").let { it.isNullOrBlank() || it == serial } }
        .toMap()

    @TaskAction
    fun run() {
        val deadline = System.currentTimeMillis() + 120_000
        val appearDeadline = System.currentTimeMillis() + if (waitForDevice.get()) 60_000 else 0
        while (true) {
            val all = devices()
            val online = all.filterValues { it == "device" }.keys
            val waiting = all.any { it.value == "offline" } // emülatör açılıyor
            if (online.isNotEmpty() && !waiting) {
                online.forEach { serial ->
                    adb("-s", serial, "reverse", "tcp:${port.get()}", "tcp:${port.get()}")
                    val ok = adb("-s", serial, "reverse", "--list").contains("tcp:${port.get()}")
                    logger.lifecycle(if (ok) "adb reverse: $serial -> bilgisayar:${port.get()} kuruldu" else "adb reverse: $serial için kurulamadı")
                }
                return
            }
            val now = System.currentTimeMillis()
            if (all.isEmpty() && now > appearDeadline) {
                logger.lifecycle("adb reverse: bağlı cihaz yok, atlandı")
                return
            }
            if (now > deadline) {
                logger.warn("adb reverse: cihaz 2 dakikada çevrimiçi olmadı; uygulama açılınca ./start_demo.sh çalıştırın")
                return
            }
            Thread.sleep(1_000)
        }
    }
}

val adbReverse = tasks.register<AdbReverseTask>("adbReverse") {
    description = "Emülatördeki 127.0.0.1:8000 adresini bilgisayardaki backend'e yönlendirir."
    adbPath.set(androidComponents.sdkComponents.adb.map { it.asFile.absolutePath })
    port.set(8000)
    // Android Studio'dan çalıştırılan derlemede emülatörün belirmesini bekle (Studio onu aynı anda açıyor olabilir)
    waitForDevice.set(providers.gradleProperty("android.injected.invoked.from.ide").map { it == "true" }.orElse(false))
    onlyIf { localApiUrls.contains("127.0.0.1") }
    doNotTrackState("Cihazda yan etkisi var; her derlemede çalışmalı")
}
// ▶ Run'da backend kapalıysa onu da başlatır: uygulama açıldığında "Sunucuya ulaşılamadı" görülmesin.
// Sunucu derlemeden bağımsız arka planda çalışmaya devam eder (günlük: backend/server.log).
// Backend klasörü veya sanal ortam (.venv) yoksa hiçbir şey yapmaz; hiçbir durumda derlemeyi bozmaz.
abstract class StartBackendTask : DefaultTask() {
    @get:Input abstract val backendDir: Property<String>
    @get:Input abstract val port: Property<Int>

    private fun healthy(): Boolean = try {
        val c = URI("http://127.0.0.1:${port.get()}/health").toURL().openConnection() as HttpURLConnection
        c.connectTimeout = 1_000
        c.readTimeout = 2_000
        (c.responseCode == 200).also { c.disconnect() }
    } catch (e: java.io.IOException) {
        false
    }

    @TaskAction
    fun run() {
        if (healthy()) {
            logger.lifecycle("backend: zaten çalışıyor (127.0.0.1:${port.get()})")
            return
        }
        val dir = File(backendDir.get())
        if (!File(dir, ".venv/bin/uvicorn").canExecute()) {
            logger.warn("backend: ${dir.path}/.venv bulunamadı; README'deki kurulum adımlarıyla backend'i başlatın")
            return
        }
        // nohup + &: sunucu Gradle'dan bağımsız yaşar
        ProcessBuilder(
            "/bin/sh", "-c",
            "nohup .venv/bin/uvicorn app.main:app --host 0.0.0.0 --port ${port.get()} >> server.log 2>&1 &",
        ).directory(dir).start().waitFor()
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            if (healthy()) {
                logger.lifecycle("backend: başlatıldı (127.0.0.1:${port.get()}, günlük: backend/server.log)")
                return
            }
            Thread.sleep(500)
        }
        logger.warn("backend: 20 sn içinde yanıt vermedi; backend/server.log dosyasına bakın")
    }
}

val startBackend = tasks.register<StartBackendTask>("startBackend") {
    description = "Yerel backend kapalıysa arka planda başlatır."
    backendDir.set(rootProject.projectDir.parentFile.resolve("backend").absolutePath)
    port.set(8000)
    onlyIf { localApiUrls.contains("127.0.0.1") || localApiUrls.contains("10.0.2.2") }
    doNotTrackState("Bilgisayarda yan etkisi var; her derlemede kontrol etmeli")
}
// Uygulama paketi hazır olduktan sonra, kurulumdan hemen önce çalışır.
// Yalnızca debug/demo paketlerinde (release uzak sunucuya gider).
tasks.matching { it.name == "assembleDebug" || it.name == "assembleDemo" }.configureEach {
    finalizedBy(startBackend, adbReverse)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.retrofit)
    implementation(libs.retrofit.kotlinx.serialization)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.maplibre)
    implementation(libs.play.services.location)
    implementation(libs.androidx.datastore.preferences)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
}

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLParameters
import javax.net.ssl.X509TrustManager
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.TaskAction
import java.io.File

// === Build-time bell metadata ===

private val LAYER1_BITRATES_KBPS = intArrayOf(0, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448)
private val LAYER2_BITRATES_KBPS = intArrayOf(0, 32, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 384)
private val LAYER3_BITRATES_KBPS = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
private val SAMPLE_RATES_MPEG1 = intArrayOf(44_100, 48_000, 32_000)
private val SAMPLE_RATES_MPEG2 = intArrayOf(22_050, 24_000, 16_000)
private val SAMPLE_RATES_MPEG25 = intArrayOf(11_025, 12_000, 8_000)

/** Duration of an MP3 file in milliseconds, by walking its frame headers. */
private fun mp3DurationMs(file: File): Long {
    val bytes = file.readBytes()
    var offset = skipId3v2(bytes)
    var totalFrames = 0L
    var samplesPerFrame = 0
    var sampleRate = 0
    while (offset + 4 <= bytes.size) {
        if ((bytes[offset].toInt() and 0xFF) != 0xFF) {
            offset++
            continue
        }
        val b1 = bytes[offset + 1].toInt() and 0xFF
        if ((b1 and 0xE0) != 0xE0) {
            offset++
            continue
        }
        val version = when ((b1 shr 3) and 0x03) {
            3 -> 1
            2 -> 2
            0 -> 25
            else -> -1
        }
        val layer = when ((b1 shr 1) and 0x03) {
            3 -> 1
            2 -> 2
            1 -> 3
            else -> -1
        }
        if (version < 0 || layer < 0) {
            offset++
            continue
        }
        val b2 = bytes[offset + 2].toInt() and 0xFF
        val bitrateIndex = (b2 shr 4) and 0x0F
        val sampleRateIndex = (b2 shr 2) and 0x03
        val padding = (b2 shr 1) and 0x01
        val bitrates = when (layer) {
            1 -> LAYER1_BITRATES_KBPS
            2 -> LAYER2_BITRATES_KBPS
            else -> LAYER3_BITRATES_KBPS
        }
        val sampleRates = when (version) {
            1 -> SAMPLE_RATES_MPEG1
            2 -> SAMPLE_RATES_MPEG2
            else -> SAMPLE_RATES_MPEG25
        }
        val bitrateBps = bitrates.getOrElse(bitrateIndex) { -1 } * 1000
        val sr = sampleRates.getOrElse(sampleRateIndex) { -1 }
        if (bitrateBps < 0 || sr < 0) {
            offset++
            continue
        }
        val spf = when (layer) {
            1 -> 384
            2 -> 1152
            else -> if (version == 1) 1152 else 576
        }
        val frameSize = when (layer) {
            1 -> (12 * bitrateBps / sr + padding) * 4
            else -> (if (version == 1) 144 else 72) * bitrateBps / sr + padding
        }
        if (frameSize <= 0) {
            offset++
            continue
        }
        samplesPerFrame = spf
        sampleRate = sr
        totalFrames++
        offset += frameSize
    }
    if (totalFrames == 0L || sampleRate == 0 || samplesPerFrame == 0) return 0L
    return totalFrames * samplesPerFrame * 1000L / sampleRate
}

/** Byte offset of the first audio frame, skipping a leading ID3v2 tag if present. */
private fun skipId3v2(bytes: ByteArray): Int {
    if (bytes.size < 10 || bytes[0] != 'I'.code.toByte() || bytes[1] != 'D'.code.toByte() || bytes[2] != '3'.code.toByte()) {
        return 0
    }
    val size = ((bytes[6].toInt() and 0x7F) shl 21) or
        ((bytes[7].toInt() and 0x7F) shl 14) or
        ((bytes[8].toInt() and 0x7F) shl 7) or
        (bytes[9].toInt() and 0x7F)
    return 10 + size
}

private val ENVELOPE_SAMPLE_RATE = 22_050
private val ENVELOPE_WINDOW_MS = 50L

/** Use the checked-in pattern when present; decode and save one only when it's missing. */
private fun bellEnvelope(mp3: File): IntArray {
    val pattern = mp3.resolveSibling("${mp3.nameWithoutExtension}.vibration.txt")
    val digest = MessageDigest.getInstance("SHA-256").digest(mp3.readBytes())
    val fingerprint = "sha256:${HexFormat.of().formatHex(digest)}"
    if (!pattern.exists()) {
        val amplitudes = mp3Envelope(mp3)
        val samples = amplitudes.toList().chunked(24).joinToString("\n") { it.joinToString(" ") }
        pattern.writeText("$fingerprint\n$samples\n")
        return amplitudes
    }

    val lines = pattern.readLines()
    if (lines.firstOrNull() != fingerprint) {
        throw GradleException("${pattern.name} does not match ${mp3.name}; delete it and rebuild with ffmpeg to regenerate it.")
    }
    val samples = lines.drop(1).joinToString(" ").trim().split(Regex("\\s+"))
    return IntArray(samples.size) { index ->
        samples[index].toIntOrNull()?.takeIf { it in 0..255 }
            ?: throw GradleException("Invalid vibration amplitude in ${pattern.name}; delete it and rebuild with ffmpeg.")
    }
}

/**
 * Peak amplitude envelope (0–255) of an MP3, one value per [ENVELOPE_WINDOW_MS],
 * so the bell vibration follows the recording instead of a hardcoded shape.
 */
private fun mp3Envelope(file: File): IntArray {
    val process = try {
        ProcessBuilder(
            "ffmpeg", "-nostdin", "-v", "error", "-i", file.absolutePath,
            "-ac", "1", "-ar", ENVELOPE_SAMPLE_RATE.toString(), "-f", "s16le", "-",
        ).redirectError(ProcessBuilder.Redirect.INHERIT).start()
    } catch (e: java.io.IOException) {
        throw GradleException("Could not start ffmpeg to generate the vibration pattern for ${file.name}; make sure ffmpeg is on PATH.", e)
    }
    val pcm = process.inputStream.use { it.readBytes() }
    val exit = process.waitFor()
    if (exit != 0 || pcm.isEmpty()) {
        throw GradleException("ffmpeg did not produce a vibration pattern for ${file.name} (exit $exit).")
    }

    val windowSamples = (ENVELOPE_SAMPLE_RATE * ENVELOPE_WINDOW_MS / 1000L).toInt()
    val sampleCount = pcm.size / 2
    val peaks = mutableListOf<Int>()
    var maxPeak = 0
    var offset = 0
    while (offset < sampleCount) {
        val end = minOf(offset + windowSamples, sampleCount)
        var windowPeak = 0
        for (i in offset until end) {
            val lo = pcm[2 * i].toInt() and 0xFF
            val hi = pcm[2 * i + 1].toInt()
            val sample = (hi shl 8) or lo
            val abs = if (sample < 0) -sample else sample
            if (abs > windowPeak) windowPeak = abs
        }
        peaks += windowPeak
        if (windowPeak > maxPeak) maxPeak = windowPeak
        offset = end
    }
    if (maxPeak == 0) return IntArray(peaks.size)
    return IntArray(peaks.size) { idx -> (peaks[idx] * 255 / maxPeak).coerceIn(0, 255) }
}

private fun IntArray.toJavaArrayLiteral(): String = joinToString(prefix = "{", postfix = "}") { it.toString() }

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.light.sdk)
}

android {
    compileSdk = rootProject.ext["compileSdk"] as Int

    signingConfigs {
        create("lightsdkDev") {
            storeFile = file("../sdk/keys/lightsdk-dev.jks")
            storePassword = "android"
            keyAlias = "lightsdk-dev"
            keyPassword = "android"
            enableV3Signing = true
            enableV4Signing = true
        }
    }

    defaultConfig {
        minSdk = rootProject.ext["minSdk"] as Int
        targetSdk = rootProject.ext["targetSdk"] as Int

        manifestPlaceholders["sdkVersion"] = property("sdkVersion") as String

        // Derive durations from the MP3s; use the accompanying vibration
        // patterns so the submission builder doesn't need ffmpeg.
        file("src/main/assets/audio")
            .listFiles { f -> f.isFile && f.extension == "mp3" }
            ?.sortedBy { it.name }
            ?.forEach { f ->
                val name = f.nameWithoutExtension.replace('-', '_').uppercase()
                buildConfigField("long", "${name}_MS", "${mp3DurationMs(f)}L")
                buildConfigField("int[]", "${name}_AMPLITUDES", bellEnvelope(f).toJavaArrayLiteral())
            }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("lightsdkDev")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("lightsdkDev")
        }
    }

    lint {
        warningsAsErrors = false
        error += "RestrictedApi"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.toVersion(rootProject.ext["jvmTarget"] as String)
        targetCompatibility = JavaVersion.toVersion(rootProject.ext["jvmTarget"] as String)
    }

    buildFeatures {
        buildConfig = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.fromTarget(rootProject.ext["jvmTarget"] as String))
    }
}

dependencies {
    implementation(project(":sdk:client"))
    testImplementation(libs.kotlin.test)
    ksp(libs.androidx.room.compiler)
}

/**
 * Uploads the debug APK to a device/emulator running the Light SDK server, via the
 * "developer" tool manager branch (see DeveloperModeDataTree.kt in sdk/server), and waits for
 * the device to report that the tool was (re)installed.
 *
 * Usage:
 *   ./gradlew :tool:uploadTool -Pdevice.ip=192.168.1.42 -Pdevice.token=<hex signing key> \
 *       [-Pdevice.port=54449] [-Pdevice.timeoutSeconds=60]
 *
 * device.token must be one of the device's HMAC signing keys, hex-encoded - either its
 * primaryKey (shown in the Tool Manager URL, e.g. "...#abc123") or a key minted/persisted under
 * the "Authentication" branch. Every request is signed with it (see authedRequest/sign below);
 * it is not sent as a bearer token.
 */
abstract class UploadToolTask : DefaultTask() {

    @get:Internal
    abstract val apkDir: DirectoryProperty

    @get:Internal
    abstract val packageName: Property<String>

    @get:Internal
    abstract val ipAddress: Property<String>

    @get:Internal
    abstract val port: Property<Int>

    @get:Internal
    abstract val token: Property<String>

    @get:Internal
    abstract val timeoutSeconds: Property<Long>

    @get:Internal
    abstract val pollIntervalSeconds: Property<Long>

    // The server presents a cert for its own *.my.local-ip.co hostname (see
    // ToolManagerServiceAndroid), which will never match when we connect straight to a LAN
    // IP/port. Trusting everything here is fine: this is a local dev-upload tool talking
    // to a device the caller already picked by IP, not a general-purpose HTTP client.
    private fun insecureHttpClient(): HttpClient {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = Unit
            override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
        }
        val sslContext = SSLContext.getInstance("TLS").apply {
            init(null, arrayOf(trustAll), SecureRandom())
        }
        val sslParameters = SSLParameters().apply { endpointIdentificationAlgorithm = "" }
        return HttpClient.newBuilder()
            .sslContext(sslContext)
            .sslParameters(sslParameters)
            .build()
    }

    private fun localIpHost(ip: String) = "${ip.replace(".", "-")}.my.local-ip.co"

    private fun baseUrl() = "https://${localIpHost(ipAddress.get())}:${port.get()}"

    // The server has no idea what an "Authorization: Bearer" header is - every /api/ request
    // must instead be signed with HMAC-SHA256 over "method\npath\ntimestampMillis", keyed by the
    // hex-decoded device.token (see RequestSigning.kt/ToolManagerAuth.kt in the toolmanager lib).
    // device.token must therefore be a hex string - i.e. one of the keys the device itself
    // generated (its primaryKey, shown in the Tool Manager URL) or minted (persisted, encrypted,
    // under the "Authentication" branch) - not an arbitrary human-chosen password.
    private fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0) { "device.token must be a hex-encoded key (odd length: $length)" }
        return ByteArray(length / 2) { i -> ((this[2 * i].digitToInt(16) shl 4) or this[2 * i + 1].digitToInt(16)).toByte() }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }

    private fun sign(method: String, path: String, timestampMillis: Long): String {
        val canonical = "$method\n$path\n$timestampMillis"
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(token.get().hexToBytes(), "HmacSHA256"))
        return mac.doFinal(canonical.toByteArray(Charsets.UTF_8)).toHex()
    }

    private fun authedRequest(uri: URI, method: String): HttpRequest.Builder {
        val timestampMillis = System.currentTimeMillis()
        return HttpRequest.newBuilder(uri)
            .header("X-Tm-Timestamp", timestampMillis.toString())
            .header("X-Tm-Signature", sign(method, uri.rawPath, timestampMillis))
    }

    // Server serializes the tools list as {"tools":[{"packageName":"...","lastUpdateMillis":n},...]}
    // in declaration order (ApkInboxDataTree.ToolMeta).
    private fun extractLastUpdateMillis(json: String, packageName: String): Long? {
        val pattern = Regex(
            "\\{\"packageName\":\"${Regex.escape(packageName)}\",\"lastUpdateMillis\":(\\d+)\\}"
        )
        return pattern.find(json)?.groupValues?.get(1)?.toLong()
    }

    @TaskAction
    fun upload() {
        val missing = listOfNotNull(
            "device.ip".takeUnless { ipAddress.isPresent },
            "device.token".takeUnless { token.isPresent },
        )
        if (missing.isNotEmpty()) {
            throw GradleException(
                "Missing required propert${if (missing.size == 1) "y" else "ies"}: " +
                    missing.joinToString(", ") { "-P$it=..." }
            )
        }

        val apk = apkDir.get().asFileTree.files.filter { it.extension == "apk" }.let { apks ->
            apks.singleOrNull()
                ?: throw GradleException("Expected exactly one .apk in ${apkDir.get()}, found: $apks")
        }
        val pkg = packageName.get()
        val client = insecureHttpClient()
        val toolMetaUri = URI("${baseUrl()}/api/data/developer/toolMeta")

        fun fetchLastUpdateMillis(): Long? {
            val response = client.send(authedRequest(toolMetaUri, "GET").GET().build(), HttpResponse.BodyHandlers.ofString())
            check(response.statusCode() == 200) {
                "Failed to query toolMeta: HTTP ${response.statusCode()} - ${response.body()}"
            }
            return extractLastUpdateMillis(response.body(), pkg)
        }

        logger.lifecycle("Checking current install state of $pkg on ${ipAddress.get()}:${port.get()}...")
        val before = fetchLastUpdateMillis()
        logger.lifecycle(
            if (before == null) "$pkg is not currently installed on the device."
            else "$pkg is currently installed, last updated at $before."
        )

        val uploadFileName = "$pkg.apk"
        logger.lifecycle("Uploading ${apk.name} (${apk.length()} bytes) as $uploadFileName...")
        val uploadResponse = client.send(
            authedRequest(URI("${baseUrl()}/api/upload/developer/apkInbox/$uploadFileName"), "POST")
                .POST(HttpRequest.BodyPublishers.ofFile(apk.toPath()))
                .build(),
            HttpResponse.BodyHandlers.ofString()
        )
        check(uploadResponse.statusCode() == 200) {
            "Upload failed: HTTP ${uploadResponse.statusCode()} - ${uploadResponse.body()}"
        }

        val notifyResponse = client.send(
            authedRequest(URI("${baseUrl()}/api/notify/developer/apkInbox/$uploadFileName"), "POST")
                .POST(HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString()
        )
        check(notifyResponse.statusCode() == 200) {
            "Notify failed: HTTP ${notifyResponse.statusCode()} - ${notifyResponse.body()}"
        }

        logger.lifecycle("Uploaded. Waiting for the device to install/update $pkg...")
        val deadlineMs = System.currentTimeMillis() + timeoutSeconds.get() * 1000
        val pollIntervalMs = pollIntervalSeconds.get() * 1000
        while (true) {
            Thread.sleep(pollIntervalMs)
            val after = fetchLastUpdateMillis()
            if (after != null && after != before) {
                logger.lifecycle("$pkg installed/updated (lastUpdateMillis=$after).")
                return
            }
            if (System.currentTimeMillis() >= deadlineMs) {
                throw GradleException(
                    "Timed out after ${timeoutSeconds.get()}s waiting for $pkg to install/update on the device."
                )
            }
        }
    }
}

tasks.register<UploadToolTask>("uploadTool") {
    group = "light sdk"
    description = "Uploads the debug APK to a Light SDK server and waits for it to install/update."
    dependsOn("assembleDebug")

    apkDir.set(layout.buildDirectory.dir("outputs/apk/debug"))
    packageName.set(requireNotNull(android.defaultConfig.applicationId) { "applicationId is not set" })
    ipAddress.set(providers.gradleProperty("device.ip").orElse("127.0.0.1"))
    port.set(providers.gradleProperty("device.port").map { it.toInt() }.orElse(54449))
    token.set(providers.gradleProperty("device.token"))
    timeoutSeconds.set(providers.gradleProperty("device.timeoutSeconds").map { it.toLong() }.orElse(60L))
    pollIntervalSeconds.set(2L)
}

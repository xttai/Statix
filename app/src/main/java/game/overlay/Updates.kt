package game.overlay

import android.app.Application
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.io.IOException
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

internal const val GITHUB_URL = "https://github.com/xttai/Statix"
private const val RELEASES = "https://api.github.com/repos/xttai/Statix/releases"
private const val RELEASE_API = "$RELEASES/latest"
internal const val MAX_APK = 32L * 1024 * 1024
private val stableTag = Regex("""v?(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})\.(0|[1-9]\d{0,8})""")
private val shaPattern = Regex("sha256:[0-9a-fA-F]{64}")

internal fun compareVersions(a: String, b: String): Int {
    fun components(name: String) =
        requireNotNull(stableTag.matchEntire(name)).groupValues.drop(1).map(String::toInt)
    val left = components(a)
    val right = components(b)
    for (i in left.indices) if (left[i] != right[i]) return left[i].compareTo(right[i])
    return 0
}

internal data class Release(
    val version: String,
    val url: String,
    val bytes: Long,
    val sha: String,
    val assetId: Long,
)

internal fun releaseAsset(
    tag: String,
    name: String,
    url: String,
    bytes: Long,
    digest: String,
    assetId: Long,
): Release {
    require(stableTag.matches(tag))
    val version = tag.removePrefix("v")
    require(name == "Statix-$version.apk" && url == "$GITHUB_URL/releases/download/$tag/$name")
    require(bytes in 1..MAX_APK && shaPattern.matches(digest) && assetId > 0)
    return Release(version, url, bytes, digest.substringAfter(':').lowercase(), assetId)
}

internal fun allowedAssetUrl(url: URL): Boolean =
    url.protocol == "https" &&
        url.port in setOf(-1, 443) &&
        url.userInfo == null &&
        url.host in
            setOf(
                "github.com",
                "release-assets.githubusercontent.com",
                "objects.githubusercontent.com",
                "github-releases.githubusercontent.com",
            )

private class UpdateProblem(val messageId: Int) : IOException()

// Never attach a GitHub token, device identifier or any monitoring data to a request.
private fun <T> fetch(address: String, api: Boolean, read: (HttpsURLConnection) -> T): T {
    var url = URL(address)
    repeat(5) { hop ->
        val assetApi =
            hop == 0 &&
                address.startsWith("$RELEASES/assets/") &&
                address.removePrefix("$RELEASES/assets/").toLongOrNull()?.let { it > 0 } == true
        if (api) require(url.toString() == RELEASE_API)
        else require(assetApi || allowedAssetUrl(url))
        val http = url.openConnection() as HttpsURLConnection
        try {
            http.connectTimeout = 12000
            http.readTimeout = 20000
            http.instanceFollowRedirects = false
            http.useCaches = false
            http.setRequestProperty("User-Agent", "Statix-Android")
            http.setRequestProperty("Accept-Encoding", "identity")
            if (api) http.setRequestProperty("Accept", "application/vnd.github+json")
            if (assetApi) http.setRequestProperty("Accept", "application/octet-stream")
            when (http.responseCode) {
                200 -> return read(http)
                301,
                302,
                303,
                307,
                308 -> url = URL(url, requireNotNull(http.getHeaderField("Location")))
                403,
                429 -> throw UpdateProblem(R.string.update_limited)
                else -> throw IOException("HTTP ${http.responseCode}")
            }
        } finally {
            http.disconnect()
        }
    }
    throw IOException("Redirect limit")
}

internal fun latestRelease(): Release =
    fetch(RELEASE_API, true) { http ->
        val json =
            http.inputStream.bufferedReader().use { input ->
                val buffer = CharArray(4096)
                val data = StringBuilder()
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(data.length + n <= 512 * 1024)
                    data.append(buffer, 0, n)
                }
                JSONObject(data.toString())
            }
        require(!json.getBoolean("draft") && !json.getBoolean("prerelease"))
        val tag = json.getString("tag_name")
        val assets = json.getJSONArray("assets")
        val name = "Statix-${tag.removePrefix("v")}.apk"
        val apk =
            (0 until assets.length())
                .map { assets.getJSONObject(it) }
                .single { it.optString("name") == name && it.optString("state") == "uploaded" }
        releaseAsset(
            tag,
            name,
            apk.getString("browser_download_url"),
            apk.getLong("size"),
            apk.getString("digest"),
            apk.getLong("id"),
        )
    }

@Suppress("DEPRECATION")
private fun PackageInfo.signers() =
    (if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners else signatures)
        ?.toSet()
        .orEmpty()

@Suppress("DEPRECATION")
internal fun matchesInstalledApp(app: Application, file: File, version: String): Boolean {
    val pm = app.packageManager
    val flags =
        if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES
    val apk = pm.getPackageArchiveInfo(file.path, flags) ?: return false
    val installed = pm.getPackageInfo(app.packageName, flags)
    fun PackageInfo.code() =
        if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
    val signers = installed.signers()
    return validUpgrade(
        app.packageName,
        BuildConfig.VERSION_NAME,
        installed.code(),
        version,
        apk.packageName,
        apk.versionName,
        apk.code(),
        signers.isNotEmpty() && apk.signers() == signers,
    )
}

internal fun validUpgrade(
    packageName: String,
    installedVersion: String,
    installedCode: Long,
    expectedVersion: String,
    archivePackage: String?,
    archiveVersion: String?,
    archiveCode: Long,
    sameSigners: Boolean,
): Boolean =
    sameSigners &&
        archivePackage == packageName &&
        archiveVersion == expectedVersion &&
        archiveCode > installedCode &&
        compareVersions(expectedVersion, installedVersion) > 0

internal fun downloadPayload(part: File, release: Release, job: Job, notify: (Int) -> Unit) {
    try {
        transfer("$RELEASES/assets/${release.assetId}", part, release, job, notify)
    } catch (e: IOException) {
        if (e is UpdateProblem && e.messageId == R.string.update_invalid) throw e
        job.ensureActive()
        notify(0)
        transfer(release.url, part, release, job, notify)
    }
}

private fun transfer(
    address: String,
    part: File,
    release: Release,
    job: Job,
    notify: (Int) -> Unit,
) {
    val digest = MessageDigest.getInstance("SHA-256")
    fetch(address, false) { http ->
        if (http.contentLengthLong >= 0 && http.contentLengthLong != release.bytes)
            throw UpdateProblem(R.string.update_invalid)
        http.inputStream.use { input ->
            part.outputStream().use { output ->
                val buf = ByteArray(32768)
                var total = 0L
                while (true) {
                    job.ensureActive()
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > release.bytes) throw UpdateProblem(R.string.update_invalid)
                    digest.update(buf, 0, n)
                    output.write(buf, 0, n)
                    notify((total * 100 / release.bytes).toInt())
                }
                if (total != release.bytes) throw UpdateProblem(R.string.update_invalid)
            }
        }
    }
    job.ensureActive()
    val hash = digest.digest().joinToString("") { "%02x".format(it) }
    if (hash != release.sha) throw UpdateProblem(R.string.update_invalid)
}

internal fun downloadVerified(
    app: Application,
    release: Release,
    job: Job,
    notify: (Int) -> Unit,
): File {
    val directory = File(app.cacheDir, "updates/verified")
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("cache")
    // A partial file is deliberately outside the FileProvider path.
    val part = File.createTempFile("download-", ".apk", directory.parentFile)
    val apk = File(directory, "Statix.apk")
    try {
        downloadPayload(part, release, job, notify)
        if (!matchesInstalledApp(app, part, release.version))
            throw UpdateProblem(R.string.update_invalid)
        job.ensureActive()
        if (!part.renameTo(apk)) throw IOException("rename")
        return apk
    } finally {
        part.delete()
    }
}

internal sealed interface UpdateStatus {
    data object Idle : UpdateStatus

    data object Checking : UpdateStatus

    data class Current(val remote: String) : UpdateStatus

    data class Available(val release: Release) : UpdateStatus

    data class Downloading(val percent: Int) : UpdateStatus

    data class Ready(val file: File) : UpdateStatus

    data class Failed(val error: Int) : UpdateStatus
}

internal class Updates(app: Application) : AndroidViewModel(app) {
    val state = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    private var task: Job? = null
    private var prompt = false

    fun consumePrompt(): Boolean = prompt.also { prompt = false }

    fun check() =
        runTask(UpdateStatus.Checking) {
            val release = latestRelease()
            if (compareVersions(release.version, BuildConfig.VERSION_NAME) > 0)
                UpdateStatus.Available(release)
            else UpdateStatus.Current(release.version)
        }

    fun download(release: Release) =
        runTask(UpdateStatus.Downloading(0)) { job ->
            val file =
                downloadVerified(getApplication(), release, job) { percent ->
                    if (job.isActive) state.value = UpdateStatus.Downloading(percent)
                }
            UpdateStatus.Ready(file)
        }

    fun cancel() {
        task?.cancel()
    }

    private fun runTask(initial: UpdateStatus, action: (Job) -> UpdateStatus) {
        if (task?.isCompleted == false) return
        prompt = false
        state.value = initial
        task =
            viewModelScope.launch {
                try {
                    val result =
                        withContext(Dispatchers.IO) { action(currentCoroutineContext().job) }
                    prompt = true
                    state.value = result
                } catch (e: CancellationException) {
                    state.value = UpdateStatus.Idle
                    throw e
                } catch (e: Exception) {
                    prompt = true
                    state.value =
                        UpdateStatus.Failed(
                            when (e) {
                                is UpdateProblem -> e.messageId
                                is IOException -> R.string.update_network
                                else -> R.string.update_invalid
                            }
                        )
                }
            }
    }
}

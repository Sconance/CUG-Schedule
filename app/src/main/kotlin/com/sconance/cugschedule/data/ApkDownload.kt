package com.sconance.cugschedule.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.*

internal fun trustedDownload(url: URL): Boolean = url.protocol == "https" && url.userInfo == null &&
    url.port in listOf(-1, 443) && url.host.lowercase() in setOf("github.com", "gitee.com", "foruda.gitee.com",
        "release-assets.githubusercontent.com", "objects.githubusercontent.com", "github-releases.githubusercontent.com")

internal suspend fun copyApk(input: InputStream, output: OutputStream, asset: ApkAsset, progress: (Int) -> Unit) {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(64 * 1024)
    var received = 0L
    var last = -1
    while (true) {
        currentCoroutineContext().ensureActive()
        val bytes = input.read(buffer)
        if (bytes < 0) break
        received += bytes
        require(received <= asset.size)
        hash.update(buffer, 0, bytes)
        output.write(buffer, 0, bytes)
        val percent = (received * 100 / asset.size).toInt()
        if (percent != last) { progress(percent); last = percent }
    }
    require(received == asset.size && hash.digest().joinToString("") { "%02x".format(it) } == asset.sha256)
}

private suspend fun transfer(asset: ApkAsset, target: File, progress: (Int) -> Unit) {
    var url = URL(asset.url)
    repeat(5) {
        currentCoroutineContext().ensureActive()
        require(trustedDownload(url))
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = 3000
            conn.readTimeout = 5000
            conn.setRequestProperty("Accept-Encoding", "identity")
            conn.setRequestProperty("User-Agent", "CUG-Schedule")
            when (conn.responseCode) {
                301, 302, 303, 307, 308 -> url = URL(url, requireNotNull(conn.getHeaderField("Location")))
                200 -> {
                    conn.inputStream.use { input ->
                        target.outputStream().use { copyApk(input, it, asset, progress) }
                    }
                    return
                }
                else -> throw java.io.IOException("Download failed")
            }
        } finally { conn.disconnect() }
    }
    throw java.io.IOException("Redirect limit")
}

@Suppress("DEPRECATION")
private fun PackageInfo.signers() = if (Build.VERSION.SDK_INT >= 28)
    signingInfo?.apkContentsSigners?.toSet().orEmpty() else signatures?.toSet().orEmpty()

@Suppress("DEPRECATION")
internal fun verifyPackage(context: Context, file: File, tag: String) {
    val pm = context.packageManager
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
    val installed = pm.getPackageInfo(context.packageName, flags)
    val apk = requireNotNull(pm.getPackageArchiveInfo(file.absolutePath, flags))
    require(apk.packageName == installed.packageName && apk.versionName == tag.removePrefix("v"))
    require(PackageInfoCompat.getLongVersionCode(apk) > PackageInfoCompat.getLongVersionCode(installed))
    require(apk.signers().isNotEmpty() && apk.signers() == installed.signers())
}

internal fun updateFolder(context: Context) = File(context.cacheDir, "updates")

internal suspend fun downloadUpdate(context: Context, release: Release, source: UpdateSource = UpdateSource.AUTO,
                                    onSite: (UpdateSource) -> Unit = {}, report: (Int) -> Unit): File {
    val asset = requireNotNull(release.apk)
    val dir = updateFolder(context)
    var pending: File? = null
    try {
        return withContext(Dispatchers.IO) {
            dir.mkdirs()
            val file = File.createTempFile("update-", ".apk", dir)
            pending = file
            for (site in source.sites()) {
                ensureActive()
                val url = if (site == UpdateSource.GITEE) "$MIRROR/releases/download/${release.tag}/CUG-Schedule-${release.tag}.apk" else asset.url
                onSite(site)
                report(0)
                try {
                    transfer(asset.copy(url = url), file, report)
                    break
                } catch (e: Exception) {
                    ensureActive()
                    if (e is CancellationException || site != UpdateSource.GITHUB || source != UpdateSource.AUTO) throw e
                    if (file.exists() && !file.delete()) throw e
                }
            }
            ensureActive()
            verifyPackage(context, file, release.tag)
            file
        }
    } catch (e: Exception) {
        withContext(NonCancellable + Dispatchers.IO) { pending?.delete() }
        throw e
    }
}

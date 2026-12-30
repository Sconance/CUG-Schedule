package com.sconance.cugschedule.data

import androidx.core.content.edit
import android.content.SharedPreferences
import org.json.JSONObject
import org.json.JSONArray
import com.sconance.cugschedule.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate

internal const val PROJECT_URL = "https://github.com/Sconance/CUG-Schedule"
private const val RELEASE_API = "https://api.github.com/repos/Sconance/CUG-Schedule/releases/latest"
private const val BETA_API = "https://api.github.com/repos/Sconance/CUG-Schedule/releases?per_page=20"
private const val SEMESTER_API = "https://raw.githubusercontent.com/Sconance/CUG-Schedule/main/config/semester.json"

internal data class SemesterDefault(val revision: Long, val start: LocalDate)
internal val bundledSemester = SemesterDefault(1, LocalDate.of(2026, 8, 31))
internal data class Release(val tag: String, val notes: String)

internal fun parseSemester(raw: String): SemesterDefault {
    val json = JSONObject(raw)
    val revision = json.get("revision").toString().toLong()
    val start = LocalDate.parse(json.getString("startDate"))
    require(revision > 0 && start.year in 2020..2100)
    return SemesterDefault(revision, start)
}

internal fun SharedPreferences.semesterDefault(): SemesterDefault =
    runCatching { parseSemester(getString("semester", null) ?: return bundledSemester) }
        .getOrNull()?.takeIf { it.revision > bundledSemester.revision } ?: bundledSemester

private val versionPattern = Regex("v?([0-9]+)[.]([0-9]+)[.]([0-9]+)(?:-beta[.]([0-9]+))?")

private fun versionParts(value: String): List<Int>? {
    val parts = versionPattern.matchEntire(value.trim())?.groupValues ?: return null
    return parts.drop(1).map { if (it.isEmpty()) Int.MAX_VALUE else it.toIntOrNull() ?: return null }
}

internal fun isNewerVersion(tag: String, installed: String): Boolean? {
    val a = versionParts(tag) ?: return null
    val b = versionParts(installed) ?: return null
    for (i in a.indices) if (a[i] != b[i]) return a[i] > b[i]
    return false
}

internal fun parseRelease(raw: String): Release? = readRelease(JSONObject(raw), false)

private fun readRelease(json: JSONObject, beta: Boolean): Release? {
    if (json.optBoolean("draft")) return null
    val tag = json.getString("tag_name").trim()
    val betaTag = "-beta." in tag
    if ((json.optBoolean("prerelease") && !betaTag) || (betaTag && !beta)) return null
    require(versionParts(tag) != null)
    return Release(tag, if (json.isNull("body")) "" else json.getString("body").trim().take(12000))
}

internal fun newestBetaOrStable(raw: String): Release? {
    val entries = JSONArray(raw)
    var best: Release? = null
    for (i in 0 until entries.length()) {
        val release = runCatching { readRelease(entries.getJSONObject(i), true) }.getOrNull() ?: continue
        if (best == null || isNewerVersion(release.tag, best.tag) == true) best = release
    }
    return best
}

// Fixed endpoints only. Config is data and cannot change the network destinations.
private fun get(url: String, limit: Int): String? {
    val conn = URL(url).openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 5500
        conn.readTimeout = 6500
        conn.instanceFollowRedirects = false
        conn.useCaches = false
        conn.setRequestProperty("User-Agent", "CUG-Schedule")
        val status = conn.responseCode
        if (status == 404 && url == RELEASE_API) return null
        check(status == 200)
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val data = StringBuilder()
            val buffer = CharArray(4096)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                require(data.length + count <= limit)
                data.append(buffer, 0, count)
            }
            data.toString()
        }
    } finally { conn.disconnect() }
}

internal fun latestRelease(): Release? =
    if ("-beta." in BuildConfig.VERSION_NAME) get(BETA_API, 1048576)?.let(::newestBetaOrStable)
    else get(RELEASE_API, 262144)?.let(::parseRelease)

internal fun refreshSemester(prefs: SharedPreferences): SemesterDefault {
    val raw = requireNotNull(get(SEMESTER_API, 4096))
    return prefs.acceptSemester(raw)
}

internal fun SharedPreferences.acceptSemester(raw: String): SemesterDefault {
    val prefs = this
    val next = parseSemester(raw)
    synchronized(prefs) {
        val current = prefs.semesterDefault()
        if (current.revision >= next.revision) return current
        prefs.edit { putString("semester", raw) }
        return next
    }
}

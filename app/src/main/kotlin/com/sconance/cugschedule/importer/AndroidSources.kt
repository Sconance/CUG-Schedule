package com.sconance.cugschedule.importer

import android.content.ContentResolver
import android.net.Uri
import com.sconance.cugschedule.contract.*
import java.io.ByteArrayOutputStream
import java.net.URI

internal fun schoolHost(raw: String?): String? {
    val uri = runCatching { URI(raw ?: return null) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    if (uri.scheme != "https" || uri.userInfo != null || uri.port !in listOf(-1, 443)) return null
    return host.takeIf { it == "cug.edu.cn" || it.endsWith(".cug.edu.cn") }
}

// Keep the original encoded path and SSO parameters. Never issue a cleartext request.
internal fun upgradeSchoolLink(raw: String): String? {
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    if (!uri.scheme.equals("http", true) || uri.userInfo != null || uri.port !in listOf(-1, 80)) return null
    val host = uri.host ?: return null
    val suffix = raw.substring(7 + (uri.rawAuthority ?: return null).length)
    return "https://$host$suffix".takeIf { schoolHost(it) != null }
}

class CalendarFile(private val resolver: ContentResolver, private val uri: Uri) : ScheduleSource {
    override fun parse(table: Timetable): ParsedSchedule {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) throw ImportError("请用系统文件选择器打开日历")
        val input = resolver.openInputStream(uri) ?: throw ImportError("日历无法读取")
        val text = input.use {
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                if (bytes.size() + n > MAX_BYTES) throw ImportError("请选择不超过 2 MiB 的日历")
                bytes.write(buffer, 0, n)
            }
            bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
        }
        return IcsSource(text).parse(table)
    }
}

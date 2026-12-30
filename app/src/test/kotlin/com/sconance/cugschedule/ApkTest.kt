package com.sconance.cugschedule

import com.sconance.cugschedule.data.*
import java.io.ByteArrayOutputStream
import java.net.URL
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ApkTest {
    private val digest = "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
    private val name = "CUG-Schedule-v1.0.0.apk"
    private val url = "$PROJECT_URL/releases/download/v1.0.0/$name"
    private val raw = """{"tag_name":"v1.0.0","assets":[{"name":"$name","size":3,"state":"uploaded",
        "digest":"sha256:$digest","browser_download_url":"$url"}]}"""

    @Test fun onlyUploadedMatchingAssets() {
        assertEquals(ApkAsset(url, 3, digest), parseRelease(raw)?.apk)
        for (bad in listOf(raw.replace("uploaded","open"), raw.replace(digest,""), raw.replace(name,"unknown.apk"),
            raw.replace(url, "https://example.org/$name"), raw.replace(":3,",":999999999,"))) {
            assertNull(parseRelease(bad)?.apk)
        }
    }

    @Test fun secureRedirectsOnly() {
        assertTrue(trustedDownload(URL("https://release-assets.githubusercontent.com/a?token=123")))
        for (bad in listOf("http://github.com/a", "https://github.com.example.com/a",
            "https://github.com:8000/a", "https://user@github.com/a")) assertFalse(trustedDownload(URL(bad)))
    }

    @Test fun checksumProgressAndTruncation() = runBlocking {
        val out = ByteArrayOutputStream()
        val asset = requireNotNull(parseRelease(raw)?.apk)
        var progress = 0
        copyApk("abc".byteInputStream(), out, asset) { progress = it }
        assertEquals(100, progress)
        assertEquals("abc", out.toString())
        for (body in listOf("abcx","xyz","ab")) {
            assertTrue(runCatching { copyApk(body.byteInputStream(), out, asset) {} }.isFailure)
        }
    }
}

package com.sconance.cugschedule

import androidx.test.platform.app.InstrumentationRegistry
import androidx.core.content.FileProvider
import com.sconance.cugschedule.data.*
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class ApkDeviceTest {
    @Test fun sameVersionAndDamagedArchiveAreRejected() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = updateFolder(context).apply { mkdirs() }
        val file = File.createTempFile("archive-", ".apk", dir)
        try {
            File(context.applicationInfo.sourceDir).copyTo(file, overwrite = true)
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
            assertEquals("application/vnd.android.package-archive", context.contentResolver.getType(uri))
            assertTrue(runCatching { verifyPackage(context, file, "v" + BuildConfig.VERSION_NAME) }.isFailure)
            file.writeText("not an archive")
            assertTrue(runCatching { verifyPackage(context, file, "v99.0.0") }.isFailure)
        } finally { file.delete() }
    }
}

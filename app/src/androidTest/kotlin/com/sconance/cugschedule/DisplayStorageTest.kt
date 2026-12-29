package com.sconance.cugschedule

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sconance.cugschedule.ui.*
import org.junit.Assert.assertEquals
import org.junit.Test

class DisplayStorageTest {
    @Test fun reloadAndResetAreIndependentPerTable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        fun prefs(id: String) = context.getSharedPreferences("test-display-$id", 0)
        val custom = DisplayOptions(17, 88, false, true, true, false, false,
            background = 123, colors = mapOf("a" to 456), showExams = false)
        custom.save(prefs("one"))
        DisplayOptions(photo = "content://sample").save(prefs("two"))
        assertEquals(custom, prefs("one").options())
        DisplayOptions().save(prefs("one"))
        assertEquals(DisplayOptions(), prefs("one").options())
        assertEquals("content://sample", prefs("two").options().photo)
    }
}

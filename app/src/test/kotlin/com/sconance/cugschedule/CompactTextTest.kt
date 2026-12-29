package com.sconance.cugschedule
import com.sconance.cugschedule.ui.denseTimeFont
import org.junit.Assert.*
import org.junit.Test
class CompactTextTest {
    @Test fun fullWidthAndCompactWidthsHaveReadableTimeOrHideIt() {
        assertEquals(11f, denseTimeFont(50f,1f,11f)!!,.001f)
        val compact = denseTimeFont(34f,1.25f,11f)!!
        assertTrue(compact < 11f && compact >= 7f)
        assertNull(denseTimeFont(14f,1.25f,11f))
    }
}

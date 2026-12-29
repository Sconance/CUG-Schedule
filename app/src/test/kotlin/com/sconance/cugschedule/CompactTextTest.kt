package com.sconance.cugschedule
import com.sconance.cugschedule.ui.*
import com.sconance.cugschedule.contract.*
import org.junit.Assert.*
import org.junit.Test
class CompactTextTest {
    @Test fun fourCharacterNamesAvoidSingleCharacterLastLine() {
        assertEquals("高等\n数学", balancedName("高等数学", 39f, 12f))
        assertEquals("高等数学", balancedName("高等数学", 52f, 12f))
        assertEquals("Java", balancedName("Java", 39f, 12f))
    }

    @Test fun sameNamedClassesShareManualChoiceRegardlessOfTeacher() {
        val courses = (1..12).map { Course(it.toString(), CourseDraft("实验", emptyList(), teacher = "老师" + it)) }
        val options = DisplayOptions(colors = mapOf("5" to 0xff123456.toInt()))
        val resolved = options.resolved(courses)
        assertEquals(12, resolved.colors.size)
        assertEquals(setOf(0xff123456.toInt()), resolved.colors.values.toSet())
        assertEquals(0xff123456.toInt(), resolved.colors["5"])
        assertEquals(1, options.colors.size)
        assertEquals(resolved.colors, options.resolved(courses).colors)
    }

    @Test fun fullWidthAndCompactWidthsHaveReadableTimeOrHideIt() {
        assertEquals(11f, denseTimeFont(50f,1f,11f)!!,.001f)
        val compact = denseTimeFont(34f,1.25f,11f)!!
        assertTrue(compact < 11f && compact >= 7f)
        assertNull(denseTimeFont(14f,1.25f,11f))
    }
}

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

    @Test fun recoloringDoesNotShiftUnrelatedCourses() {
        val courses = (1..5).map { Course(it.toString(), CourseDraft("课程" + it, emptyList())) }
        val original = DisplayOptions().resolved(courses).colors
        val changed = DisplayOptions(colors = mapOf("1" to 0xff123456.toInt())).resolved(courses).colors
        assertEquals(original - "1", changed - "1")
        val collision = DisplayOptions(colors = mapOf("1" to original.getValue("2"))).resolved(courses).colors
        assertEquals(5, collision.values.toSet().size)
        assertEquals(original - "1" - "2", collision - "1" - "2")
    }

    @Test fun largePaletteKeepsManualColorsAndUniqueAutomaticSlots() {
        val courses = (1..100).map { Course(it.toString(), CourseDraft("课" + it, emptyList())) }
        val original = DisplayOptions().resolved(courses).colors
        assertEquals(100, original.values.distinct().size)
        assertEquals(original, DisplayOptions().resolved(courses).colors)
        val manual = original.getValue("13")
        val updated = DisplayOptions(colors = mapOf("1" to manual)).resolved(courses).colors
        assertEquals(100, updated.values.distinct().size)
        assertEquals(manual, updated["1"])
        assertEquals(original - "1" - "13", updated - "1" - "13")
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

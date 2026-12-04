package hu.filctoll

import hu.filctoll.data.CourseType
import hu.filctoll.data.CourseType.LAB
import hu.filctoll.data.CourseType.LECTURE
import hu.filctoll.data.CourseType.OTHER
import hu.filctoll.data.CourseType.PRACTICE
import org.junit.Assert.assertEquals
import org.junit.Test

class CourseTypeTest {
    @Test
    fun neptunCourseCodes() {
        val cases = mapOf(
            "A programozás alapjai 1 (E1)" to LECTURE,
            "A programozás alapjai 1 (G07)" to PRACTICE,
            "A programozás alapjai 1 (L07)" to LAB,
            "Bevezetés a számításelméletbe 1 (1)" to LECTURE,
            "Bevezetés a számításelméletbe 1 (17)" to PRACTICE,
            "Analízis 1 informatikusoknak (A1)" to LECTURE,
            "Analízis 1 informatikusoknak (A07)" to PRACTICE,
            "Digitális technika (E)" to LECTURE,
            "Digitális technika (G07)" to PRACTICE,
            "Digitális technika (L07)" to LAB,
            "Fizika alapismeretek (IA0)" to LECTURE,
            "Fizika alapismeretek (IA07)" to PRACTICE,
            "Villamos alapismeretek (5_EM_A)" to LECTURE,
            "Villamos alapismeretek (5_LM_3)" to LAB,
            "Tanköri foglalkozás 1 (I07)" to OTHER,
        )
        cases.forEach { (title, type) -> assertEquals(title, type, CourseType.detect(title)) }
    }

    @Test
    fun keywordsAndFallback() {
        assertEquals(LAB, CourseType.detect("Mérés labor 1"))
        assertEquals(PRACTICE, CourseType.detect("Matek gyak"))
        assertEquals(LECTURE, CourseType.detect("Fizika előadás"))
        assertEquals(OTHER, CourseType.detect("Edzés"))
    }
}

package ru.school.timetable.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OemPolicyTest {

    @Test
    fun `aggressive brands are detected by manufacturer or brand case-insensitively`() {
        assertTrue(isAggressiveOemBrand("Xiaomi", "Redmi"))
        assertTrue(isAggressiveOemBrand("vivo", "iQOO"))
        assertTrue(isAggressiveOemBrand("HUAWEI", "HONOR"))
        assertTrue(isAggressiveOemBrand("unknown", "Poco"))
        assertTrue(isAggressiveOemBrand("OPPO", null))
    }

    @Test
    fun `clean brands and blank values are not aggressive`() {
        assertFalse(isAggressiveOemBrand("Google", "google"))
        assertFalse(isAggressiveOemBrand("samsung", "samsung"))
        assertFalse(isAggressiveOemBrand(null, null))
        assertFalse(isAggressiveOemBrand("", ""))
    }
}

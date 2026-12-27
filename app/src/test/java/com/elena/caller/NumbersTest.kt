package com.elena.caller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NumbersTest {
    @Test
    fun sameNumberInEveryFormHasOneKey() {
        listOf("0358914744", "03-5891 4744", "+60358914744", "+60 3-5891 4744").forEach {
            assertEquals("+60358914744", Numbers.key(it))
        }
    }

    @Test
    fun malaysianMobile() {
        val n = Numbers.describe("0123456789")
        assertEquals("+60123456789", n.key)
        assertEquals("Mobile", n.type)
        assertFalse(n.foreign)
    }

    @Test
    fun areas() {
        assertEquals("KL / Selangor / Putrajaya", Numbers.describe("0358914744").place)
        assertEquals("Johor", Numbers.describe("072257000").place)
        assertEquals("Sabah", Numbers.describe("088254767").place)
    }

    @Test
    fun overseas() {
        val n = Numbers.describe("+442079460958")
        assertTrue(n.foreign)
        assertEquals("United Kingdom", n.place)
    }

    @Test
    fun shortCodesAndTollFree() {
        assertEquals("15454", Numbers.key("15454"))
        assertEquals("997", Numbers.key("997"))
        assertEquals("Toll-free line", Numbers.describe("1800880000").type)
        assertEquals(Numbers.key("1300-88-5465"), Numbers.key("1300885465"))
    }

    @Test
    fun junkDoesNotCrash() {
        listOf("", "abc", "+", "*100#").forEach { Numbers.describe(it) }
    }
}

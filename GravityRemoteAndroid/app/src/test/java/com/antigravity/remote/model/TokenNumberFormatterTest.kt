package com.antigravity.remote.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TokenNumberFormatterTest {
    @Test
    fun formatsChineseLargeNumbersAccurately() {
        assertEquals("850", TokenNumberFormatter.chinese(850))
        assertEquals("1,250", TokenNumberFormatter.chinese(1250))
        assertEquals("2.5万", TokenNumberFormatter.chinese(25_000))
        assertEquals("125万", TokenNumberFormatter.chinese(1_250_000))
        assertEquals("3500万", TokenNumberFormatter.chinese(35_000_000))
        assertEquals("1亿", TokenNumberFormatter.chinese(99_995_000))
        assertEquals("1.25亿", TokenNumberFormatter.chinese(125_000_000))
        assertEquals("12.5亿", TokenNumberFormatter.chinese(1_250_000_000L))
    }

    @Test
    fun formatsAxisLabelsCompactly() {
        assertEquals("0", TokenNumberFormatter.axisLabel(0))
        assertEquals("5万", TokenNumberFormatter.axisLabel(50_000))
        assertEquals("2000万", TokenNumberFormatter.axisLabel(20_000_000))
        assertEquals("1.5亿", TokenNumberFormatter.axisLabel(150_000_000))
    }
}

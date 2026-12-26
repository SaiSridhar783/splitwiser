package com.splitwiseclone

import com.splitwiseclone.bridge.MoneyFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyFormatterTest {

    @Test
    fun minorUnitDigits_handlesZeroTwoAndThreeDecimalCurrencies() {
        assertEquals(2, MoneyFormatter.minorUnitDigits("USD"))
        assertEquals(2, MoneyFormatter.minorUnitDigits("inr"))
        assertEquals(2, MoneyFormatter.minorUnitDigits(" EUR "))
        assertEquals(0, MoneyFormatter.minorUnitDigits("JPY"))
        assertEquals(0, MoneyFormatter.minorUnitDigits("KRW"))
        assertEquals(0, MoneyFormatter.minorUnitDigits("VND"))
        assertEquals(3, MoneyFormatter.minorUnitDigits("KWD"))
        assertEquals(3, MoneyFormatter.minorUnitDigits("BHD"))
        assertEquals(3, MoneyFormatter.minorUnitDigits("OMR"))
    }

    @Test
    fun format_standardAndEdgeCases() {
        assertEquals("$12.50", MoneyFormatter.format(1250L, "USD"))
        assertEquals("$1,234.56", MoneyFormatter.format(123456L, "USD"))
        assertEquals("-$12.50", MoneyFormatter.format(-1250L, "USD"))
        assertEquals("+$12.50", MoneyFormatter.format(1250L, "USD", showPlusSign = true))
        assertEquals("$12.50", MoneyFormatter.format(-1250L, "USD", absolute = true))
        assertEquals("$0.00", MoneyFormatter.format(0L, "USD", showPlusSign = true))
        assertEquals("₹1,500.00", MoneyFormatter.format(150000L, "INR"))
        assertEquals("¥500", MoneyFormatter.format(500L, "JPY"))
        assertEquals("-¥1,200", MoneyFormatter.format(-1200L, "JPY"))
        assertEquals("KD 1.250", MoneyFormatter.format(1250L, "KWD"))
        assertEquals("-$92,233,720,368,547,758.08", MoneyFormatter.format(Long.MIN_VALUE, "USD"))
    }

    @Test
    fun toPlainDecimal_preservesExactMinorUnitScale() {
        assertEquals("12.34", MoneyFormatter.toPlainDecimal(1234L, "USD"))
        assertEquals("-0.05", MoneyFormatter.toPlainDecimal(-5L, "USD"))
        assertEquals("500", MoneyFormatter.toPlainDecimal(500L, "JPY"))
        assertEquals("1.250", MoneyFormatter.toPlainDecimal(1250L, "KWD"))
    }

    @Test
    fun parseToMinorUnits_validatesCommasWhitespaceRoundingAndErrors() {
        assertEquals(1250L, MoneyFormatter.parseToMinorUnits("12.50", "USD"))
        assertEquals(123456L, MoneyFormatter.parseToMinorUnits(" 1,234.56 ", "USD"))
        assertEquals(1251L, MoneyFormatter.parseToMinorUnits("12.505", "USD"))
        assertEquals(500L, MoneyFormatter.parseToMinorUnits("500", "JPY"))
        assertEquals(1250L, MoneyFormatter.parseToMinorUnits("1.25", "KWD"))
        assertEquals(-300L, MoneyFormatter.parseToMinorUnits("-3.00", "USD"))

        assertNull(MoneyFormatter.parseToMinorUnits("", "USD"))
        assertNull(MoneyFormatter.parseToMinorUnits("   ", "USD"))
        assertNull(MoneyFormatter.parseToMinorUnits("abc", "USD"))
        assertNull(MoneyFormatter.parseToMinorUnits("9999999999999999999999.99", "USD"))
    }
}

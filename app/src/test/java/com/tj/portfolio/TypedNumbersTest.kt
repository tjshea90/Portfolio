package com.tj.portfolio

import com.tj.portfolio.domain.Fees
import com.tj.portfolio.net.Claude
import com.tj.portfolio.ui.PositionFields
import com.tj.portfolio.util.Fmt
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** F7: a number or a date is read whole, or not at all. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TypedNumbersTest {
    @Test fun numbersAreReadWholeOrNotAtAll() {
        mapOf(
            "227.44" to 227.44, "$1,364.64" to 1364.64, "-10" to -10.0, "+3" to 3.0, "(12.50)" to -12.5, "(\$12.50)" to -12.5,
            "1e6" to 1_000_000.0, "2.5E-2" to 0.025, ".5" to 0.5, "7." to 7.0, " 1 234 " to 1234.0,
            "1234.56 USD" to 1234.56, "US$682.32" to 682.32, "12 sh" to 12.0, "3 shares" to 3.0
        ).forEach { (t, v) -> assertEquals(t, v, Fmt.number(t)!!, 1e-9) }
        listOf("", "abc", "12o", "1.2.3", "--5", "3/4", "1e999", "10-20", "NaN", "0x10").forEach { assertNull(it, Fmt.number(it)) }
    }

    @Test fun anImportedNumberIsUnsignedAndZeroWhenUnreadable() {
        val o = JSONObject("""{"a":"1e6","b":-10,"c":"-10","d":"3 or 4","e":null}""")
        assertEquals(1_000_000.0, Claude.importNumber(o, "a"), 0.0)
        assertEquals(10.0, Claude.importNumber(o, "b"), 0.0)
        assertEquals(10.0, Claude.importNumber(o, "c"), 0.0)
        assertEquals(0.0, Claude.importNumber(o, "d"), 0.0)
        assertEquals(0.0, Claude.importNumber(o, "e"), 0.0)
    }

    @Test fun aDateIsTheWholeTextButAClockTimeMayFollowIt() {
        val d = Fmt.parseDate("2026-09-15")
        assertNotNull(d)
        listOf("2026-09-15T14:30:00Z", "2026-09-15 14:30", "2026-09-15 2:30 PM", "09/15/2026", "9/15/2026", "09/15/26",
            "Sep 15, 2026", "Sep 15 2026", "09/15/2026 10:30 AM", "Sep 15, 2026, 10:30 AM").forEach { assertEquals(it, d, Fmt.parseDate(it)) }
        listOf("2026-09-15xyz", "2026-09-150", "2026-02-30", "09/15/2026abc", "Sep 15", "").forEach { assertNull(it, Fmt.parseDate(it)) }
    }

    @Test fun aTypoInThePositionEditorBlocksSaveInsteadOfClearing() {
        assertNotNull(PositionFields.problem("12o", "10", "5", "5"))
        assertNotNull(PositionFields.problem("10", "10", "-5", "5"))
        assertNotNull(PositionFields.problem("0", "10", "5", "5"))
        assertNull(PositionFields.problem("", "10", "1,234.5", "5"))
        assertNull(PositionFields.problem("10", "10", "5", "5"))
    }

    @Test fun aBuyWithNoPriceIsNotFlaggedForItsFee() {
        assertFalse(Fees.buyFeeLooksWrong("BUY", 10.0, 0.0, 4.95))
        assertTrue(Fees.buyFeeLooksWrong("BUY", 10.0, 100.0, 4.95))
    }
}

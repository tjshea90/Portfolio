package com.tj.portfolio

import com.tj.portfolio.data.Consensus
import com.tj.portfolio.data.EtfRow
import com.tj.portfolio.data.Fundamentals
import com.tj.portfolio.data.RatingTrend
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.domain.DivEvent
import com.tj.portfolio.domain.DivHeld
import com.tj.portfolio.domain.DivInput
import com.tj.portfolio.domain.DivStatus
import com.tj.portfolio.domain.Dividends
import com.tj.portfolio.net.DayTradingEval
import com.tj.portfolio.net.EarningsFeed
import com.tj.portfolio.net.EarningsOutlook
import com.tj.portfolio.net.EtfScore
import com.tj.portfolio.net.Form4
import com.tj.portfolio.net.HoldingsFeed
import com.tj.portfolio.net.RatingRecency
import com.tj.portfolio.net.Relevance
import com.tj.portfolio.net.ResearchScore
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** The work order of 2026-12-30, F12 to F17: the engine and parser fixes, one test per fault. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkOrder1230Test {
    private val today = LocalDate.of(2026, 10, 22)
    private val et = ZoneId.of("America/New_York")
    private fun ms(d: LocalDate, h: Int = 12) = d.atTime(h, 0).atZone(et).toInstant().toEpochMilli()
    private fun buy(d: LocalDate) =
        Txn(id = 1, type = TxnType.BUY, symbol = "A", quantity = 100.0, price = 10.0, amount = -1000.0, date = ms(d))
    private fun div(id: Long, d: LocalDate, amt: Double) =
        Txn(id = id, type = TxnType.DIVIDEND, symbol = "A", amount = amt, date = ms(d))

    // ---- F12

    @Test fun `a payment with 30 percent withheld is counted once`() {
        val ex = LocalDate.of(2026, 9, 10)
        val events = listOf(DivEvent(ex.minusMonths(3), 1.0), DivEvent(ex, 1.0))
        val txns = listOf(buy(LocalDate.of(2026, 1, 5)), div(2, ex.minusMonths(3).plusDays(20), 70.0), div(3, ex.plusDays(20), 70.0))
        val r = Dividends.build(today, txns, listOf(DivHeld("A", 100.0, 1000.0)), listOf(DivInput("A", history = events)))
        assertEquals(2, r.past.size)
        assertTrue(r.past.all { it.status == DivStatus.RECEIVED && it.exDate != null })
        assertEquals(140.0, r.totalPaid, 1e-9)
    }

    @Test fun `a weekly payer has a year of weeks ahead and a quarterly one four payments`() {
        fun ahead(gapDays: Long): Int {
            val events = (1..12).map { DivEvent(today.minusDays(gapDays * (13 - it) - 3), 0.1) }
            return Dividends.build(today, listOf(buy(LocalDate.of(2020, 1, 6))), listOf(DivHeld("A", 100.0, 1000.0)),
                listOf(DivInput("A", history = events))).upcoming.count { it.status == DivStatus.PROJECTED }
        }
        assertTrue("weekly: ${ahead(7)}", ahead(7) in 50..53)
        assertTrue("quarterly: ${ahead(91)}", ahead(91) in 3..5)
    }

    // ---- F13

    @Test fun `a filing cut off in transfer is told apart from one that is not a form 4`() {
        assertTrue(Form4.isCutOff("<x><ownershipDocument><documentType>4</documentType>"))
        assertFalse(Form4.isCutOff("<ownershipDocument></ownershipDocument>"))
        assertFalse(Form4.isCutOff("<html>424B5</html>"))
    }

    private fun planned(note: String, shares: String = "1000") = Form4.parse("ZZZ", "acc", "u", 1L, """
        <ownershipDocument><documentType>4</documentType><issuer><issuerTradingSymbol>ZZZ</issuerTradingSymbol></issuer>
        <reportingOwner><reportingOwnerId><rptOwnerName>DOE JANE</rptOwnerName></reportingOwnerId></reportingOwner>
        <nonDerivativeTable><nonDerivativeTransaction><transactionDate><value>2026-09-01</value></transactionDate>
        <transactionCoding><transactionCode>S</transactionCode></transactionCoding><transactionAmounts>
        <transactionShares><value>$shares</value></transactionShares><transactionPricePerShare><value>10</value></transactionPricePerShare>
        <transactionAcquiredDisposedCode><value>D</value></transactionAcquiredDisposedCode></transactionAmounts>
        </nonDerivativeTransaction></nonDerivativeTable><footnotes><footnote id="F1">$note</footnote></footnotes></ownershipDocument>""")!!

    @Test fun `a footnote that denies a plan is not a plan`() {
        assertFalse(planned("This transaction was not effected pursuant to a Rule 10b5-1 trading plan.").planned)
        assertTrue(planned("Not a gift. Sold pursuant to a Rule 10b5-1 trading plan.").planned)
        assertEquals(0.0, planned("x", "Infinity").trades.single().shares, 0.0)
    }

    @Test fun `a suffix stays behind the surname`() {
        assertEquals("John Smith III", Form4.personName("SMITH JOHN III"))
        assertEquals("Robert A Jones Jr", Form4.personName("Jones Robert A Jr"))
        assertEquals("Mary Doe Sr.", Form4.personName("Doe Mary Sr."))
    }

    // ---- F14

    @Test fun `an evening report is measured from that day's own close`() {
        val day = LocalDate.of(2026, 10, 20)
        val ts = org.json.JSONArray(listOf(-1L, 0L, 1L).map { ms(day.plusDays(it), 10) / 1000 })
        val closes = org.json.JSONArray(listOf(100.0, 110.0, 121.0))
        assertEquals(10.0, EarningsFeed.reaction(ts, closes, ms(day, 17))!!, 1e-9)
        assertEquals(21.0, EarningsFeed.reaction(ts, closes, ms(day, 8))!!, 1e-9)
    }

    @Test fun `a move out of a loss prints no growth rate`() {
        val e = com.tj.portfolio.data.EarningsEstimate(period = "0q", epsAvg = 0.2, epsYearAgo = -0.1)
        val r = EarningsOutlook.evaluate(EarningsOutlook.Input(price = 10.0, estimates = listOf(e), now = ms(today)))
        val line = r.reasons.first { it.label == "Expected growth" }.detail
        assertTrue(line, line.contains("from a loss a year ago") && !line.contains("%"))
    }

    // ---- F15

    @Test fun `an ultra fund on short-term futures is leveraged and short bond funds are not`() {
        assertTrue(EtfScore.isLeveragedOrInverse("ProShares Ultra VIX Short-Term Futures ETF", "UVXY"))
        assertTrue(EtfScore.isLeveragedOrInverse("ProShares Ultra QQQ", "QLD"))
        listOf("iShares Ultra Short-Term Bond Active ETF", "JPMorgan Ultra-Short Income ETF", "Vanguard Short-Term Bond ETF",
            "Vanguard Ultra-Short Treasury ETF").forEach { assertFalse(it, EtfScore.isLeveragedOrInverse(it, "X")) }
    }

    @Test fun `a quote far from the price is no spread`() {
        val r = EtfRow(symbol = "A", name = "A", price = 100.0, bid = 80.0, ask = 80.1)
        assertEquals(-1.0, r.spreadPct, 0.0)
        assertTrue(r.copy(bid = 99.99, ask = 100.01).spreadPct in 0.0..0.1)
    }

    @Test fun `a target fills votes that came without one`() {
        fun f(c: Consensus) = Fundamentals(symbol = "A", consensus = c)
        val m = Fundamentals.merge(f(Consensus(mean = 2.0, buy = 9)), f(Consensus(targetMean = 50.0, buy = 1))).consensus!!
        assertEquals(50.0, m.targetMean, 0.0)
        assertEquals(9, m.buy)
    }

    @Test fun `a reduced fund answer does not say its returns were checked`() {
        val top = """"topHoldings":{"holdings":[]},"quoteType":{"quoteType":"ETF"}"""
        assertFalse(HoldingsFeed.parse("A", JSONObject("{$top}"), full = false).performanceChecked)
        assertTrue(HoldingsFeed.parse("A", JSONObject("""{$top,"fundPerformance":{}}""")).performanceChecked)
        // The full question answered without the part is an answer: not asked again on every use.
        assertTrue(HoldingsFeed.parse("A", JSONObject("{$top}")).performanceChecked)
    }

    // ---- F16

    @Test fun `no month to compare with is unknown, not a change`() {
        assertEquals(-1, RatingRecency.monthsWithoutObservedChange(listOf(RatingTrend(period = "0m", buy = 5))))
    }

    @Test fun `a one letter mark does not match a longer ticker, and the name counts wherever it stands`() {
        assertFalse(Relevance.matches("Retailers rally NYSE:FIVE", "", "F", ""))
        assertTrue(Relevance.matches("Carmaker rallies NYSE:F, peers follow", "", "F", ""))
        assertTrue(Relevance.matches("An orchard of apple trees near the Apple campus", "", "AAPL", "Apple Inc."))
    }

    @Test fun `comments are not called mentions`() {
        val r = ResearchScore.trending(ResearchScore.TrendInput("A", comments = 210), 210, 0)
        assertTrue(r.reasons.toString(), r.reasons.contains("210 r/wallstreetbets comments today"))
        assertTrue(r.reasons.none { it.startsWith("Mentions up") })
    }

    // ---- F17

    @Test fun `bad bars and days that do not exist are refused`() {
        fun bar(h: Double, l: Double) = DayTradingEval.IntradayBar(1L, h, l, 10.0, 10.0)
        val blob = DayTradingEval.encodeBars(listOf(bar(11.0, 9.0), bar(9.0, 11.0)))
        assertEquals(1, DayTradingEval.decodeBars(blob).size)
        assertNull(DayTradingEval.sessionBoundsMs("20260230"))
        assertTrue(DayTradingEval.sessionBoundsMs("20260227") != null)
    }
}

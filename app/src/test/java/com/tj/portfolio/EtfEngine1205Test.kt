package com.tj.portfolio

import com.tj.portfolio.data.EtfHoldingsBrief
import com.tj.portfolio.data.EtfPillars
import com.tj.portfolio.data.EtfRow
import com.tj.portfolio.data.EtfStats
import com.tj.portfolio.data.FundHolding
import com.tj.portfolio.data.FundHoldings
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.data.ResearchSet
import com.tj.portfolio.data.EtfFacts
import com.tj.portfolio.data.SectorWeight
import com.tj.portfolio.net.EtfHistory
import com.tj.portfolio.net.EtfScore
import org.json.JSONArray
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
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin

/**
 * THE 2026-12-05 ETF RANKING ENGINE - five years of weekly prices ([EtfHistory]) and the seven
 * pillar score built on them ([EtfScore.deep]). Tj asked for "the best etfs to buy based on
 * strongest chances of profitability if I were to buy it that day and hold it"; these pin the
 * arithmetic that answers it:
 *
 *  - the one-year-hold record really is "every week you could have bought it, did a year
 *    later pay, and did it beat T-bills" - against the MEASURED T-bill rate when there is one;
 *  - a fund's yield is added back to its price (weekly closes carry no dividends), capped;
 *  - a T-bill fund cannot top the list on steadiness alone, because the score asks whether a
 *    hold beat CASH, not merely whether it was positive;
 *  - nothing unmeasured is scored as zero-but-known: no history, no consistency points and the
 *    card says so; unread holdings are "not checked".
 *
 * Series are synthetic and exact (continuous growth on a weekly grid), so every expected value
 * below is worked out from the definition rather than copied from the code's own output.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EtfEngine1205Test {

    private val day = 86_400_000L
    private val week = 7 * day
    private val year = 31_557_600_000L
    private val t0 = 1_600_000_000_000L   // September 2020

    /** n weekly points from [t0], close = f(yearsSinceStart, index). */
    private fun series(sym: String, n: Int, f: (Double, Int) -> Double): EtfHistory.Weekly {
        val t = LongArray(n) { t0 + it * week }
        val c = DoubleArray(n) { f((t[it] - t0).toDouble() / year, it) }
        return EtfHistory.Weekly(sym, t, c)
    }

    /** Continuous growth at [pct] a year - the one-year return is exactly pct (365.25 days). */
    private fun growth(pct: Double, years: Double) = 100.0 * exp(ln(1.0 + pct / 100.0) * years)

    private val fiveAndAHalfYears = 287   // weekly points

    // ================================================================== EtfHistory.parse

    private fun sparkResult(sym: String, secs: List<Long>, closes: List<Any?>): JSONObject =
        JSONObject().apply {
            put("symbol", sym)
            put("response", JSONArray().put(JSONObject().apply {
                put("timestamp", JSONArray(secs))
                put("indicators", JSONObject().put("quote", JSONArray().put(JSONObject().apply {
                    put("close", JSONArray().also { a -> closes.forEach { a.put(it ?: JSONObject.NULL) } })
                })))
            }))
        }

    @Test fun `spark parse keeps real closes, folds the now point in, and drops short series`() {
        val start = t0 / 1000L
        val secs = (0 until 31).map { start + it * 7 * 86_400L } + (start + 30 * 7 * 86_400L + 2 * 86_400L)
        val closes: List<Any?> = (0 until 32).map { i ->
            when (i) {
                5 -> null          // a hole in the series
                9 -> 0.0           // a fund price can never be zero
                31 -> 999.0        // the "now" point two days after the last weekly bar
                else -> 100.0 + i
            }
        }
        val irxSecs = (0 until 30).map { start + it * 7 * 86_400L }
        val irx: List<Any?> = (0 until 30).map { if (it == 3) 0.0 else 4.5 }
        val body = JSONObject().put("spark", JSONObject().put("result", JSONArray()
            .put(sparkResult("VOO", secs, closes))
            .put(sparkResult("NEW", secs.take(10), closes.take(10)))
            .put(sparkResult("^IRX", irxSecs, irx))
        )).toString()

        val got = EtfHistory.parse(body)
        val voo = got["VOO"]
        assertNotNull(voo)
        // 32 points - the null - the zero - the folded "now" point.
        assertEquals(29, voo!!.size)
        assertEquals("the later 'now' point replaces the last weekly close", 999.0, voo.c.last(), 0.0)
        assertEquals(secs.last() * 1000L, voo.t.last())
        assertTrue("timestamps strictly rise", (1 until voo.size).all { voo.t[it] > voo.t[it - 1] })
        assertNull("ten points are not a record", got["NEW"])
        // A T-bill YIELD of 0.0 is real (2020-21), not a missing price.
        assertEquals(30, got[EtfHistory.CASH_SYMBOL]!!.size)
    }

    // ================================================================== EtfHistory.stats

    @Test fun `a steady 10 percent fund - every one-year hold paid and beat cash`() {
        val w = series("UP", fiveAndAHalfYears) { y, _ -> growth(10.0, y) }
        val s = EtfHistory.stats(w, yieldPct = 0.0, cash = EtfHistory.Cash.of(null))!!
        assertEquals(10.0, s.cagr5Pct!!, 0.01)
        assertEquals(10.0, s.cagr3Pct!!, 0.01)
        assertEquals(100.0, s.profitablePct, 0.0)
        assertEquals("3% fallback cash is beaten by 10%", 100.0, s.beatCashPct, 0.0)
        assertTrue("a whole record of holds, not an anecdote", s.hasHoldRecord && s.holds > 200)
        assertEquals(0.0, s.maxDrawdownPct, 1e-9)
        assertEquals(0.0, s.drawdownNowPct, 1e-9)
        assertTrue("no wobble, no volatility: ${s.volPct}", s.volPct < 0.01)
        // 12-1 momentum spans about eleven months of 10%/yr.
        assertTrue("12-1 momentum ${s.mom12Pct}", s.mom12Pct!! in 8.0..9.5)
        assertFalse("no T-bill series was given", s.cashMeasured)
        assertEquals(EtfHistory.FALLBACK_CASH_PCT, s.cashAvgPct, 0.01)
    }

    @Test fun `beating cash is judged against the measured T-bill rate`() {
        val fund = series("SAFE", fiveAndAHalfYears) { y, _ -> growth(3.0, y) }
        val highRates = EtfHistory.Cash.of(series("^IRX", fiveAndAHalfYears) { _, _ -> 5.0 })
        val lowRates = EtfHistory.Cash.of(series("^IRX", fiveAndAHalfYears) { _, _ -> 1.0 })

        val high = EtfHistory.stats(fund, 0.0, highRates)!!
        assertEquals("every hold made money...", 100.0, high.profitablePct, 0.0)
        assertEquals("...and none of it beat 5% T-bills", 0.0, high.beatCashPct, 0.0)
        assertTrue(high.cashMeasured)
        assertEquals(5.0, high.cashAvgPct, 0.01)

        val low = EtfHistory.stats(fund, 0.0, lowRates)!!
        assertEquals("the same fund beats 1% T-bills every time", 100.0, low.beatCashPct, 0.0)
    }

    @Test fun `the yield is added back to price, and capped`() {
        val flat = series("INC", fiveAndAHalfYears) { _, _ -> 50.0 }
        assertEquals(4.0, EtfHistory.stats(flat, 4.0, EtfHistory.Cash.of(null))!!.cagr5Pct!!, 0.01)
        // A 30% "yield" is a data error or a return of capital - never compounded as income.
        assertEquals(EtfHistory.YIELD_CAP_PCT,
            EtfHistory.stats(flat, 30.0, EtfHistory.Cash.of(null))!!.cagr5Pct!!, 0.01)
    }

    @Test fun `a crash shows as the drawdown, the losing holds and the worst tenth`() {
        // Flat at 100 for two years, down to 70 over four weeks, flat at 70 after.
        val w = series("CRASH", fiveAndAHalfYears) { _, i ->
            when {
                i < 104 -> 100.0
                i < 108 -> 100.0 - 7.5 * (i - 103)
                else -> 70.0
            }
        }
        val s = EtfHistory.stats(w, 0.0, EtfHistory.Cash.of(null))!!
        assertEquals(-30.0, s.maxDrawdownPct, 0.01)
        assertEquals(-30.0, s.drawdownNowPct, 0.01)
        assertEquals("a flat or falling year is not a profitable one", 0.0, s.profitablePct, 0.0)
        assertTrue("the worst tenth is the crash year: ${s.p10Pct}", s.p10Pct < -20.0)
    }

    @Test fun `too short a record says nothing rather than something weak`() {
        assertNull(EtfHistory.stats(series("BABY", 20) { _, _ -> 10.0 }, 0.0, EtfHistory.Cash.of(null)))
    }

    @Test fun `quantile interpolates`() {
        assertEquals(0.0, EtfHistory.quantile(emptyList(), 0.5), 0.0)
        assertEquals(3.0, EtfHistory.quantile(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 0.5), 1e-9)
        assertEquals(1.4, EtfHistory.quantile(listOf(1.0, 2.0, 3.0, 4.0, 5.0), 0.1), 1e-9)
    }

    // ================================================================== EtfScore.deep

    /** A big, cheap, liquid fund trading above its averages. */
    private fun fund(
        sym: String,
        expense: Double = 0.03,
        assets: Double = 5e11,
        five: Double = 0.0,
        three: Double = 0.0,
        price: Double = 100.0
    ) = EtfRow(
        symbol = sym, name = "$sym Fund", price = price, expenseRatio = expense, netAssets = assets,
        fiveYearAnnualPct = five, threeYearAnnualPct = three, avgVolume3M = 5e6,
        fiftyDayAvg = price * 0.98, twoHundredDayAvg = price * 0.95, fiftyTwoWeekHigh = price * 1.01,
        inceptionMs = t0 - 10 * year, bid = price - 0.01, ask = price + 0.01
    )

    private fun wiggle(pct: Double, amp: Double) = series("X", fiveAndAHalfYears) { y, i ->
        growth(pct, y) * (1.0 + amp * sin(i / 3.0))
    }

    @Test fun `a cheap steady compounder outscores an expensive fund that crashed`() {
        val cash = EtfHistory.Cash.of(null)
        val good = EtfScore.deep(fund("GOOD", five = 12.0, three = 13.0),
            EtfHistory.stats(wiggle(12.0, 0.02), 0.0, cash), null)
        val crashed = series("BAD", fiveAndAHalfYears) { _, i -> if (i < 150) 100.0 else 70.0 }
        val bad = EtfScore.deep(
            fund("BAD", expense = 0.95, assets = 2e7, five = -6.0, three = -9.0, price = 70.0)
                .copy(fiftyDayAvg = 72.0, twoHundredDayAvg = 80.0, fiftyTwoWeekHigh = 100.0),
            EtfHistory.stats(crashed, 0.0, cash), null
        )
        assertTrue("good ${good.score} vs bad ${bad.score}", good.score >= bad.score + 40)
        assertEquals("the score IS the sum of its parts", good.pillars.total.toInt(), good.score)
        assertTrue(good.reasons.any { it.startsWith("1-year holds") })
        assertTrue("the one-line read says it is cheap: ${good.read}", good.read.contains("cheap"))
        assertTrue("the read is capitalised: ${bad.read}", bad.read.lowercase().contains("pricey"))
        assertTrue("every part stays inside its ceiling",
            good.pillars.longRun <= EtfPillars.MAX_LONG_RUN && good.pillars.consistency <= EtfPillars.MAX_CONSISTENCY &&
                good.pillars.momentum <= EtfPillars.MAX_MOMENTUM && good.pillars.riskAdjusted <= EtfPillars.MAX_RISK_ADJUSTED &&
                good.pillars.cost <= EtfPillars.MAX_COST && good.pillars.quality <= EtfPillars.MAX_QUALITY)
    }

    @Test fun `a T-bill fund cannot top an equity fund on steadiness alone`() {
        // Both cheap, huge and liquid. The T-bill fund pays exactly what T-bills pay.
        val tbills = EtfHistory.Cash.of(series("^IRX", fiveAndAHalfYears) { _, _ -> 4.5 })
        val bill = EtfScore.deep(fund("BILL", five = 4.5, three = 4.5),
            EtfHistory.stats(wiggle(4.5, 0.0005), 0.0, tbills), null)
        val equity = EtfScore.deep(fund("EQTY", five = 13.0, three = 13.0),
            EtfHistory.stats(wiggle(13.0, 0.03), 0.0, tbills), null)
        assertTrue("equity ${equity.score} vs T-bills ${bill.score}", equity.score >= bill.score + 15)
        // Return over cash per unit of risk: a fund that IS cash earns none of it.
        assertEquals(0.0, bill.pillars.riskAdjusted, 0.5)
    }

    @Test fun `without price history the unmeasured parts score nothing and say so`() {
        val d = EtfScore.deep(fund("NOHIST", five = 10.0, three = 9.0), null, null)
        assertFalse(d.pillars.withHistory)
        assertEquals(0.0, d.pillars.consistency, 0.0)
        assertEquals(0.0, d.pillars.riskAdjusted, 0.0)
        assertFalse(d.pillars.holdingsChecked)
        assertTrue("published returns still count", d.pillars.longRun > 0.0)
        assertFalse(d.returnsEstimated)
    }

    @Test fun `returns computed from prices are flagged as estimated`() {
        val st = EtfHistory.stats(series("EST", fiveAndAHalfYears) { y, _ -> growth(8.0, y) }, 0.0,
            EtfHistory.Cash.of(null))!!
        val d = EtfScore.deep(fund("EST"), st, null)   // no published 3y/5y
        assertTrue(d.returnsEstimated)
        assertEquals(st.cagr5Pct!!, d.fiveYearPct, 1e-9)
        assertTrue(d.reasons.any { it.contains("estimated from prices") })
    }

    @Test fun `strong holdings earn the holdings part, and only when they were read`() {
        val st = EtfHistory.stats(wiggle(11.0, 0.02), 0.0, EtfHistory.Cash.of(null))
        val strong = EtfHoldingsBrief(
            top = listOf(FundHolding("AAPL", "Apple", 0.07)), topPct = 0.20,
            topSector = "Technology", topSectorPct = 0.30, stockPct = 0.99,
            buyRatedPct = 0.85, above200Pct = 0.90
        )
        val withH = EtfScore.deep(fund("H", five = 11.0, three = 11.0), st, strong)
        val without = EtfScore.deep(fund("H", five = 11.0, three = 11.0), st, null)
        assertTrue(withH.pillars.holdingsChecked)
        assertEquals("diversified, Buy-rated, in uptrends: full marks",
            EtfPillars.MAX_HOLDINGS, withH.pillars.holdings, 0.01)
        assertEquals((without.score + 8).toDouble(), withH.score.toDouble(), 1.0)
    }

    @Test fun `a Treasury fund's holdings count as investment grade`() {
        val st = EtfHistory.stats(wiggle(3.0, 0.002), 3.5, EtfHistory.Cash.of(null))
        val govt = EtfHoldingsBrief(bondPct = 0.99, investmentGradePct = 1.0, topPct = 0.4)
        val d = EtfScore.deep(fund("GOVT", five = 1.0, three = 2.0), st, govt)
        assertEquals(EtfPillars.MAX_HOLDINGS, d.pillars.holdings, 0.01)
    }

    @Test fun `holding strength weighs analyst ratings and trend by weight`() {
        val quotes = mapOf(
            "AAPL" to JSONObject("""{"averageAnalystRating":"1.8 - Buy","regularMarketPrice":200,"twoHundredDayAverage":180}"""),
            "XOM" to JSONObject("""{"averageAnalystRating":"3.1 - Hold","regularMarketPrice":90,"twoHundredDayAverage":100}""")
        )
        val (buy, above) = EtfScore.holdingStrength(
            listOf(FundHolding("AAPL", "Apple", 0.06), FundHolding("XOM", "Exxon", 0.02),
                FundHolding("NOQ", "Not quoted", 0.05)),
            quotes
        )
        assertEquals("6 of the 8 quoted points are Buy-rated", 0.75, buy, 1e-9)
        assertEquals(0.75, above, 1e-9)
        assertEquals("nothing quoted is unknown, not zero", -1.0,
            EtfScore.holdingStrength(listOf(FundHolding("NOQ", "x", 0.1)), quotes).first, 0.0)
    }

    @Test fun `the brief keeps the top ten, the biggest sector and the asset mix`() {
        val f = FundHoldings(
            symbol = "SPY", isFund = true,
            holdings = (1..12).map { FundHolding("S$it", "Stock $it", 0.01 * it) },
            sectors = listOf(SectorWeight("Technology", 0.31), SectorWeight("Energy", 0.04)),
            stockPct = 0.99, cashPct = 0.01
        )
        val b = EtfScore.brief(f, emptyMap())
        assertEquals(10, b.top.size)
        assertEquals("largest first", "S12", b.top.first().symbol)
        assertEquals((3..12).sumOf { 0.01 * it }, b.topPct, 1e-9)
        assertEquals("Technology", b.topSector)
        assertTrue(b.isEquityFund)
        assertEquals(-1.0, b.buyRatedPct, 0.0)
    }

    // ================================================================== the cache

    @Test fun `funds outside the top forty survive the research cache with all their numbers`() {
        val st = EtfHistory.stats(wiggle(9.0, 0.02), 1.2, EtfHistory.Cash.of(null))!!
        val d = EtfScore.deep(fund("MINE", five = 9.0, three = 9.0), st,
            EtfHoldingsBrief(top = listOf(FundHolding("NVDA", "NVIDIA", 0.08)), topPct = 0.3, stockPct = 0.98))
        val row = ResearchRow(
            symbol = "MINE", name = "My Fund", price = 100.0, score = d.score, reasons = d.reasons,
            etf = EtfFacts(expenseRatio = 0.03, netAssets = 5e11, stats = st, pillars = d.pillars,
                holdings = EtfHoldingsBrief(top = listOf(FundHolding("NVDA", "NVIDIA", 0.08)), topPct = 0.3, stockPct = 0.98),
                read = d.read, returnsEstimated = false, fiveYearAnnualPct = 9.0)
        )
        val back = ResearchSet.fromJson(ResearchSet(etfOthers = listOf(row), etfGenerated = 1L).toJson())
        assertEquals(1, back.etfOthers.size)
        val r = back.etfOthers.first()
        assertEquals("MINE", r.symbol)
        assertEquals(d.score, r.score)
        val f = r.etf!!
        assertEquals(st.holds, f.stats!!.holds)
        assertEquals(d.pillars.longRun, f.pillars!!.longRun, 0.051)
        assertTrue(f.pillars!!.holdingsChecked)
        assertEquals("NVDA", f.holdings!!.top.first().symbol)
        assertEquals(d.read, f.read)
        assertTrue("the fund list stays empty - others are not ranked", back.etfs.isEmpty())
    }

    @Test fun `stats survive their own codec`() {
        val st: EtfStats = EtfHistory.stats(wiggle(7.0, 0.02), 2.0, EtfHistory.Cash.of(null))!!
        val back = EtfStats.fromJson(st.toJson())!!
        assertEquals(st.holds, back.holds)
        assertEquals(st.beatCashPct, back.beatCashPct, 0.051)
        assertEquals(st.cagr5Pct!!, back.cagr5Pct!!, 0.051)
        assertEquals(st.hasHoldRecord, back.hasHoldRecord)
    }
}

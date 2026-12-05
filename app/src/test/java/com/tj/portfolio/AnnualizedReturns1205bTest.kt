package com.tj.portfolio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.Db
import com.tj.portfolio.data.EtfAlternative
import com.tj.portfolio.data.EtfFacts
import com.tj.portfolio.data.EtfRow
import com.tj.portfolio.data.EtfStats
import com.tj.portfolio.data.FundHoldings
import com.tj.portfolio.data.HoldingsJson
import com.tj.portfolio.data.Keys
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.data.ResearchSet
import com.tj.portfolio.net.EtfReviewBridge
import com.tj.portfolio.net.EtfScore
import com.tj.portfolio.net.HoldingsFeed
import com.tj.portfolio.net.Research
import com.tj.portfolio.ui.PortfolioViewModel
import com.tj.portfolio.ui.approxPct
import com.tj.portfolio.ui.carryExplanations
import com.tj.portfolio.ui.returnsSourceNote
import com.tj.portfolio.ui.scrubPreMethodEtfReturns
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * "A FEW TIMES CLAUDE TOLD ME THAT THE PORTFOLIO APP ANNUALIZED RETURN NUMBERS IN THE APP ARE
 * WRONG" (Tj, 2026-12-05b). It was right.
 *
 * The 3Y and 5Y figures on every fund card, in both Claude prompts and in the ranking came
 * from Yahoo's `annualReturnNavY3` / `annualReturnNavY5`, which are SINGLE CALENDAR YEARS
 * (2023 and 2021), not trailing annualised returns. SMH showed 73.2%/yr over 3y. Its real
 * trailing figure is about half that. Evidence: `audits/2026-12-05b/ANNUALIZED.md`.
 *
 * The fix, which these tests pin down:
 *  - the screens' calendar-year fields are no longer read (EtfTest pins the parser side);
 *  - the screen stage scores the trailing year's TOTAL return (price + yield) instead;
 *  - the deep stage uses Morningstar's trailing 3y/5y (`fundPerformance`, read on the
 *    holdings call the top funds already make), else the app's own estimate from five years
 *    of prices plus yield, which the card marks with "≈";
 *  - the source and the as-of day travel with the figures, onto the card and into both
 *    Claude prompts, under keys that say what they are;
 *  - a cached list built by the old arithmetic is rebuilt, and its 3y/5y are not shown
 *    until then.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AnnualizedReturns1205bTest {

    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase(Db.DB_NAME)
    }

    @After fun tearDown() { app.deleteDatabase(Db.DB_NAME) }

    private fun settle() {
        ShadowLooper.idleMainLooper(); Thread.sleep(120); ShadowLooper.idleMainLooper()
    }

    private val now = System.currentTimeMillis()
    private val year = 31_557_600_000L

    // ============================================== Morningstar's trailing returns, parsed

    /** The shape `quoteSummary` returns for `fundPerformance`, captured from VOO. */
    private val vooPerformance = """
        {"trailingReturns":{
            "asOfDate":{"raw":1764633600,"fmt":"2025-12-02"},
            "oneYear":{"raw":0.15012,"fmt":"15.01%"},
            "threeYear":{"raw":0.18634,"fmt":"18.63%"},
            "fiveYear":{"raw":0.15207,"fmt":"15.21%"},
            "tenYear":{"raw":0.14011,"fmt":"14.01%"}},
         "trailingReturnsNav":{
            "oneYear":{"raw":0.1499},"threeYear":{"raw":0.1862},"fiveYear":{"raw":0.1520}}}
    """.trimIndent()

    @Test fun `trailing returns are read as fractions and reported in percent`() {
        val t = HoldingsFeed.trailing(JSONObject(vooPerformance))
        // THE UNIT TRAP AGAIN: this module publishes FRACTIONS, where the screens publish
        // percent. 0.18634 is 18.63%, not 0.19%.
        assertEquals(15.012, t.r1!!, 1e-9)
        assertEquals(18.634, t.r3!!, 1e-9)
        assertEquals(15.207, t.r5!!, 1e-9)
        assertEquals("2025-12-02", t.asOf)
    }

    @Test fun `the as-of day comes from the epoch seconds when no text date is given`() {
        val t = HoldingsFeed.trailing(JSONObject(
            """{"trailingReturns":{"asOfDate":{"raw":1764633600},"threeYear":{"raw":0.1}}}"""
        ))
        assertEquals("2025-12-02", t.asOf)
        assertEquals(10.0, t.r3!!, 1e-9)
    }

    @Test fun `the NAV block fills a horizon the market block left out, with its date`() {
        val t = HoldingsFeed.trailing(JSONObject(
            """{"trailingReturns":{"oneYear":{"raw":0.05}},
                "trailingReturnsNav":{"asOfDate":{"fmt":"2025-11-28"},
                                      "threeYear":{"raw":0.07},"fiveYear":{"raw":0.06}}}"""
        ))
        assertEquals(5.0, t.r1!!, 1e-9)
        assertEquals(7.0, t.r3!!, 1e-9)
        assertEquals(6.0, t.r5!!, 1e-9)
        // A Morningstar figure without its day would read on the card as an estimate.
        assertEquals("2025-11-28", t.asOf)
    }

    @Test fun `a return of 100 percent a year or more is a unit error and is dropped`() {
        // 1.5 is a percent figure published where a fraction belongs - 150%/yr for five years
        // is not a fund, it is a mistake. Dropped, not shown.
        val t = HoldingsFeed.trailing(JSONObject(
            """{"trailingReturns":{"threeYear":{"raw":1.5},"fiveYear":{"raw":0.12}}}"""
        ))
        assertNull(t.r3)
        assertEquals(12.0, t.r5!!, 1e-9)
    }

    @Test fun `no module, or an empty one, reports absence rather than zero`() {
        val none = HoldingsFeed.trailing(null)
        assertNull(none.r1); assertNull(none.r3); assertNull(none.r5)
        assertEquals("", none.asOf)
        val empty = HoldingsFeed.trailing(JSONObject("""{"trailingReturns":{"threeYear":{}}}"""))
        assertNull("Yahoo's empty object is 'not published', not 0%", empty.r3)
    }

    @Test fun `a parsed fund carries its trailing returns and is marked as asked`() {
        val res = JSONObject("""{"quoteType":{"quoteType":"ETF"},"fundPerformance":$vooPerformance}""")
        val h = HoldingsFeed.parse("VOO", res)
        assertTrue(h.isFund)
        assertEquals(18.634, h.return3yPct!!, 1e-9)
        assertEquals(15.207, h.return5yPct!!, 1e-9)
        assertEquals("2025-12-02", h.returnsAsOf)
        assertTrue(h.hasTrailingReturns)
        assertTrue(h.performanceChecked)
    }

    @Test fun `a fund Morningstar has no record for is still marked as asked`() {
        // Otherwise it would be stale forever and re-requested on every use.
        val h = HoldingsFeed.parse("NEWF", JSONObject("""{"quoteType":{"quoteType":"ETF"}}"""))
        assertFalse(h.hasTrailingReturns)
        assertTrue(h.performanceChecked)
        assertFalse(h.stale(h.fetched + 1_000L))
    }

    // ====================================================== the holdings cache row

    @Test fun `the trailing returns survive the holdings cache`() {
        val h = FundHoldings(
            symbol = "VOO", isFund = true, quoteType = "ETF", fetched = now,
            return1yPct = 15.0, return3yPct = 18.6, return5yPct = 15.2,
            returnsAsOf = "2025-12-02", performanceChecked = true
        )
        val back = HoldingsJson.decode(HoldingsJson.encode(h))!!
        assertEquals(15.0, back.return1yPct!!, 1e-9)
        assertEquals(18.6, back.return3yPct!!, 1e-9)
        assertEquals(15.2, back.return5yPct!!, 1e-9)
        assertEquals("2025-12-02", back.returnsAsOf)
        assertTrue(back.performanceChecked)
    }

    @Test fun `a fund cached before the fix is re-read once, a stock is not`() {
        // A row written by v9.0: no returns, no `pc` flag.
        val old = HoldingsJson.decode(
            HoldingsJson.encode(FundHoldings(symbol = "VOO", isFund = true, fetched = now))
                .let { JSONObject(it).apply { remove("pc") }.toString() }
        )!!
        assertNull(old.return3yPct)
        assertFalse(old.performanceChecked)
        assertTrue("an old fund row must be fetched again for its returns", old.stale(now + 1_000L))
        // A stock never had trailing returns to miss - its row keeps its normal twelve hours.
        val stock = FundHoldings(symbol = "AAPL", isFund = false, fetched = now)
        assertFalse(stock.stale(now + 1_000L))
    }

    // ===================================================== the deep stage's inputs

    /** A fund whose screen row carries no 3y/5y - every row since the fix. */
    private fun row(sym: String = "VOO", oneYear: Double = 14.0, yieldPct: Double = 1.2) = EtfRow(
        symbol = sym, name = "$sym Fund", price = 100.0, expenseRatio = 0.03, netAssets = 5e11,
        ytdReturnPct = 12.0, oneYearPct = oneYear, yieldPct = yieldPct, avgVolume3M = 5e6,
        fiftyDayAvg = 98.0, twoHundredDayAvg = 95.0, fiftyTwoWeekHigh = 101.0,
        fiftyTwoWeekLow = 80.0, inceptionMs = now - 15 * year
    )

    private fun morningstar(r3: Double?, r5: Double?) = FundHoldings(
        symbol = "VOO", isFund = true, fetched = now, return3yPct = r3, return5yPct = r5,
        returnsAsOf = "2025-12-02", performanceChecked = true
    )

    /** What [com.tj.portfolio.net.EtfHistory] computed from the prices - deliberately different. */
    private val estimate = EtfStats(
        years = 5.5, volPct = 16.0, maxDrawdownPct = -24.0, drawdownNowPct = -1.0,
        cagr3Pct = 17.0, cagr5Pct = 13.5
    )

    @Test fun `Morningstar's figures are attached to the row with their day`() {
        val r = Research.withTrailing(row(), morningstar(18.6, 15.2))
        assertEquals(18.6, r.threeYearAnnualPct, 1e-9)
        assertEquals(15.2, r.fiveYearAnnualPct, 1e-9)
        assertEquals("2025-12-02", r.returnsAsOf)
    }

    @Test fun `nothing to attach returns the same row, so nothing is re-scored`() {
        val r = row()
        assertSame(r, Research.withTrailing(r, null))
        assertSame(r, Research.withTrailing(r, morningstar(null, null)))
    }

    @Test fun `the deep score uses Morningstar's figures over the app's estimate`() {
        val d = EtfScore.deep(Research.withTrailing(row(), morningstar(18.6, 15.2)), estimate, null)
        assertEquals(18.6, d.threeYearPct, 1e-9)
        assertEquals(15.2, d.fiveYearPct, 1e-9)
        assertFalse("published figures are not estimates", d.returnsEstimated)
        assertFalse(d.reasons.any { it.contains("estimated from prices") })
    }

    @Test fun `a fund too young for Morningstar's five years fills it from the estimate, and says so`() {
        val d = EtfScore.deep(Research.withTrailing(row(), morningstar(18.6, null)), estimate, null)
        assertEquals(18.6, d.threeYearPct, 1e-9)
        assertEquals(13.5, d.fiveYearPct, 1e-9)
        assertTrue(d.returnsEstimated)
    }

    @Test fun `without Morningstar the estimate is used and flagged`() {
        val d = EtfScore.deep(row(), estimate, null)
        assertEquals(17.0, d.threeYearPct, 1e-9)
        assertEquals(13.5, d.fiveYearPct, 1e-9)
        assertTrue(d.returnsEstimated)
    }

    // ===================================================== the screen stage's return term

    @Test fun `the screen stage tells a rising fund from a falling one by its trailing year`() {
        // Before the fix, the calendar-year fields carried this term. With them gone and no
        // replacement, every fund would score the same on return - so the first cut of a
        // thousand funds would be made on cost and size alone.
        val up = EtfScore.best(row("UP", oneYear = 22.0)).score
        val down = EtfScore.best(row("DOWN", oneYear = -12.0)).score
        assertTrue("up $up vs down $down", up >= down + 8)
    }

    @Test fun `the trailing year counts the fund's yield, so a bond fund is not marked down for paying it`() {
        val bond = EtfScore.best(row("BOND", oneYear = 0.4, yieldPct = 4.6))
        val flat = EtfScore.best(row("FLAT", oneYear = 0.4, yieldPct = 0.0))
        assertTrue("bond ${bond.score} vs flat ${flat.score}", bond.score > flat.score)
        assertTrue(bond.reasons.toString(), bond.reasons.any { it.contains("with its 4.60% yield") })
    }

    @Test fun `one hot year cannot buy a fund the long-run points`() {
        // The 1y term is worth at most 16 of the 30 a 3y/5y record can earn.
        val hot = EtfScore.best(row("HOT", oneYear = 80.0)).score
        val record = EtfScore.best(row("REC", oneYear = 14.0).copy(threeYearAnnualPct = 19.0, fiveYearAnnualPct = 19.0)).score
        assertTrue("record $record vs hot $hot", record > hot)
    }

    // ============================================================ what the card says

    @Test fun `an estimate is marked with an approximately sign, a published figure is not`() {
        assertEquals("≈+13.50%", approxPct(13.5, approx = true))
        assertEquals("+15.21%", approxPct(15.21, approx = false))
        assertEquals("a missing figure is a dash, never an approximate dash", "—", approxPct(0.0, approx = true))
    }

    @Test fun `the card's note names the source and the day`() {
        val ms = EtfFacts(threeYearAnnualPct = 18.6, fiveYearAnnualPct = 15.2, returnsAsOf = "2025-12-02")
        assertEquals("5Y/3Y: Morningstar's trailing total returns, per year, to 2025-12-02.", returnsSourceNote(ms))
        val mixed = ms.copy(returnsEstimated = true)
        assertTrue(returnsSourceNote(mixed).contains("where published"))
        val est = EtfFacts(threeYearAnnualPct = 17.0, fiveYearAnnualPct = 13.5, returnsEstimated = true)
        assertTrue(returnsSourceNote(est).startsWith("≈"))
        assertEquals("no figures, no note", "", returnsSourceNote(EtfFacts(expenseRatio = 0.03)))
    }

    @Test fun `the prompt states the same source the card does`() {
        val ms = EtfFacts(threeYearAnnualPct = 18.6, fiveYearAnnualPct = 15.2, returnsAsOf = "2025-12-02")
        assertEquals("Morningstar, to 2025-12-02", EtfReviewBridge.returnsSource(ms))
        assertTrue(EtfReviewBridge.returnsSource(ms.copy(returnsEstimated = true))!!.contains("estimated"))
        assertEquals(
            "estimated from 5 years of weekly prices + current yield",
            EtfReviewBridge.returnsSource(EtfFacts(fiveYearAnnualPct = 13.5, returnsEstimated = true))
        )
        assertNull(EtfReviewBridge.returnsSource(EtfFacts(expenseRatio = 0.03)))
    }

    @Test fun `each fund in the prompt names its returns for what they are`() {
        val r = ResearchRow(
            symbol = "VOO", name = "Vanguard S&P 500 ETF", price = 600.0, score = 80,
            etf = EtfFacts(expenseRatio = 0.03, threeYearAnnualPct = 18.6, fiveYearAnnualPct = 15.2,
                returnsAsOf = "2025-12-02")
        )
        val all = EtfReviewBridge.fundJson(r, 1, null)
        val j = all.getJSONObject("returns")
        assertEquals(18.6, j.getDouble("trailing3yAnnualisedTotalReturnPct"), 1e-9)
        assertEquals(15.2, j.getDouble("trailing5yAnnualisedTotalReturnPct"), 1e-9)
        assertEquals("Morningstar, to 2025-12-02", j.getString("trailingReturnsSource"))
        assertFalse("the old, ambiguous key must be gone", all.toString().contains("fiveYearAnnualisedPct"))
    }

    // ================================================= lists built by the old arithmetic

    private fun oldFund(sym: String) = ResearchRow(
        symbol = sym, name = "$sym Fund", price = 300.0, score = 75,
        reasons = listOf("Costs 0.35% a year", "Returned 42.24%/yr over 5y, 73.22%/yr over 3y"),
        etf = EtfFacts(expenseRatio = 0.35, netAssets = 6.7e10,
            threeYearAnnualPct = 73.21578, fiveYearAnnualPct = 42.2377, returnsEstimated = false),
        alternatives = listOf(EtfAlternative("SOXX", "iShares Semiconductor ETF", 0.35, 38.0))
    )

    @Test fun `the method a list was built by survives the cache`() {
        val set = ResearchSet(etfs = listOf(oldFund("SMH")), etfGenerated = now, etfMethod = ResearchSet.ETF_METHOD)
        assertEquals(ResearchSet.ETF_METHOD, ResearchSet.fromJson(JSONObject(set.toJson().toString())).etfMethod)
        val legacy = ResearchSet(etfs = listOf(oldFund("SMH")), etfGenerated = now)
        assertEquals("a list from before the field is method 0", 0,
            ResearchSet.fromJson(JSONObject(legacy.toJson().toString())).etfMethod)
    }

    @Test fun `an old list keeps everything but its calendar-year returns`() {
        val old = ResearchSet(etfs = listOf(oldFund("SMH")), etfOthers = listOf(oldFund("XLK")), etfGenerated = now)
        val s = scrubPreMethodEtfReturns(old)
        for (r in s.etfs + s.etfOthers) {
            assertEquals(0.0, r.etf!!.threeYearAnnualPct, 0.0)
            assertEquals(0.0, r.etf!!.fiveYearAnnualPct, 0.0)
            assertEquals(listOf("Costs 0.35% a year"), r.reasons)
            assertEquals(0.0, r.alternatives.single().fiveYearAnnualPct, 0.0)
            assertEquals("the rest of the fund survives", 0.35, r.etf!!.expenseRatio, 0.0)
            assertEquals(75, r.score)
        }
    }

    @Test fun `a list from the current method is left exactly as it is`() {
        val cur = ResearchSet(etfs = listOf(oldFund("SMH")), etfGenerated = now, etfMethod = ResearchSet.ETF_METHOD)
        assertSame(cur, scrubPreMethodEtfReturns(cur))
    }

    @Test fun `a stock rebuild carries the fund list's method with the list`() {
        // `carryExplanations` merges each thirty-minute stock build over the cache, and a stock
        // build never sets `etfMethod`. Dropping it re-stamped a current fund list as method 0:
        // stale at once, and its 3y/5y scrubbed on the next cold start.
        val cur = ResearchSet(etfs = listOf(oldFund("SMH")), etfGenerated = now, etfMethod = ResearchSet.ETF_METHOD)
        val stockBuild = ResearchSet(best = listOf(ResearchRow(symbol = "AAPL", score = 70)), generated = now)
        assertEquals(ResearchSet.ETF_METHOD, carryExplanations(cur, stockBuild, now).etfMethod)
        // And the early exit, taken when there is no stock list yet to carry from.
        val fundsOnly = cur.copy(best = emptyList(), trending = emptyList())
        assertEquals(ResearchSet.ETF_METHOD, carryExplanations(fundsOnly, stockBuild, now).etfMethod)
    }

    @Test fun `on a cold start an old list is drawn without its returns and is due a rebuild`() {
        val old = ResearchSet(etfs = listOf(oldFund("SMH")), etfGenerated = now - 60_000L)
        Db(app).use { it.set(Keys.RESEARCH_CACHE, old.toJson().toString()) }
        val vm = PortfolioViewModel(app).also { settle() }
        val smh = vm.research.value.etfs.single()
        assertEquals("SMH", smh.symbol)
        assertEquals("the calendar-year figure must not reach the card", 0.0, smh.etf!!.fiveYearAnnualPct, 0.0)
        assertTrue("a minute-old list built by the old arithmetic is still stale", vm.etfsStale())
    }

    @Test fun `on a cold start a current list is drawn as it is and is not rebuilt early`() {
        val cur = ResearchSet(etfs = listOf(oldFund("VOO")), etfGenerated = now - 60_000L, etfMethod = ResearchSet.ETF_METHOD)
        Db(app).use { it.set(Keys.RESEARCH_CACHE, cur.toJson().toString()) }
        val vm = PortfolioViewModel(app).also { settle() }
        assertEquals(42.2377, vm.research.value.etfs.single().etf!!.fiveYearAnnualPct, 1e-4)
        assertFalse(vm.etfsStale())
    }
}

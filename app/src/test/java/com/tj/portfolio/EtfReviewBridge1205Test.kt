package com.tj.portfolio

import com.tj.portfolio.data.EtfFacts
import com.tj.portfolio.data.EtfHoldingsBrief
import com.tj.portfolio.data.EtfPick
import com.tj.portfolio.data.EtfPillars
import com.tj.portfolio.data.EtfReview
import com.tj.portfolio.data.EtfStats
import com.tj.portfolio.data.FundHolding
import com.tj.portfolio.data.FundHoldings
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.data.ResearchSet
import com.tj.portfolio.net.ClaudeBridge
import com.tj.portfolio.net.EtfReviewBridge
import com.tj.portfolio.net.ResearchBridge
import com.tj.portfolio.net.SharedAnswer
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * ASK CLAUDE / IMPORT REVIEW FOR THE ETF TAB (2026-12-05) - the file a fresh Claude chat gets,
 * and the parser for the file it sends back.
 *
 * Tj's bar for the prompt: "I should be able to attach the prompt file to a fresh claude session
 * with no context or explanation and it will understand the request file and build the file
 * which i can import back". So the prompt is checked for every part of that sentence - the task,
 * the permission to research, his portfolio, the rules, the answer file - and the parser for
 * every way a real answer goes slightly wrong.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EtfReviewBridge1205Test {

    private val now = 1_765_000_000_000L   // early December 2025 - any fixed instant will do

    private fun fundRow(sym: String, score: Int, held: List<FundHolding> = emptyList()) = ResearchRow(
        symbol = sym, name = "$sym ETF", price = 500.0, changePct = 0.4, score = score,
        reasons = listOf("Costs 0.03% a year"),
        etf = EtfFacts(
            expenseRatio = 0.03, netAssets = 5e11, yieldPct = 1.2, oneYearPct = 14.0,
            threeYearAnnualPct = 12.0, fiveYearAnnualPct = 13.0, dollarVolume = 9e9,
            stats = EtfStats(years = 5.4, volPct = 15.0, maxDrawdownPct = -24.0, drawdownNowPct = -1.0,
                mom12Pct = 12.0, mom6Pct = 6.0, mom3Pct = 2.0, holds = 230, profitablePct = 82.0,
                beatCashPct = 74.0, medianPct = 12.5, p10Pct = -9.0, cagr5Pct = 13.0, cagr3Pct = 12.0,
                cashAvgPct = 3.1, cashMeasured = true),
            pillars = EtfPillars(16.0, 15.0, 14.0, 6.0, 14.0, 12.0, 0.0, holdingsChecked = false),
            holdings = if (held.isEmpty()) null else EtfHoldingsBrief(top = held, topPct = 0.35, stockPct = 0.99),
            read = "very cheap, steady, in an uptrend"
        )
    )

    private val positions = listOf(
        EtfReviewBridge.Position("AAPL", "Apple", "stock", shares = 10.0, price = 250.0, value = 2500.0,
            avgCost = 150.0, unrealizedPl = 1000.0, unrealizedPct = 66.7),
        EtfReviewBridge.Position("SPY", "SPDR S&P 500", "ETF", shares = 5.0, price = 500.0, value = 2500.0,
            avgCost = 400.0, unrealizedPl = 500.0, unrealizedPct = 25.0)
    )
    private val spyHoldings = FundHoldings(
        symbol = "SPY", isFund = true,
        holdings = listOf(FundHolding("AAPL", "Apple", 0.07), FundHolding("MSFT", "Microsoft", 0.06)),
        stockPct = 1.0
    )

    private fun bundle(previous: EtfReview? = null): String = EtfReviewBridge.bundleJson(
        positions = positions,
        totals = JSONObject("""{"marketValue":5000,"cash":0}"""),
        watchlist = listOf("QQQ"),
        fundHoldings = mapOf("SPY" to spyHoldings),
        set = ResearchSet(
            etfs = listOf(fundRow("VOO", 82, listOf(FundHolding("NVDA", "NVIDIA", 0.08))), fundRow("SCHD", 70)),
            etfOthers = listOf(fundRow("SPY", 66)),
            etfGenerated = now - 5 * 60_000L
        ),
        previous = previous,
        refreshNote = EtfReviewBridge.refreshNote(true, true, 0, true),
        now = now
    )

    // ================================================================== the request

    @Test fun `the prompt explains the whole job to a chat that has seen nothing`() {
        val p = EtfReviewBridge.prompt(bundle(), now)
        assertTrue("marked as the question, never importable", p.contains(ClaudeBridge.PROMPT_MARK))
        assertTrue(ClaudeBridge.isPromptFile(p))
        listOf(
            "You have no other context",                 // assumes zero context
            "best ETFs for me to buy today and hold",    // the task, in Tj's terms
            "Take my portfolio into account",
            "Please research online",                    // deep research is invited
            "analyst",                                   // ...including analyst reports
            "No leveraged, inverse or single-stock ETFs",
            "One fund per exposure",
            EtfReviewBridge.ANSWER_FILE,                 // how to make the file to import back
            "\"etfReview\"",
            "How the app built its numbers"
        ).forEach { assertTrue("the prompt is missing: $it", p.contains(it)) }
    }

    @Test fun `the data carries the portfolio, the look-through and every fund figure`() {
        val p = EtfReviewBridge.prompt(bundle(), now)
        listOf(
            "\"positions\"", "AAPL", "SPY", "\"weightPct\"", "\"lookThrough\"", "\"topExposures\"",
            "\"appRanking\"", "VOO", "SCHD", "\"myOtherEtfs\"", "\"oneYearHolds\"", "\"beatCashPct\"",
            "\"pillars\"", "\"oneYearPriceChangePct\"", "\"trailing5yAnnualisedTotalReturnPct\"", "NVDA",
            "\"watchlist\"", "QQQ", "re-priced just before"
        ).forEach { assertTrue("the data is missing: $it", p.contains(it)) }
        // Holdings never read are said to be unread - not scored as zero.
        assertTrue(p.contains("not checked"))
    }

    @Test fun `the look-through adds direct stocks to what the funds hold`() {
        val weights = mapOf("AAPL" to 50.0, "SPY" to 50.0)
        val lt = EtfReviewBridge.lookThrough(positions, weights, mapOf("SPY" to spyHoldings), 0.0)
        val top = lt.getJSONArray("topExposures")
        val aapl = top.getJSONObject(0)
        assertEquals("AAPL", aapl.getString("symbol"))
        assertEquals("50% direct + 7% of the 50% in SPY", 53.5, aapl.getDouble("pctOfPortfolio"), 1e-9)
        assertEquals(2, aapl.getJSONArray("via").length())
        assertEquals("MSFT", top.getJSONObject(1).getString("symbol"))
        assertEquals(3.0, top.getJSONObject(1).getDouble("pctOfPortfolio"), 1e-9)
        assertEquals(100.0, lt.getJSONObject("assetMixPct").getDouble("stocks"), 1e-9)
    }

    @Test fun `a fund whose holdings were not read counts as unknown, not as stocks`() {
        val weights = mapOf("AAPL" to 50.0, "SPY" to 50.0)
        val lt = EtfReviewBridge.lookThrough(positions, weights, emptyMap(), 0.0)
        val mix = lt.getJSONObject("assetMixPct")
        assertEquals(50.0, mix.getDouble("stocks"), 1e-9)
        assertEquals(50.0, mix.getDouble("unknownFundsPct"), 1e-9)
    }

    @Test fun `the previous review travels so Claude can say what changed`() {
        val prev = EtfReview(asOf = "2025-11-20", summary = "Buy the market.",
            picks = listOf(EtfPick(1, "VTI", verdict = EtfPick.BUY, conviction = 8)))
        val b = JSONObject(bundle(prev))
        val pr = b.getJSONObject("previousClaudeReview")
        assertEquals("2025-11-20", pr.getString("asOf"))
        assertEquals("VTI", pr.getJSONArray("ranked").getJSONObject(0).getString("symbol"))
    }

    @Test fun `the freshness note says what the refresh managed, in sensible units`() {
        assertTrue(EtfReviewBridge.refreshNote(true, true, 0, true).contains("rebuilt from fresh data"))
        assertTrue(EtfReviewBridge.refreshNote(true, false, 12, true).contains("12 minutes old"))
        // 45 minutes printed as "about 0 hours old" before 2026-12-05.
        assertTrue(EtfReviewBridge.refreshNote(true, false, 45, true).contains("about 45 minutes old"))
        assertTrue(EtfReviewBridge.refreshNote(true, false, 400, true).contains("about 6 hours old"))
        val bad = EtfReviewBridge.refreshNote(false, false, -1, false)
        assertTrue(bad.contains("could NOT be re-priced"))
        assertTrue(bad.contains("no ETF ranking yet"))
        assertTrue(bad.contains("holdings could not be read"))
    }

    @Test fun `the older stock prompt no longer asks about funds`() {
        val set = ResearchSet(
            best = listOf(ResearchRow(symbol = "GOOD", score = 71)),
            etfs = listOf(fundRow("VOO", 82)),
            generated = now
        )
        val p = ResearchBridge.prompt(set, emptyList(), emptyList())
        assertFalse("ETFs have their own request now", p.contains("\"etfs\":"))
        assertFalse(p.contains("etfUniverseGaps"))
        assertTrue(p.contains("GOOD"))
    }

    // ================================================================== the answer

    private val answer = """
        Here is my review.

        ```json
        {"portfolioAppResponse":1,"etfReview":{"schema":1,"asOf":"2025-12-06",
         "summary":"Own the whole market cheaply and add quality dividends.",
         "marketView":"Rates are easing.","portfolioFit":"You are heavy in Apple.",
         "ranked":[
          {"rank":2,"symbol":"VTI","name":"Vanguard Total Stock Market ETF","verdict":"buy","conviction":8,
           "category":"US total market","role":"core","allocationPct":30,"why":"Everything for 0.03%.",
           "risks":"A broad sell-off.","portfolioNote":"Overlaps your SPY.","alternatives":["ITOT","vti","${'$'}SCHB"]},
          {"rank":1,"symbol":"voo","name":"Vanguard S&P 500 ETF","verdict":"Strong_Buy","conviction":14,
           "category":"US large-cap index","role":"core","allocationPct":25.5,"why":"The best core fund."},
          {"rank":3,"symbol":"VOO","name":"duplicate","verdict":"buy"},
          {"rank":4,"symbol":"TQQQ","name":"ProShares UltraPro QQQ","verdict":"buy"},
          {"rank":5,"symbol":"S&P 500","name":"not a ticker"},
          {"symbol":"SCHD","name":"Schwab US Dividend Equity ETF","verdict":"hold"}
         ],
         "avoid":[{"symbol":"VTI","why":"also a pick - ignored"},"arkk",{"symbol":"SPY","why":"Swap for VOO."}],
         "sources":["https://example.com/outlook",
                    {"title":"ETF flows","publisher":"Example","date":"2025-12-01","url":"https://example.com/flows"}],
         "notes":"SCHD's yield in your data is stale."}}
        ```
    """.trimIndent()

    @Test fun `a real answer is validated, renumbered and kept in Claude's order`() {
        val p = EtfReviewBridge.parse(answer, now = now)
        assertNull(p.error)
        val rv = p.review!!
        assertEquals(listOf("VOO", "VTI", "SCHD"), rv.symbols)
        assertEquals(listOf(1, 2, 3), rv.picks.map { it.rank })
        val voo = rv.picks[0]
        assertEquals(EtfPick.STRONG_BUY, voo.verdict)
        assertEquals("conviction is clamped to 1-10", 10, voo.conviction)
        assertEquals(25.5, voo.allocationPct, 0.0)
        val vti = rv.picks[1]
        assertEquals("self and repeats removed, $ stripped", listOf("ITOT", "SCHB"), vti.alternatives)
        assertTrue(rv.dropped.any { it.startsWith("VOO") && it.contains("twice") })
        assertTrue(rv.dropped.any { it.startsWith("TQQQ") && it.contains("leveraged") })
        assertTrue(rv.dropped.any { it.contains("not a ticker") })
        assertEquals("a pick is never also an avoid", listOf("ARKK", "SPY"), rv.avoid.map { it.symbol })
        assertEquals("Swap for VOO.", rv.avoid[1].why)
        assertEquals(listOf("https://example.com/outlook",
            "ETF flows - Example - 2025-12-01 - https://example.com/flows"), rv.sources)
        assertEquals("Claude app", rv.via)
        assertEquals(now, rv.importedAt)
        assertTrue(rv.summary.startsWith("Own the whole market"))
    }

    @Test fun `the review survives the app's own storage`() {
        val rv = EtfReviewBridge.parse(answer, now = now).review!!
        assertEquals(rv, EtfReview.fromJson(rv.toJson().toString()))
        assertNull("nothing stored is nothing", EtfReview.fromJson(""))
        assertNull("a review with no picks is not a review", EtfReview.fromJson("""{"picks":[]}"""))
    }

    @Test fun `the prompt file itself is refused as an answer`() {
        val p = EtfReviewBridge.parse(EtfReviewBridge.prompt(bundle(), now), now = now)
        assertNull(p.review)
        assertTrue(p.error!!.contains("prompt file"))
        assertEquals(SharedAnswer.Kind.PROMPT_FILE, SharedAnswer.classify(EtfReviewBridge.prompt(bundle(), now)))
    }

    @Test fun `an echoed schema is refused`() {
        val echo = """{"portfolioAppResponse":1,"etfReview":{"ranked":[{"symbol":"VOO",
            "why":"the single best ETF for me to buy today and hold",
            "risks":"what would make this the wrong call"}]}}"""
        val p = EtfReviewBridge.parse(echo, now = now)
        assertNull(p.review)
        assertTrue(p.error!!.contains("example shape"))
    }

    @Test fun `an answer to a different prompt is named as one`() {
        val research = """{"portfolioAppResponse":1,"research":{"best":[{"symbol":"GOOD","why":"Cheap."}]}}"""
        val p = EtfReviewBridge.parse(research, now = now)
        assertNull(p.review)
        assertTrue(p.error!!.contains("different prompt"))
        assertNotNull(EtfReviewBridge.parse("no json here at all", now = now).error)
    }

    @Test fun `a ranked list without the wrapper is still read`() {
        val bare = """{"portfolioAppResponse":1,"ranked":[{"symbol":"VOO","why":"Core."}]}"""
        assertEquals(listOf("VOO"), EtfReviewBridge.parse(bare, now = now).review!!.symbols)
    }

    @Test fun `only leveraged picks leaves nothing usable, and says why`() {
        val lev = """{"portfolioAppResponse":1,"etfReview":{"ranked":[
            {"symbol":"SOXL","name":"Direxion Daily Semiconductor Bull 3X Shares"}]}}"""
        val p = EtfReviewBridge.parse(lev, now = now)
        assertNull(p.review)
        assertTrue(p.error!!.contains("SOXL"))
    }

    @Test fun `a shared ETF review routes to the ETF tab, a research answer still to research`() {
        assertTrue(EtfReviewBridge.looksLikeEtfReview(answer))
        assertEquals(SharedAnswer.Kind.ETF_REVIEW, SharedAnswer.classify(answer))
        val research = """{"portfolioAppResponse":1,"research":{"best":[{"symbol":"GOOD","why":"Cheap."}]}}"""
        assertFalse(EtfReviewBridge.looksLikeEtfReview(research))
        assertEquals(SharedAnswer.Kind.RESEARCH, SharedAnswer.classify(research))
        assertNotEquals(SharedAnswer.Kind.ETF_REVIEW, SharedAnswer.classify("just some chat text"))
    }

    @Test fun `verdict wording is normalised`() {
        assertEquals(EtfPick.STRONG_BUY, EtfPick.normaliseVerdict("STRONG-BUY"))
        assertEquals(EtfPick.BUY, EtfPick.normaliseVerdict("Accumulate"))
        assertEquals(EtfPick.HOLD, EtfPick.normaliseVerdict(" neutral "))
        assertEquals(EtfPick.AVOID, EtfPick.normaliseVerdict("sell"))
        assertEquals("", EtfPick.normaliseVerdict("moon"))
    }

    @Test fun `the API prompt asks the same question with the same schema`() {
        val api = EtfReviewBridge.apiPrompt(bundle(), useWebSearch = true)
        assertTrue(api.contains("best ETFs for me to buy today and hold"))
        assertTrue(api.contains("\"etfReview\""))
        assertTrue(api.contains("web search"))
        assertFalse("no file to attach over the API", api.contains(ClaudeBridge.PROMPT_MARK))
        assertTrue(EtfReviewBridge.apiPrompt(bundle(), useWebSearch = false).contains("not available"))
    }
}

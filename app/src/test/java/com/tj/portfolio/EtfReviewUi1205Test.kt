package com.tj.portfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.tj.portfolio.data.EtfAvoid
import com.tj.portfolio.data.EtfFacts
import com.tj.portfolio.data.EtfHoldingsBrief
import com.tj.portfolio.data.EtfPick
import com.tj.portfolio.data.EtfPillars
import com.tj.portfolio.data.EtfReview
import com.tj.portfolio.data.FundHolding
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.ui.ETF_VIEW_APP
import com.tj.portfolio.ui.ETF_VIEW_CLAUDE
import com.tj.portfolio.ui.EtfAvoidCard
import com.tj.portfolio.ui.EtfInsights
import com.tj.portfolio.ui.EtfPickCard
import com.tj.portfolio.ui.EtfReviewHeader
import com.tj.portfolio.ui.PortfolioTheme
import com.tj.portfolio.ui.fmtAlloc
import com.tj.portfolio.ui.ownedOverlap
import com.tj.portfolio.ui.pickMeta
import com.tj.portfolio.ui.pillarLines
import com.tj.portfolio.ui.reviewAge
import com.tj.portfolio.ui.reviewAgeDays
import com.tj.portfolio.ui.sourceUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * THE ETF TAB'S CLAUDE VIEW, RENDERED (2026-12-05) - a pick card shows Claude's case AND the
 * app's own numbers, each labelled as whose they are; the header switches between Claude's list
 * and the app's ranking and says when a review has aged; the insights block opens to the score's
 * seven parts without inventing a zero for anything unmeasured.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EtfReviewUi1205Test {

    @get:Rule val rule = createComposeRule()

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            PortfolioTheme(dark = false) {
                Box(Modifier.fillMaxSize()) { Column(Modifier.verticalScroll(rememberScrollState())) { content() } }
            }
        }
    }

    private val pick = EtfPick(
        rank = 1, symbol = "VOO", name = "Vanguard S&P 500 ETF", verdict = EtfPick.STRONG_BUY,
        conviction = 9, category = "US large-cap index", role = "core", allocationPct = 25.0,
        why = "The cheapest way to own the US market's leaders.", risks = "A broad sell-off.",
        portfolioNote = "Overlaps your Apple shares.", alternatives = listOf("IVV", "SPLG")
    )

    private val facts = EtfFacts(
        expenseRatio = 0.03, netAssets = 1.4e12, yieldPct = 1.2, oneYearPct = 15.0,
        threeYearAnnualPct = 14.0, fiveYearAnnualPct = 13.0,
        pillars = EtfPillars(16.0, 18.0, 14.0, 7.0, 14.0, 12.0, 0.0, holdingsChecked = false),
        holdings = EtfHoldingsBrief(
            top = listOf(FundHolding("AAPL", "Apple", 0.07), FundHolding("MSFT", "Microsoft", 0.065)),
            topPct = 0.35, stockPct = 0.99
        ),
        read = "very cheap, steady, in an uptrend"
    )
    private val row = ResearchRow(symbol = "VOO", name = "Vanguard S&P 500 ETF", price = 590.12,
        changePct = 0.5, score = 81, reasons = listOf("Costs 0.03% a year"), etf = facts)

    @Test fun `a pick card shows Claude's case beside the app's own numbers`() {
        show {
            EtfPickCard(pick, row, appRank = 3, owned = true, followed = false,
                held = setOf("AAPL", "VOO"), onOpen = {})
        }
        rule.onNodeWithText("VOO").assertExists()
        rule.onNodeWithText("STRONG BUY").assertExists()
        rule.onNodeWithText("OWNED").assertExists()
        rule.onNodeWithText("#1").assertExists()
        rule.onNodeWithText("CLAUDE'S CASE").assertExists()
        rule.onNodeWithText(pick.why).assertExists()
        rule.onNodeWithText("THE APP'S SCORE 81/100 · #3 IN ITS RANKING").assertExists()
        rule.onNodeWithText("Conviction 9/10 · core · suggested 25% of the portfolio · US large-cap index").assertExists()
        // The stocks Tj already owns inside the fund - the portfolio question a card answers first.
        rule.onNodeWithText("You already own AAPL directly - 7% of this fund").assertExists()
        rule.onNodeWithText("5Y / yr").assertExists()
    }

    @Test fun `a pick the app has not scored says so instead of borrowing a score`() {
        show {
            EtfPickCard(pick.copy(symbol = "NEWF", verdict = EtfPick.BUY), row = null, appRank = 0,
                owned = false, followed = false, held = emptySet(), onOpen = {})
        }
        rule.onNodeWithText("THE APP HAS NOT SCORED THIS FUND").assertExists()
        rule.onNodeWithText("BUY").assertExists()
        rule.onNodeWithText("5Y / yr").assertDoesNotExist()
    }

    @Test fun `the header switches between Claude's list and the app's ranking`() {
        var picked = ""
        var removed = false
        val review = EtfReview(asOf = "2026-12-05", writtenAt = System.currentTimeMillis(), via = "Claude app",
            summary = "Own the market cheaply.", marketView = "Rates are easing.",
            picks = listOf(pick), sources = listOf("Outlook - https://example.com/a"))
        show {
            EtfReviewHeader(review, ETF_VIEW_CLAUDE, appCount = 40, onView = { picked = it },
                onRemove = { removed = true }, onOpenUrl = { _, _ -> })
        }
        rule.onNodeWithText("CLAUDE'S ETF REVIEW").assertExists()
        rule.onNodeWithText("Own the market cheaply.").assertExists()
        rule.onNodeWithText("Claude's list (1)").assertExists()
        rule.onNodeWithText("App's ranking (40)").performClick()
        assertEquals(ETF_VIEW_APP, picked)
        rule.onNodeWithText("Remove this review").performClick()
        assertTrue("remove only asks - the screen confirms", removed)
        // Behind a toggle until asked for.
        rule.onNodeWithText("Rates are easing.").assertDoesNotExist()
        rule.onNodeWithText("▸ Claude's market view").performClick()
        rule.onNodeWithText("Rates are easing.").assertExists()
        rule.onNodeWithText("Written 10 days ago", substring = true).assertDoesNotExist()
    }

    @Test fun `an old review says it is old`() {
        val tenDays = System.currentTimeMillis() - 10L * 86_400_000L
        show {
            EtfReviewHeader(EtfReview(writtenAt = tenDays, picks = listOf(pick)), ETF_VIEW_CLAUDE, 40,
                onView = {}, onRemove = {}, onOpenUrl = { _, _ -> })
        }
        rule.onNodeWithText("Written 10 days ago", substring = true).assertExists()
    }

    @Test fun `insights open to the score's parts and say what was not checked`() {
        show { EtfInsights("VOO", facts, held = emptySet()) }
        rule.onNodeWithText("Very cheap, steady, in an uptrend").assertExists()
        rule.onNodeWithText("Long-run return").assertDoesNotExist()
        rule.onNodeWithText("▸ Score breakdown & top holdings").performClick()
        rule.onNodeWithText("Long-run return").assertExists()
        rule.onNodeWithText("16/20").assertExists()
        rule.onNodeWithText("not checked").assertExists()
        rule.onNodeWithText("MSFT").assertExists()
    }

    @Test fun `the avoid card lists owned funds first`() {
        show {
            EtfAvoidCard(listOf(EtfAvoid("ARKK", "Too concentrated."), EtfAvoid("SPY", "Swap for VOO.")),
                owned = setOf("SPY"), onOpen = {})
        }
        rule.onNodeWithText("CLAUDE WOULD AVOID FOR NOW").assertExists()
        rule.onNodeWithText("OWNED").assertExists()
        rule.onNodeWithText("Swap for VOO.").assertExists()
    }

    // ================================================================== the helpers

    @Test fun `review age is by New York calendar day`() {
        val now = 1_765_000_000_000L
        assertEquals("today", reviewAge(now - 60_000L, now))
        assertEquals("3 days ago", reviewAge(now - 3 * 86_400_000L, now))
        assertEquals("", reviewAge(0L, now))
        assertEquals(0L, reviewAgeDays(0L, now))
        assertEquals(3L, reviewAgeDays(now - 3 * 86_400_000L, now))
    }

    @Test fun `meta line and allocation formatting`() {
        assertEquals("20%", fmtAlloc(20.0))
        assertEquals("2.5%", fmtAlloc(2.5))
        assertEquals("", pickMeta(EtfPick(1, "X")))
        assertEquals("Conviction 7/10 · income", pickMeta(EtfPick(1, "X", conviction = 7, role = "income")))
    }

    @Test fun `owned overlap ignores the fund itself and blank symbols`() {
        val f = EtfFacts(holdings = EtfHoldingsBrief(top = listOf(
            FundHolding("AAPL", "Apple", 0.07), FundHolding("", "Cash", 0.02),
            FundHolding("QQQ", "Itself", 0.5), FundHolding("NVDA", "NVIDIA", 0.06))))
        val (mine, share) = ownedOverlap("QQQ", f, setOf("AAPL", "NVDA", "QQQ"))
        assertEquals(listOf("AAPL", "NVDA"), mine)
        assertEquals(0.13, share, 1e-9)
        assertTrue(ownedOverlap("QQQ", EtfFacts(), setOf("AAPL")).first.isEmpty())
    }

    @Test fun `source links are found inside a source line`() {
        assertEquals("https://example.com/a", sourceUrl("Outlook - Example - https://example.com/a."))
        assertEquals("https://x.io/p?q=1", sourceUrl("(https://x.io/p?q=1)"))
        assertNull(sourceUrl("Morningstar, December 2026"))
    }

    @Test fun `unmeasured pillars are flagged, not zeroed`() {
        val lines = pillarLines(EtfPillars(longRun = 10.0, holdingsChecked = false, withHistory = false))
        assertEquals(7, lines.size)
        assertTrue("published returns still count without history", lines[0].known)
        assertFalse("no history, no hold record", lines[1].known)
        assertFalse("no history, no risk measure", lines[3].known)
        assertFalse("holdings unread", lines[6].known)
        assertTrue("cost is always measured", lines[4].known)
    }
}

package com.tj.portfolio

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicDetails
import com.tj.portfolio.data.PublicLot
import com.tj.portfolio.data.PublicLots
import com.tj.portfolio.data.PublicOrder
import com.tj.portfolio.data.PublicPosition
import com.tj.portfolio.data.PublicSnapshot
import com.tj.portfolio.data.PublicTxn
import com.tj.portfolio.domain.PublicChart
import com.tj.portfolio.domain.PublicPrefs
import com.tj.portfolio.domain.PublicSort
import com.tj.portfolio.ui.PortfolioTheme
import com.tj.portfolio.ui.PublicDetailsContent
import com.tj.portfolio.ui.PublicDetailsState
import com.tj.portfolio.ui.PublicHoldingsContent
import com.tj.portfolio.ui.PublicPositionCard
import com.tj.portfolio.ui.PublicState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Public view at the tablet's size and font scale, drawn from hand-made accounts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w565dp-h916dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PublicUiTest {
    @get:Rule val rule = createComposeRule()

    /** A Wednesday, 15:00 New York; the same session a minute later. */
    private val at = 1_781_722_800_000L

    private fun pos(s: String, value: Double, day: Double, cost: Double = 0.0, type: String = "EQUITY", name: String = "$s Inc") =
        PublicPosition(s, name, type, 10.0, value, 0.0, day, 0.0, cost, if (cost > 0) value - cost else 0.0, 0.0)

    private fun acct(id: String, cash: Double, p: List<PublicPosition>, orders: List<PublicOrder> = emptyList(), asOf: Long = 0) =
        PublicAccount(id, "Account $id", "BROKERAGE", p.sumOf { it.value } + cash, cash, 5.0, p, orders, asOf)

    private val two = PublicSnapshot(at, listOf(
        acct("1", 150.0, listOf(pos("AAPL", 900.0, -20.0, 1000.0), pos("VOO", 500.0, 12.0))),
        acct("2", 0.0, listOf(pos("AAPL", 100.0, -2.0), pos("BTC", 300.0, 0.0, 100.0, "CRYPTO")))
    ))

    private var prefs by mutableStateOf(PublicPrefs())
    private var root: android.view.View? = null
    private val opened = ArrayList<String>()

    private fun show(st: PublicState, now: Long = at + 60_000L) = rule.setContent {
        PortfolioTheme(dark = false) {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.2f)) {
                root = androidx.compose.ui.platform.LocalView.current
                PublicHoldingsContent(st, prefs, now, { prefs = it }, { opened += "refresh" }, { opened += it }, { androidx.compose.material3.Text("LINE") })
            }
        }
    }

    private fun ready(s: PublicSnapshot, error: String? = null) = PublicState(loaded = true, connected = true, snapshot = s, error = error)

    private fun scrollTo(text: String) = rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text, substring = true))

    private fun top(text: String) = rule.onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes().minOf { it.positionInRoot.y }

    @Test fun headerSaysTotalTodayGainAndAge() {
        show(ready(two))
        rule.onNodeWithText("$1,950.00").assertExists()
        rule.onNodeWithText("Today -$10.00 (-0.51%)").assertExists()
        rule.onNodeWithText("Total gain +$100.00 (+9.09%)").assertExists()
        rule.onNodeWithText("Cash $150.00 (8%) · 3 holdings · 2 accounts").assertExists()
        rule.onNodeWithText("Updated 1m ago").assertExists()
    }

    @Test fun figuresFromAnEarlierSessionAreNotCalledToday() {
        show(ready(two), at + 2 * 86_400_000L)
        rule.onNodeWithText("Last session -$10.00 (-0.51%)").assertExists()
        assertTrue(rule.onAllNodesWithText("Today", substring = true).fetchSemanticsNodes().isEmpty())
    }

    @Test fun sortingTurnsAndIsKept() {
        prefs = PublicPrefs(chart = PublicChart.TIME)
        show(ready(two))
        scrollTo("Crypto")
        assertTrue(top("AAPL") < top("VOO") && top("VOO") < top("BTC"))
        rule.onNodeWithText("Sort: Value ▼").performClick()
        rule.onNodeWithText("Today $").performClick()
        rule.waitForIdle()
        assertEquals(PublicSort.DAY_USD, prefs.sort)
        assertTrue(top("VOO") < top("BTC") && top("BTC") < top("AAPL"))
        rule.onNodeWithText("Sort: Today $ ▼").performClick()
        rule.onNodeWithText("Today $ ▼").performClick()
        rule.waitForIdle()
        assertTrue(prefs.reversed)
        rule.onNodeWithText("Sort: Today $ ▲").assertExists()
        assertTrue(top("AAPL") < top("VOO"))
    }

    @Test fun byAccountPutsEachAccountsCardOverItsHoldings() {
        prefs = PublicPrefs(chart = PublicChart.TIME)
        show(ready(two))
        rule.onNodeWithText("All accounts").assertHeightIsAtLeast(48.dp)
        scrollTo("in 2 accounts")
        rule.onNodeWithText("By account").performClick()
        rule.waitForIdle()
        assertTrue(prefs.byAccount)
        assertTrue(rule.onAllNodesWithText("in 2 accounts", substring = true).fetchSemanticsNodes().isEmpty())
        scrollTo("Account 2")
        scrollTo("BTC")
    }

    @Test fun aStockOpensAndACoinDoesNot() {
        prefs = PublicPrefs(chart = PublicChart.TIME)
        show(ready(two))
        scrollTo("VOO")
        rule.onNode(hasClickAction() and hasText("VOO")).performClick()
        assertEquals(listOf("VOO"), opened)
        scrollTo("BTC")
        assertTrue(rule.onAllNodes(hasClickAction() and hasText("BTC")).fetchSemanticsNodes().isEmpty())
    }

    @Test fun aMissingCostIsADash() {
        prefs = PublicPrefs(chart = PublicChart.TIME)
        show(ready(two))
        scrollTo("VOO")
        rule.onNodeWithText("Total —").assertExists()
    }

    @Test fun nothingSavedNothingHeldAndAnError() {
        var st by mutableStateOf(PublicState(connected = true, refreshing = true))
        rule.setContent { PortfolioTheme(dark = false) { PublicHoldingsContent(st, prefs, at, {}, { opened += "refresh" }, {}, {}) } }
        rule.onNodeWithText("Loading your Public accounts…").assertExists()
        st = PublicState(connected = true, error = "No answer.")
        rule.onNodeWithText("No answer.").assertExists()
        rule.onNodeWithText("Try again").performClick()
        assertEquals(listOf("refresh"), opened)
        st = ready(PublicSnapshot(at, listOf(acct("1", 150.0, emptyList()))), "No answer.")
        rule.onNodeWithText("No positions. Cash $150.00.").assertExists()
        rule.onNodeWithText("Last refresh problem: No answer. Showing the last snapshot.").assertExists()
    }

    @Test fun anOldAccountSaysSoAndTheOrdersOpen() {
        val orders = List(11) { PublicOrder("S$it", "BUY", "LIMIT", "NEW", "0", "25") }
        prefs = PublicPrefs(chart = PublicChart.TIME)
        show(ready(PublicSnapshot(at, listOf(acct("1", 1.0, listOf(pos("AAPL", 900.0, 1.0)), orders, asOf = at - 7_200_000L)))))
        scrollTo("Figures from 2h ago")
        rule.onNodeWithText("BUY S0 $25.00 LIMIT NEW").assertExists()
        scrollTo("+3 more orders")
        rule.onNodeWithText("+3 more orders").performClick()
        scrollTo("BUY S10")
    }

    @Test fun aLongAmountBesideALongNameIsNeverCutOff() {
        val long = PublicSnapshot(at, listOf(acct("1", 0.0, listOf(
            pos("BRKB", 1_234_567.89, -12_345.67, 1_000_000.0, name = "Berkshire Hathaway Incorporated Class B Common Stock")))))
        prefs = PublicPrefs(chart = PublicChart.TIME)
        show(ready(long))
        scrollTo("BRKB")
        listOf("$1,234,567.89", "Today -$12,345.67 (-0.99%)", "Total +$234,567.89 (+23.46%)").forEach { t ->
            val nodes = rule.onAllNodesWithText(t, useUnmergedTree = true)
            repeat(nodes.fetchSemanticsNodes().size) { i ->
                val out = ArrayList<TextLayoutResult>()
                nodes[i].fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(out)
                assertFalse("$t is cut off", out[0].isLineEllipsized(0) || out[0].didOverflowWidth)
            }
        }
    }

    @Test fun shot() {
        fun save(name: String) = java.io.File("/tmp/claude-0/s/311901109713/scratchpad/$name.png").outputStream().use {
            val b = android.graphics.Bitmap.createBitmap(root!!.width, root!!.height, android.graphics.Bitmap.Config.ARGB_8888)
            rule.runOnUiThread { root!!.draw(android.graphics.Canvas(b)) }
            b.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
        val s = PublicSnapshot(at, listOf(
            acct("1", 150.0, List(11) { pos("S%02d".format(it), 100.0 + it * it * 40, (it - 5) * 3.1, 200.0 + it * 300) }),
            acct("2", 20.0, listOf(pos("S03", 1_234_5.89, -345.67, 10_000.0, name = "Berkshire Hathaway Incorporated Class B Common Stock"), pos("BTC", 300.0, 0.0, 100.0, "CRYPTO")))))
        show(ready(s))
        save("size")
        prefs = prefs.copy(chart = PublicChart.TODAY); rule.waitForIdle(); save("today")
        scrollTo("BTC"); save("rows")
    }

    @Test fun everyChartDrawsForOneEightAndThirtyHoldings() {
        var n by mutableStateOf(1)
        rule.setContent {
            PortfolioTheme(dark = false) {
                val s = PublicSnapshot(at, listOf(acct("1", 10.0, List(n) { pos("S%02d".format(it), 100.0 + it, -1.0 - it, 200.0) })))
                PublicHoldingsContent(ready(s), prefs, at, { prefs = it }, {}, { opened += it }, { androidx.compose.material3.Text("LINE") })
            }
        }
        for (k in listOf(1, 8, 30)) {
            n = k
            rule.onNodeWithText("Size").performClick()
            rule.onNode(hasContentDescription("Largest: S", substring = true)).assertExists()
            rule.onNodeWithText("Today").performClick()
            rule.onNode(hasContentDescription("Today: best S00 -$1.00", substring = true)).assertExists()
            rule.onNodeWithText("Total").performClick()
            rule.onNode(hasContentDescription("Total gain: best", substring = true)).assertExists()
            rule.onNodeWithText("Over time").performClick()
            rule.onNodeWithText("LINE").assertExists()
        }
        assertEquals(PublicChart.TIME, prefs.chart)
    }

    @Test fun activityAndLotsShowWhatIsStored() {
        val d = PublicDetails(at, listOf(
            PublicTxn("1", "2026-05-01T10:00:00Z", "MONEY_MOVEMENT", "DEPOSIT", "", "", "", 100.0, 0.0, 0.0),
            PublicTxn("1", "2026-05-01T10:00:00Z", "TRADE", "", "VOO", "BUY", "", -500.0, 2.0, 0.12),
            PublicTxn("1", "2026-05-01T10:00:00Z", "MONEY_MOVEMENT", "", "", "", "", 1.0, 0.0, 0.0)
        ), listOf(PublicLots("1", 1.0, 2.0, 3.0, listOf(PublicLot("1", "AAPL", "Apple", 12.0, 100.0, 187.2, 2246.4, 5.0, 5.0, 0.0)))), "")
        var activity by mutableStateOf(true)
        var st by mutableStateOf(PublicDetailsState(details = d))
        rule.setContent { PortfolioTheme(dark = false) { PublicDetailsContent(st, mapOf("1" to "Main"), activity, at) { opened += it } } }
        rule.onNodeWithText("Deposit").assertExists()
        rule.onNodeWithText("Buy VOO").assertExists()
        rule.onNodeWithText("Money movement").assertExists()
        rule.onNodeWithText("2026-05-01 · 2 sh · Fee $0.12 · Main").assertExists()
        activity = false
        rule.onNodeWithText("12 sh at $187.20 · cost $100.00", useUnmergedTree = true).assertExists()
        rule.onNode(hasClickAction() and hasText("AAPL")).performClick()
        assertEquals(listOf("AAPL"), opened)
        st = PublicDetailsState(details = PublicDetails(at, emptyList(), emptyList(), ""))
        rule.onNodeWithText("No open tax lots.").assertExists()
        activity = true
        rule.onNodeWithText("No activity in the last 90 days.").assertExists()
    }

    @Test fun theStockPagesCardListsEachAccountOnlyWhenThereAreTwo() {
        var sym by mutableStateOf("AAPL")
        rule.setContent { PortfolioTheme(dark = false) { androidx.compose.foundation.layout.Column { PublicPositionCard(two, sym, at) } } }
        rule.onNodeWithText("IN YOUR PUBLIC ACCOUNT").assertExists()
        rule.onNodeWithText("Account 2").assertExists()
        sym = "VOO"
        rule.waitForIdle()
        rule.onNodeWithText("$500.00").assertExists()
        assertTrue(rule.onAllNodesWithText("Account 1").fetchSemanticsNodes().isEmpty())
        sym = "MSFT"
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("IN YOUR PUBLIC ACCOUNT").fetchSemanticsNodes().isEmpty())
    }
}

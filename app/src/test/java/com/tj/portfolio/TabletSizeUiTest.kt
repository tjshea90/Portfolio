package com.tj.portfolio

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.Db
import com.tj.portfolio.data.Keys
import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicPosition
import com.tj.portfolio.data.PublicSnapshot
import com.tj.portfolio.data.Quote
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.domain.PortfolioTotals
import com.tj.portfolio.domain.Position
import com.tj.portfolio.domain.PublicChart
import com.tj.portfolio.domain.PublicPrefs
import com.tj.portfolio.data.PlMode
import com.tj.portfolio.ui.PortfolioTheme
import com.tj.portfolio.ui.PortfolioViewModel
import com.tj.portfolio.ui.PublicHoldingsContent
import com.tj.portfolio.ui.PublicState
import com.tj.portfolio.ui.Row
import com.tj.portfolio.ui.SettingsScreen
import com.tj.portfolio.ui.StockRowItem
import com.tj.portfolio.ui.SummaryHeader
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** F45: seven-figure amounts at this tablet's size and font scale; no figure may be cut off. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w565dp-h916dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TabletSizeUiTest {
    @get:Rule val rule = createComposeRule()

    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before fun setUp() { app.deleteDatabase(Db.DB_NAME) }
    @After fun tearDown() { app.deleteDatabase(Db.DB_NAME) }

    private fun show(content: @Composable () -> Unit) = rule.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.2f)) {
            PortfolioTheme(dark = false) { content() }
        }
    }

    /**
     * Every composed text that holds a money or percent figure is drawn whole. Each string in
     * [expected] must be among them, so an empty screen cannot pass.
     */
    private fun assertNoFigureCut(vararg expected: String) {
        rule.waitForIdle()
        val nodes = rule.onAllNodes(
            SemanticsMatcher("has a text layout") { SemanticsActions.GetTextLayoutResult in it.config },
            useUnmergedTree = true
        ).fetchSemanticsNodes()
        val seen = ArrayList<String>()
        val cut = ArrayList<String>()
        for (n in nodes) {
            val out = ArrayList<TextLayoutResult>()
            n.config[SemanticsActions.GetTextLayoutResult].action!!(out)
            val r = out.firstOrNull() ?: continue
            val text = n.config.getOrNull(SemanticsProperties.EditableText)?.text
                ?: r.layoutInput.text.text
            if (!FIGURE.containsMatchIn(text)) continue
            seen += text
            val lines = 0 until r.lineCount
            val why = listOfNotNull(
                "ellipsis".takeIf { lines.any { r.isLineEllipsized(it) } },
                "lines missing".takeIf { r.getLineEnd(r.lineCount - 1) < r.layoutInput.text.length },
                "too tall".takeIf { r.didOverflowHeight },
                "wider than its box".takeIf { lines.any { r.getLineRight(it) > r.size.width + 1f } },
                "number broken over lines".takeIf { BARE.matches(text) && r.lineCount > 1 },
                "no room".takeIf { n.size.width <= 0 || n.size.height <= 0 }
            )
            if (why.isNotEmpty()) cut += "'$text' $why size=${r.size} lines=${r.lineCount}"
        }
        assertTrue("cut off: $cut", cut.isEmpty())
        expected.forEach { e -> assertTrue("$e is not on screen; saw $seen", seen.any { e in it }) }
    }

    @Test fun aStockRowWithSevenFigures() {
        val price = 1_234.56789
        val row = Row(
            "BRKB", "Berkshire Hathaway Incorporated Class B Common Stock",
            Position("BRKB", 1_000.0, 100_000.0, 0.0, 0L),
            Quote("BRKB", price = price, prevClose = 2_469.13578), watchOnly = false
        )
        show { Column(Modifier.verticalScroll(rememberScrollState())) { StockRowItem(row, {}, {}) } }
        assertNoFigureCut("$1,234,567.89", "-$1,234,567.89", "+$1,134,567.89")
    }

    @Test fun theSummaryWithSevenFigures() {
        val m = 1_234_567.89
        val t = PortfolioTotals(
            marketValue = m, cash = m, totalEquity = 12_345_678.90, netDeposits = m, costBasis = m,
            realized = m, unrealized = -m, unrealizedPct = -99.99, totalGain = m, totalGainPct = 1_234.56,
            dayGain = -m, dayGainPct = -50.0, dividends = m, fees = m,
            brokerDayGain = m, brokerDayGainPct = 50.0, boughtTodayCount = 2
        )
        show {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SummaryHeader(t, System.currentTimeMillis(), null, PlMode.DOLLAR, {})
            }
        }
        rule.onNodeWithText("Show the detailed numbers").performScrollTo().performClick()
        assertNoFigureCut("$12,345,678.90", "-$1,234,567.89", "+1,234.56%", "Your broker will show +$1,234,567.89")
    }

    @Test fun thePublicScreenWithSevenFigures() {
        val at = 1_781_722_800_000L
        val pos = PublicPosition(
            "BRKB", "Berkshire Hathaway Incorporated Class B Common Stock", "EQUITY", 1_234.5678,
            1_234_567.89, 0.0, -12_345.67, 0.0, 1_000_000.0, 234_567.89, 0.0
        )
        val snap = PublicSnapshot(at, listOf(PublicAccount("1", "Account 1", "BROKERAGE", 2_469_135.78,
            1_234_567.89, 5.0, listOf(pos), emptyList(), 0)))
        show {
            PublicHoldingsContent(
                PublicState(loaded = true, connected = true, snapshot = snap), PublicPrefs(chart = PublicChart.TIME),
                at + 60_000L, {}, {}, {}, {}
            )
        }
        assertNoFigureCut("$2,469,135.78", "-$12,345.67")
        rule.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("BRKB", substring = true))
        assertNoFigureCut("$1,234,567.89")
    }

    @Test fun settingsWithSevenFigures() {
        Db(app).let { db ->
            db.set(Keys.USE_CASH_OVERRIDE, "true")
            db.set(Keys.CASH_OVERRIDE, "1234567.89")
            db.insertTxn(Txn(type = TxnType.BUY, symbol = "BRKB", quantity = 1.0, price = 100.0,
                amount = -1_234_667.89, fees = 1_234_567.89, date = 1_781_722_800_000L))
        }
        val vm = PortfolioViewModel(app).also { ShadowLooper.idleMainLooper() }
        show { SettingsScreen(vm) }
        assertNoFigureCut("1234567.89", "$1,234,567.89")
        // The message under the field names the amount still in use.
        rule.onNodeWithText("1234567.89").performScrollTo().performTextReplacement("x")
        assertNoFigureCut("Still using $1,234,567.89")
    }

    private companion object {
        /** A money amount, a percentage, or a long plain number (the cash field). */
        val FIGURE = Regex("""\$\d|\d%|\d{4,}\.\d""")
        /** A text that is nothing but one figure. */
        val BARE = Regex("""[+\-]?\$?[\d,]+(\.\d+)?%?""")
    }
}

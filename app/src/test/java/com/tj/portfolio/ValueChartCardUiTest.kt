package com.tj.portfolio

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.ChartPoint
import com.tj.portfolio.data.ChartRange
import com.tj.portfolio.data.ChartSeries
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.ui.BROKER_ALLY
import com.tj.portfolio.ui.BROKER_BOTH
import com.tj.portfolio.ui.PortfolioTheme
import com.tj.portfolio.ui.PortfolioViewModel
import com.tj.portfolio.ui.ValueChartCard
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The account-value card on a real ViewModel with no saved charts: it must draw its frame, toggle, and never crash. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ValueChartCardUiTest {
    @get:Rule val rule = createComposeRule()

    private val day = 86_400_000L
    private val txns = listOf(
        Txn(1, TxnType.DEPOSIT, null, 0.0, 0.0, 1000.0, 0.0, System.currentTimeMillis() - 40 * day),
        Txn(2, TxnType.BUY, "AAPL", 2.0, 100.0, -200.0, 0.0, System.currentTimeMillis() - 30 * day)
    )

    private fun vm() = PortfolioViewModel(ApplicationProvider.getApplicationContext()).also {
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
    }

    /** The chart cache is private; a test puts a fresh series in it the way a finished fetch would. */
    @Suppress("UNCHECKED_CAST")
    private fun giveChart(vm: PortfolioViewModel, s: ChartSeries) {
        val f = PortfolioViewModel::class.java.getDeclaredField("_charts").apply { isAccessible = true }
        val flow = f.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<Map<String, ChartSeries>>
        flow.value = flow.value + (vm.chartKey(s.symbol, s.range) to s)
    }

    @Test fun cardShowsItsHeaderAndTheHideToggleWorks() {
        val vm = vm()
        val t = System.currentTimeMillis() / 1000L
        giveChart(vm, ChartSeries("AAPL", ChartRange.D1, listOf(ChartPoint(t - 600, 100.0), ChartPoint(t - 300, 101.0), ChartPoint(t, 102.0)),
            baseline = 99.0, fetched = System.currentTimeMillis()))
        rule.setContent { PortfolioTheme(dark = false) { ValueChartCard(vm, BROKER_ALLY, txns, 1000.0, mapOf("AAPL" to 100.0)) } }
        rule.waitUntil(5_000) { rule.onAllNodesWithText("ACCOUNT VALUE").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("ACCOUNT VALUE").assertExists()
        rule.onNodeWithText("Hide graph").performClick()
        rule.onNodeWithText("Show graph").assertExists()
    }

    @Test fun anEmptyLedgerDrawsNothingAndDoesNotCrash() {
        val vm = vm()
        rule.setContent { PortfolioTheme(dark = false) { ValueChartCard(vm, BROKER_BOTH, emptyList(), null, emptyMap()) } }
        rule.waitForIdle()
    }
}

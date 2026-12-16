package com.tj.portfolio

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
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

    @Test fun cardShowsItsHeaderAndTheHideToggleWorks() {
        val vm = vm()
        rule.setContent { PortfolioTheme(dark = false) { ValueChartCard(vm, BROKER_ALLY, txns, 1000.0, mapOf("AAPL" to 100.0)) } }
        rule.waitForIdle()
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

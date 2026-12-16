package com.tj.portfolio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import com.tj.portfolio.domain.DivHolding
import com.tj.portfolio.domain.DivItem
import com.tj.portfolio.domain.DivStatus
import com.tj.portfolio.domain.DividendReport
import com.tj.portfolio.ui.DividendsContent
import com.tj.portfolio.ui.PortfolioTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/**
 * Two identical rows (a double-tapped manual dividend, or two ledger dividends with no provider
 * event, whose ex-date is null) used to give two LazyColumn items the same key, which throws
 * "Key was already used" and closed the app on every visit to the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h2000dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DuplicateKeysUiTest {
    @get:Rule val rule = createComposeRule()

    @Test fun twoIdenticalDividendRowsDoNotCrashTheList() {
        val today = LocalDate.of(2026, 10, 22)
        val paid = DivItem("KO", null, today.minusDays(10), false, 0.5, 100.0, 50.0, DivStatus.RECEIVED)
        val due = DivItem("KO", null, today.plusDays(10), true, 0.5, 100.0, 50.0, DivStatus.PROJECTED)
        val r = DividendReport(
            today, listOf(paid, paid), listOf(due, due), emptyList(),
            100.0, 100.0, 0.0, 100.0, 100.0, 100.0, 100.0, 200.0, 2.0, 1, 1
        )
        rule.setContent { PortfolioTheme(dark = false) { Box(Modifier.fillMaxSize()) { DividendsContent(r, false, false, 0L, 0) {} } } }
        rule.waitForIdle()
    }
}

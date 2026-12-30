package com.tj.portfolio

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicSnapshot
import com.tj.portfolio.domain.PublicChart
import com.tj.portfolio.domain.PublicPrefs
import com.tj.portfolio.domain.PublicSort
import com.tj.portfolio.ui.BROKER_PUBLIC
import com.tj.portfolio.ui.CombinedCard
import com.tj.portfolio.ui.PortfolioTheme
import com.tj.portfolio.ui.PortfolioViewModel
import com.tj.portfolio.ui.PublicState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PublicPrefsTest {
    @get:Rule val rule = createComposeRule()

    private fun vm() = PortfolioViewModel(ApplicationProvider.getApplicationContext()).also { ShadowLooper.idleMainLooper() }

    private fun until(done: () -> Boolean) {
        val end = System.currentTimeMillis() + 5_000
        while (!done() && System.currentTimeMillis() < end) { ShadowLooper.idleMainLooper(); Thread.sleep(20) }
    }

    @Test fun theChoicesAreThereAfterARestartOfTheApp() {
        val want = PublicPrefs(BROKER_PUBLIC, PublicSort.GAIN_PCT, true, true, PublicChart.TOTAL)
        val first = vm()
        first.setPublicPrefs(want)
        until { com.tj.portfolio.data.Db.get(ApplicationProvider.getApplicationContext()).get(com.tj.portfolio.data.Keys.PUBLIC_CHART) == "total" }
        val second = vm()
        assertEquals(PublicPrefs(), second.publicPrefs.value)      // nothing is read at start-up
        second.loadPublic()
        until { second.publicPrefs.value == want }
        assertEquals(want, second.publicPrefs.value)
    }

    /** F33: Public alone was shown as the combined total while Ally was unknown. */
    @Suppress("UNCHECKED_CAST")
    @Test fun noCombinedTotalWhileAllyIsUnknown() {
        val vm = vm()
        val f = PortfolioViewModel::class.java.getDeclaredField("_public").apply { isAccessible = true }
        (f.get(vm) as kotlinx.coroutines.flow.MutableStateFlow<PublicState>).value = PublicState(
            loaded = true, connected = true,
            snapshot = PublicSnapshot(System.currentTimeMillis(), listOf(PublicAccount("1", "A", "", 100.0, 0.0, 0.0, emptyList(), emptyList())))
        )
        rule.setContent { PortfolioTheme(dark = false) { CombinedCard(null, null, vm) } }
        rule.onNodeWithText("Ally value is loading. Public: $100.00").assertExists()
    }
}

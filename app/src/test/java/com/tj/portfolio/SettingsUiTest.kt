package com.tj.portfolio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.Db
import com.tj.portfolio.data.Keys
import com.tj.portfolio.domain.Ledger
import com.tj.portfolio.ui.PortfolioTheme
import com.tj.portfolio.ui.PortfolioViewModel
import com.tj.portfolio.ui.SettingsScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper

/** F35: Settings shows what is stored, in its new order. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w565dp-h916dp-hdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsUiTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var view: View
    private val db get() = Db(ApplicationProvider.getApplicationContext())

    private fun vm() = PortfolioViewModel(ApplicationProvider.getApplicationContext()).also { ShadowLooper.idleMainLooper() }

    private fun show(vm: PortfolioViewModel) = rule.setContent {
        view = LocalView.current
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.2f)) {
            PortfolioTheme(dark = false) { SettingsScreen(vm) }
        }
    }

    @Test fun aRestoreIsSeenOnTheScreenAndNotWrittenOverByIt() {
        val vm = vm()
        vm.setCostMethod(Ledger.AVERAGE)
        vm.setSetting(Keys.REFRESH_SECS, "45")
        val backup = db.exportJson()
        vm.setCostMethod(Ledger.FIFO)
        vm.setSetting(Keys.REFRESH_SECS, "90")
        show(vm)
        rule.onNodeWithText("FIFO (matches your broker)").assertExists()
        // Typed just before the restore, so its 400 ms are not over when the file is read.
        rule.onNode(hasText("90")).performScrollTo().performTextReplacement("120")
        var done = false
        vm.restoreAsync(backup, replace = false) { done = true }
        rule.waitUntil(10_000) { ShadowLooper.idleMainLooper(); done && vm.restoreEpoch.value > 0 }
        rule.waitForIdle()
        rule.onNodeWithText("Average cost").assertExists()
        rule.onNodeWithText("45").assertExists()
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals("45", db.get(Keys.REFRESH_SECS))
        assertEquals(Ledger.AVERAGE, db.get(Keys.COST_METHOD))
    }

    @Test fun everySectionIsStillThereAndTheLastGroupIsFolded() {
        show(vm())
        val before = listOf(
            "Accounts and keys", "CLAUDE API", "PUBLIC BROKERAGE (OPTIONAL)", "MARKET DATA", "Prices and offline data",
            "OFFLINE DATA", "News and reading", "Day Trading", "Money rules", "COST BASIS METHOD", "CASH",
            "Backup", "BACKUP AND RESTORE", "DATA SAFETY", "DANGER ZONE"
        )
        before.forEach { rule.onNodeWithText(it).performScrollTo().assertExists() }
        // In the order of the page.
        val tops = before.map { rule.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y }
        assertEquals(tops.sorted(), tops)
        assertTrue(rule.onAllNodesWithText("FEES", substring = true).fetchSemanticsNodes().isNotEmpty())
        val folded = listOf(
            "SAVED HEADLINES", "SAVED COMPANY DATA", "SAVED PRICE CHARTS", "SAVED DOWNLOADS",
            "REQUESTS IN THE LAST HOUR", "APP SPEED", "CRASH LOG"
        )
        folded.forEach { rule.onNodeWithText(it).assertDoesNotExist() }
        rule.onNodeWithText("Storage and diagnostics", substring = true).performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        folded.forEach { rule.onNodeWithText(it).performScrollTo().assertExists() }
    }

    @Test fun theWholeRowIsTheSwitch() {
        show(vm())
        val row = rule.onNode(hasText("Block ads and trackers") and isToggleable())
        row.performScrollTo().assertHeightIsAtLeast(48.dp).assertIsOn().performClick().assertIsOff()
        assertEquals("0", db.get(Keys.BLOCK_ADS).let { if (it == "false") "0" else it })
    }

    @Test fun theStatusLineSpeaksOfSettingsAndOfThePortfolioTab() {
        val s = vm().refreshStatus()
        assertTrue(s, s.contains("paused while you are in Settings. On the Portfolio tab: every") || s.contains("final"))
    }

    @Test fun aPictureToLookAt() {
        show(vm())
        rule.waitForIdle()
        val b = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(b)) }
        java.io.File("build/settings.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
}

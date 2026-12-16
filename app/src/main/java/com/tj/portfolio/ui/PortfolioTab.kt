package com.tj.portfolio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** The three halves of the Portfolio tab. */
const val PF_HOLDINGS = 0
const val PF_DIVIDENDS = 1
const val PF_EARNINGS = 2
const val PF_MARKETS = 3

/**
 * The Portfolio tab: your holdings, and the two screens that are about the same holdings -
 * the dividends they pay and the earnings they report (2026-10-22).
 *
 * A sub-tab strip rather than a seventh bottom-bar tab for the reason the Watch tab gives:
 * the bar is already six wide. The strip sits INSIDE the tab so Dividends and Earnings are one
 * tap from the portfolio they describe. Each sub-tab keeps its own scroll position and
 * expanded rows; Back from either returns to Holdings before it leaves the tab.
 *
 * Opening Dividends or Earnings - by tapping its sub-tab, or by arriving at this tab from
 * another one while it was the last open - composes the screen afresh, and each screen
 * refreshes on entering composition. That is the "refresh when I come to it" behaviour.
 */
@Composable
fun PortfolioTab(
    vm: PortfolioViewModel,
    state: UiState,
    onOpen: (String) -> Unit,
    onOpenNews: (String) -> Unit,
    onSearch: () -> Unit
) {
    var sub by rememberSaveable { mutableIntStateOf(PF_HOLDINGS) }
    BackHandler(enabled = sub != PF_HOLDINGS) { sub = PF_HOLDINGS }
    val saved = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        PrimaryTabRow(
            selectedTabIndex = sub.coerceIn(0, 3),
            containerColor = MaterialTheme.colorScheme.background
        ) {
            listOf("Holdings", "Dividends", "Earnings", "Markets").forEachIndexed { i, label ->
                Tab(
                    selected = sub == i,
                    onClick = { sub = i },
                    text = {
                        Text(label, fontSize = 14.sp,
                            fontWeight = if (sub == i) FontWeight.Bold else FontWeight.Normal)
                    }
                )
            }
        }
        saved.SaveableStateProvider("pf:$sub") {
            when (sub) {
                PF_DIVIDENDS -> DividendsScreen(vm, state, onOpen)
                PF_EARNINGS -> EarningsScreen(vm, state, onOpen)
                PF_MARKETS -> IndicesScreen(vm)
                else -> HoldingsWithPublic(vm, state, onOpen, onOpenNews, onSearch)
            }
        }
    }
}

/**
 * Holdings, plus - only when a Public secret is saved - an Ally | Public | Both selector.
 * Ally is exactly the screen it always was; Public is the read-only mirror; Both is the Ally
 * screen under a combined-totals card. Nothing from Public ever enters the ledger.
 */
@Composable
private fun HoldingsWithPublic(
    vm: PortfolioViewModel,
    state: UiState,
    onOpen: (String) -> Unit,
    onOpenNews: (String) -> Unit,
    onSearch: () -> Unit
) {
    val pub by vm.publicState.collectAsState()
    var view by rememberSaveable { mutableIntStateOf(BROKER_ALLY) }
    LaunchedEffect(Unit) { vm.loadPublic() }
    // ONE call site for PortfolioScreen (2026-12-16). It used to sit at one place before Public
    // counted as connected and at another after, so on every cold start a connected user's whole
    // holdings screen was torn down and rebuilt (scroll, open panels, chart state lost).
    val shownView = if (pub.connected) view else BROKER_ALLY
    Column(Modifier.fillMaxSize()) {
        if (pub.connected) {
            BrokerChips(view) { view = it }
            if (view == BROKER_BOTH) CombinedCard(state.totals?.totalEquity, state.totals?.dayGain, vm)
        }
        Box(Modifier.weight(1f)) {
            if (shownView == BROKER_PUBLIC) PublicScreen(vm, onOpen)
            else PortfolioScreen(vm, state, onOpen, onOpenNews, onSearch, chartSource = shownView)
        }
    }
}

package com.tj.portfolio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.tj.portfolio.data.ChartRange
import com.tj.portfolio.data.ChartSeries
import com.tj.portfolio.data.PublicSnapshot
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.approxSpanMs
import com.tj.portfolio.domain.PortfolioHistory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private val VALUE_RANGES = listOf(
    ChartRange.D1, ChartRange.D5, ChartRange.M1, ChartRange.M6, ChartRange.Y1, ChartRange.Y5, ChartRange.MAX
)

/** Dollars and percent from the line's start (yesterday's close when it has one) to its last point. */
internal fun rangeChange(s: ChartSeries): Pair<Double, Double?>? {
    val last = s.points.lastOrNull()?.close ?: return null
    val from = if (s.baseline > 0.0) s.baseline else s.points.first().close
    return (last - from) to (if (from > 0.01) (last - from) / from * 100.0 else null)
}

private class HoldingsKey(val txns: List<Txn>, val snap: PublicSnapshot?, val useAlly: Boolean, val usePublic: Boolean) {
    fun same(o: HoldingsKey) = txns === o.txns && snap === o.snap && useAlly == o.useAlly && usePublic == o.usePublic
}

/** The holdings the card last drew from. Main thread only. */
private var lastHoldings: Pair<HoldingsKey, PortfolioHistory.Holdings>? = null

/** What is held, as events: the ledger, the Public snapshot at its present shares, or both. */
private fun holdingsOf(txns: List<Txn>, snap: PublicSnapshot?, useAlly: Boolean, usePublic: Boolean): PortfolioHistory.Holdings {
    var h = if (useAlly) PortfolioHistory.fromLedger(txns) else PortfolioHistory.Holdings(emptyList())
    if (usePublic && snap != null) {
        val shares = HashMap<String, Double>()
        var cash = 0.0
        snap.accounts.forEach { a ->
            cash += a.cash
            a.positions.forEach { p ->
                // Only plain shares and ETFs have a Yahoo chart; anything else is held flat at its value.
                if (p.type == "EQUITY" && p.quantity > 0) shares[p.symbol] = (shares[p.symbol] ?: 0.0) + p.quantity
                else cash += p.value
            }
        }
        h += PortfolioHistory.fromCurrent(shares, cash)
    }
    return h
}

@Composable
private fun NoHistory() = Text(
    "No price history yet.", Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.onSurfaceVariant
)

/**
 * The account-value graph under the Portfolio total (and at the top of the Public view): a
 * brokerage-style line over 1D / 5D / 1M / 6M / 1Y / 5Y / All, drawn by the app's own
 * [PriceChart] and [FullScreenChart]. [source] is the Ally | Public | Both choice made above it.
 *
 * Nothing here fetches on its own beyond [PortfolioViewModel.loadChart], which answers from the
 * saved charts first and only goes to the network for a series that is missing or past its
 * lifetime. The line itself is rebuilt off the main thread when its inputs change; a quote tick
 * only moves the right-hand tip. The 1D and 5D views re-check their series every 30 seconds, and
 * only while the screen is on.
 */
@Composable
fun ValueChartCard(
    vm: PortfolioViewModel,
    source: Int,
    txns: List<Txn>,
    allyEquity: Double?,
    /** Held symbol -> current price, used only to hold a symbol with no chart flat. */
    prices: Map<String, Double>,
    modifier: Modifier = Modifier,
    /** Inside another card that already names it and chooses it: no title, no Hide, never vanishes. */
    embedded: Boolean = false
) {
    val pub by vm.publicState.collectAsState()
    val snap = if (pub.connected) pub.snapshot else null
    val useAlly = source != BROKER_PUBLIC
    val usePublic = source != BROKER_ALLY && snap != null
    var hidden by rememberSaveable { mutableStateOf(false) }
    var rangeName by rememberSaveable { mutableStateOf(ChartRange.D1.name) }
    var expanded by remember { mutableStateOf(false) }

    // What is held, as events. Rebuilt only when the ledger or the Public snapshot changes.
    val pubPrices = remember(snap) {
        val m = HashMap<String, Double>()
        snap?.accounts?.forEach { a -> a.positions.forEach { p -> if (p.quantity > 0 && p.value > 0) m[p.symbol] = p.value / p.quantity } }
        m
    }
    // Off the main thread (F30): the whole ledger, as dated events. The last answer is kept, so a card
    // that scrolls back into view has its height at once and the list does not jump.
    val key = HoldingsKey(txns, snap, useAlly, usePublic)
    val held by produceState(lastHoldings?.takeIf { it.first.same(key) }, txns, snap, useAlly, usePublic) {
        if (value?.first?.same(key) == true) return@produceState
        value = withContext(Dispatchers.Default) { key to holdingsOf(txns, snap, useAlly, usePublic) }
        lastHoldings = value
    }
    val holdings = held?.second ?: return
    // Between two sources the old line must not stand under the new one's total.
    val current = held?.first?.let { it.useAlly == useAlly && it.usePublic == usePublic } == true
    if (holdings.isEmpty) {
        if (embedded) NoHistory()
        return
    }

    val now = rememberTickingNow()
    // Offer ranges up to the first one that covers the ledger's whole age (all of them without a ledger).
    val ranges = remember(holdings, now / 3_600_000L) {
        val age = if (useAlly) holdings.firstDatedMs?.let { System.currentTimeMillis() - it } else null
        val i = if (age == null) VALUE_RANGES.lastIndex else VALUE_RANGES.indexOfFirst { it.approxSpanMs >= age }
        VALUE_RANGES.take(maxOf(3, if (i < 0) VALUE_RANGES.size else i + 1))
    }
    val range = ChartRange.byName(rangeName).let { if (it in ranges) it else ranges.last() }
    // Daily closes serve 1M, 6M and 1Y: one cached series for all three.
    val seriesRange = if (range == ChartRange.M1 || range == ChartRange.M6) ChartRange.Y1 else range
    val symbols = remember(holdings, range) {
        holdings.activeSymbols(PortfolioHistory.activeFromMs(range, System.currentTimeMillis()))
    }

    val owner = LocalLifecycleOwner.current
    val intraday = range == ChartRange.D1 || range == ChartRange.D5
    LaunchedEffect(symbols, seriesRange, hidden) {
        if (hidden) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                // loadChart answers from memory/disk in a map lookup when the series is still fresh.
                symbols.forEach { vm.loadChart(it, seriesRange) }
                if (!intraday) break
                delay(30_000L)
            }
        }
    }

    val charts by vm.charts.collectAsState()
    val loadingKeys by vm.chartLoading.collectAsState()
    val stamp = symbols.map { charts[vm.chartKey(it, seriesRange)]?.fetched ?: 0L }
    val fallback = remember(prices, pubPrices) { prices + pubPrices }
    // Tagged with the range it was built for: produceState keeps the previous value while the
    // next one builds, and a 1Y line drawn under 1D's axis and gap rules is wrong (2026-12-16).
    val builtFor by produceState<Pair<ChartRange, PortfolioHistory.Result>?>(null, holdings, stamp, range, hidden) {
        if (hidden) return@produceState
        val series = HashMap<String, ChartSeries>()
        symbols.forEach { s -> charts[vm.chartKey(s, seriesRange)]?.let { series[s] = it } }
        value = range to withContext(Dispatchers.Default) {
            PortfolioHistory.build(holdings, series, range, System.currentTimeMillis(), fallback)
        }
    }
    val built = builtFor?.takeIf { it.first == range && current }?.second

    val live = when (source) {
        BROKER_ALLY -> allyEquity
        BROKER_PUBLIC -> snap?.totalValue
        else -> if (allyEquity != null && snap != null) allyEquity + snap.totalValue else null
    }
    // Keyed on its inputs: withLive returns a new object every call, so keying on its result
    // rebuilt the series (and the chart's paths) on every recomposition.
    val shown = remember(built, live) { built?.let { PortfolioHistory.withLive(it, live, System.currentTimeMillis()) } }
    val series = remember(shown) {
        shown?.takeIf { it.points.size >= 2 }?.let {
            ChartSeries("PORTFOLIO", range, it.points, baseline = it.baseline, fetched = System.currentTimeMillis())
        }
    }
    val loading = symbols.any { vm.chartKey(it, seriesRange) in loadingKeys } || built == null
    // Nothing to draw and nothing coming: say nothing rather than show an empty box.
    // Only on the default range: on any other range the chips must stay, or a range with no
    // data (offline, a failed fetch) hides the card with no way back to 1D (2026-12-16).
    if (!embedded && series == null && !loading && !hidden && range == ranges.first()) return

    Column(modifier.fillMaxWidth().padding(horizontal = if (embedded) 0.dp else 12.dp)) {
        if (!embedded) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "ACCOUNT VALUE",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 14.dp)
            )
            TextButton(onClick = { hidden = !hidden }) { Text(if (hidden) "Show graph" else "Hide graph") }
        }
        if (!hidden) {
            RangeChips(
                selected = range, onSelect = { rangeName = it.name },
                loading = emptySet(), ranges = ranges
            )
            if (embedded && series == null && !loading) NoHistory()
            else PriceChart(series = series, range = range, loading = loading, chartHeight = 130.dp, onExpand = { expanded = true })
            val note = buildString {
                append(
                    when (source) {
                        BROKER_PUBLIC -> "Public: today's positions at past prices (your Public trades are not tracked)."
                        BROKER_BOTH -> "Ally from your transactions; Public as today's positions at past prices."
                        else -> "Stocks + cash, from your transactions and saved prices."
                    }
                )
                if (useAlly) append(" Money you add or withdraw moves this line.")
                if (shown?.partial == true) append(" Some prices are missing, so the line is partial.")
                else if (shown?.approximate == true) append(" Approximate: the live total differs from the replayed one.")
            }
            val change = remember(series) { series?.let(::rangeChange) }
            if (source == BROKER_PUBLIC && change != null) Text(
                "Over this range: ${gainText(change.first, change.second)}, at today's positions",
                style = MaterialTheme.typography.bodyMedium,
                color = gainColor(change.first, MaterialTheme.colorScheme.onSurface)
            )
            Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    // Not gated on series: picking an uncached range inside the full-screen chart must not close it while it loads.
    if (expanded) {
        FullScreenChart(
            symbol = "Account value", series = series, range = range, loading = loading,
            onRange = { rangeName = it.name },
            perf = emptyMap(), loadingRanges = emptySet(),
            livePrice = 0.0, liveEdge = false,
            window = null, windowBounds = null,
            onWindow = {}, onResetWindow = {}, onZoomingChanged = {},
            compare = null, compareLabel = "", compareLivePrice = 0.0,
            onClose = { expanded = false },
            ranges = ranges
        )
    }
}

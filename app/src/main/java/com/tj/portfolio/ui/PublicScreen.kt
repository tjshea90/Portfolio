package com.tj.portfolio.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicDetails
import com.tj.portfolio.data.PublicSnapshot
import com.tj.portfolio.data.PublicTxn
import com.tj.portfolio.domain.PublicHolding
import com.tj.portfolio.domain.PublicPrefs
import com.tj.portfolio.domain.PublicSort
import com.tj.portfolio.domain.PublicView
import com.tj.portfolio.net.MarketClock
import com.tj.portfolio.util.Fmt
import java.util.Locale
import kotlinx.coroutines.launch

/** Which brokerage the Holdings sub-tab shows. */
const val BROKER_ALLY = 0
const val BROKER_PUBLIC = 1
const val BROKER_BOTH = 2

@Composable
internal fun gainColor(v: Double, neutral: Color) = when {
    v > 0.005 -> greenText
    v < -0.005 -> redText
    else -> neutral
}

/** "+$12.30 (+0.53%)"; without a percentage when there is none; a dash when there is no figure. */
internal fun gainText(money: Double?, pct: Double?): String = when {
    money == null -> "—"
    pct == null -> Fmt.usdSigned(money)
    else -> Fmt.usdSigned(money) + " (" + Fmt.pctSignedBesideMoney(pct, money) + ")"
}

internal fun sharePct(share: Double): String = String.format(Locale.US, "%.1f%%", share * 100.0)

/** "Buy", "Money movement": Public's CAPS_WITH_UNDERSCORES in plain words. */
private fun plain(s: String): String = s.trim().lowercase().replace('_', ' ')

/** A figure taken before the last opening bell is not today's. */
private fun dayIsCurrent(at: Long, now: Long) = MarketClock.nextOpenAfter(at) > now

/**
 * Chips that wrap on to a second line instead of scrolling: a sideways swipe on this tab belongs
 * to the tabs. 48 dp high, so they can be hit.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoiceChips(labels: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    FlowRow(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            FilterChip(
                selected = selected == i, onClick = { onSelect(i) }, label = { Text(label) },
                modifier = Modifier.heightIn(min = 48.dp)
            )
        }
    }
}

/** Ally | Public | Both selector, shown only when a Public secret is saved. */
@Composable
fun BrokerChips(selected: Int, onSelect: (Int) -> Unit) {
    ChoiceChips(listOf("Ally", "Public", "Both"), selected, Modifier.padding(horizontal = 12.dp), onSelect)
}

/** Combined totals across Ally (the screenshot ledger) and Public. Display only. */
@Composable
fun CombinedCard(allyValue: Double?, allyDay: Double?, vm: PortfolioViewModel) {
    val pub by vm.publicState.collectAsState()
    val snap = pub.snapshot ?: return
    val now = rememberTickingNow()
    // A Public snapshot of unknown age was added to the live Ally "Today" (audit 2026-12-16, V3):
    // Friday's Public day change in Monday's total. Its day change counts only while no new
    // opening bell has rung since it was fetched; the line below always says how old it is.
    val pubDayCurrent = dayIsCurrent(snap.fetchedAt, now)
    val pubDay = remember(snap) { PublicView.totals(snap).dayGain }
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Ally + Public", style = MaterialTheme.typography.labelMedium)
            if (allyValue == null) {
                // NO SUM WITH HALF OF IT MISSING (F33): it used to show Public alone as the total.
                Text("Ally value is loading. Public: ${Fmt.usd(snap.totalValue)}", style = MaterialTheme.typography.bodyMedium)
            } else {
                val day = (allyDay ?: 0.0) + (if (pubDayCurrent) pubDay ?: 0.0 else 0.0)
                Text(Fmt.usd(allyValue + snap.totalValue), fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Today " + Fmt.usdSigned(day),
                    color = gainColor(day, MaterialTheme.colorScheme.onSurface), fontSize = 14.sp
                )
                Small("Ally ${Fmt.usd(allyValue)} · Public ${Fmt.usd(snap.totalValue)}")
            }
            Small(
                "Public updated ${Fmt.relative(snap.fetchedAt, now)}" +
                    (if (pub.refreshing) " · refreshing…" else "") +
                    (if (!pubDayCurrent) ". Its day change is from an earlier session, so Today leaves it out." else "")
            )
        }
    }
}

@Composable
private fun Small(text: String, modifier: Modifier = Modifier, maxLines: Int = Int.MAX_VALUE) = Text(
    text, modifier, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    maxLines = maxLines, overflow = TextOverflow.Ellipsis
)

/** The Public brokerage mirror: read-only. Nothing here can place or change an order. */
@Composable
fun PublicScreen(vm: PortfolioViewModel, onOpen: (String) -> Unit) {
    var section by rememberSaveable { mutableIntStateOf(0) }
    BackHandler(enabled = section != 0) { section = 0 }
    Column(Modifier.fillMaxSize()) {
        ChoiceChips(listOf("Holdings", "Activity", "Tax lots"), section, Modifier.padding(horizontal = 12.dp)) { section = it }
        Box(Modifier.weight(1f)) {
            if (section == 0) PublicHoldings(vm, onOpen) else PublicDetailsList(vm, section == 1, onOpen)
        }
    }
}

// ------------------------------------------------------------------ Activity and tax lots

@Composable
private fun PublicDetailsList(vm: PortfolioViewModel, activity: Boolean, onOpen: (String) -> Unit) {
    val st by vm.publicDetails.collectAsState()
    val pub by vm.publicState.collectAsState()
    val now = rememberTickingNow()
    LaunchedEffect(pub.snapshot != null) { if (pub.snapshot != null) vm.loadPublicDetails() }
    val names = remember(pub.snapshot) { pub.snapshot?.accounts?.associate { it.id to it.label } ?: emptyMap() }
    Refreshable(refreshing = st.loading, onRefresh = { vm.loadPublicDetails(force = true) }) {
        PublicDetailsContent(st, names, activity, now, onOpen)
    }
}

/** What an Activity row is called: "Buy VOO", "Deposit"; never an empty line (F34). */
internal fun publicTxnTitle(t: PublicTxn): String {
    val what = listOf(plain(t.subType), plain(t.side)).filter { it.isNotBlank() }.distinct().joinToString(" ")
    val title = when {
        what.isNotBlank() -> "$what ${t.symbol}"
        t.symbol.isNotBlank() -> "${plain(t.type)} ${t.symbol}"
        t.description.isNotBlank() -> t.description
        else -> plain(t.type)
    }.trim()
    return title.ifBlank { "Other activity" }.replaceFirstChar { it.uppercase() }
}

@Composable
internal fun PublicDetailsContent(
    st: PublicDetailsState, names: Map<String, String>, activity: Boolean, now: Long, onOpen: (String) -> Unit
) {
    val d = st.details
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
        item(key = "head") {
            Column {
                Small(
                    when {
                        st.loading && d == null -> "Loading…"
                        d == null -> st.error ?: "Pull down to load."
                        else -> "Updated ${Fmt.relative(d.fetchedAt, now)}" + (if (st.loading) " · refreshing…" else "")
                    }
                )
                st.error?.let { if (d != null) Text("Some data is missing: $it", color = redText, fontSize = 12.sp) }
                if (activity) Small("Last 90 days (up to 150 rows). Public can post fills late, so the newest rows may lag.")
                Spacer(Modifier.height(6.dp))
            }
        }
        if (d != null && activity) activityItems(d, names)
        if (d != null && !activity) lotItems(d, names, onOpen)
    }
}

private fun LazyListScope.activityItems(d: PublicDetails, names: Map<String, String>) {
    if (d.history.isEmpty()) item { Text("No activity in the last 90 days.") }
    itemsIndexed(d.history, key = { i, it -> "t:$i:${it.accountId}" }) { _, t ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
            Column(Modifier.weight(1.4f)) {
                Text(
                    publicTxnTitle(t), fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Small(
                    listOfNotNull(
                        t.timestamp.take(10).ifBlank { null },
                        if (t.quantity != 0.0) "${Fmt.exact(t.quantity)} sh" else null,
                        if (t.fees != 0.0) "Fee ${Fmt.usd(kotlin.math.abs(t.fees))}" else null,
                        names[t.accountId]
                    ).joinToString(" · "), maxLines = 2
                )
            }
            Spacer(Modifier.width(10.dp))
            AutoFitNumber(
                Fmt.usdSigned(t.netAmount), gainColor(t.netAmount, MaterialTheme.colorScheme.onSurface),
                Modifier.weight(1f), fontWeight = FontWeight.Normal, textAlign = TextAlign.End
            )
        }
    }
}

private fun LazyListScope.lotItems(d: PublicDetails, names: Map<String, String>, onOpen: (String) -> Unit) {
    if (d.lots.all { it.lots.isEmpty() }) item { Text("No open tax lots.") }
    d.lots.forEach { g ->
        item(key = "lh:${g.accountId}") {
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Column(Modifier.padding(12.dp)) {
                    Text(names[g.accountId] ?: "Account", fontWeight = FontWeight.SemiBold)
                    Text("Unrealized total " + Fmt.usdSigned(g.total), color = gainColor(g.total, MaterialTheme.colorScheme.onSurface))
                    Small("Short-term " + Fmt.usdSigned(g.shortTerm) + " · Long-term " + Fmt.usdSigned(g.longTerm))
                }
            }
        }
        itemsIndexed(g.lots, key = { i, _ -> "l:${g.accountId}:$i" }) { _, l ->
            Row(Modifier.fillMaxWidth().clickable { onOpen(l.symbol) }.heightIn(min = 48.dp).padding(vertical = 6.dp)) {
                Column(Modifier.weight(1.4f)) {
                    Text(l.symbol, fontWeight = FontWeight.SemiBold)
                    if (l.company.isNotBlank()) Small(l.company, maxLines = 1)
                    Small(
                        Fmt.exact(l.quantity) + " sh" +
                            (if (l.price > 0.0) " at " + Fmt.price(l.price) else "") + " · cost " + Fmt.usd(l.cost)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                    AutoFitNumber(Fmt.usd(l.value), MaterialTheme.colorScheme.onSurface, textAlign = TextAlign.End)
                    AutoFitNumber(
                        Fmt.usdSigned(l.gain), gainColor(l.gain, MaterialTheme.colorScheme.onSurfaceVariant),
                        style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Normal, textAlign = TextAlign.End
                    )
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Holdings

@Composable
private fun PublicHoldings(vm: PortfolioViewModel, onOpen: (String) -> Unit) {
    val pub by vm.publicState.collectAsState()
    val prefs by vm.publicPrefs.collectAsState()
    Refreshable(refreshing = pub.refreshing, onRefresh = { vm.refreshPublic() }) {
        PublicHoldingsContent(
            pub, prefs, rememberTickingNow(),
            onPrefs = vm::setPublicPrefs, onRefresh = { vm.refreshPublic() }, onOpen = onOpen,
            overTime = {
                ValueChartCard(
                    vm, BROKER_PUBLIC, emptyList(), null, emptyMap(),
                    Modifier.padding(horizontal = 0.dp), embedded = true
                )
            }
        )
    }
}

/** Header, charts, sort bar: the list's holdings start after these. The bar is what a sort returns to. */
private const val SORT_BAR_INDEX = 2

/**
 * The Public holdings, drawn from what it is given and nothing else, so a test can draw it. The
 * lists are worked out once per snapshot or choice - never by the clock that ages "3m ago".
 */
@Composable
internal fun PublicHoldingsContent(
    pub: PublicState,
    prefs: PublicPrefs,
    now: Long,
    onPrefs: (PublicPrefs) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (String) -> Unit,
    overTime: @Composable () -> Unit
) {
    val snap = pub.snapshot
    if (snap == null) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                val err = pub.error
                when {
                    pub.refreshing -> Text("Loading your Public accounts…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    err != null -> Column {
                        Text(err, color = redText)
                        OutlinedButton(onClick = onRefresh, modifier = Modifier.padding(top = 8.dp)) { Text("Try again") }
                    }
                    else -> Text("Pull down to load your Public accounts.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }

    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    fun choose(p: PublicPrefs) {
        onPrefs(p)
        scope.launch { listState.scrollToItem(SORT_BAR_INDEX) }
    }

    val totals = remember(snap) { PublicView.totals(snap) }
    val merged = remember(snap) { PublicView.holdings(snap) }
    val byAccount = prefs.byAccount && snap.accounts.size > 1
    val groups: List<Pair<PublicAccount?, List<PublicHolding>>> = remember(snap, prefs.sort, prefs.reversed, byAccount) {
        if (byAccount) snap.accounts.map { a -> a to PublicView.sorted(PublicView.holdings(snap, a.id), prefs.sort, prefs.reversed) }
        else listOf(null to PublicView.sorted(merged, prefs.sort, prefs.reversed))
    }
    val dayWord = remember(snap.fetchedAt, now) { if (dayIsCurrent(snap.fetchedAt, now)) "Today" else "Last session" }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp)) {
        item(key = "head") {
            Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("Public total", style = MaterialTheme.typography.labelMedium)
                        AutoFitNumber(
                            Fmt.usd(totals.value), MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp)
                        )
                        Text(
                            "$dayWord ${gainText(totals.dayGain, totals.dayPct)}",
                            color = gainColor(totals.dayGain ?: 0.0, MaterialTheme.colorScheme.onSurface), fontSize = 16.sp
                        )
                        if (totals.gain != null) Text(
                            "Total gain ${gainText(totals.gain, totals.gainPct)}",
                            color = gainColor(totals.gain, MaterialTheme.colorScheme.onSurface), fontSize = 16.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Small(
                            if (merged.isEmpty()) "No positions. Cash ${Fmt.usd(totals.cash)}."
                            else "Cash ${Fmt.usd(totals.cash)}" +
                                (if (totals.value > 0.0) " (${Math.round(totals.cash / totals.value * 100.0)}%)" else "") +
                                " · ${count(totals.positions, "holding")} · ${count(totals.accounts, "account")}"
                        )
                        Small("Updated ${Fmt.relative(snap.fetchedAt, now)}" + (if (pub.refreshing) " · refreshing…" else ""))
                        pub.error?.let { Text("Last refresh problem: $it Showing the last snapshot.", color = redText, fontSize = 12.sp) }
                    }
                    BigIconButton(Icons.Filled.Refresh, "Refresh Public") { onRefresh() }
                }
            }
        }
        // Always an item, so the sort bar's place in the list never moves.
        item(key = "charts") {
            PublicChartsCard(merged, totals.cash, totals.value, prefs.chart, dayWord, { onPrefs(prefs.copy(chart = it)) }, onOpen, overTime)
        }
        item(key = "bar") {
            Column {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "HOLDINGS (${merged.size})", Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (merged.size > 1) SortMenu(prefs, ::choose)
                }
                if (snap.accounts.size > 1 && merged.isNotEmpty()) ChoiceChips(listOf("All accounts", "By account"), if (byAccount) 1 else 0) {
                    choose(prefs.copy(byAccount = it == 1))
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }
        groups.forEach { (acct, list) ->
            if (acct != null) item(key = "a:${acct.id}") { AccountCard(acct, snap, totals.value, dayWord, now) }
            val max = list.maxOfOrNull { it.weight } ?: 0.0
            items(list, key = { "h:${it.type}:${it.symbol}:${acct?.id ?: "all"}" }, contentType = { "holding" }) {
                HoldingRow(it, max, dayWord, showAccounts = acct == null, onOpen)
            }
        }
        if (!byAccount) {
            item(key = "accounts-title") { SectionHeader(if (snap.accounts.size == 1) "Account" else "Accounts") }
            items(snap.accounts, key = { "a:${it.id}" }) { AccountCard(it, snap, totals.value, dayWord, now) }
        }
        item(key = "about") {
            Small(
                "Read-only mirror of Public's own figures as of the time shown. Public's totals move " +
                    "with its live prices and can differ by a few dollars between screens or from this " +
                    "view. It is kept separate from your Ally ledger and is not in your backups.",
                Modifier.padding(top = 12.dp)
            )
        }
    }
}

private fun count(n: Int, word: String) = "$n $word" + if (n == 1) "" else "s"

@Composable
private fun SortMenu(prefs: PublicPrefs, onChoose: (PublicPrefs) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val name = if (prefs.sort == PublicSort.SYMBOL && prefs.reversed) "Z to A" else prefs.sort.label
    val arrow = if (prefs.reversed) "▲" else "▼"
    Box {
        TextButton(onClick = { open = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Sort: $name $arrow") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            PublicSort.entries.forEach { s ->
                val on = s == prefs.sort
                DropdownMenuItem(
                    text = { Text(if (on) "$name $arrow" else s.label) },
                    trailingIcon = if (on) { { Icon(Icons.Filled.Check, contentDescription = "Selected") } } else null,
                    onClick = {
                        open = false
                        onChoose(if (on) prefs.copy(reversed = !prefs.reversed) else prefs.copy(sort = s, reversed = false))
                    }
                )
            }
        }
    }
}

@Composable
private fun HoldingRow(h: PublicHolding, maxWeight: Double, dayWord: String, showAccounts: Boolean, onOpen: (String) -> Unit) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.fillMaxWidth()
            .then(if (h.isEquity) Modifier.clickable { onOpen(h.symbol) } else Modifier)
            .padding(top = 10.dp)
    ) {
        // BOTH COLUMNS CARRY A WEIGHT: an unweighted one is measured first, and a long amount then
        // pushes the name off the row.
        Row {
            Column(Modifier.weight(1.15f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        h.symbol, Modifier.weight(1f, fill = false), fontWeight = FontWeight.Bold, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (h.typeLabel.isNotEmpty()) Text(
                        h.typeLabel, style = MaterialTheme.typography.labelSmall, color = muted, maxLines = 1,
                        modifier = Modifier.padding(start = 6.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                    if (h.weight > 0.0) Small("  " + sharePct(h.weight), maxLines = 1)
                }
                val where = if (showAccounts && h.accounts.size > 1) "in ${h.accounts.size} accounts" else ""
                if (h.name.isNotBlank() || where.isNotEmpty())
                    Small(listOf(h.name, where).filter { it.isNotBlank() }.joinToString(" · "), maxLines = 1)
                Small(
                    listOfNotNull(
                        (Fmt.exact(h.quantity) + " " + h.unit).trim(),
                        if (h.price > 0.0) "now ${Fmt.price(h.price)}" else null,
                        h.avgCost?.let { "avg ${Fmt.price(it)}" }
                    ).joinToString(" · ")
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                AutoFitNumber(
                    Fmt.usd(h.value), MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp), textAlign = TextAlign.End
                )
                AutoFitNumber(
                    "$dayWord ${gainText(h.dayGain, h.dayPct)}", gainColor(h.dayGain ?: 0.0, muted),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), fontWeight = FontWeight.Normal, textAlign = TextAlign.End
                )
                AutoFitNumber(
                    "Total ${gainText(h.gain, h.gainPct)}", gainColor(h.gain ?: 0.0, muted),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp), fontWeight = FontWeight.Normal, textAlign = TextAlign.End
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        WeightBar(h.weight, maxWeight, height = 4)
        Spacer(Modifier.height(8.dp))
        InRowDivider()
    }
}

@Composable
private fun AccountCard(a: PublicAccount, snap: PublicSnapshot, publicTotal: Double, dayWord: String, now: Long) {
    var allOrders by rememberSaveable(a.id) { mutableStateOf(false) }
    val t = remember(a, snap) { PublicView.totals(listOf(a), snap) }
    Card(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(a.label, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                AutoFitNumber(
                    Fmt.usd(a.totalValue), MaterialTheme.colorScheme.onSurface, Modifier.weight(1f, fill = false),
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp)
                )
                if (snap.accounts.size > 1 && publicTotal > 0.0)
                    Small("   ${Math.round(a.totalValue / publicTotal * 100.0)}% of Public", maxLines = 1)
            }
            Small("Cash ${Fmt.usd(a.cash)} · Buying power ${Fmt.usd(a.buyingPower)}")
            Text(
                "$dayWord ${gainText(t.dayGain, t.dayPct)}",
                color = gainColor(t.dayGain ?: 0.0, MaterialTheme.colorScheme.onSurface), fontSize = 13.sp
            )
            if (a.asOf > 0L) Text("Figures from ${Fmt.relative(a.asOf, now)}", color = redText, fontSize = 12.sp)
            if (a.orders.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(count(a.orders.size, "open order"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                a.orders.take(if (allOrders) a.orders.size else MAX_ORDERS).forEach { o ->
                    val qty = o.quantity.takeIf { it.isNotBlank() && it.toDoubleOrNull() != 0.0 }
                        ?: o.notional.takeIf { it.isNotBlank() }?.let { n -> n.toDoubleOrNull()?.let(Fmt::usd) ?: "$$n" } ?: ""
                    Small(
                        listOf(o.side, o.symbol, qty, o.type, o.status).filter { it.isNotBlank() }.joinToString(" "),
                        maxLines = 1
                    )
                }
                val more = a.orders.size - MAX_ORDERS
                if (more > 0 && !allOrders) TextButton(onClick = { allOrders = true }) { Text("+${count(more, "more order")}") }
            }
        }
    }
}

private const val MAX_ORDERS = 8

/** The stock page's card for a stock held at Public (F42). Nothing here adds to the Ally figures. */
@Composable
internal fun PublicPositionCard(snap: PublicSnapshot, symbol: String, now: Long) {
    val h = remember(snap, symbol) { PublicView.holdings(snap).firstOrNull { it.isEquity && it.symbol.equals(symbol, true) } } ?: return
    val parts = remember(snap, symbol) {
        if (h.accounts.size < 2 && snap.accounts.count { a -> a.positions.any { it.type == "EQUITY" && it.symbol.equals(symbol, true) } } < 2) emptyList()
        else snap.accounts.mapNotNull { a -> PublicView.holdings(snap, a.id).firstOrNull { it.isEquity && it.symbol.equals(symbol, true) }?.let { a.label to it } }
    }
    val dayWord = if (dayIsCurrent(snap.fetchedAt, now)) "Today" else "Last session"
    val neutral = MaterialTheme.colorScheme.onSurface
    SectionHeader("In your Public account")
    StatCard {
        KeyValue("Shares", Fmt.shares(h.quantity), bold = true)
        KeyValue("Value", Fmt.usd(h.value), bold = true)
        KeyValue(dayWord, gainText(h.dayGain, h.dayPct), gainColor(h.dayGain ?: 0.0, neutral))
        KeyValue("Total gain", gainText(h.gain, h.gainPct), gainColor(h.gain ?: 0.0, neutral))
        KeyValue("Average cost", h.avgCost?.let { Fmt.price(it) } ?: "—")
        parts.forEach { (label, p) -> KeyValue(label, "${Fmt.shares(p.quantity)} sh · ${Fmt.usd(p.value)}") }
        Small("Updated ${Fmt.relative(snap.fetchedAt, now)}. Not part of the Ally figures above.", Modifier.padding(top = 6.dp))
    }
}

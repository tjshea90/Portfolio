package com.tj.portfolio.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicPosition
import com.tj.portfolio.util.Fmt

/** Which brokerage the Holdings sub-tab shows. */
const val BROKER_ALLY = 0
const val BROKER_PUBLIC = 1
const val BROKER_BOTH = 2

@Composable
private fun gainColor(v: Double, neutral: Color) = when {
    v > 0.005 -> greenText
    v < -0.005 -> redText
    else -> neutral
}

private fun ago(at: Long, now: Long): String {
    val m = ((now - at) / 60_000L).coerceAtLeast(0)
    return when {
        m < 1 -> "just now"
        m < 60 -> "$m min ago"
        m < 48 * 60 -> "${m / 60} h ago"
        else -> "${m / 1440} days ago"
    }
}

/** Ally | Public | Both selector, shown only when a Public secret is saved. */
@Composable
fun BrokerChips(selected: Int, onSelect: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        listOf("Ally", "Public", "Both").forEachIndexed { i, label ->
            FilterChip(selected = selected == i, onClick = { onSelect(i) }, label = { Text(label) })
        }
    }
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
    val pubDayCurrent = com.tj.portfolio.net.MarketClock.nextOpenAfter(snap.fetchedAt) > now
    val total = (allyValue ?: 0.0) + snap.totalValue
    val day = (allyDay ?: 0.0) + (if (pubDayCurrent) snap.dayGain else 0.0)
    Card(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text("Combined total", style = MaterialTheme.typography.labelMedium)
            Text(Fmt.usd(total), fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Text(
                "Today " + Fmt.usdSigned(day),
                color = gainColor(day, MaterialTheme.colorScheme.onSurface), fontSize = 14.sp
            )
            Text(
                (if (allyValue != null) "Ally ${Fmt.usd(allyValue)} · " else "") + "Public ${Fmt.usd(snap.totalValue)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Public updated ${ago(snap.fetchedAt, now)}" +
                    (if (pub.refreshing) " · refreshing..." else "") +
                    (if (!pubDayCurrent) ". Its day change is from an earlier session, so Today leaves it out." else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** The Public brokerage mirror: read-only. Nothing here can place or change an order. */
@Composable
fun PublicScreen(vm: PortfolioViewModel, onOpen: (String) -> Unit) {
    var section by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf("Holdings", "Activity", "Tax lots").forEachIndexed { i, label ->
                FilterChip(selected = section == i, onClick = { section = i }, label = { Text(label) })
            }
        }
        Box(Modifier.weight(1f)) {
            if (section == 0) PublicHoldings(vm, onOpen) else PublicDetailsList(vm, section == 1)
        }
    }
}

@Composable
private fun PublicDetailsList(vm: PortfolioViewModel, activity: Boolean) {
    val st by vm.publicDetails.collectAsState()
    val pub by vm.publicState.collectAsState()
    val now = rememberTickingNow()
    LaunchedEffect(pub.snapshot != null) { if (pub.snapshot != null) vm.loadPublicDetails() }
    val names = pub.snapshot?.accounts?.associate { it.id to it.label } ?: emptyMap()
    val d = st.details
    Refreshable(refreshing = st.loading, onRefresh = { vm.loadPublicDetails(force = true) }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
            item {
                Text(
                    when {
                        st.loading && d == null -> "Loading from Public..."
                        d == null -> st.error ?: "Pull down to load."
                        else -> "Updated ${ago(d.fetchedAt, now)}" + (if (st.loading) " · refreshing..." else "")
                    },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                st.error?.let { if (d != null) Text("Some data is missing: $it", color = redText, fontSize = 12.sp) }
                if (activity) Text(
                    "Last 90 days (up to 150 rows). Public can post fills late, so the newest rows may lag.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
            }
            if (d != null && activity) {
                if (d.history.isEmpty()) item { Text("No activity in the last 90 days.") }
                itemsIndexed(d.history, key = { i, it -> "t:$i:${it.accountId}" }) { _, t ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                listOf(t.type, t.subType, t.side, t.symbol).filter { it.isNotBlank() }.joinToString(" "),
                                fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                t.timestamp.take(10) + (names[t.accountId]?.let { " · $it" } ?: "") +
                                    (if (t.quantity != 0.0) " · ${Fmt.exact(t.quantity)} sh" else ""),
                                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(Fmt.usdSigned(t.netAmount), color = gainColor(t.netAmount, MaterialTheme.colorScheme.onSurface))
                    }
                }
            }
            if (d != null && !activity) {
                if (d.lots.isEmpty()) item { Text("No tax-lot data available.") }
                d.lots.forEach { g ->
                    item(key = "lh:${g.accountId}") {
                        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text(names[g.accountId] ?: "Account", fontWeight = FontWeight.SemiBold)
                                Text("Unrealized total " + Fmt.usdSigned(g.total), color = gainColor(g.total, MaterialTheme.colorScheme.onSurface))
                                Text(
                                    "Short-term " + Fmt.usdSigned(g.shortTerm) + " · Long-term " + Fmt.usdSigned(g.longTerm),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    itemsIndexed(g.lots, key = { i, it -> "l:${g.accountId}:$i" }) { _, l ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text(l.symbol, fontWeight = FontWeight.SemiBold)
                                Text(
                                    Fmt.exact(l.quantity) + " sh · cost " + Fmt.usd(l.cost),
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                                Text(Fmt.usd(l.value))
                                Text(Fmt.usdSigned(l.gain), fontSize = 12.sp, color = gainColor(l.gain, MaterialTheme.colorScheme.onSurfaceVariant))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PublicHoldings(vm: PortfolioViewModel, onOpen: (String) -> Unit) {
    val pub by vm.publicState.collectAsState()
    val now = rememberTickingNow()
    val snap = pub.snapshot
    Refreshable(refreshing = pub.refreshing, onRefresh = { vm.refreshPublic() }) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
            item {
                if (snap == null) {
                    Text(
                        if (pub.refreshing) "Loading your Public accounts..."
                        else pub.error ?: "Pull down to load your Public accounts.",
                        color = if (pub.error != null && !pub.refreshing) redText else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text("Public total", style = MaterialTheme.typography.labelMedium)
                    Text(Fmt.usd(snap.totalValue), fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Today " + Fmt.usdSigned(snap.dayGain),
                        color = gainColor(snap.dayGain, MaterialTheme.colorScheme.onSurface), fontSize = 14.sp
                    )
                    Text(
                        "Updated ${ago(snap.fetchedAt, now)}" + (if (pub.refreshing) " · refreshing..." else ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    pub.error?.let { Text("Last refresh problem: $it Showing the last snapshot.", color = redText, fontSize = 12.sp) }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (snap != null) item(key = "value-chart") {
                ValueChartCard(vm, BROKER_PUBLIC, emptyList(), null, emptyMap(), Modifier.padding(horizontal = 0.dp))
            }
            snap?.accounts?.forEach { acct -> accountItems(acct, onOpen) }
            item {
                Text(
                    "Read-only mirror of Public's own figures as of the time shown. Public's totals move " +
                        "with its live prices and can differ by a few dollars between screens or from this " +
                        "view. It is kept separate from your Ally ledger and is not in your backups.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.accountItems(a: PublicAccount, onOpen: (String) -> Unit) {
    item(key = "h:${a.id}") {
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(12.dp)) {
                Text(a.label, fontWeight = FontWeight.SemiBold)
                Text(Fmt.usd(a.totalValue), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Cash ${Fmt.usd(a.cash)} · Buying power ${Fmt.usd(a.buyingPower)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "Today " + Fmt.usdSigned(a.dayGain),
                    color = gainColor(a.dayGain, MaterialTheme.colorScheme.onSurface), fontSize = 13.sp
                )
                if (a.orders.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text("${a.orders.size} open order${if (a.orders.size == 1) "" else "s"}", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    a.orders.take(8).forEach {
                        Text(
                            listOf(it.side, it.symbol, it.quantity.ifBlank { it.notional.takeIf { n -> n.isNotBlank() }?.let { n -> "\$$n" } ?: "" }, it.type, it.status)
                                .filter { p -> p.isNotBlank() }.joinToString(" "),
                            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
    itemsIndexed(a.positions, key = { i, p -> "p:${a.id}:$i" }) { _, p -> PublicPositionRow(p, onOpen) }
}

@Composable
private fun PublicPositionRow(p: PublicPosition, onOpen: (String) -> Unit) {
    val equity = p.type == "EQUITY"
    Row(
        Modifier.fillMaxWidth()
            .then(if (equity) Modifier.clickable { onOpen(p.symbol) } else Modifier)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(p.symbol, fontWeight = FontWeight.SemiBold)
            Text(
                Fmt.exact(p.quantity) + " sh" + (if (p.name.isNotBlank()) " · ${p.name}" else ""),
                style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
            Text(Fmt.usd(p.value), fontWeight = FontWeight.SemiBold)
            Text(
                "Day " + Fmt.usdSigned(p.dayGain),
                fontSize = 12.sp, color = gainColor(p.dayGain, MaterialTheme.colorScheme.onSurfaceVariant)
            )
            if (p.cost > 0.0) Text(
                "Total " + Fmt.usdSigned(p.gain) + " (" + Fmt.pctSigned(p.gainPct) + ")",
                fontSize = 12.sp, color = gainColor(p.gain, MaterialTheme.colorScheme.onSurfaceVariant)
            )
        }
    }
}

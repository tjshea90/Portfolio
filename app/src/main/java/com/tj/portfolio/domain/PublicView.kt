package com.tj.portfolio.domain

import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicSnapshot
import com.tj.portfolio.net.MarketClock
import kotlin.math.abs

/**
 * WHAT THE PUBLIC VIEW SHOWS, WORKED OUT FROM THE SAVED SNAPSHOT (2026-12-30, F38). Pure
 * functions: no request, no Android, nothing here ever touches the Ally ledger.
 *
 * Every percentage is worked out here from Public's dollar figures. Public sends percentages of
 * its own, but their unit has never been checked against a live account.
 *
 * A figure that is not known is null, never 0 - the screen writes a dash for it.
 */
data class PublicHolding(
    val symbol: String,
    val name: String,
    val type: String,
    val quantity: Double,
    val value: Double,
    val price: Double,
    /** Null when every account holding it is an old copy from an earlier session. */
    val dayGain: Double?,
    val dayPct: Double?,
    /** Sum over the positions Public gives a cost for; 0 when none. */
    val cost: Double,
    val gain: Double?,
    val gainPct: Double?,
    /** Shares and ETFs only: an option's or a coin's cost per unit is not a price anyone quotes. */
    val avgCost: Double?,
    /** 0..1 of the total the list belongs to. */
    val weight: Double,
    /** Labels of the accounts it sits in. */
    val accounts: List<String>
) {
    val isEquity: Boolean get() = type == "EQUITY"

    /** "" for shares and ETFs, else the type in plain words. */
    val typeLabel: String
        get() = if (isEquity || type.isBlank()) "" else
            type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

    val unit: String
        get() = when (type) {
            "EQUITY" -> "sh"
            "OPTION" -> if (abs(quantity) == 1.0) "contract" else "contracts"
            else -> ""
        }
}

data class PublicTotals(
    val value: Double, val cash: Double,
    val dayGain: Double?, val dayPct: Double?,
    val cost: Double, val gain: Double?, val gainPct: Double?,
    val positions: Int, val accounts: Int
)

/** One part of the "Size" chart. [symbol] is set for a stock, whose page can be opened. */
data class PublicSlice(val label: String, val symbol: String?, val value: Double, val share: Double)

/** [label] is the menu's words; [id] is what is saved, so a renamed enum entry loses no choice. */
enum class PublicSort(val id: String, val label: String) {
    VALUE("value", "Value"),
    DAY_USD("day_usd", "Today $"),
    DAY_PCT("day_pct", "Today %"),
    GAIN_USD("gain_usd", "Total gain $"),
    GAIN_PCT("gain_pct", "Total gain %"),
    PRICE("price", "Price"),
    SYMBOL("symbol", "A to Z");

    companion object { fun byId(id: String) = entries.firstOrNull { it.id == id } ?: VALUE }
}

enum class PublicChart(val id: String) {
    SIZE("size"), TODAY("today"), TOTAL("total"), TIME("time");

    companion object { fun byId(id: String) = entries.firstOrNull { it.id == id } ?: SIZE }
}

/** The Public view's remembered choices. Preferences, so they travel in a backup. */
data class PublicPrefs(
    /** 0 Ally, 1 Public, 2 Both - see `BROKER_ALLY` and its two neighbours. */
    val broker: Int = 0,
    val sort: PublicSort = PublicSort.VALUE,
    /** The other direction: smallest first, or Z to A. */
    val reversed: Boolean = false,
    val byAccount: Boolean = false,
    val chart: PublicChart = PublicChart.SIZE
)

object PublicView {
    const val MAX_SLICES = 8

    /**
     * Does [a]'s day change belong to the same session as the snapshot's own time? An account that
     * could not be read keeps its last figures (F6), and yesterday's gain is not part of today's.
     */
    fun dayIsCurrent(a: PublicAccount, snap: PublicSnapshot): Boolean =
        a.asOf <= 0L || a.asOf >= snap.fetchedAt ||
            MarketClock.nextOpenAfter(a.asOf) == MarketClock.nextOpenAfter(snap.fetchedAt)

    private fun pct(part: Double, base: Double): Double? =
        if (abs(base) < 0.01) null else (part / abs(base) * 100.0).takeIf { it.isFinite() }

    /** The holdings of one account, or of all of them merged by symbol and type. Not sorted. */
    fun holdings(snap: PublicSnapshot, accountId: String? = null): List<PublicHolding> {
        val accounts = if (accountId == null) snap.accounts else snap.accounts.filter { it.id == accountId }
        val total = accounts.sumOf { it.totalValue }
        return accounts.flatMap { a -> val now = dayIsCurrent(a, snap); a.positions.map { Triple(a, it, now) } }
            .groupBy { (_, p, _) -> p.symbol to p.type }
            .map { (key, parts) ->
                val value = parts.sumOf { it.second.value }
                val qty = parts.sumOf { it.second.quantity }
                val live = parts.filter { it.third }
                val day = if (live.isEmpty()) null else live.sumOf { it.second.dayGain }
                val costed = parts.map { it.second }.filter { it.cost > 0.0 }
                val cost = costed.sumOf { it.cost }
                val gain = if (costed.isEmpty()) null else costed.sumOf { it.gain }
                val costedQty = costed.sumOf { it.quantity }
                val last = parts.maxOf { it.second.lastPrice }
                PublicHolding(
                    symbol = key.first,
                    name = parts.firstOrNull { it.second.name.isNotBlank() }?.second?.name.orEmpty(),
                    type = key.second,
                    quantity = qty,
                    value = value,
                    // An option's value is 100 times its quoted price, so its own price is used.
                    price = if (key.second == "OPTION" && last > 0.0) last
                    else if (abs(qty) > 1e-9 && abs(value) > 0.0) value / qty else last,
                    dayGain = day,
                    dayPct = day?.let { d -> pct(d, live.sumOf { it.second.value } - d) },
                    cost = cost,
                    gain = gain,
                    gainPct = gain?.let { pct(it, cost) },
                    avgCost = if (key.second == "EQUITY" && cost > 0.0 && costedQty > 1e-9) cost / costedQty else null,
                    weight = if (total > 0.0) value / total else 0.0,
                    accounts = parts.map { it.first.label }.distinct()
                )
            }
    }

    /** Largest first (A to Z for the names), or the other way round. A missing figure is always last. */
    fun sorted(list: List<PublicHolding>, sort: PublicSort, reversed: Boolean): List<PublicHolding> {
        if (sort == PublicSort.SYMBOL) {
            val az = list.sortedWith(compareBy({ it.symbol }, { it.type }))
            return if (reversed) az.asReversed() else az
        }
        fun key(h: PublicHolding): Double? = when (sort) {
            PublicSort.VALUE -> h.value
            PublicSort.DAY_USD -> h.dayGain
            PublicSort.DAY_PCT -> h.dayPct
            PublicSort.GAIN_USD -> h.gain
            PublicSort.GAIN_PCT -> h.gainPct
            PublicSort.PRICE -> h.price.takeIf { it > 0.0 }
            PublicSort.SYMBOL -> null
        }
        val (known, missing) = list.map { it to key(it) }.partition { it.second != null }
        val turn = if (reversed) 1 else -1
        return known.sortedWith { a, b ->
            (turn * a.second!!.compareTo(b.second!!)).takeIf { it != 0 } ?: a.first.symbol.compareTo(b.first.symbol)
        }.map { it.first } + missing.map { it.first }.sortedBy { it.symbol }
    }

    fun totals(snap: PublicSnapshot): PublicTotals = totals(snap.accounts, snap)

    fun totals(accounts: List<PublicAccount>, snap: PublicSnapshot): PublicTotals {
        val value = accounts.sumOf { it.totalValue }
        val live = accounts.filter { dayIsCurrent(it, snap) }
        val day = if (live.isEmpty()) null else live.sumOf { it.dayGain }
        val costed = accounts.flatMap { it.positions }.filter { it.cost > 0.0 }
        val cost = costed.sumOf { it.cost }
        val gain = if (costed.isEmpty()) null else costed.sumOf { it.gain }
        return PublicTotals(
            value = value, cash = accounts.sumOf { it.cash },
            dayGain = day, dayPct = day?.let { d -> pct(d, live.sumOf { it.totalValue } - d) },
            cost = cost, gain = gain, gainPct = gain?.let { pct(it, cost) },
            positions = accounts.flatMap { a -> a.positions.map { it.symbol to it.type } }.distinct().size,
            accounts = accounts.size
        )
    }

    /** The [MAX_SLICES] largest, then "Other", then "Cash". Shares are of the positive parts only. */
    fun slices(holdings: List<PublicHolding>, cash: Double): List<PublicSlice> {
        val up = holdings.filter { it.value > 0.0 }.sortedWith(compareByDescending<PublicHolding> { it.value }.thenBy { it.symbol })
        val sum = up.sumOf { it.value } + cash.coerceAtLeast(0.0)
        if (sum <= 0.0) return emptyList()
        val out = up.take(MAX_SLICES).mapTo(ArrayList()) {
            PublicSlice(it.symbol, it.symbol.takeIf { _ -> it.isEquity }, it.value, it.value / sum)
        }
        val other = up.drop(MAX_SLICES)
        if (other.isNotEmpty()) other.sumOf { it.value }.let { out += PublicSlice("Other (${other.size})", null, it, it / sum) }
        if (cash > 0.0) out += PublicSlice("Cash", null, cash, cash / sum)
        return out
    }

    /**
     * The bars of "Today" and "Total": the best and the worst by dollars, best first. Everything
     * when there are few; holdings with no figure, or none to speak of, are left out.
     */
    fun movers(holdings: List<PublicHolding>, total: Boolean, each: Int = 5): List<PublicHolding> {
        fun v(h: PublicHolding) = (if (total) h.gain else h.dayGain) ?: 0.0
        val all = holdings.filter { abs(v(it)) >= 0.005 }
            .sortedWith(compareByDescending<PublicHolding> { v(it) }.thenBy { it.symbol })
        return if (all.size <= each * 2) all else all.take(each) + all.takeLast(each)
    }
}

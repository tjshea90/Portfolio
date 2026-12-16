package com.tj.portfolio.domain

import com.tj.portfolio.data.ChartPoint
import com.tj.portfolio.data.ChartRange
import com.tj.portfolio.data.ChartSeries
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.data.candleMs
import java.time.Instant
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max

/**
 * THE ACCOUNT-VALUE LINE (v9.6): what the whole account was worth over time, built from data the
 * app already holds - the ledger (what was held when, and the cash) and the cached price series.
 * Nothing is stored and nothing is fetched here; this file is pure so it can be tested on the JVM.
 *
 * value(t) = cash(t) + sum over symbols of shares(t) x close(symbol, t)
 *
 * Money you add or withdraw moves this line - it is the account's value, not a return.
 * Splits: Yahoo's chart closes are split-adjusted, so every share count is stated in TODAY's
 * share units (each older count is multiplied by the splits that came after it); without that the
 * line would fall off a cliff at every split. Dividends are cash rows, so the plain (not
 * dividend-adjusted) close is the right price.
 *
 * NOTHING IS INVENTED. A grid point where a held symbol has no price is left out and the result
 * says [Result.partial]; the one exception is a symbol with no chart at all, which is held flat at
 * the price the caller supplies ([build]'s `fallback`) and also reported as partial.
 */
object PortfolioHistory {

    /** A change at [atMs]: [dShares] of [symbol] (in today's share units) and [dCash] dollars. */
    class Event(val atMs: Long, val symbol: String?, val dShares: Double, val dCash: Double)

    class Holdings(val events: List<Event>) {
        operator fun plus(o: Holdings) = Holdings((events + o.events).sortedBy { it.atMs })
        val isEmpty: Boolean get() = events.isEmpty()

        /** When the ledger part starts (ignores the [NEVER_BEFORE] back-cast rows); null if none. */
        val firstDatedMs: Long? get() = events.firstOrNull { it.atMs > NEVER_BEFORE }?.atMs

        /** Symbols held at any moment from [fromMs] on - the only ones a chart over that window needs. */
        fun activeSymbols(fromMs: Long): Set<String> {
            val shares = HashMap<String, Double>()
            val out = LinkedHashSet<String>()
            var i = 0
            while (i < events.size && events[i].atMs < fromMs) {
                events[i].symbol?.let { s -> shares[s] = (shares[s] ?: 0.0) + events[i].dShares }
                i++
            }
            shares.forEach { (s, n) -> if (n > EPS) out += s }
            while (i < events.size) {
                val e = events[i++]
                val s = e.symbol ?: continue
                if (e.dShares > 0.0) out += s
            }
            return out
        }
    }

    class Result(
        val points: List<ChartPoint>,
        /** What a 1D line is measured from (yesterday's value); 0 for every longer range. */
        val baseline: Double,
        /** Some points were left out, or a symbol with no chart was held flat. */
        val partial: Boolean,
        /** The live total differs from the replayed total by more than a rounding amount. */
        val approximate: Boolean
    )

    const val NEVER_BEFORE = Long.MIN_VALUE
    private const val EPS = 1e-9

    /** The ledger as events, with every share count in today's split-adjusted units. */
    fun fromLedger(txns: List<Txn>, zone: ZoneId = ZoneId.systemDefault()): Holdings {
        class Raw(val at: Long, val sym: String?, val dRaw: Double, val dCash: Double, val ratio: Double)
        val raw = ArrayList<Raw>(txns.size)
        val held = HashMap<String, Double>()
        for (t in Ledger.replayOrder(txns)) {
            // A trade dated D counts for every candle of day D (rows are stamped at local noon).
            val at = Instant.ofEpochMilli(t.date).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()
            val sym = t.symbol?.uppercase()
            when {
                t.type == TxnType.SPLIT -> {
                    val r = TxnType.splitRatio(t)
                    // Recorded even when nothing is held at the split: the price series are
                    // split-adjusted, so shares bought and sold BEFORE it (a closed position)
                    // still have to be scaled into today's units, or the chart values them at
                    // the adjusted price times the old, unsplit count.
                    if (sym != null && r > 0.0) {
                        held[sym]?.let { held[sym] = it * r }
                        raw += Raw(at, sym, 0.0, 0.0, r)
                    }
                }
                (t.type == TxnType.BUY || t.type == TxnType.SELL) && sym != null -> {
                    val q = abs(t.quantity)
                    val before = held[sym] ?: 0.0
                    val after = if (t.type == TxnType.BUY) before + q else max(0.0, before - q)
                    held[sym] = after
                    raw += Raw(at, sym, after - before, t.amount, 1.0)
                }
                else -> if (t.amount != 0.0) raw += Raw(at, null, 0.0, t.amount, 1.0)
            }
        }
        // Newest first: the splits that came AFTER an event are exactly what its share count must be scaled by.
        val after = HashMap<String, Double>()
        val out = ArrayList<Event>(raw.size)
        for (i in raw.indices.reversed()) {
            val r = raw[i]
            val f = r.sym?.let { after[it] } ?: 1.0
            if (r.ratio != 1.0) after[r.sym!!] = f * r.ratio
            else out += Event(r.at, r.sym, r.dRaw * f, r.dCash)
        }
        out.reverse()
        return Holdings(out)
    }

    /** A back-cast of what is held NOW (no trade history exists): today's shares and cash at every past price. */
    fun fromCurrent(shares: Map<String, Double>, cash: Double): Holdings =
        Holdings(
            shares.filter { it.value > EPS }.map { Event(NEVER_BEFORE, it.key.uppercase(), it.value, 0.0) } +
                Event(NEVER_BEFORE, null, 0.0, cash)
        )

    /**
     * @param series the price series per symbol, already of the right candle size for [range]
     *   (daily closes serve 1M, 6M and 1Y - they are clipped here).
     * @param fallback a price to hold flat for a held symbol that has no series at all.
     * @param live the account's live total; replaces/extends the last point so the tip is current.
     */
    fun build(
        h: Holdings,
        series: Map<String, ChartSeries>,
        range: ChartRange,
        nowMs: Long,
        fallback: Map<String, Double> = emptyMap(),
        live: Double? = null,
        zone: ZoneId = ZoneId.systemDefault()
    ): Result {
        val empty = Result(emptyList(), 0.0, partial = false, approximate = false)
        if (h.isEmpty) return empty
        val windowMs = windowMs(range)
        val from = if (windowMs > 0L) nowMs - windowMs else Long.MIN_VALUE
        val firstDated = h.firstDatedMs
        val syms = h.activeSymbols(activeFromMs(range, nowMs))
        val usable = syms.filter { series[it]?.points?.isNotEmpty() == true }
        var partial = syms.any { it !in usable && it !in fallback }
        if (syms.any { it !in usable && it in fallback }) partial = true
        if (usable.isEmpty()) return empty

        // The grid: every moment any symbol has a candle, inside the window and after the first trade.
        val grid = java.util.TreeSet<Long>()
        val lower = maxOf(if (from == Long.MIN_VALUE) Long.MIN_VALUE else from, firstDated ?: Long.MIN_VALUE)
        for (s in usable) for (p in series.getValue(s).points) if (p.t * 1000L >= lower) grid += p.t
        if (grid.isEmpty()) return empty

        val reach = reachMs(range)
        val first = grid.first()
        val dayStart = Instant.ofEpochSecond(first).atZone(zone).toLocalDate().atStartOfDay(zone).toInstant().toEpochMilli()

        val px = usable.associateWith { Px(series.getValue(it)) }
        val shares = HashMap<String, Double>()
        var cash = 0.0
        var ei = 0
        val ev = h.events
        val pts = ArrayList<ChartPoint>(grid.size + 1)
        var dropped = false
        for (g in grid) {
            val upTo = g * 1000L + reach
            while (ei < ev.size && ev[ei].atMs <= upTo) {
                val e = ev[ei++]
                cash += e.dCash
                e.symbol?.let { shares[it] = (shares[it] ?: 0.0) + e.dShares }
            }
            var v = cash
            var ok = true
            for ((s, n) in shares) {
                if (n <= EPS) continue
                val p = px[s]
                val price = if (p != null) priceAt(p, g, range) else fallback[s]
                if (price == null || !price.isFinite() || price <= 0.0) { ok = false; break }
                v += n * price
            }
            if (ok && v.isFinite()) pts += ChartPoint(g, v) else dropped = true
        }
        if (dropped) partial = true
        // Nothing before the account held any value.
        var drop = 0
        while (drop < pts.size && pts[drop].close <= 0.0) drop++
        val points = ArrayList(if (drop > 0) pts.subList(drop, pts.size) else pts)
        if (points.isEmpty()) return Result(emptyList(), 0.0, partial, false)

        var baseline = 0.0
        if (range == ChartRange.D1) baseline = baselineValue(h, px, dayStart)
        return withLive(Result(points, baseline, partial, false), live, nowMs)
    }

    /**
     * Puts the live total at the right-hand tip: replaces the last point when it is not newer,
     * otherwise adds one. Cheap, so the caller can redo it on every quote tick without
     * rebuilding the history. [Result.approximate] says the live total differs from the replayed
     * one by more than rounding (manual overrides, a missing buy) - the history is not bent to fit.
     */
    fun withLive(r: Result, live: Double?, nowMs: Long): Result {
        if (live == null || !live.isFinite() || live <= 0.0 || r.points.isEmpty()) return r
        val pts = ArrayList(r.points)
        val last = pts.last()
        val approx = abs(last.close - live) > max(1.0, live * 0.005)
        val nowS = nowMs / 1000L
        if (nowS > last.t) pts += ChartPoint(nowS, live) else pts[pts.lastIndex] = ChartPoint(last.t, live)
        return Result(pts, r.baseline, r.partial, approx)
    }

    /** Yesterday's close value: the state before the first candle's day, valued at each symbol's previous close. */
    private fun baselineValue(h: Holdings, px: Map<String, Px>, dayStart: Long): Double {
        val shares = HashMap<String, Double>()
        var cash = 0.0
        for (e in h.events) {
            if (e.atMs >= dayStart) break
            cash += e.dCash
            e.symbol?.let { shares[it] = (shares[it] ?: 0.0) + e.dShares }
        }
        var v = cash
        for ((s, n) in shares) {
            if (n <= EPS) continue
            val b = px[s]?.s?.baseline ?: return 0.0
            if (b <= 0.0) return 0.0
            v += n * b
        }
        return if (v > 0.0) v else 0.0
    }

    private class Px(val s: ChartSeries) { var i = -1 }

    /** The last close at or before [g]; before a series starts, the previous close (1D) or the first close if it is within two candles. */
    private fun priceAt(p: Px, g: Long, range: ChartRange): Double? {
        val pts = p.s.points
        while (p.i + 1 < pts.size && pts[p.i + 1].t <= g) p.i++
        if (p.i >= 0) return pts[p.i].close
        if (range == ChartRange.D1 && p.s.baseline > 0.0) return p.s.baseline
        return if ((pts[0].t - g) * 1000L <= 2 * range.candleMs) pts[0].close else null
    }

    /** Symbols held since this moment are the ones a [range] chart needs prices for; Long.MIN_VALUE = every symbol ever held. */
    fun activeFromMs(r: ChartRange, nowMs: Long): Long {
        val day = 86_400_000L
        return when (r) {
            ChartRange.D1 -> nowMs - 3 * day
            ChartRange.D5 -> nowMs - 10 * day
            ChartRange.M1 -> nowMs - 32 * day
            ChartRange.M6 -> nowMs - 187 * day
            ChartRange.Y1 -> nowMs - 367 * day
            ChartRange.Y5 -> nowMs - 1840 * day
            else -> NEVER_BEFORE
        }
    }

    /** How far back a window reaches, 0 for the ranges whose own series already is the window. */
    fun windowMs(r: ChartRange): Long = when (r) {
        ChartRange.M1 -> 31L * 86_400_000L
        ChartRange.M6 -> 186L * 86_400_000L
        ChartRange.Y1 -> 366L * 86_400_000L
        else -> 0L
    }

    /** A candle's trades run to the end of its period: nothing for a day or less, the rest of the week/month otherwise. */
    private fun reachMs(r: ChartRange): Long = when (r) {
        ChartRange.Y5, ChartRange.MAX -> r.candleMs - 86_400_000L
        else -> 0L
    }
}

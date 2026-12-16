package com.tj.portfolio

import com.tj.portfolio.data.ChartPoint
import com.tj.portfolio.data.ChartRange
import com.tj.portfolio.data.ChartSeries
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.domain.PortfolioHistory
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The account-value line: replay of the ledger against cached price series. UTC throughout. */
class PortfolioHistoryTest {
    private val utc = ZoneOffset.UTC
    private val day0 = LocalDate.of(2026, 1, 5).atStartOfDay(utc).toInstant().toEpochMilli()
    private val DAY = 86_400_000L
    private fun noon(d: Int) = day0 + d * DAY + 12 * 3_600_000L
    /** A daily candle at 14:30 UTC of day [d] (the US open), in seconds. */
    private fun open(d: Int) = (day0 + d * DAY + 14 * 3_600_000L + 30 * 60_000L) / 1000L

    private fun tx(type: String, d: Int, sym: String? = null, qty: Double = 0.0, amount: Double = 0.0, id: Long = 0) =
        Txn(id = id, type = type, symbol = sym, quantity = qty, price = 0.0, amount = amount, date = noon(d))

    private fun daily(sym: String, vararg closes: Double, range: ChartRange = ChartRange.Y1) =
        ChartSeries(sym, range, closes.mapIndexed { i, c -> ChartPoint(open(i), c) })

    private fun values(r: PortfolioHistory.Result) = r.points.map { Math.round(it.close * 100) / 100.0 }
    private val now = day0 + 2 * DAY + 20 * 3_600_000L

    private fun build(txns: List<Txn>, series: Map<String, ChartSeries>, fallback: Map<String, Double> = emptyMap(),
                      live: Double? = null, range: ChartRange = ChartRange.Y1, nowMs: Long = now) =
        PortfolioHistory.build(PortfolioHistory.fromLedger(txns, utc), series, range, nowMs, fallback, live, utc)

    @Test fun depositBuyAndAPriceRise() {
        val t = listOf(tx(TxnType.DEPOSIT, 0, amount = 1000.0, id = 1), tx(TxnType.BUY, 0, "AAA", 10.0, -500.0, id = 2))
        val r = build(t, mapOf("AAA" to daily("AAA", 50.0, 60.0, 100.0)))
        assertEquals(listOf(1000.0, 1100.0, 1500.0), values(r))
        assertTrue(!r.partial)
    }

    @Test fun aSplitDoesNotMakeTheLineJump() {
        // 10 shares at $100, then a 2-for-1 split on day 1. Yahoo's closes are already split-adjusted: 50, 50, 55.
        val t = listOf(
            tx(TxnType.DEPOSIT, 0, amount = 1000.0, id = 1), tx(TxnType.BUY, 0, "AAA", 10.0, -1000.0, id = 2),
            tx(TxnType.SPLIT, 1, "AAA", 2.0, 0.0, id = 3)
        )
        val r = build(t, mapOf("AAA" to daily("AAA", 50.0, 50.0, 55.0)))
        assertEquals(listOf(1000.0, 1000.0, 1100.0), values(r))
    }

    @Test fun aSplitAfterThePositionClosedStillScalesItsPast() {
        // Bought 10 at $100, sold all 10 at $100 the next day, and the stock split 2-for-1 a day
        // later while nothing was held. The closes are split-adjusted (50, 50, 55), so the 10
        // shares of day 0 are 20 in today's units: worth $1,000, not $500.
        val t = listOf(
            tx(TxnType.DEPOSIT, 0, amount = 1000.0, id = 1), tx(TxnType.BUY, 0, "AAA", 10.0, -1000.0, id = 2),
            tx(TxnType.SELL, 1, "AAA", 10.0, 1000.0, id = 3), tx(TxnType.SPLIT, 2, "AAA", 2.0, 0.0, id = 4)
        )
        val r = build(t, mapOf("AAA" to daily("AAA", 50.0, 50.0, 55.0)))
        assertEquals(listOf(1000.0, 1000.0, 1000.0), values(r))
    }

    @Test fun aSameDaySplitIsAppliedBeforeASameDayBuy() {
        val t = listOf(
            tx(TxnType.DEPOSIT, 0, amount = 1500.0, id = 1), tx(TxnType.BUY, 0, "AAA", 10.0, -1000.0, id = 2),
            tx(TxnType.BUY, 1, "AAA", 5.0, -250.0, id = 4), tx(TxnType.SPLIT, 1, "AAA", 2.0, 0.0, id = 5)
        )
        val r = build(t, mapOf("AAA" to daily("AAA", 50.0, 50.0, 50.0)))
        // day 1: split first (10 -> 20), then +5 = 25 shares x 50 + cash 250
        assertEquals(listOf(1500.0, 1500.0, 1500.0), values(r))
    }

    @Test fun aSellAndAWithdrawal() {
        val t = listOf(
            tx(TxnType.DEPOSIT, 0, amount = 1000.0, id = 1), tx(TxnType.BUY, 0, "AAA", 10.0, -500.0, id = 2),
            tx(TxnType.SELL, 1, "AAA", 10.0, 600.0, id = 3), tx(TxnType.WITHDRAWAL, 2, amount = -200.0, id = 4)
        )
        val r = build(t, mapOf("AAA" to daily("AAA", 50.0, 60.0, 70.0)))
        assertEquals(listOf(1000.0, 1100.0, 900.0), values(r))
    }

    @Test fun aTradeIsNotCountedOnAnEarlierDay() {
        val t = listOf(tx(TxnType.DEPOSIT, 0, amount = 1000.0, id = 1), tx(TxnType.BUY, 2, "AAA", 10.0, -1000.0, id = 2))
        val r = build(t, mapOf("AAA" to daily("AAA", 100.0, 100.0, 120.0)))
        assertEquals(listOf(1000.0, 1000.0, 1200.0), values(r))
    }

    @Test fun aHeldSymbolWithNoPriceIsNeverInventedAsZero() {
        val t = listOf(
            tx(TxnType.DEPOSIT, 0, amount = 2000.0, id = 1),
            tx(TxnType.BUY, 0, "AAA", 10.0, -500.0, id = 2), tx(TxnType.BUY, 0, "BBB", 10.0, -500.0, id = 3)
        )
        val s = mapOf("AAA" to daily("AAA", 50.0, 60.0, 70.0))
        val none = build(t, s)
        assertTrue(none.points.isEmpty() || none.points.all { it.close.isFinite() && it.close > 0 })
        assertTrue(none.partial)
        val flat = build(t, s, fallback = mapOf("BBB" to 50.0))
        // cash 1000 + AAA 10 x (50, 60, 70) + BBB held flat at 10 x 50
        assertEquals(listOf(2000.0, 2100.0, 2200.0), values(flat))
        assertTrue(flat.partial)
    }

    @Test fun theLastPointIsTheLiveTotal() {
        val t = listOf(tx(TxnType.DEPOSIT, 0, amount = 1000.0, id = 1), tx(TxnType.BUY, 0, "AAA", 10.0, -500.0, id = 2))
        val series = mapOf("AAA" to daily("AAA", 50.0, 60.0, 100.0))
        val same = build(t, series, live = 1500.0)
        assertEquals(1500.0, same.points.last().close, 1e-9)
        assertTrue(!same.approximate)
        val later = build(t, series, live = 1800.0)
        assertEquals(1800.0, later.points.last().close, 1e-9)
        assertTrue(later.approximate)
        assertEquals(now / 1000L, later.points.last().t)
    }

    @Test fun currentHoldingsBackCastAndTheOneDayBaseline() {
        val h = PortfolioHistory.fromCurrent(mapOf("AAA" to 10.0), 100.0)
        val s = ChartSeries("AAA", ChartRange.D1, listOf(ChartPoint(open(2), 51.0), ChartPoint(open(2) + 300, 52.0)), baseline = 50.0)
        val r = PortfolioHistory.build(h, mapOf("AAA" to s), ChartRange.D1, now, zone = utc)
        assertEquals(listOf(610.0, 620.0), values(r))
        assertEquals(600.0, r.baseline, 1e-9)
    }

    @Test fun ledgerAndCurrentHoldingsAddUp() {
        val t = listOf(tx(TxnType.DEPOSIT, 0, amount = 1000.0, id = 1))
        val both = PortfolioHistory.fromLedger(t, utc) + PortfolioHistory.fromCurrent(mapOf("AAA" to 1.0), 0.0)
        val r = PortfolioHistory.build(both, mapOf("AAA" to daily("AAA", 10.0, 20.0, 30.0)), ChartRange.Y1, now, zone = utc)
        assertEquals(listOf(1010.0, 1020.0, 1030.0), values(r))
    }

    @Test fun onlySymbolsHeldInTheWindowAreNeeded() {
        val t = listOf(
            tx(TxnType.DEPOSIT, 0, amount = 5000.0, id = 1),
            tx(TxnType.BUY, 0, "OLD", 1.0, -10.0, id = 2), tx(TxnType.SELL, 1, "OLD", 1.0, 10.0, id = 3),
            tx(TxnType.BUY, 5, "NEW", 1.0, -10.0, id = 4)
        )
        val h = PortfolioHistory.fromLedger(t, utc)
        assertEquals(setOf("OLD", "NEW"), h.activeSymbols(Long.MIN_VALUE + 1))
        assertEquals(setOf("NEW"), h.activeSymbols(noon(3)))
    }

    @Test fun anEmptyLedgerGivesAnEmptyLine() {
        val r = build(emptyList(), emptyMap())
        assertTrue(r.points.isEmpty())
    }
}

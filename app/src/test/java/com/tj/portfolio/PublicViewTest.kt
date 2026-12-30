package com.tj.portfolio

import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicPosition
import com.tj.portfolio.data.PublicSnapshot
import com.tj.portfolio.domain.PublicSort
import com.tj.portfolio.domain.PublicView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PublicViewTest {
    private fun pos(s: String, qty: Double, value: Double, day: Double = 0.0, cost: Double = 0.0, type: String = "EQUITY", last: Double = 0.0) =
        PublicPosition(s, "$s Inc", type, qty, value, last, day, 999.0, cost, if (cost > 0) value - cost else 0.0, 999.0)

    private fun acct(id: String, cash: Double, vararg p: PublicPosition, asOf: Long = 0L) =
        PublicAccount(id, "Acct $id", "BROKERAGE", p.sumOf { it.value } + cash, cash, 0.0, p.toList(), emptyList(), asOf)

    /** A Wednesday, 15:00 New York. */
    private val at = 1_781_722_800_000L

    private val snap = PublicSnapshot(at, listOf(
        acct("1", 100.0, pos("AAPL", 10.0, 1000.0, 20.0, 800.0), pos("VOO", 1.0, 500.0, -10.0)),
        acct("2", 0.0, pos("AAPL", 5.0, 500.0, 10.0), pos("BTC", 0.5, 300.0, 0.0, 400.0, "CRYPTO"))
    ))

    @Test fun theSameStockInTwoAccountsIsOneHolding() {
        val h = PublicView.holdings(snap).single { it.symbol == "AAPL" }
        assertEquals(15.0, h.quantity, 1e-9)
        assertEquals(1500.0, h.value, 1e-9)
        assertEquals(100.0, h.price, 1e-9)
        assertEquals(30.0, h.dayGain!!, 1e-9)
        assertEquals(30.0 / 1470.0 * 100, h.dayPct!!, 1e-9)       // worked out, not Public's 999
        assertEquals(200.0, h.gain!!, 1e-9)                      // only the position with a cost
        assertEquals(25.0, h.gainPct!!, 1e-9)
        assertEquals(80.0, h.avgCost!!, 1e-9)
        assertEquals(1500.0 / 2400.0, h.weight, 1e-9)
        assertEquals(2, h.accounts.size)
        assertEquals(10.0, PublicView.holdings(snap, "1").single { it.symbol == "AAPL" }.quantity, 1e-9)
        assertNull(PublicView.holdings(snap).single { it.symbol == "BTC" }.avgCost)
        assertNull(PublicView.holdings(snap).single { it.symbol == "VOO" }.gain)
    }

    private fun order(s: PublicSort, rev: Boolean = false) = PublicView.sorted(PublicView.holdings(snap), s, rev).map { it.symbol }

    @Test fun everySortBothWaysWithMissingFiguresLast() {
        assertEquals(listOf("AAPL", "VOO", "BTC"), order(PublicSort.VALUE))
        assertEquals(listOf("BTC", "VOO", "AAPL"), order(PublicSort.VALUE, true))
        assertEquals(listOf("AAPL", "BTC", "VOO"), order(PublicSort.DAY_USD))
        assertEquals(listOf("VOO", "BTC", "AAPL"), order(PublicSort.DAY_PCT, true))
        assertEquals(listOf("AAPL", "BTC", "VOO"), order(PublicSort.GAIN_USD))
        assertEquals(listOf("BTC", "AAPL", "VOO"), order(PublicSort.GAIN_USD, true))
        assertEquals(listOf("AAPL", "BTC", "VOO"), order(PublicSort.GAIN_PCT))
        assertEquals(listOf("BTC", "VOO", "AAPL").toSet(), order(PublicSort.PRICE).toSet())
        assertEquals("BTC", order(PublicSort.PRICE)[0])
        assertEquals(listOf("AAPL", "BTC", "VOO"), order(PublicSort.SYMBOL))
        assertEquals(listOf("VOO", "BTC", "AAPL"), order(PublicSort.SYMBOL, true))
    }

    @Test fun totalsAddUp() {
        val t = PublicView.totals(snap)
        assertEquals(2400.0, t.value, 1e-9)
        assertEquals(20.0, t.dayGain!!, 1e-9)
        assertEquals(20.0 / 2380.0 * 100, t.dayPct!!, 1e-9)
        assertEquals(1200.0, t.cost, 1e-9)
        assertEquals(100.0, t.gain!!, 1e-9)
        assertEquals(3, t.positions)
        assertEquals(2, t.accounts)
    }

    @Test fun anAccountFromAnEarlierSessionLeavesTheDayGainOut() {
        val old = snap.copy(accounts = listOf(snap.accounts[0], snap.accounts[1].copy(asOf = at - 2 * 86_400_000L)))
        assertEquals(10.0, PublicView.totals(old).dayGain!!, 1e-9)
        assertEquals(20.0, PublicView.holdings(old).single { it.symbol == "AAPL" }.dayGain!!, 1e-9)
        assertNull(PublicView.holdings(old).single { it.symbol == "BTC" }.dayGain)
        val sameDay = snap.copy(accounts = listOf(snap.accounts[0], snap.accounts[1].copy(asOf = at - 60_000L)))
        assertEquals(20.0, PublicView.totals(sameDay).dayGain!!, 1e-9)
    }

    @Test fun slicesAreTheLargestThenOtherThenCashAndAddUpToOne() {
        val many = PublicSnapshot(at, listOf(acct("1", 50.0, *Array(12) { pos("S%02d".format(it), 1.0, 100.0 + it) })))
        val s = PublicView.slices(PublicView.holdings(many), 50.0)
        assertEquals(10, s.size)
        assertEquals("S11", s[0].label)
        assertEquals("Other (4)", s[8].label)
        assertEquals("Cash", s[9].label)
        assertEquals(1.0, s.sumOf { it.share }, 1e-9)
    }

    @Test fun nothingHeldAndAShortPositionAreHarmless() {
        val none = PublicSnapshot(at, emptyList())
        assertTrue(PublicView.holdings(none).isEmpty())
        assertTrue(PublicView.slices(emptyList(), 0.0).isEmpty())
        assertNull(PublicView.totals(none).dayPct)
        val short = PublicSnapshot(at, listOf(acct("1", 100.0, pos("X", -1.0, -100.0, -5.0))))   // total 0
        val h = PublicView.holdings(short).single()
        assertEquals(0.0, h.weight, 0.0)
        assertEquals(100.0, h.price, 1e-9)
        assertEquals(listOf("Cash"), PublicView.slices(listOf(h), 100.0).map { it.label })
    }

    @Test fun anOptionShowsItsQuotedPriceNotAHundredTimesIt() {
        val o = PublicSnapshot(at, listOf(acct("1", 0.0, pos("AAPL260116C", 2.0, 500.0, type = "OPTION", last = 2.5))))
        assertEquals(2.5, PublicView.holdings(o).single().price, 1e-9)
    }

    @Test fun moversAreTheFiveBestAndTheFiveWorst() {
        val s = PublicSnapshot(at, listOf(acct("1", 0.0, *Array(30) { pos("S%02d".format(it), 1.0, 100.0, it - 15.0) })))
        val m = PublicView.movers(PublicView.holdings(s), false)
        assertEquals(listOf("S29", "S28", "S27", "S26", "S25", "S04", "S03", "S02", "S01", "S00"), m.map { it.symbol })
    }
}

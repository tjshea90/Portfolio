package com.tj.portfolio

import com.tj.portfolio.data.Quote
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.domain.Ledger
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * SHARES BOUGHT AFTER THE SESSION THE QUOTES DESCRIBE (review 2026-12-16, V1).
 *
 * The "today" window is the session the quotes are from, which lags the calendar overnight,
 * at weekends, before the open and on a device that has not refreshed. A buy dated after it
 * used to count as "held since the previous close" and was credited with that whole session's
 * move, although the shares did not exist during it. They now take no part in it, under both
 * replay methods, and the broker comparison leaves them out too.
 */
class BoughtAfterSessionTest {
    private val session = 1_756_909_800_000L      // 2025-09-03 ~13:50 UTC, a Wednesday
    private val day = 86_400_000L

    private fun buy(qty: Double, px: Double, at: Long) =
        Txn(type = TxnType.BUY, symbol = "XYZ", quantity = qty, price = px, amount = -(qty * px), date = at)

    private fun sell(qty: Double, px: Double, at: Long) =
        Txn(type = TxnType.SELL, symbol = "XYZ", quantity = qty, price = px, amount = qty * px, date = at)

    private val quote = Quote(symbol = "XYZ", price = 52.0, prevClose = 50.0, updated = session, quoteTime = session)

    private fun position(txns: List<Txn>, method: String) =
        Ledger.positions(txns, method = method, sessionInstant = session).first { it.symbol == "XYZ" }

    @Test fun aBuyAfterTheSessionGetsNoneOfItsMove() {
        val txns = listOf(buy(100.0, 40.0, session - 2 * day), buy(100.0, 51.0, session + day))
        for (m in listOf(Ledger.FIFO, Ledger.AVERAGE)) {
            val p = position(txns, m)
            assertEquals(m, 200.0, p.shares, 1e-9)
            assertEquals(m, 100.0, p.sharesAfter, 1e-9)
            // Only the 100 shares held through the session moved with it: 100 x (52 - 50).
            assertEquals(m, 200.0, p.dayPnl(quote), 1e-9)
            assertEquals(m, 4.0, p.dayPnlPct(quote), 1e-9)
            val t = Ledger.totals(txns, listOf(p), mapOf("XYZ" to quote))
            assertEquals(m, 200.0, t.dayGain, 1e-9)
            assertEquals(m, 200.0, t.brokerDayGain, 1e-9)
        }
    }

    @Test fun onlyABuyAfterTheSessionIsHeld() {
        val txns = listOf(buy(100.0, 51.0, session + day))
        for (m in listOf(Ledger.FIFO, Ledger.AVERAGE)) {
            val p = position(txns, m)
            assertEquals(m, 0.0, p.dayPnl(quote), 1e-9)
            assertEquals(m, 0.0, p.dayPnlPct(quote), 1e-9)
        }
    }

    @Test fun aLaterSaleTakesTheOlderSharesFirst() {
        // 100 held before, 50 bought after, then 120 sold after: the 100 old shares go first,
        // leaving 30 of the after-session buy - none of which was held during the session.
        val txns = listOf(
            buy(100.0, 40.0, session - 2 * day), buy(50.0, 51.0, session + day),
            sell(120.0, 53.0, session + day + 3_600_000L)
        )
        for (m in listOf(Ledger.FIFO, Ledger.AVERAGE)) {
            val p = position(txns, m)
            assertEquals(m, 30.0, p.shares, 1e-9)
            assertEquals(m, 30.0, p.sharesAfter, 1e-9)
            assertEquals(m, 0.0, p.dayPnl(quote), 1e-9)
        }
    }

    @Test fun aQuoteFromAnEarlierSessionIsLeftOutOfToday() {
        // ABC's quote is from the session before (the last refresh did not return it): its
        // +$2 a share happened then. XYZ is current. Only XYZ's move is today's.
        val abc = Quote(symbol = "ABC", price = 52.0, prevClose = 50.0, quoteTime = session - day)
        val fund = Quote(symbol = "FUNDX", price = 11.0, prevClose = 10.0, quoteTime = session - day,
            quoteType = "MUTUALFUND")
        val txns = listOf(
            buy(100.0, 40.0, session - 3 * day),
            Txn(type = TxnType.BUY, symbol = "ABC", quantity = 100.0, price = 40.0, amount = -4000.0, date = session - 3 * day),
            Txn(type = TxnType.BUY, symbol = "FUNDX", quantity = 10.0, price = 9.0, amount = -90.0, date = session - 3 * day)
        )
        val positions = Ledger.positions(txns, sessionInstant = session)
        val quotes = mapOf("XYZ" to quote, "ABC" to abc, "FUNDX" to fund)
        val t = Ledger.totals(txns, positions, quotes, staleDay = com.tj.portfolio.ui.staleDayRule(quotes.values))
        // XYZ 100 x 2 + the fund's 10 x 1 (a fund is never judged stale); ABC left out.
        assertEquals(210.0, t.dayGain, 1e-9)
        assertEquals(1, t.notUpdatedCount)
        // The value still counts ABC at its last price.
        assertEquals(100 * 52.0 + 100 * 52.0 + 10 * 11.0, t.marketValue, 1e-9)
    }
}

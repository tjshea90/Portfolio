package com.tj.portfolio

import com.tj.portfolio.data.PublicParse
import com.tj.portfolio.data.PublicSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Public's documented shapes: every amount a string, almost nothing nullable. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PublicParseTest {
    private val accounts = """{"accounts":[
        {"accountId":"A1","displayName":"Main","accountType":"BROKERAGE","optionsLevel":"NONE"},
        {"accountId":"A2","accountType":"ROTH_IRA"},
        {"displayName":"no id"}]}"""

    private val portfolio = """{
      "accountId":"A1","accountType":"BROKERAGE",
      "buyingPower":{"cashOnlyBuyingPower":"50.00","buyingPower":"120.50","optionsBuyingPower":"0"},
      "equity":[{"type":"CASH","value":"200.00","percentageOfPortfolio":"10"}],
      "cash":"200.00","totalAccountValue":"2200.25",
      "positions":[
        {"instrument":{"symbol":"aapl","name":"Apple","type":"EQUITY"},"quantity":"10","currentValue":"1900.25",
         "lastPrice":{"lastPrice":"190.025","timestamp":"2026-01-01T00:00:00Z"},
         "positionDailyGain":{"gainValue":"12.5","gainPercentage":"0.66"},
         "costBasis":{"totalCost":"1500","unitCost":"150","gainValue":"400.25","gainPercentage":"26.68"}},
        {"instrument":{"symbol":"BTC","name":"Bitcoin","type":"CRYPTO"},"quantity":"0.5","currentValue":null,
         "positionDailyGain":null,"costBasis":null},
        {"instrument":{"name":"no symbol"},"quantity":"1"}
      ],
      "orders":[{"orderId":"x","side":"BUY","type":"LIMIT","status":"NEW","quantity":"5","instrument":{"symbol":"VOO","type":"EQUITY"}}],
      "strategies":null
    }"""

    @Test fun accountListSkipsRowsWithoutAnId() {
        val l = PublicParse.accountList(accounts)
        assertEquals(listOf("A1", "A2"), l.map { it.first })
        assertEquals("Main", l[0].second)
    }

    @Test fun portfolioParsesStringAmountsAndToleratesNulls() {
        val a = PublicParse.account(portfolio, "A1", "Main", "BROKERAGE")
        assertEquals(2200.25, a.totalValue, 1e-9)
        assertEquals(200.0, a.cash, 1e-9)
        assertEquals(120.5, a.buyingPower, 1e-9)
        assertEquals(2, a.positions.size)            // the symbol-less row is dropped
        val p = a.positions[0]
        assertEquals("AAPL", p.symbol)
        assertEquals(190.025, p.lastPrice, 1e-9)
        assertEquals(12.5, p.dayGain, 1e-9)
        assertEquals(400.25, p.gain, 1e-9)
        assertEquals(0.0, a.positions[1].value, 0.0) // null currentValue -> 0, not a crash
        assertEquals(12.5, a.dayGain, 1e-9)
        assertEquals("BUY", a.orders[0].side)
        assertEquals("VOO", a.orders[0].symbol)
    }

    @Test fun totalFallsBackToPositionsPlusCash() {
        val a = PublicParse.account("""{"cash":"10","positions":[{"instrument":{"symbol":"X","type":"EQUITY"},"currentValue":"90"}]}""", "i", "", "BROKERAGE")
        assertEquals(100.0, a.totalValue, 1e-9)
    }

    @Test fun snapshotRoundTripsThroughJson() {
        val a = PublicParse.account(portfolio, "A1", "Main", "BROKERAGE")
        val back = PublicParse.fromJson(PublicParse.toJson(PublicSnapshot(123L, listOf(a))))
        assertNotNull(back)
        assertEquals(123L, back!!.fetchedAt)
        assertEquals(a, back.accounts[0])
    }

    @Test fun garbageIsRejectedNotThrown() {
        assertNull(PublicParse.fromJson("not json"))
        assertTrue(runCatching { PublicParse.accountList("{}") }.getOrNull()!!.isEmpty())
    }

    @Test fun historyParsesStringAmountsAndKeepsPageToken() {
        val j = """{"transactions":[
          {"timestamp":"2026-05-01T14:00:00Z","id":"1","type":"TRADE","side":"BUY","symbol":"voo","netAmount":"-500.10","quantity":"1.5","fees":"0"},
          {"timestamp":"2026-05-02T14:00:00Z","type":"MONEY_MOVEMENT","subType":"DEPOSIT","netAmount":"100"}],
          "nextToken":"abc","pageSize":2}"""
        val (rows, next) = PublicParse.history(j, "A1")
        assertEquals(2, rows.size)
        assertEquals("VOO", rows[0].symbol)
        assertEquals(-500.10, rows[0].netAmount, 1e-9)
        assertEquals(100.0, rows[1].netAmount, 1e-9)
        assertEquals("abc", next)
    }

    @Test fun taxLotsParseAndRoundTrip() {
        val j = """{"asOf":"2026-05-01","shortTerm":"10.5","longTerm":"-3","totalProfitLoss":"7.5",
          "lots":[{"symbol":"aapl","companyName":"Apple","quantity":"2","costBasis":"300","currentPrice":"170",
                   "currentValue":"340","gainLoss":"40","shortTermGainLoss":"40","longTermGainLoss":"0","details":null,"lotSelectionId":null},
                  {"quantity":"1"}]}"""
        val g = PublicParse.lots(j, "A1")
        assertEquals(1, g.lots.size)                 // the symbol-less lot is dropped
        assertEquals(7.5, g.total, 1e-9)
        assertEquals(40.0, g.lots[0].gain, 1e-9)
        val d = com.tj.portfolio.data.PublicDetails(5L, PublicParse.history("""{"transactions":[{"symbol":"X","netAmount":"1"}]}""", "A1").first, listOf(g), "note")
        assertEquals(d, PublicParse.detailsFromJson(PublicParse.detailsToJson(d)))
    }

    private fun acct(id: String, value: Double, asOf: Long = 0L) =
        com.tj.portfolio.data.PublicAccount(id, id, "BROKERAGE", value, 0.0, 0.0, emptyList(), emptyList(), asOf)

    @Test fun aFailedAccountKeepsItsLastFiguresAndSaysHowOldTheyAre() {
        val prev = PublicSnapshot(1_000L, listOf(acct("A", 10.0), acct("B", 20.0), acct("GONE", 5.0)))
        val got = com.tj.portfolio.data.PublicMerge.snapshot(prev, PublicSnapshot(9_000L, listOf(acct("B", 25.0))), listOf("A", "B"))
        assertEquals(listOf("A", "B"), got.accounts.map { it.id })          // listed order; the closed one dropped
        assertEquals(35.0, got.totalValue, 1e-9)
        assertEquals(1_000L, got.accounts[0].asOf)
        assertEquals(0L, got.accounts[1].asOf)
        // A second failure keeps the FIRST age, and the age survives being saved.
        val again = com.tj.portfolio.data.PublicMerge.snapshot(
            PublicParse.fromJson(PublicParse.toJson(got)), PublicSnapshot(99_000L, listOf(acct("B", 26.0))), listOf("A", "B"))
        assertEquals(1_000L, again.accounts[0].asOf)
    }

    @Test fun theFailureNoteNamesTheAgeOnlyWhenAnOldCopyIsShown() {
        val two = 2 * 3_600_000L
        val now = 100 * 3_600_000L
        val kept = PublicSnapshot(now, listOf(acct("A", 1.0, now - two), acct("B", 1.0)))
        assertEquals("1 account could not be read. Showing its last figures from 2h ago.", com.tj.portfolio.ui.publicFailureNote(kept, listOf("A"), now))
        assertEquals("1 account could not be read.", com.tj.portfolio.ui.publicFailureNote(PublicSnapshot(now, listOf(acct("B", 1.0))), listOf("A"), now))
        assertNull(com.tj.portfolio.ui.publicFailureNote(kept, emptyList(), now))
    }

    private fun txn(acct: String, at: String) =
        com.tj.portfolio.data.PublicTxn(acct, at, "TRADE", "", "X", "BUY", "", 1.0, 1.0, 0.0)

    @Test fun aPartThatFailedIsTakenFromTheSavedDetails() {
        val lotsA = com.tj.portfolio.data.PublicLots("A", 1.0, 2.0, 3.0, emptyList())
        val prev = com.tj.portfolio.data.PublicDetails(1L, listOf(txn("A", "2026-01-01"), txn("B", "2026-01-02"), txn("GONE", "2026-01-03")), listOf(lotsA), "")
        val got = com.tj.portfolio.data.PublicMerge.details(prev, listOf(
            com.tj.portfolio.data.PublicDetailsPart("A", listOf(txn("A", "2026-03-01")), null, olderMissing = true),
            com.tj.portfolio.data.PublicDetailsPart("B", null, com.tj.portfolio.data.PublicLots("B", 0.0, 0.0, 0.0, emptyList()))
        ), 5L, "n", 150)
        assertEquals(listOf("2026-03-01", "2026-01-02", "2026-01-01"), got.history.map { it.timestamp })
        assertEquals(listOf("A", "B"), got.lots.map { it.accountId })
    }

    @Test fun cashAndTotalFallBackToTheEquityBreakdown() {
        val eq = "\"equity\":[{\"type\":\"CASH\",\"value\":\"40\"},{\"type\":\"STOCK\",\"value\":\"60\"}]"
        val a = PublicParse.account("{$eq,\"positions\":[]}", "i", "", "")
        assertEquals(40.0, a.cash, 1e-9)
        assertEquals(100.0, a.totalValue, 1e-9)
        // A stated zero is not a missing field.
        val z = PublicParse.account("{$eq,\"cash\":\"0\",\"totalAccountValue\":\"0\",\"positions\":[]}", "i", "", "")
        assertEquals(0.0, z.cash, 0.0)
        assertEquals(0.0, z.totalValue, 0.0)
    }
}

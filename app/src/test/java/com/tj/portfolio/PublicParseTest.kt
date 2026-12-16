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
}

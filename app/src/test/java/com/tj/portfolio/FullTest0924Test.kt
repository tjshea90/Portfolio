package com.tj.portfolio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.Db
import com.tj.portfolio.data.approxSpanMs
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.domain.Ledger
import com.tj.portfolio.net.ClaudeBridge
import com.tj.portfolio.net.FundamentalsFeed
import com.tj.portfolio.net.HttpResult
import com.tj.portfolio.net.Insider
import com.tj.portfolio.net.MarketData
import com.tj.portfolio.net.SharedAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import com.tj.portfolio.ui.BUSY_EXPLAINING
import com.tj.portfolio.ui.PULL_PRICES
import com.tj.portfolio.ui.PortfolioViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * Regression tests for the 2026-09-24 full test (the reports in audits/2026-09-24). One section per
 * finding ID; the pure-logic halves live next to the code they test where a file exists.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FullTest0924Test {

    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase(Db.DB_NAME)
    }

    @After fun tearDown() { app.deleteDatabase(Db.DB_NAME) }

    private fun settle() {
        ShadowLooper.idleMainLooper(); Thread.sleep(120); ShadowLooper.idleMainLooper()
    }

    @Suppress("UNCHECKED_CAST")
    private fun researchBusy(vm: PortfolioViewModel): MutableStateFlow<String> =
        PortfolioViewModel::class.java.getDeclaredField("_researchBusy")
            .apply { isAccessible = true }.get(vm) as MutableStateFlow<String>

    private fun awaitQuotesIdle(vm: PortfolioViewModel) {
        repeat(60) { if (!vm.ui.value.loading) return; settle() }
    }

    // ---- U-1: a pull on a price screen waits only on the price pass.

    /**
     * Tj's 09-23c screenshot, in the ViewModel: "Explain with Claude" is running on Research,
     * he pulls down on Portfolio, the prices land - and the circle used to keep spinning until
     * Claude answered, then for up to another fifteen minutes (a research job's end never
     * re-derived the flag; only the closed-market poll tick did).
     */
    @Test fun `U-1 a price pull ends with its own pass while a research job is still running`() {
        val vm = PortfolioViewModel(app).also { settle() }
        awaitQuotesIdle(vm)
        val busy = researchBusy(vm)
        busy.value = BUSY_EXPLAINING

        vm.refresh(manual = true)
        settle()
        awaitQuotesIdle(vm)

        assertFalse("the price pass should have finished", vm.ui.value.loading)
        assertTrue("the research job is still running", busy.value.isNotEmpty())
        assertFalse("the Portfolio circle must stop when ITS prices land, not when Claude answers",
            vm.ui.value.pulling(PULL_PRICES))
    }

    // ---- N-2: a well-formed empty v7 answer is not a broken endpoint.

    @Test fun `N-2 Yahoo knowing none of the symbols is an answer, an error page is not`() {
        // What v7 sends for SPX / VIX / a delisted ticker: the endpoint worked.
        assertTrue(MarketData.batchAnswered("""{"quoteResponse":{"result":[],"error":null}}"""))
        assertTrue(MarketData.batchAnswered("""{"quoteResponse":{"result":[{"symbol":"X"}]}}"""))
        // What a broken endpoint looks like: those still count toward the disable.
        assertFalse(MarketData.batchAnswered("<html>Service Unavailable</html>"))
        assertFalse(MarketData.batchAnswered(""))
        assertFalse(MarketData.batchAnswered("""{"finance":{"error":{"code":"Not Found"}}}"""))
        assertFalse(MarketData.batchAnswered(
            """{"quoteResponse":{"result":null,"error":{"code":"Bad Request"}}}"""))
        assertFalse(MarketData.batchAnswered(
            """{"quoteResponse":{"result":[],"error":{"code":"Unauthorized"}}}"""))
    }

    // ---- A-1: a backup shared or picked into the answer importer is refused, not imported.

    @Test fun `A-1 a Portfolio backup is recognised and never imported as an answer`() {
        val db = Db(app)
        db.insertTxn(Txn(type = TxnType.BUY, symbol = "NVDA", quantity = 10.0, price = 100.0,
            amount = -1000.0, date = 1_726_156_800_000L))
        val backup = db.exportJson()
        assertEquals(SharedAnswer.Kind.BACKUP, SharedAnswer.classify(backup))
        assertEquals(SharedAnswer.BACKUP_MESSAGE, SharedAnswer.rejection(SharedAnswer.Kind.BACKUP))

        val vm = PortfolioViewModel(app).also { settle() }
        val shared = vm.importShared(backup)
        assertEquals(SharedAnswer.BACKUP_MESSAGE, shared.message)
        assertNull("a refused backup opens no screen", shared.dest)
        assertEquals(SharedAnswer.BACKUP_MESSAGE, vm.importClaudeFile(backup))
        assertTrue("nothing may be waiting for review",
            vm.importResult.value?.transactions.isNullOrEmpty())

        // A real answer that merely mentions the format name is still an answer.
        assertFalse(SharedAnswer.isBackup("""{"notes":"not a tj-portfolio-backup","transactions":[]}"""))
    }

    @Test fun `A-1 an epoch-number date in an answer is a real date, not an estimate`() {
        val r = ClaudeBridge.parse("""{"portfolioAppResponse":1,"transactions":[
            {"type":"BUY","symbol":"NVDA","quantity":10,"price":100,"date":1726156800000},
            {"type":"BUY","symbol":"AAPL","quantity":1,"price":200,"date":1726156800}]}""")
        assertEquals(2, r.transactions.size)
        r.transactions.forEach { t ->
            assertEquals(1_726_156_800_000L, t.date)
            assertFalse("${t.symbol} must not be flagged estimated",
                (t.note ?: "").contains(Txn.DATE_ESTIMATED))
        }
        assertNull(ClaudeBridge.epochDate(42))
        assertNull(ClaudeBridge.epochDate("1726156800000"))
    }

    // ---- N-3: quoteSummary re-mints the crumb only for a 401.

    private class Probe(val codes: List<Int>) {
        val urls = ArrayList<String>()
        val mints = ArrayList<Boolean>()
        var invalidations = 0
        suspend fun run(): FundamentalsFeed.YahooReply = FundamentalsFeed.yahooFetchWith(
            "SPX", "price",
            get = { url, _ -> urls.add(url); HttpResult(codes[(urls.size - 1).coerceAtMost(codes.size - 1)], "") },
            mint = { force -> mints.add(force); "crumb" },
            invalidate = { invalidations++ }
        )
    }

    @Test fun `N-3 a 404 on both hosts is two requests and no forced crumb mint`() = kotlinx.coroutines.runBlocking {
        val p = Probe(listOf(404, 404))
        assertNull(p.run().result)
        assertEquals(2, p.urls.size)
        assertEquals("never forces a handshake", listOf(false), p.mints)
        assertEquals(0, p.invalidations)
    }

    @Test fun `N-3 a timeout on both hosts does not retry either`() = kotlinx.coroutines.runBlocking {
        val p = Probe(listOf(-1, -1))
        p.run()
        assertEquals(2, p.urls.size)
        assertEquals(listOf(false), p.mints)
    }

    @Test fun `N-3 a 401 still earns exactly one fresh-crumb retry`() = kotlinx.coroutines.runBlocking {
        val p = Probe(listOf(401, 404, 404))
        p.run()
        assertEquals(listOf(false, true), p.mints)
        assertEquals(1, p.invalidations)
        assertEquals("401 on query1, then both hosts once more", 3, p.urls.size)
    }

    // ---- N-4: SEC requests are paced, not just bounded.

    @Test fun `N-4 twenty back-to-back SEC requests span at least nineteen gaps`() {
        var last = 0L
        val start = 1_000_000L
        var t = start
        repeat(20) {
            val at = Insider.nextSendAt(last, t)
            last = at
            t = at            // the next caller arrives the instant this one leaves
        }
        assertTrue("20 requests in ${last - start} ms is faster than 8/s",
            last - start >= 19 * Insider.SEC_MIN_GAP_MS)
        assertTrue("under EDGAR's 10/s cap", Insider.SEC_MIN_GAP_MS >= 100)
        // A request after a long quiet spell goes out at once.
        assertEquals(5_000_000L, Insider.nextSendAt(lastSendAt = 1_000_000L, now = 5_000_000L))
    }

    // ---- L-2: a cancelled pass still unwinding does not block the replacement.

    private fun field(vm: PortfolioViewModel, name: String) =
        PortfolioViewModel::class.java.getDeclaredField(name).apply { isAccessible = true }

    @Test fun `L-2 coming back while a cancelled pass unwinds still starts a new one`() {
        val vm = PortfolioViewModel(app).also { settle() }
        awaitQuotesIdle(vm)
        // The state the app is in a moment after coming back: the old pass was cancelled on
        // the way out but its `finally` (behind a blocking read) has not cleared `loading`.
        @Suppress("UNCHECKED_CAST")
        val ui = field(vm, "_ui").get(vm) as MutableStateFlow<com.tj.portfolio.ui.UiState>
        ui.value = ui.value.copy(loading = true)
        val cancelled = kotlinx.coroutines.Job().apply { cancel() }
        field(vm, "quoteJob").set(vm, cancelled)

        vm.refresh()
        assertTrue("refresh() returned at the loading guard - no replacement pass",
            field(vm, "quoteJob").get(vm) !== cancelled)
        settle(); awaitQuotesIdle(vm)
        assertFalse("the replacement pass must clear the flag when it ends", vm.ui.value.loading)
    }

    // ---- L-3: a price fill asked for in the background runs on return.

    @Test fun `L-3 a research price fill requested in the background runs when the app returns`() {
        val vm = PortfolioViewModel(app).also { settle() }
        @Suppress("UNCHECKED_CAST")
        val pending = field(vm, "pendingPriceFill").get(vm) as MutableSet<String>
        val fill = PortfolioViewModel::class.java
            .getDeclaredMethod("fillResearchPrices", List::class.java).apply { isAccessible = true }

        vm.setForeground(false)
        fill.invoke(vm, listOf("NEWCO"))
        settle()
        assertTrue("the fill must be owed, not dropped into the cancelled scope", "NEWCO" in pending)

        vm.setForeground(true)
        repeat(40) { if (pending.isEmpty()) return@repeat; settle() }
        assertTrue("returning must run the owed fill: $pending", pending.isEmpty())
    }

    // ---- U-3: the Feed's headline sweep stops while something covers the list.

    @Test fun `U-3 the feed list counts as visible only when nothing covers it`() {
        assertTrue(com.tj.portfolio.ui.feedListVisible(onFeedTab = true, detail = null, readerOpen = false))
        assertFalse("an article open over the Feed",
            com.tj.portfolio.ui.feedListVisible(onFeedTab = true, detail = null, readerOpen = true))
        assertFalse("a stock opened from a Feed row",
            com.tj.portfolio.ui.feedListVisible(onFeedTab = true, detail = "NVDA", readerOpen = false))
        assertFalse(com.tj.portfolio.ui.feedListVisible(onFeedTab = false, detail = null, readerOpen = false))
    }

    // ---- A-2: a Merge restore re-arms the replay repair only for the rows it inserted.

    @Test fun `A-2 rows a merge inserted are repair candidates, rows already here are not`() {
        val session = 1_756_909_800_000L
        fun pair(sellId: Long, buyId: Long) = listOf(
            Txn(id = sellId, type = TxnType.SELL, symbol = "NVDA", quantity = 100.0, price = 180.0,
                amount = 18_000.0, date = session, source = "SCREENSHOT"),
            Txn(id = buyId, type = TxnType.BUY, symbol = "NVDA", quantity = 100.0, price = 175.0,
                amount = -17_500.0, date = session, source = "SCREENSHOT"))
        // Mark = 5; a merge inserted ids 50..60.
        val ranges = com.tj.portfolio.ui.parseRepairRanges("50-60")
        listOf(Ledger.FIFO, Ledger.AVERAGE).forEach { m ->
            // Entered chronologically after the fix (ids 10-11, between the mark and the merge):
            // kept as stored - 100 shares, the missing earlier buy reported, NOT erased to 0.
            val kept = Ledger.positions(pair(10, 11), method = m, sessionInstant = session,
                repairBelowId = 5, repairRanges = ranges).single()
            assertEquals("$m kept shares", 100.0, kept.shares, 1e-9)
            assertEquals("$m kept oversold", 100.0, kept.oversold, 1e-9)
            // The merged pair (ids 51-52) may be a pre-fix device's screen order: repaired.
            val merged = Ledger.positions(pair(51, 52), method = m, sessionInstant = session,
                repairBelowId = 5, repairRanges = ranges).single()
            assertEquals("$m merged repaired", 0.0, merged.oversold, 1e-9)
        }
    }

    @Test fun `A-2 repair ranges round-trip and ignore junk`() {
        val r = listOf(1L..5L, 9L..12L)
        assertEquals(r, com.tj.portfolio.ui.parseRepairRanges(com.tj.portfolio.ui.formatRepairRanges(r)))
        assertEquals(emptyList<LongRange>(), com.tj.portfolio.ui.parseRepairRanges(""))
        assertEquals(emptyList<LongRange>(), com.tj.portfolio.ui.parseRepairRanges(null))
        assertEquals(listOf(3L..4L), com.tj.portfolio.ui.parseRepairRanges("x-y;9-2;3-4;7"))
    }

    // ---- A-3: a second same-size fill at a different price is a different trade.

    @Test fun `A-3 a second same-size fill a few cents a share away is not a duplicate`() {
        val db = Db(app)
        val day = 1_756_909_800_000L
        val morning = Txn(type = TxnType.BUY, symbol = "NVDA", quantity = 10.0, price = 180.0,
            amount = -1800.0, date = day)
        val id = db.insertTxn(morning)
        val afternoon = morning.copy(price = 180.80, amount = -1808.0, date = day + 3_600_000L)
        assertNull("10 @ 180.80 is a new trade, not the 10 @ 180.00 already on file",
            db.findDuplicateId(afternoon))
        assertNull(db.findDuplicateIdAnyDate(afternoon))
        // The same trade re-imported with a cent-rounded price still matches.
        val again = morning.copy(price = 180.0, amount = -1800.04)
        assertEquals(id, db.findDuplicateId(again))
        // A big sale's SEC/TAF fee difference still matches.
        val bigId = db.insertTxn(Txn(type = TxnType.SELL, symbol = "AAPL", quantity = 100.0,
            price = 180.0, amount = 18_000.0, date = day))
        assertEquals(bigId, db.findDuplicateId(Txn(type = TxnType.SELL, symbol = "AAPL",
            quantity = 100.0, price = 180.0, amount = 17_999.49, date = day)))
    }

    // ---- A-4: MediaStore's numbered copy of the autosave is still ours.

    @Test fun `A-4 the autosave's numbered copies are recognised, look-alikes are not`() {
        val m = com.tj.portfolio.util.Storage::matchesOwnName
        assertTrue(m("portfolio-autosave.json", "portfolio-autosave.json"))
        assertTrue(m("portfolio-autosave (1).json", "portfolio-autosave.json"))
        assertTrue(m("portfolio-autosave (12).json", "portfolio-autosave.json"))
        assertFalse(m("portfolio-autosave-previous (1).json", "portfolio-autosave.json"))
        assertFalse(m("portfolio-autosave (x).json", "portfolio-autosave.json"))
        assertFalse(m("portfolio-autosave (1).json.bak", "portfolio-autosave.json"))
        assertFalse(m("other (1).json", "portfolio-autosave.json"))
    }

    // ---- S-1: the popup describes the branch the score used for a dated, voteless panel.

    @Test fun `S-1 a dated panel with no readable grade is not called undated, and its weight matches`() {
        val now = 1_800_000_000_000L
        val f = com.tj.portfolio.data.Fundamentals(
            symbol = "XYZ",
            values = mapOf("marketCap" to 1e10),
            consensus = com.tj.portfolio.data.Consensus(mean = 2.0, analysts = 8, buy = 6, hold = 2,
                targetMean = 120.0),
            ratings = listOf(com.tj.portfolio.data.AnalystRating(
                firm = "Firm", date = now - 200L * 86_400_000L, toGrade = "", target = 0.0)),
            fetched = now
        )
        val rec = com.tj.portfolio.net.Recommend.build("XYZ", 100.0, f, now = now)!!
        val note = rec.freshnessNote()
        assertFalse("the dates were there and were used: $note", note.contains("no publication dates"))
        assertTrue(note, note.contains("dated"))
        val panel = com.tj.portfolio.net.RatingRecency.panel(f.ratings, now)!!
        assertTrue("the popup's weight must be capped by the panel's currency like the score's: " +
            "${rec.analystWeight} vs ${panel.currency}", rec.analystWeight <= panel.currency + 1e-9)
    }

    // ---- S-4: an old Research / Advice answer ages from its own date.

    @Test fun `S-4 an answer's asOf decides its age, today's or an unreadable one is now`() {
        val now = java.time.ZonedDateTime.of(2026, 9, 24, 15, 0, 0, 0,
            java.time.ZoneId.of("America/New_York")).toInstant().toEpochMilli()
        val old = ClaudeBridge.answeredAt("2026-09-04", now)!!
        assertEquals(20L, (now - old) / 86_400_000L)
        assertEquals(old, ClaudeBridge.answeredAt("Sep 4, 2026", now))
        assertNull(ClaudeBridge.answeredAt("2026-09-24", now))
        assertNull(ClaudeBridge.answeredAt("", now))
        assertNull(ClaudeBridge.answeredAt("yesterday-ish", now))
    }

    @Test fun `S-4 an old research answer's paragraphs are stamped with its date`() {
        val tenDaysAgo = java.time.LocalDate.now(java.time.ZoneId.of("America/New_York")).minusDays(10)
        val parsed = com.tj.portfolio.net.ResearchBridge.parse("""{"portfolioAppResponse":1,
            "research":{"asOf":"$tenDaysAgo","best":[{"symbol":"XYZ","why":"Cheap today.","conviction":7}]}}""")
        assertTrue(parsed.error ?: "", parsed.error == null)
        val at = parsed.answeredAt!!
        assertTrue(parsed.notes.contains("dated"))
        val row = com.tj.portfolio.data.ResearchRow(symbol = "XYZ")
        val merged = com.tj.portfolio.net.ResearchBridge.merge(listOf(row), parsed.best, at).single()
        assertEquals(at, merged.whyAt)
        val days = (System.currentTimeMillis() - merged.whyAt) / 86_400_000L
        assertTrue("stamped $days days ago", days in 9L..10L)
    }

    @Test fun `S-4 an old advice answer is not generated just now`() {
        val r = ClaudeBridge.parse("""{"portfolioAppResponse":1,"asOf":"2020-01-02",
            "advice":{"summary":"Too concentrated in one name.","risks":"","actions":[],"stocks":[]}}""")
        val gen = r.advice!!.generated
        assertTrue("generated ${gen} should be in 2020", gen < 1_600_000_000_000L)
    }

    // ---- S-5: the app's relative-date earnings line is rebuilt, never frozen as Claude's.

    @Test fun `S-5 the app's earnings phrase is recognised and split from Claude's words`() {
        val R = com.tj.portfolio.net.Research
        assertEquals("Earnings in 6 days - Sep 27 (estimated)",
            R.appEarningsPart("Earnings in 6 days - Sep 27 (estimated)"))
        assertEquals("", R.claudeCatalystPart("Earnings in 6 days - Sep 27"))
        assertEquals("FDA decision Friday", R.claudeCatalystPart("Earnings today - FDA decision Friday"))
        assertEquals("FDA decision Friday", R.claudeCatalystPart("FDA decision Friday"))
        // Claude's line keeps TODAY's earnings phrase in front, so "earnings due today" survives.
        val merged = R.combineCatalyst("Earnings today", "Guidance risk on the call")
        assertTrue(merged, merged.startsWith(R.CATALYST_EARNINGS_TODAY))
        assertTrue(merged.endsWith("Guidance risk on the call"))
        assertEquals("Earnings today", R.combineCatalyst("Earnings today", ""))
        assertEquals("Buyback news", R.combineCatalyst("", "Buyback news"))
    }

    @Test fun `S-5 a rebuild does not carry a frozen app catalyst over the fresh one`() {
        val now = System.currentTimeMillis()
        val old = com.tj.portfolio.data.ResearchSet(best = listOf(com.tj.portfolio.data.ResearchRow(
            symbol = "XYZ", why = "Cheap.", whyAt = now - 2 * 86_400_000L, conviction = 7,
            catalyst = "Earnings in 6 days - Sep 27")), generated = now - 3_600_000L)
        val fresh = com.tj.portfolio.data.ResearchSet(best = listOf(com.tj.portfolio.data.ResearchRow(
            symbol = "XYZ", catalyst = "Earnings in 4 days - Sep 27")), generated = now)
        val out = com.tj.portfolio.ui.carryExplanations(old, fresh, now).best.single()
        assertEquals("Earnings in 4 days - Sep 27", out.catalyst)
        assertEquals("Claude's paragraph still carries", "Cheap.", out.why)
        // Claude's own words ride on top of the FRESH phrase.
        val old2 = old.copy(best = listOf(old.best.single().copy(
            catalyst = "Earnings in 6 days - Sep 27 - Guidance risk")))
        assertEquals("Earnings in 4 days - Sep 27 - Guidance risk",
            com.tj.portfolio.ui.carryExplanations(old2, fresh, now).best.single().catalyst)
    }

    // ---- S-6: a stale fund Claude added does not become a permanent row.

    @Test fun `S-6 a Claude-added fund with a stale paragraph is gone after a cold launch and a rebuild`() {
        val now = System.currentTimeMillis()
        val vti = com.tj.portfolio.data.ResearchRow(symbol = "VTI", why = "Broad US market.",
            whyAt = now - 20 * 86_400_000L, catalyst = "broad US equity", conviction = 9)
        val set = com.tj.portfolio.data.ResearchSet(etfs = listOf(vti))
        val launched = com.tj.portfolio.ui.evictStaleWhy(set, now)
        assertTrue("dropped outright at launch", launched.etfs.none { it.symbol == "VTI" })
        // And even if a row reached a rebuild blanked, the rebuild does not resurrect a stale one.
        val rebuilt = com.tj.portfolio.ui.carryEtfExplanations(launched.etfs, emptyList(), now)
        assertTrue(rebuilt.none { it.symbol == "VTI" })
    }

    // ---- S-7: a Day Trading paragraph lives for its own session only.

    @Test fun `S-7 a previous session's Day Trading paragraph is not carried onto today's row`() {
        val now = System.currentTimeMillis()
        val weekOld = com.tj.portfolio.data.ResearchRow(symbol = "GME", why = "In play today.",
            whyAt = now - 7 * 86_400_000L, conviction = 8, catalyst = "Halt risk")
        val old = com.tj.portfolio.data.ResearchSet(dayTrading = listOf(weekOld), generated = now - 3_600_000L)
        val fresh = com.tj.portfolio.data.ResearchSet(dayTrading = listOf(
            com.tj.portfolio.data.ResearchRow(symbol = "GME")), generated = now)
        val row = com.tj.portfolio.ui.carryExplanations(old, fresh, now).dayTrading.single()
        assertEquals("", row.why)
        assertEquals(0, row.conviction)
        val launched = com.tj.portfolio.ui.evictStaleWhy(old, now).dayTrading.single()
        assertEquals("the cold launch expires it too", "", launched.why)
        assertEquals(0, launched.conviction)
    }

    // ---- S-8: strategy products and state/HY munis are not "the same exposure".

    @Test fun `S-8 strategy funds, state munis and banded junk no longer join the plain index group`() {
        val k = com.tj.portfolio.net.EtfExposure::keyOf
        val voo = k("Vanguard S&P 500 ETF")
        assertEquals("US large cap - S&P 500", voo)
        listOf("Invesco S&P 500 Top 50 ETF", "NEOS S&P 500 High Income ETF",
            "Invesco S&P 500 High Beta ETF", "Invesco S&P 500 Revenue ETF",
            "Invesco S&P 500 GARP ETF", "SPDR S&P 500 Fossil Fuel Reserves Free ETF"
        ).forEach { assertTrue("$it keyed with VOO", k(it) != voo) }
        assertTrue(k("NEOS Nasdaq-100 High Income ETF") != k("Invesco QQQ Trust"))
        assertTrue(k("iShares MSCI Emerging Markets ex China ETF") != k("iShares MSCI Emerging Markets ETF"))
        assertTrue(k("ProShares Bitcoin Strategy ETF") != k("iShares Bitcoin Trust ETF"))
        val mub = k("iShares National Muni Bond ETF")
        assertEquals("Bonds - municipal", mub)
        assertNull(k("iShares California Muni Bond ETF"))
        assertTrue(k("VanEck High Yield Muni ETF") != mub)
        assertTrue(k("JPMorgan Ultra-Short Municipal Income ETF") != mub)
        assertTrue(k("SPDR Bloomberg Short Term High Yield Bond ETF") !=
            k("iShares iBoxx High Yield Corporate Bond ETF"))
    }

    @Test fun `S-8 every fund a survivor beat is named on its card`() {
        val names = listOf("Vanguard S&P 500 ETF" to "VOO", "iShares Core S&P 500 ETF" to "IVV",
            "SPDR Portfolio S&P 500 ETF" to "SPLG", "SPDR S&P 500 ETF Trust" to "SPY",
            "Some Other S&P 500 Index Fund" to "OTHR")
        val out = com.tj.portfolio.net.EtfExposure.dedupe(names, { it.first }, { it.second })
        assertEquals(1, out.size)
        assertEquals(listOf("IVV", "SPLG", "SPY", "OTHR"), out.single().second)
    }

    // ---- D-3: a weekend or holiday plan is for the next session.

    private fun ny(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = java.time.ZonedDateTime.of(
        y, mo, d, h, mi, 0, 0, java.time.ZoneId.of("America/New_York")).toInstant().toEpochMilli()

    @Test fun `D-3 weekend plans survive to Monday, a Friday session plan does not`() {
        // 2026-09-25 is a Friday.
        val keep = com.tj.portfolio.ui.planStillForSession(ny(2026, 9, 25, 22), ny(2026, 9, 26, 10))
        assertTrue("Fri 22:00 -> Sat 10:00", keep)
        assertTrue("Sat 10:00 -> Mon 08:00",
            com.tj.portfolio.ui.planStillForSession(ny(2026, 9, 26, 10), ny(2026, 9, 28, 8)))
        assertTrue("Sun 11:00 -> Mon 08:00",
            com.tj.portfolio.ui.planStillForSession(ny(2026, 9, 27, 11), ny(2026, 9, 28, 8)))
        assertFalse("Friday's own session plan is not Monday's",
            com.tj.portfolio.ui.planStillForSession(ny(2026, 9, 25, 10), ny(2026, 9, 28, 10)))
        assertEquals(com.tj.portfolio.net.MarketClock.dayKey(ny(2026, 9, 28, 12)),
            com.tj.portfolio.net.MarketClock.sessionFor(ny(2026, 9, 26, 12)))
    }

    @Test fun `D-3 Friday's answer imported over the weekend is current until Monday's open`() {
        val b = com.tj.portfolio.net.DayTradingBridge
        assertTrue(b.answerIsCurrent("2026-09-25", ny(2026, 9, 26, 11)))
        assertTrue(b.answerIsCurrent("2026-09-25", ny(2026, 9, 28, 8)))
        assertFalse("not once Monday's session has started",
            b.answerIsCurrent("2026-09-25", ny(2026, 9, 28, 10)))
        assertFalse("Thursday's answer is not Monday's",
            b.answerIsCurrent("2026-09-24", ny(2026, 9, 26, 11)))
    }

    // ---- D-2: an evening Claude plan is not replaced by the next pre-market tick.

    @Test fun `D-2 a plan imported after the close survives the post-close stamp and the 04 00 tick`() {
        val imported = ny(2026, 9, 28, 17, 10)          // Monday evening
        val claude = com.tj.portfolio.data.ResearchRow(symbol = "GME", price = 22.5,
            entryPrice = 23.0, stopPrice = 21.5, targetPrice = 26.0, setup = "Claude breakout",
            planByClaude = true, why = "Plan for tomorrow.", whyAt = imported,
            // What the 18:00 post-close sweep left on it: today's date.
            sessionDay = com.tj.portfolio.net.MarketClock.dayKey(imported))
        val tuesday = com.tj.portfolio.net.MarketClock.dayKey(ny(2026, 9, 29, 4, 5))
        val tech = com.tj.portfolio.net.DayTradingTechnicals.DayTechnicals(
            atr14 = 2.5, adr = 1.1, prevHigh = 23.0, sessionDay = tuesday, intradayFetched = true,
            lastPrice = 22.6)
        val out = com.tj.portfolio.ui.mergeDayTradingTech(claude, tech, minutesLeft = 390,
            now = ny(2026, 9, 29, 4, 5))
        assertTrue("Claude's plan for Tuesday was replaced at Tuesday 04:05", out.planByClaude)
        assertEquals(23.0, out.entryPrice, 1e-9)
        // A plan made during Monday's session does roll over.
        val mondaySession = claude.copy(whyAt = ny(2026, 9, 28, 11))
        assertFalse(com.tj.portfolio.ui.mergeDayTradingTech(mondaySession, tech, minutesLeft = 390,
            now = ny(2026, 9, 29, 4, 5)).planByClaude)
    }

    // ---- D-5: a bar or range still printing is not a trigger level.

    @Test fun `D-5 the opening bar counts only once it has closed`() {
        val T = com.tj.portfolio.net.DayTradingTechnicals
        val open930 = ny(2026, 9, 28, 9, 30) / 1000
        val first = com.tj.portfolio.net.DayTradingTechnicals.Bar(t = open930, open = 20.0, high = 20.07, low = 19.95, close = 19.98, volume = 1000.0)
        assertFalse("09:32 - the 09:30 bar is still printing", T.openingBarComplete(listOf(first)))
        val second = com.tj.portfolio.net.DayTradingTechnicals.Bar(t = open930 + 300, open = 19.98, high = 20.2, low = 19.9, close = 20.1, volume = 900.0)
        assertTrue(T.openingBarComplete(listOf(first, second)))
    }

    @Test fun `D-5 an incomplete 30-minute range is not offered as the breakout level`() {
        val tech = com.tj.portfolio.net.DayTradingTechnicals.DayTechnicals(
            atr14 = 2.0, adr = 1.0, atrIntraday = 0.3, sessionLive = true, sessionDay = "20260928",
            openingRangeHigh = 20.07, openingRangeLow = 19.9, openingRangeComplete = false,
            prevHigh = 21.5, prevClose = 19.8, vwap = 19.95, sessionHigh = 20.07, sessionLow = 19.9,
            lastPrice = 20.0)
        val (plan, _) = com.tj.portfolio.net.ResearchScore.planInternal(20.0, tech, minutesLeft = 385, closeMinute = 960)
        if (plan != null) assertFalse("planned off a range still printing: ${plan.trigger}",
            plan.trigger.contains("opening-range"))
    }

    // ---- C-2: five weekday sessions are not a truncated 5D chart.

    @Test fun `C-2 Monday open to Friday morning is a whole 5D chart, two days is not`() {
        val f = com.tj.portfolio.net.ChartFeed
        assertFalse("Mon 09:30 -> Fri 09:35", f.truncatedSpan(com.tj.portfolio.data.ChartRange.D5, 4.0))
        assertFalse(f.truncatedSpan(com.tj.portfolio.data.ChartRange.D5, 6.3))
        assertTrue("listed two days ago", f.truncatedSpan(com.tj.portfolio.data.ChartRange.D5, 1.3))
    }

    // ---- C-3 / C-5: both comparison lines share a real start, in the same session.

    private fun cseries(sym: String, range: com.tj.portfolio.data.ChartRange, start: Long, step: Long,
                        closes: List<Double>) = com.tj.portfolio.data.ChartSeries(
        symbol = sym, range = range,
        points = closes.mapIndexed { i, c -> com.tj.portfolio.data.ChartPoint(start + i * step, c) },
        baseline = closes.first(), currency = "USD", fetched = System.currentTimeMillis())

    @Test fun `C-3 a stock older than SPY is anchored where both exist`() {
        val day = 86_400L
        val stock = cseries("KO", com.tj.portfolio.data.ChartRange.MAX, 1_000_000L, day, List(10) { 10.0 + it })
        val spy = cseries("SPY", com.tj.portfolio.data.ChartRange.MAX, 1_000_000L + 4 * day, day, List(6) { 100.0 + it })
        assertEquals("the later of the two first candles", 1_000_000L + 4 * day,
            com.tj.portfolio.ui.compareAnchorFor(stock, com.tj.portfolio.data.ChartRange.MAX, spy))
        val pair = com.tj.portfolio.ui.compareLines(stock, spy, stock, com.tj.portfolio.data.ChartRange.MAX)!!
        // At the shared anchor (index 4) both lines read 0%.
        assertEquals(0.0, pair.other[4], 1e-9)
        assertEquals(0.0, pair.own[4], 1e-9)
    }

    @Test fun `C-5 a benchmark that ends before the stock's window is no overlay`() {
        val stock = cseries("X", com.tj.portfolio.data.ChartRange.M1, 2_000_000L, 1000L, listOf(1.0, 2.0, 3.0))
        val stale = cseries("SPY", com.tj.portfolio.data.ChartRange.M1, 1_000_000L, 1000L, listOf(5.0, 6.0, 7.0))
        assertNull(com.tj.portfolio.ui.comparePercents(stock, stale))
    }

    // ---- C-4: a window held on a boundary does not flip the range every frame.

    @Test fun `C-4 wobbling around every ladder boundary settles instead of flipping`() {
        val R = com.tj.portfolio.data.ChartRange
        val ladder = R.ZOOM_LADDER          // widest first
        for (i in 0 until ladder.size - 1) {
            val coarse = ladder[i]; val fine = ladder[i + 1]
            val edge = fine.approxSpanMs
            var cur = R.rangeForSpan((edge * 1.01).toLong(), fine)
            assertEquals("just past ${fine.label} needs ${coarse.label}", coarse, cur)
            // The wobble back and forth across the edge must not flip back.
            repeat(6) { k ->
                val span = if (k % 2 == 0) (edge * 0.99).toLong() else (edge * 1.01).toLong()
                cur = R.rangeForSpan(span, cur)
                assertEquals("frame $k at ${fine.label}/${coarse.label}", coarse, cur)
            }
            // Clearly inside the finer rung, it does go finer (to the finest rung that covers it).
            val deep = R.rangeForSpan((edge * 0.2).toLong(), coarse)   // below KEEP_DOWN too
            assertTrue("${coarse.label} -> ${deep.label}", deep.approxSpanMs <= fine.approxSpanMs)
        }
    }

    // ---- D-11 / D-12: the evaluation honours the flat time; a failed fetch is not "no data".

    @Test fun `D-11 bars from the plan's last ten minutes are not the trade's`() {
        val e = com.tj.portfolio.net.DayTradingEval
        assertTrue(e.beforeFlatTime(ny(2026, 9, 28, 15, 45) / 1000))
        assertFalse(e.beforeFlatTime(ny(2026, 9, 28, 15, 50) / 1000))
        assertFalse(e.beforeFlatTime(ny(2026, 9, 28, 15, 55) / 1000))
        // Half day (the Friday after Thanksgiving): flat by 12:50.
        assertFalse(e.beforeFlatTime(ny(2026, 11, 27, 12, 50) / 1000))
        assertTrue(e.beforeFlatTime(ny(2026, 11, 27, 12, 45) / 1000))
    }

    @Test fun `D-12 an answered window with no bars is told apart from a failed request`() {
        val e = com.tj.portfolio.net.DayTradingEval
        assertTrue(e.answeredNoBars("""{"chart":{"result":[{"meta":{"symbol":"X"}}],"error":null}}"""))
        assertFalse(e.answeredNoBars("<html>busy</html>"))
        assertFalse(e.answeredNoBars("""{"chart":{"result":null,"error":{"code":"Too Many Requests"}}}"""))
    }

    // ---- D-6: after the close, "the last session" is today's.

    @Test fun `D-6 today's session counts as completed from the close, not twenty minutes later`() {
        val T = com.tj.portfolio.net.DayTradingTechnicals
        fun day(d: Int) = com.tj.portfolio.net.DayTradingTechnicals.Bar(
            t = ny(2026, 9, d, 9, 30) / 1000, open = 10.0, high = 11.0 + d, low = 9.0, close = 10.5, volume = 1e6)
        val daily = listOf(day(24), day(25), day(28))
        assertEquals("during the session today is still forming", 2,
            T.completedSessions(daily, ny(2026, 9, 28, 15, 0)).size)
        val at1605 = T.completedSessions(daily, ny(2026, 9, 28, 16, 5))
        assertEquals("16:05 - the day is over", 3, at1605.size)
        assertEquals(11.0 + 28, at1605.last().high, 1e-9)
    }

    // ---- D-9: the beginner card keeps the plan's own direction.

    @Test fun `D-9 a pullback plan the price dipped under says the buy price was reached, not climb`() {
        val R = com.tj.portfolio.net.ResearchScore
        // Claude's pullback: limit 100, stop 97, target 106, made with the stock at 105.
        val s = R.beginnerSummary("HOT", price = 99.2, entry = 100.0, stop = 97.0, target = 106.0,
            setup = "Buy the dip", planPrice = 105.0)!!
        assertFalse("the plan's instruction must not flip: ${s.headline}", s.headline.contains("climbs"))
        assertTrue(s.headline, s.headline.contains("already reached the buy price"))
        assertFalse(s.skip)
        // The app's own setup name decides when no plan price was kept (older cache).
        val byName = R.beginnerSummary("HOT", price = 99.2, entry = 100.0, stop = 97.0,
            target = 106.0, setup = R.SETUP_PULLBACK)!!
        assertTrue(byName.headline, byName.headline.contains("already reached"))
        // A breakout the price ran through (still under target) is reached too, not "drops to".
        val bo = R.beginnerSummary("HOT", price = 103.0, entry = 102.0, stop = 99.0, target = 110.0,
            setup = R.SETUP_BREAKOUT, planPrice = 100.0)!!
        assertFalse(bo.headline, bo.headline.contains("drops"))
        assertTrue(bo.headline, bo.headline.contains("already reached"))
        // Not yet reached: the plan's own direction, same words as before.
        val waiting = R.beginnerSummary("HOT", price = 104.0, entry = 100.0, stop = 97.0,
            target = 106.0, setup = "Support bounce", planPrice = 105.0)!!
        assertTrue(waiting.headline, waiting.headline.contains("drops to"))
        // Nothing known about the plan: the live price decides, as before.
        assertTrue(R.beginnerSummary("HOT", price = 99.2, entry = 100.0, stop = 97.0,
            target = 106.0, setup = "Range")!!.headline.contains("climbs"))
    }

    @Test fun `D-9 the plan price is kept with the plan and survives the cache`() {
        val row = com.tj.portfolio.data.ResearchRow(symbol = "HOT", price = 99.2, entryPrice = 100.0,
            stopPrice = 97.0, targetPrice = 106.0, setup = "Pullback", planByClaude = true,
            planPrice = 105.0)
        val back = com.tj.portfolio.data.ResearchRow.fromJson(row.toJson())!!
        assertEquals(105.0, back.planPrice, 1e-9)
        // Cleared with the levels it belongs to.
        assertEquals(0.0, com.tj.portfolio.ui.dropUnusableClaudeLevels(
            listOf(row.copy(price = 10.0)))[0].planPrice, 1e-9)
        // Claude's levels merged onto an app row take the price they were checked against.
        val app = com.tj.portfolio.data.ResearchRow(symbol = "HOT", price = 105.0)
        val merged = com.tj.portfolio.net.DayTradingBridge.merge(listOf(app), listOf(
            com.tj.portfolio.data.ResearchRow(symbol = "HOT", why = "w", entryPrice = 100.0,
                stopPrice = 97.0, targetPrice = 108.0, setup = "Pullback", planByClaude = true)))
        assertEquals(105.0, merged[0].planPrice, 1e-9)
    }

    // ---- D-10: the technicals half follows the live reading, every tick.

    @Test fun `D-10 the technicals bonus is recomputed each tick from the build-time halves`() {
        val R = com.tj.portfolio.net.ResearchScore
        fun tech(vwap: Double) = com.tj.portfolio.net.DayTradingTechnicals.DayTechnicals(
            atr14 = 1.0, vwap = vwap, sessionDay = "2026-09-24", sessionLive = true)
        val built = com.tj.portfolio.data.ResearchRow(symbol = "GME", price = 22.5,
            score = R.blendedScore(50, 40), reasons = listOf("base reason"),
            dtLikelihood = 50, dtConfidence = 40,
            dtBaseLikelihood = 50, dtBaseConfidence = 40, dtBaseReasonCount = 1)
        // 09:00 pre-market: no VWAP yet - nothing to add.
        val t1 = com.tj.portfolio.ui.scoreDayTradingRow(built, tech(0.0))
        assertEquals(50, t1.dtLikelihood)
        // 09:40 above VWAP: the bonus arrives on a LATER tick (it used to be frozen at the first).
        val t2 = com.tj.portfolio.ui.scoreDayTradingRow(t1, tech(21.0))
        assertTrue(t2.dtLikelihood > 50)
        assertEquals(1, t2.reasons.count { it.contains("VWAP") })
        // The same reading again compounds nothing.
        val t3 = com.tj.portfolio.ui.scoreDayTradingRow(t2, tech(21.0))
        assertEquals(t2.dtLikelihood, t3.dtLikelihood)
        assertEquals(t2.dtConfidence, t3.dtConfidence)
        assertEquals(t2.reasons, t3.reasons)
        // Fell below VWAP: the "buyers in control" line and its points go.
        val t4 = com.tj.portfolio.ui.scoreDayTradingRow(t3, tech(30.0))
        assertEquals(50, t4.dtLikelihood)
        assertEquals(40, t4.dtConfidence)
        assertEquals(listOf("base reason"), t4.reasons)
        // The base survives the disk cache.
        val back = com.tj.portfolio.data.ResearchRow.fromJson(t2.toJson())!!
        assertEquals(50, back.dtBaseLikelihood); assertEquals(40, back.dtBaseConfidence)
        assertEquals(1, back.dtBaseReasonCount)
    }

    // ---- L-7: leaving the app mid-search does not strand the search spinner.

    @Test fun `L-7 a search cancelled by leaving the app clears its spinner when it unwinds`() {
        val vm = PortfolioViewModel(app).also { settle() }
        vm.searchSymbols("AAPL")
        assertTrue(vm.searching.value)
        // Past the debounce and into the request: its return is queued behind Main.
        ShadowLooper.idleMainLooper(250, java.util.concurrent.TimeUnit.MILLISECONDS)
        Thread.sleep(150)
        vm.setForeground(false)          // cancels, then nulls searchJob
        settle(); settle()
        assertFalse("the search spinner must not stay on", vm.searching.value)
    }

    // ---- L-6: a stale ViewModel's onCleared cannot detach the next one's HTTP disk cache.

    @Test fun `L-6 detaching a disk cache that is no longer attached leaves the current one`() {
        val H = com.tj.portfolio.net.Http
        fun cache() = object : com.tj.portfolio.net.Http.DiskCache {
            override fun load(url: String): Triple<String, String, String>? = null
            override fun save(url: String, etag: String, lastModified: String, body: String) {}
            override fun touch(url: String) {}
            override fun forget(url: String) {}
        }
        val old = cache(); val new = cache()
        val disk = com.tj.portfolio.net.Http::class.java.getDeclaredField("disk")
            .apply { isAccessible = true }
        try {
            H.attachDiskCache(old)
            H.attachDiskCache(new)           // the next ViewModel's init
            H.detachDiskCache(old)           // the old one's late onCleared
            assertTrue(disk.get(H) === new)
            H.detachDiskCache(new)
            assertNull(disk.get(H))
        } finally { H.attachDiskCache(null) }
    }

    // ---- N-5: a late 401 cannot wipe a crumb minted after the one it was sent with.

    @Test fun `N-5 invalidate clears only the crumb the failed request used`() {
        val auth = com.tj.portfolio.net.YahooAuth
        val f = auth::class.java.getDeclaredField("crumb").apply { isAccessible = true }
        val before = f.get(auth)
        try {
            f.set(auth, "NEWcrumb")
            auth.invalidate(used = "OLDcrumb")
            assertEquals("NEWcrumb", f.get(auth))
            auth.invalidate(used = "NEWcrumb")
            assertEquals("", f.get(auth))
        } finally { f.set(auth, before) }
    }

    // ---- N-6: TLS failures are classified by type, not by the message's wording.

    @Test fun `N-6 an Android-worded certificate failure is recognised as TLS`() {
        val H = com.tj.portfolio.net.Http
        assertTrue(H.isTlsFailure(javax.net.ssl.SSLHandshakeException("Chain validation failed")))
        assertTrue(H.isTlsFailure(java.io.IOException("wrapped",
            java.security.cert.CertificateExpiredException("timestamp check failed"))))
        assertFalse(H.isTlsFailure(java.net.UnknownHostException("api.tradestie.com")))
        assertFalse(H.isTlsFailure(java.net.SocketTimeoutException("timeout")))
    }

    // ---- N-7: no baseline fetch until the add-day's window can hold a close.

    @Test fun `N-7 a baseline window with no weekday session is not worth a request`() {
        fun day(y: Int, m: Int, d: Int) = java.util.Calendar.getInstance().apply {
            clear(); set(y, m - 1, d)
        }.timeInMillis
        val has = { a: Long, b: Long -> com.tj.portfolio.ui.baselineWindowHasSession(a, b) }
        assertFalse("added today", has(day(2026, 9, 24), day(2026, 9, 24)))
        assertTrue("added yesterday (Wed)", has(day(2026, 9, 23), day(2026, 9, 24)))
        // Added Saturday 26 Sep: Sunday and Monday have nothing closed yet; Tuesday does.
        assertFalse(has(day(2026, 9, 26), day(2026, 9, 27)))
        assertFalse(has(day(2026, 9, 26), day(2026, 9, 28)))
        assertTrue(has(day(2026, 9, 26), day(2026, 9, 29)))
    }

    // ---- N-9: a recent chart body carries the time it was fetched.

    @Test fun `N-9 a shared body is stamped with its fetch time, not the read time`() {
        val r = com.tj.portfolio.net.RecentBodies
        r.clear()
        val url = com.tj.portfolio.net.ChartFeed.url("query1", "GME", com.tj.portfolio.data.ChartRange.D1)
        r.put(url, "body", now = 1_000L)
        assertEquals(1_000L to "body", r.getStamped(url, now = 20_000L))
        assertNull(r.getStamped(url, now = 40_000L))
        r.clear()
    }

    // ---- N-10: a Claude 403 is an answer with a reason, not a throttle.

    @Test fun `N-10 a 403 from a POST keeps its error body and arms no cooldown`() {
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getLoopbackAddress())
        kotlin.concurrent.thread(isDaemon = true) {
            repeat(2) {
                runCatching {
                    server.accept().use { sock ->
                        val input = sock.getInputStream().bufferedReader()
                        var len = 0
                        while (true) {
                            val line = input.readLine() ?: break
                            if (line.isEmpty()) break
                            if (line.startsWith("Content-Length:", ignoreCase = true))
                                len = line.substringAfter(':').trim().toInt()
                        }
                        repeat(len) { input.read() }
                        val b = """{"error":{"type":"permission_error","message":"no access to this model"}}"""
                        sock.getOutputStream().apply {
                            write(("HTTP/1.1 403 Forbidden\r\nContent-Type: application/json\r\n" +
                                "Content-Length: ${b.length}\r\nConnection: close\r\n\r\n$b").toByteArray())
                            flush()
                        }
                    }
                }
            }
        }
        try {
            val url = "http://127.0.0.1:${server.localPort}/v1/messages"
            val first = kotlinx.coroutines.runBlocking { com.tj.portfolio.net.Http.postJson(url, "{}") }
            assertEquals(403, first.code)
            assertTrue(first.body, first.body.contains("no access to this model"))
            val again = kotlinx.coroutines.runBlocking { com.tj.portfolio.net.Http.postJson(url, "{}") }
            assertEquals("the retry must reach the server, not a local cooldown", 403, again.code)
        } finally {
            server.close()
            com.tj.portfolio.net.Http.clearCooldowns()
        }
    }

    // ---- A-5: a write the database refused is not counted as written.

    private fun txn(sym: String, px: Double = 10.0) = Txn(type = TxnType.BUY, symbol = sym,
        quantity = 1.0, price = px, amount = -px, fees = 0.0, date = 1_758_000_000_000L,
        note = null, source = "MANUAL")

    @Test fun `A-5 a Replace restore that loses a row to a write error rolls back and says so`() {
        val src = Db(app)
        src.insertTxn(txn("GOOD")); src.insertTxn(txn("BAD"))
        val json = src.exportJson()
        src.close(); app.deleteDatabase(Db.DB_NAME)

        val db = Db(app)
        db.insertTxn(txn("KEEP"))
        db.writableDatabase.execSQL("CREATE TRIGGER no_bad BEFORE INSERT ON txns " +
            "WHEN NEW.symbol = 'BAD' BEGIN SELECT RAISE(ABORT, 'disk full'); END")
        val r = db.restoreJson(json, replace = true)
        assertTrue("the failed write must be reported: $r", r.error != null)
        assertEquals(listOf("KEEP"), db.allTxns().map { it.symbol })
        db.close()
    }

    // ---- A-6: undo snapshots never overwrite each other, and any symbol gets one.

    @Test fun `A-6 snapshot names are unique within a minute and safe for any symbol`() {
        val taken = HashSet<String>()
        val a = com.tj.portfolio.ui.snapshotFileName("replace", "2026-09-24-1600") { it in taken }
        taken += a
        val b = com.tj.portfolio.ui.snapshotFileName("replace", "2026-09-24-1600") { it in taken }
        assertTrue(a != b)
        val brk = com.tj.portfolio.ui.snapshotFileName("delete-BRK/B", "2026-09-24-1600") { false }
        assertFalse("no path separator in a file name: $brk", brk.contains('/'))
        assertTrue(brk.startsWith(com.tj.portfolio.util.Storage.BEFORE_PREFIX))
    }

    // ---- A-7: a late extraction joins the review already waiting.

    @Test fun `A-7 a late extraction is added to a waiting review, an error leaves it alone`() {
        val shared = com.tj.portfolio.net.ExtractResult(listOf(txn("SHR")), "shared")
        val late = com.tj.portfolio.net.ExtractResult(listOf(txn("SCR")), "screens")
        val merged = com.tj.portfolio.ui.mergeIntoPendingReview(shared, late)
        assertEquals(listOf("SHR", "SCR"), merged.transactions.map { it.symbol })
        val failed = com.tj.portfolio.net.ExtractResult(emptyList(), "", "Extraction failed")
        assertTrue(com.tj.portfolio.ui.mergeIntoPendingReview(shared, failed) === shared)
        assertTrue(com.tj.portfolio.ui.mergeIntoPendingReview(null, late) === late)
    }

    // ---- A-8: a non-finite number in a backup cannot break every later export.

    @Test fun `A-8 a backup carrying Infinity restores without poisoning the export`() {
        val db = Db(app)
        db.insertTxn(txn("INF"))
        val root = org.json.JSONObject(db.exportJson())
        root.getJSONArray("transactions").getJSONObject(0).put("price", "Infinity")
        // F1: not stored as 0 any more either - the Replace is refused and nothing changes.
        val r = db.restoreJson(root.toString(), replace = true)
        assertTrue(r.error!!.contains("price"))
        assertNull(db.restoreJson(root.toString(), replace = false).error)
        val again = db.exportJson()          // threw on the stored Infinity before the fix
        assertTrue(again.contains("INF"))
        db.close()
    }

    // ---- A-10: a column an interrupted upgrade never added is put back on open.

    @Test fun `A-10 a watchlist missing added_price is repaired when the database opens`() {
        val db = Db(app)
        db.addWatch("AAPL")
        // The shape an upgrade whose v8 ALTER failed leaves behind (no DROP COLUMN in this SQLite).
        db.writableDatabase.apply {
            execSQL("CREATE TABLE w_old AS SELECT symbol, added FROM watchlist")
            execSQL("DROP TABLE watchlist")
            execSQL("CREATE TABLE watchlist(symbol TEXT PRIMARY KEY, added INTEGER)")
            execSQL("INSERT INTO watchlist SELECT symbol, added FROM w_old")
            execSQL("DROP TABLE w_old")
        }
        db.close()
        val reopened = Db(app)
        assertEquals(listOf("AAPL"), reopened.watchlistEntries().map { it.symbol })
        reopened.close()
    }

    // ---- S-3: an expired core row on disk still reports its own age when the refresh fails.

    @Test fun `S-3 a stale disk core row keeps its real age when the network refresh fails`() {
        val threeDaysAgo = System.currentTimeMillis() - 3 * 86_400_000L
        Db(app).apply {
            cacheFundamentals("ZZZT", com.tj.portfolio.data.Keys.KIND_CORE,
                com.tj.portfolio.data.Fundamentals(symbol = "ZZZT",
                    values = mapOf("forwardPE" to 12.0), fetched = threeDaysAgo))
            close()
        }
        val vm = PortfolioViewModel(app).also { settle() }
        vm.loadFundamentals("ZZZT")              // offline in tests: the refresh fails
        repeat(40) { settle() }
        @Suppress("UNCHECKED_CAST")
        val dataAt = field(vm, "coreDataAt").get(vm) as Map<String, Long>
        assertEquals(threeDaysAgo, dataAt["ZZZT"])
    }

    // ---- S-9: the core row carries no per-firm ratings of its own.

    @Test fun `S-9 a fallback core answer keeps its numbers but not its rating rows`() {
        val finviz = com.tj.portfolio.data.Fundamentals(symbol = "X",
            values = mapOf("forwardPE" to 11.0),
            ratings = listOf(com.tj.portfolio.data.AnalystRating(firm = "BofA Securities",
                date = 1_758_000_000_000L)))
        val fill = FundamentalsFeed.coreFill(finviz)
        assertTrue(fill.ratings.isEmpty())
        assertEquals(11.0, fill.values["forwardPE"]!!, 1e-9)
    }

    // ---- S-10: Trending's price line names the session it describes.

    @Test fun `S-10 a closed-market Trending card does not say today about the last session`() {
        val t = com.tj.portfolio.net.ResearchScore.TrendInput(symbol = "X", mentions = 10, changePct = 9.0)
        val closed = com.tj.portfolio.net.ResearchScore.trending(t, 10, 0, "in the last session")
        val line = closed.reasons.single { it.startsWith("Price ") }
        assertFalse(line, line.contains("today"))
        assertTrue(line, line.endsWith("in the last session"))
        assertTrue(com.tj.portfolio.net.ResearchScore.trending(t, 10, 0).reasons
            .any { it.startsWith("Price up") && it.endsWith("today") })
    }

    // ---- S-11: rows Claude adds land on the page on screen, and never show "SCORE 0".

    @Test fun `S-11 added rows go to the end of the visible page and are badged as Claude's`() {
        val existing = (1..20).map { com.tj.portfolio.data.ResearchRow(symbol = "S$it", score = 50,
            reasons = listOf("r")) }
        val added = com.tj.portfolio.data.ResearchRow(symbol = "NEW", why = "Claude's pick")
        val merged = com.tj.portfolio.net.ResearchBridge.merge(existing, listOf(added), insertAt = 10)
        assertEquals("NEW", merged[10].symbol)
        assertEquals(21, merged.size)
        assertTrue(com.tj.portfolio.ui.claudeSourced(merged[10]))
        assertFalse(com.tj.portfolio.ui.claudeSourced(merged[0]))
    }

    // ---- S-12: a line with no stated price does not dilute the headline price.

    @Test fun `S-12 an insider sale's price is averaged over the priced lines only`() {
        fun line(shares: Double, price: Double) = com.tj.portfolio.data.InsiderTrade(code = "S",
            action = com.tj.portfolio.net.Form4.SELL, disposed = true, shares = shares,
            price = price, date = 1_758_000_000_000L, sharesAfter = 0.0, derivative = false)
        val f = com.tj.portfolio.data.InsiderFiling(symbol = "X", accession = "a", filedAt = 0L,
            tradeDate = 0L, person = "P", role = "CEO", planned = false, amended = false,
            sharesAfter = 0.0, url = "", trades = listOf(line(1000.0, 50.0), line(1000.0, 0.0)))
        assertEquals(2000.0, f.shares, 1e-9)
        assertEquals(50.0, f.price, 1e-9)
        assertEquals(100_000.0, f.value, 1e-6)
    }

    // ---- U-7: zero is zero, and the sign goes outside the dollar.

    @Test fun `U-7 values that round to zero print as zero and negatives read -$`() {
        val F = com.tj.portfolio.util.Fmt
        assertEquals("+0.00%", F.pctSigned(-0.0))
        assertEquals("+0.00%", F.pctSigned(-0.001))
        assertEquals("0.00%", F.pct(-0.001))
        assertEquals("+$0.00", F.usdSigned(-1e-15))
        assertEquals("-$1,234.56", F.usd(-1234.56))
        assertEquals("$0.00", F.usd(-0.001))
        assertEquals("1.00M", F.compact(999_995.0))
        assertEquals("999.99K", F.compact(999_990.0))
        assertEquals("-$18.40M", F.compactMoney(-1.84e7))
        assertEquals("-$0.42", F.usdSigned(-0.42))
        assertEquals("+0.00", F.changeSigned(-0.0001))
    }

    // ---- U-8: the advice preparation flag lives in the ViewModel.

    @Test fun `U-8 the advice preload is counted in the ViewModel until its work is done`() {
        val vm = PortfolioViewModel(app).also { settle() }
        var done = false
        var busyDuring = -1
        // Still counted while the follow-up (requestAdvice / the prompt file) is being started.
        vm.preloadNewsForAdvice { busyDuring = vm.advicePreparing.value; done = true }
        repeat(40) { if (!done) settle() }
        assertTrue("busy until the follow-up has run: $busyDuring", busyDuring > 0)
        settle()
        assertTrue(done)
        assertEquals(0, vm.advicePreparing.value)
    }

    // ---- S-Q1: the verdict band is symmetric at exact halves.

    @Test fun `S-Q1 mirror-image scores get mirror-image verdicts`() {
        val R = com.tj.portfolio.net.ResearchScore
        assertEquals(62, R.roundTowardMid(62.5)); assertEquals(38, R.roundTowardMid(37.5))
        assertEquals(63, R.roundTowardMid(62.6)); assertEquals(37, R.roundTowardMid(37.4))
        assertEquals(50, R.roundTowardMid(50.5)); assertEquals(50, R.roundTowardMid(49.5))
        for (d in listOf(12.5, 13.0, 12.4, 12.6, 20.0)) {
            val up = R.verdictFor(R.roundTowardMid(50 + d))
            val down = R.verdictFor(R.roundTowardMid(50 - d))
            val mirror = mapOf(com.tj.portfolio.data.TradeVerdict.BUY to com.tj.portfolio.data.TradeVerdict.SELL,
                com.tj.portfolio.data.TradeVerdict.HOLD to com.tj.portfolio.data.TradeVerdict.HOLD)
            assertEquals("50 +/- $d", mirror[up], down)
        }
    }
}

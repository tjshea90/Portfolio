package com.tj.portfolio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.tj.portfolio.data.Db
import com.tj.portfolio.data.Quote
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.domain.Dividends
import com.tj.portfolio.net.AdBlock
import com.tj.portfolio.net.ChartFeed
import com.tj.portfolio.net.GoogleNewsLink
import com.tj.portfolio.net.Http
import com.tj.portfolio.net.HttpResult
import com.tj.portfolio.net.MarketData
import com.tj.portfolio.net.News
import com.tj.portfolio.net.OfflinePages
import com.tj.portfolio.net.Screener
import com.tj.portfolio.net.SymbolSearch
import com.tj.portfolio.ui.PortfolioViewModel
import com.tj.portfolio.ui.Row
import com.tj.portfolio.ui.VisibleScope
import com.tj.portfolio.ui.staleDayRule
import com.tj.portfolio.ui.staleDayText
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

/** The work order of 2026-12-30, F20 to F32: prices, stories, network rules, work off the main thread. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkOrder1230NetTest {
    private lateinit var app: Application

    @Before fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.deleteDatabase(Db.DB_NAME)
        Http.clearCooldowns(); SymbolSearch.clearMemo()
    }

    @After fun tearDown() {
        Http.scriptedForTests = null
        SymbolSearch.clearMemo(); Http.clearCooldowns()
        MarketData.resetBatchState(); MarketData.resetFallbackState()
        app.deleteDatabase(Db.DB_NAME)
    }

    private fun settle(times: Int = 6) = repeat(times) {
        ShadowLooper.idleMainLooper(); Thread.sleep(60); ShadowLooper.idleMainLooper()
    }

    private val et = ZoneId.of("America/New_York")
    private fun at(d: LocalDate, h: Int) = d.atTime(h, 0).atZone(et).toInstant().toEpochMilli()

    // ---- F20

    @Test fun `a price from an earlier session is marked and a fund is not`() {
        val day = LocalDate.of(2026, 10, 22)
        val fresh = Quote("AAPL", price = 10.0, prevClose = 9.0, quoteTime = at(day, 11))
        val old = Quote("OLD", price = 10.0, prevClose = 9.0, quoteTime = at(day.minusDays(1), 15))
        val fund = old.copy(symbol = "FUND", quoteType = "MUTUALFUND")
        val stale = staleDayRule(listOf(fresh, old, fund))
        assertEquals(listOf(false, true, false), listOf(fresh, old, fund).map(stale))
        val row = Row("OLD", "Old", null, old, false, staleDay = true)
        assertTrue(staleDayText(row).startsWith("no price"))
    }

    // ---- F21

    @Test fun `a tag inside a title does not end the feed`() {
        val xml = """<rss><channel>
            <item><title>First <b>bold <i>story</i></b> here</title><link>https://a.test/1</link></item>
            <item><title>Second story</title><link>https://a.test/2</link></item></channel></rss>"""
        val items = News.parseRss("AAPL", xml, "Test")
        assertEquals(listOf("First bold story here", "Second story"), items.map { it.title })
    }

    @Test fun `search asks the other Yahoo host when the first fails`() = runBlocking {
        val asked = CopyOnWriteArrayList<String>()
        Http.scriptedForTests = { url ->
            asked.add(url)
            if ("query2" in url) HttpResult(500, "")
            else HttpResult(200, """{"quotes":[{"symbol":"AAPL","shortname":"Apple","quoteType":"EQUITY"}]}""")
        }
        assertEquals(listOf("AAPL"), SymbolSearch.query("apple").map { it.symbol })
        assertEquals(2, asked.size)
        SymbolSearch.query("apple")
        assertEquals("the answer is kept", 2, asked.size)
    }

    @Test fun `only a real Google News address is one, and hosts are read without user or port`() {
        assertTrue(GoogleNewsLink.isGoogleNews("https://news.google.com/rss/articles/CBMiabc"))
        assertFalse(GoogleNewsLink.isGoogleNews("https://evil.test/?u=news.google.com/rss/articles/CBMiabc"))
        assertFalse(OfflinePages.worthFetching("https://news.google.com:443/x"))
        assertFalse(OfflinePages.worthFetching("https://me@t.co/x"))
        assertFalse(OfflinePages.worthFetching("https://a.test/file.pdf#p2"))
        assertTrue(OfflinePages.worthFetching("https://a.test:8443/story"))
        assertTrue(OfflinePages.worthFetching("https://a.test?x=/file.pdf"))
    }

    // ---- F22

    @Test fun `a pass that brought nothing is not an update, and is not repeated at once`() {
        val asked = CopyOnWriteArrayList<String>()
        Http.scriptedForTests = { url -> asked.add(url); HttpResult(-1, "offline") }
        // A connection that is there but answers nothing: the case the header got wrong.
        val cm = app.getSystemService(android.content.Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = org.robolectric.shadows.ShadowNetworkCapabilities.newInstance()
        org.robolectric.Shadows.shadowOf(caps).addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)
        org.robolectric.Shadows.shadowOf(cm).setNetworkCapabilities(cm.activeNetwork, caps)
        val v = PortfolioViewModel(app)
        settle()
        v.setNewsVisible(true)
        settle()
        assertTrue("the first look at the Feed is an arrival: $asked", asked.any { "rss" in it || "feed" in it })
        assertEquals("nothing came back, so nothing was updated", 0L, v.feedAt.value)
        v.setNewsVisible(false)
        settle(2)
        asked.clear()
        v.setNewsVisible(true)
        settle()
        assertEquals("inside the interval nobody is asked again", emptyList<String>(), asked.toList())
    }

    // ---- F23

    @Test fun `a slow answer does not clear a pause that began after it was sent`() {
        val c = Class.forName("com.tj.portfolio.net.Http")
        val limited = c.getDeclaredMethod("noteRateLimited", String::class.java, Long::class.java).apply { isAccessible = true }
        val success = c.getDeclaredMethod("noteSuccess", String::class.java, Long::class.java).apply { isAccessible = true }
        val before = System.currentTimeMillis() - 5_000
        limited.invoke(Http, "slow.test", 60_000L)
        success.invoke(Http, "slow.test", before)
        assertTrue("the pause stands", Http.isPaused("https://slow.test/x"))
        success.invoke(Http, "slow.test", System.currentTimeMillis() + 1)
        assertFalse("a later answer ends it", Http.isPaused("https://slow.test/x"))
    }

    @Test fun `a transfer that never ends is stopped`() {
        val drip = object : java.io.InputStream() {
            override fun read() = 1
            override fun read(b: ByteArray, off: Int, len: Int): Int { Thread.sleep(5); b[off] = 65; return 1 }
        }
        val s = Http.CountingStream(drip, limitMs = 100L)
        val from = System.nanoTime()
        assertTrue(runCatching { while (s.read(ByteArray(16), 0, 16) > 0) Unit }.exceptionOrNull() is java.io.IOException)
        assertTrue((System.nanoTime() - from) / 1_000_000 < 5_000)
    }

    @Test fun `Stooq is asked for names it knows`() {
        assertEquals("brk-b", MarketData.stooqSymbol("BRK.B"))
        assertEquals("aapl", MarketData.stooqSymbol("AAPL"))
        for (s in listOf("EURUSD=X", "^GSPC", "BTC-USD")) assertNull(s, MarketData.stooqSymbol(s))
    }

    @Test fun `an ad host ends at the question mark`() {
        assertEquals("ads.test", AdBlock.hostOf("https://ads.test?u=https://x.test/"))
        assertEquals("ads.test", AdBlock.hostOf("https://ads.test#a"))
    }

    // ---- F28

    @Test fun `a long setting is read right each time and not kept in memory`() {
        val db = Db(app)
        val long = "x".repeat(5_000)
        db.set("doc", "short")
        assertTrue(db.settingIsCached("doc"))
        db.set("doc", long)
        assertFalse(db.settingIsCached("doc"))
        assertEquals(long, db.get("doc")); assertEquals(long, db.get("doc"))
        db.setAll(mapOf("doc" to long + "y"))
        assertEquals(long + "y", db.get("doc"))
        db.set("doc", "back")
        assertEquals("back", db.get("doc"))
        db.close()
    }

    // ---- F29

    @Test fun `a new sort keeps the order after a restart`() {
        val v = PortfolioViewModel(app); settle()
        v.setSort("day"); v.setSort("name"); settle()
        assertEquals("name", Db(app).use { it.get(com.tj.portfolio.data.Keys.SORT_MODE) })
    }

    // ---- F30

    /** The entitlement rule as it was: sorted and dated again for every payment. */
    private fun before(txns: List<Txn>, ex: LocalDate): Double {
        var shares = 0.0; var later = 1.0
        for (t in txns.sortedWith(compareBy({ it.date }, { if (it.type == TxnType.SPLIT) 0 else 1 }, { it.id }))) {
            val d = Dividends.etDate(t.date)
            when (t.type) {
                TxnType.BUY -> if (d < ex) shares += kotlin.math.abs(t.quantity)
                TxnType.SELL -> if (d < ex) shares = (shares - kotlin.math.abs(t.quantity)).coerceAtLeast(0.0)
                TxnType.SPLIT -> { val r = TxnType.splitRatio(t); if (r > 0.0) { if (d < ex) shares *= r else later *= r } }
            }
        }
        return shares * later
    }

    @Test fun `entitled shares are the same as before on 200 random ledgers`() {
        val rnd = java.util.Random(1230)
        val day0 = LocalDate.of(2025, 1, 2)
        repeat(200) {
            val txns = (1L..(1 + rnd.nextInt(25)).toLong()).map { id ->
                val type = listOf(TxnType.BUY, TxnType.BUY, TxnType.SELL, TxnType.SPLIT)[rnd.nextInt(4)]
                Txn(id = id, type = type, symbol = "A", quantity = 1.0 + rnd.nextInt(50), price = 10.0,
                    amount = 0.0, date = at(day0.plusDays(rnd.nextInt(300).toLong()), 10))
            }
            val ordered = Dividends.inOrder(txns)
            repeat(8) {
                val ex = day0.plusDays(rnd.nextInt(320).toLong())
                assertEquals(before(txns, ex), Dividends.sharesEntitledOf(ordered, ex), 1e-9)
            }
        }
    }

    // ---- F31

    @Test fun `the Public view alone asks for no Ally price`() {
        fun scope(publicOnly: Boolean, tab: Boolean = true, detail: String? = null) =
            VisibleScope.choose(false, false, detail, tab, !tab, false, publicOnly)
        assertEquals(VisibleScope.None, scope(true))
        assertEquals(VisibleScope.Portfolio, scope(false))
        assertEquals(VisibleScope.Detail("AAPL"), scope(true, detail = "AAPL"))
        assertEquals(VisibleScope.Watchlist, scope(true, tab = false))
    }

    @Test fun `an empty screener list is an answer and a broken one is not`() {
        assertEquals(emptyList<Any>(), Screener.parseOrNull("x", """{"finance":{"result":[{"quotes":[]}]}}"""))
        assertNull(Screener.parseOrNull("x", "{\"finance\":{\"resu"))
        assertNull(Screener.parseOrNull("x", """{"finance":{"error":"no"}}"""))
    }

    // ---- F32

    @Test fun `a page of a megabyte of open tags is cleaned quickly`() {
        val text = "<p>" + "Plain readable words for the story. ".repeat(30) + "</p>"
        for (open in listOf("<script>", "<script", "<!--", "<article>", "<p", "<title>", "<nav ")) {
            val page = "<html><body>$text" + open.repeat(1_000_000 / open.length)
            val from = System.nanoTime()
            OfflinePages.sanitize(page); OfflinePages.titleOf(page); OfflinePages.metaDescription(page)
            val ms = (System.nanoTime() - from) / 1_000_000
            assertTrue("$open took $ms ms", ms < 2_000)
        }
    }

    @Test fun `the cleaner drops the same blocks as before`() {
        val body = "The company said on Tuesday that it would build a second plant. ".repeat(12)
        val page = "<html><head><title> A &amp; B </title><STYLE type=x>p{}</style ></head><body class=a>" +
            "<nav>Menu</nav><header-x>Kept</header-x><article id=1><p>$body</p><!-- note --><script>if(a<b){'</nav>'}</SCRIPT>" +
            "<p>Second <a href=\"https://x.test/a\" class=b>link</a> here</p></article><footer>Foot</footer></body></html>"
        val out = OfflinePages.sanitize(page)!!
        assertEquals("A & B", OfflinePages.titleOf(page))
        assertEquals("<p>${body.trim()} </p><p>Second <a href=\"https://x.test/a\">link</a> here</p>", out)
    }

    @Test fun `a page takes its place from this run, and a failed write is told`() {
        val db = Db(app)
        assertTrue(db.putOfflinePage("https://a.test/1", "A", 3, "t", "<p>x</p>", run = 1L))
        fun tier() = db.readableDatabase.rawQuery("SELECT tier FROM offline_pages", null).use { it.moveToFirst(); it.getInt(0) }
        db.touchOfflinePage("https://a.test/1", 6, 2L)
        assertEquals("first touch of a run sets it", 6, tier())
        db.touchOfflinePage("https://a.test/1", 5, 2L); db.touchOfflinePage("https://a.test/1", 7, 2L)
        assertEquals("later ones only improve it", 5, tier())
        db.writableDatabase.execSQL("DROP TABLE offline_pages")
        assertFalse(db.putOfflinePage("https://a.test/2", "A", 3, "t", "<p>x</p>", run = 1L))
        db.close()
    }
}

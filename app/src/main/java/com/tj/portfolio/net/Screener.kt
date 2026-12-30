package com.tj.portfolio.net

import com.tj.portfolio.data.ScreenRow
import com.tj.portfolio.util.finiteDouble
import com.tj.portfolio.util.text
import org.json.JSONObject

/**
 * Yahoo's PREDEFINED screeners - the whole market, filtered by Yahoo, one request per list.
 *
 * WHY THIS AND NOT A PER-SYMBOL SWEEP. The Research tab needs to rank a few thousand tickers
 * it does not already track, and the app's rule since v4.5 is that nothing may hammer a
 * provider. One `screener/predefined/saved` call returns up to 100 fully-populated quote
 * objects - price, market cap, forward P/E, book value, both EPS figures, the 50/200-day
 * averages, the 52-week range and the next earnings date - for a single HTTP round trip.
 * Screening 700 symbols one at a time would be 700 requests for the same answer.
 *
 * NO KEY, NO CRUMB. Unlike `v10/finance/quoteSummary` (which needs the cookie+crumb dance in
 * [FundamentalsFeed]) and `v7/finance/quote` (which now refuses without one), this endpoint
 * answers a plain GET. Verified live against every id in [Lists] in September 2026.
 *
 * IT IS STILL YAHOO. The same 429 behaviour applies, so every call goes through [Http], which
 * carries the per-host cooldown; a list that does not answer comes back empty and the caller
 * scores with whatever else arrived rather than failing the whole tab.
 */
object Screener {

    /**
     * The predefined lists this app reads, and what each one is for.
     *
     * Yahoo owns these definitions, which is a feature: the membership of DAY_LOSERS or
     * MOST_SHORTED_STOCKS is recomputed continuously against the whole US market by someone
     * with the whole US market, and the app just has to read it.
     */
    object Lists {
        const val DAY_GAINERS = "day_gainers"
        const val DAY_LOSERS = "day_losers"
        const val MOST_ACTIVE = "most_actives"
        const val MOST_SHORTED = "most_shorted_stocks"
        const val UNDERVALUED_GROWTH = "undervalued_growth_stocks"
        const val GROWTH_TECH = "growth_technology_stocks"
        const val UNDERVALUED_LARGE = "undervalued_large_caps"
        const val SMALL_CAP_GAINERS = "small_cap_gainers"
        const val AGGRESSIVE_SMALL = "aggressive_small_caps"
    }

    /** Plain-English name for a list id, for the "found in" reason lines. */
    fun label(id: String): String = when (id) {
        Lists.DAY_GAINERS -> "day gainers"
        Lists.DAY_LOSERS -> "day losers"
        Lists.MOST_ACTIVE -> "most active"
        Lists.MOST_SHORTED -> "most shorted"
        Lists.UNDERVALUED_GROWTH -> "undervalued growth"
        Lists.GROWTH_TECH -> "growth technology"
        Lists.UNDERVALUED_LARGE -> "undervalued large caps"
        Lists.SMALL_CAP_GAINERS -> "small-cap gainers"
        Lists.AGGRESSIVE_SMALL -> "aggressive small caps"
        else -> id.replace('_', ' ')
    }

    /**
     * Yahoo caps `count` at 100 per request and ignores anything larger, so asking for more
     * silently returns 100 and the caller thinks it saw the whole list.
     */
    private const val MAX_COUNT = 100

    suspend fun fetch(listId: String, count: Int = 50): List<ScreenRow> {
        val n = count.coerceIn(1, MAX_COUNT)
        for (host in listOf("query1", "query2")) {
            val r = Http.get(
                "https://$host.finance.yahoo.com/v1/finance/screener/predefined/saved" +
                    "?scrIds=" + MarketData.enc(listId) + "&count=$n&start=0",
                timeoutMs = 20000, conditionalKey = true
            )
            // ---- A COOLING HOST IS SKIPPED, NOT A REASON TO GIVE UP (Round 66 audit, H2).
            //
            // THE BUG THIS FIXES, and `ChartFeed.series` already carries the same note: `Http`
            // arms cooldowns PER HOST, so query1 being left alone says nothing at all about
            // query2. Abandoning the whole call on the first host's cooldown meant ONE 429
            // anywhere in the app - a quote batch, a chart, a quoteSummary, they all share
            // query1 - emptied this list, and with it the tab it feeds, for the length of that
            // cooldown while a perfectly healthy query2 sat unused. The comment that used to
            // be here argued "the throttle is on us, not it", which is true and beside the
            // point: it is on us AND THAT HOST.
            //
            // Skipping still honours the throttle - nothing is sent to a cooling host - and
            // when every host is cooling the loop falls through to the same empty result it
            // used to return immediately.
            if (r.throttledLocally) continue
            if (!r.ok) continue
            // An empty list is an answer (F31); only a body that is not one asks the other host.
            parseOrNull(listId, r.body)?.let { return it }
        }
        return emptyList()
    }

    /** Split out so it can be tested against a saved response with no network. */
    internal fun parse(listId: String, body: String): List<ScreenRow> = parseOrNull(listId, body).orEmpty()

    /** Null when the body holds no list at all (cut off, an error document). */
    internal fun parseOrNull(listId: String, body: String): List<ScreenRow>? {
        val quotes = quotesOf(body) ?: return null
        val out = ArrayList<ScreenRow>(quotes.length())
        for (i in 0 until quotes.length()) {
            val q = quotes.optJSONObject(i) ?: continue
            // ETFs, funds, currencies and indices come back from some lists; the scorers read
            // company fundamentals, which none of those have.
            if (q.text("quoteType") != "EQUITY") continue
            val sym = q.text("symbol").uppercase()
            // A share class is a company like any other: BRK-B, BF-B (F16). Preferred shares (-PL),
            // warrants (-WT) and units (-UN) are quoted as EQUITY too and still stay out.
            if (sym.isBlank() || sym.contains('^')) continue
            if (sym.contains('-') && !SHARE_CLASS.matches(sym)) continue
            out.add(
                ScreenRow(
                    symbol = sym,
                    name = q.text("longName").ifBlank {
                        q.text("displayName").ifBlank { q.text("shortName") }
                    },
                    price = d(q, "regularMarketPrice"),
                    prevClose = d(q, "regularMarketPreviousClose"),
                    changePct = d(q, "regularMarketChangePercent"),
                    marketCap = d(q, "marketCap"),
                    volume = d(q, "regularMarketVolume"),
                    avgVolume3M = d(q, "averageDailyVolume3Month"),
                    forwardPe = d(q, "forwardPE"),
                    trailingPe = d(q, "trailingPE"),
                    priceToBook = d(q, "priceToBook"),
                    epsTtm = d(q, "epsTrailingTwelveMonths"),
                    epsForward = d(q, "epsForward"),
                    epsCurrentYear = d(q, "epsCurrentYear"),
                    fiftyDayAvg = d(q, "fiftyDayAverage"),
                    twoHundredDayAvg = d(q, "twoHundredDayAverage"),
                    fiftyTwoWeekHigh = d(q, "fiftyTwoWeekHigh"),
                    fiftyTwoWeekLow = d(q, "fiftyTwoWeekLow"),
                    fiftyTwoWeekChangePct = d(q, "fiftyTwoWeekChangePercent"),
                    dividendYield = d(q, "trailingAnnualDividendYield") * 100.0,
                    // Yahoo publishes these in SECONDS. Multiplying at the boundary keeps
                    // every timestamp inside the app in milliseconds, which is what every
                    // other feed and all of Fmt already assume.
                    earningsAt = (d(q, "earningsTimestampStart").takeIf { it > 0 }
                        ?: d(q, "earningsTimestamp")).let {
                        if (it > 0) (it * 1000L).toLong() else 0L
                    },
                    earningsEstimated = q.optBoolean("isEarningsDateEstimate", false),
                    exchange = q.text("fullExchangeName"),
                    lists = setOf(listId)
                )
            )
        }
        return out
    }

    private fun quotesOf(body: String): org.json.JSONArray? =
        runCatching { JSONObject(body) }.getOrNull()?.optJSONObject("finance")?.optJSONArray("result")
            ?.optJSONObject(0)?.optJSONArray("quotes")

    /** See [com.tj.portfolio.util.finiteDouble] - the shared NaN/Infinite-guarded optDouble. */
    private fun d(o: JSONObject, key: String): Double = o.finiteDouble(key)

    /**
     * Yahoo's own "trending tickers" list - what people are LOOKING UP, which is a different
     * signal from what they are posting about and worth blending with it.
     */
    suspend fun trendingSymbols(count: Int = 25): List<String> {
        for (host in listOf("query1", "query2")) {
            val r = Http.get(
                "https://$host.finance.yahoo.com/v1/finance/trending/US?count=$count",
                timeoutMs = 15000, conditionalKey = true
            )
            // Skipped, not abandoned - see the note in `fetch` above (Round 66 audit, H2).
            if (r.throttledLocally) continue
            if (!r.ok) continue
            parseTrendingOrNull(r.body)?.let { return it }
        }
        return emptyList()
    }

    internal fun parseTrending(body: String): List<String> = parseTrendingOrNull(body).orEmpty()

    private fun parseTrendingOrNull(body: String): List<String>? {
        val quotes = quotesOf(body) ?: return null
        val out = ArrayList<String>(quotes.length())
        for (i in 0 until quotes.length()) {
            val s = quotes.optJSONObject(i)?.text("symbol")?.uppercase() ?: continue
            // Indices (^GSPC) and crypto pairs (BTC-USD) ride this list too and are not
            // stocks anyone can research here.
            if (s.isBlank() || s.startsWith("^") || s.contains('-')) continue
            out.add(s)
        }
        return out
    }

    private val SHARE_CLASS = Regex("[A-Z]+-[A-OQ-Z]")
}

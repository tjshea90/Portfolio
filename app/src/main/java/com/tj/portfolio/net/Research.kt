package com.tj.portfolio.net

import com.tj.portfolio.data.Consensus2
import com.tj.portfolio.data.EtfHoldingsBrief
import com.tj.portfolio.data.EtfRow
import com.tj.portfolio.data.EtfStats
import com.tj.portfolio.data.FundHoldings
import com.tj.portfolio.data.NewsItem
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.data.ResearchSet
import com.tj.portfolio.data.ScreenRow
import com.tj.portfolio.util.Fmt
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject

/**
 * BUILDS THE RESEARCH TAB.
 *
 * One pass produces both stock sections. The shape of the pass is dictated by the app's
 * standing rule that no provider may be hammered (Round 50, T3/T4), so it is deliberately
 * WIDE AND SHALLOW rather than deep:
 *
 *   * 9 Yahoo screener calls return roughly 450 fully-populated quote objects. That is the
 *     entire candidate universe for Best and for Trending, for 9 requests.
 *   * 2 aggregator calls (Tradestie, ApeWisdom) give r/wallstreetbets mention counts.
 *   * 1 Yahoo trending call.
 *   * ~6 market-wide RSS feeds, already implemented in [News.market], give today's headlines
 *     once - the per-symbol news COUNT is then computed locally by matching those headlines
 *     against each candidate with [Relevance], which is the same matcher that fixed the FIVE
 *     bug. No per-symbol news request is made at all.
 *
 * That is ~18 requests for the whole tab, cached for [TTL_MS]. The expensive per-symbol work
 * - one Nasdaq analyst call per row - happens ONLY for the rows the user can actually see,
 * which is TJ's ten-at-a-time rule enforced on the wire and not just in the layout.
 *
 * ROUND 66 REMOVED THE "WORST" SECTION and, with it, a second per-row stage that cost up to
 * two Yahoo searches for every visible row. See the note where its scorer used to be in
 * [ResearchScore].
 */
object Research {

    /**
     * How long a built Research set stays fresh.
     *
     * 30 minutes is not arbitrary: ApeWisdom recomputes about every 30 minutes and Tradestie
     * every 15, so a shorter interval re-fetches the same numbers. Yahoo's screeners move
     * continuously, but a "best stocks" ranking that changes every two minutes would be noise
     * presented as signal.
     */
    const val TTL_MS = 30 * 60 * 1000L

    /** How deep each section's buffer goes; the screen reveals [ResearchSet.PAGE] at a time. */
    private const val BUFFER = 50

    /** Per-list depth. 50 x 9 lists is the candidate universe. */
    private const val SCREEN_DEPTH = 50

    private const val MAX_PARALLEL = 4

    /**
     * A stock too small or too thinly traded to research is not an opportunity, it is a
     * spread.
     */
    private const val MIN_MARKET_CAP = 5e7
    private const val MIN_PRICE = 1.0

    /** TJ: "include only stocks that are at least 2 dollars a share when searched." */
    private const val MIN_PRICE_DAY_TRADING = 2.0

    /**
     * A DAY TRADE HAS TO BE GETTABLE OUT OF, NOT JUST INTO (Round 73).
     *
     * Until now the only day-trading filters were [MIN_PRICE_DAY_TRADING] and
     * [MIN_MARKET_CAP], and neither says anything about whether a position can actually be
     * closed. A $2.10 stock that trades 80,000 shares a day satisfied both and could sit at
     * the top of the list; in practice its spread is a large fraction of the whole planned
     * risk, so the plan's arithmetic - a stop $0.30 below entry, a target above - is fiction
     * before the first fill.
     *
     * 1,000,000 SHARES IS NOT AN INVENTED NUMBER. It is the liquidity screen used by
     * Zarattini, Barbon & Aziz, "A Profitable Day Trading Strategy For The U.S. Equity
     * Market" (SSRN 2024) - the peer-reviewed study [DayTradingTechnicals]'s own header
     * already cites as the evidence this whole section is shaped around, and whose filters
     * (price, average volume, ATR) every profitable variant in the paper runs behind. The app
     * cited that study's findings while applying none of its screen, which is the gap this
     * closes.
     *
     * ---- WHAT IS DELIBERATELY NOT COPIED FROM IT
     *
     * The study's own price floor is $5 and its volatility floor is a 14-day ATR of $0.50.
     * Neither is used here, for two different reasons:
     *
     *  - **$5 is overruled by TJ**, explicitly and in his own words - "include only stocks
     *    that are at least 2 dollars a share." [MIN_PRICE_DAY_TRADING] stays at 2.
     *  - **$0.50 of ATR does not transfer to a $2 universe.** On a $60 stock that is a
     *    perfectly ordinary 0.8% daily range; on a $2.50 stock it is a 20% one, so applying
     *    it as an absolute would not filter for tradable volatility, it would filter for
     *    stocks in crisis. An absolute dollar floor calibrated against a >$5 universe is not
     *    a floor that means the same thing here, and pretending otherwise would be worse than
     *    leaving it out. The share-volume floor below carries no such price dependence.
     */
    private const val MIN_AVG_VOLUME_DAY_TRADING = 1e6

    /**
     * RELATIVE VOLUME BELOW ITS OWN NORMAL IS A MEASURED NEGATIVE, NOT MERELY A ZERO.
     *
     * [ResearchScore.dayTrading] already ramps relative volume from 1.0 upward, so a quiet
     * stock scored nothing for it - but it could still reach the list on attention, a squeeze
     * shape or a breakout alone. The same study measures the strategy's average outcome at
     * BELOW-average opening volume as slightly negative (about -0.02R per trade) and at
     * above-average as positive (about +0.08R), with the edge climbing steeply from there -
     * the single largest effect they report. A name trading under its own normal volume is
     * not in play by the only definition this section uses, so it is now excluded rather than
     * merely unrewarded.
     *
     * MEASURED DAY-TO-DATE, WHICH IS THE WEAKER FORM OF THIS TEST. The study measures relative
     * volume inside the OPENING RANGE specifically, against the same window on prior days.
     * `ScreenRow.volumeRatio` is the whole session so far over a 3-month average, which is the
     * same idea on a coarser ruler and is what the screener feed already supplies for free.
     * The finer version needs 14 days of 5-minute history per symbol - a materially heavier
     * fetch - and is noted in TASKS.md rather than built here.
     */
    private const val MIN_RVOL_DAY_TRADING = 1.0

    /** How many candidates the day-trading section keeps, deepest of the three sections. */
    private const val DAY_TRADING_BUFFER = 40

    // ------------------------------------------------------------------- the pass

    /**
     * @param headlines / [social] the market-wide headlines and Reddit chatter the Feed pass
     *   already holds, when they are recent (full test 2026-09-23, N-8). Null = fetch them here,
     *   as before. Seven RSS feeds and two aggregators were re-downloaded on every rebuild while
     *   the Feed had the same bodies in memory from minutes earlier - and none of those sources
     *   sends a validator, so every one was a full download.
     */
    suspend fun build(
        headlines: List<NewsItem>? = null,
        social: List<com.tj.portfolio.data.Trending>? = null
    ): ResearchSet = coroutineScope {
        val warnings = ArrayList<String>()
        val gate = Semaphore(MAX_PARALLEL)

        val lists = listOf(
            Screener.Lists.DAY_GAINERS,
            Screener.Lists.DAY_LOSERS,
            Screener.Lists.MOST_ACTIVE,
            Screener.Lists.MOST_SHORTED,
            Screener.Lists.UNDERVALUED_GROWTH,
            Screener.Lists.GROWTH_TECH,
            Screener.Lists.UNDERVALUED_LARGE,
            Screener.Lists.SMALL_CAP_GAINERS,
            Screener.Lists.AGGRESSIVE_SMALL
        )

        val screenJobs = lists.map { id ->
            async { id to gate.withPermit { runCatching { Screener.fetch(id, SCREEN_DEPTH) }.getOrDefault(emptyList()) } }
        }
        val socialJob = async { social ?: runCatching { Social.trending(60) }.getOrDefault(emptyList()) }
        val yahooTrendJob = async { runCatching { Screener.trendingSymbols(25) }.getOrDefault(emptyList()) }
        val newsJob = async { headlines ?: runCatching { News.market() }.getOrDefault(emptyList()) }

        // --- merge every screener result into one universe keyed by symbol
        val universe = LinkedHashMap<String, ScreenRow>()
        for (j in screenJobs) {
            val (id, rows) = j.await()
            if (rows.isEmpty()) warnings.add("Yahoo's ${Screener.label(id)} screen did not answer")
            for (r in rows) {
                val existing = universe[r.symbol]
                universe[r.symbol] = if (existing == null) r else existing.merge(r)
            }
        }
        val social = socialJob.await()
        val yahooTrending = yahooTrendJob.await().toSet()
        val headlines = newsJob.await()

        if (social.isEmpty()) warnings.add("No r/wallstreetbets data this pass")
        if (headlines.isEmpty()) warnings.add("Market headlines did not load this pass")
        if (universe.isEmpty()) {
            return@coroutineScope ResearchSet(
                generated = System.currentTimeMillis(),
                warnings = warnings,
                error = "None of the market screens answered. Pull down to try again - Yahoo " +
                    "rate-limits bursts, and the app backs off on its own for a few minutes."
            )
        }

        val tradable = universe.values.filter {
            it.price >= MIN_PRICE && (it.marketCap <= 0.0 || it.marketCap >= MIN_MARKET_CAP)
        }

        // ---------------------------------------------------------------- trending
        val trending = buildTrending(social, yahooTrending, headlines, universe)

        // ------------------------------------------------------------------ best
        val best = tradable
            .asSequence()
            .filter { it.epsForward != 0.0 || it.forwardPe > 0 }
            .map { it to ResearchScore.best(it) }
            .filter { it.second.score > 0 && it.second.confidence >= 50 }
            // Equal scores by ticker, or their order would change from one build to the next (F16).
            .sortedWith(compareByDescending<Pair<ScreenRow, ResearchScore.Scored>> { it.second.score }.thenBy { it.first.symbol })
            .take(BUFFER)
            .map { (row, sc) -> toRow(row, sc, headlines) }
            .toList()

        // ------------------------------------------------------------ day trading
        //
        // FROM THE SAME PASS, ZERO NEW REQUESTS. Reuses `universe` (the same nine screeners
        // above) and `trending`'s own output for the WSB/news attention signal, rather than
        // re-running the O(headlines x universe) matching `buildTrending` already paid for -
        // see [ResearchScore.dayTrading] for what this section is (and, at length, is not).
        val dayTrading = buildDayTrading(universe, trending)

        ResearchSet(
            trending = trending,
            best = best,
            dayTrading = dayTrading,
            generated = System.currentTimeMillis(),
            sources = SOURCES,
            warnings = warnings
        )
    }

    // ==================================================================== ETFs

    /**
     * HOW LONG A BUILT ETF LIST STAYS FRESH.
     *
     * Six hours, against thirty minutes for the stock lists, and the gap is the point. TJ:
     * *"It should periodically update the best etfs list, but keep the current list in cache
     * until each update so it doesn't load on every refresh."*
     *
     * Six because of what the ranking is made of. The heaviest inputs are five- and
     * three-year annualised returns and an expense ratio; none of those can move between
     * breakfast and lunch, and a fund ranking that reshuffled every half hour would be
     * presenting noise as news. Two refreshes in a trading day is more than enough to pick up
     * a real change, and a pull-to-refresh still forces one at any time.
     */
    const val ETF_TTL_MS = 6 * 60 * 60 * 1000L

    /** How deep the ETF buffer goes; the screen still reveals [ResearchSet.PAGE] at a time. */
    private const val ETF_BUFFER = 40

    /**
     * Funds below these are not opportunities, they are spreads - the same argument
     * [MIN_MARKET_CAP] makes for stocks, at fund scale. Below $25m a fund is excluded outright
     * as too thin to screen at all - some issuers already close funds this small, though the
     * real closure risk climbs gradually well past it; see [EtfScore]'s $50m scoring floor and
     * $100m on-screen warning, which are deliberately higher and separate from this admission
     * cutoff. $50k of daily turnover is where the bid-ask stops being a rounding error.
     */
    private const val MIN_FUND_ASSETS = 2.5e7
    private const val MIN_FUND_DOLLAR_VOLUME = 5e4

    /** Below this share of the six factors, a row is being ranked on absent data. */
    private const val MIN_ETF_CONFIDENCE = 60

    /** How many funds, best screen-stage score first, get five years of history read. */
    private const val HISTORY_TOP = 100

    /** Hard ceiling on the history request: eight spark batches of twenty. */
    private const val HISTORY_MAX = 160

    /**
     * Below this share of candidates with a usable price history, the history-based ranking
     * is not used at all - see [buildEtfs], step 5.
     */
    private const val MIN_HISTORY_COVERAGE = 0.70

    /**
     * How many of the top-ranked funds get their holdings read and scored. The Ask Claude
     * refresh reads the same number, so one pass warms the cache for the other.
     */
    const val ETF_HOLDINGS_TOP = 25

    /** A symbol worth quoting for the "strength of holdings" check. */
    private val TICKER = Regex("^[A-Z0-9][A-Z0-9.\\-]{0,11}$")

    /**
     * BUILD THE BEST-ETFS LIST - "the best ETFs to buy today and hold, best at the top"
     * (rebuilt 2026-12-05; the measurements and the reasoning are in
     * `audits/2026-12-05/DESIGN.md`).
     *
     *  1. **Screens**: `top_etfs_us` x 6 pages, `bond_etfs` x 4 (it is 394 funds now - three
     *     pages silently dropped 94 of them), `commodity_etfs` x 1. Sequential.
     *  2. **The funds the screens leave out** - [EtfCore] (VTI, BND, IWM, VXUS, TLT, SCHD's
     *     neighbours...) plus [extras] (the ETFs Tj holds, the funds Claude named), in one
     *     batched quote of up to 50.
     *  3. **Admission** as before (a price, $25m of assets, $50k a day, not leveraged or
     *     inverse) and the screen-stage score [EtfScore.best]. Tj's own funds skip the size
     *     floors - he holds them, so he is owed their score whatever their size.
     *  4. **Candidates**: the top [HISTORY_TOP] by that score, plus every widely held and
     *     extra fund that was admitted.
     *  5. **Five years of weekly prices** for every candidate ([EtfHistory], 20 per request)
     *     and the T-bill rate, turned into each fund's one-year-hold record, momentum,
     *     volatility and drawdowns. If fewer than 70% of candidates come back, the whole list
     *     falls back to the screen-stage score - one scale for every row, never two mixed -
     *     and a warning says so.
     *  6. **The ranking score** [EtfScore.deep], then one fund per exposure ([EtfExposure]).
     *  7. **Holdings** for the top [ETF_HOLDINGS_TOP] and Tj's own funds (cached 12 h by the
     *     caller's [holdingsOf]), plus one batched quote of their top holdings for analyst
     *     views and trend - then the final score and order.
     *  8. The top 40 are [ResearchSet.etfs]; Tj's funds outside them are
     *     [ResearchSet.etfOthers].
     *
     * Roughly 11 screen + 1-2 quote + 5-8 history + up to 25 holdings (usually cached) + 2-5
     * quote requests, on the six-hour TTL, only while the tab is open or Ask Claude asks.
     */
    suspend fun buildEtfs(
        extras: Set<String> = emptySet(),
        holdingsOf: (suspend (List<String>) -> Map<String, FundHoldings>)? = null,
        progress: ((String) -> Unit)? = null
    ): ResearchSet = coroutineScope {
        val warnings = ArrayList<String>()
        val extraSet = extras.map { it.uppercase().trim() }.filter { it.isNotBlank() }.toHashSet()
        val plan = listOf(
            EtfScreener.Lists.TOP_ETFS to 6,
            EtfScreener.Lists.BOND to 4,
            EtfScreener.Lists.COMMODITY to 1
        )
        // ---- 1. THE SCREENS, ONE LIST AT A TIME. `fetchAll` is already sequential within a
        // list, and three fund screens firing their first pages simultaneously at one host is
        // the burst shape that earns a 429. This pass has a six-hour TTL - it does not need to
        // be quick, it needs to land.
        progress?.invoke("Reading Yahoo's fund screens…")
        val universe = LinkedHashMap<String, EtfRow>()
        for ((id, pages) in plan) {
            val got = runCatching { EtfScreener.fetchAll(id, pages) }
                .getOrDefault(EtfScreener.Fetched(emptyList(), complete = false, 0, pages))
            val rows = got.rows
            if (rows.isEmpty()) {
                warnings.add("${EtfScreener.label(id)} did not answer")
                continue
            }
            // A LIST THAT ANSWERED PARTLY IS NOT A LIST THAT ANSWERED (Round 66 audit, ETF-2):
            // "the best funds" and "the best of the third of the funds we managed to read" are
            // different sentences, and Tj is entitled to know which one he is looking at.
            if (!got.complete) {
                warnings.add(
                    "${EtfScreener.label(id)} answered only ${got.pagesRead} of " +
                        "${got.pagesAsked} pages - Yahoo was rate-limiting. This ranking is " +
                        "over ${rows.size} of its funds; pull down in a few minutes for the rest."
                )
            }
            for (r in rows) {
                val existing = universe[r.symbol]
                universe[r.symbol] = if (existing == null) r else existing.merge(r)
            }
        }

        // ---- 2. THE FUNDS THE SCREENS LEAVE OUT, AND TJ'S OWN.
        val missing = (EtfCore.SYMBOLS + extraSet).distinct().filter { it !in universe }
        if (missing.isNotEmpty()) {
            progress?.invoke("Adding the widely held funds Yahoo's screens leave out…")
            val quoted = runCatching { EtfQuotes.raw(missing) }.getOrDefault(emptyMap())
            val rows = quoted.mapNotNull { (sym, o) ->
                EtfScreener.rowOf(o, if (sym in extraSet) EtfCore.EXTRA_LIST else EtfCore.LIST)
            }
            // Those with no quote at all, by name (F15). One that was quoted and is no ETF is no loss.
            val unquoted = missing.filter { it.uppercase() !in quoted }
            if (rows.isNotEmpty() && unquoted.isNotEmpty()) warnings.add(
                "Not ranked this time: " + unquoted.take(12).joinToString(", ") +
                    (if (unquoted.size > 12) " and ${unquoted.size - 12} more" else "") + "."
            )
            if (rows.isEmpty()) warnings.add(
                "The widely held funds Yahoo's screens leave out (VTI, BND, IWM, VXUS...) " +
                    "could not be quoted this time, so they are missing from this ranking."
            )
            for (r in rows) universe[r.symbol] = universe[r.symbol]?.merge(r) ?: r
        }

        if (universe.isEmpty()) {
            return@coroutineScope ResearchSet(
                etfGenerated = 0L,
                etfWarnings = warnings,
                error = "Yahoo's fund screens did not answer. Pull down to try again - the " +
                    "app backs off on its own for a few minutes after a burst."
            )
        }

        // ---- 3. ADMISSION AND THE SCREEN-STAGE SCORE.
        val base = universe.values.asSequence()
            .filter { admissible(it, it.symbol in extraSet) }
            .map { it to EtfScore.best(it) }
            .filter { (r, sc) ->
                sc.confidence >= MIN_ETF_CONFIDENCE || r.symbol in extraSet || EtfCore.contains(r.symbol)
            }
            // THE TIE-BREAK MATTERS (Round 66 audit, ETF-4) - see [ETF_ORDER].
            .sortedWith(ETF_ORDER)
            .toList()
        if (base.isEmpty()) {
            warnings.add("No fund carried enough published data to rank")
            return@coroutineScope ResearchSet(etfGenerated = System.currentTimeMillis(), etfWarnings = warnings)
        }

        // ---- 4. CANDIDATES: the top of the screen stage, then Tj's funds, then the core list.
        val candidates = LinkedHashMap<String, EtfRow>()
        for ((r, _) in base) {
            if (candidates.size >= HISTORY_TOP) break
            candidates[r.symbol] = r
        }
        for ((r, _) in base) if (r.symbol in extraSet && candidates.size < HISTORY_MAX) candidates.putIfAbsent(r.symbol, r)
        for ((r, _) in base) if (EtfCore.contains(r.symbol) && candidates.size < HISTORY_MAX) candidates.putIfAbsent(r.symbol, r)

        // ---- 5. FIVE YEARS OF WEEKLY PRICES, AND THE T-BILL RATE.
        progress?.invoke("Reading five years of prices for ${candidates.size} funds…")
        val hist = runCatching {
            EtfHistory.fetch(candidates.keys.toList()) { done, total ->
                progress?.invoke("Reading five years of prices… batch $done of $total")
            }
        }.getOrDefault(emptyMap())
        val cash = EtfHistory.Cash.of(hist[EtfHistory.CASH_SYMBOL])
        val stats = HashMap<String, EtfStats>()
        for ((sym, r) in candidates) {
            val w = hist[sym] ?: continue
            runCatching { EtfHistory.stats(w, r.yieldPct, cash) }.getOrNull()?.let { stats[sym] = it }
        }
        val coverage = stats.size.toDouble() / candidates.size.coerceAtLeast(1)
        if (coverage < MIN_HISTORY_COVERAGE) {
            // ONE SCALE FOR EVERY ROW. Ranking the funds that have a record on one score and
            // the rest on another would put two different numbers in the same SCORE circle.
            warnings.add(
                "Five-year prices loaded for only ${stats.size} of ${candidates.size} funds, so " +
                    "this ranking uses the screens' published figures alone - no one-year-hold " +
                    "record, momentum or risk measures. Pull down in a few minutes for the full ranking."
            )
            return@coroutineScope screenOnly(base, extraSet, warnings)
        }
        if (!cash.measured) warnings.add(
            "The T-bill rate did not load, so \"beat cash\" assumes a flat " +
                "${EtfHistory.FALLBACK_CASH_PCT.toInt()}% a year this time."
        )

        // ---- 6. THE RANKING SCORE, THEN ONE FUND PER EXPOSURE.
        val deepScored = candidates.values.map { r -> r to EtfScore.deep(r, stats[r.symbol], null) }
        val ranked = EtfExposure.dedupeRows(deepScored.sortedWith(DEEP_ORDER), name = { it.first.name })

        // ---- 7. HOLDINGS, for the top of the list and Tj's own funds.
        val enrich = (ranked.take(ETF_HOLDINGS_TOP).map { it.first.first.symbol } +
            extraSet.filter { it in candidates }).distinct()
        var briefs: Map<String, EtfHoldingsBrief> = emptyMap()
        var trailing: Map<String, FundHoldings> = emptyMap()
        var holdingsScored = false
        if (holdingsOf != null && enrich.isNotEmpty()) {
            progress?.invoke("Reading what the top funds hold…")
            val got = runCatching { holdingsOf(enrich) }.getOrDefault(emptyMap())
            // MORNINGSTAR'S TRAILING RETURNS ride on the same request (2026-12-05b) - kept for
            // every fund that answered with them, holdings or not.
            trailing = got.filterValues { it.hasTrailingReturns }
            val funds = got.filterValues { it.isFund && !it.isEmpty }
            // Only equity funds' holdings are stocks worth quoting; a bond fund's are CUSIPs.
            val stockSyms = funds.values.filter { it.bondPct < 0.6 }
                .flatMap { f -> f.holdings.sortedByDescending { it.weight }.take(10).map { it.symbol.uppercase() } }
                .filter { TICKER.matches(it) }
                .distinct()
            val quotes = if (stockSyms.isEmpty()) emptyMap() else {
                progress?.invoke("Checking analyst views on ${stockSyms.size} top holdings…")
                runCatching { EtfQuotes.raw(stockSyms) }.getOrDefault(emptyMap())
            }
            briefs = funds.mapValues { (_, f) -> EtfScore.brief(f, quotes) }
            // HOLDINGS ARE SCORED ONLY WHEN MOST OF THE TOP CAME BACK. Eight points for the
            // funds that answered and none for those that did not would reorder the top of
            // the list by which quoteSummary calls happened to succeed. Below half, the
            // holdings are still SHOWN, and score for nobody.
            val topChecked = ranked.take(ETF_HOLDINGS_TOP).count { it.first.first.symbol in briefs }
            holdingsScored = topChecked * 2 >= minOf(ETF_HOLDINGS_TOP, ranked.size)
            if (!holdingsScored) warnings.add(
                "Holdings loaded for only $topChecked of the top ${minOf(ETF_HOLDINGS_TOP, ranked.size)} " +
                    "funds, so holdings are shown but not scored this time."
            )
        }

        // ---- 8. THE FINAL SCORE AND ORDER.
        // THE PUBLISHED TRAILING RETURNS REPLACE THE ESTIMATE where they came back
        // (2026-12-05b): the top of the list and Tj's own funds are scored and shown on
        // Morningstar's figures, the rest on their own price record - the same quantity
        // measured two ways, a fraction of a point apart (audits/2026-12-05b/ANNUALIZED.md).
        val final = ranked.map { (item, lost) ->
            val r0 = item.first
            val r = withTrailing(r0, trailing[r0.symbol])
            val b = briefs[r.symbol]
            val scoreHoldings = b != null && holdingsScored
            val d = if (scoreHoldings || r !== r0) {
                EtfScore.deep(r, stats[r.symbol], if (scoreHoldings) b else null)
            } else item.second
            Ranked(r, d, b, lost.map { it.first })
        }.sortedWith(RANKED_ORDER)

        val top = final.take(ETF_BUFFER)
        val etfs = top.map { toDeepRow(it, stats) }
        val inTop = top.mapTo(HashSet()) { it.row.symbol }
        // Tj's funds outside the forty - including one that lost its exposure group, which is
        // still a fund he owns and still worth a score.
        val bySymbol = deepScored.associateBy { it.first.symbol }
        val others = extraSet.asSequence().filter { it !in inTop }.mapNotNull { sym ->
            final.firstOrNull { it.row.symbol == sym } ?: bySymbol[sym]?.let { (r0, d) ->
                val r = withTrailing(r0, trailing[sym])
                val b = briefs[sym]
                val scoreHoldings = b != null && holdingsScored
                Ranked(
                    r,
                    if (scoreHoldings || r !== r0) EtfScore.deep(r, stats[sym], if (scoreHoldings) b else null) else d,
                    b, emptyList()
                )
            }
        }.sortedWith(RANKED_ORDER).map { toDeepRow(it, stats) }.toList()

        ResearchSet(
            etfs = etfs,
            etfOthers = others,
            etfGenerated = System.currentTimeMillis(),
            etfMethod = ResearchSet.ETF_METHOD,
            etfWarnings = warnings
        )
    }

    /**
     * SCORE A FEW NAMED FUNDS NOW (2026-12-05) - the funds a Claude review named that the
     * app's ranking does not hold. The same arithmetic as [buildEtfs] - quote, five years of
     * prices with the T-bill rate, holdings and their top holdings' analyst views, the ranking
     * score - for a handful of symbols, without rebuilding the list. Leveraged, inverse and
     * non-ETF symbols come back as nothing.
     */
    suspend fun scoreEtfs(
        symbols: List<String>,
        holdingsOf: (suspend (List<String>) -> Map<String, FundHoldings>)? = null
    ): List<ResearchRow> {
        val want = symbols.map { it.uppercase().trim() }.filter { it.isNotBlank() }.distinct().take(40)
        if (want.isEmpty()) return emptyList()
        val rows = EtfQuotes.funds(want) { EtfCore.EXTRA_LIST }
            .filter { admissible(it, isExtra = true) }
        if (rows.isEmpty()) return emptyList()
        val hist = runCatching { EtfHistory.fetch(rows.map { it.symbol }) }.getOrDefault(emptyMap())
        val cash = EtfHistory.Cash.of(hist[EtfHistory.CASH_SYMBOL])
        val stats = HashMap<String, EtfStats>()
        for (r in rows) {
            val w = hist[r.symbol] ?: continue
            runCatching { EtfHistory.stats(w, r.yieldPct, cash) }.getOrNull()?.let { stats[r.symbol] = it }
        }
        var briefs: Map<String, EtfHoldingsBrief> = emptyMap()
        var trailing: Map<String, FundHoldings> = emptyMap()
        if (holdingsOf != null) {
            val got = runCatching { holdingsOf(rows.map { it.symbol }) }.getOrDefault(emptyMap())
            trailing = got.filterValues { it.hasTrailingReturns }
            val funds = got.filterValues { it.isFund && !it.isEmpty }
            val stockSyms = funds.values.filter { it.bondPct < 0.6 }
                .flatMap { f -> f.holdings.sortedByDescending { it.weight }.take(10).map { it.symbol.uppercase() } }
                .filter { TICKER.matches(it) }.distinct()
            val quotes = if (stockSyms.isEmpty()) emptyMap()
            else runCatching { EtfQuotes.raw(stockSyms) }.getOrDefault(emptyMap())
            briefs = funds.mapValues { (_, f) -> EtfScore.brief(f, quotes) }
        }
        return rows.map { r0 ->
            val r = withTrailing(r0, trailing[r0.symbol])
            val b = briefs[r.symbol]
            Ranked(r, EtfScore.deep(r, stats[r.symbol], b), b, emptyList())
        }.sortedWith(RANKED_ORDER).map { toDeepRow(it, stats) }
    }

    /**
     * [r] carrying Morningstar's trailing 3y/5y returns from [h], when it published any - the
     * row [EtfScore.deep] then reads as published figures, falling back to the price record
     * only for a horizon Morningstar left out. The same object when there is nothing to add,
     * so a caller can tell whether the score needs recomputing.
     */
    internal fun withTrailing(r: EtfRow, h: FundHoldings?): EtfRow {
        if (h == null || !h.hasTrailingReturns) return r
        return r.copy(
            threeYearAnnualPct = h.return3yPct ?: 0.0,
            fiveYearAnnualPct = h.return5yPct ?: 0.0,
            returnsAsOf = h.returnsAsOf
        )
    }

    /** One ranked fund on its way to a row: the score, its holdings (if read) and the funds it beat. */
    private data class Ranked(
        val row: EtfRow,
        val deep: EtfScore.Deep,
        val brief: EtfHoldingsBrief?,
        val lost: List<EtfRow>
    )

    private fun admissible(r: EtfRow, isExtra: Boolean): Boolean {
        if (r.price <= 0.0) return false
        // EXCLUDED, NOT PENALISED. A 3x fund's five-year annualised return is arithmetically
        // enormous and says nothing about whether holding it was wise.
        if (EtfScore.isLeveragedOrInverse(r.name, r.symbol)) return false
        if (isExtra) return true
        return (r.netAssets <= 0.0 || r.netAssets >= MIN_FUND_ASSETS) &&
            (r.dollarVolume <= 0.0 || r.dollarVolume >= MIN_FUND_DOLLAR_VOLUME)
    }

    /**
     * THE FALLBACK: the screen-stage score alone, exactly as the list was built before the
     * history existed. Used only when too little history came back to rank on it honestly.
     */
    private fun screenOnly(
        base: List<Pair<EtfRow, ResearchScore.Scored>>,
        extraSet: Set<String>,
        warnings: List<String>
    ): ResearchSet {
        val ranked = EtfExposure.dedupeRows(
            base.filter { it.second.confidence >= MIN_ETF_CONFIDENCE }, name = { it.first.name }
        ).take(ETF_BUFFER).map { (pair, lost) -> toEtfRow(pair.first, pair.second, lost.map { it.first }) }
        val inTop = ranked.mapTo(HashSet()) { it.symbol }
        val others = base.filter { it.first.symbol in extraSet && it.first.symbol !in inTop }
            .map { toEtfRow(it.first, it.second, emptyList()) }
        return ResearchSet(
            etfs = ranked,
            etfOthers = others,
            etfGenerated = System.currentTimeMillis(),
            etfMethod = ResearchSet.ETF_METHOD,
            etfWarnings = if (ranked.isEmpty()) warnings + "No fund carried enough published data to rank" else warnings
        )
    }

    const val ETF_SOURCES =
        "Yahoo Finance's US ETF, bond-ETF and commodity-ETF screens (about 950 funds), plus " +
            "about ninety widely held funds those screens leave out (VTI, BND, IWM, VXUS...) " +
            "and any ETF you hold. Each fund's last five years of weekly prices, read from " +
            "Yahoo, give its one-year-hold record - of every week you could have bought it, " +
            "how often a year's hold made money and beat T-bills (the 13-week T-bill rate is " +
            "\"cash\") - plus momentum, volatility and its worst fall. Spark prices carry no " +
            "dividends, so those figures add the fund's current yield: right on average, " +
            "wrong in years its payout changed. Three- and five-year returns are TRAILING " +
            "and per year, dividends included - Morningstar's published figures for the top " +
            "25 and your own funds, otherwise estimated from the same prices plus the current " +
            "yield (marked ≈). For the top 25, what the fund holds (Yahoo's top ten, sectors " +
            "and credit ratings) and what analysts think of those holdings. Scores are " +
            "computed on the device: long-run return 20, one-year-hold consistency 20, " +
            "momentum 18, risk-adjusted return 8, cost 14, fund quality 12, holdings 8. " +
            "Leveraged and inverse funds are excluded, and where several funds track the same " +
            "thing only the best-scoring one takes a place - the rest are named on its card. " +
            "Past returns do not promise future ones; this ranks evidence, it does not predict."

    /**
     * The order of the ranked list: score, then cost, then size, then ticker - the same
     * tie-break [ETF_ORDER] explains, on the ranking score.
     */
    private val DEEP_ORDER: Comparator<Pair<EtfRow, EtfScore.Deep>> =
        compareByDescending<Pair<EtfRow, EtfScore.Deep>> { it.second.score }
            .thenBy { if (it.first.expenseRatio >= 0.0) it.first.expenseRatio else Double.MAX_VALUE }
            .thenByDescending { it.first.netAssets }
            .thenBy { it.first.symbol }

    private val RANKED_ORDER: Comparator<Ranked> =
        compareByDescending<Ranked> { it.deep.score }
            .thenBy { if (it.row.expenseRatio >= 0.0) it.row.expenseRatio else Double.MAX_VALUE }
            .thenByDescending { it.row.netAssets }
            .thenBy { it.row.symbol }

    /** A fund that lost its place to a same-exposure winner, as its card names it. */
    private fun alternativeOf(e: EtfRow, stats: Map<String, EtfStats>): com.tj.portfolio.data.EtfAlternative =
        com.tj.portfolio.data.EtfAlternative(
            e.symbol, e.name, e.expenseRatio,
            e.fiveYearAnnualPct.takeIf { it != 0.0 } ?: stats[e.symbol]?.cagr5Pct ?: 0.0
        )

    private fun toDeepRow(k: Ranked, stats: Map<String, EtfStats>): ResearchRow {
        val r = k.row
        val d = k.deep
        return ResearchRow(
            symbol = r.symbol,
            name = r.name,
            price = r.price,
            changePct = r.changePct,
            score = d.score,
            // NAMED, NOT SILENTLY DROPPED, and FIRST (Round 66 audit, E3) - see [toEtfRow].
            reasons = if (k.lost.isEmpty()) d.reasons
            else listOf(
                "Same exposure as " + k.lost.joinToString(", ") { it.symbol } +
                    " - this one scored highest of them"
            ) + d.reasons,
            etf = com.tj.portfolio.data.EtfFacts(
                expenseRatio = r.expenseRatio,
                netAssets = r.netAssets,
                yieldPct = r.yieldPct,
                ytdReturnPct = r.ytdReturnPct,
                oneYearPct = r.oneYearPct,
                threeYearAnnualPct = d.threeYearPct,
                fiveYearAnnualPct = d.fiveYearPct,
                dollarVolume = r.dollarVolume,
                inceptionMs = r.inceptionMs,
                threeMonthPct = r.threeMonthPct,
                peRatio = r.peRatio,
                spreadPct = r.spreadPct,
                stats = stats[r.symbol],
                pillars = d.pillars,
                holdings = k.brief,
                read = d.read,
                returnsEstimated = d.returnsEstimated,
                returnsAsOf = if (r.threeYearAnnualPct != 0.0 || r.fiveYearAnnualPct != 0.0) r.returnsAsOf else ""
            ),
            alternatives = k.lost.map { alternativeOf(it, stats) }
        )
    }

    private fun toEtfRow(
        r: EtfRow,
        sc: ResearchScore.Scored,
        lost: List<EtfRow> = emptyList()
    ): ResearchRow = ResearchRow(
        symbol = r.symbol,
        name = r.name,
        price = r.price,
        changePct = r.changePct,
        score = sc.score,
        // NAMED, NOT SILENTLY DROPPED. A fund removed from the page because something else
        // holds the same thing is still a fund TJ might prefer - a different issuer, a
        // different broker's commission-free list - so the row it lost to says so.
        //
        // FIRST, NOT LAST (Round 66 audit, E3). The card renders the first few reasons, and
        // appended this line never rendered - on VOO, the exact case it was written for.
        reasons = if (lost.isEmpty()) sc.reasons
        else listOf(
            "Same exposure as " + lost.joinToString(", ") { it.symbol } +
                " - this one scored highest of them"
        ) + sc.reasons,
        etf = com.tj.portfolio.data.EtfFacts(
            expenseRatio = r.expenseRatio,
            netAssets = r.netAssets,
            yieldPct = r.yieldPct,
            ytdReturnPct = r.ytdReturnPct,
            oneYearPct = r.oneYearPct,
            threeYearAnnualPct = r.threeYearAnnualPct,
            fiveYearAnnualPct = r.fiveYearAnnualPct,
            dollarVolume = r.dollarVolume,
            inceptionMs = r.inceptionMs,
            threeMonthPct = r.threeMonthPct,
            peRatio = r.peRatio,
            spreadPct = r.spreadPct
        ),
        alternatives = lost.map { alternativeOf(it, emptyMap()) }
    )

    /**
     * NASDAQ IS NAMED (Round 66 audit, RES-2). This note listed four feeds and left out the
     * one that supplies an outside party's OPINION rather than a measurement - the analyst
     * consensus and the price target that a Best card prints ("Strong Buy consensus - 16 buy /
     * 9 hold / 4 sell") and that thirty per cent of an enriched Best score is blended from.
     * The closing sentence then said the score was computed from the numbers just listed,
     * which for an enriched row was not true. A note headed "where these numbers come from"
     * has one job.
     */
    const val SOURCES =
        "Yahoo Finance predefined screeners and trending tickers; r/wallstreetbets mention " +
            "counts via Tradestie and ApeWisdom; headline counts from the app's own market " +
            "news feeds; analyst consensus and price targets from Nasdaq's public API, for " +
            "the rows on screen only. Scores are computed on the device from those numbers, " +
            "with the analyst view blended in at 30% where there is one."

    // ----------------------------------------------------------------- trending

    /**
     * The order of the ETF list: score, then cost, then size, then ticker.
     *
     * Named and internal so the tie-break can be tested without a network.
     *
     * THE TIE-BREAK MATTERS BECAUSE THE LOSER IS DELETED (Round 66 audit, ETF-4). A stable
     * sort on score alone kept Yahoo's page order for equal scores, and since the exposure
     * de-duplication REMOVES the fund that loses a tie, Yahoo's page order was quietly
     * deciding which S&P 500 tracker Tj gets shown. Ties are the normal case: every term that
     * could separate two trackers of one index saturates for funds this size. So: cheaper
     * first (the one difference that is certain and compounds), then larger, then the ticker
     * - arbitrary but STABLE. An unknown fee sorts last among equals: it cannot claim to be
     * cheap. [DEEP_ORDER] applies the same rule to the ranking score.
     */
    internal val ETF_ORDER: Comparator<Pair<EtfRow, ResearchScore.Scored>> =
        compareByDescending<Pair<EtfRow, ResearchScore.Scored>> { it.second.score }
            .thenBy {
                if (it.first.expenseRatio >= 0.0) it.first.expenseRatio else Double.MAX_VALUE
            }
            .thenByDescending { it.first.netAssets }
            .thenBy { it.first.symbol }

    private fun buildTrending(
        social: List<com.tj.portfolio.data.Trending>,
        yahooTrending: Set<String>,
        headlines: List<NewsItem>,
        universe: Map<String, ScreenRow>
    ): List<ResearchRow> {
        // The candidate set is the union of the three sources, so a stock all over the news
        // with no Reddit chatter still appears - and vice versa. That union IS the "blend".
        val names = HashMap<String, String>()
        social.forEach { names[it.symbol] = universe[it.symbol]?.name.orEmpty() }
        yahooTrending.forEach { names.putIfAbsent(it, universe[it]?.name.orEmpty()) }

        // Anything the market-wide headlines are actually about, whether or not it is on a
        // social list, using the universe as the name book.
        //
        // THE HOTTEST LOOP IN THE APP, AND IT IS QUADRATIC BY NATURE (Round 57).
        //
        // `headlines` is the market-wide pull - 300-500 items across seven feeds - and
        // `universe` is up to nine screeners x SCREEN_DEPTH, about 450 distinct symbols. That
        // is 150,000-225,000 relevance tests per research build, and there is no way around
        // the shape: the question genuinely is "which of these symbols is each headline
        // about?".
        //
        // What CAN go is the work repeated inside it. Before this, every one of those calls
        // recompiled a word-splitting regex, re-derived the company's identifying words, and
        // rebuilt a squashed copy of the whole headline. Now the per-symbol half is computed
        // once per symbol and the per-headline half once per headline, leaving only the
        // comparisons. Same answers, ~200,000 regex compilations and ~200,000 string rebuilds
        // removed.
        val subjects = universe.map { (sym, row) -> sym to Relevance.Subject.of(sym, row.name) }
        val newsHits = HashMap<String, MutableList<NewsItem>>()
        for (h in headlines) {
            val squashed = Relevance.squashed(h.title, h.summary)
            for ((sym, subject) in subjects) {
                if (Relevance.matches(subject, h.title, h.summary, squashed)) {
                    newsHits.getOrPut(sym) { ArrayList() }.add(h)
                }
            }
        }
        newsHits.keys.forEach { names.putIfAbsent(it, universe[it]?.name.orEmpty()) }

        val socialBy = social.associateBy { it.symbol }
        val sessionWord = sessionWordNow()   // S-10 - once per pass, like buildDayTrading's
        val maxMentions = social.maxOfOrNull { it.activity } ?: 0
        val maxNews = newsHits.values.maxOfOrNull { it.size } ?: 0

        val rows = names.keys.mapNotNull { sym ->
            val t = socialBy[sym]
            val news = newsHits[sym].orEmpty()
            val q = universe[sym]
            // A ticker nothing else knows about and that carries no news is noise - most
            // often a Reddit post about a private company or a typo'd ticker.
            if (t == null && news.isEmpty() && sym !in yahooTrending) return@mapNotNull null
            val input = ResearchScore.TrendInput(
                symbol = sym,
                mentions = t?.mentions ?: 0,
                comments = t?.comments ?: 0,
                mentions24hAgo = t?.mentions24hAgo ?: 0,
                rankDelta = t?.rankDelta ?: 0,
                sentiment = t?.sentiment.orEmpty(),
                sentimentScore = t?.sentimentScore ?: 0.0,
                newsCount = news.size,
                onYahooTrending = sym in yahooTrending,
                changePct = q?.changePct ?: 0.0
            )
            val sc = ResearchScore.trending(input, maxMentions, maxNews, sessionWord)
            val top = news.maxByOrNull { it.published }
            ResearchRow(
                symbol = sym,
                name = q?.name.orEmpty(),
                price = q?.price ?: 0.0,
                changePct = q?.changePct ?: 0.0,
                score = sc.score,
                reasons = sc.reasons,
                mentions = input.mentions,
                comments = if (input.mentions > 0) 0 else input.comments,
                mentionDelta = t?.mentionDelta ?: 0,
                rankDelta = input.rankDelta,
                sentiment = input.sentiment,
                newsCount = news.size,
                headline = top?.title.orEmpty(),
                headlineUrl = top?.url.orEmpty(),
                headlineSource = top?.source.orEmpty(),
                onYahooTrending = input.onYahooTrending,
                catalyst = catalystFor(q)
            )
        }
        return rows.sortedWith(compareByDescending<ResearchRow> { it.score }.thenBy { it.symbol }).take(BUFFER)
    }

    // --------------------------------------------------------------------- rows

    private fun toRow(
        r: ScreenRow,
        sc: ResearchScore.Scored,
        headlines: List<NewsItem>
    ): ResearchRow {
        // One subject for the whole scan rather than one per headline - same reasoning as the
        // loop in `build`, at a smaller scale (up to 100 rows x the headline list).
        val subject = Relevance.Subject.of(r.symbol, r.name)
        val top = headlines.firstOrNull { Relevance.matches(subject, it.title, it.summary) }
        return ResearchRow(
            symbol = r.symbol,
            name = r.name,
            price = r.price,
            changePct = r.changePct,
            score = sc.score,
            reasons = sc.reasons,
            headline = top?.title.orEmpty(),
            headlineUrl = top?.url.orEmpty(),
            headlineSource = top?.source.orEmpty(),
            catalyst = catalystFor(r)
        )
    }

    /**
     * CAN THIS BE DAY TRADED AT ALL - asked before anything is scored (Round 73).
     *
     * See [MIN_AVG_VOLUME_DAY_TRADING] and [MIN_RVOL_DAY_TRADING] for where the two new floors
     * come from and which parts of the cited study are deliberately NOT copied.
     *
     * ---- MISSING VOLUME EXCLUDES HERE, WHICH IS THE OPPOSITE OF THE HOUSE RULE
     *
     * Everywhere else in this file an unknown figure passes its filter - `marketCap <= 0.0 ||
     * marketCap >= MIN_MARKET_CAP` is the pattern, and it is the right one when the number is
     * a nice-to-have. Average volume is not a nice-to-have for this section: "is this stock
     * unusually busy today" is the ENTIRE definition of in-play that the tab is built on, it
     * is 30 of the 100 points [ResearchScore.dayTrading] can award, and it cannot be answered
     * at all without a baseline to compare against. A row with no average volume is not a row
     * whose liquidity is merely unproven - it is a row where the central question was never
     * answerable, and admitting it on the grounds that the data is absent is how the
     * untradeable $2 name reaches the top of the list.
     *
     * In practice this rejects almost nothing that would have ranked anyway: without
     * `avgVolume3M` the row also scores zero on its single largest component, so it was never
     * going to place. The exclusion is about the tail case where everything else scored.
     */
    internal fun dayTradable(
        r: ScreenRow,
        /**
         * How much of the session `r.volume` has had to accumulate in
         * ([MarketClock.sessionElapsedFraction]). The relative-volume gate is measured against
         * the volume a normal day would have produced BY NOW rather than by the close - see
         * [ResearchScore.pacedVolumeRatio] and [MarketClock.sessionElapsedFraction] for the
         * morning-long empty-list bug that comparing part-day volume to a whole-day average
         * otherwise causes.
         *
         * DEFAULTS TO A WHOLE SESSION, which is the honest default for this app: outside
         * market hours - most of the time it is open - the volume figure really does describe
         * one complete session, and a test that says nothing about the clock means the same.
         */
        sessionFraction: Double = 1.0
    ): Boolean =
        r.price >= MIN_PRICE_DAY_TRADING &&
            (r.marketCap <= 0.0 || r.marketCap >= MIN_MARKET_CAP) &&
            r.avgVolume3M >= MIN_AVG_VOLUME_DAY_TRADING &&
            // BEFORE THE BELL THE QUESTION IS UNANSWERABLE, WHICH IS NOT THE SAME AS A NO.
            // `pacedVolumeRatio` returns 0.0 both for "measured, and it is quiet" and for
            // "nothing has traded yet, so there is no rate to measure" - and a gate that cannot
            // tell those apart excludes the entire universe pre-market, taking the overnight
            // planning path with it. The clock disambiguates: at a session fraction of zero
            // there is no participation to judge, so this gate stands aside and the liquidity
            // floor above carries the filtering on its own.
            (sessionFraction <= 0.0 ||
                ResearchScore.pacedVolumeRatio(r.volumeRatio, sessionFraction) >= MIN_RVOL_DAY_TRADING)

    /**
     * See [ResearchScore.dayTrading]'s header for what this section is and, at length, is not.
     *
     * ZERO NEW REQUESTS: [universe] is the same nine-screener merge [build] already fetched,
     * and the WSB/news attention signal comes from `trending`'s OWN output rather than
     * re-running the O(headlines x universe) match [buildTrending] already paid for.
     */
    private fun buildDayTrading(
        universe: Map<String, ScreenRow>,
        trending: List<ResearchRow>
    ): List<ResearchRow> {
        val trendBy = trending.associateBy { it.symbol }
        val maxMentions = trending.maxOfOrNull { if (it.mentions > 0) it.mentions else it.comments } ?: 0
        val maxNews = trending.maxOfOrNull { it.newsCount } ?: 0
        // WHICH SESSION THE SCREENER'S OWN NUMBERS DESCRIBE - read once for the whole pass,
        // not per row, so every line in one build agrees with every other. See the parameter's
        // note in [ResearchScore.dayTrading] for the bug this closes.
        val sessionWord = sessionWordNow()

        // READ ONCE FOR THE WHOLE PASS, like `sessionWord` above and for the same reason.
        val sessionFraction = MarketClock.sessionElapsedFraction()

        return universe.values
            .asSequence()
            .filter { dayTradable(it, sessionFraction) }
            .map { row ->
                val tr = trendBy[row.symbol]
                val t = tr?.let {
                    ResearchScore.TrendInput(
                        symbol = row.symbol,
                        mentions = it.mentions,
                        comments = it.comments,
                        rankDelta = it.rankDelta,
                        sentiment = it.sentiment,
                        newsCount = it.newsCount,
                        onYahooTrending = it.onYahooTrending,
                        changePct = row.changePct
                    )
                }
                val catalystSoon = row.earningsAt > 0 &&
                    daysUntilEarnings(row.earningsAt) in 0..1
                row to ResearchScore.dayTrading(
                    row, t, maxMentions, maxNews, catalystSoon, sessionWord, sessionFraction
                )
            }
            .filter { it.second.score > 0 }
            // CONFIDENCE COMPUTED ONCE PER ROW HERE, not inside the sort comparator or again in
            // [toDayTradingRow] - a code-review catch (Round 72): `sortedByDescending` calls its
            // selector on both sides of every comparison, so leaving the computation inline would
            // have run [ResearchScore.dayTradingConfidence] O(n log n) times across the sort plus
            // once more per surviving row, instead of once each. No live technicals exist yet at
            // build time, so it runs with `tech = null` here - VWAP and the opening-range
            // breakout checks simply cannot confirm yet, which is the honest state, not a false
            // negative - and is recomputed with real readings once the live sweep enriches the
            // rows actually on screen (see `PortfolioViewModel.scoreDayTradingRow`).
            .map { (row, sc) ->
                Triple(row, sc, ResearchScore.dayTradingConfidence(row, null, sessionFraction))
            }
            // SORTED BY THE BLENDED SCORE (Round 72), not the raw "in play" score - see
            // [ResearchRow.dtLikelihood]'s header for what the two halves mean.
            .sortedWith(
                compareByDescending<Triple<ScreenRow, ResearchScore.Scored, Int>> { (_, sc, confidence) ->
                    ResearchScore.blendedScore(sc.score, confidence)
                }.thenBy { it.first.symbol }
            )
            .take(DAY_TRADING_BUFFER)
            .map { (row, sc, confidence) ->
                toDayTradingRow(row, sc, confidence, trendBy[row.symbol]).copy(
                    // The score's raw ingredients, for the tuning log (2026-09-24c).
                    dtRvol = ResearchScore.pacedVolumeRatio(row.volumeRatio, sessionFraction),
                    dtRangePos = row.rangePos,
                    dtShorted = Screener.Lists.MOST_SHORTED in row.lists,
                    dtCatalystSoon = row.earningsAt > 0 && daysUntilEarnings(row.earningsAt) in 0..1
                )
            }
            .toList()
    }

    /** Which session the screener's day-change figures describe, in the reason lines' words. */
    private fun sessionWordNow(): String = when (MarketClock.phase()) {
        MarketClock.Phase.OPEN -> "today"
        MarketClock.Phase.EXTENDED -> "this session"
        MarketClock.Phase.CLOSED -> "in the last session"
    }

    private fun toDayTradingRow(
        r: ScreenRow,
        sc: ResearchScore.Scored,
        confidence: Int,
        tr: ResearchRow?
    ): ResearchRow {
        // NO RISK PLAN AT BUILD TIME ANY MORE (Round 69). The screener pass knows a price and a
        // day change and nothing else - no VWAP, no opening range, no prior-session levels - and
        // the only "entry" derivable from that is the last traded price, which is precisely the
        // defect Tj reported. A plan now requires real intraday structure
        // ([ResearchScore.tradePlan]), which the live technicals pass fetches for the rows
        // actually on screen moments later. A blank plan for those few seconds is the honest
        // output; a fabricated one that reads like a real trigger is not.
        //
        // THE SCORE IS NOW THE BLEND (Round 72) - see [ResearchRow.dtLikelihood]'s header. `sc`
        // is the raw "in play" likelihood, carried forward unchanged; [confidence] is the
        // build-time confirmation checklist (no live technicals yet, computed once by the
        // caller - see its own note); `score` is the two multiplied together, the number the
        // card and the sort above both use.
        return ResearchRow(
            symbol = r.symbol,
            name = r.name,
            price = r.price,
            changePct = r.changePct,
            score = ResearchScore.blendedScore(sc.score, confidence),
            reasons = sc.reasons,
            mentions = tr?.mentions ?: 0,
            comments = tr?.comments ?: 0,
            newsCount = tr?.newsCount ?: 0,
            headline = tr?.headline.orEmpty(),
            headlineUrl = tr?.headlineUrl.orEmpty(),
            headlineSource = tr?.headlineSource.orEmpty(),
            onYahooTrending = tr?.onYahooTrending ?: false,
            catalyst = catalystFor(r),
            dtLikelihood = sc.score,
            dtConfidence = confidence,
            // What the live sweep recomputes its technicals half from, every tick (D-10).
            dtBaseLikelihood = sc.score,
            dtBaseConfidence = confidence,
            dtBaseReasonCount = sc.reasons.size
        )
    }

    /**
     * The exact opening of the "earnings are today" catalyst string.
     *
     * A CONSTANT, NOT A LITERAL IN TWO FILES. `ResearchRow.catalyst` is free text built here,
     * and [com.tj.portfolio.ui.mergeDayTradingTech] has to recognise this one case in it to
     * warn a day trader about leaving a resting buy order into an after-hours release
     * ([ResearchScore.tradePlan]'s `earningsToday`). The row carries no structured earnings
     * timestamp, so the string is the only signal available - and a string matched in one file
     * and written in another is precisely the coupling that breaks silently when someone
     * rewords the copy. Naming it makes the dependency visible from both ends.
     */
    const val CATALYST_EARNINGS_TODAY = "Earnings today"

    /**
     * Whole calendar days from [now] to [earningsAt], floor-rounded so a timestamp in the past
     * reads as negative (`-1`, `-2`, ...) rather than `0`.
     *
     * PLAIN `/` ON A LONG TRUNCATES TOWARD ZERO, NOT FLOOR - `(earningsAt - now) / 86_400_000L`
     * for an earnings release 17 hours in the past divides a small negative numerator and lands
     * on `0`, not `-1`. That reads as "earnings today" for the entire ~24 hours after every
     * after-hours release, which both wrongly keeps [CATALYST_EARNINGS_TODAY] on screen and
     * wrongly awards [ResearchScore.dayTrading]'s catalyst-soon bonus to a stock whose catalyst
     * already happened. `Math.floorDiv` rounds toward negative infinity instead, so the boundary
     * lands on the correct side. Shared by [catalystFor] and the inline `catalystSoon` calc in
     * [buildDayTrading] so the two can never disagree the way they did before this was one
     * function.
     */
    internal fun daysUntilEarnings(earningsAt: Long, now: Long = System.currentTimeMillis()): Long =
        // New York calendar days now, not 24-hour blocks - see [MarketClock.daysUntil] (U-L3).
        // It keeps the floor rule above: anything already past is at least -1.
        MarketClock.daysUntil(earningsAt, now)

    /**
     * The part of a catalyst line that [catalystFor] wrote - "Earnings today", "Earnings in 3
     * days - Sep 27 (estimated)", "Reported earnings Sep 20" - or null (full test 2026-09-24,
     * S-5). Those phrases are relative to the day they were built, so they must be rebuilt
     * every rebuild, never carried or frozen as if they were Claude's words.
     */
    internal fun appEarningsPart(s: String): String? = APP_EARNINGS.find(s)?.value

    private val APP_EARNINGS = Regex(
        "^(" + Regex.escape(CATALYST_EARNINGS_TODAY) + "|Earnings tomorrow|Earnings in \\d+ days - \\S+ \\d{1,2}|" +
            "Reported earnings \\S+ \\d{1,2})( \\(estimated\\))?"
    )

    /** What is left of a catalyst line once the app's own earnings phrase is taken off it. */
    internal fun claudeCatalystPart(s: String): String {
        val app = appEarningsPart(s) ?: return s.trim()
        return s.removePrefix(app).trim().removePrefix("-").trim()
    }

    /**
     * Claude's catalyst line with TODAY's earnings phrase in front of it (S-5). Claude's text
     * used to REPLACE the app's line, and `mergeDayTradingTech` reads "earnings are due today"
     * off the start of that line - so any Claude-answered row lost its "cancel unfilled buys
     * before the close" warning on the one day it existed for. A blank Claude part keeps the
     * app's line alone.
     */
    internal fun combineCatalyst(
        app: String,
        claude: String,
        /**
         * True when [claude] is a CARRIED line (the previous build's row), whose leading earnings
         * phrase is a frozen app phrase to drop. On a fresh MERGE it is Claude's own words, and
         * with no app phrase to replace it they are kept whole (review 2026-09-24, R1-3: "Earnings
         * today after the close..." became "after the close...", and the earnings-today warning
         * went with it).
         */
        fromCarry: Boolean = false
    ): String {
        val earnings = appEarningsPart(app)
        if (earnings == null && !fromCarry) return claude.trim().ifBlank { app }
        val own = claudeCatalystPart(claude)
        if (own.isBlank()) return app
        return if (earnings != null) "$earnings - $own" else own
    }

    /** The nearest dated event the screener knows about - almost always the next earnings.
     * `internal` (not `private`) so a test can pin the day-boundary math directly. */
    internal fun catalystFor(r: ScreenRow?, now: Long = System.currentTimeMillis()): String {
        if (r == null || r.earningsAt <= 0) return ""
        val days = daysUntilEarnings(r.earningsAt, now)
        if (days < -2 || days > 120) return ""
        val est = if (r.earningsEstimated) " (estimated)" else ""
        return when {
            days < 0 -> "Reported earnings ${Fmt.shortDay(r.earningsAt)}"
            days == 0L -> "$CATALYST_EARNINGS_TODAY$est"
            days == 1L -> "Earnings tomorrow$est"
            else -> "Earnings in $days days - ${Fmt.shortDay(r.earningsAt)}$est"
        }
    }

    // ------------------------------------------------------------- enrichment

    /**
     * Second stage: analyst coverage. Runs for the VISIBLE rows only.
     *
     * [alreadyDone] lets the caller skip rows enriched on a previous page, so tapping
     * "Load more" costs exactly ten more lookups rather than re-doing the first ten.
     */
    suspend fun enrichAnalyst(
        rows: List<ResearchRow>,
        alreadyDone: Set<String> = emptySet()
    ): List<ResearchRow> = coroutineScope {
        val gate = Semaphore(3)
        rows.map { row ->
            async {
                if (row.symbol in alreadyDone || row.consensus != null) return@async row
                // A ROW THE APP NEVER SCORED HAS NOTHING TO BLEND INTO (full-tests audit
                // 2026-09-22, S-L6). A pick Claude added to Best arrives with score 0 and no
                // reasons; `withAnalyst` blended the consensus into that zero and produced a
                // small "SCORE 22" made of nothing but analysts - replacing the card's honest
                // "CLAUDE 8/10" badge (`fromClaude` is `score <= 0`). The same rule the Day
                // Trading loop follows for `dtLikelihood`. No request is spent on it either.
                if (row.score <= 0 && row.reasons.isEmpty()) return@async row
                // A CONSENSUS FROM THE LAST 12 HOURS IS STILL THE CONSENSUS (2026-09-24b): every
                // 30-minute rebuild used to ask Nasdaq again for the same ~20 names. Analyst
                // counts and targets move a few times a quarter; the memo keeps both answers -
                // coverage and "nobody covers this" - and forgets a failed request at once.
                val memo = consensusMemo[row.symbol.uppercase()]
                    ?.takeIf { System.currentTimeMillis() - it.first < CONSENSUS_MEMO_MS }
                if (memo != null) return@async memo.second?.let { blendConsensus(row, it) } ?: row
                gate.withPermit {
                    val c = runCatching { consensus(row.symbol) }.getOrNull() ?: return@withPermit row
                    blendConsensus(row, c)
                }
            }
        }.map { it.await() }
    }

    private fun blendConsensus(row: ResearchRow, c: Consensus2): ResearchRow {
        val base = ResearchScore.Scored(row.score, row.reasons, 100)
        val blended = ResearchScore.withAnalyst(base, c, row.price)
        return row.copy(score = blended.score, reasons = blended.reasons, consensus = c)
    }

    /** Symbol -> (when asked, the answer: null = Nasdaq answered and nobody covers it). */
    private val consensusMemo = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Consensus2?>>()
    internal const val CONSENSUS_MEMO_MS = 12L * 3_600_000L

    private const val CONSENSUS_MEMO_MAX = 300

    /** For tests: what a lookup at [at] would have remembered. */
    internal fun rememberConsensus(symbol: String, c: Consensus2?, at: Long = System.currentTimeMillis()) {
        if (consensusMemo.size >= CONSENSUS_MEMO_MAX) {
            consensusMemo.entries.sortedBy { it.value.first }.take(CONSENSUS_MEMO_MAX / 4)
                .forEach { consensusMemo.remove(it.key) }
        }
        consensusMemo[symbol.uppercase()] = at to c
    }

    /**
     * Analyst consensus from Nasdaq's public API - buy/hold/sell counts and the average price
     * target in one call, no key.
     *
     * Yahoo's equivalent needs the cookie+crumb dance and returns a recommendation MEAN
     * rather than the counts, which cannot be shown as "16 buy / 9 hold / 4 sell". Nasdaq is
     * already a trusted provider in this app ([FundamentalsFeed] falls back to it), so this
     * adds no new host.
     */
    internal suspend fun consensus(symbol: String): Consensus2? {
        val r = Http.get(
            "https://api.nasdaq.com/api/analyst/" + MarketData.enc(symbol.uppercase()) +
                "/targetprice",
            timeoutMs = 15000, conditionalKey = true
        )
        if (!r.ok) return null
        // An ANSWER is remembered, covered or not; a failed request (above) never is.
        // A reply that cannot be read is no answer either (F15): it used to stand for twelve hours as
        // "nobody covers it".
        val answered = runCatching { JSONObject(r.body).has("data") }.getOrDefault(false)
        return parseConsensus(r.body).also { if (answered) rememberConsensus(symbol, it) }
    }

    internal fun parseConsensus(body: String): Consensus2? {
        val o = runCatching { JSONObject(body) }.getOrNull() ?: return null
        val c = o.optJSONObject("data")?.optJSONObject("consensusOverview") ?: return null
        val out = Consensus2(
            buy = c.optInt("buy", 0),
            hold = c.optInt("hold", 0),
            sell = c.optInt("sell", 0),
            target = c.optDouble("priceTarget", 0.0).let { if (it.isNaN()) 0.0 else it }
        )
        return if (out.total == 0 && out.target <= 0.0) null else out
    }
}

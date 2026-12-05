package com.tj.portfolio.net

import com.tj.portfolio.data.EtfAvoid
import com.tj.portfolio.data.EtfPick
import com.tj.portfolio.data.EtfReview
import com.tj.portfolio.data.FundHoldings
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.data.ResearchSet
import com.tj.portfolio.util.Fmt
import com.tj.portfolio.util.text
import org.json.JSONArray
import org.json.JSONObject

/**
 * ASK CLAUDE FOR THE ETF LIST, AND READ ITS ANSWER BACK (2026-12-05).
 *
 * Tj, verbatim (TASKS.md 2026-12-05): an Ask Claude button that "first update[s] all data in the
 * app relevant to the prompt, then create[s] the file for claude with comprehensive context and
 * data to review. The prompt should assume claude has zero context of the request, and explain
 * what the request is and what to do and how to make the file to import back... advise claude
 * that it can do deep research online... while considering what i already have in my
 * portfolio" - and an Import button whose file "refresh[es] the etf section according to claude
 * review".
 *
 * So the prompt is written for a Claude chat that has seen NOTHING: what the app is, the exact
 * task (rank the best ETFs to buy today and hold, best first, portfolio-aware), explicit
 * encouragement to research online, the rules the app will enforce on the answer, how the app's
 * own numbers were built (so they can be weighed rather than parroted), the answer schema, how
 * to deliver it as a file, and then the data: Tj's whole portfolio with a look-through of what
 * his ETFs hold, the previous review if there is one, and the app's full ranking with every
 * metric, the seven score parts, the one-year-hold record and the top holdings.
 *
 * The answer is a separate payload key (`etfReview`), not the older `research` block, so it is
 * routed by content ([SharedAnswer.Kind.ETF_REVIEW]) and can never be mistaken for one. The
 * schema is written with `<...>` placeholders, which are not JSON, so the prompt's own schema
 * can never be imported as an answer - the v5.2 lesson [ClaudeBridge.PROMPT_MARK] records.
 */
object EtfReviewBridge {

    const val PROMPT_FILE = "claude-etf-prompt.md"
    const val ANSWER_FILE = "portfolio-answer-etfs.md"

    /** The most picks kept from one answer - the length of the app's own list. */
    const val MAX_PICKS = 40

    private val TICKER = Regex("^[A-Z][A-Z0-9.\\-]{0,9}$")

    /**
     * The answer shape, as a SCHEMA. Every `<...>` is deliberately invalid JSON so this block
     * cannot be parsed as a payload if the model echoes it back before answering.
     */
    private const val SHAPE = """{
  "portfolioAppResponse": 1,
  "etfReview": {
    "schema": 1,
    "asOf": <string - today's date, YYYY-MM-DD>,
    "summary": <string - 3-6 sentences: your overall verdict, which funds you would buy today and why, in plain English>,
    "marketView": <string - 2-5 sentences: the market backdrop that shaped this list - rates, valuations, earnings, recent news - with dates>,
    "portfolioFit": <string - 2-5 sentences: how this list fits what I already own - overlaps to avoid, gaps to fill, concentration to reduce>,
    "ranked": [
      {
        "rank": <integer - 1 = the single best ETF for me to buy today and hold>,
        "symbol": <string - US-listed ETF ticker, uppercase>,
        "name": <string - the fund's name>,
        "verdict": <string - exactly one of "strong buy", "buy", "hold", "avoid">,
        "conviction": <integer 1-10 - how confident you are that buying today and holding at least a year works out>,
        "category": <string - what it is in a few words, e.g. "US large-cap index", "short-term Treasuries">,
        "role": <string - its job in my portfolio: "core", "satellite", "income", "diversifier", "hedge" or "cash">,
        "allocationPct": <number - suggested share of my whole portfolio in this fund, 0-100, or 0 to leave sizing out>,
        "why": <string - 3-6 sentences: the specific case for buying it TODAY - what it holds, why that should do well over the next year and longer, what it costs, and what your research found>,
        "risks": <string - 1-3 sentences: what would make this the wrong call>,
        "portfolioNote": <string - 1-2 sentences on this fund and MY holdings: overlap, what it adds, what it could replace, or "">,
        "alternatives": [<string - ticker of a close substitute tracking the same exposure>]
      }
      ... 10 to 25 funds, best first
    ],
    "avoid": [
      {
        "symbol": <string - ticker>,
        "why": <string - 1-2 sentences: why not to buy this one now>
      }
      ... funds from the app's list or from my portfolio that you would NOT buy now
    ],
    "sources": [<string - a source you relied on: publication or site, title and date, or a URL>],
    "notes": <string - anything the app's data got wrong or is missing, one short paragraph, or "">
  }
}"""

    /**
     * Wording that only exists in the schema above. Two or more of these in a reply means the
     * model echoed the template instead of answering - refused, the same defence
     * [ClaudeBridge] keeps for the advice schema.
     */
    private val TEMPLATE_PHRASES = listOf(
        "the single best etf for me to buy today",
        "exactly one of \"strong buy\"",
        "suggested share of my whole portfolio",
        "what would make this the wrong call",
        "10 to 25 funds, best first",
        "a source you relied on",
        "ticker of a close substitute",
        "us-listed etf ticker, uppercase"
    )

    private fun templateHits(s: String): Int {
        val low = s.lowercase()
        return TEMPLATE_PHRASES.count { low.contains(it) }
    }

    /** A field that is template wording is blanked, not imported. */
    private fun scrub(s: String): String =
        if (templateHits(s) > 0 || s.contains("<string")) "" else ClaudeBridge.scrub(s.trim())

    // ===================================================================== the request

    /** One position in Tj's portfolio, as the prompt needs it. */
    data class Position(
        val symbol: String,
        val name: String = "",
        /** "ETF", "stock", "crypto", "mutual fund", or "" when unknown. */
        val type: String = "",
        val shares: Double = 0.0,
        val price: Double = 0.0,
        val value: Double = 0.0,
        val avgCost: Double = 0.0,
        val unrealizedPl: Double = 0.0,
        val unrealizedPct: Double = 0.0,
        val dayPct: Double = 0.0
    )

    /**
     * Everything the prompt carries, as one JSON document. Also used verbatim by the API path,
     * so the two routes ask the same question of the same data.
     *
     * [totals] is the `totals` object of the app's own portfolio snapshot (cash included);
     * [fundHoldings] holds what Tj's ETFs and the top-ranked funds hold, for the look-through.
     */
    fun bundleJson(
        positions: List<Position>,
        totals: JSONObject?,
        watchlist: List<String>,
        fundHoldings: Map<String, FundHoldings>,
        set: ResearchSet,
        previous: EtfReview?,
        refreshNote: String,
        now: Long = System.currentTimeMillis()
    ): String {
        val cash = totals?.optDouble("cash", 0.0)?.takeIf { it.isFinite() && it > 0.0 } ?: 0.0
        val invested = positions.sumOf { it.value.coerceAtLeast(0.0) }
        val base = invested + cash
        val weights = positions.associate { p -> p.symbol to if (base > 0) p.value / base * 100.0 else 0.0 }
        val rankOf = set.etfs.mapIndexed { i, r -> r.symbol to i + 1 }.toMap()
        val appRows = (set.etfs + set.etfOthers).associateBy { it.symbol }

        val root = JSONObject()
        root.put("app", "portfolio-etf-review")
        root.put("schema", 1)
        root.put("asOf", Fmt.day(now))
        root.put("dataNote", refreshNote)
        root.put("dataAges", JSONObject().apply {
            put("etfRankingMinutes", if (set.etfGenerated > 0) (now - set.etfGenerated) / 60000L else -1L)
        })

        // ---- MY PORTFOLIO
        root.put("portfolio", JSONObject().apply {
            totals?.let { put("totals", it) }
            put("positions", JSONArray().also { a ->
                positions.sortedByDescending { it.value }.forEach { p ->
                    a.put(JSONObject().apply {
                        put("symbol", p.symbol)
                        if (p.name.isNotBlank()) put("name", p.name)
                        if (p.type.isNotBlank()) put("type", p.type)
                        put("shares", r4(p.shares))
                        put("price", r2(p.price))
                        put("marketValue", r2(p.value))
                        put("weightPct", r2(weights[p.symbol] ?: 0.0))
                        put("avgCost", r2(p.avgCost))
                        put("unrealizedPL", r2(p.unrealizedPl))
                        put("unrealizedPct", r2(p.unrealizedPct))
                        if (p.dayPct != 0.0) put("dayPct", r2(p.dayPct))
                        appRows[p.symbol]?.let { r ->
                            put("appEtfScore", r.score)
                            rankOf[p.symbol]?.let { put("appEtfRank", it) }
                        }
                    })
                }
            })
            if (cash > 0) put("cashWeightPct", r2(cash / base * 100.0))
            val etfWeight = positions.filter { it.type == "ETF" }.sumOf { weights[it.symbol] ?: 0.0 }
            put("etfShareOfPortfolioPct", r2(etfWeight))
            put("lookThrough", lookThrough(positions, weights, fundHoldings, if (base > 0) cash / base * 100.0 else 0.0))
            if (watchlist.isNotEmpty()) put("watchlist", JSONArray(watchlist))
        })

        // ---- THE PREVIOUS REVIEW, so Claude can say what changed
        previous?.let { pr ->
            root.put("previousClaudeReview", JSONObject().apply {
                if (pr.asOf.isNotBlank()) put("asOf", pr.asOf)
                if (pr.summary.isNotBlank()) put("summary", pr.summary)
                put("ranked", JSONArray().also { a ->
                    pr.picks.take(25).forEach { p ->
                        a.put(JSONObject().apply {
                            put("rank", p.rank); put("symbol", p.symbol)
                            if (p.verdict.isNotBlank()) put("verdict", p.verdict)
                            if (p.conviction > 0) put("conviction", p.conviction)
                        })
                    }
                })
                if (pr.avoid.isNotEmpty()) put("avoid", JSONArray(pr.avoid.map { it.symbol }))
            })
        }

        // ---- THE APP'S RANKING
        val method = if (set.etfs.any { it.etf?.pillars?.withHistory == true }) "five-year price history + screens"
        else "screens only (price history did not load)"
        root.put("appRanking", JSONObject().apply {
            if (set.etfGenerated > 0) put("builtAt", Fmt.day(set.etfGenerated) + " " + Fmt.clock(set.etfGenerated))
            put("method", method)
            put("funds", JSONArray().also { a ->
                set.etfs.forEachIndexed { i, r -> a.put(fundJson(r, i + 1, weights[r.symbol])) }
            })
        })
        if (set.etfOthers.isNotEmpty()) {
            root.put("myOtherEtfs", JSONArray().also { a ->
                set.etfOthers.forEach { r -> a.put(fundJson(r, 0, weights[r.symbol])) }
            })
        }
        if (set.etfWarnings.isNotEmpty()) root.put("feedProblems", JSONArray(set.etfWarnings))
        root.put("methodology", Research.ETF_SOURCES)
        return root.toString(1)
    }

    /** One fund, every figure the app holds for it, named for what it is. */
    internal fun fundJson(r: ResearchRow, rank: Int, myWeightPct: Double?): JSONObject = JSONObject().apply {
        if (rank > 0) put("rank", rank)
        put("symbol", r.symbol)
        if (r.name.isNotBlank()) put("name", r.name)
        if (r.price > 0) put("price", r2(r.price))
        if (r.changePct != 0.0) put("dayChangePct", r2(r.changePct))
        if (myWeightPct != null && myWeightPct > 0) {
            put("owned", true); put("myWeightPct", r2(myWeightPct))
        }
        put("appScore", r.score)
        val f = r.etf ?: return@apply
        f.pillars?.let { p ->
            put("pillars", JSONObject().apply {
                put("longRun", r1(p.longRun)); put("consistency", r1(p.consistency))
                put("momentum", r1(p.momentum)); put("riskAdjusted", r1(p.riskAdjusted))
                put("cost", r1(p.cost)); put("quality", r1(p.quality))
                if (p.holdingsChecked) put("holdings", r1(p.holdings)) else put("holdings", "not checked")
            })
        }
        if (f.read.isNotBlank()) put("appRead", f.read)
        if (f.expenseRatio >= 0) put("expenseRatioPct", f.expenseRatio)
        if (f.netAssets > 0) put("netAssetsUsd", f.netAssets)
        if (f.yieldPct > 0) put("yieldPct", r2(f.yieldPct))
        if (f.peRatio > 0) put("peRatio", r2(f.peRatio))
        put("returns", JSONObject().apply {
            if (f.ytdReturnPct != 0.0) put("ytdPct", r2(f.ytdReturnPct))
            if (f.threeMonthPct != 0.0) put("threeMonthPct", r2(f.threeMonthPct))
            // A PRICE change, beside NAV total returns - named so (Round 66 audit, E5).
            if (f.oneYearPct != 0.0) put("oneYearPriceChangePct", r2(f.oneYearPct))
            // TRAILING, ANNUALISED, TOTAL - and named so (2026-12-05b). These keys used to be
            // `threeYearAnnualisedPct`/`fiveYearAnnualisedPct` and carried the screens'
            // calendar-2023/2021 returns; Claude checked them against Morningstar and said so.
            if (f.threeYearAnnualPct != 0.0) put("trailing3yAnnualisedTotalReturnPct", r2(f.threeYearAnnualPct))
            if (f.fiveYearAnnualPct != 0.0) put("trailing5yAnnualisedTotalReturnPct", r2(f.fiveYearAnnualPct))
            returnsSource(f)?.let { put("trailingReturnsSource", it) }
        })
        f.stats?.let { s ->
            if (s.hasHoldRecord) put("oneYearHolds", JSONObject().apply {
                put("yearsOfHistory", r2(s.years)); put("holds", s.holds)
                put("profitablePct", r1(s.profitablePct)); put("beatCashPct", r1(s.beatCashPct))
                put("medianPct", r1(s.medianPct)); put("worstTenthPct", r1(s.p10Pct))
            })
            put("momentum", JSONObject().apply {
                s.mom12Pct?.let { put("twelveMinusOneMonthPct", r1(it)) }
                s.mom6Pct?.let { put("sixMonthPct", r1(it)) }
                s.mom3Pct?.let { put("threeMonthPct", r1(it)) }
            })
            put("risk", JSONObject().apply {
                put("volatilityPct", r1(s.volPct))
                put("maxDrawdownPct", r1(s.maxDrawdownPct))
                put("belowHighPct", r1(-s.drawdownNowPct))
            })
        }
        put("liquidity", JSONObject().apply {
            if (f.dollarVolume > 0) put("avgDailyDollarVolume", Math.round(f.dollarVolume))
            if (f.spreadPct >= 0) put("spreadPct", r2(f.spreadPct))
        })
        if (f.inceptionMs > 0) put("firstTraded", Fmt.day(f.inceptionMs))
        f.holdings?.let { h ->
            put("holdings", JSONObject().apply {
                if (h.category.isNotBlank()) put("category", h.category)
                if (h.top.isNotEmpty()) put("top10", JSONArray().also { a ->
                    h.top.forEach { t ->
                        a.put(JSONObject().apply {
                            put("symbol", t.symbol)
                            if (t.name.isNotBlank()) put("name", t.name)
                            put("weightPct", r2(t.weight * 100))
                        })
                    }
                })
                if (h.topPct > 0) put("top10Pct", r1(h.topPct * 100))
                if (h.topSector.isNotBlank()) { put("topSector", h.topSector); put("topSectorPct", r1(h.topSectorPct * 100)) }
                if (h.stockPct > 0) put("stockPct", r1(h.stockPct * 100))
                if (h.bondPct > 0) put("bondPct", r1(h.bondPct * 100))
                if (h.cashPct > 0) put("cashPct", r1(h.cashPct * 100))
                if (h.investmentGradePct >= 0) put("investmentGradePct", r1(h.investmentGradePct * 100))
                if (h.buyRatedPct >= 0) put("analystBuyShareOfTop10Pct", r1(h.buyRatedPct * 100))
                if (h.above200Pct >= 0) put("top10Above200DayPct", r1(h.above200Pct * 100))
            })
        }
        if (r.alternatives.isNotEmpty()) put("sameExposureAs", JSONArray(r.alternatives.map { it.symbol }))
    }

    /**
     * WHAT TJ ACTUALLY OWNS, ONCE HIS FUNDS ARE OPENED UP. His direct stocks plus each held
     * fund's top ten x his weight in that fund - so "you already have 9% in NVIDIA" is visible
     * even when most of it arrives through three different index funds. Funds' asset mix and
     * sectors are rolled up the same way; a fund whose holdings were not read counts as
     * "unknown", never as zero.
     */
    internal fun lookThrough(
        positions: List<Position>,
        weights: Map<String, Double>,
        fundHoldings: Map<String, FundHoldings>,
        cashPct: Double
    ): JSONObject {
        data class Exp(var pct: Double, val name: String, val via: MutableList<String>)
        val exposure = LinkedHashMap<String, Exp>()
        var stock = 0.0; var bond = 0.0; var cashMix = cashPct; var other = 0.0; var unknown = 0.0
        val sectors = LinkedHashMap<String, Double>()
        for (p in positions) {
            val w = weights[p.symbol] ?: continue
            if (w <= 0.0) continue
            val f = fundHoldings[p.symbol]?.takeIf { it.isFund }
            if (f == null) {
                when (p.type) {
                    "ETF", "mutual fund" -> unknown += w
                    "crypto" -> other += w
                    else -> {
                        stock += w
                        val e = exposure.getOrPut(p.symbol) { Exp(0.0, p.name, ArrayList()) }
                        e.pct += w; e.via.add("direct ${r2(w)}%")
                    }
                }
                continue
            }
            if (f.hasAssetMix) {
                stock += w * f.stockPct; bond += w * f.bondPct; cashMix += w * f.cashPct
                other += w * f.otherPct
                val covered = f.stockPct + f.bondPct + f.cashPct + f.otherPct
                if (covered < 0.98) unknown += w * (1.0 - covered).coerceAtLeast(0.0)
            } else unknown += w
            for (s in f.sectors) sectors[s.sector] = (sectors[s.sector] ?: 0.0) + w * s.weight
            for (h in f.holdings) {
                val sym = h.symbol.uppercase().ifBlank { continue }
                val add = w * h.weight
                if (add <= 0.0) continue
                val e = exposure.getOrPut(sym) { Exp(0.0, h.name, ArrayList()) }
                e.pct += add; e.via.add("${p.symbol} ${r2(add)}%")
            }
        }
        return JSONObject().apply {
            put("note", "Direct stocks plus each held fund's top ten holdings x my weight in that fund; " +
                "percentages are of my whole portfolio including cash. Only funds' TOP TEN are counted, " +
                "so true exposure is a little higher than shown.")
            put("topExposures", JSONArray().also { a ->
                exposure.entries.sortedByDescending { it.value.pct }.take(25).forEach { (sym, e) ->
                    a.put(JSONObject().apply {
                        put("symbol", sym)
                        if (e.name.isNotBlank()) put("name", e.name)
                        put("pctOfPortfolio", r2(e.pct))
                        put("via", JSONArray(e.via))
                    })
                }
            })
            put("assetMixPct", JSONObject().apply {
                put("stocks", r1(stock)); put("bonds", r1(bond)); put("cash", r1(cashMix))
                put("other", r1(other)); if (unknown > 0.05) put("unknownFundsPct", r1(unknown))
            })
            if (sectors.isNotEmpty()) put("fundSectorMixPct", JSONArray().also { a ->
                sectors.entries.sortedByDescending { it.value }.take(12).forEach { (k, v) ->
                    a.put(JSONObject().apply { put("sector", k); put("pctOfPortfolio", r1(v)) })
                }
            })
        }
    }

    /** What the prompt says about how fresh the data is, from what the refresh managed. */
    fun refreshNote(quotesOk: Boolean, etfsRebuilt: Boolean, etfAgeMinutes: Long, holdingsOk: Boolean): String {
        val parts = ArrayList<String>()
        parts.add(if (quotesOk) "My holdings were re-priced just before this file was written."
        else "My holdings could NOT be re-priced just now (offline or rate-limited) - their prices may be stale.")
        parts.add(
            when {
                etfsRebuilt -> "The ETF ranking was rebuilt from fresh data just now."
                etfAgeMinutes in 0..30 -> "The ETF ranking is $etfAgeMinutes minutes old."
                // Minutes under two hours - "about 0 hours old" was what 31-59 minutes printed.
                etfAgeMinutes > 30 -> "The ETF ranking could not be rebuilt just now - it is about " +
                    (if (etfAgeMinutes < 120) "$etfAgeMinutes minutes" else "${etfAgeMinutes / 60} hours") +
                    " old, so verify current prices online."
                else -> "There is no ETF ranking yet."
            }
        )
        if (!holdingsOk) parts.add("Some funds' holdings could not be read this time.")
        return parts.joinToString(" ")
    }

    // ====================================================================== the prompt

    private fun taskSection(): String = """
## What this is

This file was written by my personal Android app ("Portfolio"), which tracks my real brokerage
holdings. Its Research ▸ ETFs section ranks US-listed ETFs with its own arithmetic from free
market data. I want you to produce, with real research, the ranked list that section should
show. The app will import your answer and display your list with your reasoning, joined with
its own figures for each fund. You have no other context and I will not add any - everything
you need is in this file, and the data at the bottom was refreshed by the app just before the
file was written.

## The task

Rank the **best ETFs for me to buy today and hold**, best first: the funds with the strongest
chance that buying today and holding for at least a year - ideally much longer - is profitable
and beats leaving the money in cash or T-bills. Take my portfolio into account: favour funds
that improve it, flag overlaps with what I already own, and say what you would avoid.

Use whatever criteria make the strongest case. At least weigh:

- long-run total return, and how consistently a one-year hold has paid off (the app measured
  this for most funds - see `oneYearHolds`);
- cost (expense ratio), tracking quality, fund size, liquidity and bid-ask spread;
- what the fund holds - diversification, concentration, quality and valuation of the holdings,
  credit quality for bond funds;
- trend and momentum, and where the fund sits against its 52-week range;
- the market backdrop - interest rates and the yield curve, valuations, earnings trends, sector
  leadership, recent news and fund flows;
- what professional research says now (analyst and strategist outlooks, fund research houses,
  issuer commentary) - weighed critically, not repeated.

## Please research online - as deeply as you need

Search the web before you answer: current ETF prices and holdings, recent performance, news
about the funds and their largest holdings, analyst and strategist reports, fund-flow data,
interest-rate expectations - anything that sharpens the list. The app's numbers come from free
feeds and can be stale, incomplete or wrong: verify what matters, correct it, and say what you
corrected in `notes`. List what you relied on in `sources`.

## Rules for the list

1. US-listed ETFs only. **No leveraged, inverse or single-stock ETFs** - the app excludes them
   and drops them from your answer.
2. **One fund per exposure.** If two funds track the same index or the same thing (VOO / IVV /
   SPLG, BND / AGG), rank the better one and name the others in its `alternatives`.
3. Add funds that are not in the app's data whenever they belong on the list - the app fetches
   their data and scores them on import. Its universe is Yahoo's ETF screens plus about ninety
   widely held funds, so it can still miss good ones.
4. Rank 10 to 25 funds - a list a sensible long-term investor could actually buy from, given
   what I already own. The order is what matters most: #1 is the one you would buy first.
5. Be candid. If the app ranks a fund highly that you would not buy now, put it in `avoid` with
   the reason - and include any fund I already own that you would not add to.
6. `allocationPct` is optional sizing as a share of my whole portfolio; 0 leaves it out.
7. This is for my own decisions. I know it is not personal financial advice and that past
   returns promise nothing - no need to repeat disclaimers in every field.

## How the app built its numbers (so you can weigh them)

- `appScore` (0-100) is the sum of seven `pillars`, maxima: longRun 20 (0.6 x 5-year + 0.4 x
  3-year trailing annualised total return), consistency 20 (`oneYearHolds`: share of one-year holds that beat
  T-bills, the worst-tenth year, the deepest fall), momentum 18 (12-1 and 6-month return, 50-
  and 200-day averages, distance from the 52-week high), riskAdjusted 8 (return over cash per
  unit of volatility), cost 14, quality 12 (assets, spread or dollar volume, age), holdings 8
  (concentration, sector, analysts' Buy share and 200-day breadth of the top ten; credit quality
  for bonds - only checked for the top 25 and my own funds).
- `oneYearHolds`: of every week in the last ~5 years you could have bought the fund, the share
  of one-year holds that were profitable and that beat T-bills, the median one-year return and
  the 10th percentile ("worst tenth").
- `trailing3yAnnualisedTotalReturnPct` / `trailing5yAnnualisedTotalReturnPct` are TRAILING
  returns to the date shown, per year, dividends included - not calendar years and not
  cumulative. `trailingReturnsSource` says where each came from: Morningstar's published
  figures (read for the top 25 and my own funds), or the app's estimate from five years of
  weekly prices plus the fund's CURRENT yield (weekly prices carry no dividends). The estimate
  is usually within about half a point a year of Morningstar's; it drifts further for funds
  whose payout changed a lot. Check any figure you rely on against Morningstar or the issuer.
- `oneYearPriceChangePct` is the 52-week PRICE change only - add the yield for a total return.
- `portfolio.lookThrough` adds my direct stocks to my ETFs' top-ten holdings x my weight in each
  fund, so real concentration is visible.
- `methodology` in the data repeats all of this in full.
""".trim()

    private fun schemaSection(): String = """
**The block is a SCHEMA, not an example answer.** Every `<...>` describes what belongs there -
replace each with your own real value. Your JSON must be valid: no `<`, no `>`, no `...`, no
comments, no trailing commas, and none of the placeholder wording copied through.

```json
$SHAPE
```
""".trim()

    /**
     * The prompt file. [bundle] is [bundleJson]'s output; [generatedAt] is when the data was
     * refreshed.
     */
    fun prompt(bundle: String, generatedAt: Long = System.currentTimeMillis()): String = """
<!-- ${ClaudeBridge.PROMPT_MARK}: this file is the QUESTION for Claude, not the ANSWER. Attach it to a chat in the Claude app - do NOT import this file back. -->

${ClaudeBridge.startNow()}

# ETF research request - rank the best ETFs for me to buy today and hold

${taskSection()}

## IMPORTANT - how to answer

${ClaudeBridge.fileDelivery(ANSWER_FILE)}

${schemaSection()}

When I share that file to the Portfolio app - or import it from Research ▸ ETFs ▸ Import
review - the ETF section switches to your ranked list with your reasoning, beside the app's own
figures for each fund; any fund you added is fetched and scored automatically. If a previous
review of yours is in the data (`previousClaudeReview`), say in `summary` what changed and why.

---

## LIVE DATA FROM THE APP

Written ${Fmt.day(generatedAt)} at ${Fmt.clock(generatedAt)}. Prices in USD.

```json
$bundle
```
""".trimIndent()

    /** The same request for the Messages API: no file to attach, no file to make. */
    fun apiPrompt(bundle: String, useWebSearch: Boolean): String = """
You are a candid, numerate fund analyst.

${taskSection()}

${if (useWebSearch) "Use the web search tool for the research above before you write anything." else "Web search is not available in this request: rely on the data below and what you know, and say in `notes` that nothing was verified online."}

DATA:
$bundle

Return ONLY a JSON object, no markdown fences, in this shape.

${schemaSection()}
""".trimIndent()

    // ====================================================================== the answer

    data class Parsed(
        val review: EtfReview? = null,
        val error: String? = null
    )

    private val WANTED = listOf("etfReview", "portfolioAppResponse")

    /** True when this text carries an ETF review payload - used to route an import. */
    fun looksLikeEtfReview(text: String): Boolean =
        ClaudeBridge.findObject(text, WANTED)?.has("etfReview") == true

    /**
     * Claude's reply - a raw chat reply, a fenced block, or a bare JSON file - as a review.
     *
     * Every pick is validated: a ticker that is not one is dropped, a repeat keeps its first
     * (best-ranked) place, a leveraged or inverse fund is dropped (the app excludes them and
     * the prompt said so), ranks are renumbered 1..n in Claude's order, and at most
     * [MAX_PICKS] are kept. Anything dropped is named in [EtfReview.dropped].
     */
    fun parse(text: String, via: String = "Claude app", now: Long = System.currentTimeMillis()): Parsed {
        if (ClaudeBridge.isPromptFile(text)) return Parsed(
            error = "That is the prompt file this app wrote - the question, not Claude's answer. " +
                "Share it to a Claude chat, then import the file Claude writes back."
        )
        val root = ClaudeBridge.findObject(text, WANTED) ?: return Parsed(
            error = "No ETF review found in that file. Make sure it is the file Claude made from " +
                "the ETF prompt (or its whole reply, including the ```json block)."
        )
        val res = root.optJSONObject("etfReview") ?: (if (root.has("ranked")) root else null)
            ?: return Parsed(
                error = "That file has JSON in it, but no \"etfReview\" block - it may answer a " +
                    "different prompt."
            )
        if (templateHits(res.toString()) >= 2) return Parsed(
            error = "That file only contains the example shape from the prompt, not a real " +
                "answer. Ask Claude to fill it in with its actual list."
        )

        val dropped = ArrayList<String>()
        data class Raw(val order: Int, val rank: Int, val pick: EtfPick)
        val raws = ArrayList<Raw>()
        val seen = HashSet<String>()
        res.optJSONArray("ranked")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val p = EtfPick.fromJson(o) ?: continue
                val sym = p.symbol.removePrefix("$")
                if (!TICKER.matches(sym)) { dropped.add("$sym (not a ticker)"); continue }
                if (!seen.add(sym)) { dropped.add("$sym (listed twice)"); continue }
                if (EtfScore.isLeveragedOrInverse(p.name, sym)) { dropped.add("$sym (leveraged or inverse)"); continue }
                val rank = if (o.has("rank")) o.optInt("rank", Int.MAX_VALUE) else Int.MAX_VALUE
                raws.add(Raw(i, if (rank <= 0) Int.MAX_VALUE else rank, p.copy(
                    symbol = sym,
                    name = scrub(p.name),
                    category = scrub(p.category),
                    role = scrub(p.role),
                    why = scrub(p.why),
                    risks = scrub(p.risks),
                    portfolioNote = scrub(p.portfolioNote),
                    alternatives = p.alternatives.map { it.removePrefix("$") }
                        .filter { TICKER.matches(it) && it != sym }.distinct().take(6)
                )))
            }
        }
        // Claude's rank first, its list order for anything unranked or tied.
        val ordered = raws.sortedWith(compareBy<Raw> { it.rank }.thenBy { it.order })
        if (ordered.size > MAX_PICKS) ordered.drop(MAX_PICKS).forEach { dropped.add("${it.pick.symbol} (past #$MAX_PICKS)") }
        val picks = ordered.take(MAX_PICKS).mapIndexed { i, r -> r.pick.copy(rank = i + 1) }
        if (picks.isEmpty()) return Parsed(
            error = "That review has no ranked funds in it" +
                (if (dropped.isNotEmpty()) " that the app can use (dropped: ${dropped.joinToString(", ")})" else "") + "."
        )

        val pickSet = picks.mapTo(HashSet()) { it.symbol }
        val avoid = ArrayList<EtfAvoid>()
        res.optJSONArray("avoid")?.let { a ->
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i)
                val av = if (o != null) EtfAvoid.fromJson(o)
                else a.optString(i, "").trim().uppercase().takeIf { it.isNotBlank() && it != "NULL" }?.let { EtfAvoid(it) }
                if (av == null) continue
                val sym = av.symbol.removePrefix("$")
                if (!TICKER.matches(sym) || sym in pickSet || avoid.any { it.symbol == sym }) continue
                avoid.add(EtfAvoid(sym, scrub(av.why)))
            }
        }

        val sources = ArrayList<String>()
        res.optJSONArray("sources")?.let { a ->
            for (i in 0 until a.length()) {
                val s = when (val v = a.opt(i)) {
                    is JSONObject -> listOf(v.optString("title"), v.optString("publisher"), v.optString("date"), v.optString("url"))
                        .map { it.trim() }.filter { it.isNotBlank() && it != "null" }.joinToString(" - ")
                    is String -> v.trim()
                    else -> ""
                }
                val clean = scrub(s)
                if (clean.isNotBlank() && clean !in sources) sources.add(clean.take(300))
                if (sources.size >= 30) break
            }
        }

        val asOf = res.text("asOf").trim()
        val writtenAt = ClaudeBridge.answeredAt(asOf, now) ?: now
        return Parsed(
            review = EtfReview(
                asOf = asOf,
                writtenAt = writtenAt,
                importedAt = now,
                via = via,
                summary = scrub(res.text("summary")),
                marketView = scrub(res.text("marketView")),
                portfolioFit = scrub(res.text("portfolioFit")),
                picks = picks,
                avoid = avoid,
                sources = sources,
                notes = scrub(res.text("notes")),
                dropped = dropped
            )
        )
    }

    /**
     * Where a fund's trailing 3y/5y returns came from, for the prompt - null when it has
     * neither. Mirrors the card's note ([com.tj.portfolio.ui.returnsSourceNote]).
     */
    internal fun returnsSource(f: com.tj.portfolio.data.EtfFacts): String? {
        if (f.threeYearAnnualPct == 0.0 && f.fiveYearAnnualPct == 0.0) return null
        return when {
            f.returnsAsOf.isNotBlank() && !f.returnsEstimated -> "Morningstar, to ${f.returnsAsOf}"
            f.returnsAsOf.isNotBlank() ->
                "Morningstar to ${f.returnsAsOf} where published; the other estimated from weekly prices + current yield"
            else -> "estimated from 5 years of weekly prices + current yield"
        }
    }

    private fun r1(v: Double): Double = Math.round(v * 10.0) / 10.0
    private fun r2(v: Double): Double = Math.round(v * 100.0) / 100.0
    private fun r4(v: Double): Double = Math.round(v * 10000.0) / 10000.0
}

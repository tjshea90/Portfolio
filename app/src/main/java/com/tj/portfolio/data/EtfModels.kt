package com.tj.portfolio.data

import org.json.JSONObject

/**
 * WHAT AN ETF IS, TO THIS APP (Round 63).
 *
 * TJ asked for a fourth Research list: *"another tab for Best ETFs. this tab will do online
 * research for the up-to-date best etfs to invest in by many relevant factors."*
 *
 * "Many relevant factors" is the requirement, and a fund is not a company - the whole
 * [ScreenRow] apparatus (forward P/E, EPS growth, book value, the next earnings date) means
 * nothing for a basket of two hundred stocks. What a fund IS judged on, in every serious
 * write-up of how to choose one, is a different and much shorter list:
 *
 *   * **what it has returned**, over more than one horizon, because one good year is luck;
 *   * **what it charges** - the expense ratio is the only number in investing that is known
 *     in advance and compounds against you every year;
 *   * **how big it is** - a fund with $20m under management is a fund that can be closed,
 *     and a closure is a taxable event the holder did not choose;
 *   * **how easily it trades** - dollar volume is what the spread is paid out of;
 *   * **how long it has existed**, because a three-year record needs three years;
 *   * **where it sits now** relative to its own trend and its 52-week range.
 *
 * Every one of those arrives in the SAME screener response, which is why this is affordable:
 * see [com.tj.portfolio.net.EtfScreener]. Nothing here is derived from a company filing and
 * nothing here needs a second request per fund.
 *
 * Sources for the factor list: State Street and Schwab both publish "how to evaluate an ETF"
 * checklists and they agree on cost, size, liquidity, tracking and performance; the risk
 * dimension (annualised return over 3 and 5 years rather than a single trailing figure) is
 * the standard correction for reading one hot year as skill.
 */
data class EtfRow(
    val symbol: String,
    val name: String = "",
    val price: Double = 0.0,
    val changePct: Double = 0.0,
    /**
     * Net expense ratio as a PERCENT - 0.03 means three basis points.
     *
     * **-1.0 means Yahoo did not publish one.** Zero is a real fee (Round 66 audit, ETF-6):
     * BKLC and BKAG charge nothing, so this field cannot use 0.0 as its absent-sentinel the
     * way the rest of them do. Anything reading it must test `>= 0.0`, not `> 0.0`.
     */
    val expenseRatio: Double = -1.0,
    /** Total net assets in dollars. */
    val netAssets: Double = 0.0,
    /** Trailing yield as a percent. */
    val yieldPct: Double = 0.0,
    val ytdReturnPct: Double = 0.0,
    /** Trailing three-month total return, percent. */
    val threeMonthPct: Double = 0.0,
    val oneYearPct: Double = 0.0,
    /**
     * TRAILING three- and five-year total returns, ANNUALISED, percent - not cumulative, and
     * not a calendar year. Filled only from Morningstar's published trailing returns
     * ([com.tj.portfolio.data.FundHoldings.return3yPct], 2026-12-05b); 0.0 = none, and the
     * ranking then uses the fund's own price record ([EtfStats.cagr3Pct]). The screens'
     * `annualReturnNavY3`/`Y5` used to land here and were calendar 2023 and 2021.
     */
    val threeYearAnnualPct: Double = 0.0,
    val fiveYearAnnualPct: Double = 0.0,
    /** The day [threeYearAnnualPct]/[fiveYearAnnualPct] run to ("2026-12-03"); blank = none. */
    val returnsAsOf: String = "",
    val avgVolume3M: Double = 0.0,
    val fiftyDayAvg: Double = 0.0,
    val twoHundredDayAvg: Double = 0.0,
    val fiftyTwoWeekHigh: Double = 0.0,
    val fiftyTwoWeekLow: Double = 0.0,
    /** First trade, in ms. How old the fund is - a 3-year record needs three years. */
    val inceptionMs: Long = 0L,
    val exchange: String = "",
    /** Which screener lists this fund turned up in. */
    val lists: Set<String> = emptySet(),
    /**
     * The quoted bid and ask (2026-12-05). Both screens and the batched quote carry them, and
     * the spread they make is a better liquidity figure than dollar volume - it IS the cost of
     * the round trip. 0.0 = not quoted (after hours some listings blank them).
     */
    val bid: Double = 0.0,
    val ask: Double = 0.0,
    /**
     * Trailing P/E of the fund's holdings as Yahoo publishes it (`trailingPE`/`peTTM`);
     * 0.0 = not published - bond and commodity funds have none. Shown and sent to Claude,
     * never scored: a P/E only compares like with like, and a fund list mixes sectors.
     */
    val peRatio: Double = 0.0
) {
    /**
     * The bid-ask spread as a percent of the mid price, or -1.0 when it cannot be trusted:
     * no quote on either side, a crossed quote, or one wider than 5% - which on an ETF that
     * already cleared the $50k/day liquidity floor is an after-hours placeholder, not a spread
     * anyone would trade at.
     */
    val spreadPct: Double
        get() {
            if (bid <= 0.0 || ask <= 0.0 || ask < bid) return -1.0
            val mid = (bid + ask) / 2.0
            // A quote far from the price is not this fund's market right now (F15).
            if (price > 0.0 && kotlin.math.abs(mid - price) > price * 0.05) return -1.0
            val s = (ask - bid) / mid * 100.0
            return if (s.isFinite() && s <= 5.0) s else -1.0
        }

    /** Dollars traded on an average day - what the bid-ask spread is actually paid out of. */
    val dollarVolume: Double get() = if (price > 0 && avgVolume3M > 0) price * avgVolume3M else 0.0

    /** Whole years since the fund started trading, or -1 when it does not say. */
    val ageYears: Double
        get() = if (inceptionMs <= 0L) -1.0
        else (System.currentTimeMillis() - inceptionMs) / 31_557_600_000.0

    /** How far below its own 52-week high it is trading, as a positive percent. */
    val offHighPct: Double
        get() = if (fiftyTwoWeekHigh > 0 && price > 0)
            ((fiftyTwoWeekHigh - price) / fiftyTwoWeekHigh * 100.0).coerceAtLeast(0.0)
        else -1.0

    /**
     * Two lists can each carry half the picture - `top_etfs_us` is ordered one way and
     * `top_performing_etfs` another, and a fund in both should end up with the union of what
     * they each knew. Same field-by-field rule as [ScreenRow.merge]: a value present wins
     * over a value absent, and neither overwrites the other with a zero.
     */
    fun merge(other: EtfRow): EtfRow = EtfRow(
        symbol = symbol,
        name = name.ifBlank { other.name },
        price = if (price > 0) price else other.price,
        changePct = if (changePct != 0.0) changePct else other.changePct,
        // `>= 0`, NOT `> 0` (Round 66 audit, REG-1 - a regression from ETF-6's own fix).
        //
        // When ETF-6 made 0.0 a REAL FEE and -1.0 the unknown, every reader had to move to
        // `>= 0` - and this one was missed, which is worse than not having fixed it. The same
        // fund appears on more than one Yahoo screen (a bond ETF is in `top_etfs_us` and
        // `bond_etfs`), and `buildEtfs` merges the two rows. With `> 0`, a genuine 0.00% on
        // this row lost to the other page's -1.0, so BKLC and BKAG - the very funds ETF-6's
        // comment names - went straight back to forfeiting all 20 cost points and printing a
        // dash. A sentinel is only worth having if every reader agrees on it.
        expenseRatio = if (expenseRatio >= 0) expenseRatio else other.expenseRatio,
        netAssets = if (netAssets > 0) netAssets else other.netAssets,
        yieldPct = if (yieldPct != 0.0) yieldPct else other.yieldPct,
        ytdReturnPct = if (ytdReturnPct != 0.0) ytdReturnPct else other.ytdReturnPct,
        threeMonthPct = if (threeMonthPct != 0.0) threeMonthPct else other.threeMonthPct,
        oneYearPct = if (oneYearPct != 0.0) oneYearPct else other.oneYearPct,
        threeYearAnnualPct = if (threeYearAnnualPct != 0.0) threeYearAnnualPct
        else other.threeYearAnnualPct,
        fiveYearAnnualPct = if (fiveYearAnnualPct != 0.0) fiveYearAnnualPct
        else other.fiveYearAnnualPct,
        returnsAsOf = returnsAsOf.ifBlank { other.returnsAsOf },
        avgVolume3M = if (avgVolume3M > 0) avgVolume3M else other.avgVolume3M,
        fiftyDayAvg = if (fiftyDayAvg > 0) fiftyDayAvg else other.fiftyDayAvg,
        twoHundredDayAvg = if (twoHundredDayAvg > 0) twoHundredDayAvg else other.twoHundredDayAvg,
        fiftyTwoWeekHigh = if (fiftyTwoWeekHigh > 0) fiftyTwoWeekHigh else other.fiftyTwoWeekHigh,
        fiftyTwoWeekLow = if (fiftyTwoWeekLow > 0) fiftyTwoWeekLow else other.fiftyTwoWeekLow,
        inceptionMs = if (inceptionMs > 0) inceptionMs else other.inceptionMs,
        exchange = exchange.ifBlank { other.exchange },
        lists = lists + other.lists,
        bid = if (bid > 0) bid else other.bid,
        ask = if (ask > 0) ask else other.ask,
        peRatio = if (peRatio > 0) peRatio else other.peRatio
    )
}

/**
 * The handful of fund numbers a Research row carries so the card can show them.
 *
 * SEPARATE FROM [EtfRow] on purpose: [EtfRow] is the raw screener output, ~20 fields wide and
 * only meaningful to the scorer. This is what survives into the cache, into the Claude prompt
 * and onto the screen - the six figures a person actually compares two funds on.
 *
 * Every field is optional. A fund whose provider published no five-year record shows no
 * five-year figure rather than a zero, because a zero here reads as "it returned nothing".
 */
data class EtfFacts(
    /**
     * As [EtfRow.expenseRatio]: a PERCENT, and **-1.0 means unknown** - 0.0 is a real fee
     * (Round 66 audit, ETF-6). Every test on this field is `>= 0.0`, never `> 0.0`.
     */
    val expenseRatio: Double = -1.0,
    val netAssets: Double = 0.0,
    val yieldPct: Double = 0.0,
    val ytdReturnPct: Double = 0.0,
    val oneYearPct: Double = 0.0,
    val threeYearAnnualPct: Double = 0.0,
    val fiveYearAnnualPct: Double = 0.0,
    val dollarVolume: Double = 0.0,
    val inceptionMs: Long = 0L,
    // ---- 2026-12-05: the "buy today and hold" ranking. All optional; a row cached by an
    // older build simply has none of them, and the card draws what it has.
    /** Trailing three-month total return, percent; 0.0 = not published. */
    val threeMonthPct: Double = 0.0,
    /** See [EtfRow.peRatio]; 0.0 = not published. */
    val peRatio: Double = 0.0,
    /** See [EtfRow.spreadPct]; -1.0 = unknown. */
    val spreadPct: Double = -1.0,
    /** What five years of weekly prices say - see [EtfStats]. Null = no history read. */
    val stats: EtfStats? = null,
    /** The score's seven parts - null on a row scored before 2026-12-05. */
    val pillars: EtfPillars? = null,
    /** What the fund holds, in brief - null until the holdings were checked. */
    val holdings: EtfHoldingsBrief? = null,
    /** The app's one-line read of the fund ("Cheap, steady, in an uptrend"). */
    val read: String = "",
    /**
     * True when a 3y/5y figure was computed from the fund's prices + yield rather than read
     * from Morningstar's published trailing returns.
     */
    val returnsEstimated: Boolean = false,
    /**
     * The day the PUBLISHED 3y/5y figures run to ("2026-12-03"), blank when neither came from
     * Morningstar (2026-12-05b). With [returnsEstimated] it tells the card and the prompt
     * which of the two numbers is which.
     */
    val returnsAsOf: String = ""
) {
    val isEmpty: Boolean
        get() = expenseRatio < 0.0 && netAssets <= 0.0 && oneYearPct == 0.0 &&
            threeYearAnnualPct == 0.0 && fiveYearAnnualPct == 0.0 && ytdReturnPct == 0.0 &&
            stats == null && pillars == null

    fun toJson(): JSONObject = JSONObject().apply {
        if (expenseRatio >= 0) put("expenseRatio", expenseRatio)
        if (netAssets > 0) put("netAssets", netAssets)
        if (yieldPct != 0.0) put("yieldPct", yieldPct)
        if (ytdReturnPct != 0.0) put("ytdReturnPct", ytdReturnPct)
        if (oneYearPct != 0.0) put("oneYearPct", oneYearPct)
        if (threeYearAnnualPct != 0.0) put("threeYearAnnualPct", threeYearAnnualPct)
        if (fiveYearAnnualPct != 0.0) put("fiveYearAnnualPct", fiveYearAnnualPct)
        if (dollarVolume > 0) put("dollarVolume", dollarVolume)
        if (inceptionMs > 0) put("inceptionMs", inceptionMs)
        if (threeMonthPct != 0.0) put("threeMonthPct", threeMonthPct)
        if (peRatio > 0) put("pe", peRatio)
        if (spreadPct >= 0.0) put("spreadPct", spreadPct)
        stats?.let { put("stats", it.toJson()) }
        pillars?.let { put("pillars", it.toJson()) }
        holdings?.let { put("holdings", it.toJson()) }
        if (read.isNotBlank()) put("read", read)
        if (returnsEstimated) put("est", true)
        if (returnsAsOf.isNotBlank()) put("rAsOf", returnsAsOf)
    }

    companion object {
        fun fromJson(o: JSONObject?): EtfFacts? {
            if (o == null) return null
            fun d(k: String): Double {
                val v = o.optDouble(k, 0.0)
                return if (v.isNaN() || v.isInfinite()) 0.0 else v
            }
            val f = EtfFacts(
                // The one field whose absent-sentinel is -1.0, so a stored 0.00% survives a
                // cache round trip as a fee rather than coming back as "unknown".
                expenseRatio = o.optDouble("expenseRatio", -1.0)
                    .let { if (it.isNaN() || it.isInfinite()) -1.0 else it },
                netAssets = d("netAssets"),
                yieldPct = d("yieldPct"),
                ytdReturnPct = d("ytdReturnPct"),
                oneYearPct = d("oneYearPct"),
                threeYearAnnualPct = d("threeYearAnnualPct"),
                fiveYearAnnualPct = d("fiveYearAnnualPct"),
                dollarVolume = d("dollarVolume"),
                inceptionMs = o.optLong("inceptionMs", 0L),
                threeMonthPct = d("threeMonthPct"),
                peRatio = d("pe"),
                spreadPct = o.optDouble("spreadPct", -1.0).let { if (it.isFinite()) it else -1.0 },
                stats = EtfStats.fromJson(o.optJSONObject("stats")),
                pillars = EtfPillars.fromJson(o.optJSONObject("pillars")),
                holdings = EtfHoldingsBrief.fromJson(o.optJSONObject("holdings")),
                read = o.optString("read").let { if (it == "null") "" else it },
                returnsEstimated = o.optBoolean("est", false),
                returnsAsOf = o.optString("rAsOf").let { if (it == "null") "" else it }
            )
            return if (f.isEmpty && f.dollarVolume <= 0.0 && f.inceptionMs <= 0L) null else f
        }
    }
}

/**
 * WHAT FIVE YEARS OF WEEKLY PRICES SAY ABOUT BUYING THIS FUND AND HOLDING IT (2026-12-05).
 *
 * Tj asked for "the best etfs to buy based on strongest chances of profitability if I were to
 * buy it that day and hold it". The most honest evidence there is for that sentence is the
 * fund's own record of exactly that trade: every week of the last five years taken as a
 * start date, held for one year. [profitablePct] is the share of those starts that ended up,
 * [beatCashPct] the share that beat simply holding Treasury bills over the same weeks - the
 * one the score uses, because "up" alone is a race a T-bill fund wins every time.
 *
 * Built by [com.tj.portfolio.net.EtfHistory.stats] from Yahoo's batched `spark` closes (20
 * funds per request). Those closes are PRICES: distributions are added back approximately,
 * with the fund's current trailing yield spread evenly over time. Every caller that shows
 * these numbers says so.
 *
 * Percent fields are percents (12.5 = 12.5%). Nullable fields are null when the history is
 * too short to say - a two-year-old fund has no five-year growth rate, and a zero would read
 * as "it returned nothing".
 */
data class EtfStats(
    /** Span of the history read, in years. */
    val years: Double,
    /** Annualised volatility of weekly returns. */
    val volPct: Double,
    /** Deepest fall from a running peak inside the window - negative or zero. */
    val maxDrawdownPct: Double,
    /** How far below its window high the fund is now - negative or zero. */
    val drawdownNowPct: Double,
    /** Total return from 12 months ago to 1 month ago - the standard momentum window. */
    val mom12Pct: Double? = null,
    val mom6Pct: Double? = null,
    val mom3Pct: Double? = null,
    /** How many one-year holds the window contains (one per weekly start). */
    val holds: Int = 0,
    val profitablePct: Double = 0.0,
    val beatCashPct: Double = 0.0,
    val medianPct: Double = 0.0,
    /** The 10th-percentile one-year result: nine starts in ten did better than this. */
    val p10Pct: Double = 0.0,
    /** Annualised total return computed from the prices + yield, when long enough. */
    val cagr3Pct: Double? = null,
    val cagr5Pct: Double? = null,
    /** Average T-bill yield over the window - what "cash" paid, for the risk-adjusted term. */
    val cashAvgPct: Double = 0.0,
    /** True when cash came from the T-bill series rather than the flat fallback rate. */
    val cashMeasured: Boolean = false
) {
    /** Enough one-year holds to call it a record rather than an anecdote (half a year of starts). */
    val hasHoldRecord: Boolean get() = holds >= MIN_HOLDS

    fun toJson(): JSONObject = JSONObject().apply {
        put("y", r2(years)); put("vol", r2(volPct)); put("mdd", r2(maxDrawdownPct))
        put("ddNow", r2(drawdownNowPct))
        mom12Pct?.let { put("m12", r2(it)) }
        mom6Pct?.let { put("m6", r2(it)) }
        mom3Pct?.let { put("m3", r2(it)) }
        put("holds", holds)
        put("prof", r2(profitablePct)); put("cash", r2(beatCashPct))
        put("med", r2(medianPct)); put("p10", r2(p10Pct))
        cagr3Pct?.let { put("c3", r2(it)) }
        cagr5Pct?.let { put("c5", r2(it)) }
        put("cashAvg", r2(cashAvgPct))
        if (cashMeasured) put("cashM", true)
    }

    companion object {
        const val MIN_HOLDS = 26

        private fun r2(v: Double): Double = Math.round(v * 100.0) / 100.0

        fun fromJson(o: JSONObject?): EtfStats? {
            if (o == null || !o.has("y")) return null
            fun d(k: String): Double = o.optDouble(k, 0.0).let { if (it.isFinite()) it else 0.0 }
            fun n(k: String): Double? =
                if (o.has(k)) o.optDouble(k, Double.NaN).takeIf { it.isFinite() } else null
            val years = d("y")
            if (years <= 0.0) return null
            return EtfStats(
                years = years, volPct = d("vol"), maxDrawdownPct = d("mdd"),
                drawdownNowPct = d("ddNow"), mom12Pct = n("m12"), mom6Pct = n("m6"),
                mom3Pct = n("m3"), holds = o.optInt("holds", 0).coerceAtLeast(0),
                profitablePct = d("prof"), beatCashPct = d("cash"), medianPct = d("med"),
                p10Pct = d("p10"), cagr3Pct = n("c3"), cagr5Pct = n("c5"),
                cashAvgPct = d("cashAvg"), cashMeasured = o.optBoolean("cashM", false)
            )
        }
    }
}

/**
 * THE SEVEN PARTS OF A FUND'S SCORE (2026-12-05) - see [com.tj.portfolio.net.EtfScore.deep]
 * for what each one measures and why it is weighted as it is. Points, not percents; the
 * maxima are the constants below and they add to 100.
 *
 * [holdingsChecked] separates "the holdings earned nothing" from "the holdings were never
 * looked at" - only the top of the list is checked, and a card must not print 0/8 over a
 * fund whose holdings nobody read.
 */
data class EtfPillars(
    val longRun: Double = 0.0,
    val consistency: Double = 0.0,
    val momentum: Double = 0.0,
    val riskAdjusted: Double = 0.0,
    val cost: Double = 0.0,
    val quality: Double = 0.0,
    val holdings: Double = 0.0,
    val holdingsChecked: Boolean = false,
    /** False when the score was built without price history (the screen-only fallback). */
    val withHistory: Boolean = true
) {
    val total: Double
        get() = longRun + consistency + momentum + riskAdjusted + cost + quality + holdings

    fun toJson(): JSONObject = JSONObject().apply {
        put("lr", r1(longRun)); put("cs", r1(consistency)); put("mo", r1(momentum))
        put("ra", r1(riskAdjusted)); put("co", r1(cost)); put("qu", r1(quality))
        put("ho", r1(holdings))
        if (holdingsChecked) put("hc", true)
        if (!withHistory) put("nh", true)
    }

    companion object {
        const val MAX_LONG_RUN = 20.0
        const val MAX_CONSISTENCY = 20.0
        const val MAX_MOMENTUM = 18.0
        const val MAX_RISK_ADJUSTED = 8.0
        const val MAX_COST = 14.0
        const val MAX_QUALITY = 12.0
        const val MAX_HOLDINGS = 8.0

        private fun r1(v: Double): Double = Math.round(v * 10.0) / 10.0

        fun fromJson(o: JSONObject?): EtfPillars? {
            if (o == null || !o.has("lr")) return null
            fun d(k: String): Double = o.optDouble(k, 0.0).let { if (it.isFinite()) it else 0.0 }
            return EtfPillars(
                longRun = d("lr"), consistency = d("cs"), momentum = d("mo"),
                riskAdjusted = d("ra"), cost = d("co"), quality = d("qu"), holdings = d("ho"),
                holdingsChecked = o.optBoolean("hc", false), withHistory = !o.optBoolean("nh", false)
            )
        }
    }
}

/**
 * WHAT A FUND HOLDS, IN BRIEF (2026-12-05) - the part of [FundHoldings] a ranked card and the
 * score need, persisted with the row so the card draws from the research cache alone.
 *
 * Fractions are 0..1 (Yahoo's unit). -1.0 = unknown wherever 0.0 is a real answer.
 */
data class EtfHoldingsBrief(
    val category: String = "",
    /** The fund's top holdings (up to ten), largest first. */
    val top: List<FundHolding> = emptyList(),
    /** What the listed top holdings add up to - the concentration figure. */
    val topPct: Double = 0.0,
    val topSector: String = "",
    val topSectorPct: Double = 0.0,
    val stockPct: Double = 0.0,
    val bondPct: Double = 0.0,
    val cashPct: Double = 0.0,
    val otherPct: Double = 0.0,
    /** Share of the bond book rated BBB or better. */
    val investmentGradePct: Double = -1.0,
    /** Share of the top holdings' weight analysts rate Buy or better (Yahoo's average rating). */
    val buyRatedPct: Double = -1.0,
    /** Share of the top holdings' weight trading above its own 200-day average. */
    val above200Pct: Double = -1.0
) {
    val isBondFund: Boolean get() = bondPct >= 0.6 && stockPct < 0.3
    val isEquityFund: Boolean get() = stockPct >= 0.6 || (top.isNotEmpty() && bondPct < 0.3)

    fun toJson(): JSONObject = JSONObject().apply {
        if (category.isNotBlank()) put("cat", category)
        if (top.isNotEmpty()) put("top", org.json.JSONArray().also { a ->
            top.forEach { h -> a.put(JSONObject().apply { put("s", h.symbol); put("n", h.name); put("w", h.weight) }) }
        })
        if (topPct > 0) put("topPct", topPct)
        if (topSector.isNotBlank()) { put("sec", topSector); put("secPct", topSectorPct) }
        if (stockPct > 0) put("stock", stockPct)
        if (bondPct > 0) put("bond", bondPct)
        if (cashPct > 0) put("cashPct", cashPct)
        if (otherPct > 0) put("other", otherPct)
        if (investmentGradePct >= 0) put("ig", investmentGradePct)
        if (buyRatedPct >= 0) put("buy", buyRatedPct)
        if (above200Pct >= 0) put("a200", above200Pct)
    }

    companion object {
        fun fromJson(o: JSONObject?): EtfHoldingsBrief? {
            if (o == null) return null
            fun d(k: String, def: Double = 0.0): Double =
                o.optDouble(k, def).let { if (it.isFinite()) it else def }
            val top = ArrayList<FundHolding>()
            o.optJSONArray("top")?.let { a ->
                for (i in 0 until a.length()) {
                    val e = a.optJSONObject(i) ?: continue
                    val w = e.optDouble("w", 0.0)
                    if (!w.isFinite() || w <= 0.0) continue
                    top.add(FundHolding(e.optString("s").uppercase(), e.optString("n"), w))
                }
            }
            return EtfHoldingsBrief(
                category = o.optString("cat").let { if (it == "null") "" else it },
                top = top, topPct = d("topPct"),
                topSector = o.optString("sec").let { if (it == "null") "" else it },
                topSectorPct = d("secPct"),
                stockPct = d("stock"), bondPct = d("bond"), cashPct = d("cashPct"),
                otherPct = d("other"), investmentGradePct = d("ig", -1.0),
                buyRatedPct = d("buy", -1.0), above200Pct = d("a200", -1.0)
            )
        }
    }
}

/**
 * A fund that tracks the same exposure as the card it is listed on and lost its own place to it
 * (research idea 3, 2026-09-24b) - kept with the two numbers people compare such funds by, so
 * "other ways to hold this" is a real choice (a different issuer, a broker's commission-free
 * list) and not only a ticker in a sentence. [expenseRatio] is a percent, -1.0 unknown.
 */
data class EtfAlternative(
    val symbol: String,
    val name: String = "",
    val expenseRatio: Double = -1.0,
    val fiveYearAnnualPct: Double = 0.0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("s", symbol)
        if (name.isNotBlank()) put("n", name)
        if (expenseRatio >= 0.0) put("er", expenseRatio)
        if (fiveYearAnnualPct != 0.0) put("y5", fiveYearAnnualPct)
    }

    companion object {
        fun fromJson(o: JSONObject?): EtfAlternative? {
            val sym = o?.optString("s").orEmpty().uppercase()
            if (sym.isBlank()) return null
            return EtfAlternative(
                symbol = sym,
                name = o!!.optString("n"),
                expenseRatio = o.optDouble("er", -1.0).let { if (it.isFinite()) it else -1.0 },
                fiveYearAnnualPct = o.optDouble("y5", 0.0).let { if (it.isFinite()) it else 0.0 }
            )
        }

        /** What a row itself contributes when it loses its place to another. */
        fun of(r: ResearchRow): EtfAlternative = EtfAlternative(
            r.symbol, r.name, r.etf?.expenseRatio ?: -1.0, r.etf?.fiveYearAnnualPct ?: 0.0)
    }
}

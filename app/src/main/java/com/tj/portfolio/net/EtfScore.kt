package com.tj.portfolio.net

import com.tj.portfolio.data.EtfHoldingsBrief
import com.tj.portfolio.data.EtfPillars
import com.tj.portfolio.data.EtfRow
import com.tj.portfolio.data.EtfStats
import com.tj.portfolio.util.Fmt
import java.util.Locale
import kotlin.math.ln
import kotlin.math.max

/**
 * HOW THE APP RANKS A FUND (Round 63) - pure arithmetic, no network, no clock, no model.
 *
 * The same contract as [ResearchScore], and for the same three reasons: it is testable, it
 * shows its work in the user's own language, and a missing input scores zero for its
 * component rather than being guessed at.
 *
 * ---- WHY THESE FACTORS AND NOT OTHERS
 *
 * A fund is not a company, so none of the equity scorers apply. What every serious "how to
 * choose an ETF" checklist agrees on - State Street's and Schwab's both, and they are written
 * by people who sell the things - is cost, size, liquidity, tracking and long-run return. So:
 *
 *   * **Long-run return, weighted toward the long run (0-34).** Five-year annualised NAV
 *     return carries 14 of those points, three-year 10, and year-to-date 4; a fund is scored
 *     on the horizons it actually publishes, as a weighted average of them, provided it has at
 *     least a three-year record. That floor is the single most important guard in the file:
 *     rank on a trailing year and the list fills with whatever sector happened to run, which
 *     is the classic way retail money arrives at the top.
 *
 *     THE 52-WEEK FIGURE IS SHOWN BUT NOT SCORED. It is a price change, not a total return
 *     (see the note at its use), and averaging it with NAV total returns marked every income
 *     fund down by its own yield.
 *   * **Cost (0-20).** The expense ratio is the only number in investing known in advance.
 *     Three basis points against sixty is more than half a percent a year, compounding, and
 *     it is subtracted from the return above whether the fund goes up or down.
 *   * **Size (0-16).** A fund under $50m can be closed by its issuer, which forces a sale at
 *     a time the holder did not choose and in a tax year they did not pick. Scored on a log
 *     scale because the difference between $50m and $500m matters and the difference between
 *     $50bn and $500bn does not.
 *   * **Liquidity (0-12).** Dollar volume, not share volume: the spread is paid out of
 *     dollars. Also log-scaled.
 *   * **Record length (0-8).** A five-year figure needs five years to exist. A fund launched
 *     eighteen months ago may be excellent and cannot yet have shown it.
 *   * **Trend (0-10).** Above its own 50- and 200-day averages. Small on purpose - it is the
 *     one momentum term here and it must not be able to outvote cost and returns.
 *
 * DELIBERATELY NOT SCORED: yield. A high distribution yield is not a better fund, it is a
 * different one - a bond fund and a growth fund are not competing on that axis - and adding
 * points for it would quietly rank the list by asset class. It is REPORTED on the card,
 * because it is the first thing a person wants to know, and it earns nothing.
 *
 * LEVERAGE AND INVERSE FUNDS ARE EXCLUDED, not penalised - see [isLeveragedOrInverse]. A 3x
 * fund's five-year annualised return is arithmetically enormous and says nothing about
 * whether holding it was a good idea; leaving them in would put them at the top of the list
 * every single time, which is the opposite of useful.
 */
object EtfScore {

    private val WHITESPACE = Regex("\\s+")

    /** Linear ramp: 0 at [lo], [maxPoints] at [hi], clamped both ends. */
    internal fun ramp(v: Double, lo: Double, hi: Double, maxPoints: Double): Double {
        if (v.isNaN() || !v.isFinite() || hi == lo) return 0.0
        return ((v - lo) / (hi - lo)).coerceIn(0.0, 1.0) * maxPoints
    }

    /** Log-scaled ramp, for quantities spanning orders of magnitude. */
    internal fun logRamp(v: Double, lo: Double, hi: Double, maxPoints: Double): Double {
        if (v <= 0 || hi <= lo) return 0.0
        return ramp(ln(v), ln(lo), ln(hi), maxPoints)
    }

    /**
     * A leveraged or inverse fund, recognised from its NAME.
     *
     * From the name rather than from a field, because no keyless feed publishes a leverage
     * flag - but every one of these funds is required to say so on the tin, and they all do:
     * "Direxion Daily Semiconductor Bull 3X Shares", "ProShares UltraShort QQQ", "T-Rex 2X
     * Long NVIDIA". Matching on the printed name is not a heuristic here so much as reading
     * the label.
     *
     * ERRS TOWARD EXCLUDING. A plain fund wrongly excluded costs one row on a list of forty;
     * a 3x fund wrongly included takes the top of that list with a number that is not
     * comparable to anything else on it.
     */
    internal fun isLeveragedOrInverse(name: String, symbol: String): Boolean {
        val n = " " + name.lowercase()
            .replace('-', ' ').replace('/', ' ').replace(",", " ") + " "
        val s = symbol.uppercase()

        // ---- 1. AN EXPLICIT MULTIPLE. Unambiguous wherever it appears, and it catches the
        // great majority of these funds on its own: "Bull 3X Shares", "UltraPro", "2x Short",
        // "T-Rex 2X Long", "-1x".
        val multiples = listOf(
            " 2x ", " 3x ", " 4x ", " 1.5x ", " 1x ", " -1x ", " -2x ", " -3x ",
            "2x shares", "3x shares", " ultrapro ", " leveraged ", " double ", " triple "
        )
        if (multiples.any { n.contains(it) }) return true
        if (s.endsWith("3X") || s.endsWith("2X")) return true

        // ---- 2. WORDS THAT ONLY EVER MEAN INVERSE.
        if (n.contains(" inverse ") || n.contains(" bear ")) return true
        if (n.contains(" daily ") && n.contains(" bull ")) return true

        // ---- 3. "SHORT", WHICH IS THE HARD ONE.
        //
        // "ProShares Short QQQ" is an inverse fund. "iShares Short Treasury Bond ETF" is a
        // perfectly ordinary bond fund, and so are "PIMCO Enhanced Short Maturity",
        // "Vanguard Short-Term Bond" and "iShares Ultra Short-Term Bond" - which contains
        // BOTH of the words this function used to exclude on. Getting this wrong is not
        // cosmetic: short-duration bond funds are among the most widely held ETFs there are,
        // and dropping every one of them would leave the list unable to contain the safe half
        // of a portfolio.
        //
        // The distinguisher is what the word is short OF. An inverse fund is short an INDEX
        // or a STOCK ("Short QQQ", "Short 20+ Year Treasury"); a bond fund is short in
        // DURATION, and the word that follows says so. So the test is the next word, and
        // anything not in that list is treated as inverse - the safe direction, since a fund
        // wrongly excluded costs one row and a 3x fund wrongly included takes the top of the
        // list.
        val duration = setOf(
            "term", "terms", "duration", "maturity", "maturities",
            "treasury", "treasuries", "bond", "bonds", "government", "govt",
            "corporate", "credit", "municipal", "muni", "income", "aggregate",
            "tips", "securities", "debt", "yield"
        )
        val words = n.trim().split(WHITESPACE)
        for (i in words.indices) {
            val w = words[i]
            if (w != "short" && w != "ultrashort") continue
            val next = words.getOrNull(i + 1)
            if (next == null || next !in duration) return true
        }

        // ---- 4. "ULTRA" ON ITS OWN is ProShares' 2x prefix ("Ultra QQQ", "Ultra S&P500").
        // Every one is looked at, whatever "short" meant above (F15): "Ultra VIX Short-Term Futures"
        // is a 1.5x fund that passed as a bond fund. "Ultra Short-Term Bond" is the one exception.
        return words.indices.any { words[it] == "ultra" && words.getOrNull(it + 1) != "short" }
    }

    /**
     * SCORE ONE FUND, 0-100, with the reasons behind it.
     *
     * [confidence] is the share of the six factors this row actually carried. The caller uses
     * it to drop rows scored mostly on absent data - a fund that published nothing but a
     * price would otherwise sit at a low score with no way to tell "genuinely poor" from
     * "nothing known".
     */
    fun best(r: EtfRow): ResearchScore.Scored {
        val why = ArrayList<String>()
        var s = 0.0
        var have = 0
        var want = 0

        // --- long-run return, weighted toward the long run (0-34)
        //
        // ---- WHAT FEEDS THIS NOW (2026-12-05b). Yahoo's screens publish no trailing 3y/5y
        // return - the `annualReturnNavY3`/`Y5` fields this block used to read are single
        // CALENDAR years (2023, 2021), see [EtfScreener.rowOf] - so on the screen stage, the
        // only caller in the app, every row arrives without them and is scored on the same
        // footing: the trailing year's total return (the 52-week price change plus the
        // fund's yield) and YTD. The 3y/5y path below stays for any row that DOES carry
        // genuine trailing figures; a population never mixes the two, because the screen
        // rows all come from the same two feeds.
        want++
        val hasLong = r.fiveYearAnnualPct != 0.0 || r.threeYearAnnualPct != 0.0
        // A PRICE change plus the yield is the trailing year's total return to within the
        // year's change in payout - the same correction [EtfHistory.stats] applies.
        val oneYearTotal = if (r.oneYearPct != 0.0 && r.oneYearPct.isFinite())
            r.oneYearPct + r.yieldPct.coerceIn(0.0, 12.0) else null
        // ---- `oneYearPct` NO LONGER OPENS THIS BLOCK (Round 66 audit, ETF-6).
        //
        // It used to, from when the 52-week price change was still scored. Round 66 stopped
        // scoring it - see the note below - but left it in this gate, so a fund publishing
        // NOTHING but a 52-week price change was recorded as having carried the return
        // factor while earning none of its 34 points. `confidence` is the share of factors
        // carried, and the caller drops rows below [MIN_ETF_CONFIDENCE] precisely to avoid
        // ranking funds on absent data - so the one row with no scored return data at all
        // was the one row that could reach confidence 100 without any.
        if (hasLong || oneYearTotal != null || r.ytdReturnPct != 0.0) {
            have++
            // 5Y annualised: 0 points at 0%/yr, full at 20%/yr. 20 is roughly double the
            // long-run return of the US market, so a fund only tops this out by having
            // genuinely doubled it over five years.
            var earned = 0.0
            var possible = 0.0
            if (r.fiveYearAnnualPct != 0.0) {
                earned += ramp(r.fiveYearAnnualPct, 0.0, 20.0, 14.0); possible += 14.0
            }
            if (r.threeYearAnnualPct != 0.0) {
                earned += ramp(r.threeYearAnnualPct, 0.0, 20.0, 10.0); possible += 10.0
            }
            // ---- THE ONE-YEAR FIGURE IS NOT SCORED (Round 66 audit, E5).
            //
            // THE BUG THIS FIXES. `oneYearPct` is `fiftyTwoWeekChangePercent` - a PRICE change
            // with dividends excluded - while every other horizon here is a NAV TOTAL return.
            // Scoring them together marked every income fund down by its own yield: a
            // 4.5%-yielding short-Treasury fund whose price is flat returned about +4.5% and
            // scored as if it had returned -0.3%, on a list whose stated weighting is total
            // return, in a universe three of whose ten pages are the bond screen.
            //
            // The figure is still SHOWN, because it is real and a reader wants it - but it is
            // labelled as a price change on the card and it earns nothing. The remaining
            // horizons are all total returns, so the weighted average above is now comparing
            // like with like.

            // ---- YOUTH IS PENALISED ONCE, NOT TWICE (Round 66).
            //
            // THE BUG THIS FIXES. The four terms were simply added, so a fund with no
            // five-year figure lost those 14 points outright - and then lost points AGAIN on
            // the record-length factor below, which exists precisely to say "too young to
            // have shown it". A four-year-old fund that had beaten the market every one of
            // those four years could not place, and the reason lines gave no hint why.
            //
            // Scored on the record it HAS, so long as that record is at least three years.
            // The three-year floor is the whole guard against the classic failure of ranking
            // funds on trailing return: a fund eighteen months old with one hot year would
            // otherwise normalise its way to full marks on the strength of that year, which
            // is exactly how retail money arrives at the top of a sector. Below the floor the
            // terms are added raw, so such a fund keeps its points and still cannot reach the
            // top of a list that is weighted toward the long run.
            //
            // GATED ON THE RECORD, NOT ON THE WEIGHT SUM (Round 66 audit, E4). The first
            // version tested `possible >= 20.0`, which is only reachable as 3Y+1Y+YTD or with
            // a 5Y term - so a fund WITH a full three-year record still fell off the
            // normalised path whenever one short-run figure happened to be missing, and was
            // capped at 16 of the 34 return points. Worse, it was non-monotonic: the same fund
            // reporting a near-worthless YTD of +0.5% crossed the threshold and gained eleven
            // points for a figure that earned almost none of them.
            //
            // ---- AND THE NORMALISED SET IS THE TWO ANNUALISED HORIZONS, NOTHING ELSE
            // (Round 66 audit, ETF-1 / ETF-5).
            //
            // THE BUG THIS FIXES, and it is the third time this rescaling has bitten. YTD was
            // inside `earned`/`possible` too, and `0.0` is this feed's sentinel for "Yahoo did
            // not publish it" - every return field is parsed with `optDouble(key, 0.0)`. So a
            // fund whose YTD was absent OR genuinely flat had its weakest horizon dropped from
            // the average, and because the average rescales what is left up to the full 34,
            // DROPPING A WEAK TERM RAISED THE SCORE.
            //
            // Two funds identical at +12%/yr over both 3y and 5y: the one reporting +3.0% YTD
            // scored 14.88 x 34/28 = 18.07, the one reporting nothing scored 14.4 x 34/24 =
            // 20.40. The break-even was +15% YTD - so every fund with a year worse than that,
            // which is most of them, was beaten by the same fund with the figure missing. On a
            // list built to tell TJ which funds to buy, the ranking preferred incomplete data.
            //
            // The same rescaling did a second thing (ETF-5): `ramp` floors a NEGATIVE long-run
            // return at zero points while `possible` still counts its full weight, so for a
            // fund that has LOST money over three years the only surviving term was the hot
            // trailing year - amplified 2.43x. A fund down 1.5%/yr over 3y with a +38% YTD
            // outscored a fund up 6%/yr over 3y with a +4% YTD. That is precisely the failure
            // the three-year floor exists to prevent, arriving through the back door.
            //
            // The fix is to normalise only over terms that measure the SAME THING. 5y and 3y
            // are annualised NAV total returns and are genuinely interchangeable weights, so
            // they are averaged and rescaled to 30. YTD is a partial-year cumulative figure -
            // a different quantity on a different clock - so it is added separately, capped at
            // 4, exactly as cost and size are. A missing YTD now costs a fund up to 4 points
            // and can never gain it any, which is the only monotonic answer.
            val hasLongRecord = r.threeYearAnnualPct != 0.0 || r.fiveYearAnnualPct != 0.0
            s += if (hasLongRecord && possible > 0.0) earned * 30.0 / possible else earned
            // ---- NO LONG RECORD: THE TRAILING YEAR, AT ABOUT HALF THE WEIGHT (2026-12-05b).
            // One year is momentum, not a record, so it earns at most 16 of the 30 a 3y/5y
            // record could - enough that a fund which fell 10% in a year does not reach the
            // deep stage on cost and size alone, not so much that one hot year buys its way
            // in. -10% earns nothing, +25% earns everything; total return, so a flat-priced
            // 4%-yield bond fund is not marked down by its own coupon.
            if (!hasLongRecord && oneYearTotal != null) s += ramp(oneYearTotal, -10.0, 25.0, 16.0)
            if (r.ytdReturnPct != 0.0) s += ramp(r.ytdReturnPct, 0.0, 25.0, 4.0)

            // ONE LINE, NOT FOUR. The card shows up to six reasons and four separate return
            // lines would crowd out cost and size, which are the ones a person cannot look up
            // as easily.
            val parts = ArrayList<String>(4)
            if (r.fiveYearAnnualPct != 0.0) parts.add("${Fmt.pct(r.fiveYearAnnualPct)}/yr over 5y")
            if (r.threeYearAnnualPct != 0.0) parts.add("${Fmt.pct(r.threeYearAnnualPct)}/yr over 3y")
            if (r.oneYearPct != 0.0) parts.add(
                "${Fmt.pct(r.oneYearPct)} over 1y in price" +
                    if (r.yieldPct > 0.05 && oneYearTotal != null)
                        " (about ${Fmt.pct(oneYearTotal)} with its ${Fmt.pct(r.yieldPct)} yield)" else ""
            )
            if (r.ytdReturnPct != 0.0) parts.add("${Fmt.pct(r.ytdReturnPct)} YTD")
            if (parts.isNotEmpty()) why.add("Returned " + parts.joinToString(", "))
        }

        // --- cost (0-20)
        want++
        // ---- `>= 0.0`, BECAUSE FREE IS A PRICE (Round 66 audit, ETF-6).
        //
        // THE BUG THIS FIXES. This read `> 0.0`, which meant a fund charging 0.00% was treated
        // as a fund whose expense ratio Yahoo had not published: it forfeited all 20 cost
        // points and took a confidence penalty on top, landing on the same score as the same
        // fund charging 0.85% and closer to being dropped by [MIN_ETF_CONFIDENCE] than the
        // expensive one. Zero-fee funds are not hypothetical - BNY Mellon's BKLC and BKAG have
        // charged nothing since 2020 and are both in Yahoo's US ETF screen - and on a list
        // whose single strongest term is cost, the cheapest funds in existence were the ones
        // it could not see. [EtfScreener.parse] now parses the field with a -1.0 default so
        // "absent" and "free" are different numbers.
        if (r.expenseRatio >= 0.0) {
            have++
            // Full marks at or below 5bp, nothing at or above 75bp. Both ends are real: 3bp
            // is what the cheapest broad index funds charge and 75bp is where thematic funds
            // start; between them the ramp is linear because the drag is.
            s += ramp(-r.expenseRatio, -0.75, -0.05, 20.0)
            val hundred = 10_000.0 * r.expenseRatio / 100.0
            why.add(
                "Costs ${Fmt.pct(r.expenseRatio)} a year - " +
                    "${Fmt.usd(hundred)} a year on every \$10,000 held"
            )
        }

        // --- size (0-16)
        want++
        if (r.netAssets > 0.0) {
            have++
            s += logRamp(r.netAssets, 5e7, 5e10, 16.0)
            why.add("${Fmt.compactMoney(r.netAssets)} under management")
            if (r.netAssets < 1e8) why.add(
                "Small fund - under \$100m, closure risk is real: an issuer shutting it down " +
                    "forces a sale in a tax year you did not choose"
            )
        }

        // --- liquidity (0-12)
        want++
        if (r.dollarVolume > 0.0) {
            have++
            s += logRamp(r.dollarVolume, 1e5, 1e8, 12.0)
            if (r.dollarVolume < 1e6) why.add(
                "Thinly traded - about ${Fmt.compactMoney(r.dollarVolume)} changes hands on " +
                    "an average day, so the spread is a real cost"
            )
        }

        // --- how long it has existed (0-8)
        want++
        val age = r.ageYears
        if (age >= 0) {
            have++
            s += ramp(age, 1.0, 5.0, 8.0)
            if (age < 3.0) why.add(
                "Only ${Fmt.oneDp(age)} years old - too young for a three-year record to mean much"
            )
        }

        // --- trend (0-10)
        want++
        if (r.price > 0 && r.fiftyDayAvg > 0 && r.twoHundredDayAvg > 0) {
            have++
            val above50 = r.price > r.fiftyDayAvg
            val above200 = r.price > r.twoHundredDayAvg
            if (above50) s += 5.0
            if (above200) s += 5.0
            if (above50 && above200) why.add("Trading above both its 50- and 200-day averages")
            else if (!above50 && !above200) why.add("Below both its 50- and 200-day averages")
        }

        if (r.offHighPct >= 0 && r.offHighPct > 15.0) {
            why.add("${Fmt.pct(r.offHighPct)} below its own 52-week high")
        }
        if (r.yieldPct > 0.5) {
            // Reported, never scored - see the note at the top of this file.
            why.add("Pays ${Fmt.pct(r.yieldPct)} in distributions")
        }
        if (r.lists.isNotEmpty()) {
            why.add("Found in " + r.lists.joinToString(", ") { EtfScreener.label(it) })
        }

        return ResearchScore.Scored(
            score = s.coerceIn(0.0, 100.0).toInt(),
            reasons = why,
            confidence = if (want <= 0) 0 else (have * 100 / max(1, want)).coerceIn(0, 100)
        )
    }

    // ========================================================================= DEEP (2026-12-05)

    /**
     * What [deep] returns: the 0-100 score, the evidence behind it, how much of the evidence
     * was actually available, the seven parts, and a one-line read of the fund.
     */
    data class Deep(
        val score: Int,
        val reasons: List<String>,
        val confidence: Int,
        val pillars: EtfPillars,
        val read: String,
        /** The 5y/3y blend the score used, percent a year; null = no long record at all. */
        val longRunPct: Double?,
        /** True when part of that blend was computed from prices + yield, not published NAV. */
        val returnsEstimated: Boolean,
        /** The 3y/5y figures as used (published, else computed) - 0.0 = none. */
        val threeYearPct: Double,
        val fiveYearPct: Double
    )

    /**
     * "THE BEST ETF TO BUY TODAY AND HOLD" (2026-12-05), as arithmetic.
     *
     * Tj's brief: rank by the strongest chance that buying today and holding is profitable,
     * using whatever criteria make the strongest case - prior performance, diversification,
     * types and strength of holdings, trends. [best] above answers a narrower question (a
     * good fund on paper: cheap, big, a good five-year number) and is kept as the screen
     * stage. This is the ranking. Seven parts, maxima in [EtfPillars], adding to 100:
     *
     *  * **Long-run return (20)** - 0.6 x 5y + 0.4 x 3y annualised total return, 0 at 0%/yr,
     *    full at 16%/yr. Published NAV figures when the screen carries them, otherwise the
     *    figure [EtfHistory] computed (flagged estimated).
     *  * **Consistency (20)** - the question asked, answered from the fund's own record: of
     *    every week in five years you could have bought it, the share of one-year holds that
     *    BEAT CASH (10), how bad the worst tenth of those years were (6), and the deepest fall
     *    (4). "Beat cash", not "made money": a T-bill fund makes money every single year and
     *    would otherwise top a buy-and-hold list on certainty alone. Needs [EtfStats.MIN_HOLDS].
     *  * **Momentum and trend (18)** - the 12-1 month return (6) and 6 months (4), the two
     *    windows with the best-documented persistence; above the 200-day (3) and 50-day (2)
     *    averages, the 50 above the 200 (1), and within reach of its 52-week high (2).
     *  * **Risk-adjusted (8)** - return over cash per unit of volatility, a Sharpe ratio on
     *    the long-run figure. Volatility is floored at 3% so a T-bill fund's tiny wobble
     *    cannot turn a rounding error into full marks.
     *  * **Cost (14)** - the one number known in advance; full at 5bp, nothing at 75bp.
     *  * **Fund quality (12)** - assets (6, closure risk), tradability (4: the better of the
     *    quoted spread and dollar volume, so a stale after-hours quote cannot sink a fund
     *    that trades a billion a day), and age (2).
     *  * **Holdings (8)** - only for funds whose holdings were read. Equity: how concentrated
     *    the top ten are (3), the biggest sector (1), the share of the top holdings analysts
     *    rate Buy (2) and trading above their own 200-day (2). Bonds: diversified or
     *    government-grade (3) and the investment-grade share (5). A single-commodity fund has
     *    nothing to diversify and earns nothing here.
     *
     * MISSING DATA NEVER RAISES A SCORE: an absent input earns 0 for its part, and
     * [Deep.confidence] says how much was present. Yield is still reported, never scored -
     * see the file header.
     */
    fun deep(r: EtfRow, st: EtfStats?, h: EtfHoldingsBrief?): Deep {
        val why = ArrayList<String>()
        var have = 0
        val want = 5

        // ---- 1. LONG-RUN RETURN
        val nav5 = r.fiveYearAnnualPct.takeIf { it != 0.0 && it.isFinite() }
        val nav3 = r.threeYearAnnualPct.takeIf { it != 0.0 && it.isFinite() }
        val c5 = nav5 ?: st?.cagr5Pct
        val c3 = nav3 ?: st?.cagr3Pct
        val estimated = (nav5 == null && c5 != null) || (nav3 == null && c3 != null)
        val longRun = when {
            c5 != null && c3 != null -> 0.6 * c5 + 0.4 * c3
            c5 != null -> c5
            c3 != null -> c3
            else -> null
        }
        val longRunPts = longRun?.let { ramp(it, 0.0, 16.0, EtfPillars.MAX_LONG_RUN) } ?: 0.0
        if (longRun != null) have++

        // ---- 2. CONSISTENCY - the one-year-hold record
        val hold = st?.takeIf { it.hasHoldRecord }
        val consPts = if (hold == null) 0.0 else
            ramp(hold.beatCashPct, 45.0, 90.0, 10.0) +
                ramp(hold.p10Pct, -25.0, 3.0, 6.0) +
                ramp(hold.maxDrawdownPct, -50.0, -8.0, 4.0)
        if (hold != null) have++

        // ---- 3. MOMENTUM AND TREND
        var momPts = 0.0
        var momHave = false
        val m12 = st?.mom12Pct ?: r.oneYearPct.takeIf { it != 0.0 && it.isFinite() }
        if (m12 != null) { momPts += ramp(m12, -10.0, 25.0, 6.0); momHave = true }
        val m6 = st?.mom6Pct
        if (m6 != null) {
            momPts += ramp(m6, -8.0, 15.0, 4.0); momHave = true
        } else r.threeMonthPct.takeIf { it != 0.0 && it.isFinite() }?.let {
            // Three months against half the six-month range - the nearest published stand-in.
            momPts += ramp(it, -4.0, 7.5, 4.0); momHave = true
        }
        val above200 = r.price > 0 && r.twoHundredDayAvg > 0 && r.price > r.twoHundredDayAvg
        val above50 = r.price > 0 && r.fiftyDayAvg > 0 && r.price > r.fiftyDayAvg
        if (r.price > 0 && r.twoHundredDayAvg > 0) { momHave = true; if (above200) momPts += 3.0 }
        if (r.price > 0 && r.fiftyDayAvg > 0) { momHave = true; if (above50) momPts += 2.0 }
        if (r.fiftyDayAvg > 0 && r.twoHundredDayAvg > 0 && r.fiftyDayAvg > r.twoHundredDayAvg) momPts += 1.0
        val offHigh = if (r.offHighPct >= 0) r.offHighPct else st?.drawdownNowPct?.let { -it }
        if (offHigh != null) momPts += ramp(-offHigh, -20.0, -2.0, 2.0)
        if (momHave) have++

        // ---- 4. RISK-ADJUSTED
        val raPts = if (st != null && st.volPct > 0.0 && longRun != null) {
            ramp((longRun - st.cashAvgPct) / max(st.volPct, 3.0), 0.0, 1.0, EtfPillars.MAX_RISK_ADJUSTED)
        } else 0.0

        // ---- 5. COST
        val costPts = if (r.expenseRatio >= 0.0) {
            have++
            ramp(-r.expenseRatio, -0.75, -0.05, EtfPillars.MAX_COST)
        } else 0.0

        // ---- 6. FUND QUALITY
        var qualPts = 0.0
        if (r.netAssets > 0.0) { have++; qualPts += logRamp(r.netAssets, 5e7, 5e10, 6.0) }
        val spreadPts = if (r.spreadPct >= 0.0) ramp(-r.spreadPct, -0.40, -0.02, 4.0) else 0.0
        val dollarPts = if (r.dollarVolume > 0.0) logRamp(r.dollarVolume, 1e5, 1e8, 4.0) else 0.0
        qualPts += max(spreadPts, dollarPts)
        val age = r.ageYears
        qualPts += when {
            age >= 0 -> ramp(age, 1.0, 5.0, 2.0)
            st != null -> ramp(st.years, 1.0, 5.0, 2.0)   // the record itself proves the age
            else -> 0.0
        }

        // ---- 7. HOLDINGS
        var holdPts = 0.0
        if (h != null) {
            when {
                h.isBondFund -> {
                    holdPts += if (h.investmentGradePct >= 0.95) 3.0     // same issuer, no credit risk
                    else if (h.topPct > 0) ramp(-h.topPct, -0.70, -0.20, 3.0) else 0.0
                    if (h.investmentGradePct >= 0) holdPts += ramp(h.investmentGradePct, 0.3, 0.9, 5.0)
                }
                h.isEquityFund -> {
                    if (h.topPct > 0) holdPts += ramp(-h.topPct, -0.70, -0.20, 3.0)
                    if (h.topSectorPct > 0) holdPts += ramp(-h.topSectorPct, -0.85, -0.35, 1.0)
                    if (h.buyRatedPct >= 0) holdPts += ramp(h.buyRatedPct, 0.3, 0.8, 2.0)
                    if (h.above200Pct >= 0) holdPts += ramp(h.above200Pct, 0.3, 0.8, 2.0)
                }
                else -> {}
            }
        }

        val pillars = EtfPillars(
            longRun = longRunPts, consistency = consPts, momentum = momPts.coerceAtMost(EtfPillars.MAX_MOMENTUM),
            riskAdjusted = raPts, cost = costPts, quality = qualPts.coerceAtMost(EtfPillars.MAX_QUALITY),
            holdings = holdPts.coerceAtMost(EtfPillars.MAX_HOLDINGS),
            holdingsChecked = h != null, withHistory = st != null
        )

        // ---- THE EVIDENCE, most decisive first. The card shows the parts separately; these
        // lines are what a person reads to agree or disagree with them.
        if (hold != null) {
            why.add(
                "1-year holds, any week of the last ${Fmt.oneDp(hold.years)}y: profitable " +
                    "${p0(hold.profitablePct)}, beat cash ${p0(hold.beatCashPct)} · median " +
                    "${sp(hold.medianPct)}, worst tenth ${sp(hold.p10Pct)}"
            )
        }
        run {
            val parts = ArrayList<String>(4)
            if (c5 != null) parts.add("${sp(c5)}/yr over 5y")
            if (c3 != null) parts.add("${sp(c3)}/yr over 3y")
            if (r.ytdReturnPct != 0.0) parts.add("${sp(r.ytdReturnPct)} YTD")
            if (parts.isNotEmpty()) why.add(
                "Returned " + parts.joinToString(", ") +
                    if (estimated) " (estimated from prices + current yield)" else ""
            )
        }
        run {
            val parts = ArrayList<String>(4)
            st?.mom12Pct?.let { parts.add("${sp(it)} over 12-1 months") }
                ?: r.oneYearPct.takeIf { it != 0.0 }?.let { parts.add("${sp(it)} over 1y in price") }
            st?.mom6Pct?.let { parts.add("${sp(it)} over 6 months") }
                ?: r.threeMonthPct.takeIf { it != 0.0 }?.let { parts.add("${sp(it)} over 3 months") }
            val trend = when {
                r.twoHundredDayAvg <= 0 || r.fiftyDayAvg <= 0 -> null
                above50 && above200 -> "above its 50- and 200-day averages"
                !above50 && !above200 -> "below its 50- and 200-day averages"
                above200 -> "above its 200-day, below its 50-day"
                else -> "above its 50-day, below its 200-day"
            }
            trend?.let { parts.add(it) }
            if (parts.isNotEmpty()) why.add("Momentum: " + parts.joinToString(", "))
        }
        if (st != null) {
            why.add(
                "Volatility ${p1(st.volPct)}/yr · worst fall ${p1(st.maxDrawdownPct)} · " +
                    if (st.drawdownNowPct > -1.0) "at its high" else "now ${p1(-st.drawdownNowPct)} below its high"
            )
        }
        if (r.expenseRatio >= 0.0) {
            val perTenK = 10_000.0 * r.expenseRatio / 100.0
            why.add("Costs ${Fmt.pct(r.expenseRatio)} a year - ${Fmt.usd(perTenK)} a year on every \$10,000 held")
        }
        if (r.netAssets > 0.0) {
            why.add(
                "${Fmt.compactMoney(r.netAssets)} under management" +
                    if (r.spreadPct >= 0.0) " · spread ${String.format(Locale.US, "%.2f%%", r.spreadPct)}" else ""
            )
            if (r.netAssets < 1e8) why.add(
                "Small fund - under \$100m, closure risk is real: an issuer shutting it down " +
                    "forces a sale in a tax year you did not choose"
            )
        }
        if (h != null) holdingsLine(h)?.let { why.add(it) }
        if (age in 0.0..3.0) why.add("Only ${Fmt.oneDp(age)} years old - a short record proves less")
        if (r.yieldPct > 0.5) why.add("Pays ${Fmt.pct(r.yieldPct)} in distributions")
        if (r.lists.isNotEmpty()) why.add("Found in " + r.lists.joinToString(", ") { EtfScreener.label(it) })

        // ---- THE ONE-LINE READ
        val bits = ArrayList<String>(5)
        when {
            costPts >= 12.5 -> bits.add("very cheap")
            costPts >= 10.0 -> bits.add("cheap")
            r.expenseRatio >= 0.5 -> bits.add("pricey")
        }
        if (hold != null) {
            if (consPts >= 15.0) bits.add("steady") else if (consPts <= 7.0) bits.add("bumpy record")
        }
        if (longRun != null) {
            if (longRunPts >= 15.0) bits.add("strong long-run returns")
            else if (longRunPts <= 5.0) bits.add("weak long-run returns")
        }
        if (momHave) {
            if (momPts >= 13.0) bits.add("in an uptrend") else if (momPts <= 6.0) bits.add("in a downtrend")
        }
        if (st != null && st.volPct >= 25.0) bits.add("volatile")
        if (r.netAssets in 1.0..1e8) bits.add("small")
        val read = bits.take(4).joinToString(", ").replaceFirstChar { it.uppercase() }

        return Deep(
            score = pillars.total.coerceIn(0.0, 100.0).toInt(),
            reasons = why,
            confidence = (have * 100 / want).coerceIn(0, 100),
            pillars = pillars,
            read = read,
            longRunPct = longRun,
            returnsEstimated = estimated,
            threeYearPct = c3 ?: 0.0,
            fiveYearPct = c5 ?: 0.0
        )
    }

    /** One line on what the fund holds, or null when there is nothing worth saying. */
    internal fun holdingsLine(h: EtfHoldingsBrief): String? {
        val parts = ArrayList<String>(4)
        if (h.isBondFund) {
            parts.add("Bonds ${p0(h.bondPct * 100)}")
            if (h.investmentGradePct >= 0) parts.add("${p0(h.investmentGradePct * 100)} investment grade")
            if (h.topPct > 0) parts.add("top 10 = ${p0(h.topPct * 100)}")
        } else {
            if (h.topPct > 0) parts.add("Top 10 = ${p0(h.topPct * 100)} of the fund")
            if (h.topSector.isNotBlank() && h.topSectorPct > 0) {
                parts.add("biggest sector ${h.topSector} ${p0(h.topSectorPct * 100)}")
            }
            if (h.buyRatedPct >= 0) parts.add("${p0(h.buyRatedPct * 100)} of it rated Buy by analysts")
            if (h.above200Pct >= 0) parts.add("${p0(h.above200Pct * 100)} above their 200-day")
        }
        return if (parts.isEmpty()) null else parts.joinToString(" · ")
    }

    /**
     * WHAT THE TOP HOLDINGS SAY (2026-12-05): from one batched quote of the stocks a fund's
     * top ten are, the share of that weight analysts rate Buy or better and the share trading
     * above its own 200-day average. Weighted by the holding's weight in the fund, over the
     * holdings that were quoted - the rest are unknown, not bad. -1.0 = nothing was quoted.
     *
     * Yahoo's `averageAnalystRating` reads "1.8 - Buy" on a 1 (Strong Buy) to 5 (Sell) scale;
     * 2.5 and under is Buy or better.
     */
    internal fun holdingStrength(
        top: List<com.tj.portfolio.data.FundHolding>,
        quotes: Map<String, org.json.JSONObject>
    ): Pair<Double, Double> {
        var ratedW = 0.0; var buyW = 0.0
        var trendW = 0.0; var aboveW = 0.0
        for (hd in top) {
            val q = quotes[hd.symbol.uppercase()] ?: continue
            if (hd.weight <= 0.0) continue
            val rating = q.optString("averageAnalystRating").trim().substringBefore(' ').toDoubleOrNull()
            if (rating != null && rating in 1.0..5.0) {
                ratedW += hd.weight
                if (rating <= 2.5) buyW += hd.weight
            }
            val px = q.optDouble("regularMarketPrice", Double.NaN)
            val ma = q.optDouble("twoHundredDayAverage", Double.NaN)
            if (px.isFinite() && ma.isFinite() && px > 0 && ma > 0) {
                trendW += hd.weight
                if (px > ma) aboveW += hd.weight
            }
        }
        return Pair(
            if (ratedW > 0.0) (buyW / ratedW).coerceIn(0.0, 1.0) else -1.0,
            if (trendW > 0.0) (aboveW / trendW).coerceIn(0.0, 1.0) else -1.0
        )
    }

    /** The brief a card and the score need, from a fund's full holdings + quoted top holdings. */
    fun brief(f: com.tj.portfolio.data.FundHoldings, quotes: Map<String, org.json.JSONObject>): EtfHoldingsBrief {
        val top = f.holdings.sortedByDescending { it.weight }.take(10)
        val (buy, above) = holdingStrength(top, quotes)
        val sector = f.sectors.maxByOrNull { it.weight }
        return EtfHoldingsBrief(
            category = f.category,
            top = top,
            topPct = top.sumOf { it.weight }.coerceIn(0.0, 1.0),
            topSector = sector?.sector.orEmpty(),
            topSectorPct = sector?.weight ?: 0.0,
            stockPct = f.stockPct, bondPct = f.bondPct, cashPct = f.cashPct, otherPct = f.otherPct,
            investmentGradePct = f.investmentGradePct,
            buyRatedPct = buy, above200Pct = above
        )
    }

    private fun sp(v: Double): String = (if (v >= 0) "+" else "") + String.format(Locale.US, "%.1f%%", v)
    private fun p1(v: Double): String = String.format(Locale.US, "%.1f%%", v)
    private fun p0(v: Double): String = String.format(Locale.US, "%.0f%%", v)
}

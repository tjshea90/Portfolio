package com.tj.portfolio.net

import com.tj.portfolio.data.FundHolding
import com.tj.portfolio.data.FundHoldings
import com.tj.portfolio.data.SectorWeight
import com.tj.portfolio.util.text
import com.tj.portfolio.util.yahooNum
import org.json.JSONObject

/**
 * WHAT A FUND HOLDS, FROM YAHOO'S `topHoldings` MODULE.
 *
 * The same `quoteSummary` endpoint and the same cookie+crumb handshake `FundamentalsFeed`
 * already uses, asked for three more modules. It is deliberately its OWN file and its own
 * request rather than more modules bolted onto `FundamentalsFeed.core`, for two reasons:
 *
 *   - `topHoldings` is meaningless for an ordinary stock, and every holding of TJ's is one.
 *     Adding it to the core module list would put a module that cannot answer into every
 *     request the app makes for every symbol - and Yahoo rejects a module set with a 4xx
 *     rather than ignoring the parts it does not like, which would have risked the core
 *     numbers falling back for the sake of a tab that was not open;
 *   - it is fetched only when the Holdings tab is actually opened, on a 12-hour cache. A
 *     fund's register is republished daily at most.
 *
 * WHAT IT CANNOT DO, said plainly here and on screen. `topHoldings` returns the fund's TOP
 * holdings - ten for most funds - not its complete book. No keyless feed publishes the full
 * register of a 500-name index fund. So the parse records how many positions it actually got
 * and what share of the fund they add up to, and the screen states both rather than implying
 * the list is exhaustive. The sector split and the asset mix that come back in the same
 * response DO describe 100% of the fund, and are shown alongside for that reason.
 */
object HoldingsFeed {

    /**
     * `quoteType` is what decides whether this is a fund at all - read from the provider
     * rather than guessed from the ticker. `fundProfile` carries the category and the
     * expense ratio, which are the two things anyone asks about a fund straight after
     * "what's in it".
     *
     * `fundPerformance` (2026-12-05b) carries Morningstar's trailing total returns - the only
     * keyless source of a correct three- and five-year ANNUALISED return, since the screens'
     * `annualReturnNavY3`/`Y5` are calendar years. Same request, no extra call. Checked live:
     * a stock (AAPL) or a coin (BTC-USD) asked for it answers 200 with the module simply
     * absent, so it costs the holdings of an ordinary share nothing.
     */
    private const val MODULES = "topHoldings,fundProfile,quoteType,fundPerformance"

    /**
     * A reduced set to retry with if the full one is rejected.
     *
     * Yahoo answers an unrecognised module with a 4xx for the WHOLE request, so one module
     * going away takes the other two with it. `topHoldings` alone still answers TJ's actual
     * question; the profile is a nicety.
     */
    private const val MODULES_MINIMAL = "topHoldings,quoteType"

    suspend fun holdings(symbol: String): FundHoldings? {
        val sym = symbol.uppercase()
        var full = true
        val res = FundamentalsFeed.quoteSummary(sym, MODULES, MODULES_MINIMAL) { full = false } ?: return null
        // None of the parts asked for: not an answer, so it must not be kept as "holds nothing" (F15).
        if (MODULES.split(',').none { res.optJSONObject(it) != null }) return null
        return runCatching { parse(sym, res, full) }.getOrNull()
    }

    /** [full]: false when only [MODULES_MINIMAL] was asked, which does not ask for the returns (F15). */
    internal fun parse(symbol: String, res: JSONObject, full: Boolean = true): FundHoldings {
        val qt = res.optJSONObject("quoteType")
        val quoteType = qt?.text("quoteType").orEmpty().uppercase()
        val top = res.optJSONObject("topHoldings")
        val profile = res.optJSONObject("fundProfile")
        val trailing = trailing(res.optJSONObject("fundPerformance"))

        val holdings = ArrayList<FundHolding>()
        top?.optJSONArray("holdings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val w = num(o, "holdingPercent") ?: continue
                // A weight of zero is a row with nothing to say; a negative one is a short
                // leg the free feed does not describe well enough to draw. Neither belongs
                // on a page whose whole point is "what fraction of the fund is this".
                if (w <= 0.0) continue
                val sym = o.text("symbol").uppercase()
                val name = o.text("holdingName")
                if (sym.isBlank() && name.isBlank()) continue
                holdings.add(FundHolding(sym, name, w))
            }
        }

        val sectors = ArrayList<SectorWeight>()
        top?.optJSONArray("sectorWeightings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                // Each element is a ONE-KEY object - {"technology": {"raw": 0.31}} - rather
                // than {"name": ..., "weight": ...}. The key IS the sector name.
                val key = o.keys().asSequence().firstOrNull() ?: continue
                val w = num(o, key) ?: continue
                if (w <= 0.0) continue
                sectors.add(SectorWeight(prettySector(key), w))
            }
        }

        // ---- CREDIT QUALITY (2026-12-05). `bondRatings` is an array of one-key objects like
        // `sectorWeightings` - {"aa": {"raw": 0.727}} - across aaa/aa/a/bbb/bb/b/below_b plus
        // `us_government` (which OVERLAPS the letter grades: BND reports 51.9% government and
        // 72.7% AA) and `other`. Investment grade is the four letter grades BBB and above.
        var gradeSum = 0.0
        var igSum = 0.0
        var govSum = 0.0
        top?.optJSONArray("bondRatings")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val key = o.keys().asSequence().firstOrNull() ?: continue
                val w = num(o, key) ?: continue
                if (w <= 0.0) continue
                when (key.lowercase()) {
                    "aaa", "aa", "a", "bbb" -> { igSum += w; gradeSum += w }
                    "bb", "b", "below_b" -> gradeSum += w
                    "us_government" -> govSum += w
                    else -> {}   // "other" is unrated
                }
            }
        }
        // us_government overlaps the letter grades when both are published, so it is only
        // read when the letters are missing: a Treasury fund that lists itself as 100%
        // government and no grades is investment grade by definition, not "unknown".
        val ig = when {
            gradeSum >= 0.2 -> (igSum / gradeSum).coerceIn(0.0, 1.0)
            govSum >= 0.5 -> 1.0
            else -> -1.0
        }

        return FundHoldings(
            symbol = symbol,
            investmentGradePct = ig,
            // BOTH tests, because either alone is wrong. `quoteType` is authoritative when
            // present but Yahoo omits it on some listings; a populated `topHoldings` is
            // strong evidence on its own, since an ordinary share has no holdings at all.
            isFund = quoteType == "ETF" || quoteType == "MUTUALFUND" ||
                holdings.isNotEmpty() || sectors.isNotEmpty(),
            quoteType = quoteType,
            holdings = holdings.sortedByDescending { it.weight },
            sectors = sectors.sortedByDescending { it.weight },
            category = profile?.text("categoryName").orEmpty(),
            family = profile?.text("family").orEmpty(),
            expenseRatio = num(
                profile?.optJSONObject("feesExpensesInvestment"),
                "annualReportExpenseRatio"
            ) ?: 0.0,
            stockPct = num(top, "stockPosition") ?: 0.0,
            bondPct = num(top, "bondPosition") ?: 0.0,
            cashPct = num(top, "cashPosition") ?: 0.0,
            // "Other" is the residual and Yahoo splits it three ways; summed here so the
            // asset mix on screen adds to the whole fund rather than leaving a silent gap.
            otherPct = (num(top, "otherPosition") ?: 0.0) +
                (num(top, "preferredPosition") ?: 0.0) +
                (num(top, "convertiblePosition") ?: 0.0),
            fetched = System.currentTimeMillis(),
            return1yPct = trailing.r1,
            return3yPct = trailing.r3,
            return5yPct = trailing.r5,
            returnsAsOf = trailing.asOf,
            // Asked for, whether or not it answered - so a fund Morningstar has no record for
            // is not re-requested on every use. See [FundHoldings.performanceChecked].
            performanceChecked = full
        )
    }

    /** Morningstar's trailing returns as [parse] stores them: percent, plus the as-of day. */
    internal data class Trailing(val r1: Double?, val r3: Double?, val r5: Double?, val asOf: String)

    /**
     * `fundPerformance.trailingReturns` - fractions (`0.186` = 18.6%), the 3y and 5y figures
     * already annualised, `asOfDate` as `{"raw": <epoch s>, "fmt": "2026-12-03"}`. The NAV
     * block (`trailingReturnsNav`) fills any horizon the market-price block left out. A value
     * outside +-100%/yr is a unit or data error, not a return, and is dropped.
     */
    internal fun trailing(fp: JSONObject?): Trailing {
        if (fp == null) return Trailing(null, null, null, "")
        val mkt = fp.optJSONObject("trailingReturns")
        val nav = fp.optJSONObject("trailingReturnsNav")
        fun pct(key: String): Double? =
            (num(mkt, key) ?: num(nav, key))?.times(100.0)?.takeIf { it.isFinite() && it > -100.0 && it < 100.0 }
        fun asOf(o: JSONObject?): String? = when (val a = o?.opt("asOfDate")) {
            is JSONObject -> a.text("fmt").takeIf { it.isNotBlank() && it != "null" }
                ?: a.optLong("raw", 0L).takeIf { it > 0L }?.let { day(it) }
            is Number -> a.toLong().takeIf { it > 0L }?.let { day(it) }
            else -> null
        }
        // The NAV block's date when the market block has none - its figures may be the only
        // ones there, and a Morningstar number without its day reads as an estimate's.
        return Trailing(pct("oneYear"), pct("threeYear"), pct("fiveYear"), (asOf(mkt) ?: asOf(nav)).orEmpty())
    }

    private fun day(epochSec: Long): String =
        java.time.Instant.ofEpochSecond(epochSec).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()

    /** `consumer_cyclical` -> `Consumer cyclical`. */
    internal fun prettySector(key: String): String =
        key.replace('_', ' ').replaceFirstChar { it.uppercase() }

    /** See [com.tj.portfolio.util.yahooNum] - the shared Yahoo raw/bare/empty-object unwrap. */
    internal fun num(o: JSONObject?, key: String): Double? = o.yahooNum(key)
}

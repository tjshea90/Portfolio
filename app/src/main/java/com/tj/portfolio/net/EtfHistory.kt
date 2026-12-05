package com.tj.portfolio.net

import com.tj.portfolio.data.EtfStats
import org.json.JSONObject
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * FIVE YEARS OF WEEKLY PRICES, AND WHAT THEY SAY ABOUT BUYING TODAY AND HOLDING (2026-12-05).
 *
 * Tj asked for the funds with "the strongest chances of profitability if I were to buy it that
 * day and hold it". The screens answer "what did it return" with one number per horizon; this
 * answers the question he actually asked, from the fund's own record: of every week in the last
 * five years you could have bought it, how often was a one-year hold profitable, how often did
 * it beat simply holding T-bills, what did the typical and the bad year look like, how deep did
 * it fall, how volatile is it, and is it rising now.
 *
 * ONE FEED, BATCHED: `v7/finance/spark` returns weekly closes for up to 20 symbols per request
 * (measured: 21 or more is a 400 "needs to be less than or equal to 20"), so a 100-fund
 * candidate list is five requests, not a hundred. `^IRX` - the 13-week T-bill yield, in percent
 * - rides along in the first batch and is what "cash" means below. Without it cash falls back to
 * a flat [FALLBACK_CASH_PCT] and [EtfStats.cashMeasured] says so.
 *
 * DIVIDENDS ARE APPROXIMATED, AND THIS IS THE ONE NUMBER TO DISTRUST. Spark carries closes only
 * - no adjusted close, no distributions. A price series alone would rank every income fund as a
 * loser (SGOV's price is flat by construction; it pays its return out monthly). So the series
 * the statistics read is the price plus the fund's CURRENT trailing yield accrued continuously:
 * right on average for a fund whose payout is steady, wrong in the years its payout changed
 * (a T-bill fund paid ~0% in 2021 and ~5% in 2023). The yield is capped at [YIELD_CAP_PCT] so a
 * 60%-"yield" option-income fund, whose distributions are mostly its own capital handed back,
 * cannot manufacture a return. Every place the result is shown says it is estimated.
 */
object EtfHistory {

    /** Yahoo's own ceiling for one spark request - measured, see the KDoc. */
    const val BATCH = 20

    /** The 13-week T-bill yield, percent. What a one-year hold has to beat to be worth it. */
    const val CASH_SYMBOL = "^IRX"

    /** "Cash" when the T-bill series is unavailable - roughly its average over the last decade. */
    const val FALLBACK_CASH_PCT = 3.0

    /** See the KDoc: above this a trailing yield is mostly returned capital, not income. */
    const val YIELD_CAP_PCT = 12.0

    private const val DAY_MS = 86_400_000L
    private const val YEAR_MS = 31_557_600_000L   // 365.25 days

    /** Fewer weekly points than this (half a year) and there is nothing worth computing. */
    private const val MIN_POINTS = 26

    /** One fund's weekly closes, oldest first. Timestamps in ms. */
    class Weekly(val symbol: String, val t: LongArray, val c: DoubleArray) {
        val size: Int get() = t.size
    }

    /**
     * Weekly closes for [symbols] (and [CASH_SYMBOL], always), 20 per request, one request at
     * a time - the screens and quotes before this have just used the same Yahoo hosts, and
     * five sequential requests finish in a couple of seconds without asking for a cooldown.
     *
     * A batch no host would answer is skipped, not fatal: those funds are scored without a
     * record, and the caller decides whether too few came back to use history at all.
     */
    suspend fun fetch(
        symbols: List<String>,
        progress: ((done: Int, total: Int) -> Unit)? = null
    ): Map<String, Weekly> {
        val want = (listOf(CASH_SYMBOL) + symbols.map { it.uppercase().trim() })
            .filter { it.isNotBlank() }.distinct()
        val batches = want.chunked(BATCH)
        val out = HashMap<String, Weekly>(want.size)
        batches.forEachIndexed { i, chunk ->
            fetchBatch(chunk)?.let { out.putAll(it) }
            progress?.invoke(i + 1, batches.size)
        }
        return out
    }

    private suspend fun fetchBatch(symbols: List<String>): Map<String, Weekly>? {
        val list = symbols.joinToString(",")
        for (host in listOf("query1", "query2")) {
            val r = Http.get(
                "https://$host.finance.yahoo.com/v7/finance/spark?symbols=" +
                    MarketData.enc(list) + "&range=5y&interval=1wk",
                mapOf("Accept" to "application/json"),
                timeoutMs = 20000
            )
            // Cooldowns are per host (see EtfScreener.fetch) - a cooling query1 says nothing
            // about query2.
            if (r.throttledLocally) continue
            if (!r.ok) continue
            val parsed = runCatching { parse(r.body) }.getOrNull()
            if (parsed != null && parsed.isNotEmpty()) return parsed
        }
        return null
    }

    /**
     * The spark response, one [Weekly] per symbol that carried at least [MIN_POINTS] usable
     * closes. Split out so it can be tested against a saved response.
     *
     * Yahoo appends a "now" point to a weekly series - the latest trade, a day or two after
     * the current week's own bar and carrying the same close. Two points less than four days
     * apart are one week; the later one wins, so the last close is always the latest.
     */
    internal fun parse(body: String): Map<String, Weekly> {
        val arr = JSONObject(body).optJSONObject("spark")?.optJSONArray("result")
            ?: return emptyMap()
        val out = HashMap<String, Weekly>(arr.length())
        for (i in 0 until arr.length()) {
            val r = arr.optJSONObject(i) ?: continue
            val sym = r.optString("symbol").uppercase()
            if (sym.isBlank()) continue
            val resp = r.optJSONArray("response")?.optJSONObject(0) ?: continue
            val ts = resp.optJSONArray("timestamp") ?: continue
            val closes = resp.optJSONObject("indicators")?.optJSONArray("quote")
                ?.optJSONObject(0)?.optJSONArray("close") ?: continue
            val n = minOf(ts.length(), closes.length())
            val t = ArrayList<Long>(n)
            val c = ArrayList<Double>(n)
            for (k in 0 until n) {
                if (closes.isNull(k)) continue
                val v = closes.optDouble(k, Double.NaN)
                val sec = ts.optLong(k, 0L)
                if (!v.isFinite() || sec <= 0L) continue
                // ^IRX is a yield and can legitimately print 0.0; a fund price cannot.
                if (v < 0.0 || (v == 0.0 && sym != CASH_SYMBOL)) continue
                val ms = sec * 1000L
                if (t.isNotEmpty() && ms <= t.last()) continue          // out of order
                if (t.isNotEmpty() && ms - t.last() < 4 * DAY_MS) {     // the "now" point
                    t[t.size - 1] = ms; c[c.size - 1] = v
                    continue
                }
                t.add(ms); c.add(v)
            }
            if (t.size < MIN_POINTS) continue
            out[sym] = Weekly(sym, t.toLongArray(), c.toDoubleArray())
        }
        return out
    }

    /**
     * Compounded T-bill return between two instants, as a fraction. Each weekly yield is
     * earned for the days until the next print; outside the series the nearest yield is
     * assumed. Built once per ranking and shared by every fund.
     */
    class Cash private constructor(
        private val t: LongArray,
        /** ln(growth) accumulated from t[0] to t[k]. */
        private val cum: DoubleArray,
        private val y: DoubleArray,
        val measured: Boolean
    ) {
        fun growth(fromMs: Long, toMs: Long): Double =
            if (toMs <= fromMs) 0.0 else exp(logAt(toMs) - logAt(fromMs)) - 1.0

        /** Average annual yield over [fromMs, toMs], percent. */
        fun averagePct(fromMs: Long, toMs: Long): Double {
            if (toMs <= fromMs) return y.lastOrNull()?.times(100.0) ?: FALLBACK_CASH_PCT
            val g = growth(fromMs, toMs)
            val years = (toMs - fromMs).toDouble() / YEAR_MS
            return ((1.0 + g).pow(1.0 / years) - 1.0) * 100.0
        }

        private fun logAt(ms: Long): Double {
            if (t.size == 1) return ln(1.0 + y[0]) * (ms - t[0]).toDouble() / YEAR_MS
            if (ms <= t[0]) return -ln(1.0 + y[0]) * (t[0] - ms).toDouble() / YEAR_MS
            val last = t.size - 1
            if (ms >= t[last]) return cum[last] + ln(1.0 + y[last]) * (ms - t[last]).toDouble() / YEAR_MS
            var lo = 0
            var hi = last
            while (hi - lo > 1) {
                val mid = (lo + hi) ushr 1
                if (t[mid] <= ms) lo = mid else hi = mid
            }
            return cum[lo] + ln(1.0 + y[lo]) * (ms - t[lo]).toDouble() / YEAR_MS
        }

        companion object {
            /** From the ^IRX series, or the flat fallback when there is none. */
            fun of(irx: Weekly?): Cash {
                if (irx == null || irx.size < 2) {
                    return Cash(longArrayOf(0L), doubleArrayOf(0.0),
                        doubleArrayOf(FALLBACK_CASH_PCT / 100.0), measured = false)
                }
                val n = irx.size
                val y = DoubleArray(n) { (irx.c[it] / 100.0).coerceIn(0.0, 0.25) }
                val cum = DoubleArray(n)
                for (k in 1 until n) {
                    cum[k] = cum[k - 1] + ln(1.0 + y[k - 1]) *
                        (irx.t[k] - irx.t[k - 1]).toDouble() / YEAR_MS
                }
                return Cash(irx.t.copyOf(), cum, y, measured = true)
            }
        }
    }

    /**
     * Everything [EtfStats] holds, from one fund's weekly closes. Pure: same input, same answer.
     *
     * [yieldPct] is the fund's trailing yield (percent) - see the KDoc on dividends. Returns
     * null for a series too short to say anything (under half a year).
     */
    fun stats(w: Weekly, yieldPct: Double, cash: Cash): EtfStats? {
        if (w.size < MIN_POINTS) return null
        val t = w.t
        val n = w.size
        val first = t[0]
        val last = t[n - 1]
        val years = (last - first).toDouble() / YEAR_MS
        if (years < 0.45) return null

        // The total-return series: price plus the current yield, accrued continuously.
        val y = (if (yieldPct.isFinite()) yieldPct else 0.0).coerceIn(0.0, YIELD_CAP_PCT) / 100.0
        val lnY = ln(1.0 + y)
        val tr = DoubleArray(n) { w.c[it] * exp(lnY * (t[it] - first).toDouble() / YEAR_MS) }

        // Volatility: weekly log returns, annualised by the actual spacing (gaps happen).
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (k in 1 until n) {
            val dtWeeks = (t[k] - t[k - 1]).toDouble() / (7 * DAY_MS)
            if (dtWeeks <= 0.0) continue
            val r = ln(tr[k] / tr[k - 1]) / sqrt(dtWeeks)
            if (!r.isFinite()) continue
            sum += r; sumSq += r * r; count++
        }
        val vol = if (count > 2) {
            val mean = sum / count
            sqrt(((sumSq - count * mean * mean) / (count - 1)).coerceAtLeast(0.0)) * sqrt(52.0) * 100.0
        } else 0.0

        // Drawdowns on the same series.
        var peak = tr[0]
        var mdd = 0.0
        for (v in tr) {
            if (v > peak) peak = v
            val dd = v / peak - 1.0
            if (dd < mdd) mdd = dd
        }
        val ddNow = tr[n - 1] / peak - 1.0

        // Momentum: the standard 12-1 window, then 6 and 3 months to now.
        val mom12 = ret(t, tr, last - 365 * DAY_MS, last - 30 * DAY_MS)
        val mom6 = ret(t, tr, last - 182 * DAY_MS, last)
        val mom3 = ret(t, tr, last - 91 * DAY_MS, last)

        // The one-year-hold record: every weekly start whose year has finished.
        val rets = ArrayList<Double>(n)
        var profitable = 0
        var beat = 0
        var j = 0
        for (i in 0 until n) {
            val target = t[i] + 364 * DAY_MS
            if (target > last + 3 * DAY_MS) break
            if (j < i) j = i
            while (j < n && t[j] < target) j++
            if (j >= n) break
            // A gap in the series must not turn a one-year hold into an eighteen-month one.
            if (t[j] - target > 14 * DAY_MS) continue
            val r = tr[j] / tr[i] - 1.0
            if (!r.isFinite()) continue
            rets.add(r)
            if (r > 0.0) profitable++
            if (r > cash.growth(t[i], t[j])) beat++
        }
        val holds = rets.size
        val sorted = rets.sorted()

        // Annualised returns over 5 and 3 years, when the record is long enough to say.
        val cagr5 = if (years >= 4.75) (tr[n - 1] / tr[0]).pow(1.0 / years) - 1.0 else null
        val cagr3 = run {
            val k = indexAtOrAfter(t, last - 3 * YEAR_MS)
            if (k < 0 || (t[k] - (last - 3 * YEAR_MS)) > 21 * DAY_MS) return@run null
            val span = (last - t[k]).toDouble() / YEAR_MS
            if (span < 2.75) null else (tr[n - 1] / tr[k]).pow(1.0 / span) - 1.0
        }

        return EtfStats(
            years = years,
            volPct = vol,
            maxDrawdownPct = mdd * 100.0,
            drawdownNowPct = ddNow * 100.0,
            mom12Pct = mom12?.times(100.0),
            mom6Pct = mom6?.times(100.0),
            mom3Pct = mom3?.times(100.0),
            holds = holds,
            profitablePct = if (holds > 0) profitable * 100.0 / holds else 0.0,
            beatCashPct = if (holds > 0) beat * 100.0 / holds else 0.0,
            medianPct = if (holds > 0) quantile(sorted, 0.5) * 100.0 else 0.0,
            p10Pct = if (holds > 0) quantile(sorted, 0.1) * 100.0 else 0.0,
            cagr3Pct = cagr3?.takeIf { it.isFinite() }?.times(100.0),
            cagr5Pct = cagr5?.takeIf { it.isFinite() }?.times(100.0),
            cashAvgPct = cash.averagePct(first, last),
            cashMeasured = cash.measured
        )
    }

    /** First index at or after [ms], or -1. */
    private fun indexAtOrAfter(t: LongArray, ms: Long): Int {
        var lo = 0
        var hi = t.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (t[mid] < ms) lo = mid + 1 else hi = mid
        }
        return if (lo < t.size) lo else -1
    }

    /** Last index at or before [ms], or -1. */
    private fun indexAtOrBefore(t: LongArray, ms: Long): Int {
        val k = indexAtOrAfter(t, ms)
        return when {
            k < 0 -> t.size - 1
            t[k] == ms -> k
            else -> k - 1
        }
    }

    /**
     * Return from the point nearest [fromMs] to the point nearest [toMs], or null when the
     * series does not reach back that far (within a fortnight of slack).
     */
    private fun ret(t: LongArray, tr: DoubleArray, fromMs: Long, toMs: Long): Double? {
        val a = indexAtOrBefore(t, fromMs)
        val b = indexAtOrBefore(t, toMs)
        if (a < 0 || b <= a) return null
        if (fromMs - t[a] > 14 * DAY_MS) return null
        val r = tr[b] / tr[a] - 1.0
        return r.takeIf { it.isFinite() }
    }

    /** Linear-interpolated quantile of an ascending list (q in 0..1). */
    internal fun quantile(sorted: List<Double>, q: Double): Double {
        if (sorted.isEmpty()) return 0.0
        if (sorted.size == 1) return sorted[0]
        val pos = q.coerceIn(0.0, 1.0) * (sorted.size - 1)
        val lo = pos.toInt()
        val hi = minOf(lo + 1, sorted.size - 1)
        val frac = pos - lo
        return sorted[lo] + (sorted[hi] - sorted[lo]) * frac
    }
}

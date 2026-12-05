package com.tj.portfolio.net

import com.tj.portfolio.data.EtfRow
import org.json.JSONObject

/**
 * BATCHED `v7/finance/quote`, RAW (2026-12-05) - for the two ETF-ranking jobs that need fields
 * the app's ordinary [MarketData] quote does not keep:
 *
 *  1. the funds Yahoo's screens leave out ([EtfCore]) - the same fund fields the screens carry,
 *     read by the same [EtfScreener.rowOf], so one unit rule covers both;
 *  2. the TOP HOLDINGS of the best-ranked funds - `averageAnalystRating` and the 200-day
 *     average, which is what "strength of holdings" is measured from.
 *
 * Up to 50 symbols per request, the same batch size [MarketData] already proved, and the same
 * cookie+crumb handshake ([YahooAuth]). A blank crumb, a cooling host or a refusal returns
 * nothing for that batch rather than guessing - every caller treats a missing quote as "not
 * known", which never raises a score.
 */
object EtfQuotes {

    private const val BATCH = 50
    private val HOSTS = listOf("query1", "query2")

    /** The raw quote object per symbol, uppercase keys. Missing = Yahoo did not answer for it. */
    suspend fun raw(symbols: List<String>): Map<String, JSONObject> {
        val want = symbols.map { it.uppercase().trim() }.filter { it.isNotBlank() }.distinct()
        if (want.isEmpty()) return emptyMap()
        val out = HashMap<String, JSONObject>(want.size)
        for (chunk in want.chunked(BATCH)) {
            fetch(chunk)?.let { out.putAll(it) }
        }
        return out
    }

    /** The funds among [symbols] as ranking rows, tagged with [listId]. Non-ETFs are dropped. */
    suspend fun funds(symbols: List<String>, listId: (String) -> String): List<EtfRow> =
        raw(symbols).mapNotNull { (sym, o) -> EtfScreener.rowOf(o, listId(sym)) }

    private suspend fun fetch(symbols: List<String>): Map<String, JSONObject>? {
        val crumb = runCatching { YahooAuth.crumb() }.getOrDefault("")
        if (crumb.isBlank()) return null
        val list = symbols.joinToString(",")
        for (host in HOSTS) {
            val r = Http.get(
                "https://$host.finance.yahoo.com/v7/finance/quote?symbols=" +
                    MarketData.enc(list) + "&crumb=" + MarketData.enc(crumb),
                mapOf("Accept" to "application/json"),
                timeoutMs = 15000
            )
            // A cooling host is skipped, not a reason to give up - cooldowns are per host.
            if (r.throttledLocally) continue
            if (r.code == 401) {
                // A stale crumb: the same recovery MarketData and quoteSummary use.
                YahooAuth.invalidate(used = crumb)
                return null
            }
            if (!r.ok) continue
            return runCatching { parse(r.body) }.getOrNull() ?: continue
        }
        return null
    }

    /** Split out so it can be tested against a saved response. */
    internal fun parse(body: String): Map<String, JSONObject> {
        val arr = JSONObject(body).optJSONObject("quoteResponse")?.optJSONArray("result")
            ?: return emptyMap()
        val out = HashMap<String, JSONObject>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val sym = o.optString("symbol").uppercase()
            if (sym.isBlank() || sym == "NULL") continue
            out[sym] = o
        }
        return out
    }
}

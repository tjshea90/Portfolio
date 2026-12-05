package com.tj.portfolio.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * CLAUDE'S ETF REVIEW, AS IMPORTED (2026-12-05).
 *
 * Tj's request: an Ask Claude button that hands a fresh Claude chat everything it needs - this
 * app's fund ranking, his portfolio, and permission to research online - and an Import button
 * that refreshes the ETF section "according to Claude's review". This is that review once it is
 * back on the phone: Claude's own ranked list with its reasoning, the funds it would avoid, and
 * its read of the market and of his portfolio.
 *
 * KEPT APART FROM THE APP'S RANKING, NEVER BLENDED INTO IT. The ETF tab shows one or the other
 * and says which; a Claude pick is joined with the app's own numbers for the same fund on the
 * card, but Claude's conviction never enters the app's score and the app's score never reorders
 * Claude's list. Same rule [ResearchRow.conviction] states for the older bridge.
 *
 * Stored under [Keys.ETF_REVIEW] and BACKED UP: a Claude round trip is work Tj did, not a cache
 * the app can rebuild by itself.
 */
data class EtfReview(
    /** The date Claude wrote on it, YYYY-MM-DD as written (may be blank). */
    val asOf: String = "",
    /** When it was written: [asOf] when that names an earlier day, else the import time. */
    val writtenAt: Long = 0L,
    val importedAt: Long = 0L,
    /** "Claude app" (file round trip) or "API". */
    val via: String = "",
    val summary: String = "",
    val marketView: String = "",
    val portfolioFit: String = "",
    val picks: List<EtfPick> = emptyList(),
    val avoid: List<EtfAvoid> = emptyList(),
    val sources: List<String> = emptyList(),
    val notes: String = "",
    /** Leveraged/inverse/duplicate/invalid entries the parser dropped - said, not hidden. */
    val dropped: List<String> = emptyList()
) {
    val symbols: List<String> get() = picks.map { it.symbol }

    fun toJson(): JSONObject = JSONObject().apply {
        put("schema", SCHEMA)
        if (asOf.isNotBlank()) put("asOf", asOf)
        put("writtenAt", writtenAt)
        put("importedAt", importedAt)
        if (via.isNotBlank()) put("via", via)
        if (summary.isNotBlank()) put("summary", summary)
        if (marketView.isNotBlank()) put("marketView", marketView)
        if (portfolioFit.isNotBlank()) put("portfolioFit", portfolioFit)
        put("picks", JSONArray().also { a -> picks.forEach { a.put(it.toJson()) } })
        if (avoid.isNotEmpty()) put("avoid", JSONArray().also { a -> avoid.forEach { a.put(it.toJson()) } })
        if (sources.isNotEmpty()) put("sources", JSONArray(sources))
        if (notes.isNotBlank()) put("notes", notes)
        if (dropped.isNotEmpty()) put("dropped", JSONArray(dropped))
    }

    companion object {
        const val SCHEMA = 1

        /** Null for anything that is not a stored review with at least one pick. */
        fun fromJson(raw: String?): EtfReview? {
            if (raw.isNullOrBlank()) return null
            return runCatching { fromJson(JSONObject(raw)) }.getOrNull()
        }

        fun fromJson(o: JSONObject): EtfReview? {
            val picks = ArrayList<EtfPick>()
            o.optJSONArray("picks")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { EtfPick.fromJson(it) }?.let { picks.add(it) }
            }
            if (picks.isEmpty()) return null
            val avoid = ArrayList<EtfAvoid>()
            o.optJSONArray("avoid")?.let { a ->
                for (i in 0 until a.length()) a.optJSONObject(i)?.let { EtfAvoid.fromJson(it) }?.let { avoid.add(it) }
            }
            return EtfReview(
                asOf = o.str("asOf"),
                writtenAt = o.optLong("writtenAt", 0L),
                importedAt = o.optLong("importedAt", 0L),
                via = o.str("via"),
                summary = o.str("summary"),
                marketView = o.str("marketView"),
                portfolioFit = o.str("portfolioFit"),
                picks = picks.distinctBy { it.symbol },
                avoid = avoid.distinctBy { it.symbol },
                sources = o.strings("sources"),
                notes = o.str("notes"),
                dropped = o.strings("dropped")
            )
        }
    }
}

/** One fund on Claude's ranked list. */
data class EtfPick(
    /** 1 = Claude's single best fund to buy today and hold. Renumbered 1..n on import. */
    val rank: Int,
    val symbol: String,
    val name: String = "",
    /** One of [VERDICTS], or blank when Claude wrote something else. */
    val verdict: String = "",
    /** 1-10; 0 = not given. */
    val conviction: Int = 0,
    val category: String = "",
    /** Its job in the portfolio: core, satellite, income, diversifier, hedge, cash. */
    val role: String = "",
    /** Suggested share of the portfolio, percent; 0 = not sized. */
    val allocationPct: Double = 0.0,
    val why: String = "",
    val risks: String = "",
    val portfolioNote: String = "",
    val alternatives: List<String> = emptyList()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("rank", rank)
        put("symbol", symbol)
        if (name.isNotBlank()) put("name", name)
        if (verdict.isNotBlank()) put("verdict", verdict)
        if (conviction > 0) put("conviction", conviction)
        if (category.isNotBlank()) put("category", category)
        if (role.isNotBlank()) put("role", role)
        if (allocationPct > 0.0) put("allocationPct", allocationPct)
        if (why.isNotBlank()) put("why", why)
        if (risks.isNotBlank()) put("risks", risks)
        if (portfolioNote.isNotBlank()) put("portfolioNote", portfolioNote)
        if (alternatives.isNotEmpty()) put("alternatives", JSONArray(alternatives))
    }

    companion object {
        const val STRONG_BUY = "strong buy"
        const val BUY = "buy"
        const val HOLD = "hold"
        const val AVOID = "avoid"
        val VERDICTS = listOf(STRONG_BUY, BUY, HOLD, AVOID)

        /** "Strong_Buy", "STRONG-BUY", "strong buy" -> "strong buy"; anything else -> "". */
        fun normaliseVerdict(raw: String): String {
            val v = raw.trim().lowercase().replace('_', ' ').replace('-', ' ')
                .replace(Regex("\\s+"), " ")
            return when (v) {
                "strong buy", "strongbuy" -> STRONG_BUY
                "buy", "accumulate", "outperform" -> BUY
                "hold", "neutral", "keep" -> HOLD
                "avoid", "sell", "strong sell", "underperform" -> AVOID
                else -> ""
            }
        }

        fun fromJson(o: JSONObject): EtfPick? {
            val sym = o.str("symbol").uppercase().trim()
            if (sym.isBlank()) return null
            return EtfPick(
                rank = o.optInt("rank", 0),
                symbol = sym,
                name = o.str("name"),
                verdict = normaliseVerdict(o.str("verdict")),
                conviction = o.optInt("conviction", 0).coerceIn(0, 10),
                category = o.str("category"),
                role = o.str("role"),
                allocationPct = o.optDouble("allocationPct", 0.0).let { if (it.isFinite()) it.coerceIn(0.0, 100.0) else 0.0 },
                why = o.str("why"),
                risks = o.str("risks"),
                portfolioNote = o.str("portfolioNote"),
                alternatives = o.strings("alternatives").map { it.uppercase() }
            )
        }
    }
}

/** A fund Claude would not buy now - from the app's list or from Tj's own holdings. */
data class EtfAvoid(val symbol: String, val why: String = "") {
    fun toJson(): JSONObject = JSONObject().apply {
        put("symbol", symbol)
        if (why.isNotBlank()) put("why", why)
    }

    companion object {
        fun fromJson(o: JSONObject): EtfAvoid? {
            val sym = o.str("symbol").uppercase().trim()
            if (sym.isBlank()) return null
            return EtfAvoid(sym, o.str("why"))
        }
    }
}

/** A string field that is never the literal "null" org.json hands back for a JSON null. */
private fun JSONObject.str(key: String): String =
    if (isNull(key)) "" else optString(key, "").trim().let { if (it == "null") "" else it }

private fun JSONObject.strings(key: String): List<String> {
    val a = optJSONArray(key) ?: return emptyList()
    val out = ArrayList<String>(a.length())
    for (i in 0 until a.length()) {
        if (a.isNull(i)) continue
        val s = a.optString(i, "").trim()
        if (s.isNotBlank() && s != "null") out.add(s)
    }
    return out
}

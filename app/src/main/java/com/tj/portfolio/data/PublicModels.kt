package com.tj.portfolio.data

import org.json.JSONArray
import org.json.JSONObject

/** One holding in a Public account, exactly as Public reports it (never enters the Ally ledger). */
data class PublicPosition(
    val symbol: String,
    val name: String,
    val type: String,
    val quantity: Double,
    val value: Double,
    val lastPrice: Double,
    val dayGain: Double,
    val dayGainPct: Double,
    val cost: Double,
    val gain: Double,
    val gainPct: Double
)

/** A working order Public lists for the account (the only place Public shows them). */
data class PublicOrder(val symbol: String, val side: String, val type: String, val status: String, val quantity: String, val notional: String)

data class PublicAccount(
    val id: String,
    val name: String,
    val type: String,
    val totalValue: Double,
    val cash: Double,
    val buyingPower: Double,
    val positions: List<PublicPosition>,
    val orders: List<PublicOrder>,
    /** When these figures were read, when that is not the snapshot's own time (F6); 0 = it is. */
    val asOf: Long = 0L
) {
    val dayGain: Double get() = positions.sumOf { it.dayGain }
    val label: String get() = name.ifBlank { type.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() } }
}

data class PublicSnapshot(val fetchedAt: Long, val accounts: List<PublicAccount>) {
    val totalValue: Double get() = accounts.sumOf { it.totalValue }
    val dayGain: Double get() = accounts.sumOf { it.dayGain }
    val cash: Double get() = accounts.sumOf { it.cash }
}

/** One row of an account's history (trade, dividend, deposit...). Public says rows can post late. */
data class PublicTxn(
    val accountId: String, val timestamp: String, val type: String, val subType: String,
    val symbol: String, val side: String, val description: String,
    val netAmount: Double, val quantity: Double, val fees: Double
)

data class PublicLot(
    val accountId: String, val symbol: String, val company: String, val quantity: Double,
    val cost: Double, val price: Double, val value: Double, val gain: Double,
    val shortGain: Double, val longGain: Double
)

/** Account-wide unrealized tax-lot summary. */
data class PublicLots(val accountId: String, val shortTerm: Double, val longTerm: Double, val total: Double, val lots: List<PublicLot>)

/** Activity + tax lots, fetched only when those sections are opened. */
data class PublicDetails(val fetchedAt: Long, val history: List<PublicTxn>, val lots: List<PublicLots>, val note: String)

/** What one account answered: null = that part failed. [olderMissing]: page 2 of the history did. */
class PublicDetailsPart(
    val accountId: String, val history: List<PublicTxn>?, val lots: PublicLots?, val olderMissing: Boolean = false
)

/**
 * A PARTIAL ANSWER NEVER REPLACES A FULL ONE (2026-12-30, F6). One account of two failing used to
 * leave a saved copy with only the other in it, so the total dropped without a word; tax lots that
 * failed replaced the saved ones with nothing.
 */
object PublicMerge {
    /**
     * [fresh] plus the previous copy of every account in [listedIds] that is not in it, in the
     * order Public lists them. An account Public no longer lists is dropped.
     */
    fun snapshot(prev: PublicSnapshot?, fresh: PublicSnapshot, listedIds: List<String>): PublicSnapshot {
        val got = fresh.accounts.associateBy { it.id }
        val old = prev?.accounts.orEmpty().associateBy { it.id }
        return fresh.copy(accounts = listedIds.distinct().mapNotNull { id ->
            got[id] ?: old[id]?.let { a -> a.copy(asOf = a.asOf.takeIf { it > 0L } ?: prev!!.fetchedAt) }
        })
    }

    /** Each account's failed parts taken from [prev]. */
    fun details(prev: PublicDetails?, parts: List<PublicDetailsPart>, now: Long, note: String, maxHistory: Int): PublicDetails {
        val history = parts.flatMap { p ->
            val old = prev?.history.orEmpty().filter { it.accountId == p.accountId }
            when {
                p.history == null -> old
                p.olderMissing && p.history.isNotEmpty() -> {
                    val from = p.history.minOf { it.timestamp }
                    p.history + old.filter { it.timestamp < from }
                }
                else -> p.history
            }
        }
        val lots = parts.mapNotNull { p -> p.lots ?: prev?.lots?.firstOrNull { it.accountId == p.accountId } }
        return PublicDetails(now, history.sortedByDescending { it.timestamp }.take(maxHistory), lots, note)
    }
}

/**
 * Parsing and (de)serialisation of Public's JSON. Public sends every amount as a STRING and
 * documents almost nothing as nullable, so every read tolerates a missing, null, numeric or
 * string value and yields 0 / "" rather than failing the whole account.
 */
object PublicParse {
    private fun num(o: JSONObject?, k: String): Double {
        if (o == null || !o.has(k) || o.isNull(k)) return 0.0
        val v = o.opt(k)
        val d = when (v) {
            is Number -> v.toDouble()
            is String -> v.trim().toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
        return if (d.isFinite()) d else 0.0
    }

    /** Is there a readable number under [k]? "Missing" and "0" are different answers (F6). */
    private fun hasNum(o: JSONObject, k: String): Boolean = !o.isNull(k) && when (val v = o.opt(k)) {
        is Number -> v.toDouble().isFinite()
        is String -> v.trim().toDoubleOrNull()?.isFinite() == true
        else -> false
    }

    private fun str(o: JSONObject?, k: String): String =
        if (o == null || !o.has(k) || o.isNull(k)) "" else o.optString(k, "")

    /** `lastPrice` is an object holding `lastPrice`; tolerate it being the bare value too. */
    private fun priceOf(p: JSONObject): Double {
        val lp = p.opt("lastPrice")
        return when (lp) {
            is JSONObject -> num(lp, "lastPrice")
            is Number -> lp.toDouble().takeIf { it.isFinite() } ?: 0.0
            is String -> lp.trim().toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0
            else -> 0.0
        }
    }

    /** (id, displayName, accountType) for every account in the `accounts` list. */
    fun accountList(json: String): List<Triple<String, String, String>> {
        val arr = JSONObject(json).optJSONArray("accounts") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val a = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = str(a, "accountId").ifBlank { str(a, "id") }
            if (id.isBlank()) null else Triple(id, str(a, "displayName"), str(a, "accountType"))
        }
    }

    fun account(json: String, id: String, name: String, listedType: String): PublicAccount {
        val o = JSONObject(json)
        val positions = ArrayList<PublicPosition>()
        o.optJSONArray("positions")?.let { arr ->
            for (i in 0 until arr.length()) {
                val p = arr.optJSONObject(i) ?: continue
                val ins = p.optJSONObject("instrument")
                val sym = str(ins, "symbol")
                if (sym.isBlank()) continue
                val dg = p.optJSONObject("positionDailyGain")
                val cb = p.optJSONObject("costBasis")
                positions += PublicPosition(
                    symbol = sym.uppercase(), name = str(ins, "name"), type = str(ins, "type").uppercase(),
                    quantity = num(p, "quantity"), value = num(p, "currentValue"), lastPrice = priceOf(p),
                    dayGain = num(dg, "gainValue"), dayGainPct = num(dg, "gainPercentage"),
                    cost = num(cb, "totalCost"), gain = num(cb, "gainValue"), gainPct = num(cb, "gainPercentage")
                )
            }
        }
        val orders = ArrayList<PublicOrder>()
        o.optJSONArray("orders")?.let { arr ->
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                orders += PublicOrder(
                    symbol = str(r.optJSONObject("instrument"), "symbol"), side = str(r, "side"),
                    type = str(r, "type"), status = str(r, "status"),
                    quantity = str(r, "quantity"), notional = str(r, "notionalValue")
                )
            }
        }
        // Public documents both `cash` and an `equity` breakdown by type; either may be missing.
        val equity = o.optJSONArray("equity")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
        val cash = if (hasNum(o, "cash")) num(o, "cash")
        else equity.filter { str(it, "type").uppercase() == "CASH" }.sumOf { num(it, "value") }
        val bp = o.optJSONObject("buyingPower")
        val buying = if (bp != null) num(bp, "buyingPower").takeIf { it != 0.0 } ?: num(bp, "cashOnlyBuyingPower") else 0.0
        val parts = positions.sumOf { it.value } + cash
        val stated = num(o, "totalAccountValue")
        val total = when {
            // A stated 0 is believed - unless the account plainly holds something.
            hasNum(o, "totalAccountValue") && (stated != 0.0 || parts == 0.0) -> stated
            equity.any { hasNum(it, "value") } -> equity.sumOf { num(it, "value") }
            else -> parts
        }
        return PublicAccount(
            id = id, name = name, type = str(o, "accountType").ifBlank { listedType },
            totalValue = total, cash = cash, buyingPower = buying, positions = positions, orders = orders
        )
    }

    fun toJson(s: PublicSnapshot): String = JSONObject().apply {
        put("at", s.fetchedAt)
        put("accounts", JSONArray().also { arr ->
            s.accounts.forEach { a ->
                arr.put(JSONObject().apply {
                    put("id", a.id); put("name", a.name); put("type", a.type)
                    put("total", a.totalValue); put("cash", a.cash); put("bp", a.buyingPower)
                    if (a.asOf > 0L) put("at", a.asOf)
                    put("pos", JSONArray().also { pa ->
                        a.positions.forEach { p ->
                            pa.put(JSONObject().apply {
                                put("s", p.symbol); put("n", p.name); put("t", p.type); put("q", p.quantity)
                                put("v", p.value); put("lp", p.lastPrice); put("dg", p.dayGain)
                                put("dgp", p.dayGainPct); put("c", p.cost); put("g", p.gain); put("gp", p.gainPct)
                            })
                        }
                    })
                    put("ord", JSONArray().also { oa ->
                        a.orders.forEach { r ->
                            oa.put(JSONObject().apply {
                                put("s", r.symbol); put("sd", r.side); put("t", r.type)
                                put("st", r.status); put("q", r.quantity); put("nv", r.notional)
                            })
                        }
                    })
                })
            }
        })
    }.toString()

    fun fromJson(json: String): PublicSnapshot? = try {
        val o = JSONObject(json)
        val arr = o.getJSONArray("accounts")
        PublicSnapshot(o.getLong("at"), (0 until arr.length()).map { i ->
            val a = arr.getJSONObject(i)
            PublicAccount(
                id = a.getString("id"), name = a.optString("name"), type = a.optString("type"),
                totalValue = a.optDouble("total", 0.0), cash = a.optDouble("cash", 0.0), buyingPower = a.optDouble("bp", 0.0),
                positions = a.optJSONArray("pos")?.let { pa ->
                    (0 until pa.length()).map { j ->
                        val p = pa.getJSONObject(j)
                        PublicPosition(
                            p.getString("s"), p.optString("n"), p.optString("t"), p.optDouble("q", 0.0),
                            p.optDouble("v", 0.0), p.optDouble("lp", 0.0), p.optDouble("dg", 0.0),
                            p.optDouble("dgp", 0.0), p.optDouble("c", 0.0), p.optDouble("g", 0.0), p.optDouble("gp", 0.0)
                        )
                    }
                } ?: emptyList(),
                orders = a.optJSONArray("ord")?.let { oa ->
                    (0 until oa.length()).map { j ->
                        val r = oa.getJSONObject(j)
                        PublicOrder(r.optString("s"), r.optString("sd"), r.optString("t"), r.optString("st"), r.optString("q"), r.optString("nv"))
                    }
                } ?: emptyList(),
                asOf = a.optLong("at", 0L)
            )
        })
    } catch (e: Exception) { null }

    fun history(json: String, accountId: String): Pair<List<PublicTxn>, String> {
        val o = JSONObject(json)
        val arr = o.optJSONArray("transactions") ?: JSONArray()
        val rows = (0 until arr.length()).mapNotNull { i ->
            val t = arr.optJSONObject(i) ?: return@mapNotNull null
            PublicTxn(
                accountId, str(t, "timestamp"), str(t, "type"), str(t, "subType"), str(t, "symbol").uppercase(),
                str(t, "side"), str(t, "description"), num(t, "netAmount"), num(t, "quantity"), num(t, "fees")
            )
        }
        return rows to str(o, "nextToken")
    }

    fun lots(json: String, accountId: String): PublicLots {
        val o = JSONObject(json)
        val arr = o.optJSONArray("lots") ?: JSONArray()
        val lots = (0 until arr.length()).mapNotNull { i ->
            val l = arr.optJSONObject(i) ?: return@mapNotNull null
            val sym = str(l, "symbol")
            if (sym.isBlank()) null else PublicLot(
                accountId, sym.uppercase(), str(l, "companyName"), num(l, "quantity"), num(l, "costBasis"),
                num(l, "currentPrice"), num(l, "currentValue"), num(l, "gainLoss"),
                num(l, "shortTermGainLoss"), num(l, "longTermGainLoss")
            )
        }
        return PublicLots(accountId, num(o, "shortTerm"), num(o, "longTerm"), num(o, "totalProfitLoss"), lots)
    }

    fun detailsToJson(d: PublicDetails): String = JSONObject().apply {
        put("at", d.fetchedAt); put("note", d.note)
        put("h", JSONArray().also { a -> d.history.forEach { t -> a.put(JSONObject().apply {
            put("a", t.accountId); put("ts", t.timestamp); put("ty", t.type); put("st", t.subType); put("s", t.symbol)
            put("sd", t.side); put("d", t.description); put("n", t.netAmount); put("q", t.quantity); put("f", t.fees)
        }) } })
        put("l", JSONArray().also { a -> d.lots.forEach { g -> a.put(JSONObject().apply {
            put("a", g.accountId); put("st", g.shortTerm); put("lt", g.longTerm); put("t", g.total)
            put("r", JSONArray().also { ra -> g.lots.forEach { l -> ra.put(JSONObject().apply {
                put("s", l.symbol); put("c", l.company); put("q", l.quantity); put("co", l.cost); put("p", l.price)
                put("v", l.value); put("g", l.gain); put("sg", l.shortGain); put("lg", l.longGain)
            }) } })
        }) } })
    }.toString()

    fun detailsFromJson(json: String): PublicDetails? = try {
        val o = JSONObject(json)
        val h = o.getJSONArray("h"); val l = o.getJSONArray("l")
        PublicDetails(
            o.getLong("at"),
            (0 until h.length()).map { i -> h.getJSONObject(i).let { t ->
                PublicTxn(t.getString("a"), t.optString("ts"), t.optString("ty"), t.optString("st"), t.optString("s"),
                    t.optString("sd"), t.optString("d"), t.optDouble("n", 0.0), t.optDouble("q", 0.0), t.optDouble("f", 0.0))
            } },
            (0 until l.length()).map { i -> l.getJSONObject(i).let { g ->
                val r = g.getJSONArray("r")
                PublicLots(g.getString("a"), g.optDouble("st", 0.0), g.optDouble("lt", 0.0), g.optDouble("t", 0.0),
                    (0 until r.length()).map { j -> r.getJSONObject(j).let { x ->
                        PublicLot(g.getString("a"), x.optString("s"), x.optString("c"), x.optDouble("q", 0.0), x.optDouble("co", 0.0),
                            x.optDouble("p", 0.0), x.optDouble("v", 0.0), x.optDouble("g", 0.0), x.optDouble("sg", 0.0), x.optDouble("lg", 0.0))
                    } })
            } },
            o.optString("note")
        )
    } catch (e: Exception) { null }
}

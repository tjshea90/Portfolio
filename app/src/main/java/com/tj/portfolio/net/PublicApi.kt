package com.tj.portfolio.net

import com.tj.portfolio.data.PublicAccount
import com.tj.portfolio.data.PublicDetailsPart
import com.tj.portfolio.data.PublicLots
import com.tj.portfolio.data.PublicTxn
import com.tj.portfolio.data.PublicParse
import com.tj.portfolio.data.PublicSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Public.com brokerage API - read-only. This first step only proves the connection: it mints
 * a short-lived access token from the user's secret and asks for the account list. The app
 * never places, changes or cancels an order.
 *
 * Deliberately NOT routed through [Http]: that layer sends a browser User-Agent, hard-codes
 * timeouts, arms host cooldowns on 403 and empties error bodies - all wrong for an
 * authenticated broker API. No redirects are followed (an Authorization header must never be
 * replayed to another host), nothing is cached, and no timers run.
 */
object PublicApi {
    private const val BASE = "https://api.public.com"
    private const val TOKEN_PATH = "/userapiauthservice/personal/access-tokens"
    private const val ACCOUNTS_PATH = "/userapigateway/trading/account"

    /** Used only when the Keystore cannot encrypt: the secret then lives for this session only. */
    @Volatile internal var sessionSecret: String? = null

    enum class Status { OK, KEY_REJECTED, RATE_LIMITED, TLS, OFFLINE, SERVER, UNEXPECTED }

    data class TestResult(val status: Status, val message: String, val accounts: Int = -1)

    private class Raw(val code: Int, val body: String)

    private fun call(method: String, path: String, bearer: String?, body: String?): Raw {
        val conn = URL(BASE + path).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = method
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.instanceFollowRedirects = false
            conn.setRequestProperty("User-Agent", "Portfolio-Android")
            conn.setRequestProperty("Accept", "application/json")
            bearer?.let { conn.setRequestProperty("Authorization", "Bearer $it") }
            if (body != null) {
                conn.doOutput = true
                conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { s ->
                // bounded: an account list is small, and a runaway body must not fill memory
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (buf.size() < 1_000_000) {
                    val n = s.read(chunk); if (n < 0) break; buf.write(chunk, 0, n)
                }
                buf.toString("UTF-8")
            } ?: ""
            return Raw(code, text)
        } finally { conn.disconnect() }
    }

    /** Mint a 15-minute access token. Returns the token, or a failed [TestResult]. */
    private fun mint(secret: String): Pair<String?, TestResult?> {
        val body = JSONObject().put("secret", secret).put("validityInMinutes", 15).toString()
        val r = call("POST", TOKEN_PATH, null, body)
        return when {
            r.code in 200..299 -> {
                val t = runCatching { JSONObject(r.body).optString("accessToken") }.getOrDefault("")
                if (t.isBlank()) null to TestResult(Status.UNEXPECTED, "Public answered, but with no access token.")
                else t to null
            }
            r.code == 401 || r.code == 403 -> null to TestResult(
                Status.KEY_REJECTED, "Public rejected this secret. Check that it was copied in full."
            )
            r.code == 429 -> null to TestResult(Status.RATE_LIMITED, "Public says too many requests. Try again in a minute.")
            r.code >= 500 -> null to TestResult(Status.SERVER, "Public is having trouble (HTTP ${r.code}). Try again later.")
            else -> null to TestResult(Status.UNEXPECTED, "Unexpected answer from Public (HTTP ${r.code}).")
        }
    }

    /** [listedIds]: every account Public lists; [failedIds]: the ones that could not be read. */
    class SnapshotResult(
        val snapshot: PublicSnapshot?, val status: Status, val message: String,
        val listedIds: List<String> = emptyList(), val failedIds: List<String> = emptyList()
    )

    /** Mint a token, list accounts, fetch each account's portfolio. Never throws. */
    suspend fun snapshot(secret: String, now: Long = System.currentTimeMillis()): SnapshotResult =
        withContext(Dispatchers.IO) {
            try {
                val (token, fail) = mint(secret.trim())
                if (token == null) return@withContext SnapshotResult(null, fail!!.status, fail.message)
                val list = call("GET", ACCOUNTS_PATH, token, null)
                if (list.code !in 200..299) {
                    return@withContext SnapshotResult(null, if (list.code == 429) Status.RATE_LIMITED else Status.UNEXPECTED,
                        "Public's account list failed (HTTP ${list.code}).")
                }
                val accounts = PublicParse.accountList(list.body)
                val out = ArrayList<PublicAccount>()
                val failed = ArrayList<String>()
                for ((id, name, type) in accounts) {
                    val r = call("GET", "/userapigateway/trading/${java.net.URLEncoder.encode(id, "UTF-8")}/portfolio/v2", token, null)
                    if (r.code in 200..299) {
                        val acct = runCatching { PublicParse.account(r.body, id, name, type) }.getOrNull()
                        if (acct != null) out += acct else failed += id
                    } else failed += id
                }
                when {
                    accounts.isEmpty() -> SnapshotResult(null, Status.UNEXPECTED, "Public returned no accounts.")
                    out.isEmpty() -> SnapshotResult(null, Status.UNEXPECTED, "Could not read any account's portfolio.")
                    else -> SnapshotResult(
                        PublicSnapshot(now, out), Status.OK, "",
                        accounts.map { it.first }, failed
                    )
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (Http.isTlsFailure(e)) SnapshotResult(null, Status.TLS, "This tablet does not trust Public's security certificate.")
                else SnapshotResult(null, Status.OFFLINE, "Could not reach Public: ${e.message ?: "no connection"}.")
            }
        }

    /** [parts]: what each account answered, or null when nothing came back at all. */
    class DetailsResult(val parts: List<PublicDetailsPart>?, val message: String)

    const val MAX_HISTORY = 150
    private const val MAX_LOTS = 400

    /**
     * Last 90 days of history (one page per account) and unrealized tax lots. Only called when
     * the Activity or Tax lots section is opened. A section that fails (e.g. the secret lacks
     * the read scope for it) is reported in [DetailsResult.message]; the other still shows.
     */
    suspend fun details(secret: String, accounts: List<PublicAccount>, now: Long = System.currentTimeMillis()): DetailsResult =
        withContext(Dispatchers.IO) {
            try {
                val (token, fail) = mint(secret.trim())
                if (token == null) return@withContext DetailsResult(null, fail!!.message)
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                val start = java.net.URLEncoder.encode(fmt.format(java.util.Date(now - 90L * 86_400_000L)), "UTF-8")
                val end = java.net.URLEncoder.encode(fmt.format(java.util.Date(now)), "UTF-8")
                val parts = ArrayList<PublicDetailsPart>()
                val problems = LinkedHashSet<String>()
                var okCalls = 0
                for (a in accounts) {
                    val id = java.net.URLEncoder.encode(a.id, "UTF-8")
                    var hist: List<PublicTxn>? = null
                    var olderMissing = false
                    var lots: PublicLots? = null
                    val h = call("GET", "/userapigateway/trading/$id/history?start=$start&end=$end&pageSize=100", token, null)
                    if (h.code in 200..299) {
                        val page1 = runCatching { PublicParse.history(h.body, a.id) }.getOrNull()
                        if (page1 == null) problems.add("history could not be read") else {
                            okCalls++
                            hist = page1.first
                            // Page 1 holds at most 100 rows; one more page (never a loop) when Public says there is more.
                            val next = page1.second
                            if (next.isNotBlank() && page1.first.size < MAX_HISTORY) {
                                val tok = java.net.URLEncoder.encode(next, "UTF-8")
                                val h2 = call("GET", "/userapigateway/trading/$id/history?start=$start&end=$end&pageSize=100&nextToken=$tok", token, null)
                                val page2 = if (h2.code in 200..299) runCatching { PublicParse.history(h2.body, a.id).first }.getOrNull() else null
                                if (page2 != null) hist = page1.first + page2
                                else { olderMissing = true; problems.add("older activity could not be loaded") }
                            }
                        }
                    } else problems.add("history unavailable (HTTP ${h.code})")
                    val l = call("GET", "/userapigateway/trading/$id/taxlots/unrealized", token, null)
                    if (l.code in 200..299) {
                        runCatching { PublicParse.lots(l.body, a.id) }.getOrNull()?.let { lots = it.copy(lots = it.lots.take(MAX_LOTS)); okCalls++ }
                            ?: problems.add("tax lots could not be read")
                    } else problems.add("tax lots unavailable (HTTP ${l.code})")
                    parts += PublicDetailsPart(a.id, hist, lots, olderMissing)
                }
                // Every call failed: say so, so the caller keeps its cached copy instead of replacing it with an empty one.
                if (okCalls == 0) return@withContext DetailsResult(null, problems.joinToString("; ").ifBlank { "Public returned nothing." })
                DetailsResult(parts, problems.joinToString("; "))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (Http.isTlsFailure(e)) DetailsResult(null, "This tablet does not trust Public's security certificate.")
                else DetailsResult(null, "Could not reach Public: ${e.message ?: "no connection"}.")
            }
        }

    /** Connect, mint a token, list accounts. Never throws. */
    suspend fun test(secret: String): TestResult = withContext(Dispatchers.IO) {
        try {
            val (token, fail) = mint(secret.trim())
            if (token == null) return@withContext fail!!
            val r = call("GET", ACCOUNTS_PATH, token, null)
            if (r.code !in 200..299) {
                return@withContext TestResult(
                    Status.UNEXPECTED,
                    "The secret works, but the account list failed (HTTP ${r.code})."
                )
            }
            val n = runCatching { JSONObject(r.body).optJSONArray("accounts")?.length() ?: -1 }.getOrDefault(-1)
            TestResult(
                Status.OK,
                if (n >= 0) "Connected - $n account${if (n == 1) "" else "s"} found."
                else "Connected. The account list came back in a shape I did not expect.",
                n
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (Http.isTlsFailure(e)) TestResult(
                Status.TLS,
                "This tablet does not trust Public's security certificate. Its Android security " +
                    "certificates are too old."
            ) else TestResult(Status.OFFLINE, "Could not reach Public: ${e.message ?: "no connection"}.")
        }
    }
}

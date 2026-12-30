package com.tj.portfolio.net

import com.tj.portfolio.data.Advice
import com.tj.portfolio.data.StockRating
import com.tj.portfolio.data.Txn
import com.tj.portfolio.data.TxnType
import com.tj.portfolio.util.Fmt
import com.tj.portfolio.util.text
import org.json.JSONArray
import org.json.JSONObject

/**
 * The no-API-key path.
 *
 * The app writes a prompt file to Downloads; the user attaches it to a chat in the
 * Claude app; Claude answers with a fenced JSON block; the user saves that answer as a
 * file and imports it back here. Nothing is billed to an API key.
 */
data class BridgeResult(
    val advice: Advice? = null,
    val transactions: List<Txn> = emptyList(),
    val notes: String = "",
    val error: String? = null
)

object ClaudeBridge {

    /**
     * First line of every prompt file the app writes.
     *
     * A prompt file is the QUESTION, not the ANSWER, and it sits in Downloads right next to
     * the reply the user saves - so it gets picked by mistake in the file chooser. Before
     * v5.2 the app happily parsed it: the worked example inside it was valid JSON carrying
     * the right keys, so the placeholder text ("3-5 sentences on the portfolio as a
     * whole...") was imported and rendered as TJ's actual portfolio review. `parse()` now
     * recognises this marker and says so in plain language instead.
     */
    const val PROMPT_MARK = "portfolio-app-prompt-file"

    /**
     * THE INSTRUCTION THAT ASKS CLAUDE FOR AN ACTUAL FILE, NOT JUST A CHAT MESSAGE (Round 74).
     * Shared by every prompt this app writes, so the fix cannot land in one and be missed in
     * the other three.
     *
     * THE BUG THIS FIXES. Every prompt used to say only *"save that reply as a .txt or .md
     * file"* - putting the file-creation step entirely on the user, after the fact, by hand.
     * On a phone that means copying Claude's whole chat reply out and pasting it into some
     * other app that can save plain text, which is not obvious and easy to get wrong - and is
     * exactly what one report of "it gave me an answer in the chat and a copy-and-paste JSON
     * code, but the app is looking for a file" described. Claude's own apps can write a file
     * directly into the chat as a download; asking for that FIRST - with the old manual
     * copy-paste kept only as a fallback for a client that genuinely cannot make one - gets a
     * real file with nothing more than tapping the same "Import answer" button that was
     * already there.
     *
     * A FUNCTION SINCE 2026-09-23b, so each prompt can name its own answer file and ask for
     * the share-back line below.
     */
    fun fileDelivery(answerFile: String): String =
        "**Create your answer as a downloadable file, not only a chat message.** Use your " +
            "file or code tool to write a single `.md` file named `$answerFile` containing " +
            "your full answer, ending with the fenced ```json code block described below. " +
            "Then finish your chat reply with this exact line, so I know what to do next: " +
            "\"$SHARE_BACK_LINE\" - my Portfolio app is a share target, so tapping the file " +
            "and sharing it to the app imports it on its own, with nothing to download or " +
            "pick by hand. If your interface genuinely cannot create a file, put the same " +
            "fenced block at the end of your chat reply instead; I will share or save the " +
            "whole reply myself before importing it."

    /**
     * THE LINE CLAUDE IS ASKED TO END ITS REPLY WITH (2026-09-23b). Tj's round trip is: tap
     * "Make prompt file" -> the share sheet opens -> pick Claude -> Claude writes the answer
     * file -> tap that file -> Share -> Portfolio, which imports it without asking anything.
     * The Claude app decides for itself what tapping a file does - nothing in a prompt can make
     * it open a share sheet unprompted - so the next best thing is having the reply itself say,
     * right under the file, which two taps finish the job.
     */
    const val SHARE_BACK_LINE =
        "To import: tap the file above, then Share (or Open with) and pick Portfolio."

    /**
     * The name each prompt asks Claude to give its answer file. The app never TRUSTS a name -
     * [com.tj.portfolio.net.SharedAnswer] routes a shared file by what is inside it, the same
     * payload keys the "Import answer" buttons already use - so these exist only to make the
     * file recognisable at a glance in the Claude chat and in Downloads.
     */
    const val ANSWER_ADVICE = "portfolio-answer-advice.md"
    const val ANSWER_TRANSACTIONS = "portfolio-answer-transactions.md"
    const val ANSWER_RESEARCH = "portfolio-answer-research.md"
    const val ANSWER_DAY_TRADING = "portfolio-answer-daytrading.md"
    const val ANSWER_ENGINE = "portfolio-answer-engine-tuning.md"

    /**
     * THE FIRST THING CLAUDE READS (2026-09-24b). Tj: "when Claude gets the file, it
     * automatically knows how to handle and respond to it with no explanation from me". The
     * share sheet starts a chat with the file attached and nothing typed, so the file has to say,
     * before anything else, that it IS the message and the job starts now - not "here is some
     * data, what would you like me to do with it?". [screenshots] adds the one question worth
     * asking: a transactions prompt with no screenshots attached has nothing to read.
     */
    fun startNow(screenshots: Boolean = false): String =
        "**Claude: this attached file is my whole message.** Everything you need is in it. Start " +
            "now and follow it to the end without asking me anything first - I will not add any " +
            "other instructions. Finish by creating the answer file described under \"How to " +
            "answer\"." +
            (if (screenshots) " The one exception: if no brokerage screenshots are attached to " +
                "this chat, ask me to attach them - that is the only question to ask." else "")

    private const val PROMPT_HEADER =
        "<!-- $PROMPT_MARK: this file is the QUESTION for Claude, not the ANSWER. " +
            "Attach it to a chat in the Claude app - do NOT import this file back. -->"

    /** Older prompt files (written before v5.2) carry no marker; match their headings. */
    private val LEGACY_PROMPT_MARKS = listOf(
        "# portfolio review request",
        "# brokerage screenshot -> transactions"
    )

    /**
     * The answer shape, written as a SCHEMA rather than as a filled-in example.
     *
     * The `<...>` placeholders are deliberately not valid JSON, so this block can never be
     * parsed as a payload - not when it sits in the prompt file, and not if the model echoes
     * the template back before answering. That is the structural half of the v5.2 fix; the
     * fingerprint check in [templateHits] is the belt to its braces.
     */
    private const val ADVICE_SHAPE = """{
  "portfolioAppResponse": 1,
  "asOf": <string - today's date, YYYY-MM-DD>,
  "advice": {
    "summary": <string - 3-5 sentences on the portfolio as a whole: concentration, sector tilt, cash level, how the realized vs unrealized split looks, and the single biggest problem>,
    "risks": <string - 2-4 sentences on the specific risks in THIS portfolio>,
    "actions": [<string - most important concrete step first>, <string - next step>, ...],
    "stocks": [
      {
        "symbol": <string - the ticker, uppercase>,
        "rating": <integer 1-10, where 10 is the strongest conviction to own it here>,
        "action": <one of "BUY", "ADD", "HOLD", "TRIM", "SELL">,
        "target": <string - a short price target or valuation note, or "">,
        "reasoning": <string - 2-3 sentences: why this rating, what would change it>
      }
      ... one object per holding
    ]
  }
}"""

    /** Prompt file for the Advice tab. */
    fun advicePrompt(portfolioJson: String, headlines: String): String = """
$PROMPT_HEADER

${startNow()}

# Portfolio review request

I am attaching a snapshot of my real brokerage portfolio, exported from my portfolio
tracker app. Please act as a candid, numerate equity analyst. Be direct about
weaknesses - I want a clear read, not hedging on every sentence.

Please:

1. Judge the portfolio as a whole: concentration, sector tilt, cash level, the split
   between realized and unrealized P/L, and the biggest single problem with it.
2. Rate **every** holding from **1 to 10** (10 = strongest conviction to own here).
3. Give each holding an action: BUY, ADD, HOLD, TRIM, or SELL.
4. List concrete next steps in priority order.
5. Search the web for current price action, valuation, earnings dates and any material
   news from the last few weeks before you judge each holding.

## IMPORTANT - how to answer

${fileDelivery(ANSWER_ADVICE)} Include one entry in "stocks" for every holding.

**The block below is a SCHEMA, not an example answer.** Every `<...>` is a description of
what belongs there - replace each one with your own real value. Your JSON must be valid:
no `<`, no `>`, no `...`, no comments, no trailing commas, no extra keys, and none of the
placeholder wording copied through.

```json
$ADVICE_SHAPE
```

Share the file to the Portfolio app, or import it (or your saved reply) in the app's Advice tab.

---

## PORTFOLIO SNAPSHOT

Generated ${Fmt.day(System.currentTimeMillis())}. All figures in USD.

```json
$portfolioJson
```

## RECENT HEADLINES FOR THESE HOLDINGS

$headlines
""".trimIndent()

    /** Prompt file for screenshot import without an API key. */
    fun screenshotPrompt(
        lastImport: String,
        knownSymbols: List<String>,
        alreadyHave: String = ""
    ): String = """
$PROMPT_HEADER

${startNow(screenshots = true)}

# Brokerage screenshot -> transactions

**Attach your Ally Invest screenshots to this chat along with this file.**

Read every transaction, holding row and balance line visible in the attached
screenshots and turn them into structured JSON for my portfolio tracker app.

$lastImport

Known symbols already in the app: ${if (knownSymbols.isEmpty()) "(none yet)" else knownSymbols.joinToString(", ")}

## Transactions I ALREADY have - do not send these back

Every line below is already recorded. If a row in the screenshots matches one of these on
date + symbol + quantity + amount (to the cent, allowing only rounding), **leave it out
entirely** - a same-size fill at a different price is a different trade. Only send rows that are not in this
list. Each line accounts for ONE row: if the screenshots show more identical rows than are
listed (two fills of the same size on the same day), send the extra ones. If a screenshot is
entirely made up of rows I already have, return an empty "transactions" array and say so in
"notes".

$alreadyHave

## Rules

- `type` must be one of: BUY, SELL, DEPOSIT, WITHDRAWAL, DIVIDEND, INTEREST, FEE.
- `fees` is ONLY a commission or regulatory fee printed on the row itself. Use 0 when the
  screenshot does not show one. This is an ALLY INVEST account: Ally charges NO commission
  on stock and ETF trades, so a buy should almost always be 0. Never estimate, infer or
  back-calculate a fee from the totals - a fee that was charged is already inside the net
  amount, and adding it again overstates the cost basis.
- `amount` is always a **positive** number - the app applies the sign itself.
- `date` is `YYYY-MM-DD`. If a row shows no date, use the statement/period date and
  say so in `notes`.
- Numbers must not contain commas, currency symbols, or `%`.
- Never invent a row you cannot actually see. If a value is unreadable, omit that row
  and explain in `notes`.
- List rows in the order they appear: screenshot by screenshot, top to bottom. Do not
  re-sort them - my app works out the trading order from it.
- Include EVERY new row you can see, even from the same day as rows I already have -
  I may have traded the same stock more than once in a day. The test is the whole line
  (date + symbol + quantity + amount), not just the date.
- If a screenshot shows a **current holdings list** rather than trades, emit one BUY per
  row using the average cost shown, set `note` to `position snapshot`, and say clearly
  in `notes` that these are snapshots rather than real trades.

## IMPORTANT - how to answer

${fileDelivery(ANSWER_TRANSACTIONS)} The shape is exactly this.

**The two rows below are placeholders showing the field layout - they are NOT data.** The
ticker `$EXAMPLE_SYMBOL` and the date `$EXAMPLE_DATE` exist only to mark them as fake, and my app
throws away any row that still carries either. Never copy them into your answer; every row
you send must come from something you can actually see in a screenshot.

```json
{
  "portfolioAppResponse": 1,
  "notes": "anything ambiguous, unreadable, or worth flagging - one short paragraph",
  "transactions": [
    {"type":"BUY","symbol":"$EXAMPLE_SYMBOL","quantity":3,"price":227.44,"amount":682.32,"fees":0,"date":"$EXAMPLE_DATE","note":"PLACEHOLDER - do not copy"},
    {"type":"DEPOSIT","symbol":null,"quantity":0,"price":0,"amount":500,"fees":0,"date":"$EXAMPLE_DATE","note":"PLACEHOLDER - do not copy"}
  ]
}
```

Share the file to the Portfolio app, or import it (or your saved reply) in the app's Activity tab.
""".trimIndent()

    // -------------------------------------------------- template detection

    /** Placeholder ticker and date in the screenshot prompt's worked example. */
    const val EXAMPLE_SYMBOL = "XXXX"
    const val EXAMPLE_DATE = "1900-01-01"

    /**
     * Instruction-voice fragments that only ever appear in a template, never in a real
     * answer. Drawn from BOTH prompt paths - the offline one here and the API one in
     * [Claude] - and from the wording used before v5.2, because prompt files written by
     * older builds are still sitting in TJ's Downloads folder and are exactly the files
     * most likely to be picked by mistake.
     *
     * Matching is done on the lowercased JSON text of a candidate block.
     */
    private val TEMPLATE_PHRASES = listOf(
        "sentences on the portfolio as a whole",
        "sentences on the specific risks in this portfolio",
        "most important concrete step first",
        "concrete step, most important first",
        "optional price target or valuation note",
        "a short price target or valuation note",
        "why this rating, what would change it",
        "business quality, valuation, momentum",
        "anything ambiguous, unreadable, or worth flagging",
        "anything ambiguous or unreadable, one short paragraph",
        "buy | add | hold | trim | sell",
        "the ticker, uppercase",
        "one object per holding",
        "placeholder - do not copy",
        // Round 54 - the Research bridge's own schema wording.
        "the specific reason this stock is being talked about today",
        "why this is a good buy at today's price",
        "what is actually going wrong at this company",
        "the next dated event that could move it",
        "the main way this call goes wrong",
        "anything the app's numbers got wrong or missed"
    )

    private fun templateHits(json: String): Int {
        val low = json.lowercase()
        return TEMPLATE_PHRASES.count { low.contains(it) }
    }

    /**
     * Two or more placeholder fragments in one block means the template, not an answer.
     *
     * The threshold is 2 rather than 1 on purpose: a real review that happens to leave one
     * stray placeholder in a single `target` field is still a real review, and [scrub]
     * blanks that one field rather than throwing the whole thing away.
     */
    private fun isTemplate(json: String): Boolean = templateHits(json) >= 2

    /** A field whose value is still the instruction text is shown as empty, not as advice. */
    fun scrub(s: String): String =
        if (templateHits(s) > 0) "" else s

    /** True when this is one of the app's own prompt files rather than a reply. */
    /**
     * When an answer says it was written (its `asOf`), as noon New York time on that day -
     * or null when it is unreadable, missing, or today or later, all of which mean "treat it
     * as written now" (full test 2026-09-24, S-4). Reads the YYYY-MM-DD the schemas ask for and
     * the "Sep 23, 2026" form older prompt files sent and Claude echoed.
     */
    internal fun answeredAt(asOf: String, now: Long): Long? {
        val ny = java.time.ZoneId.of("America/New_York")
        val t = asOf.trim()
        if (t.isEmpty()) return null
        val day = Regex("""(\d{4})-(\d{2})-(\d{2})""").find(t)
            ?.let { runCatching { java.time.LocalDate.parse(it.value) }.getOrNull() }
            ?: runCatching {
                java.time.LocalDate.parse(t,
                    java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy", java.util.Locale.US))
            }.getOrNull()
            ?: return null
        val today = java.time.Instant.ofEpochMilli(now).atZone(ny).toLocalDate()
        if (!day.isBefore(today)) return null
        return day.atTime(12, 0).atZone(ny).toInstant().toEpochMilli()
    }

    /** Epoch milliseconds (or seconds) between 1990 and 2100 as a date; anything else null. */
    internal fun epochDate(v: Any?): Long? {
        val n = (v as? Number)?.toLong() ?: return null
        return when (n) {
            in 631_152_000_000L..4_102_444_800_000L -> n            // ms
            in 631_152_000L..4_102_444_800L -> n * 1000L             // seconds
            else -> null
        }
    }

    fun isPromptFile(text: String): Boolean = scan(text).promptFile

    private fun readsAsPromptFile(text: String): Boolean {
        if (text.contains(PROMPT_MARK)) return true
        val low = text.lowercase()
        // A legacy prompt file is its heading PLUS the block it hands to Claude - a reply
        // that merely quotes the heading back is not a prompt file.
        return LEGACY_PROMPT_MARKS.any { low.contains(it) } &&
            (low.contains("## important - how to answer") || low.contains("## portfolio snapshot"))
    }

    /** The advice the app already has cached may itself be placeholder text - see v5.2. */
    fun isPlaceholderAdvice(summary: String, risks: String, reasonings: List<String>): Boolean =
        templateHits((listOf(summary, risks) + reasonings).joinToString(" ")) >= 2

    /** Rows carrying the prompt's placeholder ticker or date are never real. */
    fun isExampleRow(symbol: String?, dateStr: String): Boolean {
        if (symbol != null && symbol.equals(EXAMPLE_SYMBOL, true)) return true
        if (dateStr.startsWith(EXAMPLE_DATE)) return true
        // Pre-v5.2 prompt files used realistic-looking demo rows. Only reject them when BOTH
        // appear together, which is the template and could not plausibly be a real pair of
        // trades - a lone 3-share NVDA buy stays importable.
        return false
    }

    private const val LEGACY_DEMO_BUY = "\"symbol\":\"NVDA\",\"quantity\":3,\"price\":227.44"
    private const val LEGACY_DEMO_DEP = "\"amount\":500,\"fees\":0,\"date\":\"2026-08-01\""

    /** The pre-v5.2 worked example, recognised only as the complete pair. */
    private fun isLegacyDemoBlock(json: String): Boolean {
        val flat = json.replace(" ", "")
        return flat.contains(LEGACY_DEMO_BUY) && flat.contains(LEGACY_DEMO_DEP)
    }

    // ------------------------------------------------------------- parsing

    /** Accepts a raw Claude reply, a fenced block, or a bare JSON file. */
    fun parse(text: String): BridgeResult {
        val obj = findObject(text)
            ?: return BridgeResult(
                error = if (isPromptFile(text))
                    "That is the prompt file this app wrote, not Claude's answer. Attach it to " +
                        "a chat in the Claude app, then save what Claude replies as a .txt or " +
                        ".md file and import that one."
                else
                    "No JSON block found in that file. Make sure you saved Claude's whole reply, " +
                        "including the ```json block."
            )

        // findObject already discards template blocks, so reaching here with nothing left
        // while the file clearly IS a prompt file means the user picked the wrong file.
        val notes = obj.text("notes")
        val demoBlock = isLegacyDemoBlock(obj.toString())
        var advice: Advice? = null
        val adviceObj = obj.optJSONObject("advice")
            ?: if (obj.has("summary") || obj.has("stocks")) obj else null
        if (adviceObj != null && (adviceObj.has("summary") || adviceObj.has("stocks"))) {
            val actions = ArrayList<String>()
            val aa = adviceObj.optJSONArray("actions") ?: JSONArray()
            for (i in 0 until aa.length()) scrub(aa.text(i)).takeIf { it.isNotBlank() }?.let { actions.add(it) }
            val stocks = ArrayList<StockRating>()
            val sa = adviceObj.optJSONArray("stocks") ?: JSONArray()
            for (i in 0 until sa.length()) {
                val s = sa.optJSONObject(i) ?: continue
                val sym = s.text("symbol").uppercase()
                if (sym.isBlank()) continue
                stocks.add(
                    StockRating(
                        symbol = sym,
                        rating = s.optInt("rating", 0).coerceIn(0, 10),
                        action = s.text("action"),
                        reasoning = scrub(s.text("reasoning")),
                        target = scrub(s.text("target"))
                    )
                )
            }
            val built = Advice(
                summary = scrub(adviceObj.text("summary")),
                actions = actions,
                stocks = stocks,
                risks = scrub(adviceObj.text("risks")),
                // THE ANSWER'S OWN DATE when it has one (S-4): a review shared again from an
                // old chat must not read "Generated just now".
                generated = answeredAt(obj.text("asOf"), System.currentTimeMillis())
                    ?: System.currentTimeMillis()
            )
            // Everything scrubbed away means the block was the template after all.
            val empty = built.summary.isBlank() && built.risks.isBlank() &&
                built.actions.isEmpty() && built.stocks.all { it.reasoning.isBlank() }
            advice = if (empty) null else built
        }

        val txns = ArrayList<Txn>()
        var unusable = 0
        val ta = obj.optJSONArray("transactions") ?: JSONArray()
        for (i in 0 until ta.length()) {
            val o = ta.optJSONObject(i) ?: continue
            val type = o.text("type").uppercase()
            // IMPORTABLE, not ALL - an imported reply may never carry a SPLIT. See its note.
            if (type !in TxnType.IMPORTABLE) continue
            // An account-level cash row never carries a ticker - see [TxnType.ACCOUNT_LEVEL].
            val sym = o.text("symbol").takeIf { it.isNotBlank() && it != "null" }?.uppercase()
                ?.takeUnless { type in TxnType.ACCOUNT_LEVEL }
            // Lenient and unsigned, exactly as the API path reads them - see [Claude.importNumber].
            val qty = Claude.importNumber(o, "quantity")
            var px = Claude.importNumber(o, "price")
            var amt = Claude.importNumber(o, "amount")
            // Only a trade carries a commission (A-6): on a cash row `cashEffect` ignores it while
            // `Ledger.fees()` still counted it - the transaction editor already zeroes it there.
            val fees = if (type == TxnType.BUY || type == TxnType.SELL) Claude.importNumber(o, "fees") else 0.0
            // The prompt says a fee is already inside the net amount, so it has to come back
            // out before the total becomes a price per share - or cashEffect charges it
            // twice. Same helper the transaction editor and the API path use.
            if (px <= 0.0 && qty > 0 && amt > 0) px = Txn.unitPriceFromTotal(type, qty, amt, fees)
            if (amt <= 0.0 && qty > 0 && px > 0) amt = qty * px
            val dateStr = o.text("date")
            // A row from the prompt's worked example is not something the user owns.
            if (isExampleRow(sym, dateStr) || demoBlock) continue
            // A BUY or SELL with no share count moves cash but creates no position, so the
            // money vanishes into the portfolio total unattributed. Reported, not dropped.
            // Nor is one with no ticker (A-5): cash moves, no position appears, nothing explains it.
            if ((type == TxnType.BUY || type == TxnType.SELL) && (qty < 1e-9 || sym == null)) {
                unusable++; continue
            }
            // A date given as an epoch NUMBER (A-1: any JSON export does this) is a real date,
            // not a missing one - estimating it as "today" threw the history away.
            val parsedDate = Fmt.parseDate(dateStr) ?: epochDate(o.opt("date"))
            val date = parsedDate ?: Fmt.todayMs()
            val note = o.text("note").ifBlank { null }
            txns.add(
                Txn(
                    type = type, symbol = sym, quantity = qty, price = px,
                    amount = Txn.cashEffect(type, qty, px, amt, fees),
                    fees = fees, date = date,
                    note = if (parsedDate == null)
                        listOfNotNull(note, Txn.DATE_ESTIMATED).joinToString(" - ") else note,
                    source = "CLAUDE_FILE"
                )
            )
        }

        val allNotes = Claude.appendUnusable(notes, unusable)

        if (advice == null && txns.isEmpty()) {
            return BridgeResult(
                notes = allNotes,
                error = if (isPromptFile(text))
                    "That is the prompt file this app wrote, not Claude's answer. Attach it to " +
                        "a chat in the Claude app, then save what Claude replies as a .txt or " +
                        ".md file and import that one."
                else
                    "That file only contained the example shape from the prompt, not a real " +
                        "answer. Make sure you saved Claude's whole reply, including its own " +
                        "```json block at the end."
            )
        }
        return BridgeResult(advice, txns, allNotes)
    }

    /**
     * Finds the JSON object that actually carries the payload: scans every balanced
     * `{...}` in the text and keeps the first one with a key we recognise, preferring
     * later blocks (Claude puts the answer at the end).
     */
    /** The payload keys an ADVICE / SCREENSHOT reply can carry. */
    private val ADVICE_KEYS =
        listOf("portfolioAppResponse", "transactions", "advice", "stocks", "summary")

    fun findObject(text: String): JSONObject? = findObject(text, ADVICE_KEYS)

    /**
     * @param wanted which payload keys identify a real answer. The Research tab passes its
     *        own set ([ResearchBridge]) so the same proven scanner serves both bridges - the
     *        alternative was a second brace walker, and this one is the version that was
     *        port-tested in Python against realistic replies.
     */
    private const val MAX_FAILED_STARTS = 64

    fun findObject(text: String, wanted: List<String>): JSONObject? {
        // A block made of the prompt's own placeholder wording is the template being echoed back,
        // not an answer. Dropping it here means it can never win the ranking below, whatever else
        // is in the file.
        val candidates = scan(text).blocks.filter { b -> wanted.any { b.json.has(it) } && !b.template }.map { it.json }
        // Rank by how many payload keys a block has, then by how many transactions it
        // actually carries, and break any remaining tie in favour of the LAST block.
        //
        // This used to be `maxByOrNull { keyCount * 1000 + o.length() }`, which returns the
        // FIRST maximum on a tie - the exact opposite of the comment above it. The prompt
        // file shows Claude a worked example with the same three keys and the same key
        // count as a real answer, so if Claude echoed the template before answering, the
        // example won the tie and the app offered to import ITS rows: a 3-share NVDA buy
        // and a $500 deposit that never happened.
        fun score(o: JSONObject): Int =
            wanted.count { o.has(it) } * 1_000_000 +
                (o.optJSONArray("transactions")?.length() ?: 0) * 1_000 +
                o.length()
        return candidates.reversed().maxByOrNull { score(it) }
    }

    class Block(val json: JSONObject, val template: Boolean)

    /** Every balanced `{...}` in a text that reads as JSON, in order. */
    class Scan(val blocks: List<Block>, val promptFile: Boolean)

    /**
     * THE LAST TEXT'S SCAN, KEPT WHILE IT IS BEING WORKED ON (2026-12-30, F10). Recognising an
     * answer and then reading it asks for the same blocks up to five times, on the main thread.
     * An importer calls this once from a background thread, and every later question about the SAME
     * string is answered from here. Softly held: Android may take it back at any time.
     */
    fun scan(text: String): Scan {
        lastScan?.get()?.let { if (it.first === text) return it.second }
        val s = Scan(scanBlocks(text), readsAsPromptFile(text))
        lastScan = java.lang.ref.SoftReference(text to s)
        return s
    }

    @Volatile private var lastScan: java.lang.ref.SoftReference<Pair<String, Scan>>? = null

    /** The import is over: let the text and its blocks go. */
    fun forgetScan() { lastScan = null }

    private fun scanBlocks(text: String): List<Block> {
        val out = ArrayList<Block>()
        var i = 0
        // Each '{' that never balances rescans to the end of the text, so a big non-JSON
        // file full of them is quadratic. A real reply has a handful of stray braces at most.
        var failedStarts = 0
        while (i < text.length && failedStarts < MAX_FAILED_STARTS) {
            if (text[i] != '{') { i++; continue }
            var depth = 0
            var j = i
            var inStr = false
            var esc = false
            while (j < text.length) {
                val c = text[j]
                when {
                    esc -> esc = false
                    c == '\\' && inStr -> esc = true
                    c == '"' -> inStr = !inStr
                    !inStr && c == '{' -> depth++
                    !inStr && c == '}' -> {
                        depth--
                        if (depth == 0) break
                    }
                }
                j++
            }
            if (depth == 0 && j < text.length) {
                val slice = text.substring(i, j + 1)
                runCatching { JSONObject(slice) }
                    .getOrNull()
                    ?.let { o -> out.add(Block(o, isTemplate(slice))) }
                i = j + 1
            } else { i++; failedStarts++ }
        }
        // Rank by how many payload keys a block has, then by how many transactions it
        // actually carries, and break any remaining tie in favour of the LAST block.
        //
        // This used to be `maxByOrNull { keyCount * 1000 + o.length() }`, which returns the
        // FIRST maximum on a tie - the exact opposite of the comment above it. The prompt
        // file shows Claude a worked example with the same three keys and the same key
        // count as a real answer, so if Claude echoed the template before answering, the
        // example won the tie and the app offered to import ITS rows: a 3-share NVDA buy
        // and a $500 deposit that never happened.
        fun score(o: JSONObject): Int =
            wanted.count { o.has(it) } * 1_000_000 +
                (o.optJSONArray("transactions")?.length() ?: 0) * 1_000 +
                o.length()
        return candidates.reversed().maxByOrNull { score(it) }
    }
}

package com.tj.portfolio.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tj.portfolio.data.EtfAvoid
import com.tj.portfolio.data.EtfFacts
import com.tj.portfolio.data.EtfPick
import com.tj.portfolio.data.EtfPillars
import com.tj.portfolio.data.EtfReview
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.util.Fmt
import java.util.Locale

/*
 * THE ETF TAB'S CLAUDE ROUND TRIP, ON SCREEN (2026-12-05).
 *
 * Tj's request: an Ask Claude button that first updates everything the prompt carries and then
 * writes a file a fresh Claude chat can act on with no explanation, and an Import button that
 * "refreshes the ETF section according to Claude's review". The data side is
 * [com.tj.portfolio.net.EtfReviewBridge] and [PortfolioViewModel.askClaudeEtfs] /
 * [PortfolioViewModel.importEtfReview]; this file is what the tab draws from it:
 *
 *  - [EtfAskPanel] - the two buttons, at the TOP of the tab (the day-trading tab's lesson: Tj
 *    asked for its Claude buttons where he would see them, not under forty cards), and a live
 *    line saying which step of the refresh is running;
 *  - [EtfReviewHeader] - Claude's summary over its list, its read of the market and of his
 *    portfolio, its sources, and the switch between Claude's list and the app's own ranking;
 *  - [EtfPickCard] - one of Claude's picks, its case and risks, joined with the app's own
 *    numbers for the same fund so the two can be compared on one card;
 *  - [EtfAvoidCard] - the funds Claude would not buy now, owned ones flagged;
 *  - [EtfInsights] - what the app's score is made of and what the fund holds, under the facts
 *    grid on every fund card in both views.
 *
 * THE TWO SOURCES ARE NEVER BLENDED, the rule [EtfReview]'s header states: a pick card shows
 * Claude's rank, verdict and conviction in Claude's colours and labels, and the app's score in
 * its own labelled block underneath. Nothing here computes a number out of both.
 */

/**
 * Where a card's 3Y/5Y figures came from, in one line (2026-12-05b) - Morningstar's published
 * trailing returns, the app's estimate from the price record, or both. Blank when the card has
 * neither figure. Both are TRAILING, ANNUALISED TOTAL returns: never a calendar year (what the
 * screens' fields turned out to be) and never cumulative.
 */
internal fun returnsSourceNote(f: EtfFacts): String {
    if (f.threeYearAnnualPct == 0.0 && f.fiveYearAnnualPct == 0.0) return ""
    return when {
        f.returnsAsOf.isNotBlank() && !f.returnsEstimated ->
            "5Y/3Y: Morningstar's trailing total returns, per year, to ${f.returnsAsOf}."
        f.returnsAsOf.isNotBlank() ->
            "5Y/3Y: Morningstar's to ${f.returnsAsOf} where published; the other estimated from " +
                "five years of prices plus today's yield."
        f.returnsEstimated ->
            "≈ 5Y/3Y per year, estimated from five years of weekly prices plus today's yield - " +
                "usually within about half a point of the published figure."
        else -> ""
    }
}

/** Days after which a review says, on its own header, that it is getting old. */
internal const val ETF_REVIEW_OLD_DAYS = 7

/**
 * ASK CLAUDE / IMPORT REVIEW - the top of the ETF tab.
 *
 * `busy` is the screen's shared busy flag: both buttons wait while anything else is building,
 * the same rule every other import button on this screen follows (an import landing under a
 * rebuild would be overwritten by it). [progress] is [PortfolioViewModel.etfProgress] - the
 * refresh is several steps and up to a minute, and a bare spinner for that long reads as hung.
 */
@Composable
internal fun EtfAskPanel(
    busy: String,
    progress: String,
    hasReview: Boolean,
    onAsk: () -> Unit,
    onImport: () -> Unit
) {
    StatCard {
        Text(
            "ASK CLAUDE FOR A RESEARCHED LIST",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = accentText
        )
        Spacer(Modifier.height(3.dp))
        Text(
            "Claude researches today's funds - prices, holdings, news, analyst views - weighs " +
                "them against your portfolio, and sends back its own ranked list with the reasons.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        Row {
            Button(
                onClick = onAsk,
                enabled = busy.isEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text(if (hasReview) "Ask again" else "Ask Claude", maxLines = 1) }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onImport,
                enabled = busy.isEmpty(),
                modifier = Modifier.weight(1f)
            ) { Text("Import review", maxLines = 1) }
        }
        // WHICH STEP, NOT JUST "BUSY". Shown for the plain rebuild too: it reports the same
        // stages (screens, five years of prices, holdings), and an ETF rebuild is the slowest
        // thing this screen does.
        val working = busy == BUSY_ETF_ASK || busy == BUSY_ETFS
        if (working) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(
                    progress.ifBlank {
                        if (busy == BUSY_ETF_ASK) "Updating everything Claude will read…"
                        else "Screening funds…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Ask Claude updates your prices, this ranking and what the funds hold, then opens " +
                "the share menu with one file: pick Claude and send it in a new chat - it needs " +
                "no explanation. Claude makes a file back: share it to Portfolio, or save it " +
                "and tap Import review.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** "today" / "yesterday" / "3 days ago" by calendar day in New York - the market's day. */
internal fun reviewAge(writtenAt: Long, now: Long = System.currentTimeMillis()): String {
    if (writtenAt <= 0L) return ""
    val ny = java.time.ZoneId.of("America/New_York")
    val days = java.time.temporal.ChronoUnit.DAYS.between(
        java.time.Instant.ofEpochMilli(writtenAt).atZone(ny).toLocalDate(),
        java.time.Instant.ofEpochMilli(now).atZone(ny).toLocalDate()
    )
    return when {
        days <= 0L -> "today"
        days == 1L -> "yesterday"
        else -> "$days days ago"
    }
}

/** Whole calendar days since the review was written; 0 when unknown or today. */
internal fun reviewAgeDays(writtenAt: Long, now: Long = System.currentTimeMillis()): Long {
    if (writtenAt <= 0L) return 0L
    val ny = java.time.ZoneId.of("America/New_York")
    return java.time.temporal.ChronoUnit.DAYS.between(
        java.time.Instant.ofEpochMilli(writtenAt).atZone(ny).toLocalDate(),
        java.time.Instant.ofEpochMilli(now).atZone(ny).toLocalDate()
    ).coerceAtLeast(0L)
}

/**
 * CLAUDE'S REVIEW, OVER ITS LIST - and the switch between that list and the app's ranking.
 *
 * The switch is the "refresh the ETF section according to Claude's review" half of the
 * request without throwing the app's own ranking away: Claude's list is what the tab shows
 * after an import, and the app's measured ranking is one tap away rather than gone. [onRemove]
 * only ASKS - the confirmation lives at the screen level, for the reason [ResearchScreen]'s
 * engine dialogs give (a dialog saved inside a lazy item can reappear on its own).
 */
@Composable
internal fun EtfReviewHeader(
    review: EtfReview,
    view: String,
    appCount: Int,
    onView: (String) -> Unit,
    onRemove: () -> Unit,
    onOpenUrl: (String, String) -> Unit,
    now: Long = System.currentTimeMillis()
) {
    StatCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "CLAUDE'S ETF REVIEW",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = accentText,
                modifier = Modifier.weight(1f)
            )
            val age = reviewAge(review.writtenAt, now)
            Text(
                listOf(
                    if (age.isNotBlank()) "written $age" else "",
                    review.via
                ).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        Spacer(Modifier.height(8.dp))
        val labels = listOf(
            ETF_VIEW_CLAUDE to "Claude's list (${review.picks.size})",
            ETF_VIEW_APP to "App's ranking" + if (appCount > 0) " ($appCount)" else ""
        )
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { i, (key, label) ->
                SegmentedButton(
                    selected = view == key,
                    onClick = { onView(key) },
                    shape = SegmentedButtonDefaults.itemShape(index = i, count = labels.size),
                    label = {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                    }
                )
            }
        }

        val days = reviewAgeDays(review.writtenAt, now)
        if (days >= ETF_REVIEW_OLD_DAYS) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Written $days days ago - prices, holdings and news have moved since. Ask " +
                    "Claude again for a current list.",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = redText
            )
        }

        if (view == ETF_VIEW_CLAUDE) {
            if (review.summary.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(review.summary, style = MaterialTheme.typography.bodyMedium)
            }
            ExpandableText("Claude's market view", review.marketView, key = "mv")
            ExpandableText("Your portfolio, as Claude sees it", review.portfolioFit, key = "pf")
            if (review.sources.isNotEmpty()) {
                var open by rememberSaveable { mutableStateOf(false) }
                ToggleLine(
                    if (open) "Hide sources" else "Sources Claude used (${review.sources.size})",
                    open
                ) { open = !open }
                if (open) review.sources.forEach { s ->
                    val url = sourceUrl(s)
                    Text(
                        "- $s",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (url != null) accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (url == null) Modifier.padding(vertical = 2.dp)
                        else Modifier.fillMaxWidth().minTapTarget()
                            .clickable(role = Role.Button) { onOpenUrl(url, url) }
                            .padding(vertical = 2.dp)
                    )
                }
            }
            ExpandableText("Claude's notes", review.notes, key = "nt")
            if (review.dropped.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Left out on import: " + review.dropped.joinToString("; "),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Spacer(Modifier.height(8.dp))
            Text(
                "Showing the app's own measured ranking. Claude's picks are marked on their " +
                    "cards; switch back to see its order and reasons.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = onRemove) { Text("Remove this review") }
    }
}

/**
 * The link inside a source line, if it has one - Claude writes "Title - Publisher - date - URL"
 * as often as a bare URL, and both should open. Trailing punctuation is not part of a link.
 */
internal fun sourceUrl(s: String): String? =
    Regex("https?://[^\\s<>\"]+").find(s)?.value?.trimEnd('.', ',', ')', ';', ']')

/** A labelled paragraph behind a one-line toggle; draws nothing when [text] is blank. */
@Composable
private fun ExpandableText(label: String, text: String, key: String) {
    if (text.isBlank()) return
    var open by rememberSaveable(key) { mutableStateOf(false) }
    // "Hide your portfolio..." but "Hide Claude's notes" - a name keeps its capital.
    val hide = if (label.startsWith("Claude")) label else label.replaceFirstChar { it.lowercase() }
    ToggleLine(if (open) "Hide $hide" else label, open) { open = !open }
    if (open) Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 4.dp))
}

/** The expander line every toggle in this file uses - a full tap target with a button role. */
@Composable
private fun ToggleLine(text: String, open: Boolean, onClick: () -> Unit) {
    Text(
        (if (open) "▾ " else "▸ ") + text,
        style = MaterialTheme.typography.labelLarge,
        color = accentText,
        modifier = Modifier
            .fillMaxWidth()
            .minTapTarget()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp)
    )
}

/** Claude's verdict as a colour: buys green, hold neutral, avoid red - the text palette. */
@Composable
internal fun verdictColor(verdict: String): Color = when (verdict) {
    EtfPick.STRONG_BUY, EtfPick.BUY -> greenText
    EtfPick.AVOID -> redText
    else -> MaterialTheme.colorScheme.onSurfaceVariant
}

/** "STRONG BUY" / "BUY" / "HOLD" / "AVOID", or blank when Claude wrote none. */
internal fun verdictLabel(verdict: String): String = verdict.uppercase(Locale.US)

/** "Conviction 8/10 · core · suggested 20% · US large blend" - whatever Claude filled in. */
internal fun pickMeta(p: EtfPick): String = listOf(
    if (p.conviction > 0) "Conviction ${p.conviction}/10" else "",
    p.role,
    if (p.allocationPct > 0.0) "suggested ${fmtAlloc(p.allocationPct)} of the portfolio" else "",
    p.category
).filter { it.isNotBlank() }.joinToString(" · ")

/** 20.0 -> "20%", 2.5 -> "2.5%". */
internal fun fmtAlloc(v: Double): String =
    if (v == Math.floor(v)) "${v.toLong()}%" else String.format(Locale.US, "%.1f%%", v)

/**
 * ONE OF CLAUDE'S PICKS, joined with the app's own numbers for the same fund.
 *
 * [row] is the app's row for the symbol - from its top forty or from the funds it scored
 * outside them ([com.tj.portfolio.data.ResearchSet.etfOthers]) - or null when the app has no
 * numbers for it (a fund Yahoo carries no fund data for, or one still being scored right after
 * the import). [appRank] is its place in the app's top forty, 0 when outside.
 */
@Composable
internal fun EtfPickCard(
    pick: EtfPick,
    row: ResearchRow?,
    appRank: Int,
    owned: Boolean,
    followed: Boolean,
    held: Set<String>,
    onOpen: (String) -> Unit
) {
    val vc = verdictColor(pick.verdict)
    Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
        StatCard(modifier = Modifier.clickable { onOpen(pick.symbol) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // CLAUDE'S RANK, IN A CIRCLE THAT SAYS SO - never the app's SCORE circle, which
                // is a measured number on a different scale (see [ResearchRow.conviction]).
                val labelFits = LocalDensity.current.fontScale <= 1.15f
                Column(
                    Modifier
                        .size(46.dp)
                        .background(vc.copy(alpha = 0.16f), CircleShape)
                        .semantics(mergeDescendants = true) {
                            contentDescription = "Claude's number ${pick.rank} pick" +
                                (if (pick.verdict.isNotBlank()) ", ${pick.verdict}" else "") +
                                (if (pick.conviction > 0) ", conviction ${pick.conviction} out of 10" else "")
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (labelFits) Text(
                        "CLAUDE", color = vc, fontWeight = FontWeight.Bold,
                        fontSize = 7.sp, lineHeight = 8.sp, maxLines = 1
                    )
                    AutoFitNumber(
                        "#${pick.rank}",
                        color = vc,
                        style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 18.sp),
                        fontWeight = FontWeight.Bold,
                        minSp = 10
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(pick.symbol, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        if (pick.verdict.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Chip(verdictLabel(pick.verdict), vc)
                        }
                        if (owned || followed) {
                            Spacer(Modifier.width(6.dp))
                            Chip(if (owned) "OWNED" else "FOLLOWING", accentText)
                        }
                    }
                    val name = pick.name.ifBlank { row?.name.orEmpty() }
                    if (name.isNotBlank()) Text(
                        name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (row != null && row.price > 0) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.price(row.price), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        if (row.changePct != 0.0) Text(
                            Fmt.pctSigned(row.changePct),
                            color = signColor(row.changePct),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            val meta = pickMeta(pick)
            if (meta.isNotBlank()) Text(
                meta,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )

            // --- CLAUDE'S CASE, labelled as Claude's, in the same tinted box the rest of the
            // app uses for anything a model wrote.
            if (pick.why.isNotBlank() || pick.risks.isNotBlank() || pick.portfolioNote.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Accent.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    if (pick.why.isNotBlank()) {
                        Text("CLAUDE'S CASE", style = MaterialTheme.typography.labelSmall,
                            color = accentText, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(3.dp))
                        Text(pick.why, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (pick.risks.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        LabelledLine("Risks", pick.risks)
                    }
                    if (pick.portfolioNote.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        LabelledLine("For your portfolio", pick.portfolioNote)
                    }
                    if (pick.alternatives.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        LabelledLine("Similar funds", pick.alternatives.joinToString(", "))
                    }
                }
            }

            // --- THE APP'S OWN NUMBERS FOR THE SAME FUND, in their own labelled block.
            Spacer(Modifier.height(9.dp))
            Text(
                when {
                    row == null -> "THE APP HAS NOT SCORED THIS FUND"
                    row.score <= 0 -> "THE APP'S NUMBERS"
                    appRank > 0 -> "THE APP'S SCORE ${row.score}/100 · #$appRank IN ITS RANKING"
                    else -> "THE APP'S SCORE ${row.score}/100 · OUTSIDE ITS TOP 40"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = if (row != null && row.score > 0) scoreColor(row.score)
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (row == null) {
                Text(
                    "Funds Claude names are scored right after an import and on every rebuild - " +
                        "this one had no fund data from Yahoo yet. Its own page may still have a " +
                        "price and holdings.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            row?.etf?.let { f ->
                EtfFactsGrid(f)
                EtfInsights(pick.symbol, f, held, reasons = row.reasons)
            }
        }
    }
}

/** "Risks: ..." with the label in bold, as one paragraph. */
@Composable
private fun LabelledLine(label: String, text: String) {
    Text(
        androidx.compose.ui.text.buildAnnotatedString {
            pushStyle(androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold))
            append("$label: ")
            pop()
            append(text)
        },
        style = MaterialTheme.typography.bodySmall
    )
}

/** The funds Claude would not buy now. Owned ones first - those are the ones to act on. */
@Composable
internal fun EtfAvoidCard(
    avoid: List<EtfAvoid>,
    owned: Set<String>,
    onOpen: (String) -> Unit
) {
    if (avoid.isEmpty()) return
    val ordered = avoid.distinctBy { it.symbol }.sortedByDescending { it.symbol in owned }
    Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
        StatCard {
            Text(
                "CLAUDE WOULD AVOID FOR NOW",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = redText
            )
            Spacer(Modifier.height(4.dp))
            ordered.forEach { a ->
                Column(
                    Modifier
                        .fillMaxWidth()
                        .minTapTarget()
                        .clickable(role = Role.Button) { onOpen(a.symbol) }
                        .padding(vertical = 4.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.symbol, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        if (a.symbol in owned) {
                            Spacer(Modifier.width(6.dp))
                            Chip("OWNED", accentText)
                        }
                    }
                    if (a.why.isNotBlank()) Text(
                        a.why,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/** One pillar of the app's ETF score, for [EtfInsights]: its name, points and ceiling. */
internal data class PillarLine(val label: String, val points: Double, val max: Double, val known: Boolean = true)

/**
 * The seven pillars in the order the score adds them, with the ones the app could not measure
 * flagged rather than shown as zero (an unread holdings list is "not checked", not 0/8).
 */
internal fun pillarLines(p: EtfPillars): List<PillarLine> = listOf(
    PillarLine("Long-run return", p.longRun, EtfPillars.MAX_LONG_RUN, p.withHistory || p.longRun > 0.0),
    PillarLine("1-year holds that paid", p.consistency, EtfPillars.MAX_CONSISTENCY, p.withHistory),
    PillarLine("Momentum", p.momentum, EtfPillars.MAX_MOMENTUM),
    PillarLine("Return for the risk", p.riskAdjusted, EtfPillars.MAX_RISK_ADJUSTED, p.withHistory),
    PillarLine("Cost", p.cost, EtfPillars.MAX_COST),
    PillarLine("Size & trading", p.quality, EtfPillars.MAX_QUALITY),
    PillarLine("Strength of holdings", p.holdings, EtfPillars.MAX_HOLDINGS, p.holdingsChecked)
)

/**
 * The share of a fund's listed top holdings that Tj already owns directly, and which ones -
 * "you already own AAPL and MSFT, 13.6% of this fund". Weights are fractions of the fund.
 */
internal fun ownedOverlap(symbol: String, f: EtfFacts, held: Set<String>): Pair<List<String>, Double> {
    val top = f.holdings?.top.orEmpty()
    if (top.isEmpty() || held.isEmpty()) return emptyList<String>() to 0.0
    val mine = top.filter { h ->
        val s = h.symbol.uppercase(Locale.US)
        s.isNotBlank() && s != symbol.uppercase(Locale.US) && s in held
    }
    return mine.map { it.symbol.uppercase(Locale.US) }.distinct() to mine.sumOf { it.weight }
}

/**
 * WHAT THE SCORE IS MADE OF, AND WHAT THE FUND HOLDS - under the facts grid on every fund
 * card. One line always (the app's one-line read, and any overlap with stocks Tj already owns,
 * which is the portfolio question a fund card is most often read for); the breakdown and the
 * holdings list one tap away, so forty cards stay scannable.
 *
 * [reasons] are drawn inside the breakdown only when the caller does not draw them itself
 * (Claude's pick cards, which lead with Claude's case instead).
 */
@Composable
internal fun EtfInsights(
    symbol: String,
    f: EtfFacts,
    held: Set<String>,
    reasons: List<String> = emptyList()
) {
    if (f.read.isNotBlank()) {
        Spacer(Modifier.height(6.dp))
        Text(
            f.read.replaceFirstChar { it.uppercase() },
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold
        )
    }
    val returnsNote = returnsSourceNote(f)
    if (returnsNote.isNotBlank()) Text(
        returnsNote,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val (mine, share) = ownedOverlap(symbol, f, held)
    if (mine.isNotEmpty()) {
        Spacer(Modifier.height(3.dp))
        Text(
            "You already own " + mine.joinToString(", ") +
                " directly - ${pct0(share * 100)} of this fund",
            style = MaterialTheme.typography.bodySmall,
            color = accentText
        )
    }
    val p = f.pillars
    val h = f.holdings
    if (p == null && h == null && reasons.isEmpty()) return
    var open by rememberSaveable(symbol) { mutableStateOf(false) }
    ToggleLine(
        if (open) "Hide the breakdown"
        else listOfNotNull(
            if (p != null) "Score breakdown" else null,
            if (h != null && h.top.isNotEmpty()) "top holdings" else null,
            if (p == null && (h == null || h.top.isEmpty())) "Details" else null
        ).joinToString(" & "),
        open
    ) { open = !open }
    if (!open) return
    if (p != null) {
        pillarLines(p).forEach { line -> PillarBar(line) }
        if (!p.withHistory) Text(
            "Scored without price history this time (the history feed did not answer), so " +
                "consistency and risk could not be measured.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    if (h != null) {
        val mix = listOf(
            "Stocks" to h.stockPct, "Bonds" to h.bondPct, "Cash" to h.cashPct, "Other" to h.otherPct
        ).filter { it.second >= 0.005 }
        if (mix.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                mix.joinToString(" · ") { "${it.first} ${pct0(it.second * 100)}" } +
                    (if (h.investmentGradePct >= 0) " · ${pct0(h.investmentGradePct * 100)} of bonds investment grade" else ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (h.top.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                "TOP HOLDINGS" + (if (h.topPct > 0) " - ${pct0(h.topPct * 100)} OF THE FUND" else ""),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            h.top.forEach { t ->
                val sym = t.symbol.uppercase(Locale.US)
                Row(Modifier.fillMaxWidth().padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        sym.ifBlank { DASH_GLYPH },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (sym in held) accentText else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.widthIn(min = 56.dp)
                    )
                    Text(
                        t.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 6.dp)
                    )
                    Text(
                        String.format(Locale.US, "%.1f%%", t.weight * 100),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            val strength = listOfNotNull(
                if (h.buyRatedPct >= 0) "${pct0(h.buyRatedPct * 100)} of that weight rated Buy by analysts" else null,
                if (h.above200Pct >= 0) "${pct0(h.above200Pct * 100)} above its 200-day average" else null
            )
            if (strength.isNotEmpty()) Text(
                strength.joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
    if (reasons.isNotEmpty()) {
        Spacer(Modifier.height(6.dp))
        reasons.forEach { line ->
            Row(Modifier.padding(vertical = 1.dp)) {
                Text("-", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.widthIn(min = 12.dp))
                Text(line, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

/** One pillar as a labelled bar: name, a bar of points over the ceiling, and "12/20". */
@Composable
private fun PillarBar(line: PillarLine) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = if (line.known)
                    "${line.label}: ${line.points.toInt()} of ${line.max.toInt()} points"
                else "${line.label}: not measured"
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            line.label,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.46f)
        )
        if (line.known) {
            val frac = if (line.max > 0) (line.points / line.max).toFloat().coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(
                progress = { frac },
                modifier = Modifier.weight(0.36f).height(6.dp),
                color = scoreColor((frac * 100).toInt()),
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                drawStopIndicator = {}
            )
            Text(
                "${Fmt.oneDp(line.points).removeSuffix(".0")}/${line.max.toInt()}",
                style = MaterialTheme.typography.labelSmall,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(0.18f)
            )
        } else {
            Text(
                "not checked",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(0.54f)
            )
        }
    }
}

private const val DASH_GLYPH = "—"

/** 12.345 -> "12%". */
private fun pct0(v: Double): String = String.format(Locale.US, "%.0f%%", v)

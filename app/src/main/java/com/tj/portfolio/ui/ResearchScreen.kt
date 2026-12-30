package com.tj.portfolio.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SecondaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tj.portfolio.data.ResearchRow
import com.tj.portfolio.data.ResearchSet
import com.tj.portfolio.util.Fmt

/**
 * One of the lists, as a tab.
 *
 * ROUND 56: they used to be stacked in one scroll, and reaching the last one meant scrolling
 * past a header and twenty tall cards - each carries its own reason lines and often a Claude
 * paragraph. Tabs make each list one gesture away and keep the scroll position of the one you
 * were reading.
 *
 * ROUND 66 REMOVED THE "WORST" TAB. Its premise was that a failing company could be paired
 * with something buyable that shorts it. Measured against Yahoo in September 2026: 16 of 20
 * high-momentum mega-caps have a US single-stock inverse fund, and 2 of 40 beaten-down names
 * do - one of those two only on London and Milan listings a US account cannot buy. Issuers
 * launch these products on whatever retail trades heavily, not on companies in trouble, so
 * the section could not be made actionable and is gone rather than misleading.
 *
 * The data layer is otherwise untouched: the remaining lists are still built by the same
 * single pass, and `PAGE` rows of each are still the only ones that cost per-row requests.
 */
private enum class Section(
    val key: String,
    val tab: String,
    val blurb: String
) {
    TRENDING(
        ResearchSet.SECTION_TRENDING, "Trending",
        "r/wallstreetbets mentions blended with how often each name appears in today's " +
            "market headlines."
    ),
    BEST(
        ResearchSet.SECTION_BEST, "Best",
        "Forward earnings growth, a forward multiple that has not priced it in, price above " +
            "the 50- and 200-day averages, and analyst consensus."
    ),
    /**
     * BEST ETFS (Round 63). The third list, and the only one built on its own clock.
     *
     * Its blurb leads with what it is RANKED ON rather than with what it contains, because
     * the honest headline for a fund list is the weighting: five- and three-year annualised
     * returns above anything recent, and cost counted against them.
     */
    ETFS(
        ResearchSet.SECTION_ETF, "ETFs",
        // REWRITTEN 2026-12-05 with the ranking it describes: what a buy-and-hold investor
        // keeps, measured from five years of weekly prices and the fund's own holdings, not
        // just the screen's published returns. See audits/2026-12-05/DESIGN.md.
        "Funds ranked for buying today and holding: five years of total return, how often a " +
            "one-year hold made money and beat cash, momentum, return for the risk taken, " +
            "cost, size and trading, and the strength of what the fund holds. Leveraged and " +
            "inverse funds are left out, and only the best-scoring fund of each exposure " +
            "appears - the others are named on its card. Past returns do not promise future ones."
    ),
    /**
     * DAY TRADING (Round 67) - today's stocks OBJECTIVELY IN PLAY, not a price prediction.
     * See `net/ResearchScore.kt`'s `dayTrading()` header for the feasibility finding this
     * blurb is written from, and why it says "in play" and never "will rise".
     */
    DAY_TRADING(
        ResearchSet.SECTION_DAY_TRADING, "Day Trading",
        // NO BLURB (2026-09-23b). Tj: "There is a long paragraph at the top of this day
        // trading section beginning with 'stocks $2 a share or more'. Delete that whole
        // paragraph because I don't need it and it takes up space." Its place at the top is
        // taken by the Claude-app buttons he asked to have there instead. What it said is
        // still where it matters: every card labels its plan "computed, not a forecast", and
        // the footnote under the list says the same in one line.
        ""
    );

    fun rowsIn(set: ResearchSet): List<ResearchRow> = when (this) {
        TRENDING -> set.trending
        BEST -> set.best
        ETFS -> set.etfs
        DAY_TRADING -> set.dayTrading
    }
}

/**
 * THE RESEARCH SCREEN - the second half of the Watch tab (Round 54, retabbed in Round 56).
 *
 * Three tabs, ten rows each, and a button under each that reveals ten more. Nothing beyond
 * ten is loaded until that button is pressed: the list itself is already in memory, but the
 * per-row lookup that costs requests - analyst consensus, on the Best list only - is spent
 * on rows that are actually on screen. That was TJ's explicit rule and it is enforced in
 * [PortfolioViewModel.showMoreResearch], not just in this layout.
 *
 * Every row shows the app's own score AND the reason lines behind it, before any Claude
 * involvement. Claude's paragraph, when it arrives, is drawn UNDER those lines and labelled,
 * so it is always clear which half of the row is arithmetic and which half is a model's
 * opinion.
 *
 * WHAT IS PINNED AND WHAT SCROLLS. The title row and the tab row do not scroll, so the tabs
 * are reachable from anywhere in a long list. Everything else - the section blurb, the cards,
 * the Load-more button, the Claude tools and the sources note - is inside the LazyColumn, and
 * the Claude tools sit at the BOTTOM rather than the top: they were the tallest thing on the
 * screen and they stood between the user and the lists, which is most of what made the old
 * single-scroll layout feel long.
 */
@Composable
fun ResearchScreen(
    vm: PortfolioViewModel,
    state: UiState,
    onOpen: (String) -> Unit,
    onOpenUrl: (String, String) -> Unit
) {
    val set by vm.research.collectAsState()
    val busy by vm.researchBusy.collectAsState()
    val error by vm.researchError.collectAsState()
    val shown by vm.researchShown.collectAsState()
    var howTo by remember { mutableStateOf(false) }
    val dayTradingStats by vm.dayTradingStats.collectAsState()
    val dayTradingStatsLoading by vm.dayTradingStatsLoading.collectAsState()
    // Claude's ETF review and the ETF passes' progress line (2026-12-05).
    val etfReview by vm.etfReview.collectAsState()
    val etfView by vm.etfView.collectAsState()
    val etfProgress by vm.etfProgress.collectAsState()
    // The learning loop (2026-09-24c).
    val engine by vm.engine.collectAsState()
    val engineReview by vm.engineReview.collectAsState()
    val engineEvidence by vm.engineEvidence.collectAsState()
    val engineApplying by vm.engineApplying.collectAsState()

    // Persisted rather than remembered: this screen leaves composition every time the user
    // visits another bottom-bar tab, so a plain `remember` would drop them back on Trending
    // constantly. Same treatment the Watchlist / Research sub-tab already gets.
    // `getOrElse`, not `[...]` (Round 66 audit, RES-6). `researchTab()` clamps against
    // `ResearchSet.SECTIONS` and this indexes the `Section` ENUM - two lists declared in two
    // files with nothing binding their order or length. The guard added after the last tab
    // accident therefore does not protect the array access it was written for: the next edit
    // that touches one list and not the other returns an index the enum does not have, and
    // the crash comes from a value in the DATABASE, so it repeats on every launch. Reading it
    // defensively at the one use site costs nothing and cannot be got wrong twice.
    var section by remember {
        mutableStateOf(Section.entries.getOrElse(vm.researchTab()) { Section.TRENDING })
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importPicked(uri, vm::importResearchFile)
    }

    // THE ETF TAB'S OWN PICKER (2026-12-05): its errors talk about ETF reviews - a research or
    // day-trading answer picked here by mistake is named as the wrong file, not half-applied.
    val etfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) vm.importPicked(uri, vm::importEtfReview)
    }
    // At the SCREEN level, like the engine confirmations below (UI-24).
    var confirmRemoveReview by rememberSaveable { mutableStateOf(false) }
    if (confirmRemoveReview) ConfirmDialog(
        title = "Remove Claude's ETF review?",
        message = "The ETF tab goes back to the app's own ranking. Ask Claude again any time " +
            "for a new review.",
        confirmText = "Remove",
        onDismiss = { confirmRemoveReview = false },
        onConfirm = { confirmRemoveReview = false; vm.removeEtfReview() }
    )

    // Both prompt buttons finish in the share sheet - see [launchPromptShare].
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val sharePrompt: (PromptOut) -> Unit = { out -> launchPromptShare(ctx, out) { vm.toast(it) } }

    // A Claude answer shared INTO the app names the section it filled (2026-09-23b). `section`
    // is remembered here, so a screen already showing when the share lands has to be told.
    val researchJump by vm.researchJump.collectAsState()
    LaunchedEffect(researchJump) {
        researchJump?.let { i ->
            section = Section.entries.getOrElse(i) { section }
            vm.researchJumpHandled()
        }
    }

    // ---- BUILD WHAT IS BEING LOOKED AT, AND NOTHING ELSE (Round 63).
    //
    // This used to live in `WatchTab` as a single `loadResearch()` on first sight, which was
    // right when every list came from one pass. It is not any more: the ETF list is its own
    // ten requests on its own six-hour clock, and someone who left the app on the ETFs tab
    // would have paid eighteen stock requests on every launch to fill lists they were not
    // looking at - and still had no fund data.
    //
    // Both calls are cheap when there is nothing to do: each returns immediately if its own
    // cache is inside its own TTL, so switching between tabs costs nothing at all.
    // KEYED ON `busy` AS WELL AS ON THE SECTION, and that is not decoration.
    //
    // Both passes share one busy flag - they are two builds of the same screen and only one
    // may run at a time - so a request made while the other is in flight is DROPPED, not
    // queued. Opening the ETFs tab a second after the stock pass started therefore did
    // nothing at all, and nothing ever came back to it: the tab sat empty until the user
    // switched away and returned, or pulled down. Re-evaluating when the flag clears is the
    // retry. It cannot loop: both calls return immediately when their own cache is inside
    // its own TTL, and immediately again while anything is building.
    LaunchedEffect(section, busy) {
        if (section == Section.ETFS) vm.loadEtfs() else vm.loadResearch()
    }

    // ---- LIVE DAY-TRADING TECHNICALS, ONLY WHILE THAT TAB IS THE ONE ON SCREEN (Round 68).
    //
    // Tj: "it can do this all automatically, but only when I have that tab open... The
    // feature should be asleep when I'm not using it." `DisposableEffect`'s `onDispose` covers
    // BOTH ways that stops being true: switching to another Research sub-tab (a new `section`
    // value disposes the old effect before running the new one) and leaving the Research
    // screen entirely (composition tears down, `onDispose` still runs). The app backgrounding
    // is covered separately - `startDayTradingLive` runs on `fgScope`, which
    // `setForeground(false)` cancels outright regardless of which tab was open.
    DisposableEffect(section) {
        // Kept from when it started: by the time this is disposed, `section` is the NEW tab, so the
        // stop never ran and the 30-second loop went on (F17).
        val live = section == Section.DAY_TRADING
        if (live) vm.startDayTradingLive()
        onDispose { if (live) vm.stopDayTradingLive() }
    }

    // The tuning card's counts arrive with every stats publish (UI-17); a change of engine moves
    // "since the change in force", so that alone asks for a recount.
    LaunchedEffect(section, engine.version) {
        if (section == Section.DAY_TRADING) vm.refreshEngineEvidence()
    }
    // A Claude tuning answer waiting for approval - shared in or imported (2026-09-24c).
    engineReview?.let { review ->
        EngineReviewDialog(review, applying = engineApplying,
            onApply = { vm.applyEngineReview() }, onDismiss = { vm.dismissEngineReview() })
    }
    // Undo / revert confirmations live at the SCREEN level (UI-24): inside the lazy "tools" item a
    // saved dialog could reappear on its own after a rotation scrolled that item out of view.
    var engineConfirm by rememberSaveable { mutableStateOf("") }
    if (engineConfirm.isNotEmpty()) EngineConfirmDialog(
        kind = engineConfirm,
        state = engine,
        onConfirm = {
            if (engineConfirm == ENGINE_UNDO) vm.undoEngineChange(engine.version) else vm.revertEngine(engine.version)
            engineConfirm = ""
        },
        onDismiss = { engineConfirm = "" }
    )
    // The tuning card's own file picker (UI-19): its errors speak about tuning answers, not research.
    val enginePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importPicked(uri, vm::importEngineFile)
    }

    // ---- "UP TODAY" IS ONLY TRUE WHEN THE MARKET ACTUALLY HAD A TODAY (Round 68 bug fix).
    //
    // Tj: "the market is currently closed and yet the stocks claim to be 'already up today'
    // which makes no sense." The NUMBER was always right - `changePct` is last-close-vs-
    // current, which is what it has to be at any hour - the wording around it was not. A
    // pure, cheap read of the wall clock, so it is current on every recomposition (which the
    // live loop above now drives every 30 seconds anyway) without needing its own state.
    val marketPhase = com.tj.portfolio.net.MarketClock.phase()
    val sessionSuffix = when (marketPhase) {
        com.tj.portfolio.net.MarketClock.Phase.OPEN -> ""
        com.tj.portfolio.net.MarketClock.Phase.EXTENDED -> " - extended hours"
        com.tj.portfolio.net.MarketClock.Phase.CLOSED -> " - last session"
    }

    // ROUND 70: "click on each stock and there is an explanation" no longer opens a dialog of
    // its own. Tapping a Day Trading card now goes through the SAME `onOpen` every other list
    // uses, to the stock's own [DetailScreen] - which draws this exact explanation (via
    // [DayTradingPlanContent], re-derived live from `vm.research` the same way this dialog used
    // to be) at the top of its Overview tab, plus the tabs Tj asked for. See TASKS.md Part 6.
    //
    // COLLECTED ONLY ON THE DAY TRADING TAB, not unconditionally. `vm.charts`/`vm.chartLoading`
    // are app-wide maps that change on every chart fetch anywhere in the app - a detail screen
    // finishing its own fetch after the user navigated back, a sparkline adoption - and
    // subscribing to them while looking at Trending, Best or ETFs would recompose this whole
    // screen, LazyColumn and all, for a card three sections has no chart on. The `if` is a
    // conditional COMPOSABLE CALL, which Compose supports directly: leaving the Day Trading tab
    // tears the subscription down instead of merely ignoring what it delivers.
    // STATE OBJECTS KEPT, NOT UNWRAPPED HERE (optimization pass). Reading `.value` at this
    // point used to bind the invalidation to THIS function's own scope, so a single chart
    // landing anywhere recomposed every visible Day Trading card - the whole list, for one
    // row's data. Handing each item the `State` itself lets its own `derivedStateOf` below read
    // `.value` from inside its own per-row scope, so only the row whose OWN chart actually
    // changed recomposes. Still a conditional composable call, so the subscription still tears
    // down the moment the tab is not Day Trading, exactly as before.
    val chartMapState = if (section == Section.DAY_TRADING) vm.charts.collectAsState() else null
    val chartLoadingState = if (section == Section.DAY_TRADING) vm.chartLoading.collectAsState() else null

    // KEYED ON ALL THREE CLOCKS. `etfGenerated` was missing, so on the ETFs tab the
    // watched/held set - two SQLite reads, which is why it is remembered at all - was only
    // recomputed when the STOCK pass ran, and a fund just added to the watchlist could show no
    // FOLLOWING chip until then.
    // AND ON THE LISTS THEMSELVES (F37): a stock bought or followed showed no chip until the next pass.
    val mine = state.rows.map { it.symbol to it.watchOnly }
    val watched = remember(set.generated, set.etfGenerated, set.explained, mine) {
        vm.watchedSymbols() + vm.heldSymbols()
    }
    // WHAT TJ OWNS, apart from what he watches (2026-12-05) - the ETF cards say OWNED, and name
    // the stocks he already holds directly inside a fund. Keyed like `watched`, plus the review.
    val held = remember(set.generated, set.etfGenerated, set.explained, etfReview, mine) { vm.heldSymbols() }
    // CLAUDE'S LIST OR THE APP'S - only on the ETF tab, only while a review exists.
    val review = etfReview
    val claudeView = section == Section.ETFS && review != null && etfView == ETF_VIEW_CLAUDE
    // The app's row for every fund it scored - top forty first, so a symbol in both keeps its
    // top-forty row - and each top-forty fund's place, for Claude's pick cards.
    val etfRowBySymbol = remember(set.etfs, set.etfOthers) {
        LinkedHashMap<String, ResearchRow>().apply {
            set.etfOthers.forEach { put(it.symbol, it) }
            set.etfs.forEach { put(it.symbol, it) }
        }
    }
    val etfAppRank = remember(set.etfs) {
        set.etfs.distinctBy { it.symbol }.withIndex().associate { it.value.symbol to it.index + 1 }
    }
    val claudeSymbols = remember(review) { review?.symbols?.toSet().orEmpty() }
    // ---- DE-DUPLICATED ONCE, HERE, SO EVERY COUNT ON THE SCREEN AGREES.
    //
    // It used to happen inside `items(...)`, which meant the tab badge, the "Load N more
    // (M left)" button and the "that is all N this pass found" footer were all counting rows
    // that the list would then drop. The keyed `LazyColumn` below is the reason the
    // de-duplication has to exist at all - handed one key twice it throws, and the bad set is
    // written straight to the cache, so the tab would keep crashing on every launch.
    val rows = remember(set, section) { section.rowsIn(set).distinctBy { it.symbol } }
    val visibleCount = shown[section.key] ?: ResearchSet.PAGE

    // SWIPE BETWEEN SECTIONS (screens idea 2, 2026-09-24b) - Trending / Best / ETFs / Day
    // Trading, the way Yahoo Finance's screener tabs move. This handler sits inside the app's
    // tab swipe and claims a sideways drag first, so on Research a swipe changes the SECTION;
    // the tab bar still changes the tab.
    Column(Modifier.fillMaxSize().swipeBetweenTabs(
        enabled = true,
        current = section.ordinal,
        tabCount = Section.entries.size,
        onSwitch = { i -> section = Section.entries[i]; vm.setResearchTab(i) }
    )) {

        // ------------------------------------------------ pinned title + status
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 10.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // ---- THE BUTTON IS MEASURED FIRST (Round 63 sweep).
            //
            // Four unweighted children in a `Row` are measured in order against the remaining
            // width, so the Rebuild button - last in the list - got whatever the title, the
            // spinner and the status line left it. At a large font scale that fell under the
            // 48dp minimum, and at 2x it reached zero: the button rendered but could not be
            // tapped. It is the only way to rebuild the list being viewed other than a
            // pull-down, so losing it is losing the screen's main control.
            //
            // Both texts are weighted now, so the button takes its 52dp first and the words
            // shrink around it.
            Text(
                "Research",
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                // NO WEIGHTED SPACER AFTER THIS. Leaving the old one in place made three
                // weighted children split the row 1:1:2, which pinned the title to an 84dp
                // share against a 93.5dp natural width - so "Research" rendered as
                // "Researc..." at the DEFAULT font scale, beside 140dp of blank. Unused
                // share is not redistributed once every child is weighted.
                //
                // The status text carries the weight instead: it is the only thing here that
                // genuinely has to give, it already ellipsises, and both the title and the
                // button are then measured at what they need.
                modifier = Modifier.padding(end = 8.dp)
            )
            if (busy.isNotEmpty()) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            val researchNow = rememberTickingNow()   // U-Q6: "Updated 5m ago" keeps counting
            Text(
                when (busy) {
                    BUSY_BUILDING -> "Scanning the market..."
                    // The ETF passes report their stage (2026-12-05) - a rebuild now reads five
                    // years of prices and the holdings of the best funds, and takes a while.
                    BUSY_ETFS -> etfProgress.ifBlank { "Screening funds..." }
                    BUSY_ETF_ASK -> etfProgress.ifBlank { "Updating for Claude..." }
                    BUSY_DETAIL -> "Analyst data..."
                    BUSY_EXPLAINING -> "Claude is reading..."
                    else -> {
                        // ITS OWN STAMP. The ETF list is rebuilt on a six-hour clock and the
                        // stock lists on a thirty-minute one, so showing the stock timestamp
                        // over a fund list would claim a freshness the fund list does not have
                        // - and, more often, deny one it does.
                        val at = if (section == Section.ETFS) set.etfGenerated else set.generated
                        if (at > 0) "Updated ${Fmt.relative(at, researchNow)}" else ""
                    }
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                modifier = Modifier.weight(1f)
            )
            // WHICHEVER LIST IS ON SCREEN. The ETF pass and the stock pass are ten and
            // eighteen requests on six-hour and thirty-minute clocks; a refresh button that
            // always rebuilt the stock lists would leave the ETF tab with no way to be
            // refreshed at all, and one that rebuilt both would spend twenty-eight requests
            // to update the ten rows being looked at.
            BigIconButton(
                Icons.Filled.Refresh,
                if (section == Section.ETFS) "Rebuild the fund list" else "Rebuild research"
            ) {
                if (section == Section.ETFS) vm.loadEtfs(force = true)
                else vm.loadResearch(force = true)
            }
        }

        // ------------------------------------------------------ pinned tab row
        // SCROLLABLE SINCE ROUND 63'S SWEEP. A fixed row divides 411dp across FOUR tabs -
        // 102dp each - and "Trending (20)" at 14sp needs more than that from about 1.3x, so it
        // wrapped into Material's fixed 48dp tab height and clipped. The detail screen's tab
        // row is scrollable for the same reason; this one was fixed when it had three tabs and
        // stayed fixed when the fourth arrived.
        SecondaryScrollableTabRow(
            selectedTabIndex = section.ordinal,
            containerColor = MaterialTheme.colorScheme.background,
            edgePadding = 0.dp
        ) {
            Section.entries.forEach { s ->
                // THE SAME COUNT THE LIST WILL DRAW. The tab printed `rows.size` while the
                // list rendered `rows.distinctBy { symbol }` - and the code's own comment
                // says an imported Claude answer can name a ticker twice - so the tab could
                // say "Best (20)" over nineteen cards, with a footer insisting on twenty.
                val count = s.rowsIn(set).distinctBy { it.symbol }.size
                Tab(
                    selected = section == s,
                    onClick = { section = s; vm.setResearchTab(s.ordinal) },
                    text = {
                        Text(
                            if (count > 0) "${s.tab} ($count)" else s.tab,
                            fontSize = 14.sp,
                            fontWeight = if (section == s) FontWeight.Bold else FontWeight.Normal
                        )
                    }
                )
            }
        }

        // A 2 dp placeholder when idle, so the list does not jump (U-Q1).
        if (busy.isNotEmpty()) LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
        else Spacer(Modifier.height(2.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // An error belongs at the top, not buried under twenty cards.
        error?.let {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text(it, color = redText, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { vm.dismissResearchError() }) { Text("Dismiss") }
            }
        }

        Refreshable(
            refreshing = state.pulling(PULL_RESEARCH),
            onRefresh = {
                if (section == Section.ETFS) vm.loadEtfs(force = true)
                else vm.loadResearch(force = true)
            }
        ) {
            // ONE SCROLL STATE PER SECTION, all created unconditionally so each keeps its
            // own position. Sharing a single state means switching from row 40 of Best into
            // a Trending list of 12 rows lands somewhere arbitrary, and switching back loses
            // the place entirely.
            //
            // `rememberLazyListState` rather than a hand-built `LazyListState` in a map:
            // only the remembered form carries a Saver, so these are the positions that
            // actually survive a rotation or a process-death restore. A map of raw
            // `LazyListState()` objects looks equivalent and silently loses all three.
            val trendingState = androidx.compose.foundation.lazy.rememberLazyListState()
            val bestState = androidx.compose.foundation.lazy.rememberLazyListState()
            val etfState = androidx.compose.foundation.lazy.rememberLazyListState()
            val dayTradingState = androidx.compose.foundation.lazy.rememberLazyListState()
            val listState = when (section) {
                Section.TRENDING -> trendingState
                Section.BEST -> bestState
                Section.ETFS -> etfState
                Section.DAY_TRADING -> dayTradingState
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(bottom = 40.dp)
            ) {

                item(key = "blurb") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        // THE FIX TJ ASKED FOR, IN ONE VISIBLE LINE: which session these picks
                        // describe, stated plainly rather than left to be inferred (wrongly)
                        // from an "up X% today" that used to read the same at 3am Sunday as
                        // at 10am Tuesday.
                        if (section == Section.DAY_TRADING) {
                            Text(
                                when (marketPhase) {
                                    com.tj.portfolio.net.MarketClock.Phase.OPEN ->
                                        "Market open - today's picks, live"
                                    com.tj.portfolio.net.MarketClock.Phase.EXTENDED ->
                                        "Extended hours - today's picks so far"
                                    com.tj.portfolio.net.MarketClock.Phase.CLOSED ->
                                        "Market closed - showing the last session's picks"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (marketPhase == com.tj.portfolio.net.MarketClock.Phase.OPEN)
                                    greenText else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            // THE CLAUDE-APP BUTTONS LIVE HERE ON DAY TRADING (2026-09-23b) - Tj
                            // asked for them at the top of this section, where the paragraph
                            // he had deleted used to be, instead of below the whole list.
                            Spacer(Modifier.height(8.dp))
                            ClaudeAppButtons(
                                onMakePrompt = { vm.writeDayTradingPrompt(sharePrompt) },
                                makeEnabled = set.dayTrading.isNotEmpty(),
                                onImport = { filePicker.launch(arrayOf("*/*")) },
                                importEnabled = busy.isEmpty()
                            )
                        }
                        // ASK CLAUDE / IMPORT REVIEW at the top of the ETF tab (2026-12-05), and
                        // Claude's review over its list once one is imported.
                        if (section == Section.ETFS) {
                            EtfAskPanel(
                                busy = busy,
                                progress = etfProgress,
                                hasReview = review != null,
                                onAsk = { vm.askClaudeEtfs(sharePrompt) },
                                onImport = { etfPicker.launch(arrayOf("*/*")) }
                            )
                            if (review != null) {
                                Spacer(Modifier.height(8.dp))
                                EtfReviewHeader(
                                    review = review,
                                    view = etfView,
                                    appCount = rows.size,
                                    onView = { vm.setEtfView(it) },
                                    onRemove = { confirmRemoveReview = true },
                                    onOpenUrl = onOpenUrl
                                )
                            }
                            if (!claudeView) Spacer(Modifier.height(8.dp))
                        }
                        // The blurb describes the APP'S ranking - not drawn over Claude's list.
                        if (section.blurb.isNotBlank() && !claudeView) {
                            Text(
                                section.blurb,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (claudeView && review != null) {
                    // ---- CLAUDE'S LIST (2026-12-05), in Claude's order, each pick joined with
                    // the app's own numbers for the same fund. All of it, not paged: it is at
                    // most forty and it is the list Tj asked for.
                    items(
                        review.picks.distinctBy { it.symbol },
                        key = { "etfpick_${it.symbol}" },
                        contentType = { "etf-pick" }
                    ) { pick ->
                        EtfPickCard(
                            pick = pick,
                            row = etfRowBySymbol[pick.symbol],
                            appRank = etfAppRank[pick.symbol] ?: 0,
                            owned = pick.symbol in held,
                            followed = pick.symbol in watched,
                            held = held,
                            onOpen = onOpen
                        )
                    }
                    if (review.avoid.isNotEmpty()) {
                        item(key = "etfavoid") {
                            EtfAvoidCard(review.avoid, owned = held, onOpen = onOpen)
                        }
                    }
                } else if (rows.isEmpty()) {
                    item(key = "empty") {
                        Text(
                            when {
                                busy.isNotEmpty() -> "Scanning..."
                                section == Section.ETFS ->
                                    "No fund list yet. Pull down, or tap the refresh button: the " +
                                        "app screens about a thousand funds, then reads five years of " +
                                        "prices and the holdings of the best of them. It updates " +
                                        "itself every six hours after that."
                                set.isEmpty ->
                                    "Nothing loaded yet. Pull down, or tap the refresh " +
                                        "button, to scan the market."
                                section == Section.DAY_TRADING ->
                                    "Nothing at $2 a share or more looked objectively in play " +
                                        "on the last pass."
                                else -> "Nothing scored into this list on the last pass."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 24.dp)
                        )
                    }
                } else {
                    // Keyed by section as well as symbol: the same ticker can legitimately
                    // appear in two lists, and a key reused across them would throw. The
                    // `distinctBy` is the second line of defence for the same rule - an
                    // imported Claude answer can name a ticker twice, and a keyed list handed
                    // one key twice takes the whole screen down. `ResearchBridge.merge` also
                    // de-duplicates; this is here so no future path into the list can
                    // reintroduce the crash.
                    items(
                        rows.take(visibleCount),
                        key = { "${section.key}_${it.symbol}" },
                        // One pool for every research card, so a card scrolled off is reused
                        // for the next rather than rebuilt (2026-09-22b speed pass).
                        contentType = { "research-card" }
                    ) { r ->
                        val chartKey = vm.chartKey(r.symbol, com.tj.portfolio.data.ChartRange.D1)
                        // Per-row derived reads (optimization pass): each keeps its own cached
                        // value and only recomposes this ONE card when its own chart/loading
                        // entry actually changes, instead of every card re-reading the whole map
                        // straight out of the outer scope's closure.
                        val dayChart by remember(chartKey) {
                            derivedStateOf { chartMapState?.value?.get(chartKey) }
                        }
                        val dayChartLoading by remember(chartKey) {
                            derivedStateOf { chartLoadingState?.value?.contains(chartKey) == true }
                        }
                        ResearchCard(
                            r, r.symbol in watched,
                            onOpen = onOpen,
                            onOpenUrl,
                            // OWNED, and the stocks Tj holds inside each fund - ETF tab only.
                            owned = section == Section.ETFS && r.symbol in held,
                            held = if (section == Section.ETFS) held else emptySet(),
                            claudePick = section == Section.ETFS && r.symbol in claudeSymbols,
                            sessionSuffix = if (section == Section.DAY_TRADING) sessionSuffix else "",
                            // THE CARD'S OWN 1-DAY CHART (Round 70) - Day Trading only, and null
                            // everywhere else so no other card changes shape. `enrichDayTradingVisible`
                            // is what actually fetches this while the tab is open; the card only draws
                            // whatever has already arrived.
                            dayChart = dayChart,
                            dayChartLoading = dayChartLoading,
                            dayTrading = section == Section.DAY_TRADING
                        )
                    }
                    item(key = "more") {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            if (visibleCount < rows.size) {
                                OutlinedButton(
                                    onClick = { vm.showMoreResearch(section.key) },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "Load ${minOf(ResearchSet.PAGE, rows.size - visibleCount)}" +
                                            " more (${rows.size - visibleCount} left)"
                                    )
                                }
                            } else {
                                Text(
                                    "That is all ${rows.size} this pass found.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    // ---- YOUR FUNDS AND CLAUDE'S PICKS OUTSIDE THE TOP FORTY (2026-12-05).
                    // Scored by the same arithmetic, so every ETF Tj owns has a score even when
                    // it did not make the list - and he can see why not.
                    if (section == Section.ETFS) {
                        val inTop = rows.mapTo(HashSet()) { it.symbol }
                        val others = set.etfOthers.distinctBy { it.symbol }.filter { it.symbol !in inTop }
                        if (others.isNotEmpty()) {
                            item(key = "etfothers_header") {
                                Column(Modifier.padding(horizontal = 16.dp)) {
                                    SectionHeader("Your funds and Claude's picks outside the top ${rows.size}")
                                    Text(
                                        "Scored the same way as the list above - shown so every fund " +
                                            "you own has a score, and you can see why it did not make " +
                                            "the list.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            items(
                                others,
                                key = { "etfother_${it.symbol}" },
                                contentType = { "research-card" }
                            ) { r ->
                                ResearchCard(
                                    r, r.symbol in watched,
                                    onOpen = onOpen,
                                    onOpenUrl,
                                    owned = r.symbol in held,
                                    held = held,
                                    claudePick = r.symbol in claudeSymbols
                                )
                            }
                        }
                    }
                }

                // ------------------------------------- Claude tools and footnotes
                item(key = "tools") {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Text(
                            when (section) {
                                Section.ETFS ->
                                    "About a thousand funds screened on this device from free feeds, and " +
                                        "the best of them read in depth - five years of weekly " +
                                        "prices and what they hold. Scored here, not " +
                                        "recommendations. Ask Claude at the top for a researched " +
                                        "list that weighs today's news and your portfolio."
                                Section.DAY_TRADING ->
                                    "Screened on this device from the same free feeds, right " +
                                        "now - not a prediction of what rises next, and not " +
                                        "recommendations. Ask Claude below for the specific " +
                                        "reason each name is in play today, and the specific " +
                                        "risk that could invalidate it - it can search the web."
                                else ->
                                    "Whole-market lists built on this device from free feeds, and " +
                                        "scored here - not recommendations. Every score shows its " +
                                        "reasons."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        if (section == Section.ETFS) {
                            // THE API-KEY ROUTE TO THE SAME REVIEW (2026-12-05): the same refresh,
                            // the same question and the same parser as Ask Claude at the top,
                            // with no file round trip. The generic "Explain with Claude" no
                            // longer appears here - the ETF list has its own, fuller question.
                            OutlinedButton(
                                onClick = { vm.reviewEtfsWithApi() },
                                enabled = busy.isEmpty(),
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Review with your API key instead") }
                            Text(
                                "Same review as Ask Claude, through the Claude API key in " +
                                    "Settings - no Claude app needed. Web search follows the " +
                                    "setting there.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else Button(
                            onClick = {
                                if (section == Section.DAY_TRADING) vm.explainDayTrading()
                                else vm.explainResearch()
                            },
                            enabled = busy.isEmpty() &&
                                if (section == Section.DAY_TRADING) set.dayTrading.isNotEmpty()
                                else !set.isFullyEmpty,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val explainedBefore = if (section == Section.DAY_TRADING)
                                set.dtExplained > 0 else set.explained > 0
                            Text(if (explainedBefore) "Re-explain with Claude" else "Explain with Claude")
                        }

                        // Day Trading draws these two at the TOP of its list instead (see the
                        // "blurb" item) - drawing them here as well would be two copies of the
                        // same buttons on one screen. So does the ETF tab, as Ask Claude /
                        // Import review (2026-12-05).
                        if (section != Section.DAY_TRADING && section != Section.ETFS) {
                            SectionHeader("No API key? Use the Claude app")
                            ClaudeAppButtons(
                                onMakePrompt = { vm.writeResearchPrompt(sharePrompt) },
                                makeEnabled = !set.isFullyEmpty,
                                onImport = { filePicker.launch(arrayOf("*/*")) },
                                importEnabled = busy.isEmpty()
                            )
                        }
                        TextButton(onClick = { howTo = !howTo }) {
                            Text(if (howTo) "Hide how this works" else "How does this work?")
                        }
                        if (howTo) {
                            StatCard {
                                Text(
                                    if (section == Section.ETFS) ETF_HOW_TO
                                    else if (section == Section.DAY_TRADING)
                                        "The prompt file carries every row on this screen - " +
                                            "the price, the app's own score and reasons, and " +
                                            "the entry/stop/target it computed - so Claude " +
                                            "needs no explanation from you. \"Make prompt " +
                                            "file\" at the top opens the share menu: pick " +
                                            "Claude to start a new chat with it. Claude is " +
                                            "asked to hand back its answer as a file - tap " +
                                            "that file in the chat, then Share and pick " +
                                            "Portfolio, and this list updates on its own. If " +
                                            "Claude only replies in the chat, share the reply " +
                                            "text to Portfolio the same way, or save it as a " +
                                            ".txt or .md file and use \"Import answer\". A " +
                                            "copy of the prompt is also saved as " +
                                            "Downloads/Portfolio/" +
                                            com.tj.portfolio.net.DayTradingBridge.PROMPT_FILE +
                                            ". Claude can rebuild the whole list: drop " +
                                            "names it would not trade, add ones it would, and " +
                                            "set its own entry, stop and target for every " +
                                            "name, using real-time information the app cannot " +
                                            "see. It never touches the app's own score, and the " +
                                            "card always labels whose plan is on screen - " +
                                            "\"CLAUDE'S PLAN\" or \"RISK PLAN - computed, not a " +
                                            "forecast.\""
                                    else
                                        "The prompt file carries every row on this screen - the " +
                                            "prices, the scores and the reasons - so Claude needs " +
                                            "no explanation from you. \"Make prompt file\" opens " +
                                            "the share menu: pick Claude to start a new chat with " +
                                            "it. Claude is asked to hand back its answer as a " +
                                            "file - tap that file in the chat, then Share and " +
                                            "pick Portfolio, and these lists update on their own. " +
                                            "If Claude only replies in the chat, share the reply " +
                                            "text to Portfolio the same way, or save it as a .txt " +
                                            "or .md file and use \"Import answer\". A copy of the " +
                                            "prompt is also saved as Downloads/Portfolio/" +
                                            com.tj.portfolio.net.ResearchBridge.PROMPT_FILE +
                                            ". The explanations fill in and no API key is " +
                                            "used. Anything Claude adds that the app missed is " +
                                            "added to the list. Funds are not in this file - the " +
                                            "ETFs tab has its own Ask Claude.",
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }

                        if (section == Section.DAY_TRADING) {
                            Spacer(Modifier.height(8.dp))
                            DayTradingSuccessRate(
                                stats = dayTradingStats,
                                loading = dayTradingStatsLoading,
                                onCheck = { vm.evaluateDayTradingLog() }
                            )
                            Spacer(Modifier.height(8.dp))
                            EngineTuningCard(
                                state = engine,
                                evidence = engineEvidence,
                                onMakePrompt = { vm.writeEngineTuningPrompt(sharePrompt) },
                                onImport = { enginePicker.launch(arrayOf("*/*")) },
                                onUndo = { engineConfirm = ENGINE_UNDO },
                                onRevert = { engineConfirm = ENGINE_REVERT },
                                grading = dayTradingStatsLoading
                            )
                        }

                        // The stock lists' explain stamp and notes - not the ETF tab's, whose
                        // review carries its own age and notes in its header (2026-12-05).
                        val explainedAt = when (section) {
                            Section.DAY_TRADING -> set.dtExplained
                            Section.ETFS -> 0L
                            else -> set.explained
                        }
                        val explainedVia = if (section == Section.DAY_TRADING) set.dtExplainedBy else set.explainedBy
                        if (explainedAt > 0) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Explained ${Fmt.relative(explainedAt)} via $explainedVia",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val claudeNotes = when (section) {
                            Section.DAY_TRADING -> set.dtNotes
                            Section.ETFS -> ""
                            else -> set.notes
                        }
                        if (claudeNotes.isNotBlank()) {
                            Spacer(Modifier.height(8.dp))
                            StatCard {
                                Text(
                                    "Claude's note on the app's data",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(claudeNotes, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        val warnings =
                            if (section == Section.ETFS) set.etfWarnings else set.warnings
                        if (warnings.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Partial data this pass: " + warnings.joinToString("; "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Spacer(Modifier.height(14.dp))
                        Text(
                            "Where these numbers come from",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (section == Section.ETFS)
                                com.tj.portfolio.net.Research.ETF_SOURCES
                            else set.sources.ifBlank { com.tj.portfolio.net.Research.SOURCES },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "None of this is advice. A score is a ranking of public numbers, " +
                                "and the feeds behind it are free ones that can be wrong or " +
                                "late. Check anything here on the stock's own page before " +
                                "acting on it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// `internal`, not private, so `DayTradingUiTest` can render it directly - the same reasoning
// [EtfFactsGrid] and [TradeLevelsGrid] already document for this file.
/** Reason lines a Research card opens on; the rest sit behind a "N more" toggle. */
private const val REASONS_SHOWN = 6

@Composable
internal fun ResearchCard(
    r: ResearchRow,
    followed: Boolean,
    onOpen: (String) -> Unit,
    onOpenUrl: (String, String) -> Unit,
    /** " - last session" etc., computed from [com.tj.portfolio.net.MarketClock.phase] for the
     *  Day Trading tab only - see the fix note in [ResearchScreen]. Blank everywhere else. */
    sessionSuffix: String = "",
    /**
     * Today's 5-minute series for this row, Day Trading only - see [ResearchScreen]'s
     * `chartMapState` lookup. Null everywhere else, and null here too until the live loop's
     * [PortfolioViewModel.enrichDayTradingVisible] has actually fetched it.
     */
    dayChart: com.tj.portfolio.data.ChartSeries? = null,
    dayChartLoading: Boolean = false,
    /** A Day Trading row - its catalyst line is Claude's "specific risk", and says so (S-2). */
    dayTrading: Boolean = false,
    /** Tj holds this fund - the ETF tab says OWNED rather than FOLLOWING (2026-12-05). */
    owned: Boolean = false,
    /** Everything Tj holds, for "you already own X inside this fund" - ETF tab only. */
    held: Set<String> = emptySet(),
    /** Claude's last ETF review picked this fund - marked on the app's own ranking. */
    claudePick: Boolean = false
) {
    // Colour is by score. See `scoreColor`, and the note there about why it no longer takes
    // a direction. This colour is printed as the score itself, on a 16%-alpha tint that
    // is nearly the card's own background - so it is read against white in the light theme,
    // where the old literals measured as low as 2.46:1.
    val c = scoreColor(r.score)
    Box(Modifier.padding(horizontal = 16.dp, vertical = 5.dp)) {
        StatCard(modifier = Modifier.clickable { onOpen(r.symbol) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // ---- THE ONE NUMBER ON THIS SCREEN THAT WAS NEVER NAMED (Round 63 sweep).
                //
                // A bare integer in a coloured circle, with nothing on the card and nothing in
                // any section blurb saying it was a score or what the scale was - the blurbs
                // describe the INPUTS and never the output. The only mention lived three
                // hundred dp below, past ten cards. One word above the number closes it, and
                // the semantics say the whole thing out loud for a screen reader.
                // ---- THE NUMBER FIRST, THE WORD ONLY IF IT FITS.
                //
                // The first attempt at naming this score stacked a 7sp "SCORE" cap-label above
                // the figure inside the same fixed circle - and both Texts inherited
                // `bodyLarge`'s 21sp LINE HEIGHT, so the column wanted 42sp of line box in a
                // 46dp circle and `Arrangement.Center` gave the label its full box first. From
                // about 1.1x the digits were being clipped: the label was eating the number it
                // was there to explain.
                //
                // Both line heights are now pinned to the text size, and the label is dropped
                // entirely once the font scale makes it a threat. The `contentDescription`
                // says the whole thing regardless, which is the part that a screen reader -
                // and the accessibility case - actually needed.
                val labelFits = LocalDensity.current.fontScale <= 1.25f
                // ---- WHOSE NUMBER IS THIS? (Round 66 audit, R1.)
                //
                // A row the app screened carries its own score out of 100. A row Claude ADDED
                // has no app arithmetic at all - no facts grid, no reason lines - and used to
                // borrow the same circle, drawn as "SCORE 100" from a conviction of 10. Two
                // completely different kinds of claim, in identical type, on the list TJ is
                // buying from. The badge now says which it is, and the scale says it too:
                // out of 100 is measured, out of 10 is asserted.
                // AND A ROW NOTHING SCORED AT ALL (full test 2026-09-24, S-11): a Trending row
                // Claude added carries no conviction either, and drew "SCORE 0" - a number the
                // app never computed.
                val fromClaude = claudeSourced(r)
                val badge = if (fromClaude) "CLAUDE" else "SCORE"
                val shown = when {
                    !fromClaude -> "${r.score}"
                    r.conviction > 0 -> "${r.conviction}/10"
                    else -> "-"
                }
                Column(
                    Modifier
                        .size(52.dp)
                        .background(c.copy(alpha = 0.16f), CircleShape)
                        .semantics(mergeDescendants = true) {
                            contentDescription = when {
                                fromClaude && r.conviction > 0 ->
                                    "Claude's conviction ${r.conviction} out of 10; " +
                                        "this pick was not scored by the app"
                                fromClaude -> "Added by Claude; this pick was not scored by the app"
                                // A DAY-TRADING SCORE IS A BLEND, NOT A RAW SIGNAL (Round 72) -
                                // Tj: "make the scores reflect a blend of how likely the stock
                                // is to rise... and how confident this prediction is." Said once
                                // here rather than only in visible text, so the same distinction
                                // reaches a screen reader.
                                r.dtLikelihood > 0 -> "Score ${r.score} out of 100 - a blend of " +
                                    "how likely this stock is to keep rising " +
                                    "(${r.dtLikelihood} out of 100) and how confident that call " +
                                    "is (${r.dtConfidence} percent)"
                                else -> "Score ${r.score} out of 100"
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    if (labelFits) {
                        Text(
                            badge,
                            color = c,
                            fontWeight = FontWeight.Bold,
                            fontSize = 7.sp,
                            lineHeight = 8.sp,
                            maxLines = 1
                        )
                    }
                    AutoFitNumber(
                        shown,
                        color = c,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontSize = 16.sp, lineHeight = 18.sp
                        ),
                        fontWeight = FontWeight.Bold,
                        minSp = 10
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(r.symbol, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        if (owned || followed) {
                            Spacer(Modifier.width(6.dp))
                            Chip(if (owned) "OWNED" else "FOLLOWING", accentText)
                        }
                        if (claudePick) {
                            Spacer(Modifier.width(6.dp))
                            Chip("CLAUDE PICK", greenText)
                        }
                    }
                    if (r.name.isNotBlank()) Text(
                        r.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                }
                if (r.price > 0) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text(Fmt.price(r.price), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        if (r.changePct != 0.0) Text(
                            Fmt.pctSigned(r.changePct) + sessionSuffix,
                            color = signColor(r.changePct),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }

            // --- HOW THE SCORE WAS BUILT (Round 72) - "app shows its work," the same rule
            // every other score in this file follows. Only for a row the app actually scored;
            // a Claude-added pick has no likelihood/confidence to show (see
            // [ResearchRow.dtLikelihood]'s header) and draws the "CLAUDE n/10" badge instead.
            if (r.dtLikelihood > 0) Text(
                "Score = ${r.dtLikelihood} likelihood × ${r.dtConfidence}% confidence",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 3.dp)
            )

            // --- TODAY'S CHART (Round 70). Tj: "put a stock chart next to each of the stocks
            // in the day trading section... only that current day's chart, good for day
            // trading." [PriceChart] is the SAME composable [DetailScreen]'s Overview tab
            // draws - not a re-implementation - fed `ChartRange.D1` and nothing that lets it
            // zoom or expand, because a list card is a preview, not where you'd pinch a chart;
            // tapping the card already opens the full one. `dayChart` is null for every row
            // outside the Day Trading tab, so this never draws elsewhere, and null here too
            // until the live loop has actually fetched it - in which case the loading spinner
            // [PriceChart] already knows how to draw covers the gap.
            if (dayChart != null || dayChartLoading) {
                Spacer(Modifier.height(9.dp))
                PriceChart(
                    series = dayChart,
                    range = com.tj.portfolio.data.ChartRange.D1,
                    loading = dayChartLoading,
                    chartHeight = 130.dp
                )
            }

            // --- THE PLAIN-ENGLISH SUMMARY (Round 71) - drawn BEFORE the technical grid below
            // it, not instead of it. Tj: "keep all the advice it already shows for each stock,
            // but add a summary of what to do and why that is simple to read for complete
            // beginners." No-ops (draws nothing) for every row outside the day-trading section,
            // same as [TradeLevelsGrid] just below it.
            if (r.entryPrice > 0) BeginnerSummaryCard(r)

            // --- THE DAY-TRADING RISK PLAN (Round 67) - a computed levels grid, same
            // treatment [EtfFactsGrid] gets for the same reason: three numbers a reader
            // compares row to row want the same place on every card. Zero for every row
            // outside the day-trading section, so this never draws elsewhere.
            if (r.entryPrice > 0) TradeLevelsGrid(r)

            // --- WHY NOT (Round 75) - day-trading rows only, drawn INSTEAD of the two blocks
            // above when the engine looked at this stock and declined to plan one. Tj: "for all
            // the ones that are not good candidates, give a short explanation" - the gap this
            // closes is the one found reviewing v7.21: most cards showed neither red text nor a
            // buy/sell grid, with nothing on screen saying why. Muted, not red - this is an
            // honest "not this one right now" verdict, not a warning about a plan the reader
            // might act on. Blank (so nothing draws) until a decline is actually CONFIRMED -
            // see [ResearchRow.planReason]'s own header - so this cannot flash in ahead of the
            // grid it explains disappearing.
            if (r.entryPrice <= 0 && r.planReason.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Not a candidate right now: ${r.planReason}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // --- THE FUND NUMBERS, as a grid rather than as prose (Round 63).
            //
            // Choosing between two funds is a COMPARISON, and a comparison wants the same
            // figure in the same place on every card - which reason lines, written in
            // sentences and ordered by what happened to score, cannot give. The six here are
            // the ones every fund fact sheet leads with; the reason lines below still explain
            // what the score made of them.
            r.etf?.let { f ->
                EtfFactsGrid(f)
                // What the score is made of and what the fund holds (2026-12-05).
                EtfInsights(r.symbol, f, held)
            }
            if (r.alternatives.isNotEmpty()) EtfAlternatives(r.symbol, r.alternatives)

            // --- the app's own reasons
            if (r.reasons.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                // ---- SIX TO START, THE REST ONE TAP AWAY (full-tests audit 2026-09-22, S-M4).
                // A hard `take(6)` silently dropped everything past it - and the analyst
                // overlay (`ResearchScore.withAnalyst`) APPENDS its lines, so on a well-scored
                // stock the consensus that had just moved the score was never on the card.
                var allReasons by rememberSaveable(r.symbol) { mutableStateOf(false) }
                val hidden = r.reasons.size - REASONS_SHOWN
                (if (allReasons) r.reasons else r.reasons.take(REASONS_SHOWN)).forEach { line ->
                    Row(Modifier.padding(vertical = 1.dp)) {
                        Text(
                            "-",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            // `widthIn`, not `width` - the same correction FeedScreen already
                            // documents. A FIXED dp width for a glyph measured in sp clips it
                            // as soon as the font scale outgrows the box.
                            modifier = Modifier.widthIn(min = 12.dp)
                        )
                        Text(line, style = MaterialTheme.typography.bodyMedium)
                    }
                }
                if (hidden > 0) {
                    Text(
                        if (allReasons) "Show fewer" else "$hidden more reason${if (hidden == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = accentText,
                        // A full-size tap target with a button role (S-1), like every other expander here.
                        modifier = Modifier
                            .minTapTarget()
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { allReasons = !allReasons }
                            .padding(vertical = 4.dp)
                    )
                }
            }

            if (r.catalyst.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    // On a Day Trading card this is the RISK to the setup, not a highlight (S-2).
                    if (dayTrading) "Risk: ${r.catalyst}" else r.catalyst,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (dayTrading) MaterialTheme.colorScheme.onSurfaceVariant else accentText,
                    fontWeight = FontWeight.SemiBold
                )
            }

            // --- Claude's paragraph, always labelled as such
            if (r.why.isNotBlank()) {
                Spacer(Modifier.height(9.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(Accent.copy(alpha = 0.10f), RoundedCornerShape(10.dp))
                        .padding(10.dp)
                ) {
                    Text(
                        // WHEN IT WAS WRITTEN (research idea 1, 2026-09-24b): a paragraph ages -
                        // "CLAUDE, 3 DAYS AGO" says so without opening anything.
                        "CLAUDE" + claudeAge(r.whyAt),
                        style = MaterialTheme.typography.labelSmall,
                        color = accentText,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(r.why, style = MaterialTheme.typography.bodyMedium)
                }
            }

            // --- the headline behind it
            if (r.headline.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        // A HEADLINE WITH NO LINK IS NOT A CONTROL. `clickable(enabled=false)`
                        // still leaves a 48dp block that looks exactly like a tappable one and
                        // reports itself to a screen reader as one; omitting the modifier
                        // entirely is what the detail screen already does.
                        .then(
                            if (r.headlineUrl.isBlank()) Modifier
                            else Modifier.minTapTarget().clickable {
                                onOpenUrl(r.headlineUrl, r.headline)
                            }
                        )
                ) {
                    Text(
                        r.headline,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 3,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                    )
                    if (r.headlineSource.isNotBlank()) Text(
                        r.headlineSource,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}


/**
 * The six numbers a person actually compares two funds on, in a fixed layout.
 *
 * A FIXED LAYOUT IS THE FEATURE. Every card puts the expense ratio in the same place, so
 * scrolling the list compares like with like instead of making the reader re-find each figure
 * in a differently-worded sentence.
 *
 * A cell whose number is missing shows an em dash, not a zero. "0.00%" in the cost cell would
 * read as a free fund, which is a claim; "-" reads as "the fund did not publish this", which
 * is the truth. Same rule the rest of this app follows for an absent price.
 */
// `internal`, not private, so `EtfCardUiTest` can render the grid on its own and assert what
// an absent figure prints. The alternative is standing up a whole ViewModel to reach it
// through `ResearchScreen`, which tests the plumbing rather than the layout.
@Composable
internal fun EtfFactsGrid(f: com.tj.portfolio.data.EtfFacts) {
    Spacer(Modifier.height(9.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            // TRAILING, ANNUALISED, TOTAL RETURN (2026-12-05b). "≈" when the figure is the
            // app's own estimate from five years of prices plus today's yield rather than
            // Morningstar's published one - [EtfInsights] says which, under this grid.
            val approx = f.returnsEstimated && f.returnsAsOf.isBlank()
            FactCell("5Y / yr", approxPct(f.fiveYearAnnualPct, approx), signed = true, weight = 1f)
            FactCell("3Y / yr", approxPct(f.threeYearAnnualPct, approx), signed = true, weight = 1f)
            // "1Y price", not "1Y" (Round 66 audit, E5). The two cells beside it are NAV
            // TOTAL returns; this one is a 52-week price change with dividends excluded, and
            // three identical-looking cells on one row implied three comparable numbers. For a
            // 4.5%-yielding bond fund the gap between them is the entire yield.
            FactCell("1Y price", pctOrDash(f.oneYearPct), signed = true, weight = 1f)
        }
        Spacer(Modifier.height(7.dp))
        Row(Modifier.fillMaxWidth()) {
            FactCell(
                "Expense",
                // `>= 0`: a 0.00% fee is a fee, and the cheapest funds on the market have one
                // (Round 66 audit, ETF-6). -1.0 is the unknown sentinel - see [EtfFacts].
                if (f.expenseRatio >= 0) Fmt.pct(f.expenseRatio) else DASH,
                weight = 1f
            )
            FactCell(
                "Assets",
                if (f.netAssets > 0) Fmt.compactMoney(f.netAssets) else DASH,
                weight = 1f
            )
            FactCell(
                "Yield",
                if (f.yieldPct > 0) Fmt.pct(f.yieldPct) else DASH,
                weight = 1f
            )
        }
    }
}

/** A row whose number is not the app's: Claude added it, and nothing here scored it (S-11). */
internal fun claudeSourced(r: com.tj.portfolio.data.ResearchRow): Boolean =
    r.score <= 0 && (r.conviction > 0 || r.reasons.isEmpty())

/**
 * "Buy if it climbs to $12.40, then sell at $13.10" - the same [ResearchRow.entryPrice]/
 * [ResearchRow.stopPrice]/[ResearchRow.targetPrice] [TradeLevelsGrid] draws, restated in plain
 * language for a reader who does not know what a trigger, VWAP or a pivot is (Round 71). See
 * [com.tj.portfolio.net.ResearchScore.beginnerSummary]'s header for why this can never
 * contradict the technical grid it sits above: it reads the same numbers, not a second opinion.
 *
 * `internal`, not private, for the same reason [TradeLevelsGrid] is - `DayTradingUiTest` renders
 * it directly.
 */
@Composable
internal fun BeginnerSummaryCard(r: ResearchRow) {
    val s = com.tj.portfolio.net.ResearchScore.beginnerSummary(
        r.symbol, r.price, r.entryPrice, r.stopPrice, r.targetPrice, r.tooLateToStart,
        setup = r.setup, planPrice = r.planPrice, waitReason = r.planWait
    ) ?: return
    Spacer(Modifier.height(9.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                if (s.skip) MaterialTheme.colorScheme.error.copy(alpha = 0.10f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                RoundedCornerShape(10.dp)
            )
            .padding(10.dp)
    ) {
        Text(
            "IN PLAIN ENGLISH",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(3.dp))
        Text(
            s.headline,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            color = if (s.skip) redText
            else MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(3.dp))
        Text(
            s.explanation,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Entry, stop and target for a day-trading row. NOT a forecast, so this draws in neutral
 * colour rather than the green/red a prediction would earn.
 *
 * THE TRIGGER LINE IS THE POINT OF THIS BLOCK, NOT DECORATION (Round 69). "Buy at $12.40" sat
 * here on its own for two rounds while $12.40 was simply the last traded price, and Tj read it
 * exactly as it was written: a buy price that never moved off the quote. Now that the entry is
 * a real trigger it will often be visibly ABOVE the price on the card (a breakout) or BELOW it
 * (a pullback) - and a number that disagrees with the price two lines up reads as stale data
 * unless something says why. [ResearchRow.trigger] is that something, so it is not optional
 * chrome and must not be dropped to save a line.
 */
@Composable
internal fun TradeLevelsGrid(r: ResearchRow) {
    val byClaude = r.planByClaude
    Spacer(Modifier.height(9.dp))
    Column(
        Modifier
            .fillMaxWidth()
            .background(
                if (byClaude) Accent.copy(alpha = 0.10f)
                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                // WHOSE PLAN THIS IS, ALWAYS ON SCREEN. Round 69 lets Claude set these three
                // numbers; the app's rule that a model's figure is never shown as the app's
                // own arithmetic survives only if the label is unmissable.
                // Which engine made THIS plan, once Claude has tuned it (2026-09-24c, UI-6) - the
                // row's own stamp, not the engine running now.
                if (byClaude) "CLAUDE'S PLAN"
                else if (r.planEngine.isNotBlank()) "RISK PLAN (tuned engine ${r.planEngine}) - computed, not a forecast"
                else "RISK PLAN - computed, not a forecast",
                style = MaterialTheme.typography.labelSmall,
                // `accentText`, not raw `Accent` - see Theme.kt. The brand blue measures
                // 3.39:1 on the dark background, and this label is the one thing standing
                // between a model's prices and the reader assuming the app computed them.
                color = if (byClaude) accentText else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = if (byClaude) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.weight(1f)
            )
            if (r.setup.isNotBlank()) Text(
                r.setup.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        // ---- THE CLOCK CAN INVALIDATE EVERYTHING UNDER IT, so it goes above it (Round 73).
        //
        // A day trade is closed the same session. With too little of the session left, the
        // levels below are still correct and the instruction built on them is not: there is no
        // longer time for the move the target assumes. Shown on the CARD as well as in the
        // detail view, because the card is where the number is read at a glance.
        if (r.tooLateToStart) {
            Spacer(Modifier.height(6.dp))
            Text(
                "TOO LATE TO START TODAY - not enough of the session left",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = redText
            )
        } else if (r.planWait.isNotBlank()) {
            // A TUNED ENGINE'S "NOT YET" WINDOW (2026-09-24c) - same place, same weight.
            Spacer(Modifier.height(6.dp))
            Text(
                "NOT YET - " + r.planWait.removeSuffix("."),
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                // A wait, not a failure (UI-27): the levels stand.
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            FactCell("Buy at", if (r.entryPrice > 0) Fmt.price(r.entryPrice) else DASH, weight = 1f)
            FactCell("Stop", if (r.stopPrice > 0) Fmt.price(r.stopPrice) else DASH, weight = 1f)
            FactCell("Target", if (r.targetPrice > 0) Fmt.price(r.targetPrice) else DASH, weight = 1f)
        }
        if (r.trigger.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                r.trigger,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        if (r.planNote.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                r.planNote,
                style = MaterialTheme.typography.bodySmall,
                color = redText
            )
        }
    }
}

/**
 * Reward-to-risk for a row's plan, or 0.0 when it has no usable plan.
 *
 * ALL THREE PRICES CHECKED, not just the arithmetic. A missing stop is stored as 0.0 - the
 * same sentinel the grid above draws as an em dash - and `entry - 0.0` is a perfectly
 * well-formed subtraction that yields the entire share price as the "risk". Without the
 * explicit `stopPrice > 0`, a row whose stop never arrived would report a confident
 * "risking $22.50 a share" on a trade that has no stop at all.
 */
internal fun rewardToRisk(r: ResearchRow): Double {
    if (r.entryPrice <= 0.0 || r.stopPrice <= 0.0 || r.targetPrice <= 0.0) return 0.0
    return com.tj.portfolio.net.ResearchScore.rewardRisk(
        r.entryPrice, r.entryPrice - r.stopPrice, r.targetPrice
    )
}

private const val DASH = "\u2014"

/** A percentage, or an em dash when the fund published none. Never a fabricated zero. */
private fun pctOrDash(v: Double): String =
    if (v == 0.0 || !v.isFinite()) DASH else Fmt.pctSigned(v)

/** [pctOrDash], marked "≈" when [approx] - an estimate, not a published figure. */
internal fun approxPct(v: Double, approx: Boolean): String =
    pctOrDash(v).let { if (approx && it != DASH) "≈$it" else it }

@Composable
private fun androidx.compose.foundation.layout.RowScope.FactCell(
    label: String,
    value: String,
    weight: Float,
    signed: Boolean = false
) {
    Column(Modifier.weight(weight)) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        // SHRINKS RATHER THAN TRUNCATES, like the holding rows. These are three cells across
        // a card, about 110dp each, and a three-digit annualised return ellipsised to "+123..."
        // is not a number at all - which on a list whose whole purpose is comparing returns
        // would be the one figure nobody could compare.
        AutoFitNumber(
            value,
            // The TEXT palette, not the fill one - these are 14sp figures on a card, and
            // #16C784 on white is 2.20:1. See the note on `signColor`.
            color = when {
                !signed || value == DASH -> MaterialTheme.colorScheme.onSurface
                // Past an estimate's "≈" (2026-12-05b): "≈-3.25%" is a loss, and testing the
                // first character alone drew it green.
                value.removePrefix("≈").startsWith("-") -> redText
                else -> greenText
            },
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            fontWeight = FontWeight.SemiBold,
            minSp = 10
        )
    }
}

/** "+0.24R" - a result in units of the risk the trade was sized on. */
internal fun fmtR(v: Double): String =
    if (!v.isFinite()) "n/a" else String.format(java.util.Locale.US, "%+.2fR", if (kotlin.math.abs(v) < 0.005) 0.0 else v)

/** "1 recommendation" / "3 recommendations". */
private fun plural(n: Int, word: String): String = "$n $word" + if (n == 1) "" else "s"

/** The success card's count footnote, with only the clauses that are not zero (UI-26). */
internal fun dayTradingCounts(stats: com.tj.portfolio.data.DayTradingStats): String {
    val parts = ArrayList<String>()
    if (stats.entriesTriggered > 0) parts.add(
        "${stats.entriesTriggered} filled (${stats.targetHit} hit target, ${stats.stopHit} hit stop, " +
            "${stats.closedProfit + stats.closedLoss} sold without hitting either - at the flat time, or at once " +
            "when the price jumped past both)"
    )
    if (stats.noEntry > 0) parts.add("${stats.noEntry} never filled before their cut-off")
    if (stats.pending > 0) parts.add("${stats.pending} still in progress")
    if (stats.unchecked > 0) parts.add("${stats.unchecked} not checked yet")
    if (stats.dataUnavailable > 0) parts.add("${stats.dataUnavailable} with no price history available")
    if (stats.regrading > 0) parts.add("${stats.regrading} being re-checked under the current, stricter rules")
    val head = plural(stats.totalRecommendations, "recommendation") + " recorded"
    return (if (parts.isEmpty()) "$head." else "$head - ${parts.joinToString(", ")}.") +
        (if (stats.graded5m > 0)
            " ${stats.graded5m} graded on 5-minute bars (their 1-minute history had expired) - any bar " +
                "that could be read either way was read as a loss."
        else "") +
        (if (stats.legacyExcluded > 0)
            " ${plural(stats.legacyExcluded, "older result")} graded under the previous, less strict rules " +
                (if (stats.legacyExcluded == 1) "is" else "are") + " no longer re-checkable (the price history " +
                "has expired), so " + (if (stats.legacyExcluded == 1) "it is" else "they are") + " not counted."
        else "") +
        (if (stats.oldSkipped > 0)
            " ${plural(stats.oldSkipped, "older recommendation")} recorded before these rules can't be graded " +
                "fairly - the price when shown was already at or past the target, at or under the stop, through " +
                "the buy price, or not recorded - so " + (if (stats.oldSkipped == 1) "it is" else "they are") +
                " not counted."
        else "")
}

/** What the card says when no trade has a decided result yet (UI-5) - never "none has an outcome" when some are being re-checked. */
internal fun dayTradingNothingYet(stats: com.tj.portfolio.data.DayTradingStats): String = when {
    stats.totalRecommendations == 0 && stats.legacyExcluded == 0 && stats.oldSkipped == 0 ->
        "No recommendations recorded yet. Keep using the Day Trading tab while the market is open - it " +
            "only records the plans it actually shows you - then check again."
    stats.regrading > 0 ->
        "${plural(stats.regrading, "earlier result")} " + (if (stats.regrading == 1) "is" else "are") +
            " being re-checked under the current, stricter rules - " + (if (stats.regrading == 1) "it appears" else "they appear") +
            " here as soon as that is done."
    stats.noEntry > 0 && stats.pending == 0 && stats.unchecked == 0 ->
        "None of the ${plural(stats.totalRecommendations, "recorded recommendation")} filled before its cut-off, " +
            "so there is no trade to measure yet - an unfilled order is no trade, not a loss."
    else -> "Nothing to measure yet - no recorded recommendation has filled and finished. Keep using the " +
        "Day Trading tab (this only records what it actually shows you), then check again."
}

/** The line under the expectancy - a verdict only where the sample can bear one (UI-1). */
internal fun expectancyNote(stats: com.tj.portfolio.data.DayTradingStats): String {
    if (stats.entriesTriggered < 2) return "In units of the risk each trade was sized on (1R = the loss at the stop)."
    val range = "95% range ${fmtR(stats.avgRLow)} to ${fmtR(stats.avgRHigh)}"
    val first = com.tj.portfolio.data.DayTradingStats.SAMPLE_TIERS[0].first
    val early = com.tj.portfolio.data.DayTradingStats.SAMPLE_TIERS[1].first
    return "In units of the risk each trade was sized on (1R = the loss at the stop). " + when {
        stats.entriesTriggered < first -> "$range - with under $first trades this range is not reliable yet."
        stats.edgeVerdict == "positive" && stats.entriesTriggered < early -> "$range - above zero so far, but an early read."
        stats.edgeVerdict == "positive" -> "$range - a real edge so far, with 95% confidence."
        stats.edgeVerdict == "negative" -> "$range - losing money on average, with 95% confidence."
        else -> "$range - not yet distinguishable from zero."
    }
}

/**
 * Tj's "separate button" - every recommendation this section has ever shown is already being
 * recorded silently (`PortfolioViewModel.captureDayTradingRecommendations`); this is where it is
 * surfaced. Since 2026-09-24c the tab also grades what has settled whenever it opens, so the card
 * is current without a press; the button re-checks on demand. Every figure is graded from the
 * stock's own real prices after the recommendation was shown, traded exactly as the card said
 * ([com.tj.portfolio.net.DayTradingGrader]) - and says how much data it rests on. The headline
 * numbers stay open; the long explanations sit behind "Details" (UI-21).
 */
@Composable
internal fun DayTradingSuccessRate(
    stats: com.tj.portfolio.data.DayTradingStats?,
    loading: Boolean,
    onCheck: () -> Unit
) {
    var howGraded by rememberSaveable { mutableStateOf(false) }
    var details by rememberSaveable { mutableStateOf(false) }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        OutlinedButton(
            onClick = onCheck,
            enabled = !loading,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                when {
                    loading -> "Checking..."
                    stats == null -> "Check day trading success rate"
                    else -> "Re-check success rate"
                }
            )
        }
        if (stats != null) {
            Spacer(Modifier.height(8.dp))
            StatCard {
                Text(
                    "Graded on the stocks' real prices from AFTER each recommendation was shown - " +
                        "as if you had placed the order right then, exactly as the card said",
                    style = MaterialTheme.typography.bodySmall,
                    color = muted
                )
                Spacer(Modifier.height(8.dp))
                if (stats.entriesTriggered == 0) {
                    Text(dayTradingNothingYet(stats), style = MaterialTheme.typography.bodyMedium, color = muted)
                    Spacer(Modifier.height(6.dp))
                    Text(dayTradingCounts(stats), style = MaterialTheme.typography.bodySmall, color = muted)
                } else {
                    // ---- HOW MUCH THE NUMBERS BELOW CAN BEAR, FIRST (2026-09-24c, audit E10), and
                    // whose plans they are (UI-20) - the card below counts only the app's own.
                    Text(
                        plural(stats.entriesTriggered, "graded trade") +
                            (if (stats.claudeTrades > 0) " (${stats.appTrades} from the app's own plans, " +
                                "${stats.claudeTrades} from Claude's)" else "") + " - " + stats.sampleNote,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (stats.entriesTriggered < com.tj.portfolio.data.DayTradingStats.SAMPLE_TIERS[0].first)
                            redText else MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    // NEITHER RATE IS COLOURED GREEN/RED AGAINST A 50% LINE ON PURPOSE. This
                    // app's own day-trading research (ResearchScore.TradePlan's header) is
                    // explicit that a strategy earning its edge from a thin, large-winner tail
                    // can have a genuinely GOOD hit rate in the 20s - painting a low number red
                    // would tell Tj the opposite of what "if you only traded this system" (the
                    // one figure below that IS colour-coded) actually shows.
                    KeyValue(
                        "Profitable after costs",
                        "${Fmt.oneDp(stats.profitableRate)}% (${stats.profitableCount} of ${stats.entriesTriggered})"
                    )
                    if (stats.entriesTriggered >= 2) Text(
                        "Likely true rate: ${Fmt.oneDp(stats.profitableLow)}% to ${Fmt.oneDp(stats.profitableHigh)}% (95% range)",
                        style = MaterialTheme.typography.bodySmall,
                        color = muted
                    )
                    KeyValue(
                        "Target hit rate",
                        "${Fmt.oneDp(stats.targetHitRate)}% (${stats.targetHit} of ${stats.entriesTriggered})"
                    )
                    Spacer(Modifier.height(8.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                    Spacer(Modifier.height(8.dp))

                    // ---- THE HEADLINE IS CUMULATIVE, IN ACCOUNT TERMS (2026-09-18), AND SINCE
                    // 2026-09-24c ONLY COUNTS WHAT THE PORTFOLIO COULD ACTUALLY HAVE FUNDED (E8).
                    KeyValue(
                        "Your portfolio, trading this system",
                        Fmt.pctSigned(stats.accountReturnPct),
                        signColor(stats.accountReturnPct),
                        bold = true
                    )
                    Text(
                        plural(stats.fundedTrades, "trade") + " across " + plural(stats.sessions, "session") +
                            ", each sized the way this app sizes them (1% of the portfolio at risk, at most 25% " +
                            "in one position)" +
                            (if (stats.unfundedTrades > 0)
                                "; ${stats.unfundedTrades} more could not have been bought - the portfolio was " +
                                    "already fully in other picks at the time (no margin), so they are left out"
                            else "") + ".",
                        style = MaterialTheme.typography.bodySmall,
                        color = muted
                    )
                    Spacer(Modifier.height(8.dp))
                    // ---- EXPECTANCY, THE NUMBER A SYSTEM LIVES OR DIES BY (2026-09-24c).
                    KeyValue("Average per trade, in R (risk units)", fmtR(stats.avgR), signColor(stats.avgR))
                    Text(expectancyNote(stats), style = MaterialTheme.typography.bodySmall, color = muted)
                    val hasWin = stats.targetHit + stats.closedProfit > 0 && stats.avgWinR > 0.0
                    val hasLoss = stats.avgLossR < 0.0 || stats.stopHit > 0
                    KeyValue(
                        "Average win / average loss",
                        (if (hasWin) fmtR(stats.avgWinR) else "none yet") + " / " +
                            (if (hasLoss) fmtR(stats.avgLossR) else "none yet")
                    )
                    KeyValue(
                        "Profit factor",
                        when {
                            stats.profitFactor.isInfinite() -> "no losing trade yet"
                            else -> String.format(java.util.Locale.US, "%.2f", stats.profitFactor)
                        }
                    )
                    Text("Dollars won for every dollar lost - above 1 made money.",
                        style = MaterialTheme.typography.bodySmall, color = muted)
                    KeyValue(
                        "Biggest drop from a high",
                        if (stats.maxDrawdownR <= 0.005) "none yet" else fmtR(-stats.maxDrawdownR)
                    )
                    Text("The worst run you would have sat through, from a high point to the low after it, in R.",
                        style = MaterialTheme.typography.bodySmall, color = muted)
                    DayTradingBreakdown(stats.breakdown)
                    Spacer(Modifier.height(4.dp))
                    ExpandLink(if (details) "Hide details" else "Details: sizing, percent figures, costs, counts", details) {
                        details = !details
                    }
                    if (details) {
                        Text(
                            "Sizing: every trade risks 1% of the portfolio at its stop, but never more than 25% " +
                                "of the portfolio goes into one position" +
                                (if (stats.cappedTrades > 0)
                                    " - the cap sized ${stats.cappedTrades} of the ${plural(stats.fundedTrades, "trade")} " +
                                        "above (a tight stop would otherwise have meant a bigger position)"
                                else "") +
                                (if (stats.unfundedTrades > 0)
                                    ". Had every trade been fundable, the figure would be ${Fmt.pctSigned(stats.accountReturnAllPct)}"
                                else "") + ". Trades on the same day share one portfolio; profits are not reinvested.",
                            style = MaterialTheme.typography.bodySmall, color = muted
                        )
                        Spacer(Modifier.height(6.dp))
                        KeyValue(
                            "Average per trade, % of the money in it",
                            Fmt.pctSigned(stats.netAvgReturnPct),
                            signColor(stats.netAvgReturnPct)
                        )
                        KeyValue(
                            "Total, same dollars in every pick",
                            Fmt.pctSigned(stats.netTotalReturnPct),
                            signColor(stats.netTotalReturnPct)
                        )
                        KeyValue("Same, before trading costs", Fmt.pctSigned(stats.totalReturnPct), muted)
                        Text(
                            "Costs assumed: " +
                                // `Fmt.pct` (two decimals), NOT `oneDp` - these are fractions of a
                                // percent, and one decimal place rounds 0.05% to "0.1%".
                                Fmt.pct(com.tj.portfolio.net.DayTradingEval.Costs.ENTRY_BPS / 100.0) +
                                " getting in, " +
                                Fmt.pct(com.tj.portfolio.net.DayTradingEval.Costs.STOP_BPS / 100.0) +
                                " when a stop fires, " +
                                Fmt.pct(com.tj.portfolio.net.DayTradingEval.Costs.CLOSE_BPS / 100.0) +
                                " selling at the flat time; commission zero.",
                            style = MaterialTheme.typography.bodySmall, color = muted
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(dayTradingCounts(stats), style = MaterialTheme.typography.bodySmall, color = muted)
                    }
                }
                ExpandLink(if (howGraded) "Hide how trades are graded" else "How are trades graded?", howGraded) {
                    howGraded = !howGraded
                }
                if (howGraded) Text(
                    DAY_TRADING_GRADING_RULES,
                    style = MaterialTheme.typography.bodySmall,
                    color = muted
                )
            }
        }
    }
}

/** The grading rules in plain words - the card's "How are trades graded?" (2026-09-24c). */
internal val DAY_TRADING_GRADING_RULES: String get() = com.tj.portfolio.net.DayTradingGrader.RULES_TEXT

/**
 * WHAT WORKED (2026-09-24b) - the decided trades split by who planned them, by setup and by
 * the time of day, so "the app vs Claude" and "breakouts vs pullbacks" can be read straight
 * off the card. Not coloured, for the same reason as the rates above it.
 */
@Composable
private fun DayTradingBreakdown(slices: List<com.tj.portfolio.data.StatSlice>) {
    if (slices.isEmpty()) return
    Spacer(Modifier.height(8.dp))
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    Spacer(Modifier.height(8.dp))
    Text("What worked", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    slices.groupBy { it.group }.forEach { (group, rows) ->
        Spacer(Modifier.height(6.dp))
        Text(group, style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        rows.forEach { sl ->
            // A SLICE THIS SMALL IS NOT A FINDING (UI-16) - shown, muted, and said so, the same rule
            // the headline follows.
            val few = sl.decided < com.tj.portfolio.data.DayTradingStats.SAMPLE_TIERS[0].first
            KeyValue(
                sl.label,
                "${fmtR(sl.avgR)} avg, ${Math.round(sl.profitableRate)}% profitable " +
                    "(${sl.decided} trade" + (if (sl.decided == 1) ")" else "s)") +
                    (if (few) " - too few to judge" else ""),
                if (few) MaterialTheme.colorScheme.onSurfaceVariant else null
            )
        }
    }
}

/**
 * "Make prompt file" + "Import answer", side by side - the Claude-app round trip without an
 * API key. One composable because Day Trading draws it at the top of its list and the other
 * sections at the bottom (2026-09-23b), and two hand-copied rows are how one of them ends up
 * with a different enabled rule.
 *
 * `importEnabled` is `busy.isEmpty()`, like the API button (Round 66 audit, RES-7): importing
 * while a research pass is in flight is a race the app should not ask the user to think about.
 * The import itself is ALWAYS `importResearchFile` (Round 67), whichever section is open - it
 * recognises a Day Trading answer by its own payload key and routes it.
 */
@Composable
private fun ClaudeAppButtons(
    onMakePrompt: () -> Unit,
    makeEnabled: Boolean,
    onImport: () -> Unit,
    importEnabled: Boolean
) {
    Row {
        OutlinedButton(
            onClick = onMakePrompt,
            enabled = makeEnabled,
            modifier = Modifier.weight(1f)
        ) { Text("Make prompt file") }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = onImport,
            enabled = importEnabled,
            modifier = Modifier.weight(1f)
        ) { Text("Import answer") }
    }
}

/** The ETF tab's "How does this work?" (2026-12-05) - the round trip, step by step. */
private val ETF_HOW_TO =
    "Ask Claude first updates everything the file carries - your holdings' prices, this " +
        "ranking (unless it is under twenty minutes old) and what the top funds and your own " +
        "ETFs hold - then opens the share menu. Pick Claude to start a new chat with the file; " +
        "it explains the job itself, so you do not need to type anything. The file carries " +
        "your positions and what they add up to, the stocks your funds hold, every fund on this " +
        "list with its measured record, and Claude's last review if there was one. Claude is " +
        "asked to research online - prices, holdings, news, analyst views - and to hand back a " +
        "file called " + com.tj.portfolio.net.EtfReviewBridge.ANSWER_FILE + ". Tap that file " +
        "in the chat, then Share and pick Portfolio, and this tab switches to Claude's list. If " +
        "Claude only replies in the chat, share the reply text to Portfolio the same way, or " +
        "save it and use Import review. A copy of the prompt is also saved as " +
        "Downloads/Portfolio/" + com.tj.portfolio.net.EtfReviewBridge.PROMPT_FILE + ".\n\n" +
        "Claude's list and the app's ranking are kept apart: switch between them at the top. " +
        "Every fund Claude names is scored by the app too, so its card shows both Claude's case " +
        "and the app's own numbers. The funds Claude picks stay in the app's ranking when it " +
        "rebuilds itself."

/**
 * ", TODAY" / ", YESTERDAY" / ", 3 DAYS AGO" after a Claude label - by calendar day in New York,
 * the day a paragraph about markets is about; blank when the paragraph has no stamp.
 */
internal fun claudeAge(whyAt: Long, now: Long = System.currentTimeMillis()): String {
    if (whyAt <= 0L) return ""
    val ny = java.time.ZoneId.of("America/New_York")
    val days = java.time.temporal.ChronoUnit.DAYS.between(
        java.time.Instant.ofEpochMilli(whyAt).atZone(ny).toLocalDate(),
        java.time.Instant.ofEpochMilli(now).atZone(ny).toLocalDate()
    )
    return when {
        days <= 0L -> ", TODAY"
        days == 1L -> ", YESTERDAY"
        else -> ", $days DAYS AGO"
    }
}

/**
 * "OTHER WAYS TO HOLD THIS" (research idea 3, 2026-09-24b) - the funds this card stands for,
 * each with its fee and 5-year return. A different issuer or a broker's
 * commission-free list is a real reason to prefer one of them.
 */
@Composable
internal fun EtfAlternatives(symbol: String, alts: List<com.tj.portfolio.data.EtfAlternative>) {
    var open by remember(symbol) { mutableStateOf(false) }
    Spacer(Modifier.height(6.dp))
    Text(
        (if (open) "Hide" else "Other ways to hold this exposure") + " (${alts.size})",
        style = MaterialTheme.typography.labelLarge,
        color = accentText,
        modifier = Modifier.minTapTarget().clickable { open = !open }.padding(vertical = 4.dp)
    )
    if (open) alts.forEach { a ->
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
            Text(a.symbol, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(64.dp))
            Text(a.name, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(
                (if (a.expenseRatio >= 0.0) "fee ${Fmt.pct(a.expenseRatio)}" else "fee --") +
                    (if (a.fiveYearAnnualPct != 0.0) "  5Y ≈${Fmt.pctSigned(a.fiveYearAnnualPct)}/yr" else ""),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1
            )
        }
    }
}

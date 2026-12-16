# UI review, 2026-12-16 (Compose UI under app/src/main/java/com/tj/portfolio/ui/)

Read-only review. Findings verified in code are listed with file:line; less certain items are under "Unverified".

## Verified findings

### UI-1 (medium) The account-value graph disappears for good when a range has no data, and takes its own range chips with it
`app/src/main/java/com/tj/portfolio/ui/ValueChartCard.kt:150` (`if (series == null && !loading && !hidden) return`)

- What: the early return hides the WHOLE card, including the `RangeChips` that are the only way to change `rangeName`. `rangeName` is `rememberSaveable` (line 66), so the choice survives scrolling, tab switches and the Holdings sub-tab state holder.
- How it shows: offline (or when Yahoo has nothing), tap 5D, 5Y or All. `loadChart` fails, leaves no entry in `charts` and clears the loading key (PortfolioViewModel.kt:6487-6515 plus RetryClock). `build` returns an empty Result, so `series == null` and `loading == false`, and the card vanishes. There is no control left to go back to 1D. For non-intraday ranges the `LaunchedEffect` does not loop, so nothing retries until `symbols` changes or the process restarts. To the user, the graph just stops existing.
- Smallest fix: keep the header and chips when a range was chosen. Only return early when `ranges` has a single cached failure *and* the range is the default, or simplest: render the card with the "no data" empty chart (PriceChart already draws `series = null` with `loading = false`) whenever `rangeName != ChartRange.D1.name`. For example, change the line to `if (series == null && !loading && !hidden && range == ranges.first()) return`.

### UI-2 (medium) The full-screen account-value chart closes itself while a new range loads, then pops back open
`app/src/main/java/com/tj/portfolio/ui/ValueChartCard.kt:175` (`if (expanded && series != null)`)

- What: `FullScreenChart` takes `series: ChartSeries?` and has its own `loading` state (FullScreenChart.kt:80-82), but the card only composes it while `series != null`. Picking an uncached range inside the full-screen view (`onRange = { rangeName = it.name }`) rebuilds `built` with no series. `series` turns null while `loading` is true, so the Dialog leaves composition. `expanded` stays true, so the dialog reappears on its own once the fetch lands. If the fetch fails, UI-1 hides the card and the dialog together, still with `expanded == true`.
- How it shows: in full screen, tap 5D or 5Y on a fresh launch. The full-screen view closes, and a moment later it slams back open over the Portfolio tab.
- Smallest fix: `if (expanded) FullScreenChart(series = series, ...)`. The parameter is already nullable.

### UI-3 (low-medium) Range switch draws the OLD range's points under the NEW range's axis rules for a frame or more
`app/src/main/java/com/tj/portfolio/ui/ValueChartCard.kt:123-143`

- What: `produceState` keeps its previous value when its keys change (the state is a plain `remember`, not keyed). During the rebuild, `built` is the previous range's Result while `series` is built with the NEW `range` (line 141: `ChartSeries("PORTFOLIO", range, it.points, ...)`) and `PriceChart(range = range)`. So `closedGaps` and the axis labels run intraday rules over daily points, or the reverse. Going 1Y to 1D, every daily step is longer than 2 h, so the line draws as dots joined by dashed "closed market" bridges, with 1D clock labels on a year of data. It lasts for the Default-dispatcher build, longer on the 2 GB tablet.
- Smallest fix: tag the result with its range, `produceState<Pair<ChartRange, PortfolioHistory.Result>?>`, and use it only when `first == range`. Otherwise treat it as loading.

### UI-4 (low) `remember(shown)` never hits, so the chart rebuilds on every recomposition
`app/src/main/java/com/tj/portfolio/ui/ValueChartCard.kt:138-143`

- What: `PortfolioHistory.Result` is a plain class (PortfolioHistory.kt:62), and `withLive` returns a NEW instance on every call. So `remember(shown)` is keyed on a fresh identity each recomposition. Every quote tick and every 30 s `now` tick builds a new `ChartSeries` (with a new `fetched = currentTimeMillis()`). Downstream, every `remember(series, …)` in PriceChart and the `drawWithCache` path build in ChartCanvas re-run. This contradicts the file's own KDoc ("a quote tick only moves the right-hand tip").
- Smallest fix: `val series = remember(built, live) { built?.let { PortfolioHistory.withLive(it, live, System.currentTimeMillis()) }?.takeIf { it.points.size >= 2 }?.let { ChartSeries(...) } }`, and derive `shown` (used only for the note's partial/approximate flags) from the same remember.

### UI-5 (low-medium) A connected Public user's Portfolio screen is torn down and rebuilt on every cold start
`app/src/main/java/com/tj/portfolio/ui/PortfolioTab.kt:96-108`

- What: `PublicState.connected` starts `false` (PortfolioViewModel.kt:136-141) and turns true only after `loadPublic()`'s IO read. `HoldingsWithPublic` calls `PortfolioScreen` at one call site while not connected (line 97) and at a different one inside `Column/Box` once connected (line 106). Compose treats these as different composables, so the whole PortfolioScreen subtree is disposed and recreated. That throws away the LazyColumn scroll state, the `rememberSaveable` pending row action, the expanded "detailed numbers" panel and the chart card's built line. It also re-launches `loadPortfolioFundamentals` and the recommendation effect. The same happens whenever the view goes Public to Ally, because the `if/else` in the Box disposes PortfolioScreen.
- How it shows: on launch, the broker chips pop in and the list jumps. Anything the user scrolled or opened in the first moment is reset.
- Smallest fix: always use the Column layout, with `if (pub.connected) BrokerChips(...)`, and keep ONE `PortfolioScreen(...)` call inside the Box, passing `chartSource = if (pub.connected) view else BROKER_ALLY`. Show `PublicScreen` only for `pub.connected && view == BROKER_PUBLIC`. Optionally gate the first frame on `pub.loaded`.

### UI-6 (low) Public secret: the saved secret can be a different one from the one that was tested
`app/src/main/java/com/tj/portfolio/ui/SettingsScreen.kt:1246-1275`

- What: the field stays editable while `busy` (no `enabled = !busy` on the `OutlinedTextField`). The coroutine tests `toTest` (captured before the network call) but then saves `vm.setPublicSecret(secret)`, which is the field's value AFTER the test. If the user pastes again or edits during the few seconds of "Testing...", an untested secret is encrypted and saved, and the success message refers to the other one.
- Smallest fix: save `toTest` (`if (ok && secret.isNotBlank()) vm.setPublicSecret(toTest)`; a blank `secret` means the saved one was tested). Also add `enabled = !busy` to the text field.

### UI-7 (low) Dividend summary money figures ellipsise instead of shrinking
`app/src/main/java/com/tj/portfolio/ui/DividendsScreen.kt:292-297` (`Mini`)

- What: six money and percent figures sit in three `weight(1f)` columns inside a StatCard inside a 12 dp padded list, about 100 dp each on a 411 dp phone. Each value uses `maxLines = 1, overflow = Ellipsis`. At a large font scale "$12,345.67" renders as "$12,3…". That is the exact failure `AutoFitNumber` exists to prevent (Widgets.kt:620-645), and the Portfolio rows already use it.
- Smallest fix: `AutoFitNumber(value, color = LocalContentColor.current, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp), fontWeight = FontWeight.SemiBold)` in `Mini`.

### UI-8 (low) The row sparkline rebuilds its data and paths on every recomposition and redraw
`app/src/main/java/com/tj/portfolio/ui/Widgets.kt:145-215` (`Sparkline`, drawn on every holding and watch row)

- What: `points.filter { it > 0.0 }`, `min/max` run in composition with no `remember`. The two `Path` objects and the gradient `Brush` are allocated inside the plain `Canvas` lambda, so they are rebuilt on every draw. Every quote tick (4 a minute) recomposes each visible row, so on the 2 GB Go tablet each tick costs a few hundred small allocations per row for an unchanged line. The big chart already fixed this with `drawWithCache` (PriceChart.kt:1611ff, "C-Q1").
- Smallest fix: `val pts = remember(points) { points.filter { it > 0.0 } }`, then replace `Canvas(modifier) { … }` with `Spacer(modifier.drawWithCache { build path/fill/brush; onDrawBehind { draw } })`.

### UI-9 (low, accessibility) Every transaction's delete button is announced only as "Delete"
`app/src/main/java/com/tj/portfolio/ui/ActivityScreen.kt:315-317`, and the same at `DetailScreen.kt:1603-1604`

- What: in a list of hundreds of rows, TalkBack reads "Delete, button" for each one with nothing saying which transaction. The row itself opens the editor, so this is the only destructive control on the row.
- Smallest fix: `contentDescription = "Delete ${t.type} ${t.symbol.orEmpty()} ${Fmt.day(t.date)}"`.

## Checked and found sound (no finding)

- LazyColumn keys in PublicScreen (index-qualified), PortfolioScreen (rows are `distinctBy { symbol }` in `publish()`), DetailScreen news and filings (same expression dedupes and keys), Activity and Detail txns (DB ids), Dividends (month/year plus index, holdings unique per symbol in `Dividends.build`), HoldingsTab (index plus symbol).
- HoldingsTab bar scaling: lists are sorted descending in `HoldingsFeed` (lines 137-138), and `WeightBar` guards zero and NaN maxima.
- Chart scaling: `Sparkline`, `ChartCanvas` and `PortfolioHistory` all guard a flat series (span < 1e-9 becomes 1) and single points (`size < 2` early returns). `nearestIndex`, `withLiveEdge`, `clipToWindow` and `valueAtOrBefore` guard empty input.
- `TextThenChart` handles infinite constraints and missing children.
- Public secret field: masked with `PasswordVisualTransformation`, a Password IME, plain `remember` (not saved state), cleared after a successful save, and never logged in the UI layer.
- Header icon buttons all carry content descriptions and 52 dp targets. The chart expand control is 48 dp with a label.

## Unverified (lower confidence, not traced end to end)

- `ValueChartCard` `produceState` does not key on `fallback` (`prices + pubPrices`). A symbol held flat at its fallback price keeps the old price until a chart `stamp` changes. It only affects symbols with no chart at all, and the live tip is corrected by `withLive`.
- `ActivityScreen.kt:144` runs `vm.latestTxnDate()` (a DB query) in composition on every ledger change. It is cheap, and `state.txns.firstOrNull()?.date` gives the same answer without the DB (txns are sorted date-desc in `recompute`).
- `PublicScreen` `ago()` and `Fmt.*` print "NaN" if Public ever sends a non-numeric string that parses to NaN. `PublicParse.num` was not read in full.

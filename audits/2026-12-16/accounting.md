# Data accuracy audit (portfolio figures) — 2026-12-16

Scope: `domain/` (Ledger, Dividends, Fees, PortfolioHistory, ImportOrder), `net/MarketData.kt`,
`net/EtfQuotes.kt`, `data/PublicModels.kt`, `HoldingsModels.kt`, `Models.kt`, and the totals / day P&L /
combined Ally+Public parts of `ui/PortfolioViewModel.kt` (+ the UI that renders them:
`PortfolioScreen.kt` SummaryHeader, `PublicScreen.kt` CombinedCard, `PortfolioTab.kt`, `ValueChartCard.kt`,
`DividendsScreen.kt`). Read-only review: nothing in the repo was changed except this file; no build run.

Locked decisions (BRIEF.md) respected: FIFO default / average optional, full ledger + manual override,
"Today" measuring same-day buys from the fill (with the broker's figure shown beside it), Public never
entering the ledger, splits entered by hand. None of the findings below argues against those.

Paths below are relative to `app/src/main/java/com/tj/portfolio/`.

---

## Verified findings (read end to end)

### V1 (medium-high) Shares bought AFTER the session the quotes describe are credited with that whole session's move

- **Where:** `domain/Ledger.kt:399-400` (FIFO lot flag), `:494-499` (average-cost buckets), `:62-77`
  (`Position.dayPnl` / `dayBasis`), `:661-675` (`totals`).
- **What is wrong:** the "this session" window is the session the QUOTES describe (`sessionInstantFrom`,
  `ui/PortfolioViewModel.kt:1017`), which lags the calendar overnight, at weekends, before the open, and
  whenever the quote cache is old. A BUY dated inside the window is flagged `today` (measured from the
  fill); a BUY dated BEFORE it is "held since the previous close". A BUY dated AFTER the window falls into
  neither: FIFO sets `today = false`, average cost puts it in the implicit third bucket, and
  `Position.dayPnl` then puts those shares in `held` = `shares - sharesToday`, i.e. measures them from
  `prevClose` of a session in which they were not owned at all. The average-cost code's own comment
  (`:443-451`, `:547-556`) acknowledges these rows exist; only the consumption order was fixed, not the
  day figure.
- **Concrete input:** quotes last refreshed for Monday's session (tablet offline since, or Tuesday before
  the open / a pre-market fill): XYZ price 52.00, prevClose 50.00, `quoteTime` Monday 16:00 ET.
  Ledger: `BUY 100 XYZ @ 51.00` dated Tuesday. Window = Monday; lot `today = false`;
  `dayPnl = 100 x (52 - 50) = +$200`, `dayPnlPct = +4%`. The position did not exist on Monday; the
  correct contribution is $0 (no price in its holding period yet). `brokerDayGain` (`:670-672`) adds the
  same +$200, so the "your broker will show" note does not catch it either, and `boughtTodayCount` stays 0.
- **What the user sees:** the "Today" headline and the row's day P&L include a move the user never held;
  the session label (e.g. "Mon") makes the wrong number look deliberate.
- **Smallest fix:** carry "after the window" like "today": in `fifo()` add `after = t.date > today.last`
  to `Lot`; in `averageCost()` it is `shares - beforeShares - todayShares`. Put it on `Position` as
  `sharesAfter` and use `held = shares - fresh - sharesAfter` in `dayPnl`/`dayBasis`; in `totals` use
  `(p.shares - p.sharesAfter)` for `brokerDay`/`brokerBase`. Test: the input above gives 0.0 under both
  methods.

### V2 (medium) A symbol whose quote is from an EARLIER session adds that old session's move to "Today"

- **Where:** `domain/Ledger.kt:661-675` (`totals`), `ui/PortfolioViewModel.kt:94-107` (`Row.dayPnl` /
  `dayPct`), session pick `ui/PortfolioViewModel.kt:1017-1022`.
- **What is wrong:** `MarketData.quotes` returns only the symbols it could fetch; a missing one keeps its
  previous quote in `_quotes` (incl. the disk cache loaded at start, `stale = true`, `Db.kt:1631`). The
  session is the NEWEST `quoteTime` across all quotes, but `totals` adds every position's `dayPnl` with no
  check that its quote belongs to that session. `quoteTime` is stored on every Yahoo quote but used for
  nothing except picking the session.
- **Concrete input:** Monday 11:00 ET, 9 holdings refresh (quoteTime Monday). ABC is not returned by the
  batch and its fallback is in `fallbackRetry` backoff (or fails): its quote is Friday's — price 52,
  prevClose 50, quoteTime Friday 16:00. 100 ABC held: "Today" includes +$200 that happened on Friday.
  The row shows +4% with no session label (label is computed once for the whole list).
- **What the user sees:** a wrong "Today" headline whenever one quote failed to refresh — common on the
  rarely-online tablet after a partial refresh.
- **Smallest fix:** in `totals`, take the session day (pass `ledgerDay` / session instant in) and skip the
  `day`/`dayBase`/`brokerDay` terms for a quote with `quoteTime > 0` whose `MarketClock.dayKey(quoteTime)`
  differs from the session's; report the count so the header can say "1 holding not updated today". Do the
  same for the row (`Row.dayPnl`/`dayPct` → show "n/a" when its quote's day != session day).

### V3 (medium) "Combined total — Today" adds a Public day gain of unknown age to a live Ally figure

- **Where:** `ui/PublicScreen.kt:72-91` (`CombinedCard`), `ui/PortfolioTab.kt:95,102-106`,
  `ui/PortfolioViewModel.kt:3379-3409` (`loadPublic`/`refreshPublic`).
- **What is wrong:** Public is refreshed only by `LaunchedEffect(Unit) { vm.loadPublic() }` when the tab
  is composed (and only if the snapshot is > 5 min old) or by the pull on the Public view itself. In the
  "Both" view the pull goes to `PortfolioScreen` → `vm.refresh()`, which never touches Public. A failed
  refresh keeps the old snapshot. `CombinedCard` then prints `Today = ally.dayGain + snap.dayGain` and
  `total = ally.totalEquity + snap.totalValue` with no timestamp.
- **Concrete input:** snapshot fetched Friday 15:00 (tablet offline since), Public positions'
  `positionDailyGain` sum = +$80. Monday 11:00 Ally "Today" = -$40 (live). Card shows
  "Today +$40.00" — Friday's Public move added to Monday's Ally move. Same with a snapshot just a few hours
  old: the Ally half ticks every 15 s, the Public half is frozen at tab entry, and pulling down in "Both"
  does not move it.
- **Also:** the two halves measure "today" differently — Ally's `dayGain` counts same-day buys from the
  fill price, Public's `gainValue` is the broker convention (from previous close). For a symbol bought today
  in each account the halves are not comparable. Using `totals.brokerDayGain` for the Ally half would make
  the sum consistent.
- **Smallest fix:** in the Both view, call `vm.refreshPublic()` from the pull as well; in `CombinedCard`
  add `snap.dayGain` only when `MarketClock.dayKey(snap.fetchedAt)` is the current session's day, otherwise
  show "Public as of <time>" and leave it out of "Today"; always print "Public updated <ago>".

### V4 (medium, needs a missing or off-amount ledger row) Dividend matcher cascades on monthly payers: double count + pay dates a month late

- **Where:** `domain/Dividends.kt:331-347` (matching), constants `:131-133`.
- **What is wrong:** each provider event takes, from ALL unmatched ledger rows dated
  `[ex-5d, ex+90d]`, the one with the CLOSEST AMOUNT. For a monthly payer that window holds three
  payments. When the right row is missing (one month not imported) or its amount is off (withholding,
  rounding), the event grabs the NEXT month's row, which pushes every later event one row forward.
- **Concrete trace:** 100 shares held since May; monthly ex-dates Jun 2, Jul 1, Aug 1, Sep 1, Oct 1 at
  $0.50; ledger DIVIDEND rows $50 on Jul 8, Aug 8, Sep 8, Oct 8 (June's not imported). Today Oct 22.
  Jun 2 → Jul 8 (lag 36), Jul 1 → Aug 8, Aug 1 → Sep 8, Sep 1 → Oct 8, Oct 1 → nothing.
  Learned lag = 38 days, so Oct 1 becomes DECLARED, pay Nov 8, $50 in "Upcoming"/"Next 30 days" — money
  already in the ledger on Oct 8 (double count) — and every PROJECTED monthly pay date is ex+38 instead of
  ex+7. June's real (unrecorded) payment appears nowhere. With complete data but a 15% withholding the same
  cascade happens because "closest amount" picks a later month's row
  (expected 40.00; rows 34.00, 30.60, 34.85 → picks 34.85).
- **What the user sees:** wrong "Next 30 days"/"Next 12 months", a received dividend listed as "should
  land any day", and projected pay dates shifted by about one cadence.
- **Smallest fix:** treat the amount only as a tolerance gate and take the EARLIEST-dated candidate, and cap
  the after-window at the cadence: `after = min(90, ceil(1.5 * medianGapDays(sp.regular)))` (fallback 90
  when the gap is unknown). Both are one-line changes; existing tests (quarterly, 30-day lag) still hold.

### V5 (low-medium) Account-value chart: a closed position in a stock that LATER split is valued at split-adjusted prices without scaling

- **Where:** `domain/PortfolioHistory.kt:85-91` and `:102-110`.
- **What is wrong:** chart closes are split-adjusted (the file header says so), and share counts are
  scaled only by SPLIT rows. `fromLedger` records a split only when shares are held at that moment
  (`held > EPS`), and the ledger never needs one for a position that is already closed — so a symbol bought
  and sold before a split is never scaled. Even if the user types the SPLIT row, line 87 drops it.
- **Concrete input:** `BUY 10 NVDA` 2023-06 @ 400 (-$4,000), `SELL 10` 2023-12 @ 500 (+$5,000); NVDA
  split 10:1 in June 2024. Yahoo's 2023 closes read ~40-50. For the whole holding period the line shows
  `cash - 4,000 + 10 x ~45`, about $3,550 below the true value, then jumps back at the sale.
- **What the user sees:** a fake dip on 1Y/5Y/MAX charts; the live tip still matches, so the
  "approximate" flag (`withLive`) does not fire.
- **Smallest fix:** drop the `held > EPS` condition at line 87 so an entered split always scales the
  earlier events (harmless to `Ledger`, which ignores a split on an empty position). Proper fix: read the
  split events the chart endpoint already offers (`events=split`) and scale from those, so the user does not
  have to enter splits for closed positions.

### V6 (low) "Since you started" shows +0.00% next to a non-zero gain whenever net deposits are 0 or negative

- **Where:** `domain/Ledger.kt:693`, rendered `ui/PortfolioScreen.kt:353-356`.
- **What is wrong:** `totalGainPct = if (net > 1e-9) totalGain / net * 100 else 0.0`. 0.0 is then formatted as
  a real percentage.
- **Concrete input:** deposited $10,000, account grew to $25,000, withdrew $12,000 → net deposits
  -$2,000; "Since you started +$15,000.00 / +0.00%". Also every ledger with no DEPOSIT rows (trade-only
  imports).
- **Smallest fix:** return `Double.NaN` (or make it nullable) when `net <= 0` and render "—" / omit the
  percentage (the project's own "never fabricate a number" rule, as done for prevClose).

### V7 (low) The value chart and the dividend entitlement replay same-day trades in a different order than the ledger

- **Where:** `domain/PortfolioHistory.kt:80` (`Ledger.replayOrder(txns)` = repair EVERY row),
  `domain/Dividends.kt:162-176` (no repair at all) vs `Ledger.positions(..., repairBelowId, repairRanges)`
  (`ui/PortfolioViewModel.kt:3675`, repair only below the watermark).
- **What is wrong:** for a same-day SELL-then-BUY group the three disagree. Rows above the watermark: the
  ledger keeps file order (SELL oversold, BUY opens 100), the chart reverses it (BUY then SELL → 0 held),
  so the history line misses the position. Rows below the watermark that the ledger reverses: dividend
  entitlement does not, so it can count shares the ledger says were not held at the ex-date.
- **What the user sees:** the chart's past values differ from the holdings (the tip is corrected and marked
  approximate); dividend "Calculated" rows can disagree with the ledger.
- **Smallest fix:** give `fromLedger` and `sharesEntitledOf` the same `repairable` predicate the VM passes
  to `Ledger.positions` (expose `Ledger.repairablePredicate` + the VM's watermark), or have both read the
  ledger's own ordered list.

---

## Unverified / edge (code path read, impact depends on usage)

- **U1 Device time zone.** `Ledger.dayBounds` (`Ledger.kt:270-279`) and the VM's `startOfDay`
  (`PortfolioViewModel.kt:3605`) use the device zone, while the session comes from an ET exchange time and
  `Dividends` uses ET. Consistent in US zones (rows are stamped local noon); a device in Asia/Europe can put
  a 16:00 ET print on the next local day. Low for a US user.
- **U2 A non-US listing in `_quotes` can move the session forward.** `sessionInstantFrom` excludes only
  crypto/FX/futures. Any quote in `_quotes` counts — including a symbol only opened on a detail screen
  (merged and cached, and `Db.cachedQuotes()` reloads every cached row). A Tokyo/European listing viewed
  between midnight and the US open has a `quoteTime` on the new calendar day, so the ledger window moves
  to today while US quotes still describe yesterday: yesterday's mid-session buys are then measured from
  yesterday's prevClose — the SMH bug again. Fix: only count US-exchange quotes (or held/watched symbols),
  e.g. `quote.currency == "USD"` and not a `.X` suffix.
- **U3 No currency conversion.** `Ledger.totals` sums `shares x price` whatever `Quote.currency` is. Ally
  and Public hold US listings, so this only matters for a hand-entered foreign ticker.
- **U4 Weights.** `Row.value` is `shares x 0` when a holding has no quote, while `totals.marketValue` values
  it at average cost (`Ledger.kt:663`); detail "Portfolio weight" and the exported `weightPct` then do not
  add up to 100%.
- **U5 Dividend yield.** `Dividends.build` `:484-499`: the value denominator skips held symbols with no
  quote price, but their income is still in the numerator → portfolio yield too high while a quote is missing.

## Checked and found correct (so the next audit can skip them)

- FIFO lot consumption, oversold accounting, split scaling of lots/oversold/today buckets (both methods);
  lifetime P/L equal under both methods; `unitPrice` fee handling on BUY and SELL (signed amount);
  override carrying the calculated average.
- `Position.dayPnl`/`dayBasis`/`dayPnlPct` for in-window buys, same-day round trips (lot-borne flag), zero
  prevClose (no fabricated day change), division guards on every percentage in `totals`.
- `Txn.cashEffect` / `unitPriceFromTotal`; fees zeroed on non-trade rows in all three creation paths
  (editor, API import, file import) so `Ledger.fees()` cannot double count; `clearIncorrectBuyFees`.
- Quote parsers: raw `previousClose` preferred over `chartPreviousClose`; no fabricated prevClose in Yahoo
  v7/v8, Finnhub, Stooq; symbol normalisation of batch results.
- `Fees` (SEC ceil-cent, TAF round and cap, low-priced commission cap, pre-rate-change sales).
- `ImportOrder.chronological`, `ImportDupes.classify`.
- `PublicParse` (string/number tolerance, totalValue fallback, buying power fallback).
- PortfolioHistory baseline, live tip and "approximate" flag; Ally + Public back-cast merge.

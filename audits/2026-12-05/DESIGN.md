# Research ▸ ETFs — audit and redesign (2026-12-05)

Tj's request (verbatim in TASKS.md, 2026-12-05): audit the ETF tab, improve it as much as
possible, rank "the best ETFs to buy today and hold, best at the top", add an **Ask Claude**
button that FIRST refreshes everything the prompt needs and THEN writes a zero-context prompt
file (deep research allowed, portfolio-aware), and an **Import** button that reads Claude's
finished review and refreshes the ETF section from it.

Scope: only the ETF tab and the plumbing it needs. Builds on `953544a1` (v8.9).

## 1. Audit — what the tab does today (measured live 2026-12-05)

| Area | Today | Finding |
|---|---|---|
| Universe | Yahoo screens `top_etfs_us`×6, `bond_etfs`×3, `commodity_etfs`×1 (10 requests) | **bond_etfs is now 394 funds; 3 pages read 300 — 94 bond funds never seen.** top_etfs_us = 542 (6 pages OK), commodity = 29. |
| Universe gaps | Prompt names VTI/SCHD/BND/TLT/IWM/VXUS/VYM as missing | **38 of the 86 most-held ETFs are absent from the screens**: SPLG VTI ITOT SCHB QQQM SCHV VYM VIG NOBL RSP IWM IJR IJH MDY VXUS IXUS IEFA EFA VWO IEMG EEM BND AGG BNDX SCHZ TLT SHY GOVT MUB VTEB VNQ SCHH XLI SLV JEPI JEPQ DIA SPYV. The app can never rank them. |
| Score (`EtfScore.best`) | long-run NAV return 34, cost 20, size 16, liquidity 12, age 8, trend 10 (binary 50/200-day) | Backward-looking quality only. **No risk/consistency measure, no real momentum, no diversification/holdings, no "chance of profit".** `threeMonthPct` parsed but unused. A volatile one-sector fund with one great 5-year run can top the list. |
| Dedupe | `EtfExposure` one fund per exposure, losers named | Good — kept unchanged. |
| Claude prompt | One generic Research prompt for Trending+Best+ETFs, visible page only (10 funds) | No fund holdings, no portfolio weights/values (only held tickers), no look-through, does NOT refresh data first, shares one answer schema with stocks. |
| Claude import | `ResearchBridge.merge` adds `why`/category/conviction | **Claude can never re-rank the list** — app score always orders, Claude conviction only orders funds Claude added, below every scored fund. Tj wants the section refreshed "according to Claude's review". |
| Portfolio awareness | FOLLOWING chip only | No "you own this", no overlap with holdings. |

Feeds verified live from this container (all keyless except the crumb-gated two, which the app
already mints via `YahooAuth`):
- `v1/finance/screener/predefined/saved` — universe (fields incl. bid/ask, peTTM, 3y/5y NAV).
- `v7/finance/spark?symbols=≤20&range=5y&interval=1wk` — **batched** 5y weekly closes
  (≈114 KB per 20 funds). `^IRX` works in the same call (13-week T-bill yield, %).
- `v7/finance/quote` (crumb) — batched; gives ETF expense ratio/AUM/YTD/3m/MAs/bid/ask/yield
  for the gap funds (no 3y/5y NAV — computed from history instead). Also `averageAnalystRating`
  for stocks (holdings strength).
- `v10/finance/quoteSummary` (crumb) — `topHoldings` (top 10, sectors, asset mix,
  `bondRatings`), `fundProfile` (category). Already used by `HoldingsFeed`, cached 12 h.

## 2. Design — the ranking ("best to buy today and hold")

Pipeline (`Research.buildEtfs`), on the existing 6 h TTL / pull / Ask Claude:

1. **Screens**: top_etfs_us×6, bond_etfs×**4**, commodity×1 (11 requests, sequential).
2. **Supplement**: `EtfCore.SYMBOLS` (curated most-held funds) ∪ extras (held ETFs, Claude's
   picks) minus what the screens already returned → ONE batched v7 quote (≤50/req). Rows get
   list id `core` / `extra`. Non-ETF quote types are ignored.
3. Filters as before (price, ≥$25 m AUM, ≥$50 k/day, not leveraged/inverse) → base score
   (`EtfScore.best`, unchanged — it is the screen stage now) → confidence ≥ 60.
4. **Candidates** = top 60 exposure-group winners by base score ∪ supplement rows ∪ extras.
5. **History**: `EtfHistory.fetch` — spark 5y weekly, 20 per request, sequential, + `^IRX`.
6. **Stats** (`EtfStats.compute`, pure): computed 3y/5y CAGR (price + current yield),
   annualised vol, max drawdown, drawdown now, momentum 12-1 / 6 / 3 months, and the
   **1-year-hold record**: every weekly start in the window held 52 weeks → share profitable,
   share that **beat cash** (cash = compounded ^IRX over the same weeks), median and 10th
   percentile. Dividends approximated with the current trailing yield (spark has no adjclose) —
   stated in the prompt and the sources note.
7. **Deep score** (`EtfScore.deep`, pure, 0-100, every pillar shows its work):

| Pillar | Max | Inputs |
|---|---|---|
| Long-run return | 20 | 0.6×5y + 0.4×3y annualised total return (NAV; computed when absent), 0→16 %/yr |
| Consistency (1-yr holds) | 20 | beat-cash share 45→90 % (10), 10th-pct 1-yr return −25→+3 % (6), max drawdown −50→−8 % (4) |
| Momentum & trend | 18 | 12-1 m −10→+25 % (6), 6 m −8→+15 % (4), >200-day (3), >50-day (2), 50>200 (1), off 52w high 20→2 % (2) |
| Risk-adjusted | 8 | (long-run − cash) / vol, 0→1.0 |
| Cost | 14 | expense ratio 0.75→0.05 % |
| Fund quality | 12 | AUM log $50 m→$50 bn (6), spread % (or $ volume) (4), age 1→5 y (2) |
| Holdings | 8 | equity: top-10 concentration (3) + max sector (1) + analyst view & breadth of top holdings (4); bonds: diversified (3) + investment-grade share (5); single commodity: 0 |

   Missing data never raises a score (0 points for that part). "Beat cash", not "made money",
   is scored so T-bill funds cannot top a buy-and-hold list on certainty alone; both figures are
   shown. If history covers < 70 % of candidates the whole list falls back to the base score
   (one scale, a warning says so).
8. Rank → dedupe by exposure → **holdings enrichment** for the top 20 winners + extras (DB
   cache 12 h via the VM's lookup; top holdings' analyst ratings via one batched v7 quote) →
   final score → top 40 → `etfs`; extras outside the 40 → new `ResearchSet.etfOthers`.

Request budget per build: ~11 screen + 1-2 quote + 5-6 spark + ≤20 holdings (usually cached)
+ 1-3 quote ≈ 20-40, only when the tab is open (6 h TTL) or on a FULL offline pass.

Card: score + pillar breakdown, "1-yr hold: profitable X% · beat cash Y% · median Z%", app's
one-line read, facts grid (+ P/E, 3 m, vol, max drawdown), top holdings, OWNED chip, overlap
with Tj's holdings, alternatives, Claude block.

## 3. Ask Claude (file round trip) — `EtfReviewBridge`

Button at the top of the ETF tab. `vm.askClaudeEtfs()`:
1. busy "Updating data for Claude…": refresh holdings' quotes (one batch), rebuild the ETF
   list if older than 20 min (else reuse), fetch fund holdings for the top 25 + held ETFs.
2. Build the prompt (zero context): what the app is, the task (ranked best-to-buy-today list,
   1 y+ hold, portfolio-aware), **explicit permission and instruction to do deep online
   research** (prices, holdings, news, analyst/strategist reports, flows, macro), rules (US
   ETFs, no leveraged/inverse/single-stock, one per exposure, may add funds, candid), how the
   app's numbers were built, the answer schema, how to deliver/import; then a JSON bundle:
   portfolio (totals, every position with shares/value/weight/cost/P&L/type), look-through
   exposure (direct stocks + held ETFs' top holdings × weight, sector mix), previous Claude
   review (if any), the app's ranking (40 funds, all metrics, pillars, reasons, top-10 holdings
   for the top 25), feed problems, data age.
3. `deliverPrompt` → Downloads/Portfolio/claude-etf-prompt.md + share sheet.
If the refresh fails (offline), the prompt is still written from cache and says how old it is.

## 4. Import — `etfReview` payload

```
{"portfolioAppResponse":1,"etfReview":{"schema":1,"asOf":"YYYY-MM-DD","summary":...,
 "marketView":...,"portfolioFit":...,"ranked":[{"rank","symbol","name","verdict"
 (strong buy|buy|hold|avoid),"conviction" 1-10,"category","role","allocationPct","why",
 "risks","portfolioNote","alternatives":[...]}],"avoid":[{"symbol","why"}],
 "sources":[...],"notes":...}}
```
Parser: prompt file refused; template echo refused (schema phrases added to
`ClaudeBridge.TEMPLATE_PHRASES`); symbols validated + de-duplicated (keyed list); ranks
renumbered; ≤40 picks; leveraged names dropped; old `asOf` ages the review. Routed by
content: `SharedAnswer.Kind.ETF_REVIEW` (before RESEARCH), Research picker and Advice picker.

Stored as `Keys.ETF_REVIEW` (backed up — a Claude round trip is not a derived cache).
View pref `Keys.ETF_VIEW` (claude|app). On import the tab switches to **Claude's ranking**:
picks in Claude's order joined with the app's own metrics/score (Claude-added funds are
scored by the same pipeline: they become extras on the next build, and an immediate
`scoreEtfExtras` pass fills them now), then a "Claude would avoid" section. A header card
shows the summary/market view/portfolio fit/sources, the age, the toggle back to the app's
ranking, and Remove. The API-key path ("Review with the API") uses the same prompt + parser.

The generic Trending/Best prompt no longer carries ETFs (the ETF tab has its own flow);
`ResearchBridge` still parses an old answer's `etfs` for backward compatibility.

## 5. Tests

EtfStatsTest, EtfDeepScoreTest, EtfHistoryTest (spark parse), EtfCoreTest,
EtfReviewBridgeTest (prompt content, parse/validate, template/prompt rejection, dupes, round
trip), SharedAnswer routing; existing ETF tests updated only where behaviour changed on
purpose (bond pages, generic prompt no longer carries ETFs).

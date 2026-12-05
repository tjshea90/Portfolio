# CHECKPOINT 1778 — read me first, then TASKS.md

**Written:** 2026-12-05T18:09:04Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `042626b4` (this checkpoint is the commit after it)

## Just done
X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFacts stats/pillars/holdings/read/est; new EtfStats/EtfPillars/EtfHoldingsBrief), FundHoldings.investmentGradePct + bondRatings parse, EtfScreener.rowOf shared parser, net/EtfCore.kt (curated most-held list), net/EtfQuotes.kt (raw batched v7 quote w/ crumb)

## Do this next
X1 rest: net/EtfHistory.kt (spark 5y weekly <=20/batch + ^IRX, parse, pure stats per DESIGN.md); bond_etfs 4 pages in Research.buildEtfs; compile via bash tools/gradle.sh :app:compileDebugKotlin; then X2 EtfScore.deep + pipeline per audits/2026-12-05/DESIGN.md

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  f1a5fb49 ckpt 1777: X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
  4e2701c1 ckpt 1775: v8.9 shipped: GitHub run #53 green, Release published, recorded in BUILDLOG.
  110d3f5f ckpt 1774: gated v8.9 (code 108) and pushed it: checkinit, the full unit suite and the 
  80b28c49 ckpt 1773: Full suite green (1650 tests); TASKS R1-R3 ticked; versionCode 108 / v8.9
  3ab4f861 ckpt 1772: R1+R2 implemented: OfflineSync.Mode.PRICES (holdings+watch prices/charts onl
  e9c417ff ckpt 1771: Recorded Tj's 2026-11-20 request (Prices-only refresh level + stock-page ref
  209cecef ckpt 1770: handoff saved (.handoff/, CLAUDE.md/AGENTS.md learnings)
  bbf0dcbf ckpt 1769: v8.8 released and recorded
  87d5ebab ckpt 1768: offline refresh survives backgrounding: dataSync foreground service + fgScop
```

(5 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

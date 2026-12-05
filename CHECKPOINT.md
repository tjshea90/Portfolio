# CHECKPOINT 1788 — read me first, then TASKS.md

**Written:** 2026-12-05T19:05:47Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `d74bfbaf` (this checkpoint is the commit after it)

## Just done
v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATCHED: android.yml full_build=true on main, run id 47557529667 (https://github.com/tjshea90/Portfolio/actions/runs/47557529667)

## Do this next
Do NOT re-trigger. Check the run: gh api repos/tjshea90/Portfolio/actions/runs/47557529667 --jq '.status+" "+(.conclusion//"")'. When completed/success: confirm release (gh api repos/tjshea90/Portfolio/releases/tags/v9.0 --jq .html_url), then bash tools/record-release.sh v9.0 'v9.0: ETF tab rebuilt - ranks ~1,000 funds on 5 years of prices (1-year-hold record vs T-bills, momentum, risk, cost, size, holdings); Ask Claude writes a self-contained research prompt after refreshing all data; Import review shows Claude's ranked list beside the app's own scores', tick X6, post the Release link. If it failed: read the failed job log, fix, re-ship.

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  d74bfbaf ckpt 1787: gated v9.0 (code 109) and pushed it: checkinit, the full unit suite and the 
  5bdaa291 ckpt 1786: Light test pass done + X5 ticked: full suite 1695 tests 0 failed; fixes = re
  7d4d5d31 ckpt 1785: Light test pass part 1: reviewEtfsWithApi moved to viewModelScope (paid minu
  a5ff5fbe ckpt 1784: Full suite green (1695 tests, 0 failed) after fetching the SDK-34 Robolectri
  222ec27a ckpt 1783: X5 tests written + green: EtfEngine1205Test (spark parse, hold record vs mea
  6fb8e123 ckpt 1782: Generic ResearchBridge prompt no longer carries ETFs (ETF tab has its own Et
  7be992a0 ckpt 1781: ETF tab UI compiled: EtfReviewUi.kt (EtfAskPanel w/ progress, EtfReviewHeade
  d9c6fde4 ckpt 1780: X1-X4 backend compiled clean: EtfHistory/EtfCore/EtfQuotes data layer, EtfSc
  1b3c0646 ckpt 1779: X1+X2 engine compiled: EtfHistory (spark 5y weekly <=20/batch + ^IRX cash, p
  c4876592 ckpt 1778: X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFa
```

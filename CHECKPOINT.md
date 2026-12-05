# CHECKPOINT 1791 — read me first, then TASKS.md

**Written:** 2026-12-05T20:38:01Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `9d8c8ef7` (this checkpoint is the commit after it)

## Just done
A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualReturnNavY3/Y5 are CALENDAR-YEAR returns (2023/2021), not trailing annualized - measured live vs chart adjclose, evidence in audits/2026-12-05b/ANNUALIZED.md; the app's own price+yield estimate is within ~0.5%/yr

## Do this next
A3: stop reading annualReturnNavY3/Y5 in EtfScreener.rowOf; use computed trailing CAGR (EtfHistory) for score/card/prompt; optionally add fundPerformance trailingReturns to the HoldingsFeed quoteSummary call for exact figures on enriched funds; fix labels; force ETF cache rebuild; check EtfScore.best confidence with 3y/5y absent

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md
    ?? audits/2026-12-05b/

## Last ten checkpoints
```
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
  c24f44b1 ckpt 1788: v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATC
  d74bfbaf ckpt 1787: gated v9.0 (code 109) and pushed it: checkinit, the full unit suite and the 
  5bdaa291 ckpt 1786: Light test pass done + X5 ticked: full suite 1695 tests 0 failed; fixes = re
  7d4d5d31 ckpt 1785: Light test pass part 1: reviewEtfsWithApi moved to viewModelScope (paid minu
  a5ff5fbe ckpt 1784: Full suite green (1695 tests, 0 failed) after fetching the SDK-34 Robolectri
  222ec27a ckpt 1783: X5 tests written + green: EtfEngine1205Test (spark parse, hold record vs mea
  6fb8e123 ckpt 1782: Generic ResearchBridge prompt no longer carries ETFs (ETF tab has its own Et
  7be992a0 ckpt 1781: ETF tab UI compiled: EtfReviewUi.kt (EtfAskPanel w/ progress, EtfReviewHeade
```

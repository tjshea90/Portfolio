# CHECKPOINT 1793 — read me first, then TASKS.md

**Written:** 2026-12-05T20:45:15Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `dce0540c` (this checkpoint is the commit after it)

## Just done
A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once), EtfRow/EtfFacts.returnsAsOf, Research.withTrailing attaches Morningstar 3y/5y to enriched funds before the final deep score (buildEtfs step 8 + others + scoreEtfs), toDeepRow carries returnsAsOf

## Do this next
A3c: facts grid '≈' when estimated + EtfReviewUi note by source; EtfReviewBridge.fundJson + prompt text + ResearchBridge keys explicit (trailing annualised total return, source/asOf); ETF_SOURCES text; force ETF cache rebuild (etf methodology version); then A4 tests

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
  c24f44b1 ckpt 1788: v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATC
  d74bfbaf ckpt 1787: gated v9.0 (code 109) and pushed it: checkinit, the full unit suite and the 
  5bdaa291 ckpt 1786: Light test pass done + X5 ticked: full suite 1695 tests 0 failed; fixes = re
  7d4d5d31 ckpt 1785: Light test pass part 1: reviewEtfsWithApi moved to viewModelScope (paid minu
  a5ff5fbe ckpt 1784: Full suite green (1695 tests, 0 failed) after fetching the SDK-34 Robolectri
  222ec27a ckpt 1783: X5 tests written + green: EtfEngine1205Test (spark parse, hold record vs mea
```

(3 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

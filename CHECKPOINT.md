# CHECKPOINT 1794 — read me first, then TASKS.md

**Written:** 2026-12-05T20:49:47Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `75b0f00d` (this checkpoint is the commit after it)

## Just done
A3c done: ≈ markers + returnsSourceNote on cards; prompt keys trailing3y/5yAnnualisedTotalReturnPct + trailingReturnsSource + methodology; ResearchSet.etfMethod + ETF_METHOD=2 (buildEtfs/screenOnly stamp it, etfsStale/refreshForEtfClaude rebuild old lists, rebuildEtfsNow copies it), scrubPreMethodEtfReturns on cold load

## Do this next
A4: fix EtfTest SMH asserts (3y/5y now 0), grep tests for old prompt keys/notes, add tests (HoldingsFeed.trailing, FundHoldings codec+stale, withTrailing, EtfScore.best 1y term, approxPct/returnsSourceNote, returnsSource + prompt keys, etfMethod codec, scrubPreMethodEtfReturns, etfsStale), checkinit + full suite, light test, tick A1-A4, ship v9.1 (code 110), post link

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  91d2aadc ckpt 1793: A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once)
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
  c24f44b1 ckpt 1788: v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATC
  d74bfbaf ckpt 1787: gated v9.0 (code 109) and pushed it: checkinit, the full unit suite and the 
  5bdaa291 ckpt 1786: Light test pass done + X5 ticked: full suite 1695 tests 0 failed; fixes = re
  7d4d5d31 ckpt 1785: Light test pass part 1: reviewEtfsWithApi moved to viewModelScope (paid minu
  a5ff5fbe ckpt 1784: Full suite green (1695 tests, 0 failed) after fetching the SDK-34 Robolectri
```

(4 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

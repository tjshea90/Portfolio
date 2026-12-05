# CHECKPOINT 1795 — read me first, then TASKS.md

**Written:** 2026-12-05T20:53:02Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `ef834ef7` (this checkpoint is the commit after it)

## Just done
Bug fix found in A4 prep: carryExplanations.keepEtfs now carries etfMethod (stock rebuilds were re-stamping a current fund list as method 0 -> stale + 3y/5y scrubbed on cold start); HoldingsFeed.trailing as-of falls back to the NAV block's date

## Do this next
Write app/src/test/java/com/tj/portfolio/AnnualizedReturns1205bTest.kt (trailing parse, FundHoldings codec+stale, withTrailing+deep, best 1y term, approxPct/returnsSourceNote/returnsSource, etfMethod codec, scrub, carryExplanations keeps etfMethod, VM cold load scrub + etfsStale); fix EtfTest SMH asserts + prompt-key asserts (EtfTest:525, EtfReviewBridge1205Test:113); run suite; ship v9.1

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  8ec1241d ckpt 1794: A3c done: ≈ markers + returnsSourceNote on cards; prompt keys trailing3y/5
  91d2aadc ckpt 1793: A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once)
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
  c24f44b1 ckpt 1788: v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATC
  d74bfbaf ckpt 1787: gated v9.0 (code 109) and pushed it: checkinit, the full unit suite and the 
  5bdaa291 ckpt 1786: Light test pass done + X5 ticked: full suite 1695 tests 0 failed; fixes = re
  7d4d5d31 ckpt 1785: Light test pass part 1: reviewEtfsWithApi moved to viewModelScope (paid minu
```

(2 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

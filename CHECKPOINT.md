# CHECKPOINT 1796 — read me first, then TASKS.md

**Written:** 2026-12-05T20:57:40Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `22b50cf0` (this checkpoint is the commit after it)

## Just done
A1-A3 ticked in TASKS.md; new AnnualizedReturns1205bTest (27 tests); EtfTest SMH asserts now 0 (calendar-year fields not read) + prompt key asserts renamed; light-test finds fixed: FactCell drew '≈-x%' green (now strips ≈ before the sign test), fundJson test reads the nested 'returns' object

## Do this next
Suite running (first run: 1 failure in the new test, fixed - fundJson returns are nested). Re-run full suite to confirm green incl. the FactCell fix, then bump versionCode 110 / versionName 9.1, ship.sh, dispatch android.yml full_build, wait green, record-release v9.1, tick A4, post https://github.com/tjshea90/Portfolio/releases/tag/v9.1

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  3bb14f14 ckpt 1795: Bug fix found in A4 prep: carryExplanations.keepEtfs now carries etfMethod (
  8ec1241d ckpt 1794: A3c done: ≈ markers + returnsSourceNote on cards; prompt keys trailing3y/5
  91d2aadc ckpt 1793: A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once)
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
  c24f44b1 ckpt 1788: v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATC
  d74bfbaf ckpt 1787: gated v9.0 (code 109) and pushed it: checkinit, the full unit suite and the 
  5bdaa291 ckpt 1786: Light test pass done + X5 ticked: full suite 1695 tests 0 failed; fixes = re
```

(5 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

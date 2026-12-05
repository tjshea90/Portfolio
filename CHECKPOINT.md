# CHECKPOINT 1797 — read me first, then TASKS.md

**Written:** 2026-12-05T20:58:36Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `39a09d02` (this checkpoint is the commit after it)

## Just done
A4: new AnnualizedReturns1205bTest 27/27 green; first full run 1722 tests, only failure was that test's nested-JSON read (fixed); version bumped to 9.1 / code 110

## Do this next
Run bash ship.sh (full gate), then dispatch android.yml full_build=true on main, wait for green, record-release v9.1, tick A4, post https://github.com/tjshea90/Portfolio/releases/tag/v9.1

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  2d3d79cd ckpt 1796: A1-A3 ticked in TASKS.md; new AnnualizedReturns1205bTest (27 tests); EtfTest
  3bb14f14 ckpt 1795: Bug fix found in A4 prep: carryExplanations.keepEtfs now carries etfMethod (
  8ec1241d ckpt 1794: A3c done: ≈ markers + returnsSourceNote on cards; prompt keys trailing3y/5
  91d2aadc ckpt 1793: A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once)
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
  c24f44b1 ckpt 1788: v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATC
  d74bfbaf ckpt 1787: gated v9.0 (code 109) and pushed it: checkinit, the full unit suite and the 
```

(1 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

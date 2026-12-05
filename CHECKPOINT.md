# CHECKPOINT 1801 — read me first, then TASKS.md

**Written:** 2026-12-05T21:14:23Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `f9d09c70` (this checkpoint is the commit after it)

## Just done
SHIPPED v9.1 (code 110): GitHub run 47568685558 green on attempt 2 (attempt 1 = Maven Central download flake in Robolectric), Release published with Portfolio-v9.1.apk, recorded in BUILDLOG.md; A4 ticked - the 2026-12-05b annualized-returns request (A1-A4) is complete

## Do this next
Nothing open from Tj. Optional hardening if the Robolectric download flakes again: cache ~/.m2/repository/org/robolectric in android.yml before 'Unit tests'. Otherwise wait for Tj's next request

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md
     M TASKS.md

## Last ten checkpoints
```
  267e3f42 ckpt 1800: Build run 47568685558 FAILED at Unit tests on the runner: all 64 Robolectric
  0e1ec10a ckpt 1799: v9.1 (code 110) gated by ship.sh (1722 tests green) and pushed (2e857c11, on
  2e857c11 ckpt 1798: gated v9.1 (code 110) and pushed it: checkinit, the full unit suite and the 
  912adf1f ckpt 1797: A4: new AnnualizedReturns1205bTest 27/27 green; first full run 1722 tests, o
  2d3d79cd ckpt 1796: A1-A3 ticked in TASKS.md; new AnnualizedReturns1205bTest (27 tests); EtfTest
  3bb14f14 ckpt 1795: Bug fix found in A4 prep: carryExplanations.keepEtfs now carries etfMethod (
  8ec1241d ckpt 1794: A3c done: ≈ markers + returnsSourceNote on cards; prompt keys trailing3y/5
  91d2aadc ckpt 1793: A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once)
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
```

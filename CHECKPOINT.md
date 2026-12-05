# CHECKPOINT 1798 — read me first, then TASKS.md

**Written:** 2026-12-05T21:00:22Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `912adf1f` (this checkpoint is the commit after it)

## Just done
gated v9.1 (code 110) and pushed it: checkinit, the full unit suite and the
versionCode check all passed here. NOT yet built - GitHub has not been asked.

## Do this next
TRIGGER THE BUILD: mcp__github__actions_run_trigger, method run_workflow, workflow
android.yml, ref main, inputs {"full_build": "true"}. When that run is green,
confirm the Release is published (get_release_by_tag is enough) and then run:
  bash tools/record-release.sh v9.1 "v9.1: ETF 3Y/5Y returns fixed - they were single calendar years (2023/2021), now trailing annualised total returns (Morningstar for the top funds and yours, else estimated from 5 years of prices, marked ≈); same fix in the ranking and in both Ask Claude prompts"
Do NOT try to send Tj the APK - he downloads it himself from the Release page
(CLAUDE.md, his rule of 2026-09-11), and this container cannot fetch a private
repo's release asset bytes anyway.

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  912adf1f ckpt 1797: A4: new AnnualizedReturns1205bTest 27/27 green; first full run 1722 tests, o
  2d3d79cd ckpt 1796: A1-A3 ticked in TASKS.md; new AnnualizedReturns1205bTest (27 tests); EtfTest
  3bb14f14 ckpt 1795: Bug fix found in A4 prep: carryExplanations.keepEtfs now carries etfMethod (
  8ec1241d ckpt 1794: A3c done: ≈ markers + returnsSourceNote on cards; prompt keys trailing3y/5
  91d2aadc ckpt 1793: A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once)
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
  c24f44b1 ckpt 1788: v9.0 (code 109) gated by ship.sh and pushed (d74bfbaf); GitHub build DISPATC
```

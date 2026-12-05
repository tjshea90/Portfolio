# CHECKPOINT 1799 — read me first, then TASKS.md

**Written:** 2026-12-05T21:00:54Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `2e857c11` (this checkpoint is the commit after it)

## Just done
v9.1 (code 110) gated by ship.sh (1722 tests green) and pushed (2e857c11, on origin/main); GitHub build DISPATCHED: android.yml full_build=true on main, run id 47568685558 (https://github.com/tjshea90/Portfolio/actions/runs/47568685558)

## Do this next
Wait for run 47568685558 to go green (gh api repos/tjshea90/Portfolio/actions/runs/47568685558 --jq .conclusion), confirm Release v9.1 (gh api repos/tjshea90/Portfolio/releases/tags/v9.1 --jq .html_url), then bash tools/record-release.sh v9.1 "<ship note>", tick A4 in TASKS.md, ckpt, post the link

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  2e857c11 ckpt 1798: gated v9.1 (code 110) and pushed it: checkinit, the full unit suite and the 
  912adf1f ckpt 1797: A4: new AnnualizedReturns1205bTest 27/27 green; first full run 1722 tests, o
  2d3d79cd ckpt 1796: A1-A3 ticked in TASKS.md; new AnnualizedReturns1205bTest (27 tests); EtfTest
  3bb14f14 ckpt 1795: Bug fix found in A4 prep: carryExplanations.keepEtfs now carries etfMethod (
  8ec1241d ckpt 1794: A3c done: ≈ markers + returnsSourceNote on cards; prompt keys trailing3y/5
  91d2aadc ckpt 1793: A3b done: FundHoldings.performanceChecked (old fund cache rows re-read once)
  c9d1952f ckpt 1792: A3a: EtfScreener no longer reads annualReturnNavY3/Y5 (calendar years); EtfS
  4aa0eb12 ckpt 1791: A1+A2 done: the only annualized figures are the ETF 3Y/5Y; Yahoo's annualRet
  9d8c8ef7 ckpt 1790: Captured Tj's 2026-12-05b request (annualized return numbers Claude says are
  119e9630 ckpt 1789: SHIPPED v9.0 (code 109): GitHub run 47557529667 green, Release published wit
```

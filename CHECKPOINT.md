# CHECKPOINT 1784 — read me first, then TASKS.md

**Written:** 2026-12-05T18:55:17Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `fe2e85ac` (this checkpoint is the commit after it)

## Just done
Full suite green (1695 tests, 0 failed) after fetching the SDK-34 Robolectric jar from Google's Maven mirror; added tools/robolectric-jars.sh (sha512-verified mirror fetch, called by prewarm.sh) + BRIEF trap #6

## Do this next
Light test pass: read full diff since 1b3c0646^/session start for logic bugs, grep callers of changed APIs (buildEtfs signature, ResearchCard params, ResearchBridge bundle, carryEtfExplanations filter); then tick X1-X5 in TASKS.md; X6 ship v9.0

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  222ec27a ckpt 1783: X5 tests written + green: EtfEngine1205Test (spark parse, hold record vs mea
  6fb8e123 ckpt 1782: Generic ResearchBridge prompt no longer carries ETFs (ETF tab has its own Et
  7be992a0 ckpt 1781: ETF tab UI compiled: EtfReviewUi.kt (EtfAskPanel w/ progress, EtfReviewHeade
  d9c6fde4 ckpt 1780: X1-X4 backend compiled clean: EtfHistory/EtfCore/EtfQuotes data layer, EtfSc
  1b3c0646 ckpt 1779: X1+X2 engine compiled: EtfHistory (spark 5y weekly <=20/batch + ^IRX cash, p
  c4876592 ckpt 1778: X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFa
  f1a5fb49 ckpt 1777: X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
  4e2701c1 ckpt 1775: v8.9 shipped: GitHub run #53 green, Release published, recorded in BUILDLOG.
  110d3f5f ckpt 1774: gated v8.9 (code 108) and pushed it: checkinit, the full unit suite and the 
```

(1 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

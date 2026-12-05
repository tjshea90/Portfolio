# CHECKPOINT 1785 — read me first, then TASKS.md

**Written:** 2026-12-05T18:59:54Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `1611aef4` (this checkpoint is the commit after it)

## Just done
Light test pass part 1: reviewEtfsWithApi moved to viewModelScope (paid minutes-long call no longer cancelled by ON_STOP, matches explainResearch); scoreEtfExtras on viewModelScope (L-3 cancelled-fgScope trap); rebuildEtfsNow self-heals review picks imported mid-build; ETF tab copy 'about 850' -> 'about a thousand' funds

## Do this next
Continue light test: compile + run EtfReview*/EtfEngine*/Research*/Etf* tests; review EtfReviewUi.kt + EtfReviewBridge.parse edge cases; then tick X1-X5 in TASKS.md; X6 ship v9.0 (code 109)

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  a5ff5fbe ckpt 1784: Full suite green (1695 tests, 0 failed) after fetching the SDK-34 Robolectri
  222ec27a ckpt 1783: X5 tests written + green: EtfEngine1205Test (spark parse, hold record vs mea
  6fb8e123 ckpt 1782: Generic ResearchBridge prompt no longer carries ETFs (ETF tab has its own Et
  7be992a0 ckpt 1781: ETF tab UI compiled: EtfReviewUi.kt (EtfAskPanel w/ progress, EtfReviewHeade
  d9c6fde4 ckpt 1780: X1-X4 backend compiled clean: EtfHistory/EtfCore/EtfQuotes data layer, EtfSc
  1b3c0646 ckpt 1779: X1+X2 engine compiled: EtfHistory (spark 5y weekly <=20/batch + ^IRX cash, p
  c4876592 ckpt 1778: X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFa
  f1a5fb49 ckpt 1777: X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
  4e2701c1 ckpt 1775: v8.9 shipped: GitHub run #53 green, Release published, recorded in BUILDLOG.
```

(2 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

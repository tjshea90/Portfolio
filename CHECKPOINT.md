# CHECKPOINT 1786 — read me first, then TASKS.md

**Written:** 2026-12-05T19:03:13Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `1aefa27d` (this checkpoint is the commit after it)

## Just done
Light test pass done + X5 ticked: full suite 1695 tests 0 failed; fixes = reviewEtfsWithApi on viewModelScope, scoreEtfExtras on viewModelScope, rebuildEtfsNow self-heals picks imported mid-build, Advice/Activity picker ETF import navigates to Research, 'Hide Claude's ...' capital, fund-count copy; X1-X5 ticked in TASKS.md; versionCode 109 / versionName 9.0 bumped

## Do this next
X6: bash ship.sh 'v9.0: ...' then trigger android.yml full_build=true on main via gh api, wait green, bash tools/record-release.sh v9.0 '<note>', post https://github.com/tjshea90/Portfolio/releases/tag/v9.0

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md
     M TASKS.md

## Last ten checkpoints
```
  7d4d5d31 ckpt 1785: Light test pass part 1: reviewEtfsWithApi moved to viewModelScope (paid minu
  a5ff5fbe ckpt 1784: Full suite green (1695 tests, 0 failed) after fetching the SDK-34 Robolectri
  222ec27a ckpt 1783: X5 tests written + green: EtfEngine1205Test (spark parse, hold record vs mea
  6fb8e123 ckpt 1782: Generic ResearchBridge prompt no longer carries ETFs (ETF tab has its own Et
  7be992a0 ckpt 1781: ETF tab UI compiled: EtfReviewUi.kt (EtfAskPanel w/ progress, EtfReviewHeade
  d9c6fde4 ckpt 1780: X1-X4 backend compiled clean: EtfHistory/EtfCore/EtfQuotes data layer, EtfSc
  1b3c0646 ckpt 1779: X1+X2 engine compiled: EtfHistory (spark 5y weekly <=20/batch + ^IRX cash, p
  c4876592 ckpt 1778: X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFa
  f1a5fb49 ckpt 1777: X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
```

(4 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

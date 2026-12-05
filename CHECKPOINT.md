# CHECKPOINT 1779 — read me first, then TASKS.md

**Written:** 2026-12-05T18:20:00Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `429fd236` (this checkpoint is the commit after it)

## Just done
X1+X2 engine compiled: EtfHistory (spark 5y weekly <=20/batch + ^IRX cash, pure stats incl 1-yr-hold record), EtfScore.deep 7 pillars + brief/holdingStrength, Research.buildEtfs rewritten (screens bond x4, core supplement via EtfQuotes, candidates top100+core+extras, history coverage>=70% else screen-only fallback, dedupe, holdings top25 via holdingsOf lambda, etfOthers), ResearchSet.etfOthers codec, HoldingsFeed Treasury IG, list labels; X0 ticked

## Do this next
VM wiring: loadEtfs passes extras (held ETFs + Claude picks) + holdingsOf (memory/disk/network FundHoldings, 12h cache) + progress StateFlow; carry etfOthers in carryEtfExplanations/keepEtfs; then X3 EtfReviewBridge prompt + askClaudeEtfs, X4 import/UI, X5 tests

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md
     M TASKS.md

## Last ten checkpoints
```
  c4876592 ckpt 1778: X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFa
  f1a5fb49 ckpt 1777: X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
  4e2701c1 ckpt 1775: v8.9 shipped: GitHub run #53 green, Release published, recorded in BUILDLOG.
  110d3f5f ckpt 1774: gated v8.9 (code 108) and pushed it: checkinit, the full unit suite and the 
  80b28c49 ckpt 1773: Full suite green (1650 tests); TASKS R1-R3 ticked; versionCode 108 / v8.9
  3ab4f861 ckpt 1772: R1+R2 implemented: OfflineSync.Mode.PRICES (holdings+watch prices/charts onl
  e9c417ff ckpt 1771: Recorded Tj's 2026-11-20 request (Prices-only refresh level + stock-page ref
  209cecef ckpt 1770: handoff saved (.handoff/, CLAUDE.md/AGENTS.md learnings)
  bbf0dcbf ckpt 1769: v8.8 released and recorded
```

(6 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

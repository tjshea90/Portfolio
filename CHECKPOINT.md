# CHECKPOINT 1777 — read me first, then TASKS.md

**Written:** 2026-12-05T18:02:28Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `a107a59a` (this checkpoint is the commit after it)

## Just done
X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38/86 core ETFs missing, no risk/momentum/holdings in score, generic 10-row prompt, import can't re-rank; design: core supplement + spark 5y weekly stats + 7-pillar deep score + holdings enrichment + EtfReviewBridge prompt/import + Claude-ranked view)

## Do this next
X1: data layer - EtfCore list, EtfHistory (spark) + EtfStats pure, EtfRow bid/ask/pe, bond 4 pages, holdings bondRatings; then X2 EtfScore.deep + buildEtfs pipeline

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
  4e2701c1 ckpt 1775: v8.9 shipped: GitHub run #53 green, Release published, recorded in BUILDLOG.
  110d3f5f ckpt 1774: gated v8.9 (code 108) and pushed it: checkinit, the full unit suite and the 
  80b28c49 ckpt 1773: Full suite green (1650 tests); TASKS R1-R3 ticked; versionCode 108 / v8.9
  3ab4f861 ckpt 1772: R1+R2 implemented: OfflineSync.Mode.PRICES (holdings+watch prices/charts onl
  e9c417ff ckpt 1771: Recorded Tj's 2026-11-20 request (Prices-only refresh level + stock-page ref
  209cecef ckpt 1770: handoff saved (.handoff/, CLAUDE.md/AGENTS.md learnings)
  bbf0dcbf ckpt 1769: v8.8 released and recorded
  87d5ebab ckpt 1768: offline refresh survives backgrounding: dataSync foreground service + fgScop
  9ed0d423 ckpt 1767: captured background refresh request
```

(1 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

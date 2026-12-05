# CHECKPOINT 1783 — read me first, then TASKS.md

**Written:** 2026-12-05T18:52:47Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `7b0d794f` (this checkpoint is the commit after it)

## Just done
X5 tests written + green: EtfEngine1205Test (spark parse, hold record vs measured T-bills, yield cap, drawdowns, 7-pillar deep score incl. T-bill-can't-top, holdings, codec), EtfReviewBridge1205Test (zero-context prompt content, bundle/look-through, refresh note fix, parser validation/renumber/dedupe/leveraged/avoid/sources, template echo, routing, API prompt), EtfReviewUi1205Test (pick card, header toggle/age warning, insights, avoid card, helpers); EtfTest+ResearchTest updated for ETFs leaving the stock prompt; fixed refreshNote 'about 0 hours'; sourceUrl extraction

## Do this next
Add Google-mirror fallback for Robolectric android-all jars to tools/prewarm.sh; run full suite; light test pass (diff read + grep callers); tick X1-X5 in TASKS.md; X6 ship v9.0

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  6fb8e123 ckpt 1782: Generic ResearchBridge prompt no longer carries ETFs (ETF tab has its own Et
  7be992a0 ckpt 1781: ETF tab UI compiled: EtfReviewUi.kt (EtfAskPanel w/ progress, EtfReviewHeade
  d9c6fde4 ckpt 1780: X1-X4 backend compiled clean: EtfHistory/EtfCore/EtfQuotes data layer, EtfSc
  1b3c0646 ckpt 1779: X1+X2 engine compiled: EtfHistory (spark 5y weekly <=20/batch + ^IRX cash, p
  c4876592 ckpt 1778: X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFa
  f1a5fb49 ckpt 1777: X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
  4e2701c1 ckpt 1775: v8.9 shipped: GitHub run #53 green, Release published, recorded in BUILDLOG.
  110d3f5f ckpt 1774: gated v8.9 (code 108) and pushed it: checkinit, the full unit suite and the 
  80b28c49 ckpt 1773: Full suite green (1650 tests); TASKS R1-R3 ticked; versionCode 108 / v8.9
```

(8 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

# CHECKPOINT 1780 — read me first, then TASKS.md

**Written:** 2026-12-05T18:32:23Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `932b6b5d` (this checkpoint is the commit after it)

## Just done
X1-X4 backend compiled clean: EtfHistory/EtfCore/EtfQuotes data layer, EtfScore.deep 7-pillar engine, Research.buildEtfs pipeline + scoreEtfs(extras), data/EtfReview model, net/EtfReviewBridge (zero-context prompt + bundle w/ portfolio look-through + strict parser), SharedAnswer.Kind.ETF_REVIEW routing, Claude.etfReview API call, Keys.ETF_REVIEW/ETF_VIEW, VM flows+askClaudeEtfs/importEtfReview/applyEtfReview/scoreEtfExtras

## Do this next
ETF tab UI in ResearchScreen: Ask Claude/Import panel w/ progress, review header (summary/market/portfolio fit/sources/age, Claude|App toggle, Remove), Claude-ranked view (pick cards joined with app rows, avoid list), card enhancements (pillars, hold record, holdings, OWNED), etfOthers section; then X5 tests + full suite; then X6 ship v9.0

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  1b3c0646 ckpt 1779: X1+X2 engine compiled: EtfHistory (spark 5y weekly <=20/batch + ^IRX cash, p
  c4876592 ckpt 1778: X1 partial (not compiled yet): EtfModels (EtfRow bid/ask/pe/spreadPct; EtfFa
  f1a5fb49 ckpt 1777: X0 done: audits/2026-12-05/DESIGN.md (audit: bond list truncated 394>300, 38
  36235bd4 ckpt 1776: Recorded Tj's 2026-12-05 request (Research ETF tab audit + best-ETF ranking 
  4e2701c1 ckpt 1775: v8.9 shipped: GitHub run #53 green, Release published, recorded in BUILDLOG.
  110d3f5f ckpt 1774: gated v8.9 (code 108) and pushed it: checkinit, the full unit suite and the 
  80b28c49 ckpt 1773: Full suite green (1650 tests); TASKS R1-R3 ticked; versionCode 108 / v8.9
  3ab4f861 ckpt 1772: R1+R2 implemented: OfflineSync.Mode.PRICES (holdings+watch prices/charts onl
  e9c417ff ckpt 1771: Recorded Tj's 2026-11-20 request (Prices-only refresh level + stock-page ref
  209cecef ckpt 1770: handoff saved (.handoff/, CLAUDE.md/AGENTS.md learnings)
```

(8 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

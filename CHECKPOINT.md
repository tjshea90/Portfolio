# CHECKPOINT 1809 — read me first, then TASKS.md

**Written:** 2026-12-16T01:06:13Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/etf-research-claude-integration-um85ft` · **builds on:** `2df4488a` (this checkpoint is the commit after it)

## Just done
gated v9.4 (code 113) and pushed it: checkinit, the full unit suite and the
versionCode check all passed here. NOT yet built - GitHub has not been asked.

## Do this next
TRIGGER THE BUILD: mcp__github__actions_run_trigger, method run_workflow, workflow
android.yml, ref main, inputs {"full_build": "true"}. When that run is green,
confirm the Release is published (get_release_by_tag is enough) and then run:
  bash tools/record-release.sh v9.4 "v9.4: Public.com read-only view - positions, cash, buying power, open orders; Ally | Public | Both switch with combined totals"
Do NOT try to send Tj the APK - he downloads it himself from the Release page
(CLAUDE.md, his rule of 2026-09-11), and this container cannot fetch a private
repo's release asset bytes anyway.

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  2df4488a ckpt 1808: P1 built: PublicApi.snapshot, PublicParse, PublicScreen, Ally|Public|Both ch
  be359d89 ckpt 1807: gated v9.3 (code 112) and pushed it: checkinit, the full unit suite and the 
  9acb4a9e ckpt 1806: P0 built: PublicApi.test, SecretBox, Settings card; v9.3 code 112
  6f3c6359 ckpt 1805: wrote Public API request P0-P3 into TASKS
  86af801f ckpt 1804: gated v9.2 (code 111) and pushed it: checkinit, the full unit suite and the 
  6df20771 ckpt 1803: H1-H14 implemented, suite 1723/0, versionCode 111/9.2
  60b5fbfa ckpt 1802: wrote H1-H15 into TASKS
  17585c9e ckpt 1801: SHIPPED v9.1 (code 110): GitHub run 47568685558 green on attempt 2 (attempt 
  267e3f42 ckpt 1800: Build run 47568685558 FAILED at Unit tests on the runner: all 64 Robolectric
  0e1ec10a ckpt 1799: v9.1 (code 110) gated by ship.sh (1722 tests green) and pushed (2e857c11, on
```

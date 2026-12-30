# CHECKPOINT 1826 — read me first, then TASKS.md

**Written:** 2026-12-30T21:48:54Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/aihub-portfolio-review-5akiao` · **builds on:** `74ee4645` (this checkpoint is the commit after it)

## Just done
gated v10.0 (code 119) and pushed it: checkinit, the full unit suite and the
versionCode check all passed here. NOT yet built - GitHub has not been asked.

## Do this next
TRIGGER THE BUILD: mcp__github__actions_run_trigger, method run_workflow, workflow
android.yml, ref main, inputs {"full_build": "true"}. When that run is green,
confirm the Release is published (get_release_by_tag is enough) and then run:
  bash tools/record-release.sh v10.0 "AI Hub audit 12-30: new Public view (sorting, charts, one list), settings regrouped, safer restore/merge/delete, fewer background requests, work moved off the screen's thread"
Do NOT try to send Tj the APK - he downloads it himself from the Release page
(CLAUDE.md, his rule of 2026-09-11), and this container cannot fetch a private
repo's release asset bytes anyway.

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  8aee9399 ckpt 1825: F18 F43 F45 built (VM, Insider.kt, build.gradle.kts; ChartTest, RetryBackoff
  57d9b94e ckpt 1824: F35 F37 F44 built (SettingsScreen, VM restoreEpoch/refreshStatus, Recommenda
  aceaba55 ckpt 1823: F28-F32 built (VM, Db, Dividends, DividendsScreen, ValueChartCard, OfflinePa
  f5f39197 ckpt 1822: F6 F7 F9 F10 F12-F17 F20-F24 F26 F33 F34 F38-F42 written (VM, net/*, SpeedUp
  fa3ecf8c ckpt 1821: F1 F2 F3 F4 F5 F8 F11 F19 F25 F27 F36 built and the full suite is green (Db.
  eae88b9d ckpt 1820: wrote the AI Hub work order to audits/2026-12-30 and TASKS.md
  ea1b1276 ckpt 1819: gated v9.8 (code 117) and pushed it: checkinit, the full unit suite and the 
  04b3cca9 ckpt 1818: v9.8 Settings fixes done, unit suite green locally, version bumped to 9.8/11
  625a37f5 ckpt 1817: v9.7 (code 116) released: https://github.com/tjshea90/Portfolio/releases/tag
  dcfb2884 ckpt 1816: gated v9.7 (code 116) by hand and pushed: checkinit ok, unit suite green on 
```

(5 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

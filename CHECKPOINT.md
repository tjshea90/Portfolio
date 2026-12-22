# CHECKPOINT 1819 — read me first, then TASKS.md

**Written:** 2026-12-22T10:20:00Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/speed-profile` · **builds on:** `04b3cca9` (this checkpoint is the commit after it)

## Just done
v9.9 (code 118), the speed profile (TASKS.md, first block): written, reviewed, tests.yml green on the branch (run 51028134128), main fast-forwarded, android.yml full build dispatched. Files: tools/SpeedProfile.java, gradle/speed-profile.gradle, SpeedUp.java, UpdatedReceiver.kt, MainActivity.kt, SettingsScreen.kt (App speed), manifest, SpeedUpTest.java, tools/robolectric-jars.sh, android.yml (profile check).

## Do this next
Check that Release v9.9 exists (android.yml on main). Green: `bash tools/record-release.sh v9.9 "v9.9: the whole app is compiled right after an install (speed profile), Settings shows App speed"`. Red: read the run, fix, dispatch again (never ship v9.9 twice).

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  04b3cca9 ckpt 1818: v9.8 Settings fixes done, unit suite green locally, version bumped to 9.8/11
  625a37f5 ckpt 1817: v9.7 (code 116) released: https://github.com/tjshea90/Portfolio/releases/tag
  dcfb2884 ckpt 1816: gated v9.7 (code 116) by hand and pushed: checkinit ok, unit suite green on 
  bc57f097 ckpt 1815: review fixes in: screens, lifecycle, accounting V1-V6, dividends matching, s
  34a51250 ckpt 1814: wrote Tj's thorough-review request into TASKS (R1-R7)
  23ebeb38 ckpt 1813: gated v9.6 (code 115) and pushed it: checkinit, the full unit suite and the 
  02251b7e ckpt 1812: v9.6: audit fixes A1-A11, B3 and the account-value graph (1D-All, Ally/Publi
  6d7b006c ckpt 1811: gated v9.5 (code 114) and pushed it: checkinit, the full unit suite and the 
  881ed8df ckpt 1810: P2 built: Public Activity + Tax lots; v9.5 code 114; P3 deliberately skipped
```

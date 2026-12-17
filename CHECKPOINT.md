# CHECKPOINT 1819 — read me first, then TASKS.md

**Written:** 2026-12-17T04:17:58Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/aihub-portfolio-review-f7lnws` · **builds on:** `04b3cca9` (this checkpoint is the commit after it)

## Just done
gated v9.8 (code 117) and pushed it: checkinit, the full unit suite and the
versionCode check all passed here. NOT yet built - GitHub has not been asked.

## Do this next
TRIGGER THE BUILD: mcp__github__actions_run_trigger, method run_workflow, workflow
android.yml, ref main, inputs {"full_build": "true"}. When that run is green,
confirm the Release is published (get_release_by_tag is enough) and then run:
  bash tools/record-release.sh v9.8 "v9.8: Copy JSON no longer reports false success, Downloads copy age shown in Settings, API key writes debounced, 'device' wording, cache stats moved lower in Settings"
Do NOT try to send Tj the APK - he downloads it himself from the Release page
(CLAUDE.md, his rule of 2026-09-11), and this container cannot fetch a private
repo's release asset bytes anyway.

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

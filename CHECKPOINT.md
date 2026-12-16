# CHECKPOINT 1813 — read me first, then TASKS.md

**Written:** 2026-12-16T04:54:35Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/aihub-access-check-fg82hm` · **builds on:** `02251b7e` (this checkpoint is the commit after it)

## Just done
gated v9.6 (code 115) and pushed it: checkinit, the full unit suite and the
versionCode check all passed here. NOT yet built - GitHub has not been asked.

## Do this next
TRIGGER THE BUILD: mcp__github__actions_run_trigger, method run_workflow, workflow
android.yml, ref main, inputs {"full_build": "true"}. When that run is green,
confirm the Release is published (get_release_by_tag is enough) and then run:
  bash tools/record-release.sh v9.6 "v9.6: Public fixes (duplicate-key crash, save-after-test, stale-secret fence, activity paging), reader renderer-crash guard, small UI fixes, and the account-value graph (1D-All, Ally/Public/Both)"
Do NOT try to send Tj the APK - he downloads it himself from the Release page
(CLAUDE.md, his rule of 2026-09-11), and this container cannot fetch a private
repo's release asset bytes anyway.

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md

## Last ten checkpoints
```
  02251b7e ckpt 1812: v9.6: audit fixes A1-A11, B3 and the account-value graph (1D-All, Ally/Publi
  6d7b006c ckpt 1811: gated v9.5 (code 114) and pushed it: checkinit, the full unit suite and the 
  881ed8df ckpt 1810: P2 built: Public Activity + Tax lots; v9.5 code 114; P3 deliberately skipped
  691714e4 ckpt 1809: gated v9.4 (code 113) and pushed it: checkinit, the full unit suite and the 
  2df4488a ckpt 1808: P1 built: PublicApi.snapshot, PublicParse, PublicScreen, Ally|Public|Both ch
  be359d89 ckpt 1807: gated v9.3 (code 112) and pushed it: checkinit, the full unit suite and the 
  9acb4a9e ckpt 1806: P0 built: PublicApi.test, SecretBox, Settings card; v9.3 code 112
  6f3c6359 ckpt 1805: wrote Public API request P0-P3 into TASKS
  86af801f ckpt 1804: gated v9.2 (code 111) and pushed it: checkinit, the full unit suite and the 
  6df20771 ckpt 1803: H1-H14 implemented, suite 1723/0, versionCode 111/9.2
```

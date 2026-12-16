# CHECKPOINT 1812 — read me first, then TASKS.md

**Written:** 2026-12-16T04:52:46Z · **tests:** all 2 fast checks green (gradle suite: see ship.sh)
**Branch:** `claude/aihub-access-check-fg82hm` · **builds on:** `f6a09b3c` (this checkpoint is the commit after it)

## Just done
v9.6: audit fixes A1-A11, B3 and the account-value graph (1D-All, Ally/Public/Both) built; suite 1746 green

## Do this next
bash ship.sh, trigger android.yml full_build on main, record-release.sh v9.6, merge to claude/etf-research-claude-integration-um85ft

*(resuming? CLAUDE.md's "FIRST ACTION OF EVERY SESSION" comes before "Starting a session" — do that one first, or autosave stays off all session.)*

## Uncommitted right now
     M CHECKPOINT.md
     M TASKS.md
     M app/build.gradle.kts

## Last ten checkpoints
```
  6d7b006c ckpt 1811: gated v9.5 (code 114) and pushed it: checkinit, the full unit suite and the 
  881ed8df ckpt 1810: P2 built: Public Activity + Tax lots; v9.5 code 114; P3 deliberately skipped
  691714e4 ckpt 1809: gated v9.4 (code 113) and pushed it: checkinit, the full unit suite and the 
  2df4488a ckpt 1808: P1 built: PublicApi.snapshot, PublicParse, PublicScreen, Ally|Public|Both ch
  be359d89 ckpt 1807: gated v9.3 (code 112) and pushed it: checkinit, the full unit suite and the 
  9acb4a9e ckpt 1806: P0 built: PublicApi.test, SecretBox, Settings card; v9.3 code 112
  6f3c6359 ckpt 1805: wrote Public API request P0-P3 into TASKS
  86af801f ckpt 1804: gated v9.2 (code 111) and pushed it: checkinit, the full unit suite and the 
  6df20771 ckpt 1803: H1-H14 implemented, suite 1723/0, versionCode 111/9.2
  60b5fbfa ckpt 1802: wrote H1-H15 into TASKS
```

(25 automatic checkpoint(s) since the last deliberate one — the
session was still mid-step. `git diff` against it shows what changed.)

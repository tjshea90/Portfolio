# HANDOFF — Portfolio (read this first)

The entry point for a Claude session or account with no context. Rule: `CLAUDE.md`, "Cut-off handoff rule".

This file does not repeat the live state, because a hand-written copy goes stale. The live state is
**`CHECKPOINT.md`**, rewritten by `bash tools/ckpt.sh "did" "next"` at every step: what was just done (with the files
touched), "Do this next", what is uncommitted, and the last ten checkpoints. Open work: the `[ ]` boxes of `TASKS.md`.

## Where things stand (2026-12-22)
- **Done:** v9.8 (code 117) released and recorded in `BUILDLOG.md` (commit `1859a3d`). v9.9 (code 118) = the speed profile (TASKS.md, first block; branch `claude/speed-profile`); released when its line is in `BUILDLOG.md`.
- **In progress / next:** see `CHECKPOINT.md` "Do this next" and the open boxes in `TASKS.md`.

## How to resume
1. The SessionStart hook runs `tools/resume.sh` (it pulls, then prints `CHECKPOINT.md`, `TASKS.md` and the rules).
   No briefing? `bash tools/install-hooks.sh` then `bash tools/resume.sh`, and say it did not fire.
2. Work on `main` (see `CLAUDE.md`); `tools/push.sh` fast-forwards `origin/main` on every push.
3. After every finished step: `bash tools/ckpt.sh "did (files touched)" "next"`. Release: `bash ship.sh "note"`, then GitHub builds the APK (`CLAUDE.md`, "Releasing").

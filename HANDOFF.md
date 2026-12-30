# HANDOFF — Portfolio (read this first)

**Before any audit, code change or build: read [`TABLET_SPEC.md`](TABLET_SPEC.md), the measured hardware and Android limits of the tablet.** **This tablet is the app's main device (Tj, 2026-12-30): design, optimize, measure and test for it first.** The Moto G 2026 on Android 16 is the second device and must keep working: where the two differ, branch on `SDK_INT` or the window size.

The entry point for a Claude session or account with no context. Rule: `CLAUDE.md`, "Cut-off handoff rule".

This file does not repeat the live state, because a hand-written copy goes stale. The live state is
**`CHECKPOINT.md`**, rewritten by `bash tools/ckpt.sh "did" "next"` at every step: what was just done (with the files
touched), "Do this next", what is uncommitted, and the last ten checkpoints. Open work: the `[ ]` boxes of `TASKS.md`.

## Where things stand (2026-12-30)
- **Done:** the AI Hub work order of 12-30 (F1-F45), built for v10.0 (code 119). The order is
  `audits/2026-12-30/WORK_ORDER.md`; what became of each item, with its commit, is `audits/2026-12-30/STATUS.md`.
- **Release state / next:** `CHECKPOINT.md` "Do this next", `BUILDLOG.md` and the open boxes in `TASKS.md`.
- **Release check of v10.0:** released from `main` at 7f1573ab, run 52846910188 green. Tested: the full suite (1860), a release
  compile, screen tests at the tablet's size and text size, a read-through of the view model's changes. The gate caught one
  regression before release (a fund with no Morningstar record would have been asked for again on every use), fixed. A test
  race that v9.9 has too (`RefreshLevelViewModelTest`) was made steady, with every assertion kept.
- **Not tested on a device:** everything in v10.0 was checked by the unit and Robolectric screen tests and by reading;
  no emulator or tablet run by hand, no measured speed gain, no before/after picture of the chart lines (F36).
- **Not tested against the real Public account:** the whole Public view (F6, F33, F34, F38-F42). Position types and the
  unit of Public's percentages have never been seen live; the app works its own percentages out, and a type it does not
  know is shown under its own name. A new kind of position that looks odd: `domain/PublicView.kt`, `net/PublicApi.kt`.

## How to resume
1. The SessionStart hook runs `tools/resume.sh` (it pulls, then prints `CHECKPOINT.md`, `TASKS.md` and the rules).
   No briefing? `bash tools/install-hooks.sh` then `bash tools/resume.sh`, and say it did not fire.
2. Work on `main` (see `CLAUDE.md`); `tools/push.sh` fast-forwards `origin/main` on every push.
3. After every finished step: `bash tools/ckpt.sh "did (files touched)" "next"`. Release: `bash ship.sh "note"`, then GitHub builds the APK (`CLAUDE.md`, "Releasing").

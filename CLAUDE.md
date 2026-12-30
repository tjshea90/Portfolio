# Portfolio — working agreement

## READ FIRST: the tablet these apps run on, `TABLET_SPEC.md`

**Before any audit, review, code change or build, open [`TABLET_SPEC.md`](TABLET_SPEC.md): all of it before an audit or a release, otherwise section 1 and every section your work touches.** Optimize for exactly this hardware and Android version, and judge findings against it. Put this in the brief of every worker and subagent.
**This tablet is the app's main device (Tj, 2026-12-30): design, optimize, measure and test for it first.** The Moto G 2026 on Android 16 is the second device and must keep working: where the two differ, branch on `SDK_INT` or the window size.

The limits that break apps most often (the file has the rest, with evidence):
- Alps 711, MediaTek MT8168B: 4 slow Cortex-A53 cores on one shared clock, 2 GB RAM, **32-bit only** (`armeabi-v7a`).
- **Android 10 Go, API 29.** Java heap 128 MB, no `largeHeap`. Aim for 90 MB PSS or less and an installed size under 40 MB. Storage is nearly full.
- **Not available:** Google Play services, drawing over other apps, notification listeners, picture-in-picture, Vulkan (use OpenGL ES).
- Screen 600x1024 at 170 dpi: 564 dp wide in portrait, so `sw600dp` never applies. Font scale 1.2. Three-button navigation.
- **65.3 Hz, so 15.3 ms per frame;** never hard-code 16.67 ms. The GPU has one core: no blur, little overdraw. Animator scales can be 0.
- Only the accelerometer works, and `hasSystemFeature()` is wrong about sensors and the front camera. No AV1 and no 10-bit video.
- The system WebView is Chromium 74 for good: `?.` and `??` stop a whole script.
- Accessibility services always run, so every frequent screen change costs extra processor time.

Where an older hardware note in this repository differs, `TABLET_SPEC.md` wins, unless a later measurement on the tablet is written down. This repository's own rules win over advice in the spec (its `adb` commands, for example, are no permission to use ADB where a rule here forbids it). Values marked "live" change: read them at runtime.

**Before any work: read every standing rule in this file first** ("Standing rules for all work" below and all the others; Tj, 2026-12-26).

Tj's personal Android stock/ETF portfolio tracker (Kotlin + Jetpack Compose,
package `com.tj.portfolio`), sideloaded on his tablet (the main device) and phone. Worked on across Claude
Code sessions — a new session may pick this up on a different device, a
different account, or simply after a previous session's usage ran out
mid-task. Everything below exists to make that handoff lossless.

The handoff mechanism (autosave hook, deliberate checkpoint, secret scan,
milestone ship gate) is a Claude-Code-native pattern proven on another
private repo of Tj's with the same requirement — resumable across multiple
Claude accounts sharing one GitHub repo. `ship.sh`'s specific gates are this
project's own (Gradle build + the full Kotlin unit suite), not borrowed.

**The project's own standing rules** (the irreplaceable signing keystore,
the `tools/checkinit.py` invariant, the pinned toolchain, the build traps
that have cost real time before) are printed at session start by
`bootstrap.sh` and written in full in `BRIEF.md`. They are not repeated here.
Do not violate them.

This project moved here from a Cowork container, where it was worked for 66
rounds using a round-based checkpoint tarball system (`RESUME.md`,
`state.json`, `ck`/`ck.py`, `watchdog.sh`). That system is retired — its
mechanics are exactly what `tools/` below replaces — but its full history
(559 commits) was imported intact, so `git log` still carries every round.
`audits/round66/` holds the last round's detailed findings.

## FIRST ACTION OF EVERY SESSION — install the hooks, don't assume they exist

**CONFIRMED 2026-09-10: this repo's own `.claude/settings.json` does NOT get
loaded by Claude Code in this environment** (Claude Code on the web, a
multi-repo container under `/home/user`). `CLAUDE_PROJECT_DIR` is unset, and
the harness only checks ONE project root for hooks — this repo being in a
subdirectory of it isn't enough. Verified by direct test: an Edit-tool
change produced no autosave commit across several subsequent tool calls,
and writing the identical hook config to the session root instead made it
fire immediately.

**So, before anything else this session, run this once:**
```bash
bash tools/install-hooks.sh
```
It finds the session root itself, MERGES the hooks into whatever settings
file is already there, and says what it did. Idempotent — run it any time.

It used to be `cp tools/session-root-hooks.json /home/user/.claude/settings.json`.
Do not go back to that: it is an unconditional overwrite of the one file the
user's own permissions, env and other projects' hooks live in, run by every
session, so the first time anything else is written there the next session
deletes it without a word. `install-hooks.sh` only ever replaces entries that
are ours.

**If you forget, two things now catch it for you** — `tools/ckpt.sh` and
`tools/resume.sh` both repair the hooks before they do anything else. So a
session that never reads this section still gets the safety net back the
moment it checkpoints. That is a backstop, not a reason to skip the step:
until something calls one of them, nothing is being saved.

Verification is NOT instant — confirmed 2026-09-10 that firing can lag a tool
call or two behind the edit rather than commit synchronously with it. So check
over a few tool calls, not just the next one:
```bash
# after 2-3 real edits, in a LATER tool call:
git log --oneline -3   # expect fresh "auto-checkpoint:" commit(s) in there
```
If several edits go by with NONE appearing, the hooks aren't firing at all —
fall back to running `bash tools/ckpt.sh "did" "next"` after every step BY
HAND for the rest of the session, and say so plainly; that becomes the only
safety net. Don't conclude "broken" from one immediate check turning up
nothing — that was a false alarm once already. If Claude Code changes how
it scopes hooks in this environment, this whole section becomes
unnecessary — but don't assume that without re-running the check above.

**Whether it is currently installed, without changing anything:**
```bash
bash tools/install-hooks.sh --check && echo installed || echo MISSING
```

## Starting a session

A `SessionStart` hook has already run `tools/resume.sh`, which pulled the
latest from GitHub and printed `CHECKPOINT.md`, `TASKS.md` and the rules
below into your context. **Do not re-plan, do not re-read finished work.**
Continue from **Do this next** in `CHECKPOINT.md`, or the first unticked
`[ ]` in `TASKS.md`.

**If you did not see that briefing, run `bash tools/resume.sh` before doing
anything else, and tell Tj it did not fire** — it means the hook is not
running, and the automatic saving below almost certainly is not either, so
this session is working without a safety net.

Read the two warnings it can raise:

- **"INTERRUPTED MID-CHANGE"** — the last session was killed by a usage cap
  part-way through a step. The tree is clean, but only because a hook
  committed a half-written change. `CHECKPOINT.md` describes the state
  *before* that, so it is stale. Run the `git diff` it names, finish that
  change, checkpoint it — then start anything new.
- **"UNCOMMITTED WORK IS PRESENT"** — the same thing, one step worse: not even
  the hook got to it. `git diff` is what was in flight.

## `main` is the canonical branch — always work there unless told otherwise

Claude Code can assign a session a differently-named local branch (this repo
has seen `claude/<session-id>`-style names). That's fine *within* a session,
but it must never become the only place real work lives: a session or
account that opens this repo without rediscovering that exact name lands on
whatever `main` has, and if `main` is stale, that looks exactly like data
loss even though nothing was actually deleted. This happened once already —
565 commits sat on a feature branch while `main` still showed the original
README.

So: `tools/push.sh` fast-forwards `origin/main` to match on every successful
push, automatically, regardless of which branch is checked out — that's the
actual fix, and it needs no action from you. `tools/resume.sh` reports
`origin/main`'s sync status on every session start as a sanity check on that
automation; if it ever says main is behind, that's a bug in push.sh to fix,
not something to work around by hand. If you're starting genuinely fresh
(not continuing a specific session) and have a choice, check out `main`.

## When Tj asks for something new

**Write the request into `TASKS.md` in his own words, as unticked `[ ]`
boxes, and checkpoint it before writing any code.** Until it is on disk the
job exists only in a chat window that no future session can ever see. If
usage runs out before the first checkpoint, the next session inherits the
work but not the knowledge of what was asked — and it cannot ask him, because
from his side he already explained it.

Tick a box only when it is written, tested (name the test, if one applies)
and committed. The next session will not re-verify a ticked box.

## Model

There is no model screener. Work every request under whichever model this
session is actually running — don't stop to ask Tj to switch.

## Testing on request — "light tests" and "full tests"

Tj triggers these two protocols by saying the phrase, at any point, in any
session — including a brand-new session with zero other context. Recognize
any wording close to "light test(s)"/"light testing" or "full test(s)"/
"full testing"/"comprehensive tests" and run the matching protocol below.
No further explanation from him is needed or expected.

### Light tests

Low Claude-effort. Run once whatever Tj most recently asked for is
otherwise complete.

1. Run the existing automated floor: `python3 tools/checkinit.py` and
   `bash tools/gradle.sh testDebugUnitTest` (the full Kotlin unit suite —
   it's fast; always run it, it is not optional).
2. Read the diff since this session's work started (against
   `CHECKPOINT.md`'s "builds on" commit, or the last ship) for obvious
   bugs and UI-logic mistakes — state handling, null/empty cases,
   off-by-one, a Compose recomposition or layout error. There is no
   emulator or device in this container, so "UI issues" means reading the
   changed Compose code carefully for logic errors, not a live visual
   check — say so if asked why nothing was screenshotted.
3. Grep for other callers/usages of anything this session changed (a
   function signature, a data-class field, a scoring input, a cache key)
   to confirm nothing else in the app now reads stale or mismatched data —
   this is the "did it corrupt some other part of the app" check.
4. Fix anything found.
5. If there were any major findings, after fixing them, repeat this same
   light pass once more (steps 1-3) to confirm the fix didn't break
   anything else. Don't loop beyond that second pass.
6. Checkpoint the result (`bash tools/ckpt.sh "did" "next"`), same as any
   other completed step.

### Full tests

No budget or time limit — best effort, release-quality bar. This is a
standalone deep audit of the whole app, not just the current diff.

1. Run `python3 tools/checkinit.py` and the full Gradle unit suite
   (`bash tools/gradle.sh testDebugUnitTest`) first, as the floor.
2. Audit the whole app for:
   - **Bugs / breakage** — anything broken or corrupted by recent changes,
     anywhere in the app, not only files touched this session.
   - **Code and UI quality** — simplification, consistency, intuitiveness.
   - **Network efficiency** — redundant fetches, anything that could be
     served from the existing `http_cache` layer instead of a fresh
     request, and violations of BRIEF.md's "Locked architecture
     decisions" source order (Yahoo primary → Finnhub → Stooq, batched
     quotes, etc).
   - **Caching and data retention** — nothing the user entered or the app
     already fetched should be silently lost; check the persistence paths
     (`SQLiteOpenHelper`, the ledger, the day-trading log) for gaps.
   - **Scoring/engine logic** — `ResearchScore`, `Recommend`, the
     day-trading system, cost-basis/accounting (FIFO default) — confirm
     they still work as designed and still match BRIEF.md's locked
     decisions.
   - **Battery / resource use** — background work actually stops on
     `ON_STOP` and resumes on `ON_START` (the `fgScope` pattern), no
     runaway polling, nothing left running (timers, repeated fetches)
     when the app isn't in use.
3. For a pass this size, prefer splitting the audit across parallel
   subagents by subsystem (recommendation/scoring, day-trading,
   network/caching, UI) — see `audits/round66/` and the checkpoint history
   ("4-way parallel audit") for the pattern already used successfully on
   this project — then reconcile and fix the findings yourself.
4. Fix everything found. This is an improvement pass, not just a report.
5. Once fixes are in, re-run the unit suite and re-check anything a fix
   touched.
6. Checkpoint as work completes. This is exactly the kind of session that
   should end with `bash ship.sh "note"` once Tj confirms he wants the
   result released, per "Releasing" below.

## Saving work — three levels (see "FIRST ACTION" above before trusting level 1)

**1. Automatic (hooks — when they fire).** `tools/autosave.sh` commits and
pushes after every file edit and every bash command, and again on Stop. It
has no gate and runs no tests: a broken half-edit that is committed is
recoverable, the same edit uncommitted dies with the session. This is what's
*supposed to* survive a usage cap landing mid-change, when it's running.

**2. Deliberate — `bash tools/ckpt.sh "what I just did" "what comes next"`.**
**Run this after every completed step, not at the end of the session** —
right now, this is doing the job level 1 was supposed to do, not just
supplementing it. It runs the FAST checks only (`tools/checkinit.py`
and anything under `tools/test_*` — which now includes
`tools/test_resume.sh`, 13 hermetic checks that prove the handoff system
itself still works, in about a second), rewrites `CHECKPOINT.md`, commits and
pushes. It also repairs the hooks if they are missing. Skipping it is how a handoff loses everything since the last run,
not just intent.

**3. Milestone — `bash ship.sh "note"`.** Cuts a release. It runs the full gate
HERE (`tools/checkinit.py`, the whole Gradle unit suite, and a versionCode
strictly higher than every code in `BUILDLOG.md`), then pushes the commit.
**GitHub builds and signs the APK**, not this container — see below. It does
NOT push a tag: that is 403 from a Claude container, so GitHub creates the tag
itself. A red suite must never reach a runner, which is why the suite runs
locally first even though the workflow runs it again.

`bash ship.sh --local "note"` is the fallback for when GitHub is unavailable:
it builds and signs here instead, and needs the keystore present.

## Cut-off handoff rule (Tj, 2026-12-20, permanent)

Any session can be cut off by a usage limit at any moment, and the next session may be a different Claude account that has nothing but this GitHub repo. So:
- **Before any work:** read `CLAUDE.md` and `HANDOFF.md`, then what they point to (`CHECKPOINT.md`, `TASKS.md`).
- **During work:** commit and push after every finished step, never only at the end: `bash tools/ckpt.sh "did" "next"`. It pushes the work branch and `tools/push.sh` fast-forwards `main`. Work that is not pushed does not exist for the next account.
- **Keep the handoff current at every push:** `HANDOFF.md` (the entry point) and `CHECKPOINT.md` (the card `ckpt.sh` rewrites) must together always say what is done, what is in progress, the exact next step, the files touched (name them in ckpt's "did" text) and how to resume (branch and commands). If something in `HANDOFF.md` is no longer true, fix it in the same push.

## Audit and improvement rule (Tj, 2026-12-21, permanent)

Added on top of the standing rules in this file; it changes and removes none of them. In Tj's words:

> If I ask claude to audit or look for improvements in apps, do not make up improvements if there are none or if they are likely to cause regressions. It is a legitimate response for claude to respond that it could not find updates or changes worth building into the app. Updates and changes must be legitimate and worth building, and unlikely to cause regressions or problems or slow down the app or waste battery.

## Standing rules for all work (Tj, 2026-12-26, permanent)

Added on top of every other rule in this file; it changes and removes none of them. Where another rule here is stricter (a limit on subagents or on releases, for example), that one stands.
**Every session, on any account, reads all the standing rules by itself before any work starts: this section, the cut-off handoff rule, the audit and improvement rule and the rest of this file.** Tj should never have to ask for it. Copy them into the brief of every worker, thread and subagent. Rules 1 to 3 are in Tj's words:

**1. Tools, skills and plugins**

> for any app changes or builds or updates, claude may use any tool, skill, or plugin which can help claude complete the task in any way, such as by improving build quality, speed, efficient claude usage, gui improvements, android coding knowledge and efficiency, or anything else that can improve claude's ability to complete the task and any part of the task. For this, claude may review all current plugins and skills, and also request or make a card for additional plugins and skills not already connected which I can approve. If claude can automatically use plugins and skills without my approval, do so.

**2. A saving system before any work, and frequent checkpoints**

> ALWAYS, for any medium or large task, frequently save progress and data and checkpoint. Claude may save progress, data, checkpoints, and handoffs to the github repo and/or the vps. Always assume that claude usage can run out at any time and interrupt claude in the middle of any task. A fresh claude account and session with zero context should be able to pick up and continue what claude was working on when it was interrupted by usage limits. Ensure that claude sets up and uses a frequent checkpoint, data and progress and note saving system BEFORE beginning any work. Ensure that claude is made aware that it can be stopped abruptly by usage limits at any time and it must frequently save notes, findings, data, and checkpoint all progress for future claude accounts and sessions to resume work without loss of progress or data. This includes, but is not limited to, all findings and reports and research and emulator logs and findings, notes, code changes, code changes in progress, checkpoints, what is done and what needs to be done, etc.

**3. No harm before any release**

> For all future prompts in which I ask for any changes, updates, builds, reviews which result in new builds, our anything else resulting in a new app build and release for any of my apps, before the update is released, ensure that any changes, updates, or new features in the app do not cause regression, slow down the app or any features unnecessarily, break or slow down any features in the app, cause the app to use more battery cpu or ram than necessary (look for battery leaks and races), or otherwise negatively affect the app in any way. Updates to my apps should be positive only and never negatively affect the app. It is claude's discretion whether to thoroughly test the full app comprehensively to satisfy this requirement (such as after any major or important updates which could affect multiple parts of the app), or a small-scale quick test (light testing or targeted testing after small app changes unlikely to cause problems). Make sure that claude automatically sees this standing rule and the other standing rules on every session immediately before any work is started on any project. Make sure claude abides these standing rules and the prior standing rules set before starting any code session or build or change to any of my projects, apps, or github repos. Claude should read all of the rules automatically without any input from me.

**4. Models and effort** (Tj, 2026-12-19, the model updated 2026-12-21): "claude code workers should be deployed at Opus 5.6 at Their maximum Effort level. Agents and subagents should be opus 5.6 max". This holds wherever a model or an effort can be chosen; a session that can't choose its own carries on with the one it has. The best code quality comes before time and usage.

**5. Big Java jobs** (Tj, 2026-12-20): for a large job in Java code (many files, or a big round of changes), install the Java language server (jdtls) at the start of the session, so that the jdtls-lsp plugin catches errors while editing. Small jobs skip it, because the GitHub Actions build still catches compile errors.

**6. Review findings** (Tj, 2026-12-12): "Do not assume correctness". Check every finding in the code before you fix it.

**A new repository** gets all of these rules in its `CLAUDE.md`, and a `HANDOFF.md`, with its first commit.

## Before your usage runs out

You will usually get no warning, which is why level 2 is per-step rather than
per-session. If you *do* notice you are running low, spend the remaining
budget on `tools/ckpt.sh` with an honest, specific "what comes next" — not on
one more edit.

## Large sessions

A `PreCompact` hook (`tools/toobig.sh`) fires when the conversation has grown
enough to auto-compact. Compaction rewrites earlier messages rather than
shrinking what a warm cache already covers, so the cheaper move is usually:
checkpoint, then start a fresh session — `tools/resume.sh` rebuilds
everything a session needs from GitHub in well under a hundred lines.

## Credentials — never commit one

`tools/secretscan.sh` blocks the autosave hook from committing anything
shaped like a live credential (API keys, GitHub tokens, private keys). If it
trips, remove the credential — do not bypass it. A key that reaches a commit
has to be rotated, not deleted: GitHub keeps commit objects reachable by SHA
even after history is rewritten. Keep real secrets in a local, gitignored
`.env` — see `.gitignore`.

## Releasing — GitHub builds every APK, Claude writes the code

Tj's rule, 2026-09-10: **GitHub makes all future APKs; Claude codes them.**

**Release check first, every time (Tj, 2026-12-26; rule 3 of "Standing rules for all work" in `CLAUDE.md`):** before step 1, compare with the last released version. Nothing that worked may be broken, slower or gone, and no more battery, CPU or RAM than needed (look for battery leaks and races). Write what was tested, and what was not, into the handoff.

```bash
# 1. bump versionCode AND versionName in app/build.gradle.kts
bash ship.sh "what changed this release"      # gates HERE, pushes the commit
# 2. watch https://github.com/tjshea90/Portfolio/actions until the run is GREEN
bash tools/record-release.sh v7.9 "what changed this release"
```

Then **Claude triggers the build through the GitHub API** — not git:
`mcp__github__actions_run_trigger`, `run_workflow`, `android.yml`, on `main`,
with `full_build: "true"`. The run builds, signs with the keystore held in
**GitHub Secrets**, verifies the certificate on the APK it just produced,
creates the `v*` tag server-side and publishes it under Releases.

**Tj's rule, 2026-09-11: Claude does NOT send the APK.** He downloads it
himself from the Release page — he already has GitHub access and does not
need it relayed through chat. Do not attempt to: this session's GitHub MCP
tools cover API/metadata calls but not downloading a private repo's release
ASSET BYTES, and a raw-`curl`/git-credential workaround for that gap was
tried once (2026-09-11) and correctly blocked by the harness as credential
exploration — treat that as settled, not a bug to keep poking at. Just
confirm the Release is published (`get_release_by_tag` is enough) and move
on.

**Tj's rule, 2026-09-19: ship every future update automatically, and always
post the link — don't wait to be asked.** Once a session finishes a
meaningful unit of work (a fix, a feature, an audit-and-fix pass — the same
granularity that used to wait for Tj to say "ship it"), run the full
release flow above on its own: bump versionCode/versionName, `ship.sh`,
trigger the build, confirm green, `record-release.sh`. Then post the
Release page link in chat (`https://github.com/tjshea90/Portfolio/releases/tag/vX.Y`,
or `get_release_by_tag`'s `html_url`) without being asked. This does NOT
reopen the 2026-09-11 rule above — "the link" is the Release page/asset
URL, never the raw APK bytes, and that technical block is unrelated and
still stands. Do not auto-ship a trivial or purely internal change (a
checkpoint-worthy fix mid-task, a doc/comment tweak, a TASKS.md update) —
use the same judgment that previously decided when Tj would have said
"ship it"; when genuinely unsure whether a change is release-worthy, ask
rather than either spamming small releases or silently skipping a real one.

**2026-09-19: the Release link can 404 for Tj — that's expected while the
repo is private, not a broken link.** `tjshea90/Portfolio` is a PRIVATE
repo (confirmed via `search_repositories`'s `visibility` field). GitHub
returns 404, not 403, to anyone viewing a private repo's Release page
without access — verified by fetching the exact same URL unauthenticated
and getting the same 404 a correctly-published release gets. If Tj reports
a 404 on a link Claude posted, the fix is not to regenerate the link (it's
already right — confirm with `get_release_by_tag` if unsure) but to check
whether the repo is still private: if so, he needs to be logged into the
`tjshea90` GitHub account in the browser he's opening it from. **Claude has
no tool that can change a GitHub repo's visibility** — no `update_repository`
call in the GitHub MCP toolset here, no `gh` CLI, no raw API access. That
switch is only in GitHub's own Settings → General → Danger Zone page, and
only Tj can flip it.

**Before Tj (or anyone) makes this repo public: the signing keystore is in
old git history.** `app/sideload.jks` was committed in two pre-2026-09-10
commits (`f00c950`, `5304cd6` — the Cowork-import era) and later dropped
from the working tree, but the blob is still fully fetchable from those
SHAs. BRIEF.md's "keystore is irreplaceable, never in git" model assumed
the repo stayed private; it does NOT account for the key already being in
history. Making the repo public exposes it immediately and permanently
(public GitHub repos get scraped for secrets within minutes) — and it
can't be rotated afterward without forcing Tj to uninstall the app and
lose his portfolio data (BRIEF.md). If a future session is asked to make
this repo public, or if this comes up again: surface this risk before
acting, the same way this session did (`git log --all --diff-filter=A
--name-only -- '*.jks'` finds it in seconds) — do not just proceed because
a CLAUDE.md line here says "ship automatically," since that policy is
about releases, not repository visibility. Tj was told this on 2026-09-19
and chose to accept the risk for going public; that decision is recorded
in TASKS.md, but a session should still mention it again rather than treat
consent given once, for a different request, as blanket permission. The
keystore blob can be purged from history with a `git filter-repo`-style
rewrite (force-push required) if asked; nobody has done this yet.

**Why Claude triggers it instead of pushing a tag.** `git push origin v7.9`
returns `RPC failed; HTTP 403` from a Claude container: the session's egress
policy allows `refs/heads/*` and refuses `refs/tags/*`. Measured, not guessed,
and the proxy's own docs say not to retry or route around a 403. A tag push
still works for Tj from his own machine and triggers the same workflow.

**Why the two steps.** `BUILDLOG.md` is load-bearing: both `ship.sh` and the
workflow gate the next versionCode against it, so a line in it is a claim that
a release EXISTS. `ship.sh` finishes before the build does, so recording it
there would make the file lie whenever a run failed. `tools/record-release.sh`
writes the line only once the run is green. **Never write that line by hand,
and never before the run is green.** If a session is interrupted between the
build and the recording, `tools/resume.sh` says so on the next start and prints
the command — that gap is detected, not remembered.

**The APK is no longer committed.** `releases/` held ~8 MB per version that
every future session cloned before reading a line of code; GitHub Releases hold
the binaries now. `BUILDLOG.md` is the record.

**The keystore is no longer needed to release.** GitHub signs, so a fresh
container on any Claude account can cut a full signed release without
`app/sideload.jks` ever being present. It is still required for
`ship.sh --local`, for `:app:assembleRelease` here, and it is still the one
thing that must never be regenerated (BRIEF.md).

**Building locally at all** (tests, a debug APK, `--local`): use
`bash tools/gradle.sh <task>` and never `./gradlew` directly — it installs the
Android SDK if this container has none (~5 min, once) and verifies the
keystore. Read BRIEF.md's build traps before fighting a build failure; several
that look like code problems are not.

## Project rules

See `BRIEF.md` for the full list: the irreplaceable signing keystore, the
`tools/checkinit.py` invariant, the pinned toolchain versions, the build
traps, and the locked architecture decisions (market-data source order,
caching policy, accounting method, and why). `bootstrap.sh` prints the
short version at every session start.

## Standing setup rules — every session, every Claude account (Tj, 2026-10-10, permanent)

**Standing instruction from Tj (2026-10-10, verbatim):** "Review all available plugins, skills, and connectors at your disposal. Use any plugins, skills, and connectors freely if they can improve app building, app UI and theming, efficiency and accuracy of code, efficiency of Claude usage, or anything else to improve Claude code for building android apps. Ignore skills, plugins, and connectors if they contradict one another; choose the best one. Most of my apps are for Android 16. I frequently use a lot of usage and it runs out and interrupts Claude output. All projects should have ladder systems that auto save all data frequently to GitHub, and a new Claude code session can cold resume the project with no data or progress being lost. Make a checkpoint system and ensure all Claude progress on my projects are saved frequently in case of interruptions. Assume Claude can be interrupted at any time, and plan for a resumption protocol. There should be a smooth handoff to the next Claude session so it can immediately see what to resume, how to resume, what work needs to be done, what work was already finished, etc. I prefer longer sessions and more usage if it makes a better product and fixes bugs, but efficiency and saving Claude usage where possible."

This rule is identical in all five of Tj's repos (novig, scorebox, fantasy-football, Portfolio, Mirage). At the start of every session, before the work:

1. **Take stock of the toolbox (once per session, cheap).** Look at what this session has: the skills list in the system prompt (`ListSkills` / `SearchSkills`), plugins (`ListPlugins`), connectors and MCP servers (`ListConnectors`), the repo's own `.claude/skills/`. Use the ones that improve app building, UI and theming, code accuracy, or Claude-usage efficiency (Compose skills, `code-review`, `simplify`, `security-review`, `claude-api`, the GitHub MCP tools, the artifact/dataviz skills for reports, and so on) freely, without asking. If two of them contradict each other, or contradict this repo's own rules, pick the better one for the job and ignore the other; where a skill and this repo's CLAUDE.md/BRIEF.md disagree, this repo wins. Don't install anything that costs money, sends data out of the repo, or changes Tj's accounts without his word.
2. **Target: Android 16 (API 36).** Most of Tj's apps target it: use current Material 3 / edge-to-edge / predictive-back / themed-icon conventions and the platform's Android 16 behavior changes, unless the repo's BRIEF.md pins something else.
3. **Assume you can be cut off at any moment** (usage cap, dropped connection, container reclaimed). Never hold work, findings, or intent only in the conversation or in `/tmp`. The ladder, lowest rung first: (a) the raw request captured to disk; (b) the autosave hook commits and pushes after tool calls; (c) `bash tools/ckpt.sh "did" "next"` after every completed step, with an honest, specific "what comes next"; (d) the milestone ship gate where the repo has one. The repo's section below this one ("Saving work" or equivalent) names the exact scripts.
4. **Make the handoff cold-resumable.** A new session on any account must be able to read, with nothing else, what is DONE, what is IN PROGRESS, what comes NEXT and HOW to resume: that is `CHECKPOINT.md` + `TASKS.md` (+ `tools/resume.sh`'s briefing at session start). If you did not see the briefing, run `bash tools/resume.sh` and tell Tj the hook didn't fire. If `tools/install-hooks.sh` exists, run it first.
5. **Longer sessions are fine; waste is not.** Spend usage where it makes a better product or fixes a bug. Save it where it doesn't: hand mechanical or long-running work (builds, test runs, waiting on CI) to GitHub Actions rather than polling, run only the tests that matter on the way and the full suite at milestones, don't re-read finished work or re-derive established facts, and use prompt caching when calling the Claude API from app code.
6. **If this rule and the repo's older text disagree, tell Tj in one line and follow the stricter safety (save more, not less).** To change this rule, edit it in all five repos so they stay identical.

<!-- handoff:learnings:begin -->
## Session Learnings (auto-updated by handoff)

### Implicit Rules
- Build only via bash tools/gradle.sh; run tools/install-hooks.sh first; tools/ckpt.sh after each step
- Release: bump versionCode/Name, ckpt, trigger android.yml full_build on main, record-release.sh after green, post Release page link; never send APK
- Settings-key prefixes for derived caches go in IncomeHub.PREFIXES (excluded from backups)
- tools/checkinit.py: properties must be declared above VM init

### Key Decisions
- Decision: GitHub Actions builds/signs (android.yml full_build on main) — Reason: CLAUDE.md rule; keystore in GitHub Secrets; record-release.sh only after green
- Decision: Nasdaq earnings-surprise as report-date source fallback — Reason: Yahoo chart events=earn unverified, earningsHistory has quarter-end not report date
- Decision: US index charts reuse PriceChart+FullScreenChart with local window state — Reason: user asked to adopt existing chart code
- Decision: foreground service + defer fgScope cancel while offline pass runs — Reason: ON_STOP cancel caused 'Refresh interrupted'; frozen process loses network
- Decision: new Robolectric tests use sdk 36 — Reason: only android-all 36 cached in sandbox

<!-- handoff:learnings:end -->

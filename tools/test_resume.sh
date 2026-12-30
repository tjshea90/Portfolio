#!/usr/bin/env bash
# test_resume.sh — prove the resume system still works, on every checkpoint.
#
# WHY THIS EXISTS
# ---------------
# Everything under tools/ exists to survive an interruption, and every failure
# it guards against is SILENT: a briefing that does not parse, a hook that was
# never installed, a "0 commits unpushed" that was really "I could not tell".
# Nothing about the repo looks wrong when one of these breaks — you find out
# when a session is lost, which is exactly too late.
#
# tools/ckpt.sh auto-discovers tools/test_*.sh, so this runs on every single
# checkpoint. That means it must be FAST (well under a second), hermetic (it
# must never touch the real settings file, the real repo state, or the
# network) and quiet unless something fails.
#
#   bash tools/test_resume.sh        # 0 = the handoff is intact
set -uo pipefail
D="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"; cd "$D" || exit 1

# ckpt.sh runs every tools/test_*.sh, and one of these cases runs ckpt.sh
# inside a fixture — without this guard that recurses forever.
[ -n "${RESUME_SELFTEST:-}" ] && exit 0
export RESUME_SELFTEST=1

FAILED=0
ok()   { printf '  ok    %s\n' "$1"; }
bad()  { printf '  FAIL  %s\n' "$1"; FAILED=$((FAILED+1)); }
check(){ if [ "$1" = "0" ]; then ok "$2"; else bad "$2${3:+ — $3}"; fi; }

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@t GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@t

# ---- 1. everything parses ----------------------------------------------------
# A syntax error in a hook script is invisible: hooks swallow stderr, so the
# safety net just quietly stops existing.
RC=0
for f in tools/*.sh tools/hooks/*.sh ship.sh bootstrap.sh; do
  [ -f "$f" ] || continue
  bash -n "$f" 2>/dev/null || { echo "      bad syntax: $f"; RC=1; }
done
python3 -c "import ast,sys; [ast.parse(open(f).read()) for f in sys.argv[1:]]" \
  tools/*.py tools/hooks/*.py 2>/dev/null || RC=1
python3 -c "import json; json.load(open('tools/session-root-hooks.json'))" 2>/dev/null || RC=1
check "$RC" "every script and the hook template parse"

# ---- 2. fixtures --------------------------------------------------------------
# Two throwaway repos that look like this one. Everything below runs against
# these, never against the real checkout and never against the network: a repo
# with no remote makes `git fetch` fail instantly, whereas the real one would
# sit on a 25s timeout per call whenever GitHub is unreachable — and this test
# runs on EVERY checkpoint, so that would turn a fast checkpoint into a
# minute-and-a-half one at exactly the wrong moment.
FAKE="$TMP/root"; mkdir -p "$FAKE"
for r in repoA repoB; do
  mkdir -p "$FAKE/$r"
  cp -r tools "$FAKE/$r/tools"
  rm -f "$FAKE/$r"/tools/test_*.sh
  cp CHECKPOINT.md TASKS.md bootstrap.sh "$FAKE/$r/" 2>/dev/null || true
  ( cd "$FAKE/$r" && git init -q . && git add -A >/dev/null 2>&1 && git commit -qm init >/dev/null 2>&1 )
done
RA="$FAKE/repoA"

# ---- 3. the briefing is exactly one JSON object ------------------------------
# Hook stdout is parsed as ONE JSON document. This is the check that would have
# caught the multi-repo bug: N repos used to print N objects, which is not JSON,
# and the whole session briefing was dropped in silence.
( cd "$RA" && bash tools/resume.sh ) >"$TMP/brief.json" 2>/dev/null
python3 - "$TMP/brief.json" <<'PY' >/dev/null 2>&1
import json,sys
d=json.load(open(sys.argv[1]))
assert d["hookSpecificOutput"]["hookEventName"]=="SessionStart"
assert d["hookSpecificOutput"]["additionalContext"].strip()
PY
check $? "resume.sh emits one parseable SessionStart object"

( cd "$RA" && bash tools/resume.sh --text ) >"$TMP/brief.txt" 2>/dev/null
if head -c 1 "$TMP/brief.txt" | grep -q '{'; then
  bad "resume.sh --text still wrapped the briefing in JSON"
else
  [ -s "$TMP/brief.txt" ] && ok "resume.sh --text emits plain text" || bad "resume.sh --text emitted nothing"
fi

CLAUDE_REPO_ROOT="$FAKE" CLAUDE_HOOK_SETTINGS="$TMP/settings.json" \
  bash "$RA/tools/hooks/brief.sh" >"$TMP/multi.json" 2>/dev/null
python3 - "$TMP/multi.json" <<'PY' >/dev/null 2>&1
import json,sys
d=json.load(open(sys.argv[1]))          # fails outright if two objects were emitted
c=d["hookSpecificOutput"]["additionalContext"]
assert "repoA" in c and "repoB" in c, "both repos must appear in the briefing"
PY
check $? "two repos still emit ONE parseable object, both briefed"

# ---- 4. the hook installer merges, never clobbers -----------------------------
# The FIRST ACTION used to be a plain `cp` over the user's own settings file.
SET="$TMP/settings.json"
cat > "$SET" <<'JSON'
{"permissions": {"allow": ["Bash(ls:*)"]},
 "env": {"KEEP": "me"},
 "hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "echo someone-elses-hook"}]}]}}
JSON
CLAUDE_HOOK_SETTINGS="$SET" CLAUDE_REPO_ROOT="$FAKE" bash tools/install-hooks.sh --quiet >/dev/null 2>&1
python3 - "$SET" <<'PY' >/dev/null 2>&1
import json,sys
d=json.load(open(sys.argv[1]))
assert d["permissions"]["allow"] == ["Bash(ls:*)"], "permissions were destroyed"
assert d["env"]["KEEP"] == "me", "env was destroyed"
cmds = [h["command"] for e in d["hooks"]["SessionStart"] for h in e["hooks"]]
assert any("someone-elses-hook" in c for c in cmds), "another project's hook was destroyed"
assert any("portfolio-checkpoint-hooks" in c for c in cmds), "our hook was not installed"
assert all("__REPO_ROOT__" not in c for c in cmds), "placeholder was left unsubstituted"
PY
check $? "install-hooks merges: permissions, env and foreign hooks all survive"

# A legacy entry — installed by the original `cp`, so it carries no marker —
# must be REPLACED, not kept alongside the new one. Keeping both put the
# double-JSON bug straight back into the live config once already.
cat > "$SET" <<'JSON'
{"hooks": {"SessionStart": [{"hooks": [{"type": "command", "command": "for d in /home/user/*/; do (cd \"$d\" && bash tools/resume.sh); done"}]}]}}
JSON
CLAUDE_HOOK_SETTINGS="$SET" CLAUDE_REPO_ROOT="$FAKE" bash tools/install-hooks.sh --quiet >/dev/null 2>&1
python3 - "$SET" <<'LEGACY' >/dev/null 2>&1
import json,sys
d=json.load(open(sys.argv[1]))
cmds=[h["command"] for x in d["hooks"]["SessionStart"] for h in x["hooks"]]
assert len(cmds)==1, "legacy entry kept alongside the new one: %r" % cmds
assert "portfolio-checkpoint-hooks" in cmds[0]
LEGACY
check $? "an untagged legacy hook entry is replaced, not duplicated"

BEFORE="$(cat "$SET")"
CLAUDE_HOOK_SETTINGS="$SET" CLAUDE_REPO_ROOT="$FAKE" bash tools/install-hooks.sh --quiet >/dev/null 2>&1
[ "$BEFORE" = "$(cat "$SET")" ] && ok "install-hooks is idempotent" || bad "install-hooks rewrote an already-current file"
CLAUDE_HOOK_SETTINGS="$SET" CLAUDE_REPO_ROOT="$FAKE" bash tools/install-hooks.sh --check >/dev/null 2>&1
check $? "install-hooks --check reports 'current' once installed"

# ---- 5. checkpoint numbers only ever go up -----------------------------------
# The shallow-clone regression: a fresh container has fewer commits than the
# history it was cloned from, so a commit-count number walks BACKWARDS.
FX="$RA"
echo '# CHECKPOINT 9000 — read me first, then TASKS.md' > "$FX/CHECKPOINT.md"
( cd "$FX" && CLAUDE_HOOK_SETTINGS="$TMP/fx-settings.json" CLAUDE_REPO_ROOT="$FAKE" \
    bash tools/ckpt.sh "self-test" "self-test" >/dev/null 2>&1 )
GOT="$(sed -n '1s/^# CHECKPOINT \([0-9][0-9]*\).*/\1/p' "$FX/CHECKPOINT.md" 2>/dev/null || echo 0)"
if [ "${GOT:-0}" -gt 9000 ]; then
  ok "checkpoint numbers are monotonic in a shallow clone (9000 -> $GOT)"
else
  bad "checkpoint number went backwards" "9000 -> ${GOT:-none}"
fi
# THE "SESSION FORGOT THE FIRST ACTION" PATH.
# ckpt.sh must put the hooks back by itself, or a session that never read
# CLAUDE.md's install step runs to its usage cap with nothing auto-saved.
# The fixture ckpt.sh above pointed at $TMP/fx-settings.json, which did not
# exist before it ran.
if [ -f "$TMP/fx-settings.json" ] && grep -q 'portfolio-checkpoint-hooks' "$TMP/fx-settings.json" 2>/dev/null; then
  ok "ckpt.sh reinstalls missing hooks by itself"
else
  bad "ckpt.sh did NOT repair missing hooks — a session that skips the install step stays unprotected"
fi

grep -q '^\*\*Branch:\*\*' "$FX/CHECKPOINT.md" && ok "CHECKPOINT.md records its branch" \
  || bad "CHECKPOINT.md does not say which branch the work is on"

# A cold session must be TOLD about the keystore, not discover it minutes into
# a failed Gradle run. The fixtures have no app/ dir, so this is the missing case.
# NOTE the shape: capture, then match. Piping into `grep -q` under `set -o
# pipefail` reports FAILURE even on a match — grep -q exits at the first hit,
# the producer takes SIGPIPE, and pipefail surfaces that. It cost a false red
# here already.
KSOUT="$( cd "$RA" && bash bootstrap.sh 2>/dev/null )"
case "$KSOUT" in
  *"signing keystore"*) ok "bootstrap reports the signing keystore state at session start" ;;
  *) bad "bootstrap says nothing about the keystore" ;;
esac

# ---- the build environment provisions itself -------------------------------
# The point of these: a session must never be told "go run a second command"
# before it can build, and must never be allowed to ship with the wrong key.
# In the fixture, like everything else here: nothing below may touch the real checkout.
case "$( cd "$RA" && bash tools/ensure-build-env.sh --check 2>&1 )" in
  *"android sdk"*|*"build environment ready"*) ok "ensure-build-env --check reports SDK state without installing" ;;
  *) bad "ensure-build-env --check said something unexpected" ;;
esac

# A release path must REFUSE a wrong keystore rather than build with it. Run it
# against a fixture holding a freshly generated (therefore wrong) key.
KSFX="$TMP/kstest"; mkdir -p "$KSFX/app" "$KSFX/tools"
cp tools/checkkeystore.sh "$KSFX/tools/"
if command -v keytool >/dev/null 2>&1; then
  keytool -genkeypair -alias portfolio -keystore "$KSFX/app/sideload.jks" \
    -storepass portfolio -keypass portfolio -keyalg RSA -keysize 2048 -validity 30 \
    -dname "CN=Portfolio, OU=Personal, O=TJ, L=NA, ST=NA, C=US" >/dev/null 2>&1
  ( cd "$KSFX" && bash tools/checkkeystore.sh >/dev/null 2>&1 )
  [ "$?" = "2" ] && ok "checkkeystore rejects a regenerated key with an identical DN" \
                 || bad "checkkeystore ACCEPTED a wrong keystore — a ship would erase the phone"
  rm -f "$KSFX/app/sideload.jks"
  ( cd "$KSFX" && bash tools/checkkeystore.sh >/dev/null 2>&1 )
  [ "$?" = "1" ] && ok "checkkeystore reports a missing keystore distinctly from a wrong one" \
                 || bad "checkkeystore does not distinguish missing from wrong"
else
  ok "checkkeystore cases skipped (no keytool here)"
fi

# gradle.sh must pick the release-strict mode from the task name, not guess.
grep -q 'assembleRelease' tools/gradle.sh && grep -q '\-\-release' tools/gradle.sh \
  && ok "gradle.sh escalates to release-strict mode for assembleRelease" \
  || bad "gradle.sh does not treat a release task as release-strict"

# Nothing may tell a session to run the SDK setup by hand any more.
if grep -n 'Run: bash tools/setup-android-sdk.sh' ship.sh >/dev/null 2>&1; then
  bad "ship.sh still hard-fails telling a human to install the SDK by hand"
else
  ok "no build path asks a human to install the SDK by hand"
fi

# ship.sh must leave its next step ON DISK - an interruption between the push and the
# API trigger would otherwise lose the only instruction that says what to do next.
case "$(grep -v '^[[:space:]]*#' ship.sh)" in
  *"tools/ckpt.sh"*"actions_run_trigger"*) ok "ship.sh writes the trigger step into CHECKPOINT.md" ;;
  *) bad "ship.sh only prints its next step — an interruption there loses it" ;;
esac

# ---- the release seam: a build GitHub made but nobody recorded --------------------
# BUILDLOG.md gates the NEXT release's versionCode. A session cut off between GitHub
# publishing and tools/record-release.sh leaves it missing an entry, and then the next
# version can reuse a code that is already on the phone. Nothing else reports that state.
RS="$TMP/relseam"; mkdir -p "$RS/app" "$RS/tools"
cp -r tools/. "$RS/tools/"; rm -f "$RS"/tools/test_*.sh
cp bootstrap.sh CHECKPOINT.md TASKS.md "$RS/" 2>/dev/null
printf 'android {\n  versionCode = 65\n  versionName = "7.8"\n}\n' > "$RS/app/build.gradle.kts"
printf '# BUILDLOG\n\n| v7.7 | code 64 | x | y\n' > "$RS/BUILDLOG.md"
( cd "$RS" && git init -q . && git add -A >/dev/null 2>&1 && git commit -qm init >/dev/null 2>&1   && git tag v7.8 >/dev/null 2>&1 )
case "$( cd "$RS" && bash tools/resume.sh --text 2>/dev/null )" in
  *"WAS RELEASED BUT NEVER RECORDED"*) ok "resume.sh catches a release GitHub made but nobody recorded" ;;
  *) bad "an unrecorded release is invisible — the next version could reuse a shipped code" ;;
esac
# ...and stays quiet once it IS recorded.
printf '| v7.8 | code 65 | x | y\n' >> "$RS/BUILDLOG.md"
case "$( cd "$RS" && bash tools/resume.sh --text 2>/dev/null )" in
  *"WAS RELEASED BUT NEVER RECORDED"*) bad "resume.sh warns about a release that IS recorded" ;;
  *) ok "the unrecorded-release warning clears once it is recorded" ;;
esac
# The check reads tags, so the fetch has to bring tags in at all.
case "$(cat tools/resume.sh)" in
  *"fetch -q --tags"*) ok "resume.sh fetches tags, which is how releases are visible" ;;
  *) bad "resume.sh fetches branches only — GitHub-made release tags would never arrive" ;;
esac

# ---- GitHub storage is not spent twice on the same APK ---------------------------
case "$(grep -v '^[[:space:]]*#' .github/workflows/android.yml)" in
  *"if: failure()"*) ok "the APK artifact is kept only when a run fails" ;;
  *) bad "every build uploads a duplicate of the Release asset" ;;
esac

# ---- GitHub builds the APKs now, and BUILDLOG must not be able to lie ---------
# Tj's rule, 2026-09-10: GitHub makes all future APKs, Claude codes them. These guard the
# mechanism rather than the intention.
# ship.sh must NOT try to push a tag: this container's egress policy answers 403 to
# refs/tags/*, so that route always fails here. GitHub creates the tag instead.
case "$(cat ship.sh)" in
  *'push -q origin "refs/tags/'*|*'push origin refs/tags/'*)
    bad "ship.sh pushes a tag — that is 403 from a Claude container" ;;
  *) ok "ship.sh does not attempt a tag push (403 from this container)" ;;
esac
case "$(cat .github/workflows/android.yml)" in
  *"--target"*) ok "the workflow creates the release tag itself" ;;
  *) bad "the workflow needs a pre-existing tag, which Claude cannot push" ;;
esac
case "$(cat .github/workflows/android.yml)" in
  *"if: steps.mode.outputs.full == 'true'"*) ok "publishing is gated on a full build" ;;
  *) bad "the publish step's condition changed unexpectedly" ;;
esac

# assembleRelease may still appear, but ONLY behind the --local fallback.
if grep -q 'assembleRelease' ship.sh && ! grep -q 'LOCAL' ship.sh; then
  bad "ship.sh builds the APK locally with no --local guard"
else
  ok "a local build in ship.sh is gated behind --local"
fi

# BUILDLOG is the only versionCode record once APKs stop being committed; reading
# releases/*.apk would report 0 on a repo that no longer has any.
case "$(cat ship.sh)" in
  *'releases/Portfolio-v*.apk'*) bad "ship.sh still derives versionCode from committed APKs" ;;
  *) ok "ship.sh gates versionCode against BUILDLOG.md, not committed APKs" ;;
esac

[ -x tools/record-release.sh ] && ok "tools/record-release.sh exists and is executable" \
  || bad "tools/record-release.sh is missing — a green run could never be recorded"

# It must refuse to record without being told what was released.
( cd "$RA" && bash tools/record-release.sh >/dev/null 2>&1 ) \
  && bad "record-release.sh accepted empty arguments" \
  || ok "record-release.sh refuses to record an unnamed release"

case "$(cat .github/workflows/android.yml 2>/dev/null)" in
  *"gh release create"*) ok "the workflow publishes the APK as a GitHub Release" ;;
  *) bad "the workflow builds an APK but never publishes it anywhere Tj can reach" ;;
esac

# ---- CI must never be wired to fire on every autosave ------------------------
# autosave mirrors every commit to main; a push trigger would start a run every
# few seconds. This is the one mistake that would make CI actively harmful.
WF=".github/workflows/android.yml"
if [ -f "$WF" ]; then
  python3 - "$WF" <<'PY' >/dev/null 2>&1
import sys
try: import yaml
except ImportError: sys.exit(3)
w = yaml.safe_load(open(sys.argv[1]))
on = w.get(True, w.get("on"))          # bare `on:` parses as the boolean True
push = (on or {}).get("push") or {}
assert "branches" not in push, "workflow has a branch push trigger"
assert "push" not in (on or {}) or "tags" in push, "a push trigger without tags runs on every branch"
assert "tags" in push or "workflow_dispatch" in (on or {}), "no tag/dispatch trigger"
PY
  case $? in
    0) ok "CI workflow triggers on tags/dispatch only, never on every push" ;;
    3) printf '  skipped  %s\n' "CI trigger check (no PyYAML here)" ;;
    *) bad "CI workflow would run on branch pushes — autosave would fire it constantly" ;;
  esac
  case "$(cat "$WF")" in
    *"tools/checkkeystore.sh"*) ok "CI verifies the keystore with the repo's own check" ;;
    *) bad "CI does not verify the signing keystore" ;;
  esac
  case "$(cat "$WF")" in
    *"tools/verify-apk.sh"*) ok "CI verifies the built APK's certificate" ;;
    *) bad "CI publishes an APK without checking what signed it" ;;
  esac
  # COMMENTS STRIPPED FIRST. This matched the workflow's own PROSE once: a comment
  # explaining that `git push origin v7.8` returns 403 from a Claude container tripped a
  # check meant to catch the workflow actually RUNNING a push. A test that reads
  # documentation as behaviour will keep crying wolf as the file gets better commented.
  WF_CODE="$(grep -v '^[[:space:]]*#' "$WF")"
  case "$WF_CODE" in
    *"git push"*|*"git commit"*) bad "CI commits or pushes — it would retrigger autosave and race live sessions" ;;
    *) ok "CI runs no git commit or push" ;;
  esac
fi

# verify-apk.sh and checkkeystore.sh must agree on the fingerprint, always.
EXP="$(bash tools/checkkeystore.sh --expected 2>/dev/null | tr -d ': ' | tr 'A-Z' 'a-z')"
case "$EXP" in
  2e8c38472d1657b7*) ok "the expected certificate is published from one place" ;;
  *) bad "checkkeystore --expected did not return the shipped certificate" ;;
esac

# ---- 6. the secret scan still has teeth --------------------------------------
S="$TMP/secret"; mkdir -p "$S"; cp -r tools "$S/tools"
( cd "$S" && git init -q . && git add -A >/dev/null 2>&1 && git commit -qm init >/dev/null 2>&1 )
printf 'token = "ghp_%s"\n' "0123456789abcdef0123456789abcdef01" > "$S/leak.txt"
( cd "$S" && git add -A >/dev/null 2>&1 )
( cd "$S" && bash tools/secretscan.sh >/dev/null 2>&1 ) && bad "secretscan missed a GitHub token" || ok "secretscan still catches a live-shaped token"
rm -f "$S/leak.txt"
printf 'EXAMPLE_KEY = "ghp_%s"  # PLACEHOLDER\n' "0123456789abcdef0123456789abcdef01" > "$S/fixture.txt"
( cd "$S" && git add -A >/dev/null 2>&1 )
( cd "$S" && bash tools/secretscan.sh >/dev/null 2>&1 ) && ok "secretscan ignores an obvious placeholder" \
  || bad "secretscan false-positives on a placeholder — this wedges ALL auto-saving"

rm -f "$S/fixture.txt"; ( cd "$S" && git add -A >/dev/null 2>&1 && git commit -qm clean >/dev/null 2>&1 )
printf 'token = "ghp_%s"\n' "0123456789abcdef0123456789abcdef01" > "$S/new file.txt"
( cd "$S" && bash tools/secretscan.sh >/dev/null 2>&1 ) && bad "secretscan missed a token in a new file" || ok "secretscan also reads files that were never added"
rm -f "$S/new file.txt"

# ---- a refused commit is not reported as saved ---------------------------------
printf '#!/bin/sh\nexit 1\n' > "$S/.git/hooks/pre-commit"; chmod +x "$S/.git/hooks/pre-commit"
echo x > "$S/change.txt"
OUT="$( cd "$S" && bash tools/autosave.sh --text 2>/dev/null )"
case "$OUT" in *"COMMIT FAILED"*) ok "autosave says so when the commit fails" ;; *) bad "autosave is silent about a failed commit" ;; esac
OUT="$( cd "$S" && CLAUDE_HOOK_SETTINGS="$TMP/fx-settings.json" CLAUDE_REPO_ROOT="$FAKE" bash tools/ckpt.sh a b 2>/dev/null )" \
  && bad "ckpt.sh reported success over a failed commit" || ok "ckpt.sh fails when the commit fails"
OUT="$( cd "$S" && bash tools/toobig.sh --text 2>/dev/null )"
case "$OUT" in *"Nothing is lost"*) bad "toobig.sh says nothing is lost over a failed commit" ;; *) ok "toobig.sh does not promise what is not saved" ;; esac
rm -f "$S/.git/hooks/pre-commit"

# ---- 7. 'nothing to push' is never guessed -----------------------------------
# Answering 0 when the truth is unknown is how work gets left in a dead
# container while every status line says it was saved.
( cd "$S" && bash tools/unpushed.sh >/dev/null 2>&1 ) \
  && bad "unpushed.sh claimed a count with no remote at all" \
  || ok "unpushed.sh refuses to guess when there is no remote"

echo
if [ "$FAILED" -eq 0 ]; then
  echo "  resume system: all checks green"
  exit 0
fi
echo "  resume system: $FAILED CHECK(S) FAILED — the handoff is not safe"
exit 1

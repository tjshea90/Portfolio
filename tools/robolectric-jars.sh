#!/bin/sh
# tools/robolectric-jars.sh - puts Robolectric's Android runtime jars in the local Maven cache, from Google's
# Maven Central mirror, when they are missing (2026-12-05).
#
# WHY. Robolectric downloads one 150-210 MB `android-all-instrumented` jar per SDK level the UI tests name, from
# Maven Central, the first time a test needs it. Maven Central answers this container's proxy with HTTP 429
# (rate limited) often enough that on 2026-12-05 every SDK-34 UI test - 25 classes - failed with
# "Failed to fetch maven artifact org.robolectric:android-all-instrumented:14-..." for nothing in the code.
# Google's mirror serves the same files; each jar is checked against its published sha512 before it is kept.
# Safe to run any time: a jar already present is left alone. Run by tools/prewarm.sh; run it by hand when the
# suite fails that way. Add a version here when a test starts naming a new SDK level.
set -u
MIRROR="https://maven-central.storage-download.googleapis.com/maven2/org/robolectric/android-all-instrumented"
REPO="$HOME/.m2/repository/org/robolectric/android-all-instrumented"
bad=0
for v in 10-robolectric-5803371-i7 14-robolectric-10818077-i7 16-robolectric-13921718-i7; do   # SDK 29 (SpeedUpTest), SDK 34, SDK 36
  d="$REPO/$v"; f="android-all-instrumented-$v"
  if [ -s "$d/$f.jar" ] && [ -s "$d/$f.pom" ]; then echo "  OK    android-all $v already cached"; continue; fi
  mkdir -p "$d" || { bad=1; continue; }
  ok=1
  for ext in pom pom.sha512 jar.sha512 jar; do
    if curl -sS --fail --max-time 900 -o "$d/$f.$ext.part" "$MIRROR/$v/$f.$ext"; then
      mv "$d/$f.$ext.part" "$d/$f.$ext"
    else
      rm -f "$d/$f.$ext.part"; ok=0; break
    fi
  done
  if [ "$ok" -eq 1 ]; then
    want=$(cut -c1-128 "$d/$f.jar.sha512"); got=$(sha512sum "$d/$f.jar" | cut -c1-128)
    if [ "$want" != "$got" ]; then rm -f "$d/$f.jar"; ok=0; fi
  fi
  if [ "$ok" -eq 1 ]; then echo "  OK    android-all $v fetched from the mirror and verified"
  else echo "  FAIL  android-all $v could not be fetched"; bad=1; fi
done
exit $bad

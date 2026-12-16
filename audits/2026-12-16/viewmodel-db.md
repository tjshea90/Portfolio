# Review 2026-12-16 — ViewModel, Db, Http, MainActivity, OfflineSync, SyncService, manifest

Read-only review (no edits outside this file, no build). Paths are relative to
`app/src/main/java/com/tj/portfolio/`. Line numbers are as of this review.

Scope read: `ui/PortfolioViewModel.kt` (targeted: fgScope, setForeground, offline host,
refresh/quote path, feed, research/enrich/search jobs, day-trading live loop, init, trims,
share-inbox drain, backups), `data/Db.kt` (open/upgrade/onOpen repair, http_cache,
offline_pages, budget eviction, settings cache, restore locking), `net/Http.kt` (get/post,
cancel-disconnect, heap/disk cache), `MainActivity.kt`, `ShareImportActivity.kt`,
`SyncService.kt`, `ui/OfflineSync.kt`, `util/MemoryTrim.kt`, `util/ShareFiles.kt`
(ShareInbox), `AndroidManifest.xml`. The app has no app widget and no BroadcastReceiver
(`ui/Widgets.kt` is Compose UI), so there was nothing to review there.

Most of the classic risks are already handled and documented in the code (socket disconnect on
cancel, truncated-body guard, settings-cache lock order vs restore, additive migrations with an
`onOpen` repair, `onDowngrade` no-op, ATOMIC launches so `finally` clears flags, WAL pool,
cursors always in `use {}`). The findings below are what is still wrong.

## Verified findings

### V1. Backgrounding during an offline refresh still cancels the refresh's own feed tier (medium)

`ui/PortfolioViewModel.kt:4469-4475` (`setForeground(false)`), with `:3187-3190`
(`offlineHost.feed`) and `:7095` (`feedJob = viewModelScope.launch`).

The 2026-11-01 fix keeps `fgScope` alive while an offline pass runs (`scopeKeptForSync`,
`:4483`) so "pull down, switch apps" no longer reads "interrupted". But `setForeground(false)`
still cancels `feedJob`, `insiderJob` and `marketInsiderJob` unconditionally, before that check.
The offline pass's last network tier (FULL: "Live feed"; LIGHT: "Headlines" + feed) works by
calling `refreshFeed(manual = true)` and waiting on `_feedLoading`, and `refreshFeed` runs in
`feedJob`. So if Tj switches apps while that phase is running, the feed fetch is cancelled, its
`finally` clears `_feedLoading`, `offlineHost.feed()` returns at once, and the pass goes on to
save pages from whatever stories were already in the table, then reports "Offline refresh
finished".

How it shows: after a backgrounded full refresh, the Feed tab offline holds old market stories;
no error is shown.

Smallest fix: in `setForeground(false)`, skip those three cancels when
`offline.progress.value.running` is true. `offlinePassEnded()` cancels the whole scope later
anyway. (`feedJob` is on `viewModelScope`, so it also needs an explicit cancel in
`offlinePassEnded()` if the app is still in the background then.)

### V2. While an offline pass keeps `fgScope` alive, screen-only work keeps running in the background, and its job handles are thrown away (low-medium)

`ui/PortfolioViewModel.kt:4483-4487`, `:9756-9797`, `:7422/7429`, `:8840`, `:8976`.

Same branch as V1. While the pass runs, `fgScope` is deliberately not cancelled, so everything
else in it keeps going in the background:

- `dayTradingLiveJob` (`:9757`, a `while (isActive)` loop) is never cancelled in
  `setForeground(false)`: it relies on the scope cancel. With the Day Trading tab left open it
  keeps sweeping (`enrichDayTradingVisible()`, one fetch per row) every live tick in the
  background for the whole length of the offline pass (minutes). Bounded by the pass, but it is
  exactly the background polling `fgScope` exists to prevent.
- `researchJob`, `enrichJob` and `searchJob` are set to `null` (`:4485-4487`) WITHOUT being
  cancelled. Normally fine, because the scope cancel just killed them. In the kept-scope case
  they are still running and are now orphaned. After returning to the app:
  `enrichVisible()`'s guard `if (enrichJob?.isActive == true) return` (`:8976`) passes, so a
  second analyst-enrichment pass runs beside the orphan (duplicate Nasdaq requests, two passes
  writing `_research` and the research cache; `generatedAtStart` limits but does not remove
  that). `loadResearch`'s `enrichJob?.cancel()` (`:8840`) cannot reach the orphan, which is the
  flicker bug that line was added for. `searchSymbols`' `searchJob?.cancel()` (`:7422`) cannot
  reach an orphaned search, which can land after a newer one and overwrite `_search` with
  results for the old term.

Smallest fix: in the kept-scope branch, cancel the screen-only jobs explicitly
(`dayTradingLiveJob?.cancel()`, `searchJob?.cancel()`, `enrichJob?.cancel()`, but not
`researchJob`, which the pass's tier 6 may own), and null the handles only in the branch that
really cancels the scope. `setForeground(true)` already relaunches the day-trading loop when
`dayTradingLiveWanted`.

### V3. `Db.settingsCache` keeps every large settings blob in the heap for the life of the process; no memory trim releases it (low-medium, matters on the 2 GB tablet)

`data/Db.kt:1206` (`settingsCache`), `:1229-1245` (`get` and `set` fill it), `:1261`.

`get()` caches every value it reads and `set()` every value it writes, with no size limit, and
only a restore clears it (`invalidateSettings` is called only from `restoreJson`;
`releaseInvisibleCaches` at `ui/PortfolioViewModel.kt:2738` does not touch it). The settings
table is also where the app keeps whole JSON documents: `Keys.RESEARCH_CACHE` (the full
ResearchSet, re-written on every research build, `ui/PortfolioViewModel.kt:7880`),
`Keys.INSIDER_CACHE` (`:6014`), `Keys.ETF_REVIEW` (`:8739`), `PUBLIC_SNAPSHOT`/`PUBLIC_DETAILS`,
the day-trading engine history, and one dividend-history, dividend-calendar and
earnings-reports row per symbol (`ui/IncomeHub.kt:195, 202, 242, 277`). Each string stays
referenced from the map (UTF-16, 2 bytes a character) on top of the parsed object the ViewModel
already holds. `Db.pinnedCacheBytes()` counts these rows toward the 50 MB offline budget, so
they are not small.

How it shows: a steady-state heap a few MB larger than needed, never given back on
`TRIM_MEMORY_BACKGROUND`, which is what makes a backgrounded process a kill candidate on the Go
tablet (BRIEF's own reasoning for the 40 tier).

Smallest fix: do not cache long values (for example skip the map when `value.length > 4096`,
in both `get` and `set`; a miss for a blob is one primary-key row read, and blobs are already
read off the main thread), and/or call `db.invalidateSettings()` from
`releaseInvisibleCaches()`.

### V4. `POST_NOTIFICATIONS` is declared but never requested, so the offline-refresh notification never shows on Android 13+ (low)

`AndroidManifest.xml:9`. No runtime request anywhere (`grep` for `POST_NOTIFICATIONS`,
`requestPermission`, `areNotificationsEnabled` finds only the manifest line).

On API 33+ (the Moto G, Android 16) the notification of an app without that runtime grant is
suppressed. The service itself still runs. So the "Saving your portfolio for offline"
notification `SyncService` builds is invisible, and it cannot be tapped to get back to the app.
Not a crash, and the refresh still survives backgrounding. The tablet (Android 10) is not
affected.

Smallest fix: request it once with `rememberLauncherForActivityResult(RequestPermission())` the
first time a pull-to-refresh starts an offline pass on API 33+. Or remove the permission from
the manifest if an invisible notification is acceptable.

## Unverified (cannot be confirmed from source alone, or low impact)

- **U1. `SyncService.stop()` can race ahead of `onStartCommand`.** `startOfflineSync`
  (`ui/PortfolioViewModel.kt:3231-3242`) calls `startForegroundService`; `offlinePassEnded`
  calls `stopService`. If a pass ends before the service's `onStartCommand` has run (for
  example a PRICES pass on Wi-Fi with no internet, where every request fails in milliseconds),
  the service is brought down while the system still waits for `startForeground`. On Android
  8-11 (the tablet runs Android 10) that is the well-known
  "Context.startForegroundService() did not then call Service.startForeground()" crash. The
  `catch` path in `SyncService.onStartCommand` (`SyncService.kt:57-61`), which calls `stopSelf()`
  without having entered the foreground, has the same shape. Not checkable here without framework
  sources or a device, and the window is small. Cheap hardening: always call `startForeground`
  first in `onStartCommand`, and stop through a "stop" action intent the service handles
  (`stopForeground(STOP_FOREGROUND_REMOVE)` + `stopSelf()`) instead of `stopService` from outside.
- **U2. `Http.get`/`postJson` rethrow the socket exception, not a `CancellationException`, when
  cancelled** (`net/Http.kt:720`, `:801`: `if (job not active) throw e`). For a cancelled job a
  non-cancellation exception becomes the job's final cause, so any `launch` in the SupervisorJob
  `fgScope` that did NOT wrap the call would pass it to the default uncaught handler (a crash)
  instead of ending quietly. Every call site I checked wraps the call (`runCatching` or
  `try/catch Exception`), so no live crash was found. `coroutineContext.ensureActive()` in place
  of `throw e` would make it safe by construction.
- **U3. `OfflineSync.refreshCacheSize()`** (`ui/OfflineSync.kt:120-125`) does a
  read-modify-write of `_progress.value` on `Dispatchers.IO` while the pass updates it on Main.
  A lost update could re-publish `running = true` after the pass's final state. The window is
  microseconds; `_progress.update { it.copy(cacheBytes = n) }` closes it.
- **U4. `OfflineSync` wraps suspend calls in `runCatching`** (`ui/OfflineSync.kt:157, 165, 172,
  173, 201, 213`), which swallows `CancellationException`. Harmless today because the next
  suspension point rethrows, but a cancelled pass runs on to the next step's non-suspending code
  before it stops.
- **U5. One `Db` (SQLiteOpenHelper) per ViewModel, never closed**
  (`ui/PortfolioViewModel.kt:1970`; `onCleared` at `:7035` does not close it). If the activity is
  finished and reopened while the process lives, a second connection pool opens on the same file
  and the first leaks. Low impact; a process-wide singleton would be cleaner.
- **U6. Saved article read on the main thread.** `ReaderScreen.kt:372` and `:394` call
  `vm.offlinePage(url)` (one SQLite row plus a gzip unpack) from the WebView factory and from
  `onReceivedError`, both on the main thread. A few ms on the phone, perhaps tens on the MT8168:
  a dropped frame, not an ANR.

## Checked and fine (so the next audit need not redo it)

- Manifest: `SyncService` not exported, `foregroundServiceType="dataSync"` with
  `FOREGROUND_SERVICE_DATA_SYNC`; `startForeground(..., TYPE_DATA_SYNC)` on API 29+; started only
  from a user pull (foreground); `startForegroundService` wrapped for
  `ForegroundServiceStartNotAllowedException`. PendingIntent is `FLAG_IMMUTABLE`. FileProvider not
  exported. `ShareImportActivity` is exported (needed for share) and accepts only content URIs
  from other apps.
- `Db.onUpgrade` is additive only; `onOpen` re-creates every table, column and index
  idempotently; `onDowngrade` is a no-op, so a downgrade does not crash.
- Settings lock order vs the `restoreJson` transaction (no lock taken inside the transaction).
- `Http`: disconnect on cancelling (not on completion), `AtomicReference` for the connection,
  truncated bodies never cached, heap cache bounded by entries and characters, disk body cap of
  800k characters (well under the 2 MB CursorWindow).
- `MemoryTrim` holds listeners weakly (no ViewModel leak).
- Cursors: all 46 `rawQuery` calls in `Db.kt` are inside `use {}`.
- Share-inbox drain loop terminates (`if (!removed) break`, `ShareInbox.next` deletes unreadable
  and stale files).
- The `!!` uses in the ViewModel (`:6686`, `:8262`) cannot be null on their paths.

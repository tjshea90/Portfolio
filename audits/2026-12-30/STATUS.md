# Status of F1-F45 (AI Hub work order 2026-12-30)

Every claim was checked in the code first. None was skipped. Nothing here was run on a device.

| Item | State | Commit | What, and any difference from the order |
|---|---|---|---|
| F1 | BUILT | fa3ecf8c | restore reads and checks the whole file before it deletes; damaged or unreadable parts stop a Replace |
| F2 | BUILT | fa3ecf8c | Merge matches in two passes; real calendar days. "Same price per share, corrected fee" also counts as the same trade |
| F3 | BUILT | fa3ecf8c | deletes off the main thread, one transaction each, stopped when the snapshot fails; export reads in one transaction |
| F4 | BUILT | fa3ecf8c | failed writes say so; a waiting import that loads late is merged with a new one, not dropped |
| F5 | BUILT | fa3ecf8c | the Downloads copy has its own clock and is tried again after an hour |
| F6 | BUILT | f5f39197 | a failed Public account or part keeps its last figures, marked with their age. Not tested against the real account |
| F7 | BUILT | f5f39197 | numbers and dates read whole or refused; also accepts "1234.56 USD" and "12 sh" |
| F8 | BUILT | fa3ecf8c | review locked until checked; pending import read off the main thread |
| F9 | BUILT | f5f39197 | shared files queued one at a time, with a count of what was skipped |
| F10 | BUILT | f5f39197 | one scan for each answer, off the main thread; the right screen opens |
| F11 | BUILT | fa3ecf8c | no "null" as text |
| F12 | BUILT | f5f39197 | withheld tax matched once; weekly payers complete; honest "not loaded yet" |
| F13 | BUILT | f5f39197 | cut-off filings asked again, plan sentences, name suffixes. blockRange needed no change: the closing index is always after the one read |
| F14 | BUILT | f5f39197 | missing reports, loss bases, board follows prices |
| F15 | BUILT | f5f39197 | leveraged "ultra" funds out, far-off spreads, target fields merged, names of funds not ranked |
| F16 | BUILT | f5f39197 | age of a price target, marks, share classes such as BRK-B in; preferreds, warrants and units still kept out by a pattern |
| F17 | BUILT | f5f39197 | live loop stops, refused plans cleaned, bad bars refused |
| F18 | BUILT | 8aee9399 | an after-hours chart from an earlier night is not final; the disk copy is read during a retry pause |
| F19 | BUILT | fa3ecf8c | the "since added" price belongs to its own watch entry |
| F20 | BUILT | f5f39197, aceaba55 | no old day figure under "today"; the second part keeps a mutual fund a fund when a fallback source answers |
| F21 | BUILT | f5f39197 | whole feeds, second search host, reader reload and messages |
| F22 | BUILT | f5f39197 | "Updated" only after stories arrived |
| F23 | BUILT | f5f39197 | pauses, 45 s limit for a transfer, Stooq names, stamped charts |
| F24 | BUILT | f5f39197 | the speed-up command has a time limit; the broadcast is finished first |
| F25 | BUILT | fa3ecf8c | one key at a time |
| F26 | BUILT | f5f39197 | round-the-clock symbols alone, at the closed market's pace |
| F27 | BUILT | fa3ecf8c | no division by zero in explanations |
| F28 | BUILT | aceaba55 | memory given back with the app open; long settings not kept in memory |
| F29 | BUILT | aceaba55 | all ten steps |
| F30 | BUILT | aceaba55 | dividends and history built off the main thread; the last holdings are remembered, so the graph does not jump back in |
| F31 | BUILT | aceaba55 | nothing asked for what is not on the screen |
| F32 | BUILT | aceaba55 | article cleaner without repeated scans; true counts. Also covers comments, article, body, title and meta |
| F33 | BUILT | f5f39197 | "Ally + Public" and "Ally only"; no false sum while Ally is unknown |
| F34 | BUILT | f5f39197 | Activity and tax lots. Not tested against the real account |
| F35 | BUILT | 57d9b94e | settings in six groups and a folded seventh; read again after a restore |
| F36 | BUILT | fa3ecf8c | stronger grid, volume and finger line. No before/after picture on a tablet |
| F37 | BUILT | 57d9b94e | small labels; "SCORE" shown at this tablet's text size |
| F38 | BUILT | f5f39197 | figures, seven sorts, saved choices. Not tested against the real account |
| F39 | BUILT | f5f39197 | the new Public holdings screen; a change of sort scrolls to the sort bar |
| F40 | BUILT | f5f39197 | Size, Today, Total, Over time |
| F41 | BUILT | f5f39197 | remembers broker and place, refreshes on return |
| F42 | BUILT | f5f39197 | "In your Public account" on the stock page |
| F43 | BUILT | 8aee9399 | `txnsFor` and a spare value in Insider removed, one accession pattern, preview library only in debug builds. Kept: PublicState.loaded (the stock page reads it) and Keys.WATCH_SORT (a merge test uses it). `ago()` had already gone with F39 |
| F44 | BUILT | 57d9b94e | helper scripts report failed copies and commits |
| F45 | BUILT | 8aee9399 | `TabletSizeUiTest`: stock row, summary, Public, Settings with seven-figure amounts; nothing cut off |

The commit is the checkpoint that closes the work; the autosave commits before it hold the steps.

## The second check
18 CONFIRMED, 27 RISKY, 0 WRONG, no rejected claim real. The order carried no text for the RISKY notes, so each
of those items was checked in the code by the builder instead. The one open question it named (F20, a mutual fund priced by a
fallback source) is answered in the code: the fund keeps its type and is not marked as old.

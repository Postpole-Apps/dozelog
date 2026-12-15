# Backlog: next 6 build issues

Written from the code on `main` (up to PR #70) and the README. This replaces the earlier `next-6.md`. Its items that shipped (backup and restore, patterns, CSV, PDF, crash-safety, feed reminder) are not repeated. Its items still open as issues (#61 accessibility, #62 store readiness, #64 Compose UI tests, #65 first-run polish) and the open widget issue #34 are not repeated either.

Notes for whoever files these:
- The specs below are checked against open issues #34, #61, #62, #64 and #65. Before filing, compare again with the current open and closed lists and drop any duplicate.
- Wording rule for all copy: the only data message is that your data is stored on your device. Never say the app works without internet.
- Every spec ends with the repo check `./gradlew assembleDebug testDebugUnitTest lint`, with the result summary pasted in the PR body.
- Flagged: specs 1, 2 and 3 may add events to the telemetry allowlist (golden file and boundary tests must be updated). None changes billing, product ids, the Room schema or the backup format. Spec 2 adds a manifest `<service>` entry only.
- Each issue is one branch `issue-<number>`, one PR to `main`, no stacking.

---

## 1. Share today's summary as text (free), with a 7-day version (Pro)

**Problem.** Dozelog has no way to tell a partner or caregiver what happened today without handing over the phone. A one-tap text summary is the most natural way to involve a second person and needs no account or server.

**Exact behaviour.**
- A "Share today" action on the Today screen (overflow menu or a text button on the totals card).
- It builds a plain-text summary for the current baby: feed count and bottle total, diaper counts, sleep total, last feed time and last diaper time, in the user's preferred units and 12h/24h format.
- It is sent with `ACTION_SEND` and `text/plain`. Nothing is stored or uploaded by the app.
- Free: today only. Pro: also "Share last 7 days" with one line per day. Free users who tap it see the existing Pro gate.
- The text ends with the app name only, with no link.
- If nothing is logged in the range, show "Nothing logged yet" and do not open the share sheet.
- The baby's name is included only if the user has one set, and only in the shared text, never in telemetry.

**Acceptance criteria.**
- Numbers match the Today totals (same `TotalsEngine` source) and respect day boundaries and the user's time zone.
- The 7-day option is gated for free users and works for Pro.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests for a pure `SummaryFormatter` in `domain/`: empty day, mixed units, a sleep that crosses midnight, 12h and 24h, a baby without a name.
- ViewModel test: free vs Pro for the 7-day option; empty range emits no share event.
- If an event such as `summary_shared` is added, update the allowlist golden file; boundary tests still pass.

**Do not touch.** `TotalsEngine` logic (only call it), Room schema, billing, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 2. Quick Settings tiles to start a feed or sleep timer (Pro)

**Problem.** The Pro screen lists "Home-screen widget and Quick Settings tiles" as a benefit, but the code has no `TileService`. Starting a timer from the shade with one hand in the dark is the fastest way to log, and the widget issue (#34) does not cover it.

**Exact behaviour.**
- Two tiles: "Sleep" and "Feed" (breastfeed timer). Tapping a tile starts that timer for the current baby, or stops it if one of that kind is already running. The tile shows active or inactive state from `TimerRepository`.
- Pro only. For a free user the tile shows as unavailable and tapping it opens the Pro screen.
- If there is no baby yet (Setup not done), tapping opens the app.
- Uses the existing timer engine and notifier; no second timer code path. Timers started from a tile behave exactly like those started in the app, including surviving process death.
- Every `TileService` callback catches errors and reports a sanitized non-fatal through the existing telemetry wrapper.
- Tile labels are string resources and pass the copy rules tests.

**Acceptance criteria.**
- Start and stop from the tile create the same Room rows as the in-app timer.
- A free user can never start a timer from a tile.
- Manifest changes are limited to the two `<service>` entries with the `BIND_QUICK_SETTINGS_TILE` permission.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests for a pure tile-state mapper (no baby, free, Pro idle, Pro running, deleted baby).
- Test that tapping twice quickly creates one timer and one entry.
- Boundary test: non-fatals from tiles carry no free text.

**Do not touch.** Timer engine rules, notification channels, billing, Room schema, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 3. History filters and note search

**Problem.** History is a long day-by-day list. A parent looking for "that fever night" or every diaper this week has to scroll. Notes exist on entries but cannot be found.

**Exact behaviour.**
- History gets a filter row: All, Feeds, Sleep, Diapers, Solids, Pumping, Notes. One selected at a time. Default is All.
- A search field (collapsed behind a search icon) matches the note text, case-insensitive, within the current baby and the selected filter. Free: last 30 days. Pro: all time. Free users who search beyond 30 days see a single line "Search older entries with Pro" and the existing Pro card, never a blocking dialog.
- Filtering and searching are done in a pure function in `domain/`, not in Composables. Soft-deleted entries never match.
- Empty result shows "No matching entries" and a "Clear filters" action.
- Filter and search text are kept across rotation (use `rememberSaveable` or the ViewModel) and are never sent to telemetry.

**Acceptance criteria.**
- Each filter shows only its entry type; search matches notes only.
- Undo and Log again still work on filtered rows.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests for the filter and search function: every type, empty query, whitespace, upper and lower case, accents, soft-deleted rows, the 30-day free boundary.
- ViewModel test for free vs Pro range and the empty result state.
- Compose test: selecting a filter changes the visible rows and the empty state appears.

**Do not touch.** Room schema and DAO query shapes (filter in memory or reuse existing queries), billing, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 4. Crash safety for backup, restore, CSV and PDF export

**Problem.** `BackupRepository`, `ExportService` and `ReportService` run user-chosen file I/O: a revoked or full destination, a provider that closes the stream, a baby with no data, a very large history or a restore interrupted by process death. Earlier crash-safety work covered totals, formatters and timers, not these paths.

**Exact behaviour.**
- Review every call that opens, writes or reads a `Uri` or `FileProvider` file in backup, restore, CSV and PDF code. Each must catch I/O, `SecurityException` and out-of-memory style failures, report a sanitized non-fatal through the telemetry wrapper, and show a clear error message instead of crashing.
- A failed or cancelled export leaves no partial file in the cache or at the destination where the app can delete it. Cancelling the system picker is not an error.
- A failed restore changes nothing (single transaction); a restore of a very large valid file does not load it twice into memory.
- CSV and PDF generation run off the main thread and survive rotation without starting twice.
- Large histories (for example 20,000 entries) export without an ANR and without growing memory unbounded (stream rows to the file).
- No baby names, notes, amounts or file paths appear in non-fatal reports (see `SanitizedThrowable`).
- No visible change in the normal path.

**Acceptance criteria.**
- None of the cases above can throw out of a ViewModel or service call.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit or Robolectric tests with fake output streams that throw on write, on close and `SecurityException`; assert an error result and no partial file.
- Cancelled picker returns no error and no telemetry.
- A 20,000-entry CSV test that streams (assert row count and a bounded buffer).
- Boundary test that reported throwables carry no free text.

**Do not touch.** Backup format version and field names, Room schema, the crash sanitizer's rules (only call it), billing, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 5. Test coverage: data layer, totals and report edge cases

**Problem.** Domain logic has many tests, but the data layer and report paths around time are thin: day boundaries on daylight-saving days, a time-zone change after logging, entries that cross midnight, and the report and CSV totals matching what Today shows. A mismatch here would show the wrong numbers to a parent.

**Exact behaviour.** Tests only; production code changes are limited to making a clock or zone injectable where a test cannot control it.
- `TotalsEngine`, `ReportData`, `CsvExport` and `PatternsEngine` get shared fixtures run in `Europe/London`, `America/New_York` (spring-forward and fall-back days), `Pacific/Auckland` and a zone offset change after logging.
- Cross-check: for the same fixture, the Today totals, the report totals and the CSV row sums agree for each day.
- Room DAO tests for soft-delete, undo (restore of a soft-deleted row), two babies not leaking into each other, and `PurgeJob` removing only rows past retention.
- Unit conversion round-trip tests for ml/oz and kg/lb/cm/in at boundaries (0, very small, very large, rounding).
- Tests are deterministic: fixed clock, no sleeps.

**Acceptance criteria.**
- At least 25 new test cases, all passing on CI with `./gradlew assembleDebug testDebugUnitTest lint`.
- If a test finds a real bug, fix it in the smallest possible change and describe it in the PR body.
- No flakiness over 3 runs; the Robolectric android-all jar cache still works on CI.

**Tests.** The deliverable is the tests themselves. Existing tests keep passing.

**Do not touch.** Behaviour of any screen, Room schema, billing, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 6. Settings: delete all data on this device

**Problem.** Dozelog keeps data on the device, with Android Auto Backup off, and has no way to erase it other than clearing app storage in system settings. Parents handing down or selling a phone, and store privacy expectations, call for an in-app "delete all data" that is clear and hard to trigger by accident.

**Exact behaviour.**
- Settings gets a "Delete all data" row in a "Your data" section, with a one-line note that your data is stored on your device and deleting it cannot be undone unless you have a backup file.
- Tapping opens a confirmation dialog stating what will be removed (babies, entries, timers, growth measurements, reminders), with a "Back up first" action that opens the existing backup flow, and a destructive "Delete everything" button that requires typing or holding to confirm (pick one; no single-tap delete).
- Deleting runs in one Room transaction, cancels running timer notifications and scheduled feed reminders, clears the settings DataStore values that belong to the baby data, and returns to first-run Setup.
- It does not touch Pro entitlement, purchase state, ads consent or the 18+ confirmation record needed by policy, and does not reset analytics consent choices.
- If it fails part way, nothing is deleted and an error message is shown.
- Telemetry: at most one event with no data, e.g. `data_deleted`, added to the allowlist (update the golden file).

**Acceptance criteria.**
- After deletion the app opens on Setup with an empty database and no pending timers or reminders.
- Pro remains active if purchased.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Robolectric repository test: full data set (two babies, all entry types, growth, a running timer) is removed; entitlement and consent stores are untouched.
- A failure injected mid-delete rolls back.
- ViewModel test that the confirmation is required and cancel changes nothing.
- Telemetry allowlist and boundary tests still pass; `CopyRulesTest` passes for the new strings.

**Do not touch.** Room schema, billing code, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

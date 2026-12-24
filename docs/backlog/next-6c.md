# Backlog: next 6 build issues (next-6c)

Written from the code on `main` (up to PR #106). It does not repeat `next-6.md`, `next-6a.md` or `next-6b.md`, or anything they shipped: backup and restore, CSV, PDF report, share summary, widget, Quick Settings tiles, feed reminder, history filters and note search, delete-all-data, timer, I/O and entry-point crash safety (#95 to #100 included), accessibility, large-text polish, Pro screen copy, R8 rules and release checklist, backup nudge, getting-started checklist, and the permissions and data-safety test.

Ordered by expected impact on crash safety, store readiness, retention and Pro value. No spec adds a running cost: no server, account, paid API or paid database.

## Duplicate check

Method: each spec title and keywords were compared with the shipped-work list above, the three earlier backlog files, the `git log` of `main` (merged PR titles up to #106) and the code. The checked keywords are listed per spec.

Limit: the agent run that wrote this file could not call `gh issue list` or `gh issue search` (the command needed approval that was not available), so the open and closed GitHub issue lists were **not** searched directly. Whoever files these must run the searches below first and drop any hit:

`gh issue list --state all --search "<keywords>"`

| # | Spec | Keywords searched | Result against `main` and the backlog files |
|---|------|-------------------|---------------------------------------------|
| 1 | Edit finished sleep, breast and pump entries | edit sleep, edit timer entry, fix time, EDITABLE_TYPES | Not shipped. `HistoryScreen.kt` limits edit to bottle, diaper, solids and note. Only "log again" and delete exist for timer types. |
| 2 | Recover when the database cannot open | corrupt, database open, recovery, safe mode | Not shipped. `AppModule` builds Room with no recovery path. #96 covered entry points, not DB open. |
| 3 | Restore preview before merging | restore preview, confirm restore, backup summary | Not shipped. Restore runs straight from the file picker and reports counts afterwards. |
| 4 | Automatic weekly backup to a chosen folder (Pro) | auto backup, scheduled backup, backup folder | Not shipped. The #95 nudge only reminds; it does not save anything. |
| 5 | Trends: compare with the previous period (Pro) | compare, previous period, week over week | Not shipped. `TrendsViewModel` has ranges and a Patterns card, no comparison. |
| 6 | Optional app lock | app lock, biometric, PIN, screen lock | Not shipped. No `biometric` dependency or lock code in the repo. |

Notes for whoever files these:
- Wording rule for all copy: the only data message is that your data is stored on your device. Never say the app works without internet.
- Every spec ends with the repo check `./gradlew assembleDebug testDebugUnitTest lint`, with the result summary pasted in the PR body.
- Flagged: spec 4 adds a WorkManager periodic job and one DataStore key. Spec 6 adds the `androidx.biometric` dependency and DataStore keys. Specs 4 and 6 may add events to the telemetry allowlist (update the golden file; boundary tests must still pass). Spec 4 and 6 must also update `docs/store/data-safety.md` in the same PR, and the permissions test from #100 must pass. None changes billing, product ids, the Room schema, the backup format, or `versionCode`/`versionName`.
- Each issue is one branch `issue-<number>`, one PR to `main`, no stacking.

---

## 1. Edit finished sleep, breast and pump entries in History

**Problem.** Tap-to-edit in History works for bottle, diaper, solids and notes, but not for sleep, breast or pump. A parent who forgot to stop the sleep timer, or started it late, cannot fix the time. They can only delete and re-enter it. Wrong totals are the quickest way to lose trust in a tracker.

**Exact behaviour.**
- Tapping a finished (not running) sleep, breast or pump row opens an edit sheet. Running timers stay non-editable here.
- Sleep: start time, end time, place (existing `SleepPlace` values), note.
- Breast: start time, and the left and right durations of the existing segments (minutes and seconds). Saving rewrites the segments inside one transaction.
- Pump: start time, end time, left and right ml (in the user's volume unit), mode, note.
- Validation: end after start, duration at most 24 hours, no start in the future, pump amounts non-negative. A failed validation shows an inline message and does not save.
- Saving updates `updatedAt` and `deviceId` through `EntryRepository.update`, shows "Saved" with Undo (restores the previous row and segments), and refreshes totals, Today and the widget.
- Free for everyone. The row's custom accessibility action "Edit" and the 48dp tap target stay as they are for other types.

**Acceptance criteria.**
- `editable()` is true for finished timer types and false for running ones.
- Editing never changes `id`, `babyId`, `type` or `createdAt`.
- Works at font scale 2.0.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests for the validation function in `domain/` (equal times, end before start, exactly 24 h, over 24 h, future start, zero and negative pump ml).
- ViewModel tests: edit sleep end time, edit breast segment durations (segments replaced, none orphaned), Undo restores the old values, the failing-write path reports one sanitized non-fatal and leaves the data unchanged.
- Compose test: tapping a finished sleep row opens the sheet; a running row does not.

**Do not touch.** Timer engine and timer receivers, Room schema, backup format, billing, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 2. Crash safety: recover when the database cannot open

**Problem.** `AppModule` builds Room with `Room.databaseBuilder(...).build()` and nothing else. If the file is corrupt, the disk is full, or a future migration throws, every launch crashes at the first query and the parent can never get back in, even though they may have a backup file. This is the worst possible crash for an app whose pitch is "your data is stored on your device".

**Exact behaviour.**
- Detect a database open or first-read failure at start-up in one place (a small `DatabaseHealth` check, run off the main thread before the first screen reads data). It must not catch `CancellationException`.
- On failure show a plain recovery screen instead of crashing: a title, the line "Your data is stored on your device. Dozelog could not open it.", and three actions: "Try again", "Restore from a backup file" (existing restore flow into a fresh empty database), and "Start fresh" (confirm dialog; the unreadable file is renamed to `dozelog.db.broken` and kept, not deleted).
- "Start fresh" never runs without the confirm dialog and says plainly that the broken file is kept on the device and no data is deleted by this step.
- Report one sanitized non-fatal through the existing telemetry wrapper (`SanitizedThrowable`; no file paths, no row contents).
- Never use `fallbackToDestructiveMigration`. Normal path has no visible change and no extra startup cost beyond one trivial query.

**Acceptance criteria.**
- With a deliberately corrupt `dozelog.db` the app opens the recovery screen and does not crash.
- After "Restore from a backup file" succeeds the app continues to Today.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Robolectric or JVM test: a corrupt file, a zero-byte file and a read-only database each give the recovery state; a healthy database gives the normal state.
- "Start fresh" renames the file (the `.broken` copy exists and has the original bytes) and creates an empty database.
- Boundary test that the reported throwable carries no file path or free text.
- Compose test that the three actions are reachable at font scale 2.0.

**Do not touch.** Room schema and entity definitions, the migration test baseline, backup file format and parser (only call restore), billing, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 3. Restore preview: show what a backup contains before merging it

**Problem.** Restore merges a chosen file straight away and reports counts afterwards. A parent who picks the wrong file (an old backup, a file from another baby's phone) cannot undo it, and a restore that adds a second baby can hit the free baby limit unexpectedly. A preview prevents the support email and the one-star review.

**Exact behaviour.**
- After the file picker returns, parse the file without writing anything and show a dialog: backup date, number of babies (names listed), entries, growth measurements, and the date range of the entries.
- Show a one-line explanation: "Restoring adds these to what is already on this device. Nothing is deleted." Actions: "Restore" and "Cancel".
- If the file is rejected (wrong app, too large, newer format, invalid) show the existing error messages in the same dialog with only "OK". No write happens in any rejected case.
- If the restore would add babies beyond the free limit for a non-Pro user, say so in the dialog before "Restore" and keep the existing limit behaviour.
- "Restore" runs the existing restore on the same file and shows the existing success summary.
- Baby names appear on screen only. They are never sent to telemetry or logs.

**Acceptance criteria.**
- Parsing for the preview shares the parser used by restore, so the preview and the restore cannot disagree.
- Cancel leaves the database and settings untouched.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests for the preview summary: empty backup, one baby, several babies, entries across years, deleted rows excluded from counts, rejected files for each `RestoreFailure`.
- ViewModel test: cancel makes no repository write; confirm calls restore once; a failing read reports one sanitized non-fatal.
- Compose test: the dialog is readable at font scale 2.0 and the buttons are at least 48dp.

**Do not touch.** Backup file format and version, export code, Room schema, billing, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 4. Pro: automatic weekly backup to a folder the user chooses

**Problem.** The backup nudge (#95) reminds parents to save a file, but most will not do it. Retention depends on never losing a log. Pro buyers pay for peace of mind, and a quiet automatic copy to a folder they pick (including a cloud-synced folder they already use) is a clear Pro benefit that costs us nothing to run.

**Exact behaviour.**
- Settings gets "Automatic backup (Pro)". Free users see the Pro card on tap. Pro users pick a folder with the system folder picker (`ACTION_OPEN_DOCUMENT_TREE`) and the app keeps the persisted permission for that folder only.
- A periodic WorkManager job runs about once a week (no network or charging constraints needed). It writes `dozelog-backup-YYYY-MM-DD.json` using the existing export, then keeps the newest 4 automatic files and removes older automatic files that match that exact name pattern. It never touches other files.
- On success, record the time in the same setting the #95 nudge reads, so the nudge hides. Settings shows "Last automatic backup: <date>".
- On any failure (folder removed, permission revoked, storage full) the job finishes without crashing, reports one sanitized non-fatal, and Settings shows "Automatic backup needs attention. Choose the folder again." No notification is posted.
- Turning it off, losing Pro, or Delete all data cancels the job and releases the persisted permission.
- Copy: "Your data is stored on your device." Do not describe any server or account.

**Acceptance criteria.**
- No new manifest permission. The folder access is via the Storage Access Framework only.
- Work is idempotent: a duplicate run on the same day overwrites that day's file.
- `./gradlew assembleDebug testDebugUnitTest lint` passes; `docs/store/data-safety.md` is updated if the test from #100 requires it.

**Tests.**
- Unit tests for the retention function (3, 4, 5 and 10 files; files with other names are never selected; same-day name).
- Worker test with fake folder and export: success writes, trims and records the time; revoked permission and write failure end with a sanitized report and no throw.
- ViewModel test: free user gets the Pro card; losing Pro cancels the job.
- Telemetry golden file updated if events are added.

**Do not touch.** Backup file format, restore logic, Room schema, billing and product ids, the manifest permissions list, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 5. Trends: compare with the previous period (Pro)

**Problem.** Trends shows bars for 7 days and, for Pro, longer ranges and Patterns. A parent's real question is "is this week different from last week?" (growth spurt, regression, illness). Today they must compare by eye. This is a small, honest Pro feature that makes the Trends tab worth opening again.

**Exact behaviour.**
- On the Trends screen, for the selected range (7, 14 or 30 days; Pro ranges as they exist), show a "Compared with the previous <N> days" card with, per baby: average feeds per day, average milk volume per day, average sleep per day, average diapers per day, each with a signed difference ("+0.6 feeds a day", "-45 min of sleep a day").
- Only complete days count. Days with no entries at all are excluded from both averages. If either period has fewer than 3 such days, show "Not enough days to compare yet." instead of numbers.
- Differences smaller than a rounding step show "No change". No percentages, colour-only good/bad judgement or medical wording; use neutral colours and add "This is a record of what you logged, not medical advice." only if the existing Trends copy already carries that line.
- Free users see a locked teaser with the Pro card on tap, same pattern as the Patterns teaser. The window maths uses the baby's local zone and handles DST days.

**Acceptance criteria.**
- The comparison is a pure function in `domain/` using the existing totals engine, so Trends and Today agree.
- Every row is one merged TalkBack group with the sentence read in full. Works at font scale 2.0.
- `./gradlew assembleDebug testDebugUnitTest lint` passes. `CopyRulesTest` passes for new strings.

**Tests.**
- Unit tests: identical periods, previous period empty, fewer than 3 days, DST change inside a period, volume in ml and oz, rounding boundaries, soft-deleted entries ignored.
- ViewModel test: free user gets the teaser state; Pro gets the card.
- Compose test for the card and the locked teaser.

**Do not touch.** Totals engine rules (call only), Patterns engine, Room schema, billing, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 6. Optional app lock (device screen lock or biometrics)

**Problem.** Baby logs include names, birth dates and notes. A parent who hands their phone to a relative or a child may not want Dozelog open to everyone. Parents also ask this in reviews. The platform already provides the lock, so this costs nothing to run.

**Exact behaviour.**
- Settings gets an "App lock" switch, off by default. Turning it on asks the user to authenticate once with `BiometricPrompt` using `BIOMETRIC_WEAK or DEVICE_CREDENTIAL`. If the device has no screen lock or biometrics set up, the switch stays off and explains "Set a screen lock in your phone settings first."
- When on, the app shows a lock screen on cold start and when returning after more than 1 minute in the background. The lock screen shows only the app name and an "Unlock" button. No baby names, no data, and the activity sets `FLAG_SECURE` while locked so the recents thumbnail is blank.
- Cancel or failure keeps the screen locked and can be retried. Three quick failures show the system fallback; the app never locks the user out permanently and never offers "forgot PIN" (the device credential is the fallback).
- The lock never blocks timer notification actions, Quick Settings tiles or boot-time timer restore: they only start or stop timers and show no baby data. The home-screen widget shows data, so when App lock is on, the widget shows "Locked. Open Dozelog." instead of totals. This is stated under the switch.
- Free for everyone. Backup, restore and Delete all data stay behind the lock like the rest of the app.
- The setting is in the settings DataStore. It is not part of the backup file and is reset by Delete all data.

**Acceptance criteria.**
- The lock decision (when to lock after background time, clock moving backwards) is a pure function in `domain/`.
- A running timer keeps running while locked and still shows in its notification.
- No new manifest permission (the biometric library declares none that need a data-safety change). `docs/store/data-safety.md` and its test still pass.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests for the lock policy: cold start, 59 s, 61 s and 10 min in the background, clock moved backwards, setting off.
- ViewModel test with a fake authenticator: success unlocks, cancel stays locked, "no screen lock" keeps the switch off, enabling requires one successful authentication.
- Widget state mapper test: lock on gives the locked state; lock off is unchanged.
- Compose test: the lock screen shows no baby name; Unlock is at least 48dp at font scale 2.0.

**Do not touch.** Timer engine and receivers, tile services (only read the setting where stated), Room schema, backup format, billing, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

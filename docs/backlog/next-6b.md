# Backlog: next 6 build issues (next-6b)

Written from the code on `main` (up to PR #92). It does not repeat `next-6.md` or `next-6a.md`, or anything they shipped (backup and restore, CSV, PDF, share summary, widget, tiles, feed reminder, history filters, delete-all-data, timer crash safety, I/O crash safety, accessibility, first-run polish, DST and DAO tests, large-text polish, Play listing text).

Ordered by expected impact on crash safety, retention, Pro conversion and store readiness.

Notes for whoever files these:
- Before filing, compare with the current open and closed issue lists and drop any duplicate.
- Wording rule for all copy: the only data message is that your data is stored on your device. Never say the app works without internet.
- Every spec ends with the repo check `./gradlew assembleDebug testDebugUnitTest lint`, with the result summary pasted in the PR body.
- Flagged: spec 1 and spec 5 may add events to the telemetry allowlist (update the golden file; boundary tests must still pass). None changes billing, product ids, the Room schema, the backup format or `versionCode`/`versionName`. Spec 1 adds one DataStore key (not part of the backup).
- Each issue is one branch `issue-<number>`, one PR to `main`, no stacking.

---

## 1. Backup nudge: remind people to save a backup file

**Problem.** Data lives only on the device, with Android Auto Backup off. A lost, broken or replaced phone means every log is gone, and the first one-star review will say so. Backup exists in Settings, but nothing tells a parent to use it.

**Exact behaviour.**
- Store the time of the last successful backup and the time a nudge was last dismissed in the settings DataStore (two new keys; not part of the backup file).
- Show a dismissible card on Today when all are true: at least 20 non-deleted entries exist, no backup was made in the last 30 days (or ever), and the card was not dismissed in the last 14 days.
- Card text: "Your data is stored on your device. Save a backup file so you don't lose it." Actions: "Back up now" (opens the existing backup flow) and "Not now".
- A successful backup (existing flow) records the time and hides the card. Settings shows "Last backup: <date>" under the backup row, or "No backup yet".
- The card is never shown on the Setup screen, over a running timer card, or in the first 3 days after install.
- Free for everyone. No Pro gate.

**Acceptance criteria.**
- The decision is a pure function in `domain/` taking entry count, install time, last backup, last dismissal and now.
- Restoring a backup counts as a backup for this purpose.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests for the policy: below 20 entries, exactly 20, 29 and 31 days since backup, dismissed 13 and 15 days ago, first 3 days, clock moved backwards.
- ViewModel test: Back up now routes to the backup flow; success hides the card.
- If events such as `backup_nudge_shown` or `backup_nudge_tapped` are added, update the allowlist golden file.

**Do not touch.** Backup file format and `BackupRepository` logic (only call it and read its success result), Room schema, billing, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 2. Crash safety: widget, feed reminder worker, purge job and app start

**Problem.** Earlier crash-safety work covered totals, formatters, timers and file I/O. Code that runs without a screen is still unreviewed: the home-screen widget update, the feed reminder scheduler and worker, `PurgeJob`, `DozelogApp` start-up (ads, billing and telemetry init) and the Quick Settings tile callbacks. A throw there is a background crash that the parent sees as "Dozelog keeps stopping" at 3 a.m.

**Exact behaviour.**
- Review each entry point listed above. Each must catch exceptions (never swallow `CancellationException`), report a sanitized non-fatal through the existing telemetry wrapper, and finish cleanly.
- Widget: a missing or archived baby, an empty database, a failed Room read and a removed widget id render the empty widget state, not a crash.
- Feed reminder: a baby deleted after scheduling, a disabled setting, a denied notification permission and a duplicate work run end with no notification and no exception.
- `PurgeJob`: a failure is reported once and retried at the next run; it never deletes partially outside retention rules.
- Start-up: a failure in ads consent, billing connect or Remote Config fetch never blocks `Application.onCreate` or the first screen.
- No baby names, notes, amounts or file paths in reports (use `SanitizedThrowable`).
- No visible change in the normal path.

**Acceptance criteria.**
- None of the cases above can throw out of the entry points.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit or Robolectric tests with fake repositories that throw: widget state mapper, reminder worker, purge job.
- Start-up test with failing ads and billing fakes: init completes, telemetry receives one sanitized non-fatal each.
- Boundary test that reported throwables carry no free text.

**Do not touch.** Timer receivers (covered earlier), the crash sanitizer's rules (only call it), Room schema, billing logic, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 3. Pro screen and prompts list what Pro really includes now

**Problem.** The Pro screen lists Trends, more than 2 babies and ad removal. Since then Pro has gained a PDF report, CSV export, the home-screen widget, Quick Settings tiles, the 7-day share, all-time note search and custom feed reminder intervals. The conversion page undersells them, and two prompt strings mention only some of them.

**Exact behaviour.**
- Update the `pro_feature_*` lines on `ProScreen` (and the "You have Pro" list) so each Pro-gated feature that exists in code appears once, in this order: PDF report, CSV export, Trends beyond 7 days, widget and tiles, more than 2 babies, 7-day share and all-time search, custom feed reminder intervals, no ads. Keep the line "Your data is stored on your device."
- Group them under three short headings at most, so the list does not run past one screen at font scale 1.3 (it scrolls at 2.0).
- Make `pro_prompt_sheet_title` and the `pro_benefit_*` strings consistent with the same list. No price text in strings; the price stays on the Play button.
- One-time purchase wording stays as it is. No countdowns, no fake discounts, no claims about future features.

**Acceptance criteria.**
- Every listed feature maps to a gate that exists in code. Add a test table in the PR body mapping line to gate.
- `CopyRulesTest` and `NoHardcodedPriceTest` still pass.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- A unit test that lists the feature-line string ids and fails if any contains "placeholder", "TODO" or "internet".
- A Compose test that the Pro screen shows every line and that the buy button is still reachable by scrolling at font scale 2.0.

**Do not touch.** `billing/` code, product ids, entitlement logic, ads logic, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 4. Release build readiness: R8 keep rules and a release smoke checklist

**Problem.** Release builds use `isMinifyEnabled = true` and `isShrinkResources = true`, but CI runs `assembleDebug`. A missing keep rule for Room, Hilt, WorkManager, the widget, the `TileService` classes, Play Billing or the Firebase libraries only shows up as a crash in the store build. That is the most expensive kind of crash to find.

**Exact behaviour.**
- Run `./gradlew assembleRelease` (unsigned is fine) and fix any R8 warning or missing-class error with the smallest keep rule, each with a one-line comment saying why.
- Review `app/proguard-rules.pro` against everything that is reached by name: manifest components (activity, receivers, services, tiles, widget provider, `FileProvider`), Room entities and converters, Hilt-generated code, `WorkManager` workers and the Crashlytics mapping file.
- Keep rules must not turn off obfuscation globally and must not keep whole packages unless a comment says why.
- Add `docs/store/release-checklist.md`: a short manual smoke list for a release build on a real device or emulator (first run, log each type, timer start and stop after killing the app, backup and restore, widget add, Pro screen opens, no ads shown for a Pro tester). Do not describe any server or account.
- No change to app behaviour.

**Acceptance criteria.**
- `./gradlew assembleRelease` succeeds with no new R8 warnings left unexplained.
- The built release manifest still contains the Ad ID permission (never `tools:node="remove"`).
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.** A JVM unit test that reads `proguard-rules.pro` and the manifest and fails if a component class named in the manifest is neither kept nor safe to rename (annotation-based or generated), and a test that the manifest has no `tools:node="remove"` for the Ad ID permission.

**Do not touch.** App source behaviour, Room schema, billing, `versionCode`/`versionName`, signing config, `.github/workflows` (a CI release job is out of scope; propose it in the PR body instead), secrets. One PR, no stacking.

---

## 5. Getting started checklist on Today (first 7 days)

**Problem.** Day-1 and day-7 retention depend on a parent reaching the "I logged it in two taps" moment, then returning. After Setup, Today shows tiles but no guidance on the features that make the app sticky: timers from the notification shade, undo, the feed reminder and the widget.

**Exact behaviour.**
- For the first 7 days after Setup, Today shows a collapsible "Getting started" card with up to four steps, each ticking itself off from real actions: "Log your first feed", "Try a sleep timer", "Turn on the feed reminder" (opens the reminder setting), "Add the widget" (Pro: opens the Pro card instead for free users; shown last).
- Each step is one line with a single tap target of at least 48dp. The card has a "Hide" action that removes it for good.
- It disappears when all steps are done, after 7 days, or when hidden. It never shows while a timer is running, and never overlaps the Undo snackbar.
- State is kept in the settings DataStore (done flags and hidden flag). It is derived from existing data where possible (for example "first feed" = any non-deleted feed entry), so a restore or an upgrade ticks the right steps.
- Telemetry: at most one event, `onboarding_checklist_hidden`, with no parameters other than the number of completed steps. Update the allowlist golden file.

**Acceptance criteria.**
- The step logic is a pure function in `domain/`. The card does not change the Room schema.
- Works at font scale 2.0 and with TalkBack (card is one merged semantic group with an expand action; each step has a state description "done" or "not done").
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit tests: day 0, day 6, day 8, all steps done, hidden, existing user after upgrade with data, free vs Pro for the widget step.
- Compose test: ticking from an action, Hide removes the card, no card with a running timer.
- Telemetry allowlist and boundary tests still pass; `CopyRulesTest` passes for the new strings.

**Do not touch.** Timer engine, Room schema, billing, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 6. Store readiness: permissions and data-safety consistency test

**Problem.** `docs/store/data-safety.md` documents what the app declares to Google Play. Every later feature (tiles, widget, reminders, notifications, FileProvider sharing) can add a permission, a service or a library that silently makes that document wrong. A wrong Data safety form is a policy rejection risk and a trust problem.

**Exact behaviour.**
- Add a JVM unit test that parses the merged-source `AndroidManifest.xml` and `docs/store/data-safety.md` and checks: every `<uses-permission>` in the app manifest is listed in the doc with a one-line reason; no permission is listed in the doc that the manifest does not declare; there is no `INTERNET`-independent claim anywhere in the doc (the "works without internet" wording rule).
- The test also asserts the Ad ID permission is present and not removed, that the manifest has no `allowBackup="true"`, and that exported components are limited to the launcher activity, the widget provider, the two tile services (with the `BIND_QUICK_SETTINGS_TILE` permission) and boot or timer receivers that need it.
- Update `docs/store/data-safety.md` only where the test finds a real mismatch with the current manifest, and note each correction in the PR body.
- Add a short "When you add a permission" section to `docs/store/data-safety.md` that says to update the doc and the test in the same PR.
- Do not change any permission, component or the Ad ID setting.

**Acceptance criteria.**
- The test fails when a new permission is added without a doc line (show this once locally and describe it in the PR body).
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.** The deliverable is the test plus doc fixes. Include a negative case using small fixture strings, so the parser itself is tested.

**Do not touch.** The manifest itself (report mismatches in the PR body instead of changing permissions), Ad ID and Firebase setup, Room schema, billing, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

# Backlog: next 6 build issues

Ordered by expected impact on installs, retention and Pro conversion. Written from the code on `main` (Today, quick-log, timers, History, Trends, Growth, Babies, Pro prompts, ads, telemetry) and the merged PRs up to #39.

Notes for whoever files these:
- The repo check in every spec is `./gradlew assembleDebug testDebugUnitTest lint`.
- Open issues could not be listed when this was written. Before filing, compare each spec against the open issue list and drop any that already exist.
- Specs 1 and 3 add Pro-gated features. They use the existing `Entitlements` / `ProGate`, and change no billing code, products or prices.
- Flagged items: spec 2 touches the telemetry allowlist (golden file, no baby data). No spec changes the Room schema, the backup format, billing or security.
- Wording rule for all copy: the only data message is that data is stored on the device. Never say the app works without internet.

---

## 1. PDF report for a doctor visit (Pro)

**Problem.** Pro copy (`pro_prompt_sheet_title`, `pro_benefit_pdf`, Growth/second-baby/trends cards) promises a PDF report, but no report exists. Buyers who expect it will refund or leave bad reviews. It is also the strongest Pro conversion hook for parents.

**Exact behaviour.**
- History and Growth get a "Share report" action. Free users who tap it see the existing Pro prompt. Pro users get a share sheet.
- Report covers the current baby over a chosen range (7 / 30 days, chosen in a small dialog): per-day totals for feeds, sleep and diapers (reuse `TotalsEngine`), then the growth measurements in the user's preferred units.
- Built on device with `android.graphics.pdf.PdfDocument`, written to the app cache and shared through a `FileProvider` content URI. No network and no new permissions.
- Baby name and the dates in the report are shown in the PDF only. They must never go into telemetry.
- Empty range: show a message and create no file.

**Acceptance criteria.**
- Pro user can generate and share a PDF for 7 and 30 days; free user is routed to the Pro prompt and no file is created.
- Units in the PDF match the Settings units; times use the user's 12h/24h format.
- `./gradlew assembleDebug testDebugUnitTest lint` passes and the result summary is in the PR body.

**Tests.**
- Unit: report model builder (pure Kotlin, no PDF) for an empty range, one day, a DST-change day, and metric vs imperial growth rows.
- Unit: free user gets no file and a Pro-prompt event.
- Telemetry allowlist test still passes; any new event name is added to `telemetry-allowlist.json` with no baby data in params.

**Do not touch.** Billing code, product ids or prices, Room schema, backup format, `versionCode`/`versionName`, `.github/workflows`.

---

## 2. Crash-safety: harden the DB and timer paths against corrupt or unexpected state

**Problem.** Timers survive process death and Today/History/Trends read Room flows directly. A malformed row, an end time before a start time, or a timer restored after a clock change could crash on launch, and crash loops are the fastest way to lose installs and ratings. There are no tests that feed bad data into the screens' view models.

**Exact behaviour.**
- Audit these paths: `TimerEngine` restore, `TimerRestoreReceiver`, `TotalsEngine`, `DayTimeline`, and the History/Trends/Growth view models.
- Handle these cases without throwing: entry with end < start (treat as zero length, show no negative duration); timer whose start is in the future after a clock or time-zone change (clamp elapsed to 0); amounts that are null, zero or very large; a baby with no entries.
- A failure while loading a screen's flow shows the existing error or empty state and records one non-fatal via `Telemetry` (sanitised, through the existing `FatalCrashSanitizer` / `SanitizedThrowable` path). The app never closes.
- No UI redesign and no change to data written to the database.

**Acceptance criteria.**
- Each listed case has a test and no longer throws.
- No negative or `NaN` values reach any formatter (`DurationFormat`, `TimerFormat`, `UnitFormat`).
- `./gradlew assembleDebug testDebugUnitTest lint` passes; result summary in the PR body.

**Tests.**
- `TimerEngineTest` / `TimerRestoreReceiverTest`: future start, end before start, restore with no running timer.
- `TotalsEngineTest`: negative-duration and zero-amount entries.
- ViewModel tests: a throwing repository flow yields the error state, not an exception.
- Telemetry tests: the non-fatal passes the allowlist and boundary tests (flagged: touches `telemetry-allowlist.json` only if a new event is needed; prefer reusing an existing one).

**Do not touch.** Room schema and migrations, backup format, billing, `Entities.kt` columns, `versionCode`/`versionName`, `.github/workflows`.

---

## 3. Home-screen widget and Quick Settings tiles (Pro)

**Problem.** `pro_benefit_widgets` promises a "Home-screen widget and Quick Settings tiles", but none ship. Logging a feed at 3 a.m. takes too many taps (unlock, open app, tap tile). A one-tap surface is the biggest retention lever for a night-time tracker, and a visible Pro benefit.

**Exact behaviour.**
- Glance app widget (small, 2x1): shows "Last feed X ago" and "Last diaper X ago" for the current baby, plus start-or-stop buttons for the breast and sleep timers that go through the existing timer actions (`TimerActionReceiver`).
- Pro-gated: a free user who adds the widget sees one "Get Pro" tile that opens the Pro screen. No stale data is shown.
- Quick Settings tile for sleep start/stop with the same gating.
- Widget refreshes when entries or timers change and at most once a minute for the "ago" text. No foreground service.
- Respects the night theme and shows no baby name on the lock screen when the widget is placed there (show "Baby" instead).

**Acceptance criteria.**
- Widget and tile appear in the picker. Tapping start/stop changes the running timer exactly as the in-app button does.
- Free vs Pro rendering is covered by tests; the widget never shows data to a non-Pro user.
- `./gradlew assembleDebug testDebugUnitTest lint` passes; result summary in the PR body.

**Tests.**
- Unit: widget state mapper (Pro vs free, no entries, running timer, "ago" formatting via existing `DurationFormat`).
- Unit: tile toggle calls the same timer repository entry point as the app (fake repo).
- Manifest test following `ManifestTimerTest` (components exported only as required).

**Do not touch.** Billing, Room schema, backup format, the timer notification channels, `versionCode`/`versionName`, `.github/workflows`. Adding the Glance dependency goes through `gradle/libs.versions.toml` only.

---

## 4. Quick-log polish: repeat last entry and recent-amount chips

**Problem.** Most feeds and diapers repeat the previous entry. Today each one needs a sheet, an amount keypad and a confirm. Fewer taps per log means more daily logging and higher retention, and it is free for everyone.

**Exact behaviour.**
- Bottle sheet: show up to 3 chips of the most recent distinct amounts for this baby, in the preferred unit. Tapping one fills the amount and leaves the keypad as the fallback.
- Today timeline: long-press an entry offers "Log again", which writes a new entry with the same type and details, started now, then shows the existing Undo snackbar.
- Chips use only data already on the device. Nothing is sent anywhere.

**Acceptance criteria.**
- With no history, no chips appear and the sheet behaves as today.
- "Log again" creates exactly one entry and Undo removes it.
- `./gradlew assembleDebug testDebugUnitTest lint` passes; result summary in the PR body.

**Tests.**
- Unit: recent-amounts selection (distinct, newest first, max 3, per baby, unit conversion; excludes soft-deleted rows).
- `BottleAmountTest` and `UndoTest` extended for chip fill and "Log again" plus Undo.

**Do not touch.** Room schema, backup format, billing, telemetry allowlist (no new events), `versionCode`/`versionName`, `.github/workflows`.

---

## 5. Test coverage: Compose-level tests for Today, quick-log and Pro gating

**Problem.** The most-used screens and the Pro gates have view-model tests but few screen-level tests (only Setup, Growth, History, Trends and the toolbar have them). Gating regressions (a Pro feature leaking to free users, or free features getting locked) directly hurt trust and conversion, and nothing checks them end to end.

**Exact behaviour.** Tests only. No production code changes except test-visible semantics (`testTag`s) if a screen has no stable way to be found. Add Robolectric Compose tests for:
- Today: empty state, with entries, with a running timer card, baby switcher with 2 babies.
- Quick-log sheets (bottle, diaper, solids, note): save is disabled until valid, Undo appears after save.
- Pro gates: Trends 30/90/all-time ranges and the Babies free-limit sheet show the Pro prompt for free users and the content for Pro users.

**Acceptance criteria.**
- New tests are deterministic (fake clock, fake repositories, no network or sleeps) and run under `testDebugUnitTest`.
- Any `testTag` added changes nothing visible.
- `./gradlew assembleDebug testDebugUnitTest lint` passes; result summary in the PR body.

**Tests.** The deliverable is the tests above, reusing `TodayTestSupport`, `BabyTestSupport` and `ProPromptTestSupport`.

**Do not touch.** App behaviour, Room schema, billing code, backup format, `versionCode`/`versionName`, `.github/workflows`.

---

## 6. Doc and first-run polish: accurate README and a real Pro screen

**Problem.** The Pro screen still shows `pro_feature_1/2/3` ("Feature one (placeholder)"), which hurts conversion on the exact screen where purchases happen. The README also describes the template (Items list, `BackupRepository`, CSV export, backup events) that no longer exists in the code.

**Exact behaviour.**
- Replace the three placeholder strings with the real benefits already used in prompts: `pro_benefit_trends`, `pro_benefit_pdf`, `pro_benefit_widgets`. Spec 1 and spec 3 should land before this ships, or the PDF and widget lines must be labelled "coming soon".
- Remove the three unused placeholder strings from `values/strings.xml`.
- Rewrite the README "What's in the app", "Backup" and "Analytics" sections to describe what is in the code: Today, quick-log, timers, History, Trends, Growth, Babies, Pro, ads, telemetry. Remove the Backup section (no such feature exists) and the stale event list.
- Do not add any price text (see `NoHardcodedPriceTest`).

**Acceptance criteria.**
- The Pro screen lists three real benefits, with no "placeholder" text anywhere in `strings.xml` or the README.
- README matches the repo (no `BackupRepository`, no Items or CSV mentions).
- `CopyRulesTest` and `LocaleTermsTest` pass for the new copy, including the en-AU/GB/IE/NZ strings files.
- `./gradlew assembleDebug testDebugUnitTest lint` passes; result summary in the PR body.

**Tests.**
- Extend `CopyRulesTest` so no string value contains "placeholder".
- Existing contrast and layout tests must still pass.

**Do not touch.** Billing code, prices, products, Room schema, backup format (none exists), `versionCode`/`versionName`, `.github/workflows`.

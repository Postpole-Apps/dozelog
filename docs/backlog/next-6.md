# Backlog: next 6 build issues

Written from the code on `main` (up to PR #57) and the README. This replaces the earlier `next-6.md`, whose items (PDF report, crash-safety, quick-log polish, README) have shipped. Widget/Quick Settings, CSV and daily summary specs live in `next-6a.md` or in open issues and are not repeated here.

Notes for whoever files these:
- Open issues #32, #34, #46, #50 and #53 could not be read when this was written. Before filing, compare each spec with the open and closed lists and drop any duplicate.
- Wording rule for all copy: the only data message is that your data is stored on your device. Never say the app works without internet.
- Every spec ends with the repo check `./gradlew assembleDebug testDebugUnitTest lint`, with the result summary pasted in the PR body.
- Flagged: spec 5 may touch `app/build.gradle.kts` and `gradle/libs.versions.toml`, only if a Compose test dependency is missing. No spec changes billing or the Room schema. Spec 1 defines backup format version 1 because it does not exist in code yet; specs 4 and 6 must not change it.

---

## 1. Backup to file and restore, with round-trip, corrupt-file and version safety tests

**Problem.** The README describes Settings > Back up to file / Restore from backup file (versioned JSON, Storage Access Framework), but `main` has no `BackupRepository` and no backup or restore UI in `SettingsScreen`. Android Auto Backup is off (`allowBackup=false`), so a parent currently has no way to move or recover their log. Restore is high stakes: a bad file or a restore that stops halfway must never wipe or corrupt data.

**Exact behaviour.**
- Add `BackupRepository` and two Settings rows, "Back up to file" and "Restore from backup file", using `CreateDocument` / `OpenDocument` (no storage permissions).
- The backup is a versioned JSON file (format version 1) with babies, entries including soft-deleted rows, timers, growth rows and settings.
- Restore validates the whole file before it changes anything: JSON parses, the format version is known, required fields are present and counts are sane.
- A file that is invalid, truncated, empty or from a newer format version shows a clear error message and leaves existing data untouched.
- The restore runs in a single Room transaction and asks for confirmation first. If it fails part way, nothing changes.
- A successful restore shows how many babies and entries were restored. No baby names or amounts go into telemetry (use only events already in the allowlist; check `backup_created` vs `backup_exported` / `backup_imported`).

**Acceptance criteria.**
- Export then restore into an empty database gives identical babies, entries, timers, growth rows and settings.
- All four bad-file cases above show the error and keep existing data.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Robolectric round-trip test with every entry type, soft-deleted rows and two babies.
- Tests for empty, truncated, wrong-type JSON and newer-version files; assert the database is unchanged.
- A test that a failure injected mid-restore rolls back.
- Telemetry allowlist and boundary tests still pass.

**Do not touch.** Room schema, billing, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 2. Accessibility pass: TalkBack labels, touch targets, large text and contrast

**Problem.** Several interactive icons have `contentDescription = null` (for example in `FloatingToolbar`, `TimerFrame` pause/play, `QuickLogTiles`, `BabySwitcher`, `GrowthScreen` add button). Timeline and History rows are read as loose text, and large font scale is untested. Unlabelled controls get poor reviews from TalkBack users and fail Play's accessibility checks.

**Exact behaviour.**
- Every icon that is the only content of a clickable control gets a string-resource content description. Purely decorative icons next to text stay `null` and are marked decorative.
- Today tiles, History rows and Growth rows are merged into one TalkBack item that reads, for example, "Bottle, 120 ml, 2:15 pm", with an "Edit" or "Delete" custom action where the row has swipe or long-press actions (Undo and Log again included).
- Pause/play and timer controls announce state ("Pause timer", "Resume timer").
- All touch targets are at least 48 dp.
- Layouts stay usable at font scale 2.0 (no clipped primary buttons, no overlapping text) in Today, quick-log sheets, timers and Pro.
- Text and icon contrast meets 4.5:1 for the light and dark Night Petrol themes.
- New strings go in `values/strings.xml` and follow the copy rules tests.

**Acceptance criteria.**
- No clickable icon-only control is left without a description.
- Screens render without clipping at font scale 2.0.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- Unit test that formats the row semantics descriptions (pure Kotlin, units follow the user's settings).
- A Robolectric Compose test per screen that checks labelled nodes exist.
- `CopyRulesTest` and `LocaleTermsTest` still pass for the new strings.

**Do not touch.** Visual redesign, theme colours beyond contrast fixes, billing, Room schema, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 3. Store readiness: Play listing text, data-safety notes and content rating answers

**Problem.** There are no store assets in the repo. `app_config.xml` still has placeholder privacy URL and support email, and the Data safety form is easy to get wrong given Firebase Analytics, Crashlytics, AdMob/UMP and the AD_ID permission.

**Exact behaviour.** Add `docs/store/listing.md` and `docs/store/data-safety.md` (docs only, no code):
- `listing.md`: app title (max 30 characters), short description (max 80), full description (max 4000), "What's new" for the first release, keywords, category and a screenshot shot list (Today, quick-log, timers, History, Trends, Growth, Pro) with the exact order and caption for each. Each text has its character count noted.
- Copy states that your data is stored on your device. It never claims the app works without internet, never gives medical advice and never promises a Pro price (use "see Play for price").
- `data-safety.md`: for each data type the app collects or shares (app interactions, crash logs, diagnostics, device or other IDs / Advertising ID, purchase history), whether it is collected or shared, whether it is optional, and the purpose. State that baby data (names, entries, measurements) is not sent anywhere, with a pointer to the telemetry boundary tests. Include the ads and UMP consent notes, the 18+ confirmation, and the content rating questionnaire answers.
- Add a "Before release" checklist: replace `privacy_policy_url` and `support_email` in `app_config.xml`, add `google-services.json`, upload mapping files.

**Acceptance criteria.**
- Two new markdown files only; every statement matches the code (AD_ID stays ON, GA4 and Crashlytics are used).
- Character limits are respected and counts are listed.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.** None (docs only). Reviewer checks the data-safety table against `AndroidManifest.xml` and `telemetry-allowlist.json`.

**Do not touch.** Code, `app_config.xml` values (document the replacement only), the manifest permissions, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 4. Pro trigger: streaks and sleep/feed pattern insights

**Problem.** Pro prompts mainly fire from limits and cards. Parents get the most value from pattern answers ("when does the baby usually sleep?"), which is a natural, honest Pro moment and makes Trends more than bars.

**Exact behaviour.**
- A new "Patterns" card at the bottom of Trends, using the existing per-day data. Free users see a one-line teaser with the existing Pro card. Pro users see:
  - average longest sleep stretch per night,
  - average time between feeds,
  - typical first-feed and bedtime window (median of the last 14 days).
- Needs at least 3 days of data; otherwise it shows "Keep logging to see patterns" and no Pro prompt.
- Pure computation in `domain/` (a new `PatternsEngine`), reusing `TotalsEngine` day boundaries and the user's 12h/24h format. Zero or negative-length entries are ignored. No NaN or negative values reach the formatters.
- Reuses `Entitlements` / `ProGate` and the current Pro prompt policy. Adds one event `pattern_teaser_tap` (no baby data) to the telemetry allowlist only if the prompt flow needs it.

**Acceptance criteria.**
- Free users see the teaser and never the numbers; Pro users see the numbers.
- Fewer than 3 days of data shows the empty message.
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- `PatternsEngineTest`: empty data, 2 days, 14 days, a DST-change day, overlapping entries, a sleep that crosses midnight.
- ViewModel test: free vs Pro state.
- Telemetry allowlist and boundary tests (flagged if the new event is added).

**Do not touch.** Billing code, product ids and prices, Room schema, backup format, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 5. Test coverage: Compose UI tests for Today, quick-log, timers and Pro gating

**Problem.** The 95 test files cover domain logic and view models. About ten Compose test files exist (for example `ProPromptUiTest`, `TimerScreenLayoutTest`, `GrowthScreenTest`, `HistoryScreenTest`, `SetupScreenTest`, `QuickLogDiaperTest`, `TrendsScreenTest`, `FloatingToolbarTest`), but they are narrow. Gaps remain, so some UI behaviour is untested: sheets can open with the wrong state, Undo can be missing and Pro-gated actions can be reachable by free users without any test failing.

**Exact behaviour.**
- Add Robolectric-backed Compose tests (`createComposeRule`, no device needed) under `app/src/test`, using fake repositories and a fake `Entitlements`.
- Cover: Today with empty and filled data; opening the bottle, diaper, solids and note sheets and saving; the Undo snackbar after save and after delete; History long-press "log again"; the free-limit sheet when adding a third baby; a Pro-gated action for free vs Pro users (prompt vs action); timer card start, pause and stop.
- Reuse the existing setup: `createComposeRule` with Robolectric, and `ui-test-junit4` / `ui-test-manifest` are already in `gradle/libs.versions.toml` and `app/build.gradle.kts`. Follow the pattern of `ProPromptUiTest`. Before writing a test, check the existing files above and extend them rather than duplicating cases (the diaper sheet and History screen are already partly covered). Change the build files only if something is missing. No production code changes except `testTag`s or `Modifier.semantics` where a node cannot be found otherwise.
- Tests are deterministic (no sleeps; use the test clock and idling).

**Acceptance criteria.**
- At least 10 new UI tests, all passing on CI with `./gradlew assembleDebug testDebugUnitTest lint` and no flakiness over 3 runs.
- The Robolectric android-all jar cache still works on CI.

**Tests.** The deliverable is the tests themselves. Existing tests keep passing.

**Do not touch.** Behaviour of any screen, billing, Room schema, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

---

## 6. First-run and empty-state polish: Setup, 18+ gate and permission rationale

**Problem.** New parents decide in the first minute. The notification permission (needed for timers and feed reminders) is asked for without much context, the 18+ confirmation and Setup have only a thin `SetupScreenTest` beside the view-model tests, and a denied permission leaves reminders silently off.

**Exact behaviour.**
- Ask for notification permission only at the moment it is needed (first timer start or first feed reminder turned on), with one short rationale line first. Use `NotificationPermissionPolicy` and do not ask again after the user has denied twice. Do not ask at launch.
- If permission is denied, the timer still runs in the app; the reminder setting shows "Notifications are off" with an "Open settings" action.
- Setup screen: keeps the 18+ confirmation, shows the baby-name field with a clear "optional" label and a one-line message that your data is stored on your device.
- Each empty state (Today, History, Trends, Growth) has one sentence and one action button that opens the matching quick-log sheet.

**Acceptance criteria.**
- No permission dialog at first launch; denied state is visible and recoverable from Settings.
- All new copy is in `strings.xml` and passes `CopyRulesTest` (no offline claims).
- `./gradlew assembleDebug testDebugUnitTest lint` passes.

**Tests.**
- `NotificationPermissionPolicy` unit tests: first ask, one denial, two denials, granted.
- ViewModel tests for the denied state on timers and reminders.
- Setup view-model test: cannot continue without the 18+ confirmation.
- Copy-rule tests for the new strings.

**Do not touch.** Billing, Room schema, backup format, telemetry allowlist, `versionCode`/`versionName`, `.github/workflows`, secrets. One PR, no stacking.

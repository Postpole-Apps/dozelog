# Dozelog backlog: next 6 build issues (next-6a)

Ordered by expected impact on installs, retention and Pro conversion. Each spec is sized for one issue, one branch `issue-<number>`, one PR to `main`.

**Basis:** the code on `main` at 9ca376d and the merged work so far (Room schema v1, telemetry, ads scaffold, Pro prompts, Setup and Babies, Today and quick log, timers, crash sanitizing, History, Trends, Growth log). Items already shipped are skipped.

**Caveat:** the issue tracker was not readable when this doc was written. Before starting any item, check that no open issue already covers it, and close or merge the spec if one does.

**Flagged items:** none of the six touches a Room migration, the backup format, billing or security. Item 2 adds a user-triggered file export, which is not a backup format. It reads the existing tables only.

**Gradle check used in every spec:** `./gradlew assembleDebug testDebugUnitTest lint`, run from the repo root. Paste the result summary in the PR body.

---

## 1. Real Pro feature list and Pro screen copy

**Problem.** `ProScreen` still shows the template's placeholder bullets (`pro_feature_1..3`, with the comment "replace per app"). The Pro screen is the conversion page, and it does not say what Pro unlocks in Dozelog. The things that are actually gated today (more than 2 babies, Trends ranges longer than 7 days, Pro rest point, ad removal) are not listed.

**Exact behaviour.**
- Replace the three placeholder strings with a list built from what is really gated, in this order: Trends beyond 7 days, more than 2 babies, no ads, and any item 2 or 3 below if it has shipped by then.
- Each line is one short sentence in `strings.xml`. Do not hardcode prices; the price stays on the buy button from Play.
- Add one line saying the data stays stored on your device. Never claim the app works without internet.
- Pro owners see the same list under "You have Pro".

**Acceptance criteria.**
- No `pro_feature_*` placeholder text is left in `strings.xml` or `ProScreen`.
- Every listed feature maps to a gate that exists in code.
- `CopyRulesTest` and `NoHardcodedPriceTest` still pass.
- `./gradlew assembleDebug testDebugUnitTest lint` is green.

**Tests.** Add a unit test that fails if a `pro_feature_*` string contains "placeholder", "TODO" or "internet". Keep the existing copy-rule tests green.

**Do not touch.** Billing code (`billing/`), product ids, `versionCode`/`versionName`, `.github/workflows`, secrets.

---

## 2. Export history as CSV and share it (Pro)

**Problem.** Parents want to show a pediatrician or a partner what happened. Nothing leaves the device today. A clear export is the strongest Pro reason after Trends, and it works as a retention hook.

**Exact behaviour.**
- Settings gets an "Export data" row. Free users who tap it see the existing Pro gate (`ProGate`); Pro users continue.
- The user picks a baby (default: the current baby) and a range: last 7 days, last 30 days, all.
- The app writes one CSV to the app cache directory: one row per non-deleted entry, with columns `date, time, baby, type, detail, amount, unit, note`. Amounts use the user's preferred units. Dates and times use the device locale and 12/24h setting. Values that start with `=`, `+`, `-` or `@` are prefixed with `'` to avoid spreadsheet formula injection.
- The file is shared with a `FileProvider` URI through `ACTION_SEND`. Nothing is uploaded by the app. The file is deleted from cache the next time Export opens.
- Empty range: show "Nothing to export for this range" and do not create a file.
- Telemetry: one allowlisted event, `export_shared`, with a range parameter only. No baby data in any event.

**Acceptance criteria.**
- Free users cannot export. Pro users can.
- The CSV opens correctly in a spreadsheet, including notes with commas, quotes and newlines.
- Soft-deleted entries are never exported.
- The golden telemetry allowlist test is updated for the new event and passes.
- `./gradlew assembleDebug testDebugUnitTest lint` is green.

**Tests.** Unit tests for the CSV writer: quoting, newlines, formula-injection prefix, unit conversion, locale time, soft-deleted rows excluded, empty range. A test that the free path never calls the writer.

**Do not touch.** Room schema and migrations, the backup/data-extraction rules, billing, `versionCode`/`versionName`, `.github/workflows`, secrets.

---

## 3. Daily and weekly summary share (free) with a Pro detailed version

**Problem.** A one-tap "share today" to a partner or caregiver is the most natural way to bring a second person to the app, which helps installs. It is not about leaving the device with a backup; it is a text message.

**Exact behaviour.**
- A "Share today" action on the Today screen (overflow or a text button in the totals card).
- It builds a plain-text summary for the current baby: feeds count and total amount, diaper counts, sleep total, last feed and last diaper time, in preferred units.
- It is sent with `ACTION_SEND` and `text/plain`. Nothing is stored or uploaded.
- Free: today only. Pro: also "Share last 7 days" with a per-day line.
- The summary ends with the app name only, with no promotional link.
- If there is nothing logged today, show "Nothing logged yet today" and do not open the share sheet.

**Acceptance criteria.**
- The text matches the totals shown on Today (same `TotalsEngine` source).
- Respects day boundaries and the user's time zone.
- The Pro option shows the Pro gate for free users.
- `./gradlew assembleDebug testDebugUnitTest lint` is green.

**Tests.** Unit tests for the summary formatter with fake entries: empty day, mixed units, timer entries that cross midnight, 12/24h time. A test that the 7-day option is gated.

**Do not touch.** `TotalsEngine` logic (only call it), Room, billing, `versionCode`/`versionName`, `.github/workflows`, secrets.

---

## 4. Crash safety: harden timer restore and entry writes

**Problem.** Timers survive process death through `TimerRestoreReceiver`, `TimerActionReceiver` and `TimerRepository`. These run from broadcasts, with no UI, and a failure here becomes a crash on a baby-care night. Missing notification permission, a deleted baby, a stale or double-tapped action, and boot-time restore are edge cases that need explicit coverage.

**Exact behaviour.**
- Review every receiver and the timer notifier for uncaught exceptions. Each must catch, report a sanitized non-fatal through the existing telemetry wrapper, and end cleanly.
- A timer whose baby has been deleted or archived is closed without writing an entry. The ongoing notification is cancelled.
- A Stop or Pause action for a timer that no longer exists is ignored (no crash, no phantom entry).
- Two Stop taps in a row create one entry only.
- If notification permission is denied, timers keep running and are still shown on Today. No exception is thrown.
- No user-visible behaviour changes in the normal path.

**Acceptance criteria.**
- None of the cases above can throw out of a receiver.
- No baby names, notes or amounts appear in non-fatal reports (see `SanitizedThrowable` and `FatalCrashSanitizer`).
- `./gradlew assembleDebug testDebugUnitTest lint` is green.

**Tests.** Unit tests in the timers and `TimerEngine` test areas: stop twice, stop unknown id, restore with a missing baby, restore after reboot, permission denied path through `NotificationPermissionPolicy`. A boundary test that reported throwables carry no free text.

**Do not touch.** Room schema, DAOs' public query shapes, the crash sanitizer's rules (only call it), `versionCode`/`versionName`, `.github/workflows`, secrets.

---

## 5. Reminders: "time since last feed" nudge

**Problem.** Parents log to answer "when did the baby last eat?" Today shows since chips, but only when the app is open. An optional reminder brings people back every day, which improves retention. It also gives Pro a natural extension (custom intervals).

**Exact behaviour.**
- Settings gets a "Feed reminder" row, off by default.
- When turned on, the app asks for notification permission using the existing `NotificationPermissionPolicy` flow. If denied, the switch stays off and a short message explains why.
- Free: a fixed interval of 3 hours after the last logged feed. Pro: choose 1.5, 2, 2.5, 3, 3.5 or 4 hours.
- When a feed is logged, any pending reminder is replaced with a new one for that baby. When a feed is deleted, the reminder is recomputed from the new last feed, or cancelled if there is none.
- Reminders use inexact `WorkManager` or `AlarmManager.setAndAllowWhileIdle`. Do not request exact-alarm permission.
- Notification text is generic: "Time to check on feeding". It never includes the baby's name or amounts, since it shows on the lock screen.
- Quiet hours: none in this issue. State this in the setting's hint if the interval can fire at night.

**Acceptance criteria.**
- Reminders survive a reboot and process death.
- Turning the setting off cancels all pending reminders.
- No new permission other than the existing notification permission.
- `./gradlew assembleDebug testDebugUnitTest lint` is green.

**Tests.** Unit tests for the scheduling policy: next time from last feed, replace on new feed, recompute on delete, no feed, disabled, Pro vs free interval choices. A test that the notification text contains no baby data.

**Do not touch.** Timer notification channels and code, Room schema, billing, `versionCode`/`versionName`, `.github/workflows`, secrets.

---

## 6. Test and polish pass: empty, error and large-text states

**Problem.** Several screens were built in separate issues. Each has an empty state or edge case, but they have not been checked together for large font scale, small screens, long baby names or notes, RTL layouts and TalkBack. The quick-log buttons are the heart of the app and are used one-handed at night, so these defects hurt reviews directly.

**Exact behaviour.**
- Check Today, quick-log sheets, History, Trends, Growth, Babies, Settings and Pro at font scale 1.3 and 2.0 and on a 360dp-wide screen. Fix clipped or overlapping text and controls with layout changes only.
- All tappable targets are at least 48dp.
- Every icon-only or chart element has a content description or is marked decorative. Charts expose a one-line text summary for TalkBack.
- Long baby names (up to the existing limit) and 500-character notes truncate with an ellipsis where space is tight, and show fully in detail or edit views.
- Review each `EmptyState` use: each says what to do next in one sentence.
- No change to business logic, data or copy rules.

**Acceptance criteria.**
- No clipped text or overlapping controls at font scale 2.0 on the screens above.
- Each icon-only control has a content description or is decorative.
- `./gradlew assembleDebug testDebugUnitTest lint` is green, and lint reports no new warnings.

**Tests.** Add Compose or Robolectric tests for the shared pieces (`EmptyState`, `MiniBarChart`, `FloatingToolbar`) that check content descriptions and minimum target size. List the screens and font scales checked in the PR body.

**Do not touch.** Data layer, Room, billing, ads logic, telemetry, `versionCode`/`versionName`, `.github/workflows`, secrets.

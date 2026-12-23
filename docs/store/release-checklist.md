# Release smoke checklist

Manual check of the **release** build (minified and shrunk with R8) before every upload to Play. CI only builds debug, so a missing keep rule shows up here first. Use a real device or an emulator with the release build installed (`./gradlew assembleRelease`, signed locally). Uninstall any debug build first.

Before installing:

- [ ] `./gradlew assembleRelease` succeeds, with no R8 warning left unexplained (no `missing_rules.txt` under `app/build/outputs/mapping/release/`).
- [ ] The merged release manifest still has `com.google.android.gms.permission.AD_ID` and no `tools:node="remove"` for it.

On the device:

- [ ] **First run.** A fresh install opens to setup, the baby is created and Today opens without a crash.
- [ ] **Log each type.** Log a feed, a bottle, a pump, a diaper, a sleep, a growth measurement and a note. Each one shows in History and on Today.
- [ ] **Timer after killing the app.** Start a sleep timer and a feed timer, swipe the app away from recents, wait a minute, then stop each one from the ongoing notification. The saved entry has the right duration. Restart the device with a timer running and check the notification comes back.
- [ ] **Backup and restore.** Use "Back up to file", clear the app data (or reinstall), then restore from that file. Babies, entries and settings match. Also create a CSV export and a PDF report and open them.
- [ ] **Widget and tiles.** Add the home-screen widget, check it shows the current state and that tapping it opens the app. Add the Quick Settings sleep and feed tiles and toggle them.
- [ ] **Pro screen.** Open the Pro screen. The price and the list of what Pro includes load, with no crash.
- [ ] **No ads for a Pro tester.** On a Play test account that owns Pro, open History, Trends and Growth and run an export. No banner or interstitial is shown.
- [ ] **Free install.** On a non-Pro install the consent form and ad slots behave as before.
- [ ] **Crash reports readable.** The release is uploaded with its `mapping.txt` so Crashlytics shows readable stack traces.

Wording for store text: your data is stored on your device. Do not add other claims about data or connectivity.

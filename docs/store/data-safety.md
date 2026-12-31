# Play Console: Data safety, ads, audience and content rating

Answers for the Data safety form and the App content pages, written from the code on `main`. Check the table against `app/src/main/AndroidManifest.xml` and `app/src/test/resources/telemetry-allowlist.json` before you submit. If the code changes (new SDK, new event, new permission), update this file in the same PR.

Wording rule for every store text: the only customer-facing data message is that your data is stored on your device. Never say the app works without internet.

## What the app does with data

- Baby data (baby names or nicknames, birth dates, entries, notes, measurements, timers, settings) is stored in Room and DataStore on the device. Android Auto Backup and device transfer are off (`allowBackup="false"` and `data_extraction_rules.xml`). The only copy is the file the user chooses to create with "Back up to file", CSV export or the PDF report, and shares themselves. Pro users can also turn on "Automatic backup": once a week WorkManager writes `dozelog-backup-YYYY-MM-DD.json` to a folder the user picks with the system folder picker (Storage Access Framework, no storage permission), keeps the newest 4 such files and never touches other files. Turning it off, losing Pro or "Delete all data" cancels the job and releases the folder permission. The folder may be synced by an app the user already uses; the app itself sends nothing. WorkManager's library merges `WAKE_LOCK` and `ACCESS_NETWORK_STATE` into the built manifest; the app's own manifest is unchanged.
- **Baby data is not sent anywhere.** Names, entries and measurements never reach Firebase, Crashlytics, AdMob, Play or any server of ours. How this is enforced:
  - `TelemetryBoundaryTest` fails the build if any file outside `telemetry/` and `ads/` imports Firebase Analytics, Crashlytics or the Mobile Ads SDK, or if `telemetry/` or `ads/` import `com.postpole.dozelog.data` (the database and repositories).
  - `TelemetryAllowlistTest` and `TelemetryParamValidationTest` check every event, parameter and value against `telemetry-allowlist.json`. There is no free-form event, parameter, crash key or log line, and no `setUserId`.
  - `CrashSanitizerTest`, `FatalCrashSanitizerTest` and `ExceptionMessageTest`: the original exception message is never sent, only a sanitized type and stack.
  - `AdRequestFactoryTest`: ad requests carry no content URL, keywords, custom targeting or app data.
  - `ManifestFlagsTest`: the analytics flags below stay set, and AD_ID stays declared.
  - `DeviceIdProvider` makes a random per-install id for database rows. It is stored only on the device and never goes to analytics.
- Optional app lock (Settings, off by default): the system `BiometricPrompt` with the device screen lock or biometrics. The app never sees or stores a fingerprint, face, PIN or password; it only learns that the system said yes. The on/off setting is in DataStore on the device, is not in the backup file and is cleared by "Delete all data". The app's own manifest is unchanged; the androidx.biometric library merges the normal `USE_BIOMETRIC` and `USE_FINGERPRINT` permissions into the built manifest. They are install-time permissions that collect and share nothing, so the Data safety answers do not change. While the lock screen shows, the window is `FLAG_SECURE`. Timer notification actions, Quick Settings tiles and the boot restore stay available; the home-screen widget shows "Locked. Open Dozelog." instead of baby data while the lock is on.
- No account, no login, no server of ours.

## Permissions declared in the manifest

One line per `<uses-permission>` in `app/src/main/AndroidManifest.xml`, in the form `` - `NAME`: reason ``. `ManifestDataSafetyTest` checks that this list and the manifest match exactly.

- `android.permission.INTERNET`: Firebase, Crashlytics, ads, consent and Play Billing talk to Google servers.
- `com.google.android.gms.permission.AD_ID`: Advertising ID for ads and Google Ads measurement; stays declared, never removed.
- `android.permission.POST_NOTIFICATIONS`: ongoing timer notification and feed reminders, asked in context on the first timer start.
- `android.permission.RECEIVE_BOOT_COMPLETED`: re-post running timers and reschedule feed reminders after a reboot or app update.

## When you add a permission

Update this file and `ManifestDataSafetyTest` in the same PR. Add a line to the permissions list above, check the Data safety table and the SDK table, and add any new exported component to the allowed list in the test. The test fails if the manifest and this list differ.

## SDKs that send data off the device

| SDK | What it is used for | Notes from the code |
|---|---|---|
| Google Analytics for Firebase (GA4) | App usage events and one user property | Only the events in `telemetry-allowlist.json`. Automatic screen reporting is off (`google_analytics_automatic_screen_reporting_enabled=false`). Default ad personalization signals are off (`google_analytics_default_allow_ad_personalization_signals=false`). Ad ID collection stays ON. GA4 also collects its standard automatic events (for example `first_open`, `session_start`) and device information. |
| Firebase Crashlytics | Crash and non-fatal reports | Four custom keys only: `screen`, `db_schema_version`, `entitlement`, `timer_running`. Breadcrumb lines come from a fixed list. |
| Firebase Remote Config | Ad frequency and content-rating settings | Downloads settings. Sends no app data. It uses the Firebase installation id. |
| Google Mobile Ads (AdMob) | Banner ads on History, Trends and Growth. An interstitial after a successful export. | Started only after the UMP flow says ads may be requested. Free plan only: ads are hidden with Pro. No ads on Today, timers or Setup. |
| User Messaging Platform (UMP) | Consent form and privacy options | Runs on the first activity resume of each process. |
| Google Play Billing | Pro and Remove ads purchases | Purchases are handled by Google Play. The app reads what the user owns. |
| Play In-App Review and In-App Update | Review prompt and update prompt | Google Play services features. |

Events sent to GA4 (from `telemetry-allowlist.json`): `ads_consent_result`, `app_open`, `backup_created`, `entry_saved`, `export_completed`, `export_shared`, `first_launch`, `free_limit_hit`, `onboarding_complete`, `pro_prompt_cta_tap`, `pro_prompt_dismissed`, `pro_prompt_shown`, `pro_screen_view`, `purchase`, `purchase_restored`, `purchase_started`, `remove_ads_paywall_view`, `remove_ads_purchase_fail`, `remove_ads_purchase_start`, `remove_ads_purchase_success`, `restore_completed`, `screen_view`. Parameters are fixed lists of screen names, limit names, product names (`pro`, `remove_ads`), file format (`csv`, `pdf`), export range, consent status, and unit choices (`units_volume`, `units_weight`). `entry_saved` and `backup_created` carry no parameters. The one user property is `entitlement`.

## Data safety form

Answer "Yes" to "Does your app collect or share any of the required user data types?". Data is encrypted in transit (Firebase and Google SDKs use HTTPS). There is no account, so there is no in-app way to request deletion of analytics data; baby data is deleted by deleting the baby in the app, clearing app storage or uninstalling.

Collected means sent off the device. Shared means transferred to a third party, other than a service provider acting on the app's behalf. Check the SDK rows against Google's current disclosure guides for the Firebase and Google Mobile Ads SDKs before submitting, because Google updates them (see "Sources" below).

| Play data type | Collected | Shared | Optional | Purpose | Where it comes from |
|---|---|---|---|---|---|
| App activity > App interactions | Yes | No | No. There is no in-app switch for analytics. | Analytics | GA4 events and screens listed above. Ads SDK also records ad interactions (see Device or other IDs). |
| App info and performance > Crash logs | Yes | No | No | Analytics (app stability) | Crashlytics crash and non-fatal reports. |
| App info and performance > Diagnostics | Yes | No | No | Analytics (app stability) | Crashlytics and the Ads SDK send diagnostics such as launch time, crashes and performance data. |
| Device or other IDs | Yes | Yes (with Google's ad services) | Ads: yes. The UMP form and the system Ad ID setting control it. Analytics IDs: no. | Analytics, Advertising or marketing | Advertising ID (AD_ID permission, stays ON), Firebase installation id and app instance id (GA4, Crashlytics, Remote Config). |
| Financial info > Purchase history | Yes | No | No | Analytics, App functionality | `purchase`, `purchase_started`, `purchase_restored` events carry only the product name (`pro` or `remove_ads`) and the screen that led to it. No price, amount or order id. Google Play handles the payment itself. |

Not collected, answer "No" for each: personal info (name, email, address, user ids, phone), health and fitness, location (precise or approximate, apart from what Google's SDKs infer from the IP address; check the SDK disclosure guides), messages, photos and videos, audio, files and docs, calendar, contacts, web browsing history, and other user-generated content.

Why baby data is not "Health and fitness": it never leaves the device (see above). If a future change sends any baby data off the device, this form must change first.

Notes:

- Advertising ID: the app declares `com.google.android.gms.permission.AD_ID` and never removes it (no `tools:node="remove"`). In Play Console, App content > Advertising ID: **Yes**, uses: Advertising or marketing and Analytics.
- App content > Ads: **Yes, the app contains ads** (free plan). Pro hides them.

## Ads and UMP consent notes

- Consent comes first. `ConsentManager` runs the UMP flow on the first activity resume of each process. The Mobile Ads SDK is initialized only when `canRequestAds()` is true, and only once. No ad request is made before that. If the flow fails, there are no ads and the app keeps working.
- The consent result goes to GA4 as `ads_consent_result` with status `not_required`, `obtained`, `required_not_obtained` or `error`. Nothing else about the choice is sent.
- Settings has a "Privacy options" row that reopens the UMP form where UMP says it is required.
- Ad requests are built in one place (`AdRequestFactory`). No keywords, content URL or app data. Personalization follows UMP only.
- Ad content rating is capped at PG by default (`ads_max_content_rating`; Remote Config can set it to G). The child-directed and under-age-of-consent tags stay unspecified because the audience is 18+.
- Where ads show: banners on History, Trends and Growth; one interstitial after a successful export, never in the first session. No ads on Today, timers or Setup. Quiet hours (21:00 to 07:00) are hard-coded.
- Pro and Remove ads hide ads.
- UMP and AdMob need a real AdMob app id and ad unit ids in the release build (see checklist). Without them the release build falls back to Google's test ids.

## Target audience and 18+ confirmation

- Target audience and content: **18 and over only**. The app is for parents and caregivers, not for children. Answer "No" to "Does your app appeal to children?". The Families policy does not apply.
- First-run Setup has a required checkbox: "I'm 18 or older and I look after this baby." The Start button stays disabled until it is checked (`AdultGateTest`).
- The disclaimer in the app: it is a record-keeping tool, not a medical device. Store copy gives no medical advice.

## Content rating questionnaire (IARC)

Category: **Utility, productivity, communication or other** (not a game). Answers:

| Question | Answer |
|---|---|
| Violence (any kind) | No |
| Blood or gore | No |
| Sexual content or nudity | No |
| Profanity or crude humor | No |
| Controlled substances (drugs, alcohol, tobacco) | No |
| Gambling or simulated gambling | No |
| Fear or horror themes | No |
| User-generated content shared with other users | No. Notes stay on the device. |
| Users can interact or communicate with each other | No |
| Shares the user's location with other users | No |
| Digital purchases | Yes (one-time Pro and Remove ads, through Google Play) |
| Unrestricted web access or a web browser | No. The privacy policy opens in the system browser. |
| Contains ads | Yes (capped at PG, see above) |

The rating the form returns depends on the answers at the time; record it here when it is issued. Expected: the lowest age rating in each system.

If Play Console shows the Health apps declaration, complete it truthfully: the app is a record-keeping tool for parents, not a medical device, and gives no diagnosis or treatment advice.

## Before release

- [x] `app/src/main/res/values/app_config.xml` has `privacy_policy_url` = `https://pocket-ledger-postpole.web.app/dozelog/privacy` and `support_email` = `admin@postpole.com`. Use the same two values in Play Console. The policy text (`docs/store/privacy/index.html`, uploaded by the maintainer to `/dozelog/privacy/index.html` on Firebase Hosting) must match this file.
- [ ] Add `app/google-services.json` from the Firebase project (it is git-ignored). With the file present, the google-services and Crashlytics plugins apply, GA4 and Crashlytics start sending, and the release build uploads the R8 mapping file and native symbols (`mappingFileUploadEnabled`, `nativeSymbolUploadEnabled`). Without the file the app builds but telemetry is a no-op.
- [ ] Upload mapping files. Crashlytics gets them from the release build when `google-services.json` is present. Also upload `app/build/outputs/mapping/release/mapping.txt` and the native debug symbols to the matching version in Play Console (App bundle explorer) so Play crash reports are readable. Do this for every release.
- [ ] Set the real AdMob app id (`-PadmobAppId=...`) and ad unit ids (`-PadUnitBannerHistory`, `-PadUnitBannerTrends`, `-PadUnitBannerGrowth`, `-PadUnitInterstitialExport`). Release builds fall back to Google's test ids if they are not set.
- [ ] Create the in-app products in Play Console with the ids the build expects (`lifetime_full_access` for Pro, `remove_ads` for Remove ads), unless `-PproProductId` or `-PremoveAdsProductId` is used.
- [ ] Release signing: set `KEYSTORE_BASE64` or `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` in the environment or `local.properties`. Never commit them.
- [ ] Fill in the Data safety form from the table above, Advertising ID, Ads, Target audience (18+), Content rating and the Health apps declaration if shown.
- [ ] Paste the texts from `listing.md` and upload the screenshots in the listed order.
- [ ] Do not change `versionCode` or `versionName` for store work. Release bumps happen in their own change.

## Sources

- Firebase: https://firebase.google.com/docs/android/play-data-disclosure
- Google Mobile Ads SDK: https://developers.google.com/admob/android/privacy/play-data-disclosure
- Telemetry rules in code: `app/src/main/kotlin/com/postpole/dozelog/telemetry/Telemetry.kt`, `AllowedEvent.kt`

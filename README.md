# Dozelog

Dozelog is an Android app (Kotlin, Jetpack Compose). Your data is stored on your device.

This repo was created from [Postpole-Apps/android-app-template](https://github.com/Postpole-Apps/android-app-template). There is no separate product spec in this repo's issues, so the notes below describe the app as it is in the code.

## What's in the app
- Kotlin, Jetpack Compose (Material 3, light/dark/dynamic colour, edge-to-edge)
- Single activity, Navigation Compose: Home (Room-backed list + add dialog), Settings, Pro
- Hilt, Room (schemas exported to `app/schemas`), DataStore Preferences
- minSdk 26, compileSdk/targetSdk 36, version catalog in `gradle/libs.versions.toml`
- No paid APIs, servers, AI fees, or paid databases. GA4 + Crashlytics are required; AD_ID / Ad ID collection stays ON (Google Ads)
- Unit tests: Room DAO (Robolectric) and ViewModel

## Build
Requires JDK 21 and the Android SDK (`ANDROID_HOME` or `local.properties` with `sdk.dir`).

```
./gradlew assembleDebug testDebugUnitTest lint
./gradlew assembleRelease
```

## Release and signing
`app/build.gradle.kts` signs the release build from `KEYSTORE_BASE64` (or `KEYSTORE_FILE`), `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (environment or `local.properties`); the build is unsigned if those are absent. `.github/workflows/release.yml` builds a signed AAB on push to main and can upload a draft to the Play internal track via `workflow_dispatch`.

## Analytics and crash reporting
Google Analytics for Firebase (GA4) and Crashlytics are wired through the `Analytics` interface. The app builds without `app/google-services.json` (git-ignored) and uses a no-op `Analytics` until that file is added; the google-services and Crashlytics plugins are then applied automatically. Release builds upload the R8 mapping file and native symbols (`ndk.debugSymbolLevel = "FULL"`). Ad ID collection stays enabled for Google Ads conversion tracking. Set `privacy_policy_url` and `support_email` in `res/values/app_config.xml`.

Events: `app_open`, `first_launch`, `screen_view`, `pro_screen_view`, `purchase_started`, `purchase` (value + currency), `purchase_restored`, `backup_exported`, `backup_imported`.

## Backup
Settings > Back up to file / Restore from backup file use the Storage Access Framework (no storage permissions) and a versioned JSON format (`BackupRepository`); Items can also be exported as CSV. Android Auto Backup is off (`allowBackup=false` plus explicit `data_extraction_rules.xml`) so this is the only backup path.

## CI
`.github/workflows/ci.yml` runs `assembleDebug`, `testDebugUnitTest`, `lint`, and an unsigned `assembleRelease` / `bundleRelease`. `.github/workflows/release.yml` is the signed release workflow.

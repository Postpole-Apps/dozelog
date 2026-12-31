# Play store assets

Everything here is rendered from the app's own code, with demo data only (a made-up baby called "Luna"):

- The launcher icon comes from `ic_launcher_background.xml` and `ic_launcher_foreground.xml`, unmasked and cropped to the 72 dp the launcher shows.
- Screenshots come from the app's real composables (`TodayContent`, `BreastTimerContent`, `HistoryContent`, `TrendsContent`, `GrowthContent`) inside the real `DozelogScaffold` and theme, rendered by Robolectric native graphics at 360x640 dp, xxhdpi.
- The feature graphic uses the same icon, the app theme colours and font, and the Today screenshot.

## Regenerate

From the repo root:

```
./gradlew cleanTestDebugUnitTest testDebugUnitTest --tests '*StoreAssetsTest' -PstoreAssetsDir=docs/store
```

The test is `app/src/test/kotlin/com/postpole/dozelog/store/StoreAssetsTest.kt`. Without `-PstoreAssetsDir` it is skipped, so a normal `testDebugUnitTest` run never rewrites these files. The first Today screenshot is rendered before the feature graphic, which embeds it.

## Files

| File | Size (px) | Notes |
|---|---|---|
| `icon-512.png` | 512 x 512 | 32-bit PNG, full square (Play applies its own mask) |
| `feature-graphic-1024x500.png` | 1024 x 500 | Text: "Dozelog", "Log feeds, sleep and diapers in a tap.", "Your data is stored on your device." |
| `screenshots/01-today.png` | 1080 x 1920 | Today |
| `screenshots/02-timer.png` | 1080 x 1920 | Breastfeed timer |
| `screenshots/03-history.png` | 1080 x 1920 | History |
| `screenshots/04-trends.png` | 1080 x 1920 | Trends, 7 days |
| `screenshots/05-growth.png` | 1080 x 1920 | Growth |

Screenshots are 9:16 PNGs, each side between 320 and 3840 px, as Play requires for phone screenshots. They carry no captions, no price and no medical or offline claims. Banner ads are not shown because the scaffold is rendered without the ad slot.

The shot list in `listing.md` also names a quick-log sheet and the Pro screen. Those need app state (Hilt view models, billing) that is not rendered here, so they are not included.

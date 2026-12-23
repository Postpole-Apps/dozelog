# Room, Hilt, WorkManager (pulled in by the ads SDK), Compose, DataStore, Play Billing, Firebase and Crashlytics
# ship consumer ProGuard rules inside their AARs, so they need no rule here.
# Everything the manifest names (application, activity, receivers, widget provider, TileService classes) is kept
# by the rules AAPT2 generates from the manifest. FileProvider is kept by the androidx.core AAR.
# Hilt/Room-generated classes (*_Impl, Hilt_*, dagger.hilt.*) are referenced by generated code, not by name.
# ProguardRulesTest checks that every manifest component stays kept or safe to rename.

# Keep line numbers for readable crash stack traces; Crashlytics maps them with the uploaded mapping file.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Play In-App Review ktx references an annotation that only exists in play-services-basement sources.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite

# Strip verbose/debug/info logging from release builds.
-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); public static int i(...); }

# Manifest components that are not Hilt-annotated (they use @EntryPoint lookups instead) are created by the
# system from the class name in the manifest. AAPT2 already generates these keeps; stating them here makes the
# intent explicit and lets ProguardRulesTest verify it. Class names only, no members.
-keep class com.postpole.dozelog.timers.TimerActionReceiver
-keep class com.postpole.dozelog.timers.TimerRestoreReceiver
-keep class com.postpole.dozelog.reminders.FeedReminderReceiver
-keep class com.postpole.dozelog.reminders.FeedReminderRestoreReceiver
-keep class com.postpole.dozelog.widget.DozelogWidgetProvider
-keep class com.postpole.dozelog.tiles.SleepTileService
-keep class com.postpole.dozelog.tiles.FeedTileService

# The enum constant names of the stored types (EntryType, DiaperKind, ...) are written to Room and to backup
# files by name (Converters, backup export), so their fields must never be renamed. Only the enums in this
# package are kept, not the entities, DAOs or converters: Room reaches those through generated code.
-keepclassmembers enum com.postpole.dozelog.data.db.** { <fields>; }

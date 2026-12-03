# Room, Hilt, Compose and DataStore ship consumer ProGuard rules via their AARs.
# Keep line numbers for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Play In-App Review ktx references an annotation that only exists in play-services-basement sources.
-dontwarn com.google.android.gms.common.annotation.NoNullnessRewrite

# Strip verbose/debug/info logging from release builds.
-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); public static int i(...); }

# Keep Room entities (reflection-free, but keep names stable for schema/debugging).
-keep class com.postpole.dozelog.data.db.** { *; }

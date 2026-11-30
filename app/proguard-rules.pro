# Keep stack traces readable if a release build ever throws.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Android components registered in AndroidManifest.xml.
-keep class com.rewardadguard.app.RewardAdGuardApp { *; }
-keep class com.rewardadguard.app.ui.MainActivity { *; }
-keep class com.rewardadguard.app.service.RewardAdAccessibilityService { *; }
-keep class com.rewardadguard.app.service.LogExportReceiver { *; }
-keep class com.rewardadguard.app.collector.CollectorActionReceiver { *; }
-keep class com.rewardadguard.app.collector.ScheduleAlarmReceiver { *; }
-keep class com.rewardadguard.app.collector.ReminderAlarmReceiver { *; }

# Room entities, DAOs and database implementations.
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }

# ML Kit bundled Chinese OCR native & pipeline classes.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.vision.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**

# Kotlin coroutines & DataStore.
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**

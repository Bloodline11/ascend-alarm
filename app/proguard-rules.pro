# Minify is off for release (see app/build.gradle.kts). If it is ever turned on, keep these:
-keepclassmembers class com.shadow.ascend.** { *** Companion; }
-keep,includedescriptorclasses class com.shadow.ascend.**$$serializer { *; }
-keepclassmembers class com.shadow.ascend.** { kotlinx.serialization.KSerializer serializer(...); }
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class com.google.mlkit.** { *; }

# Keep Android Services referenced by Manifest
-keep class com.example.service.FloatingBubbleService { *; }
-keep class com.example.service.AutoPasteAccessibilityService { *; }
-keep class com.example.SheetPilotApp { *; }

# Keep Kotlin Coroutines internals safe
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlin.Metadata

# Preserve line numbers for readable crash reports without bloat
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

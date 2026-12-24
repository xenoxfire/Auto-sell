# Keep Android Services & transparent clipboard reader referenced by Manifest
-keep class com.example.service.FloatingBubbleService { *; }
-keep class com.example.service.AutoPasteAccessibilityService { *; }
-keep class com.example.service.ClipboardReaderActivity { *; }
-keep class com.example.SheetPilotApp { *; }

# Keep TDLib JNI bridge and generated TdApi classes
-keep class org.drinkless.tdlib.** { *; }
-keepclassmembers class org.drinkless.tdlib.** { *; }
-dontwarn org.drinkless.tdlib.**
-keep class org.drinkless.td.libcore.** { *; }
-keepclassmembers class org.drinkless.td.libcore.** { *; }
-dontwarn org.drinkless.td.libcore.**

# Keep Kotlin Coroutines internals safe
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }
-dontwarn kotlin.Metadata

# Preserve minimal line numbers
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

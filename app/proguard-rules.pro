-keep class com.pitwatch.app.protocol.** { *; }
-keep class com.pitwatch.app.data.** { *; }
-keep class com.pitwatch.app.service.CookMonitorService { *; }
-keep class com.pitwatch.app.service.WatchdogReceiver { *; }
-keep class com.pitwatch.app.service.AlarmAlertActivity { *; }
-keep class com.pitwatch.app.widget.PitWatchWidgetProvider { *; }

-keep,allowobfuscation,allowshrinking interface kotlinx.serialization.KSerializer
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class * {
    @kotlinx.serialization.* <fields>;
}
-keepclassmembers class * extends androidx.room.RoomDatabase {
    void <init>();
}
-keep class * extends androidx.room.RoomDatabase
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement

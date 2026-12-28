# Preserve runtime annotations and Kotlin metadata used by reflection and Room.
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class kotlin.Metadata { *; }

# Room-generated implementations are referenced from generated code; retain annotated models.
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep @androidx.room.Database class * { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Shizuku provider, Binder API surface and AIDL parcelables.
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}

# Automation flow models may be loaded from imported flow definitions by qualified name.
-keep class com.maino.evolve.automation.AutomationModel { *; }
-keep class com.maino.evolve.automation.** { *; }

# Android framework-instantiated components and future lifecycle integrations.
-keep class * extends android.accessibilityservice.AccessibilityService { *; }
-keep class * extends android.app.Service { *; }
-keep class * extends android.content.BroadcastReceiver { *; }
-keep class * extends androidx.work.CoroutineWorker { *; }
-keep class * extends androidx.work.Worker { *; }

# Preserve JNI entry points and native method names.
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Keep serializer-generated companion metadata if kotlinx.serialization is introduced.
-keepclassmembers class **$$serializer { *; }
-keepclassmembers class **$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-dontwarn kotlinx.serialization.**

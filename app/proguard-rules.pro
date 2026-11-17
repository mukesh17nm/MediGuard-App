# MediGuard ProGuard / R8 Rules

# Suppress SLF4J warning from Ktor
-dontwarn org.slf4j.**
-dontwarn org.slf4j.impl.StaticLoggerBinder

# Kotlinx Serialization
-keepattributes *Annotation*,InnerClasses
-dontnote kotlinx.serialization.SerializationKt
-keepclassmembers class * {
    *** Companion;
}
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class * {
    @kotlinx.serialization.SerialName <fields>;
}
-keepclassmembers class * implements kotlinx.serialization.KSerializer {
    <fields>;
    <methods>;
}

# MediGuard DTOs, Room Entities, and Models
-keep class com.mediguard.app.data.remote.dto.** { *; }
-keep class com.mediguard.app.data.local.entity.** { *; }
-keep class com.mediguard.app.domain.model.** { *; }
-keep class com.mediguard.app.domain.medical.** { *; }
-keep class com.mediguard.app.domain.medicine.** { *; }
-keep class com.mediguard.app.domain.medicalmemory.** { *; }
-keep class com.mediguard.app.domain.ocr.** { *; }

# WorkManager Workers (Reflection instantiation)
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Fragments and ViewModels
-keepclassmembers class * extends androidx.fragment.app.Fragment {
    public <init>();
}
-keep class * extends androidx.lifecycle.ViewModel { *; }

# Room
-keep class * extends androidx.room.RoomDatabase
-keep interface com.mediguard.app.data.local.dao.** { *; }
-dontwarn androidx.room.paging.**

# FileProvider & Receivers
-keep class androidx.core.content.FileProvider { *; }
-keep class * extends android.content.BroadcastReceiver

# Supabase / Ktor / Coroutines
-keep class io.github.jan.supabase.** { *; }
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**

# ML Kit Text Recognition
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.** { *; }
-dontwarn com.google.mlkit.**

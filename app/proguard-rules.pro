# ==============================================================================
# A.I.M. Mobile Backup (com.aim.mobilebackup) — Sovereign R8 / ProGuard Rules
# ==============================================================================
# Shrink unused AndroidX / Material-Icons / Compose bytecode & resources while
# keeping 100% readable class/method names and line numbers for open-source
# auditability and DiagnosticLog crash reports.
-dontobfuscate
-keepattributes SourceFile,LineNumberTable,*Annotation*,InnerClasses,Signature,EnclosingMethod

# ------------------------------------------------------------------------------
# 1. kotlinx.serialization (@Serializable Wire Contract v1/v1.1, State & PKCE)
# ------------------------------------------------------------------------------
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.aim.mobilebackup.**$$serializer { *; }
-keepclassmembers class com.aim.mobilebackup.** {
    *** Companion;
}
-keepclasseswithmembers class com.aim.mobilebackup.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# ------------------------------------------------------------------------------
# 2. OkHttp 4.x & Okio Optional JVM/Platform TLS Providers
# ------------------------------------------------------------------------------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# ------------------------------------------------------------------------------
# 3. Android Entry Points, WorkManager Factory & Legacy Upgrade Continuity Shims
# ------------------------------------------------------------------------------
-keep class com.aim.mobilebackup.AimMobileBackupApplication { *; }
-keep class com.aim.mobilebackup.MainActivity { *; }
-keep class com.aim.mobilebackup.worker.LegacyCompatWorkerFactory { *; }
-keep class com.aim.mobilebackup.worker.BackupWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.aim.mobilebackup.worker.AimRecorderBroadcastReceiver { *; }
-keep class com.aim.mobilebackup.worker.SyncScheduleBootstrapReceiver { *; }
-keep class com.aim.mobilebackup.rcs.** { *; }

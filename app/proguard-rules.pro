# Elgazzar PDF v5.0 — Safe R8 shrinking & optimization rules for HY300A (8GB eMMC) & Android 15

-keep class com.example.MainActivity { *; }
-keep class com.example.network.ScreenCastService { *; }
-keep class com.example.usb.** { *; }

# Compose ViewModels
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}
-keepclassmembers class * extends androidx.lifecycle.AndroidViewModel {
    <init>(...);
}

# Keep enum values() / valueOf() used by JSON persistence codecs
-keepclassmembers enum com.example.data.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# PDFium Android JNI bindings
-keep class io.legere.pdfiumandroid.** { *; }
-dontwarn io.legere.pdfiumandroid.**

# libaums + java-fs (JNode NTFS / exFAT user-space filesystem drivers)
-keep class me.jahnen.libaums.** { *; }
-keep class com.github.mjdev.libaums.** { *; }
-keep class com.github.magnusja.libaums.** { *; }
-keep class org.jnode.fs.** { *; }
-dontwarn org.jnode.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn org.apache.log4j.**

# libadb-android + Conscrypt TLS for Android 11+ Wireless Debugging Pairing
-keep class io.github.muntashirakon.adb.** { *; }
-keep class org.conscrypt.** { *; }
-dontwarn io.github.muntashirakon.adb.**
-dontwarn org.conscrypt.**
-dontwarn sun.security.**
-dontwarn org.bouncycastle.**

# FileProvider & AndroidX core
-keep class androidx.core.content.FileProvider { *; }

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

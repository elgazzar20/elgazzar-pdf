# Elgazzar PDF v4.0 — Safe R8 shrinking & optimization rules for HY300A (8GB eMMC) & Android 15

# Keep Android entry points & services
-keep class com.example.MainActivity { *; }
-keep class com.example.network.ScreenCastService { *; }

# Keep Compose ViewModels constructed via reflection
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

# Keep FileProvider & AndroidX core
-keep class androidx.core.content.FileProvider { *; }

# Keep stack trace line numbers cleanly without revealing local file paths
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

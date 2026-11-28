# Keep source metadata cleanly for stacktraces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute GrabEm

# Chaquopy Python runtime & JNI reflection
-keep class com.chaquo.python.** { *; }
-keepclassmembers class * {
    @com.chaquo.python.PyObject *;
}

# Kotlinx Serialization (Navigation routes, OTA manifests, Cobalt & Python bridge DTOs)
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *; }
-keep,includedescriptorclasses class com.grabem.**$$serializer { *; }
-keepclassmembers class com.grabem.** {
    *** Companion;
}
-keep @kotlinx.serialization.Serializable class com.grabem.** { *; }

# Extractor Contracts & Domain Models
-keepattributes Signature
-keep class com.grabem.core.extractor.dto.** { *; }
-keep class com.grabem.core.extractor.cobalt.** { *; }
-keep class com.grabem.core.data.ota.** { *; }
-keep class com.grabem.core.data.update.** { *; }
-keep class com.grabem.core.domain.update.** { *; }
-keep class androidx.core.content.FileProvider { *; }

# Room, TypeConverters & Hilt
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers class * {
    @androidx.room.Dao *;
    @androidx.room.TypeConverter *;
}
-keep class * extends androidx.work.CoroutineWorker
-keepclassmembers class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# WebView JS Sniffer Bridge
-keepclassmembers class com.grabem.feature.browser.** {
    @android.webkit.JavascriptInterface <methods>;
}

# Media3 Transformer / ExoPlayer / Muxer & Smart Player PiP
-keep class androidx.media3.** { *; }
-keep class com.grabem.app.player.PipPlayerActivity { *; }
-keep class com.grabem.core.media.player.** { *; }

# Suppress optional JVM-only annotations pulled by OkHttp / Tink / Chaquopy during R8 shrink
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn okio.**
-dontwarn com.google.errorprone.annotations.**

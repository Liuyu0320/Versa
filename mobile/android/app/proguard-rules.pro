# JNI entry points of libversa_core.so are looked up by name.
-keep class com.versa.mobile.core.CoreBridge { *; }
-keep class com.versa.mobile.core.NativeReverseBridge$* { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve kotlinx.serialization models & companion serializers in release builds.
-keepattributes *Annotation*, InnerClasses
-keep class com.versa.mobile.core.** { *; }
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Preserve local JSON favorites, collection folders & settings data classes if serialized.
-keep class com.versa.mobile.ui.LocalFavoriteEntry { *; }
-keep class com.versa.mobile.ui.LocalFavoritesBackup { *; }
-keep class com.versa.mobile.ui.CollectionFolder { *; }
-keep class com.versa.mobile.ui.CollectionFoldersPayload { *; }

# Keep Android services & broadcast receivers cleanly.
-keep class com.versa.mobile.cast.CastForegroundService { *; }
-keep class com.versa.mobile.player.AudioPlaybackService { *; }
-keep class com.versa.mobile.ApkInstallReceiver { *; }

# Silence optional JDK/Conscrypt/OkHttp compile-time warnings in R8.
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**

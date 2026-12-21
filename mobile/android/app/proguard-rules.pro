# JNI entry points of libversa_core.so are looked up by name.
-keep class com.versa.mobile.core.CoreBridge { *; }
-keep class com.versa.mobile.core.NativeReverseBridge$* { *; }
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

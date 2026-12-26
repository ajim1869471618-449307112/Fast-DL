# Fast DL - Full R8 / ProGuard Hardening & Obfuscation Rules
-optimizationpasses 5
-allowaccessmodification
-overloadaggressively
-repackageclasses 'k'
-obfuscationdictionary proguard-dict.txt
-classobfuscationdictionary proguard-dict.txt
-packageobfuscationdictionary proguard-dict.txt
-renamesourcefileattribute SourceFile
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Strip all verbose debug logging from release APK
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int w(...);
    public static int d(...);
    public static int e(...);
    public static int wtf(...);
}

# Keep JNI native bridge methods and callbacks
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.azim.fast.dl.d3y.vault.NativeCoreBridge {
    *;
}

# Keep Gson serialized models
-keep class com.azim.fast.dl.model.** { *; }

# Keep Android entry points referenced by Manifest / XML
-keep public class com.azim.fast.dl.FastDlApplication
-keep public class com.azim.fast.dl.MainActivity
-keep public class com.azim.fast.dl.q0x.ZeroAlphaActivity
-keep public class com.azim.fast.dl.r7m.ActivityTwo
-keep public class com.azim.fast.dl.k4w.ThreeDeltaActivity
-keep public class com.azim.fast.dl.p9v.FourSigmaActivity
-keep public class com.azim.fast.dl.n2j.FiveRelayActivity
-keep public class com.azim.fast.dl.z8c.SixGateActivity
-keep public class com.azim.fast.dl.service.FastDlTransferService
-keep public class com.azim.fast.dl.player.FastDlPlaybackService
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**
-keep public class com.azim.fast.dl.ui.PortraitImageView { *; }

# Keep youtubedl-android and Apache Commons Compress
-keep class com.yausername.** { *; }
-keep class org.apache.commons.compress.archivers.zip.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.yausername.**
-dontwarn org.apache.commons.**

# Keep NewPipeExtractor & Rhino JS engine
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-keep class org.schabi.newpipe.extractor.** { *; }
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.schabi.newpipe.**

# OkHttp / Jsoup / Glide / Desugaring warnings suppression
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn java.beans.**
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**
-dontwarn org.w3c.dom.bootstrap.DOMImplementationRegistry
-keepnames class com.bumptech.glide.**
-keep public class * implements com.bumptech.glide.module.GlideModule

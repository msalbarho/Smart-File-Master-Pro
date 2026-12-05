# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# Smart File Master Pro release rules (R8 full mode, minify + shrinkResources)
# ---------------------------------------------------------------------------

# Readable crash reports: keep file/line info; mapping.txt is uploaded to Play.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod,*Annotation*
-renamesourcefileattribute SourceFile

# Manifest components (activity, service, receivers, application) are kept by AAPT rules;
# keep the audio service action constants stable for PendingIntents.
-keep class com.smartfilemaster.pro.media.AudioPlaybackService { *; }

# Kotlin metadata / coroutines
-dontwarn kotlinx.coroutines.debug.**
-keepclassmembers class kotlinx.coroutines.** { volatile <fields>; }

# Archive libraries ---------------------------------------------------------
# zip4j
-keep class net.lingala.zip4j.** { *; }
-dontwarn net.lingala.zip4j.**
# Apache Commons Compress (optional codecs and OSGi/ASM helpers are not shipped)
-keep class org.apache.commons.compress.archivers.** { *; }
-keep class org.apache.commons.compress.compressors.** { *; }
-dontwarn org.apache.commons.compress.**
-dontwarn org.brotli.dec.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.objectweb.asm.**
-dontwarn org.osgi.**
-dontwarn org.apache.commons.lang3.**
-dontwarn org.apache.commons.codec.**
-dontwarn org.apache.commons.io.**
# XZ for Java
-keep class org.tukaani.xz.** { *; }
-dontwarn org.tukaani.xz.**
# junrar
-keep class com.github.junrar.** { *; }
-dontwarn com.github.junrar.**

# Network libraries ---------------------------------------------------------
# smbj uses mbassador (reflection over @Handler methods) and protocol enums by reflection.
-keep class com.hierynomus.** { *; }
-dontwarn com.hierynomus.**
-keep class net.engio.mbassy.** { *; }
-dontwarn net.engio.mbassy.**
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler *;
}
# Bouncy Castle lightweight crypto used by smbj (MD4/NTLM, AES-CMAC/GCM signing)
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**
-dontwarn javax.el.**
-dontwarn org.ietf.jgss.**
# Apache Commons Net (FTP/FTPS)
-keep class org.apache.commons.net.ftp.** { *; }
-dontwarn org.apache.commons.net.**
# SLF4J without a binding falls back to NOP
-dontwarn org.slf4j.**

# Enums used with valueOf/values() from persisted strings
-keepclassmembers enum com.smartfilemaster.pro.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# SPDX-License-Identifier: Apache-2.0
# R8 rules for the release build.

# Keep line numbers for readable crash reports, hide original file names.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# --- kotlinx.serialization ---------------------------------------------------
# The library ships consumer rules; these cover our own @Serializable classes
# (generated serializers are looked up reflectively via Companion.serializer()).
-keepattributes *Annotation*, InnerClasses, Signature, RuntimeVisibleAnnotations, AnnotationDefault
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class io.github.celestial0579.owuiclient.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-if @kotlinx.serialization.Serializable class io.github.celestial0579.owuiclient.**
-keepclassmembers class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class io.github.celestial0579.owuiclient.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# --- OkHttp / Okio -------------------------------------------------------------
# OkHttp 4 ships its own R8 rules; these silence optional platform integrations.
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# --- LiteRT (wake word) -------------------------------------------------------
# The runtime calls back into its Java classes from native code; keep them whole. The GPU
# delegate is an optional separate artifact that is not used.
-keep class org.tensorflow.lite.** { *; }
-dontwarn org.tensorflow.lite.gpu.**

# --- WebView -------------------------------------------------------------------
# No JavaScript interfaces are exposed, so no @JavascriptInterface keep rules are needed.

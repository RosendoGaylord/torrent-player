-keep class webtor.app.EngineHost { *; }
-keep class webtor.app.WebtorApp { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# libmpv calls back into these from native code.
-keep class dev.jdtech.mpv.** { *; }


# NewPipeExtractor upstream documented R8 rules.
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**

# Rhino desktop-only integrations are not used by the Android extractor.
# See upstream Android app: https://github.com/TeamNewPipe/NewPipe/blob/dev/app/proguard-rules.pro
# CI #46: optional JavaBeans conversion, JSR-223 and JVM dynamic linker.
# Keep R8 enabled and retain warnings for unrelated missing dependencies.
-dontwarn org.mozilla.javascript.JavaToJSONConverters
-dontwarn java.beans.BeanDescriptor
-dontwarn java.beans.BeanInfo
-dontwarn java.beans.IntrospectionException
-dontwarn java.beans.Introspector
-dontwarn java.beans.PropertyDescriptor
-dontwarn javax.script.**
-dontwarn jdk.dynalink.**

# Extractor time-ago patterns are looked up dynamically.
-keep class org.schabi.newpipe.extractor.timeago.patterns.** { *; }

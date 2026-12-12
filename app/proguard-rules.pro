# kotlinx.serialization: keep the generated serializers of the engine's
# @Serializable models (/meta and /locations responses).
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class me.aashishvanand.speed.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class me.aashishvanand.speed.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class me.aashishvanand.speed.**$$serializer { *; }

# OkHttp ships its own consumer rules; these platform classes are optional.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

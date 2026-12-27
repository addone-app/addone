# youtubedl-android: Jackson и классы библиотеки читаются через отражение
-keep class com.yausername.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
# распаковка Python: commons-compress создаёт поля zip через отражение (иначе «class … is not a concrete class»)
-keep class org.apache.commons.compress.** { *; }
-keep class org.apache.commons.io.** { *; }
-dontwarn java.beans.**
-dontwarn org.w3c.dom.bootstrap.**
# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses, Signature
-keepclassmembers @kotlinx.serialization.Serializable class com.hubme.player.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.hubme.player.**$$serializer { *; }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Chromecast: класс настроек называется в манифесте (meta-data), R8 его не видит
-keep class androidx.media3.cast.DefaultCastOptionsProvider { *; }

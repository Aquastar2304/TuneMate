# kotlinx.serialization ships its own consumer rules for @Serializable classes.
# Keep the generated serializers of our DTOs and routes (belt and braces).
-keepclassmembers @kotlinx.serialization.Serializable class com.tunemate.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep class com.tunemate.app.**$$serializer { *; }

# OkHttp / Okio optional platform classes.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
